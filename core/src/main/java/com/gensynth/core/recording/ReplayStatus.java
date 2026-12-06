package com.gensynth.core.recording;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Progress of a replay.
 *
 * @param state      {@code idle}, {@code starting}, {@code running}, {@code paused}, {@code finished},
 *                   {@code stopped} or {@code error}
 * @param pass       pass being sent, from 1 (0 before the first)
 * @param passes     passes asked for; null = until stopped
 * @param fromN      first message of the range
 * @param toN        last message of the range
 * @param perPass    messages sent in each pass
 * @param currentN   order of the last message sent (0 before the first)
 * @param sent       messages sent in all the passes
 * @param failed     messages that could not be sent
 * @param perSecond  messages per second lately
 * @param outputDir  folder of the files written by File Output outputs, or null
 * @param error      why the replay stopped, or the last send error; null when none
 */
public record ReplayStatus(String state, int pass, Integer passes, long fromN, long toN, long perPass,
                           long currentN, long sent, long failed, double perSecond, String outputDir, String error) {

    /** No replay has run yet. */
    public static final ReplayStatus IDLE = new ReplayStatus("idle", 0, 1, 0, 0, 0, 0, 0, 0, 0, null, null);

    /**
     * @return true while the replay sends or is paused
     */
    public boolean isActive() {
        return "starting".equals(state) || "running".equals(state) || "paused".equals(state);
    }

    /**
     * @return the payload of REPLAY_STATUS
     */
    public Map<String, Object> toPayload() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("state", state);
        payload.put("pass", pass);
        payload.put("passes", passes);
        payload.put("fromN", fromN);
        payload.put("toN", toN);
        payload.put("perPass", perPass);
        payload.put("currentN", currentN);
        payload.put("sent", sent);
        payload.put("failed", failed);
        payload.put("perSecond", Math.round(perSecond * 10) / 10.0);
        payload.put("outputDir", outputDir);
        payload.put("error", error);
        return payload;
    }
}
