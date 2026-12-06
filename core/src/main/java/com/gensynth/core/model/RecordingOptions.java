package com.gensynth.core.model;

import com.gensynth.core.recording.RecordedResult;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Set;

/**
 * Recording asked for on the command line ({@code start <file> --record}).
 *
 * @param file    the {@code .gsrec} file, or null for one with the project name and the date in
 *                the {@code recordings} folder of the output folder
 * @param results the message results to keep
 */
public record RecordingOptions(Path file, Set<RecordedResult> results) {

    /**
     * Uses sent and failed messages when no result is given.
     */
    public RecordingOptions {
        results = results == null || results.isEmpty()
            ? EnumSet.of(RecordedResult.SENT, RecordedResult.FAILED) : Set.copyOf(results);
    }
}
