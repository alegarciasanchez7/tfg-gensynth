package com.gensynth.core.desktop;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.JOptionPane;
import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Logs the errors no code catches and, while the window is not working yet, tells the user and
 * closes the application. Without it, an error while the window opens (on the Swing thread, where
 * the start sequence cannot see it) left the process running with no window and no message.
 * Once the interface has loaded, errors are only logged, as before.
 */
public final class StartupFailureHandler implements Thread.UncaughtExceptionHandler {

    private static final Logger logger = LoggerFactory.getLogger(StartupFailureHandler.class);

    private final Consumer<Throwable> onStartupFailure;
    private final AtomicBoolean windowReady = new AtomicBoolean();
    private final AtomicBoolean reported = new AtomicBoolean();

    /**
     * @param onStartupFailure called once, with the first error that happens before the window is
     *                         ready
     */
    StartupFailureHandler(Consumer<Throwable> onStartupFailure) {
        this.onStartupFailure = onStartupFailure;
    }

    /**
     * Installs the handler for every thread of the application.
     *
     * @param logFile log file to point the user to, or null when there is none
     * @return the installed handler, to tell it when the window is ready
     */
    public static StartupFailureHandler install(Path logFile) {
        StartupFailureHandler handler = new StartupFailureHandler(error -> reportAndExit(error, logFile));
        Thread.setDefaultUncaughtExceptionHandler(handler);
        return handler;
    }

    /** Marks the window as working (its interface has loaded): later errors are only logged. */
    public void markWindowReady() {
        windowReady.set(true);
    }

    @Override
    public void uncaughtException(Thread thread, Throwable error) {
        logger.error("Uncaught error in thread {}", thread.getName(), error);
        if (!windowReady.get() && reported.compareAndSet(false, true)) {
            onStartupFailure.accept(error);
        }
    }

    /**
     * Tells the user that the window could not open and where the log is, then closes the
     * application with an error code.
     *
     * @param error   the cause
     * @param logFile log file to point the user to, or null when there is none
     */
    public static void reportAndExit(Throwable error, Path logFile) {
        if (!GraphicsEnvironment.isHeadless()) {
            try {
                FirstRunWindow.runOnSwingThread(() -> JOptionPane.showMessageDialog(null, message(error, logFile),
                    "GenSynth", JOptionPane.ERROR_MESSAGE));
            } catch (RuntimeException e) {
                logger.error("Could not show the startup error", e);
            }
        }
        // From another thread: the shutdown hooks may need the Swing thread this may be running on
        Thread exit = new Thread(() -> System.exit(1), "gensynth-startup-failure-exit");
        exit.start();
    }

    /**
     * @param error   the cause
     * @param logFile log file, or null when there is none
     * @return the text of the error dialog
     */
    static String message(Throwable error, Path logFile) {
        StringBuilder text = new StringBuilder("GenSynth could not open its window and will close.\n\n")
            .append("Details: ").append(error);
        if (logFile != null) {
            text.append("\n\nThe full error is in the log file:\n").append(logFile)
                .append("\n\nPlease attach it when you report the problem.");
        }
        return text.toString();
    }
}
