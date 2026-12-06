package com.gensynth.core.recording;

import java.util.Map;
import java.util.Set;

/**
 * What to replay: a range of the recording, the flows and results to send, the speed, how many
 * times, and the settings of each output (passwords included, never written anywhere).
 *
 * @param fromN   first message, from 1
 * @param toN     last message (included)
 * @param flowIds flows to send (empty = all)
 * @param results results of the recording to send (empty = all)
 * @param speed   how fast
 * @param passes  how many times to send the range; null = until stopped
 * @param outputs settings of the outputs by id, replacing the recorded ones (missing = recorded)
 */
public record ReplayRequest(long fromN, long toN, Set<String> flowIds, Set<RecordedResult> results,
                            ReplaySpeed speed, Integer passes, Map<String, Map<String, Object>> outputs) {

    // Checks the range and the passes, and normalises missing sets and maps to empty ones
    public ReplayRequest {
        if (fromN < 1 || toN < fromN) {
            throw new IllegalArgumentException("The range must go from message 1 on, and end after it starts");
        }
        if (passes != null && passes < 1) {
            throw new IllegalArgumentException("Repeat at least once");
        }
        if (speed == null) {
            throw new IllegalArgumentException("Choose a speed");
        }
        flowIds = flowIds == null ? Set.of() : Set.copyOf(flowIds);
        results = results == null ? Set.of() : Set.copyOf(results);
        outputs = outputs == null ? Map.of() : Map.copyOf(outputs);
    }
}
