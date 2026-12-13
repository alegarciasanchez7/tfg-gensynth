package com.gensynth.core.recording;

import com.gensynth.core.api.IReplayService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Keeps the recording open in replay mode and reads its feed.
 *
 * The rows of the last filters are kept, so scrolling a filtered feed reads only the messages
 * shown; a text search reads the whole recording once per search.
 */
public final class ReplayService implements IReplayService {

    private static final Logger logger = LoggerFactory.getLogger(ReplayService.class);
    private static final String CACHE_GLOB = "replay-*.jsonl";

    private final Path cacheDir;
    private final RecordingCodec codec;
    private RecordingIndex index;
    private ReplayQuery filteredBy;
    private int[] filteredRows;
    /** The last analysis, with the range and flows it was asked for. */
    private AnalysisKey analysedFor;
    private ReplayAnalysis analysis;

    private record AnalysisKey(RecordingIndex index, long fromN, long toN, Set<String> flowIds) {
    }

    /**
     * @param cacheDir folder of the uncompressed copies of the recordings
     * @param codec    the line codec
     */
    public ReplayService(Path cacheDir, RecordingCodec codec) {
        this.cacheDir = cacheDir;
        this.codec = codec;
    }

    @Override
    public synchronized RecordingIndex open(Path file) throws IOException {
        close();
        deleteLeftovers();
        index = RecordingIndex.open(file, cacheDir, codec);
        return index;
    }

    @Override
    public synchronized Optional<RecordingIndex> current() {
        return Optional.ofNullable(index);
    }

    @Override
    public synchronized void close() {
        filteredBy = null;
        filteredRows = null;
        analysedFor = null;
        analysis = null;
        if (index == null) {
            return;
        }
        try {
            index.close();
        } catch (IOException ex) {
            logger.warn("The cache of {} could not be deleted: {}", index.file(), ex.getMessage());
        }
        index = null;
    }

    @Override
    public ReplayAnalysis analysis(long fromN, long toN, Set<String> flowIds) throws IOException {
        AnalysisKey key;
        synchronized (this) {
            if (index == null) {
                throw new IllegalStateException("No recording is open");
            }
            key = new AnalysisKey(index, fromN, Math.min(toN, index.size()), Set.copyOf(flowIds));
            if (key.equals(analysedFor)) {
                return analysis;
            }
        }
        // Outside the lock: the feed keeps reading pages while the analysis runs
        ReplayAnalysis result = RecordingAnalyzer.analyze(key.index(), key.fromN(), key.toN(), key.flowIds());
        synchronized (this) {
            if (key.index().equals(index)) {
                analysedFor = key;
                analysis = result;
            }
        }
        return result;
    }

    @Override
    public synchronized ReplayPage page(ReplayQuery query) throws IOException {
        if (index == null) {
            throw new IllegalStateException("No recording is open");
        }
        int[] rows = query.unfiltered() ? null : rows(query);
        int matched = rows == null ? index.size() : rows.length;
        List<ReplayPage.Row> page = new ArrayList<>();
        for (int row = query.offset(); row < matched && page.size() < query.limit(); row++) {
            int i = rows == null ? row : rows[row];
            page.add(new ReplayPage.Row(index.message(i), index.sincePrevious(i)));
        }
        return new ReplayPage(query.offset(), matched, page);
    }

    /** The positions of the messages that pass the filters, computed once per set of filters. */
    private int[] rows(ReplayQuery query) throws IOException {
        if (filteredRows != null && sameFilters(filteredBy, query)) {
            return filteredRows;
        }
        String needle = query.text() == null ? null : query.text().toLowerCase(Locale.ROOT);
        int[] rows = new int[Math.min(index.size(), 1024)];
        int count = 0;
        for (int i = 0; i < index.size(); i++) {
            if (!index.matches(i, query.flowIds(), query.results())) {
                continue;
            }
            if (needle != null) {
                String text = index.message(i).text();
                if (text == null || !text.toLowerCase(Locale.ROOT).contains(needle)) {
                    continue;
                }
            }
            if (count == rows.length) {
                rows = Arrays.copyOf(rows, rows.length * 2);
            }
            rows[count++] = i;
        }
        filteredBy = query;
        filteredRows = Arrays.copyOf(rows, count);
        return filteredRows;
    }

    private static boolean sameFilters(ReplayQuery a, ReplayQuery b) {
        return a != null && a.flowIds().equals(b.flowIds()) && a.results().equals(b.results())
            && Objects.equals(a.text(), b.text());
    }

    /** Deletes the caches left by a GenSynth that closed abruptly. */
    private void deleteLeftovers() {
        if (!Files.isDirectory(cacheDir)) {
            return;
        }
        try (DirectoryStream<Path> files = Files.newDirectoryStream(cacheDir, CACHE_GLOB)) {
            for (Path file : files) {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException ex) {
                    // In use by another GenSynth (Windows): it deletes it when it closes
                    logger.debug("Replay cache {} not deleted: {}", file, ex.getMessage());
                }
            }
        } catch (IOException ex) {
            logger.debug("Replay caches not cleaned: {}", ex.getMessage());
        }
    }
}
