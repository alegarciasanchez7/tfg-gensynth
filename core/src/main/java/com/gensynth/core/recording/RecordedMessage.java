package com.gensynth.core.recording;

import java.util.Map;

/**
 * One message of a recording.
 *
 * @param n        order of the message in the whole recording, from 1
 * @param time     when the output received it, in epoch milliseconds
 * @param tick     global tick it belongs to
 * @param groupId  its group
 * @param flowId   its flow
 * @param outputId the output it was sent to
 * @param result   what happened to it
 * @param error    why it failed, or null
 * @param text     the exact text sent, or null when it could not be generated
 * @param values   the value of each variable of the message by name (JSON values: numbers, text,
 *                 booleans, lists and maps), never null
 */
public record RecordedMessage(long n, long time, long tick, String groupId, String flowId, String outputId,
                              RecordedResult result, String error, String text, Map<String, Object> values) {

    /**
     * Normalises a missing value map to an empty one.
     */
    public RecordedMessage {
        values = values == null ? Map.of() : values;
    }

    /**
     * @param newN the order in the recording
     * @return the same message with another order
     */
    public RecordedMessage withN(long newN) {
        return new RecordedMessage(newN, time, tick, groupId, flowId, outputId, result, error, text, values);
    }
}
