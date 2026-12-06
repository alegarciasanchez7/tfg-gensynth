package com.gensynth.core.recording;

import java.util.List;

/**
 * The messages of a recording over time, in equal intervals.
 *
 * @param startMs when the first interval starts (the first message), in epoch milliseconds
 * @param binMs   length of each interval, in milliseconds
 * @param total   messages of each interval
 * @param failed  failed messages of each interval
 */
public record RecordingTimeline(long startMs, long binMs, List<Integer> total, List<Integer> failed) {

    // Keeps unmodifiable copies of the lists
    public RecordingTimeline {
        total = List.copyOf(total);
        failed = List.copyOf(failed);
    }
}
