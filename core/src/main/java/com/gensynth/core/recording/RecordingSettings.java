package com.gensynth.core.recording;

import java.nio.file.Path;
import java.util.Set;

/**
 * What the user chose before START.
 *
 * @param file    the {@code .gsrec} file to write (a free name is chosen if it exists)
 * @param results which message results to keep (at least one)
 */
public record RecordingSettings(Path file, Set<RecordedResult> results) {

    /**
     * Checks the settings.
     */
    public RecordingSettings {
        if (file == null) {
            throw new IllegalArgumentException("Choose the file of the recording");
        }
        if (results == null || results.isEmpty()) {
            throw new IllegalArgumentException("Choose at least one kind of message to record: sent, failed or dropped");
        }
        results = Set.copyOf(results);
    }
}
