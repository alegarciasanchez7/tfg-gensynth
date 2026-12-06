package com.gensynth.core.recording;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipException;

/**
 * An opened recording, ready for the replay.
 *
 * Opening reads the {@code .gsrec} file once: its message lines are copied, uncompressed, to a
 * cache file, and the position, time, flow, output and result of each message are kept in
 * arrays (about 30 bytes per message). Any message can then be read without uncompressing the
 * file again, and filtering by flow or result needs no parsing. {@link #close()} deletes the
 * cache file. A file without footer (closed abruptly) opens up to its last complete line.
 */
public final class RecordingIndex implements AutoCloseable {

    private final Path file;
    private final Path cache;
    private final RecordingCodec codec;
    private final ObjectNode header;
    private final JsonNode footer;
    private final RandomAccessFile reader;

    private final int size;
    private final long[] offsets;
    private final long[] times;
    private final int[] flows;
    private final int[] outputs;
    private final byte[] results;
    private final List<String> flowIds;
    private final List<String> outputIds;
    private final int[] resultCounts;
    private final int[] flowCounts;

    private RecordingIndex(Path file, Path cache, RecordingCodec codec, Builder built) throws IOException {
        this.file = file;
        this.cache = cache;
        this.codec = codec;
        this.header = built.header;
        this.footer = built.footer;
        this.size = built.size;
        this.offsets = Arrays.copyOf(built.offsets, size + 1);
        this.offsets[size] = built.cacheLength;
        this.times = Arrays.copyOf(built.times, size);
        this.flows = Arrays.copyOf(built.flows, size);
        this.outputs = Arrays.copyOf(built.outputs, size);
        this.results = Arrays.copyOf(built.results, size);
        this.flowIds = Collections.unmodifiableList(built.flowIds);
        this.outputIds = Collections.unmodifiableList(built.outputIds);
        this.resultCounts = built.resultCounts;
        this.flowCounts = Arrays.copyOf(built.flowCounts, built.flowIds.size());
        this.reader = new RandomAccessFile(cache.toFile(), "r");
    }

    /**
     * Opens a recording.
     *
     * @param file     the {@code .gsrec} file
     * @param cacheDir folder for the uncompressed copy (created if missing)
     * @param codec    the line codec
     * @return the opened recording
     * @throws IllegalArgumentException if the file is not a valid GenSynth recording
     * @throws IOException              if it cannot be read or the cache written
     */
    public static RecordingIndex open(Path file, Path cacheDir, RecordingCodec codec) throws IOException {
        if (!RecordingFormat.hasExtension(String.valueOf(file.getFileName()))) {
            throw new IllegalArgumentException("Not a GenSynth recording: expected a " + RecordingFormat.EXTENSION + " file");
        }
        Files.createDirectories(cacheDir);
        Path cache = Files.createTempFile(cacheDir, "replay-", ".jsonl");
        try {
            Builder built = new Builder(codec);
            try (InputStream in = gunzip(file);
                 OutputStream out = new BufferedOutputStream(Files.newOutputStream(cache), 64 * 1024)) {
                built.read(in, out);
            }
            if (built.header == null) {
                throw new IllegalArgumentException("Not a GenSynth recording: the file is empty");
            }
            return new RecordingIndex(file, cache, codec, built);
        } catch (IOException | RuntimeException ex) {
            Files.deleteIfExists(cache);
            throw ex;
        }
    }

    private static InputStream gunzip(Path file) throws IOException {
        InputStream raw = Files.newInputStream(file);
        try {
            // Not wrapped in a BufferedInputStream: it would lose the last flushed bytes of an unfinished file
            return new GZIPInputStream(raw, 64 * 1024);
        } catch (ZipException | EOFException ex) {
            raw.close();
            throw new IllegalArgumentException("Not a GenSynth recording: the file is not compressed with gzip", ex);
        }
    }

    /** @return the recording file */
    public Path file() {
        return file;
    }

    /** @return the header line (outputs without passwords) */
    public ObjectNode header() {
        return header;
    }

    /** @return the footer line, or null when the file was not closed properly */
    public JsonNode footer() {
        return footer;
    }

    /** @return number of messages */
    public int size() {
        return size;
    }

    /**
     * @param index position of a message, from 0 (its order {@code n} is {@code index + 1})
     * @return when it was received, in epoch milliseconds
     */
    public long time(int index) {
        return times[index];
    }

    /**
     * @param index position of a message, from 0
     * @return its flow id
     */
    public String flowId(int index) {
        return flowIds.get(flows[index]);
    }

    /**
     * @param index position of a message, from 0
     * @return its output id
     */
    public String outputId(int index) {
        return outputIds.get(outputs[index]);
    }

    /**
     * @param index position of a message, from 0
     * @return its result
     */
    public RecordedResult result(int index) {
        return RecordedResult.values()[results[index]];
    }

    /**
     * @param result a result
     * @return how many messages of the recording have it
     */
    public int count(RecordedResult result) {
        return resultCounts[result.ordinal()];
    }

    /**
     * @return the messages of each flow, by flow id, in order of first appearance
     */
    public Map<String, Integer> flowCounts() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (int i = 0; i < flowIds.size(); i++) {
            counts.put(flowIds.get(i), flowCounts[i]);
        }
        return counts;
    }

    /**
     * @param index position of a message, from 0
     * @return milliseconds since the message before it (0 for the first one)
     */
    public long sincePrevious(int index) {
        return index == 0 ? 0 : Math.max(0, times[index] - times[index - 1]);
    }

    /**
     * The messages over time: the recording split into equal intervals, with the messages and
     * the failed ones of each.
     *
     * @param maxBins most intervals (at least 1)
     * @return the timeline; no intervals when the recording has no messages
     */
    public RecordingTimeline timeline(int maxBins) {
        if (size == 0) {
            return new RecordingTimeline(0, 1, List.of(), List.of());
        }
        long start = times[0];
        long span = Math.max(1, times[size - 1] - start + 1);
        long binMs = Math.max(1, (span + maxBins - 1) / Math.max(1, maxBins));
        int bins = (int) Math.min(maxBins, (span + binMs - 1) / binMs);
        int[] total = new int[bins];
        int[] failed = new int[bins];
        for (int i = 0; i < size; i++) {
            int bin = (int) Math.min(bins - 1L, Math.max(0, times[i] - start) / binMs);
            total[bin]++;
            if (results[i] == RecordedResult.FAILED.ordinal()) {
                failed[bin]++;
            }
        }
        return new RecordingTimeline(start, binMs, Arrays.stream(total).boxed().toList(),
            Arrays.stream(failed).boxed().toList());
    }

    /** @return the distinct flow ids, in order of first appearance */
    public List<String> flowIds() {
        return flowIds;
    }

    /** @return the distinct output ids, in order of first appearance */
    public List<String> outputIds() {
        return outputIds;
    }

    /**
     * @param index position of a message, from 0
     * @return the whole message
     * @throws IOException if the cache cannot be read
     */
    public synchronized RecordedMessage message(int index) throws IOException {
        long start = offsets[index];
        int length = (int) (offsets[index + 1] - start - 1);
        byte[] line = new byte[length];
        reader.seek(start);
        reader.readFully(line);
        return codec.decode(codec.parse(line));
    }

    /**
     * @param index   position of a message, from 0
     * @param flowIds flows to keep (null or empty = all)
     * @param kept    results to keep (null or empty = all)
     * @return true if the message passes both filters
     */
    public boolean matches(int index, Set<String> flowIds, Set<RecordedResult> kept) {
        boolean flowOk = flowIds == null || flowIds.isEmpty() || flowIds.contains(flowId(index));
        boolean resultOk = kept == null || kept.isEmpty() || kept.contains(result(index));
        return flowOk && resultOk;
    }

    /**
     * A page of the feed: the messages from order {@code fromN} on that pass the filters.
     *
     * @param fromN   first order to look at, from 1
     * @param limit   most messages to return
     * @param flowIds flows to keep (null or empty = all)
     * @param kept    results to keep (null or empty = all)
     * @param text    text the message must contain (case-insensitive), or null
     * @return the messages found
     * @throws IOException if the cache cannot be read
     */
    public List<RecordedMessage> page(long fromN, int limit, Set<String> flowIds, Set<RecordedResult> kept,
                                      String text) throws IOException {
        List<RecordedMessage> page = new ArrayList<>();
        String needle = text == null || text.isBlank() ? null : text.toLowerCase(Locale.ROOT);
        for (int i = (int) Math.max(0, fromN - 1); i < size && page.size() < limit; i++) {
            if (!matches(i, flowIds, kept)) {
                continue;
            }
            RecordedMessage message = message(i);
            if (needle == null || (message.text() != null && message.text().toLowerCase(Locale.ROOT).contains(needle))) {
                page.add(message);
            }
        }
        return page;
    }

    /**
     * Counts the messages of a range that pass the filters (no text filter).
     *
     * @param fromN   first order, from 1
     * @param toN     last order
     * @param flowIds flows to keep (null or empty = all)
     * @param kept    results to keep (null or empty = all)
     * @return how many there are
     */
    public int count(long fromN, long toN, Set<String> flowIds, Set<RecordedResult> kept) {
        int count = 0;
        for (int i = (int) Math.max(0, fromN - 1); i < Math.min(size, toN); i++) {
            if (matches(i, flowIds, kept)) {
                count++;
            }
        }
        return count;
    }

    /**
     * Deletes the cache file.
     *
     * @throws IOException if it cannot be deleted
     */
    @Override
    public synchronized void close() throws IOException {
        try {
            reader.close();
        } finally {
            Files.deleteIfExists(cache);
        }
    }

    /** Reads the file once and fills the arrays. */
    private static final class Builder {
        private final RecordingCodec codec;
        private ObjectNode header;
        private JsonNode footer;
        private int size;
        private long cacheLength;
        private long[] offsets = new long[1024];
        private long[] times = new long[1024];
        private int[] flows = new int[1024];
        private int[] outputs = new int[1024];
        private byte[] results = new byte[1024];
        private final List<String> flowIds = new ArrayList<>();
        private final List<String> outputIds = new ArrayList<>();
        private final Map<String, Integer> flowIndex = new HashMap<>();
        private final Map<String, Integer> outputIndex = new HashMap<>();
        private final int[] resultCounts = new int[RecordedResult.values().length];
        private int[] flowCounts = new int[16];
        private int lineNumber;
        private IllegalArgumentException brokenLine;

        Builder(RecordingCodec codec) {
            this.codec = codec;
        }

        void read(InputStream in, OutputStream cacheOut) throws IOException {
            ByteArrayOutputStream line = new ByteArrayOutputStream(1024);
            byte[] buffer = new byte[64 * 1024];
            try {
                int read;
                while ((read = in.read(buffer)) != -1) {
                    int start = 0;
                    for (int i = 0; i < read; i++) {
                        if (buffer[i] == '\n') {
                            line.write(buffer, start, i - start);
                            line(line.toByteArray(), cacheOut);
                            line.reset();
                            start = i + 1;
                        }
                    }
                    line.write(buffer, start, read - start);
                }
            } catch (EOFException ex) {
                // Closed abruptly: what was flushed is readable, an unfinished last line is skipped
                return;
            }
            if (line.size() > 0) {
                line(line.toByteArray(), cacheOut);
            }
        }

        private void line(byte[] bytes, OutputStream cacheOut) throws IOException {
            lineNumber++;
            if (brokenLine != null) {
                // A broken line followed by more lines is not an unfinished last line
                throw brokenLine;
            }
            JsonNode node;
            try {
                node = codec.parse(bytes);
            } catch (IOException ex) {
                if (header == null) {
                    throw new IllegalArgumentException("Not a GenSynth recording: invalid content", ex);
                }
                brokenLine = new IllegalArgumentException("Invalid GenSynth recording: line " + lineNumber + " is not valid JSON", ex);
                return;
            }
            if (header == null) {
                RecordingFormat.validateHeader(node);
                header = (ObjectNode) node;
                return;
            }
            if (RecordingCodec.isFooter(node)) {
                footer = node;
                return;
            }
            if (!node.path("r").isTextual()) {
                throw new IllegalArgumentException("Invalid GenSynth recording: line " + lineNumber + " is not a message");
            }
            grow();
            offsets[size] = cacheLength;
            times[size] = node.path("t").asLong();
            flows[size] = intern(node.path("f").asText(""), flowIds, flowIndex);
            outputs[size] = intern(node.path("o").asText(""), outputIds, outputIndex);
            results[size] = (byte) RecordedResult.fromCode(node.path("r").asText()).ordinal();
            resultCounts[results[size]]++;
            if (flows[size] >= flowCounts.length) {
                flowCounts = Arrays.copyOf(flowCounts, flowCounts.length * 2);
            }
            flowCounts[flows[size]]++;
            size++;
            cacheOut.write(bytes);
            cacheOut.write('\n');
            cacheLength += bytes.length + 1L;
        }

        private static int intern(String id, List<String> ids, Map<String, Integer> index) {
            return index.computeIfAbsent(id, key -> {
                ids.add(key);
                return ids.size() - 1;
            });
        }

        private void grow() {
            if (size + 1 < offsets.length) {
                return;
            }
            int capacity = offsets.length * 2;
            offsets = Arrays.copyOf(offsets, capacity);
            times = Arrays.copyOf(times, capacity);
            flows = Arrays.copyOf(flows, capacity);
            outputs = Arrays.copyOf(outputs, capacity);
            results = Arrays.copyOf(results, capacity);
        }
    }
}
