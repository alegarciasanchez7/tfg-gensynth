package com.gensynth.core.util;

import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Log files of the command line and of the desktop application. slf4j-simple writes the log to
 * the standard error stream, so a log file is set up by replacing that stream.
 */
public final class LogFiles {

    /** slf4j-simple setting with the file that receives the log (stderr by default). */
    public static final String LOG_FILE_PROPERTY = "org.slf4j.simpleLogger.logFile";
    /** Class that logs a preview of the generated messages at INFO (up to 4 per second and flow). */
    private static final String ENGINE_LOGGER = "com.gensynth.core.ws.UiBridgeWebSocketServer";
    /** Suffix of the copy of the previous session's log, before the extension. */
    private static final String PREVIOUS_SUFFIX = ".previous";

    private LogFiles() {
    }

    /**
     * Adds the date and time to every log line and, when asked, keeps only the warnings and
     * errors of the engine, whose message previews would make a log file grow during a long
     * simulation. slf4j-simple reads its settings once, so this must run before the first logger
     * is created.
     *
     * @param quietEnginePreviews true to leave the message previews out of the log
     */
    public static void configure(boolean quietEnginePreviews) {
        System.setProperty("org.slf4j.simpleLogger.showDateTime", "true");
        System.setProperty("org.slf4j.simpleLogger.dateTimeFormat", "yyyy-MM-dd HH:mm:ss.SSS");
        if (quietEnginePreviews) {
            System.setProperty("org.slf4j.simpleLogger.log." + ENGINE_LOGGER, "warn");
        }
    }

    /**
     * @param logFile the log file, created with its folder if missing
     * @return a stream that writes at the end of the file
     * @throws IOException if the file cannot be opened
     */
    public static PrintStream openAppending(Path logFile) throws IOException {
        Files.createDirectories(logFile.getParent());
        return new PrintStream(new FileOutputStream(logFile.toFile(), true), true, StandardCharsets.UTF_8);
    }

    /**
     * Starts the log of a new session: the log of the previous session is kept next to it, with
     * {@code .previous} before the extension ({@code desktop.log} becomes
     * {@code desktop.previous.log}), so the file never grows over more than one session. When the
     * previous log cannot be moved (another running instance keeps it open on Windows), the new
     * session is added at its end instead.
     *
     * @param logFile the log file, created with its folder if missing
     * @return a stream that writes the new session
     * @throws IOException if the file cannot be opened
     */
    public static PrintStream openNewSession(Path logFile) throws IOException {
        Files.createDirectories(logFile.getParent());
        if (Files.exists(logFile)) {
            try {
                Files.move(logFile, previousLog(logFile), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                return openAppending(logFile);
            }
        }
        return new PrintStream(new FileOutputStream(logFile.toFile(), false), true, StandardCharsets.UTF_8);
    }

    /**
     * @param logFile a log file
     * @return the file that keeps the previous session of that log
     */
    public static Path previousLog(Path logFile) {
        String name = logFile.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String previous = dot > 0
            ? name.substring(0, dot) + PREVIOUS_SUFFIX + name.substring(dot)
            : name + PREVIOUS_SUFFIX;
        return logFile.resolveSibling(previous);
    }

    /**
     * Copies everything written to the standard error into a new session of the log file: the
     * log of slf4j-simple and whatever the JVM or a library prints there (such as an uncaught
     * exception). The standard error keeps showing it, so a start from a terminal still shows the
     * log. Nothing changes when slf4j-simple already writes to a file of its own.
     *
     * @param logFile the log file (see {@link #openNewSession(Path)})
     * @return the log file, or null when it was not set up (it cannot be created, or a log file
     *         is already configured)
     */
    // The log is being set up here, so the standard error is the only place to report it
    @SuppressWarnings("java:S106")
    public static Path copyStandardErrorTo(Path logFile) {
        if (System.getProperty(LOG_FILE_PROPERTY) != null) {
            return null;
        }
        try {
            PrintStream file = openNewSession(logFile);
            System.setErr(new PrintStream(new TeeOutputStream(System.err, file), true, StandardCharsets.UTF_8));
            return logFile;
        } catch (IOException e) {
            // Keep the standard error alone rather than failing to start
            System.err.println("Cannot write the log file " + logFile + ": " + e.getMessage());
            return null;
        }
    }

    /** Writes the same bytes to two streams. */
    static final class TeeOutputStream extends OutputStream {
        private final OutputStream first;
        private final OutputStream second;

        TeeOutputStream(OutputStream first, OutputStream second) {
            this.first = first;
            this.second = second;
        }

        @Override
        public void write(int b) throws IOException {
            first.write(b);
            second.write(b);
        }

        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            first.write(bytes, offset, length);
            second.write(bytes, offset, length);
        }

        @Override
        public void flush() throws IOException {
            first.flush();
            second.flush();
        }

        @Override
        public void close() throws IOException {
            try {
                first.close();
            } finally {
                second.close();
            }
        }
    }
}
