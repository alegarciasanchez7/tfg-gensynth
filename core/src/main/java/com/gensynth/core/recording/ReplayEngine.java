package com.gensynth.core.recording;

import com.fasterxml.jackson.databind.JsonNode;
import com.gensynth.core.api.IReplayEngine;
import com.gensynth.plugin.api.ConnectorContext;
import com.gensynth.plugin.api.ConnectorSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Sends the messages of a recording again, on a thread of its own (the simulation clock is not
 * used).
 *
 * Each message goes to its output with the exact bytes recorded, in the order of the recording.
 * At the original pace, message i leaves at {@code start + (t_i - t_first) / factor}: the times
 * are absolute, so a slow output delays only the messages it holds up and the replay catches up
 * at once; it never accumulates pauses. A fixed rate sends message k at {@code start + k / rate},
 * and Max sends without waiting. Each output is opened once for all the passes, so File Output
 * writes every pass to the same file. A message that cannot be sent counts as failed and the
 * replay goes on, as in the simulation.
 */
public final class ReplayEngine implements IReplayEngine {

    /** Headers of every message, as the simulation sends them. */
    public static final Map<String, String> HEADERS = Map.of("content-type", "application/json");

    /** Group name given to the connectors of a replay. */
    public static final String REPLAY_GROUP = "Replay";

    private static final Logger logger = LoggerFactory.getLogger(ReplayEngine.class);
    private static final String FILE_TECHNOLOGY = "file";
    private static final long MAX_SLEEP_NANOS = TimeUnit.MILLISECONDS.toNanos(50);
    private static final long STOP_WAIT_MS = 5_000;
    private static final long RATE_WINDOW_NANOS = TimeUnit.MILLISECONDS.toNanos(500);

    /**
     * Opens the session of an output.
     */
    @FunctionalInterface
    public interface OutputOpener {
        /**
         * @param technology connector id
         * @param config     settings of the output
         * @param context    name of the output, group and output folder
         * @return the open session
         * @throws Exception if it cannot open
         */
        @SuppressWarnings("java:S112")
        ConnectorSession open(String technology, Map<String, Object> config, ConnectorContext context) throws Exception;
    }

    /** One output of the recording, with the settings the replay uses. */
    private record OutputSpec(String id, String name, String technology, Map<String, Object> config) {
    }

    private final OutputOpener opener;
    private final ReplayClock clock;
    private final Consumer<ReplayStatus> onChange;
    private final Object lock = new Object();

    // Guarded by lock
    private ReplayStatus status = ReplayStatus.IDLE;
    private boolean paused;
    private boolean stopRequested;
    private Thread worker;

    // Written by the worker only, read by status()
    private final AtomicLong sent = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();
    private final AtomicLong currentN = new AtomicLong();
    private final AtomicInteger pass = new AtomicInteger();
    private final AtomicReference<String> lastError = new AtomicReference<>();
    private long rateSampleNanos;
    private long rateSampleCount;
    private double perSecond;

    /**
     * @param opener   opens the session of an output
     * @param clock    the time (the system clock outside tests)
     * @param onChange told every time the state changes (started, pass, paused, finished)
     */
    public ReplayEngine(OutputOpener opener, ReplayClock clock, Consumer<ReplayStatus> onChange) {
        this.opener = opener;
        this.clock = clock;
        this.onChange = onChange;
    }

    @Override
    public void start(RecordingIndex index, ReplayRequest request, String outputDir) {
        long toN = Math.min(request.toN(), index.size());
        int perPass = index.count(request.fromN(), toN, request.flowIds(), request.results());
        if (perPass == 0) {
            throw new IllegalArgumentException("Nothing to replay: no message of the range passes the flows and results chosen");
        }
        Map<String, OutputSpec> outputs = outputsUsed(index, request, toN);
        Thread starting;
        synchronized (lock) {
            if (status.isActive()) {
                throw new IllegalStateException("A replay is already running: stop it first");
            }
            paused = false;
            stopRequested = false;
            sent.set(0);
            failed.set(0);
            currentN.set(0);
            pass.set(0);
            lastError.set(null);
            perSecond = 0;
            rateSampleNanos = clock.nanoTime();
            rateSampleCount = 0;
            status = new ReplayStatus("starting", 0, request.passes(), request.fromN(), toN, perPass, 0, 0, 0, 0, outputDir, null);
            worker = new Thread(() -> run(index, request, toN, outputs, outputDir), "gensynth-replay");
            worker.setDaemon(true);
            starting = worker;
        }
        // Told before the worker runs, so "starting" always comes before "running"
        onChange.accept(status());
        starting.start();
    }

    @Override
    public void pause() {
        synchronized (lock) {
            if (!"running".equals(status.state())) {
                return;
            }
            paused = true;
            status = withState("paused");
        }
        onChange.accept(status());
    }

    @Override
    public void resume() {
        synchronized (lock) {
            if (!paused) {
                return;
            }
            paused = false;
            status = withState("running");
            lock.notifyAll();
        }
        onChange.accept(status());
    }

    @Override
    public void stop() {
        Thread running;
        synchronized (lock) {
            stopRequested = true;
            paused = false;
            lock.notifyAll();
            running = worker;
        }
        if (running == null || running == Thread.currentThread()) {
            return;
        }
        try {
            // The worker checks for the stop at least every 50 ms; interrupt only a send that hangs
            running.join(STOP_WAIT_MS);
            if (running.isAlive()) {
                running.interrupt();
                running.join(STOP_WAIT_MS);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void reset() {
        synchronized (lock) {
            if (status.isActive() || status == ReplayStatus.IDLE) {
                return;
            }
            status = ReplayStatus.IDLE;
            sent.set(0);
            failed.set(0);
            currentN.set(0);
            pass.set(0);
            lastError.set(null);
        }
        onChange.accept(status());
    }

    @Override
    public ReplayStatus status() {
        synchronized (lock) {
            long now = clock.nanoTime();
            long count = sent.get() + failed.get();
            if (status.isActive() && now - rateSampleNanos >= RATE_WINDOW_NANOS) {
                perSecond = (count - rateSampleCount) * 1e9 / (now - rateSampleNanos);
                rateSampleNanos = now;
                rateSampleCount = count;
            } else if (!status.isActive()) {
                perSecond = 0;
            }
            return new ReplayStatus(status.state(), pass.get(), status.passes(), status.fromN(), status.toN(), status.perPass(),
                currentN.get(), sent.get(), failed.get(), perSecond, status.outputDir(),
                "error".equals(status.state()) ? status.error() : lastError.get());
        }
    }

    private ReplayStatus withState(String state) {
        return new ReplayStatus(state, status.pass(), status.passes(), status.fromN(), status.toN(), status.perPass(),
            status.currentN(), status.sent(), status.failed(), 0, status.outputDir(), status.error());
    }

    /**
     * The outputs the messages of the range go to, with their settings: the recorded ones, those
     * given in the request instead, and the file format for File Output.
     *
     * @throws MissingPasswordException if a password was not saved and not given
     */
    private static Map<String, OutputSpec> outputsUsed(RecordingIndex index, ReplayRequest request, long toN) {
        Set<String> used = new LinkedHashSet<>();
        for (int i = (int) request.fromN() - 1; i < toN; i++) {
            if (index.matches(i, request.flowIds(), request.results())) {
                used.add(index.outputId(i));
            }
        }
        Map<String, String> fileFormats = new HashMap<>();
        index.header().path("flows").forEach(flow -> {
            String outputId = flow.path("outputId").asText("");
            String format = flow.path("fileFormat").asText("");
            if (!format.isEmpty()) {
                fileFormats.putIfAbsent(outputId, format);
            }
        });
        Map<String, OutputSpec> outputs = new LinkedHashMap<>();
        for (String id : used) {
            JsonNode recorded = findOutput(index, id);
            String name = recorded.path("name").asText(id);
            String technology = recorded.path("technology").asText(FILE_TECHNOLOGY);
            Map<String, Object> config = new LinkedHashMap<>();
            recorded.path("connectorConfig").properties()
                .forEach(field -> config.put(field.getKey(), plain(field.getValue())));
            Map<String, Object> given = request.outputs().get(id);
            if (given != null) {
                config.putAll(given);
            }
            for (JsonNode secret : recorded.path("secretFields")) {
                if (config.get(secret.asText()) == null) {
                    throw new MissingPasswordException(id, name, secret.asText());
                }
            }
            if (FILE_TECHNOLOGY.equalsIgnoreCase(technology) && fileFormats.containsKey(id)) {
                config.put("format", fileFormats.get(id));
            }
            outputs.put(id, new OutputSpec(id, name, technology, config));
        }
        return outputs;
    }

    private static JsonNode findOutput(RecordingIndex index, String id) {
        for (JsonNode output : index.header().path("outputs")) {
            if (id.equals(output.path("id").asText())) {
                return output;
            }
        }
        throw new IllegalArgumentException("The recording has no output " + id);
    }

    private static Object plain(JsonNode value) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (value.isNumber()) {
            return value.numberValue();
        }
        if (value.isBoolean()) {
            return value.booleanValue();
        }
        return value.isValueNode() ? value.asText() : value.toString();
    }

    private void run(RecordingIndex index, ReplayRequest request, long toN, Map<String, OutputSpec> outputs, String outputDir) {
        Map<String, ConnectorSession> sessions = new HashMap<>();
        String endState = "finished";
        String error = null;
        try {
            for (OutputSpec output : outputs.values()) {
                sessions.put(output.id(), openOutput(output, outputDir));
            }
            setState("running", null);
            for (int next = 1; request.passes() == null || next <= request.passes(); next++) {
                pass.set(next);
                onChange.accept(status());
                if (!sendPass(index, request, toN, sessions)) {
                    endState = "stopped";
                    break;
                }
            }
        } catch (OutputOpenException ex) {
            endState = "error";
            error = ex.getMessage();
        } catch (InterruptedException ex) {
            endState = "stopped";
            Thread.currentThread().interrupt();
        } catch (Exception ex) {
            logger.error("The replay stopped", ex);
            endState = "error";
            error = "The replay stopped: " + ex.getMessage();
        } finally {
            sessions.values().forEach(ReplayEngine::closeQuietly);
            setState(endState, error);
            synchronized (lock) {
                worker = null;
            }
        }
    }

    private ConnectorSession openOutput(OutputSpec output, String outputDir) throws OutputOpenException {
        try {
            return opener.open(output.technology(), output.config(), new ConnectorContext(output.name(), REPLAY_GROUP, outputDir));
        } catch (Exception | LinkageError ex) {
            String reason = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
            throw new OutputOpenException("Output '" + output.name() + "' could not open: " + reason, ex);
        }
    }

    /**
     * Sends the range once.
     *
     * @return false when the replay was stopped
     */
    private boolean sendPass(RecordingIndex index, ReplayRequest request, long toN, Map<String, ConnectorSession> sessions)
        throws Exception {
        ReplaySpeed speed = request.speed();
        long passStart = clock.nanoTime();
        long firstTime = -1;
        long k = 0;
        for (int i = (int) request.fromN() - 1; i < toN; i++) {
            if (!index.matches(i, request.flowIds(), request.results())) {
                continue;
            }
            if (firstTime < 0) {
                firstTime = index.time(i);
            }
            long target;
            if (speed.factor() != null) {
                target = passStart + (long) ((index.time(i) - firstTime) * 1e6 / speed.factor());
            } else if (speed.rate() != null) {
                target = passStart + (long) (k * 1e9 / speed.rate());
            } else {
                target = Long.MIN_VALUE;
            }
            long shift = waitUntil(target);
            if (shift < 0) {
                return false;
            }
            passStart += shift;
            send(index.message(i), sessions);
            k++;
        }
        return !isStopRequested();
    }

    /**
     * Waits until the time of the next message, staying while paused.
     *
     * @param target when to send, or {@link Long#MIN_VALUE} to send now
     * @return how long the replay was paused (to shift the times after it), or -1 when stopped
     */
    private long waitUntil(long target) throws InterruptedException {
        long pausedFor = 0;
        while (true) {
            pausedFor += awaitResume();
            if (isStopRequested()) {
                return -1;
            }
            long remaining = target == Long.MIN_VALUE ? 0 : target + pausedFor - clock.nanoTime();
            if (remaining <= 0) {
                return pausedFor;
            }
            clock.sleepNanos(Math.min(remaining, MAX_SLEEP_NANOS));
        }
    }

    /** @return how long it stayed paused, in nanoseconds */
    private long awaitResume() throws InterruptedException {
        synchronized (lock) {
            if (!paused) {
                return 0;
            }
            long since = clock.nanoTime();
            while (paused && !stopRequested) {
                lock.wait();
            }
            return clock.nanoTime() - since;
        }
    }

    private boolean isStopRequested() {
        synchronized (lock) {
            return stopRequested;
        }
    }

    private void send(RecordedMessage message, Map<String, ConnectorSession> sessions) {
        currentN.set(message.n());
        if (message.text() == null) {
            failed.incrementAndGet();
            lastError.set("Message " + message.n() + " has no text: it could not be generated when recorded");
            return;
        }
        try {
            sessions.get(message.outputId()).send(message.text().getBytes(StandardCharsets.UTF_8), HEADERS);
            sent.incrementAndGet();
        } catch (Exception ex) {
            failed.incrementAndGet();
            lastError.set(ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage());
        }
    }

    private void setState(String state, String error) {
        synchronized (lock) {
            status = new ReplayStatus(state, pass.get(), status.passes(), status.fromN(), status.toN(), status.perPass(),
                currentN.get(), sent.get(), failed.get(), 0, status.outputDir(), error);
        }
        onChange.accept(status());
    }

    private static void closeQuietly(ConnectorSession session) {
        try {
            session.close();
        } catch (Exception ex) {
            if (logger.isWarnEnabled()) {
                logger.warn("A replay output did not close cleanly: {}", ex.getMessage());
            }
        }
    }

    /** An output that could not open: the replay stops before sending. */
    private static final class OutputOpenException extends Exception {
        private static final long serialVersionUID = 1L;

        OutputOpenException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * @return the ids of the outputs a request sends to (for tests and the command line)
     * @param index   the recording
     * @param request the request
     */
    public static List<String> outputIds(RecordingIndex index, ReplayRequest request) {
        return new ArrayList<>(outputsUsed(index, request, Math.min(request.toN(), index.size())).keySet());
    }
}
