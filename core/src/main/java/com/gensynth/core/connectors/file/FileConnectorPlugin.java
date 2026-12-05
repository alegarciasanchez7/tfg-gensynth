package com.gensynth.core.connectors.file;

import com.gensynth.plugin.api.ConnectorConfig;
import com.gensynth.plugin.api.ConnectorContext;
import com.gensynth.core.connectors.runtime.CoreSetFields;
import com.gensynth.plugin.api.ConnectorField;
import com.gensynth.plugin.api.ConnectorInfo;
import com.gensynth.plugin.api.ConnectorPlugin;
import com.gensynth.plugin.api.ConnectorSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Built-in connector that writes the messages of a flow to a file
 * (a JSON array, an XML dataset, or one message per line for TXT and CSV).
 *
 * The file is written to {@code <outputDir>/<group>/<fileName>_<date>.<ext>}, where the date is
 * when the file is created ({@code 2026-11-30_21-05-12}), so every run writes a new file instead of
 * adding to the one of an earlier run (a second file created in the same second gets {@code _2},
 * {@code _3}...). By default the output directory is the folder of the current simulation session
 * and the file name is the flow name.
 * The {@code format} setting (json, xml, csv or txt) is not a field: the Core sets it from the
 * flow's message format when it opens the session.
 *
 * A file, named by its path without the date, can only be open in one session at a time, unless
 * every flow that writes it turns on
 * {@value #SHARE_FILE}: names that sanitize to the same file ("Sensor 1" and "Sensor_1"), two
 * flows with the same File name or two groups mapped to the same folder would otherwise
 * interleave their messages in one file by mistake, so the second flow fails to start.
 *
 * A shared file goes straight into the output directory, without the group sub-folder, so flows
 * of any group can write it. It is opened once: every session appends to it in turn, the first
 * message writes the opening of the JSON array or XML dataset and the last session to close writes
 * its end, so the file stays one valid document. Flows that share a file need the same message
 * format, and in CSV the same number of columns.
 */
public class FileConnectorPlugin implements ConnectorPlugin, CoreSetFields {

    private static final Logger LOGGER = LoggerFactory.getLogger(FileConnectorPlugin.class);

    private static final ConnectorInfo INFO = new ConnectorInfo(
        "file", "File Output", "1.0.0", "Writes the messages of the flow to a local file.");

    /** Key of the file format setting (json, xml, csv or txt). */
    public static final String FORMAT = "format";

    /** Key of the setting that lets several flows write to the same file. */
    public static final String SHARE_FILE = "shareFile";

    private static final List<ConnectorField> FIELDS = List.of(
        // Set by the Core from the flow's message format, so it is not shown (see coreSetFields)
        ConnectorField.select(FORMAT,
                ConnectorField.Option.of("json", "JSON array"),
                ConnectorField.Option.of("txt", "Text (one message per line)"),
                ConnectorField.Option.of("xml", "XML dataset"),
                ConnectorField.Option.of("csv", "CSV (one message per line)"))
            .label("File format"),
        ConnectorField.text("outputDir")
            .label("Output directory")
            .placeholder("Session folder")
            .tooltip("Folder for the file. Leave empty to use the folder of the current simulation session "
                + "(OUTPUT_FILES_<date>, inside the Output folder of Settings). A sub-folder with the group name "
                + "is added, unless Share file is on."),
        ConnectorField.text("fileName")
            .label("File name")
            .placeholder("Flow name")
            .tooltip("File name without extension. The date and time the file is created and the extension, "
                + "which follows the Message Format of the flow, are added: Sensor_2026-11-30_21-05-12.json. "
                + "Leave empty to use the flow name."),
        ConnectorField.bool(SHARE_FILE)
            .label("Share file")
            .tooltip("Write to one file together with other flows: give them the same File name (and Output "
                + "directory) and turn this on in all of them. The file goes straight into the output folder, "
                + "without the group sub-folder, so flows of any group can share it. They need the same "
                + "Message Format, and in CSV the same columns.")
    );

    /** Date added to the file names: when the file is created, valid in file names on every system. */
    private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

    private final Clock clock;

    /**
     * Creates the connector, dating the files with the system clock.
     */
    public FileConnectorPlugin() {
        this(Clock.systemDefaultZone());
    }

    /**
     * @param clock dates the files it creates
     */
    FileConnectorPlugin(Clock clock) {
        this.clock = clock;
    }

    @Override
    public Set<String> coreSetFields() {
        return Set.of(FORMAT);
    }

    @Override
    public ConnectorInfo info() {
        return INFO;
    }

    @Override
    public List<ConnectorField> fields() {
        return FIELDS;
    }

    /**
     * Files open by a session, by {@link #fileKey(Path)}, shared by every instance so that no two
     * flows write to the same file unless both share it. Guarded by itself; a file is removed when
     * its last session closes.
     */
    private static final Map<String, OpenFile> OPEN_FILES = new HashMap<>();

    @Override
    public ConnectorSession connect(ConnectorConfig config, ConnectorContext context) throws IOException {
        String format = config.getString(FORMAT, "json");
        boolean share = config.getBoolean(SHARE_FILE, false);
        String baseDir = config.getString("outputDir",
            context.outputDirectory() == null || context.outputDirectory().isBlank() ? "OUTPUT_FILES" : context.outputDirectory());
        Path directory = share ? Paths.get(baseDir) : Paths.get(baseDir).resolve(sanitize(context.groupName(), "group"));
        String fileName = sanitize(config.getString("fileName", context.flowName()), "flow");
        // The file as named by the settings, without the date: two flows naming the same one collide
        Path named = directory.resolve(fileName + extension(format)).toAbsolutePath().normalize();

        String key = fileKey(named);
        synchronized (OPEN_FILES) {
            OpenFile open = OPEN_FILES.get(key);
            if (open != null) {
                return join(open, share);
            }
            if (share) {
                checkSameFormat(named, format);
            }
            // Registered only once open, so a failed open never keeps the file taken
            Files.createDirectories(directory);
            Path file = datedFile(directory.toAbsolutePath().normalize(), fileName, extension(format));
            LOGGER.info("File connector writing to {}{}", file, share ? " (shared)" : "");
            OutputStream stream = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            open = new OpenFile(stream, format, share, key, named, file);
            OPEN_FILES.put(key, open);
            open.sessions++;
            return new FileSession(open);
        }
    }

    /** A new session of a file that is already open, when both share it. */
    private static FileSession join(OpenFile open, boolean share) throws IOException {
        if (!share && !open.shared) {
            throw new IOException(fileInUseMessage(open.file));
        }
        if (!share || !open.shared) {
            throw new IOException(shareFileOffMessage(open.file));
        }
        open.sessions++;
        LOGGER.info("File connector sharing {} ({} flows)", open.file, open.sessions);
        return new FileSession(open);
    }

    /**
     * A new file named after the settings and the current date, e.g.
     * {@code Sensor_2026-11-30_21-05-12.json}; {@code _2}, {@code _3}... are added when a file of
     * that name already exists (two files in the same second), so no file is ever written twice.
     */
    private Path datedFile(Path directory, String fileName, String extension) {
        String base = fileName + "_" + FILE_DATE.format(LocalDateTime.now(clock));
        Path file = directory.resolve(base + extension);
        for (int copy = 2; Files.exists(file); copy++) {
            file = directory.resolve(base + "_" + copy + extension);
        }
        return file;
    }

    /**
     * A shared file is meant to hold the messages of every flow that names it, so the same name
     * open in another format (another extension) is a mistake: the messages would end up in two files.
     */
    private static void checkSameFormat(Path named, String format) throws IOException {
        String stem = stemKey(named);
        for (OpenFile other : OPEN_FILES.values()) {
            if (other.shared && !other.format.equals(format) && stemKey(other.named).equals(stem)) {
                throw new IOException(formatMismatchMessage(other.file, other.format));
            }
        }
    }

    /**
     * Error raised when a flow targets a file that another running flow already writes.
     *
     * @param file the absolute path of the file
     * @return the user-facing message
     */
    public static String fileInUseMessage(Path file) {
        return "File \"" + file + "\" is already used by another flow; give this flow a different name or File name";
    }

    /**
     * Error raised when two flows target the same file but only one of them shares it.
     *
     * @param file the absolute path of the file
     * @return the user-facing message
     */
    public static String shareFileOffMessage(Path file) {
        return "File \"" + file + "\" is already used by another flow; to write both to it, turn on Share file "
            + "in every flow that writes it";
    }

    /**
     * Error raised when a flow shares a file name that other flows share in another message format.
     *
     * @param file   the shared file already open
     * @param format its format (json, xml, csv or txt)
     * @return the user-facing message
     */
    public static String formatMismatchMessage(Path file, String format) {
        return "File \"" + file + "\" is shared by flows whose Message Format is " + formatName(format)
            + "; flows that share a file need the same Message Format";
    }

    /**
     * Error raised when a CSV message does not have the columns of the shared file.
     *
     * @param file     the shared file
     * @param columns  the columns of the message
     * @param expected the columns of the first line of the file
     * @return the user-facing message
     */
    public static String csvColumnsMessage(Path file, int columns, int expected) {
        return "Message not written: it has " + columns + " CSV columns, but the shared file \"" + file + "\" has "
            + expected + "; flows that share a CSV file need the same columns";
    }

    private static String formatName(String format) {
        return "txt".equals(format) ? "PLAIN" : format.toUpperCase(Locale.ROOT);
    }

    /**
     * Registry key of a file: its absolute, normalized path, compared ignoring case because the
     * default file systems of Windows and macOS do not tell "Sensor" and "sensor" apart.
     */
    private static String fileKey(Path file) {
        return file.toString().toLowerCase(Locale.ROOT);
    }

    /** {@link #fileKey(Path)} without the extension. */
    private static String stemKey(Path file) {
        String key = fileKey(file);
        int dot = key.lastIndexOf('.');
        return dot > 0 ? key.substring(0, dot) : key;
    }

    private static String extension(String format) {
        return switch (format) {
            case "xml" -> ".xml";
            case "csv" -> ".csv";
            case "txt" -> ".txt";
            default -> ".json";
        };
    }

    private static String sanitize(String value, String fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return value.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    /**
     * Number of columns of the first line of a CSV message: the commas outside quotes, plus one.
     *
     * @param payload the message
     * @return the number of columns
     */
    static int csvColumns(byte[] payload) {
        int columns = 1;
        boolean quoted = false;
        for (byte b : payload) {
            if (b == '"') {
                quoted = !quoted;
            } else if (b == ',' && !quoted) {
                columns++;
            } else if ((b == '\n' || b == '\r') && !quoted) {
                break;
            }
        }
        return columns;
    }

    /**
     * One open file and the sessions that write it. Guarded by itself, except {@link #sessions},
     * which is guarded by {@link #OPEN_FILES}.
     */
    private static final class OpenFile {
        private final OutputStream stream;
        private final String format;
        private final boolean shared;
        private final String key;
        /** The file as the settings name it, without the date. */
        private final Path named;
        /** The file written, with the date. */
        private final Path file;
        private int sessions;
        private boolean first = true;
        /** Columns of the first CSV message of a shared file (0 until it is written). */
        private int csvColumns;

        OpenFile(OutputStream stream, String format, boolean shared, String key, Path named, Path file) {
            this.stream = stream;
            this.format = format;
            this.shared = shared;
            this.key = key;
            this.named = named;
            this.file = file;
        }

        synchronized void append(byte[] payload) throws IOException {
            if (shared && "csv".equals(format)) {
                int columns = csvColumns(payload);
                if (csvColumns == 0) {
                    csvColumns = columns;
                } else if (columns != csvColumns) {
                    throw new IOException(csvColumnsMessage(file, columns, csvColumns));
                }
            }
            if (first) {
                if ("json".equals(format)) write("[\n");
                else if ("xml".equals(format)) write("<dataset>\n");
            } else {
                write("json".equals(format) ? ",\n" : "\n");
            }
            first = false;
            stream.write(payload);
            stream.flush();
        }

        /** Writes the end of the document and closes the file. */
        synchronized void finish() throws IOException {
            try {
                if (first) {
                    if ("json".equals(format)) write("[]");
                    else if ("xml".equals(format)) write("<dataset></dataset>");
                } else {
                    if ("json".equals(format)) write("\n]");
                    else if ("xml".equals(format)) write("\n</dataset>");
                    else write("\n");
                }
            } finally {
                stream.close();
            }
        }

        private void write(String text) throws IOException {
            stream.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    /**
     * The session of one flow: appends its messages to the file, keeping it a valid JSON array or
     * XML document. The file is closed when its last session closes.
     */
    static final class FileSession implements ConnectorSession {
        private final OpenFile file;
        private volatile boolean closed;

        FileSession(OpenFile file) {
            this.file = file;
        }

        @Override
        public void send(byte[] payload, Map<String, String> headers) throws IOException {
            if (closed) {
                throw new IOException("File is closed");
            }
            file.append(payload);
        }

        @Override
        public boolean isHealthy() {
            return !closed;
        }

        @Override
        public void close() throws IOException {
            boolean last;
            synchronized (OPEN_FILES) {
                if (closed) {
                    return;
                }
                closed = true;
                file.sessions--;
                last = file.sessions == 0;
                if (last) {
                    OPEN_FILES.remove(file.key);
                }
            }
            if (last) {
                file.finish();
            }
        }
    }
}
