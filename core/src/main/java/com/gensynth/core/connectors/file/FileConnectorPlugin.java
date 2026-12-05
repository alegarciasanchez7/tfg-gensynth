package com.gensynth.core.connectors.file;

import com.gensynth.plugin.api.ConnectorConfig;
import com.gensynth.plugin.api.ConnectorContext;
import com.gensynth.core.connectors.runtime.CoreSetFields;
import com.gensynth.core.connectors.runtime.FileTarget;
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
 *
 * Two settings are not fields: the Core sets them when it opens the session. {@code format}
 * (json, xml, csv or txt) follows the flow's message format; {@value #SHARED_OUTPUT} is on for a
 * shared output, whose file goes straight into the output directory, without a group sub-folder,
 * since the flows that write it may be of any group (the Core keeps one session for all of them).
 *
 * A file, named by its path without the date, can only be open in one session at a time: names
 * that sanitize to the same file ("Sensor 1" and "Sensor_1"), two flows with the same File name or
 * two groups mapped to the same folder would otherwise interleave their messages in one file by
 * mistake, so the second flow fails to start. A CSV file keeps the columns of its first line: a
 * message with another number of columns is not written.
 */
public class FileConnectorPlugin implements ConnectorPlugin, CoreSetFields {

    private static final Logger LOGGER = LoggerFactory.getLogger(FileConnectorPlugin.class);

    private static final ConnectorInfo INFO = new ConnectorInfo(
        "file", "File Output", "1.0.0", "Writes the messages of the flow to a local file.");

    /** Key of the file format setting (json, xml, csv or txt). */
    public static final String FORMAT = "format";

    /** Key of the setting the Core turns on for a shared output: no group sub-folder. */
    public static final String SHARED_OUTPUT = "sharedOutput";

    private static final List<ConnectorField> FIELDS = List.of(
        // Set by the Core from the flow's message format, so it is not shown (see coreSetFields)
        ConnectorField.select(FORMAT,
                ConnectorField.Option.of("json", "JSON array"),
                ConnectorField.Option.of("txt", "Text (one message per line)"),
                ConnectorField.Option.of("xml", "XML dataset"),
                ConnectorField.Option.of("csv", "CSV (one message per line)"))
            .label("File format"),
        // Set by the Core for shared outputs, so it is not shown either
        ConnectorField.bool(SHARED_OUTPUT).label("Shared output"),
        ConnectorField.text("outputDir")
            .label("Output directory")
            .placeholder("Session folder")
            .tooltip("Folder for the file. Leave empty to use the folder of the current simulation session "
                + "(OUTPUT_FILES_<date>, inside the Output folder of Settings). A flow's own file goes in a "
                + "sub-folder with the group name; a shared output's file does not."),
        ConnectorField.text("fileName")
            .label("File name")
            .placeholder("Flow name")
            .tooltip("File name without extension. The date and time the file is created and the extension, "
                + "which follows the Message Format, are added: Sensor_2026-11-30_21-05-12.json. "
                + "Leave empty to use the name of the flow (or of the shared output).")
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
        return Set.of(FORMAT, SHARED_OUTPUT);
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
     * Files open by a session, by {@link #fileKey(Path)} of the file as the settings name it
     * (without the date), shared by every instance so that no two sessions write to the same
     * file. Guarded by itself; a file is removed when its session closes.
     */
    private static final Map<String, FileSession> OPEN_FILES = new HashMap<>();

    @Override
    public ConnectorSession connect(ConnectorConfig config, ConnectorContext context) throws IOException {
        String format = config.getString(FORMAT, "json");
        boolean shared = config.getBoolean(SHARED_OUTPUT, false);
        String baseDir = config.getString("outputDir",
            context.outputDirectory() == null || context.outputDirectory().isBlank() ? "OUTPUT_FILES" : context.outputDirectory());
        Path directory = shared ? Paths.get(baseDir) : Paths.get(baseDir).resolve(sanitize(context.groupName(), "group"));
        String fileName = sanitize(config.getString("fileName", context.flowName()), "flow");
        // The file as named by the settings, without the date: two sessions naming the same one collide
        Path named = directory.resolve(fileName + extension(format)).toAbsolutePath().normalize();

        String key = fileKey(named);
        synchronized (OPEN_FILES) {
            FileSession open = OPEN_FILES.get(key);
            if (open != null) {
                throw new IOException(fileInUseMessage(open.file));
            }
            // Registered only once open, so a failed open never keeps the file taken
            Files.createDirectories(directory);
            Path file = datedFile(directory.toAbsolutePath().normalize(), fileName, extension(format));
            LOGGER.info("File connector writing to {}", file);
            OutputStream stream = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            FileSession session = new FileSession(stream, format, key, file);
            OPEN_FILES.put(key, session);
            return session;
        }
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
     * Error raised when a flow targets a file that another running flow already writes.
     *
     * @param file the absolute path of the file
     * @return the user-facing message
     */
    public static String fileInUseMessage(Path file) {
        return "File \"" + file + "\" is already used by another flow; give this flow a different name or File name";
    }

    /**
     * Error raised when a CSV message does not have the columns of the file.
     *
     * @param file     the file
     * @param columns  the columns of the message
     * @param expected the columns of the first line of the file
     * @return the user-facing message
     */
    public static String csvColumnsMessage(Path file, int columns, int expected) {
        return "Message not written: it has " + columns + " CSV columns, but the file \"" + file + "\" has "
            + expected + "; every line of a CSV file needs the same columns";
    }

    /**
     * Registry key of a file: its absolute, normalized path, compared ignoring case because the
     * default file systems of Windows and macOS do not tell "Sensor" and "sensor" apart.
     */
    private static String fileKey(Path file) {
        return file.toString().toLowerCase(Locale.ROOT);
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
     * Appends messages to an open file, keeping it a valid JSON array or XML document. Sends are
     * synchronized, so a session the Core shares between flows writes whole messages.
     */
    static final class FileSession implements ConnectorSession, FileTarget {
        private final OutputStream stream;
        private final String format;
        private final String key;
        private final Path file;
        private boolean first = true;
        private boolean closed;
        private long written;
        /** Columns of the first CSV message (0 until it is written). */
        private int csvColumns;

        FileSession(OutputStream stream, String format, String key, Path file) {
            this.stream = stream;
            this.format = format;
            this.key = key;
            this.file = file;
        }

        @Override
        public synchronized void send(byte[] payload, Map<String, String> headers) throws IOException {
            if (closed) {
                throw new IOException("File is closed");
            }
            if ("csv".equals(format)) {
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
            written++;
        }

        @Override
        public synchronized boolean isHealthy() {
            return !closed;
        }

        @Override
        public Path file() {
            return file;
        }

        @Override
        public synchronized long messagesWritten() {
            return written;
        }

        @Override
        public void close() throws IOException {
            synchronized (this) {
                if (closed) {
                    return;
                }
                closed = true;
            }
            try {
                synchronized (this) {
                    if (first) {
                        if ("json".equals(format)) write("[]");
                        else if ("xml".equals(format)) write("<dataset></dataset>");
                    } else {
                        if ("json".equals(format)) write("\n]");
                        else if ("xml".equals(format)) write("\n</dataset>");
                        else write("\n");
                    }
                }
            } finally {
                try {
                    stream.close();
                } finally {
                    synchronized (OPEN_FILES) {
                        OPEN_FILES.remove(key);
                    }
                }
            }
        }

        private void write(String text) throws IOException {
            stream.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }
}
