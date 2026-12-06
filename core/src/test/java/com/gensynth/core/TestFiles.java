package com.gensynth.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;

/**
 * Finds the files written by File Output, whose names end with the date they were created
 * ({@code Sensor_2026-11-30_21-05-12.json}).
 */
public final class TestFiles {

    private TestFiles() {
    }

    /**
     * @param folder    the folder of the file
     * @param name      the file name without the date, e.g. {@code Sensor}
     * @param extension the extension with its dot, e.g. {@code .json}
     * @return the only file of the folder named {@code <name>_<date><extension>}
     */
    public static Path dated(Path folder, String name, String extension) throws IOException {
        String pattern = java.util.regex.Pattern.quote(name)
            + "_\\d{4}-\\d{2}-\\d{2}_\\d{2}-\\d{2}-\\d{2}(_\\d+)?" + java.util.regex.Pattern.quote(extension);
        List<Path> files;
        try (Stream<Path> entries = Files.list(folder)) {
            files = entries.filter(file -> file.getFileName().toString().matches(pattern)).toList();
        }
        assertEquals("files named " + name + "_<date>" + extension + " in " + folder, 1, files.size());
        return files.get(0);
    }
}
