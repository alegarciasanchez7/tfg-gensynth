package com.gensynth.core.recording;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gensynth.core.api.IRecorder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Default {@link IRecorder}: one {@link RecordingWriter} per run of the simulation.
 */
public final class Recorder implements IRecorder {

    private final RecordingCodec codec;
    private final LongSupplier clock;
    private final Consumer<IOException> onFailure;

    private volatile RecordingSettings settings;
    private volatile RecordingWriter writer;
    private volatile String lastError;
    private long nextN;

    /**
     * @param codec     the line codec
     * @param clock     current time in epoch milliseconds
     * @param onFailure told when a recording stops because of a write error
     */
    public Recorder(RecordingCodec codec, LongSupplier clock, Consumer<IOException> onFailure) {
        this.codec = codec;
        this.clock = clock;
        this.onFailure = onFailure;
    }

    @Override
    public synchronized void arm(RecordingSettings newSettings) {
        if (writer != null) {
            throw new IllegalStateException("A recording is being written: stop the simulation first");
        }
        settings = newSettings;
        lastError = null;
    }

    @Override
    public synchronized void disarm() {
        if (writer != null) {
            throw new IllegalStateException("A recording is being written: stop the simulation first");
        }
        settings = null;
        lastError = null;
    }

    @Override
    public Optional<RecordingSettings> settings() {
        return Optional.ofNullable(settings);
    }

    @Override
    public synchronized void start(ObjectNode header) throws IOException {
        RecordingSettings armed = settings;
        if (armed == null || writer != null) {
            return;
        }
        ObjectNode full = header.deepCopy();
        full.put("format", RecordingFormat.FORMAT_ID);
        full.put("version", RecordingFormat.VERSION);
        full.put("startedAt", clock.getAsLong());
        ArrayNode results = full.putArray("results");
        Arrays.stream(RecordedResult.values()).filter(armed.results()::contains).forEach(r -> results.add(r.wireValue()));
        Path file = RecordingFormat.firstFreeFile(armed.file());
        lastError = null;
        nextN = 0;
        writer = RecordingWriter.create(file, full, codec, ex -> {
            lastError = ex.getMessage();
            if (onFailure != null) {
                onFailure.accept(ex);
            }
        });
    }

    @Override
    public synchronized Optional<RecordingSummary> stop() throws IOException {
        RecordingWriter open = writer;
        if (open == null) {
            return Optional.empty();
        }
        writer = null;
        try {
            return Optional.of(open.finish(clock.getAsLong()));
        } catch (IOException ex) {
            lastError = ex.getMessage();
            throw ex;
        }
    }

    @Override
    public boolean isRecording() {
        return writer != null;
    }

    @Override
    public boolean wants(RecordedResult result) {
        RecordingSettings armed = settings;
        return writer != null && armed != null && armed.results().contains(result);
    }

    @Override
    public synchronized void record(String groupId, String flowId, String outputId, long tick, RecordedResult result,
                                    String error, String text, Map<String, Object> values) {
        RecordingWriter open = writer;
        if (open == null || !wants(result)) {
            return;
        }
        nextN++;
        open.append(new RecordedMessage(nextN, clock.getAsLong(), tick, groupId, flowId, outputId, result, error,
            text, values));
    }

    @Override
    public RecordingStatus status() {
        RecordingSettings armed = settings;
        RecordingWriter open = writer;
        List<String> results = armed == null ? List.of() : Arrays.stream(RecordedResult.values())
            .filter(armed.results()::contains).map(RecordedResult::wireValue).toList();
        if (open != null) {
            return new RecordingStatus("recording", open.file().toString(), results, open.written(), size(open.file()),
                lastError);
        }
        if (armed != null) {
            return new RecordingStatus("armed", armed.file().toString(), results, 0, 0, lastError);
        }
        return new RecordingStatus("off", null, results, 0, 0, lastError);
    }

    private static long size(Path file) {
        try {
            return Files.size(file);
        } catch (IOException ex) {
            return 0;
        }
    }
}
