package com.gensynth.core.recording;

import com.fasterxml.jackson.databind.JsonNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Definition of the GenSynth recording file format (".gsrec").
 *
 * A recording is a gzip-compressed JSON Lines file: one JSON object per line, in UTF-8.
 * <pre>
 * {"format":"gensynth-recording","version":"1.0.0","gensynth":"0.7.0","startedAt":..., "results":["sent","failed"],
 *  "groups":[...], "flows":[...], "outputs":[...], "variables":[...]}
 * {"n":1,"t":1796567412104,"tick":1,"g":"grp-1","f":"flw-1","o":"out-1","r":"S","m":"...","v":{...}}
 * ...
 * {"end":true,"endedAt":...,"messages":2,"sent":2,"failed":0,"dropped":0}
 * </pre>
 * The first line is the header, then one line per recorded message in the order the outputs
 * received them, and an optional footer with the totals. A file without footer (GenSynth closed
 * abruptly) is still readable up to its last complete message. Output passwords are never
 * written: their value is {@code null} and their keys are listed in {@code secretFields}.
 */
public final class RecordingFormat {

    /** File extension of recordings, including the leading dot. */
    public static final String EXTENSION = ".gsrec";

    /** Value of the {@code format} field that identifies a recording. */
    public static final String FORMAT_ID = "gensynth-recording";

    /** Current version of the recording format. */
    public static final String VERSION = "1.0.0";

    private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

    private RecordingFormat() {
    }

    /**
     * @param name file name or path, may be null
     * @return true if the name ends with {@link #EXTENSION} (case-insensitive)
     */
    public static boolean hasExtension(String name) {
        return name != null && name.toLowerCase(Locale.ROOT).endsWith(EXTENSION);
    }

    /**
     * @param path file path chosen by the user
     * @return the path ending with {@link #EXTENSION}
     */
    public static String ensureExtension(String path) {
        return hasExtension(path) ? path : path + EXTENSION;
    }

    /**
     * Proposed file name of a new recording: the project name and the date, like the File Output files.
     *
     * @param projectName name of the project, blank for an unsaved one
     * @param now         when the recording is proposed
     * @return a name such as {@code weather-demo_2026-12-06_18-30-12.gsrec}
     */
    public static String defaultFileName(String projectName, LocalDateTime now) {
        String base = projectName == null || projectName.isBlank() ? "simulation" : projectName.strip();
        base = base.replaceAll("[\\\\/:*?\"<>|]", "_");
        return base + "_" + FILE_DATE.format(now) + EXTENSION;
    }

    /**
     * The first free file for a recording: the path itself or, when it exists, the same name with
     * {@code _2}, {@code _3}… before the extension.
     *
     * @param wanted path chosen by the user, with the extension
     * @return a path that does not exist yet
     */
    public static Path firstFreeFile(Path wanted) {
        if (!Files.exists(wanted)) {
            return wanted;
        }
        String name = wanted.getFileName().toString();
        String base = hasExtension(name) ? name.substring(0, name.length() - EXTENSION.length()) : name;
        Path folder = wanted.toAbsolutePath().getParent();
        for (int copy = 2; ; copy++) {
            Path candidate = folder.resolve(base + "_" + copy + EXTENSION);
            if (!Files.exists(candidate)) {
                return candidate;
            }
        }
    }

    /**
     * Validates the header line of a recording.
     *
     * @param header first line of the file, parsed
     * @throws IllegalArgumentException if it is not a GenSynth recording header
     */
    public static void validateHeader(JsonNode header) {
        if (header == null || !header.isObject() || !FORMAT_ID.equals(header.path("format").asText(null))) {
            throw new IllegalArgumentException("Not a GenSynth recording: missing or unknown 'format' marker");
        }
        if (!header.path("version").isTextual()) {
            throw new IllegalArgumentException("Invalid GenSynth recording: missing 'version'");
        }
        for (String list : new String[] {"groups", "flows", "outputs", "variables", "results"}) {
            if (!header.path(list).isArray()) {
                throw new IllegalArgumentException("Invalid GenSynth recording: '" + list + "' must be an array");
            }
        }
    }
}
