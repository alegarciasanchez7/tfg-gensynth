package com.gensynth.core.api;

import com.gensynth.core.recording.RecordingIndex;
import com.gensynth.core.recording.ReplayAnalysis;
import com.gensynth.core.recording.ReplayPage;
import com.gensynth.core.recording.ReplayQuery;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;

/**
 * Replay mode: one recording ({@code .gsrec}) open at a time, read page by page.
 *
 * While a recording is open the simulation cannot start: the replay owns the outputs.
 */
public interface IReplayService {

    /**
     * Opens a recording, closing the one open before.
     *
     * @param file the {@code .gsrec} file
     * @return the opened recording
     * @throws IllegalArgumentException if the file is not a valid GenSynth recording
     * @throws IOException              if it cannot be read
     */
    RecordingIndex open(Path file) throws IOException;

    /**
     * @return the open recording, if any
     */
    Optional<RecordingIndex> current();

    /**
     * @return true while a recording is open
     */
    default boolean isOpen() {
        return current().isPresent();
    }

    /**
     * Closes the open recording, if any, and deletes its cache.
     */
    void close();

    /**
     * A page of the messages that pass the filters of the query.
     *
     * @param query the filters and the rows wanted
     * @return the rows and how many messages pass the filters
     * @throws IllegalStateException if no recording is open
     * @throws IOException           if the recording cannot be read
     */
    ReplayPage page(ReplayQuery query) throws IOException;

    /**
     * The Analysis of a range of the open recording, for some of its flows. Reads every message
     * of the range (seconds for millions of them); the last one is kept, so asking again for the
     * same range and flows costs nothing.
     *
     * @param fromN   first message, from 1
     * @param toN     last message (past the end = the last one)
     * @param flowIds flows to take (empty = all)
     * @return the analysis
     * @throws IllegalStateException if no recording is open
     * @throws IOException           if the recording cannot be read
     */
    ReplayAnalysis analysis(long fromN, long toN, Set<String> flowIds) throws IOException;
}
