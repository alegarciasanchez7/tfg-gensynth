package com.gensynth.core.desktop;

import org.junit.Test;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StartupFailureHandlerTest {

    private final List<Throwable> reported = new ArrayList<>();
    private final StartupFailureHandler handler = new StartupFailureHandler(reported::add);

    @Test
    public void anErrorBeforeTheWindowIsReadyIsReported() {
        IllegalAccessError error = new IllegalAccessError("cannot access class sun.awt.AWTAccessor");

        handler.uncaughtException(Thread.currentThread(), error);

        assertEquals(List.of(error), reported);
    }

    @Test
    public void onlyTheFirstStartupErrorIsReported() {
        IllegalStateException first = new IllegalStateException("first");

        handler.uncaughtException(Thread.currentThread(), first);
        handler.uncaughtException(Thread.currentThread(), new IllegalStateException("second"));

        assertEquals(List.of(first), reported);
    }

    @Test
    public void errorsOnceTheWindowIsReadyAreOnlyLogged() {
        handler.markWindowReady();

        handler.uncaughtException(Thread.currentThread(), new IllegalStateException("later"));

        assertTrue(reported.isEmpty());
    }

    @Test
    public void theMessageNamesTheErrorAndTheLogFile() {
        Path log = Paths.get("logs", "desktop.log");

        String message = StartupFailureHandler.message(new IllegalAccessError("no access"), log);

        assertTrue(message.contains("java.lang.IllegalAccessError: no access"));
        assertTrue(message.contains(log.toString()));
    }

    @Test
    public void theMessageLeavesOutAMissingLogFile() {
        String message = StartupFailureHandler.message(new IllegalStateException("broken"), null);

        assertTrue(message.contains("broken"));
        assertFalse(message.contains("log file"));
    }
}
