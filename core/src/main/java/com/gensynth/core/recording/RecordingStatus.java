package com.gensynth.core.recording;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the recorder is doing, as sent to the UI ({@code RECORDING_STATUS}).
 *
 * @param state    {@code off}, {@code armed} or {@code recording}
 * @param path     the chosen file (armed) or the file being written (recording), or null
 * @param results  the results kept
 * @param messages messages written so far
 * @param bytes    size of the file so far
 * @param error    why the last recording stopped, or null
 */
public record RecordingStatus(String state, String path, List<String> results, long messages, long bytes,
                              String error) {

    /**
     * @return the payload of {@code RECORDING_STATUS}
     */
    public Map<String, Object> toPayload() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("state", state);
        payload.put("path", path);
        payload.put("results", results);
        payload.put("messages", messages);
        payload.put("bytes", bytes);
        if (error != null) {
            payload.put("error", error);
        }
        return payload;
    }
}
