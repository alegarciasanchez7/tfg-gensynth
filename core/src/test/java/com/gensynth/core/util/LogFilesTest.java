package com.gensynth.core.util;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class LogFilesTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private Path logFile(String name) {
        return temp.getRoot().toPath().resolve("logs").resolve(name);
    }

    @Test
    public void eachSessionIsAddedAtTheEndOfAnAppendingLog() throws Exception {
        Path log = logFile("cli.log");
        try (PrintStream first = LogFiles.openAppending(log)) {
            first.println("first session");
        }
        try (PrintStream second = LogFiles.openAppending(log)) {
            second.println("second session");
        }

        assertEquals(List.of("first session", "second session"), Files.readAllLines(log, StandardCharsets.UTF_8));
    }

    @Test
    public void aNewSessionKeepsOnlyThePreviousOneAside() throws Exception {
        Path log = logFile("desktop.log");
        for (String session : List.of("first", "second", "third")) {
            try (PrintStream stream = LogFiles.openNewSession(log)) {
                stream.println(session + " session");
            }
        }

        assertEquals(List.of("third session"), Files.readAllLines(log, StandardCharsets.UTF_8));
        assertEquals(List.of("second session"),
            Files.readAllLines(log.resolveSibling("desktop.previous.log"), StandardCharsets.UTF_8));
    }

    @Test
    public void theFirstSessionHasNoPreviousLog() throws Exception {
        Path log = logFile("desktop.log");
        try (PrintStream stream = LogFiles.openNewSession(log)) {
            stream.println("only session");
        }

        assertFalse(Files.exists(log.resolveSibling("desktop.previous.log")));
    }

    @Test
    public void thePreviousLogKeepsTheExtension() {
        assertEquals("desktop.previous.log", LogFiles.previousLog(logFile("desktop.log")).getFileName().toString());
        assertEquals("output.previous", LogFiles.previousLog(logFile("output")).getFileName().toString());
    }

    @Test
    public void theTeeWritesTheSameBytesToBothStreams() throws Exception {
        ByteArrayOutputStream console = new ByteArrayOutputStream();
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        try (PrintStream tee = new PrintStream(new LogFiles.TeeOutputStream(console, file), true, StandardCharsets.UTF_8)) {
            tee.print("Ñandú error");
            tee.write('!');
        }

        assertEquals("Ñandú error!", console.toString(StandardCharsets.UTF_8));
        assertEquals("Ñandú error!", file.toString(StandardCharsets.UTF_8));
    }
}
