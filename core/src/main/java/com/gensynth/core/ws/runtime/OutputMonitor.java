package com.gensynth.core.ws.runtime;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * What GenSynth has sent, for the live monitor of each output: the last messages of every flow
 * with the time, the tick, the result and the message. It records what the Core publishes, so it
 * works the same for any connector, and never reads the destination back.
 *
 * Bounded: each flow keeps its last {@value #CAPACITY} messages, and a message longer than
 * {@value #MAX_MESSAGE_CHARS} characters is cut. Thread-safe: flows record from their own threads.
 */
public final class OutputMonitor {

    /** Messages kept per flow, and at most per answer. */
    public static final int CAPACITY = 200;
    /** Longest message kept whole. */
    public static final int MAX_MESSAGE_CHARS = 2000;

    /** Result of a message. */
    public enum Result {
        /** Accepted by the connector. */
        SENT,
        /** Generated but lost on purpose by the flow's event loss. */
        DROPPED,
        /** Could not be generated or published. */
        FAILED;

        /** @return the value sent to the UI */
        public String wireValue() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /**
     * One message.
     *
     * @param seq       order among every recorded message
     * @param time      when it was recorded, in epoch milliseconds
     * @param tick      global tick it belongs to
     * @param flowId    the flow
     * @param flowName  name of the flow
     * @param groupName name of its group
     * @param result    what happened to it
     * @param error     why it failed, or null
     * @param message   the message (cut when long), or null when it could not be generated
     * @param truncated whether the message was cut
     */
    public record Entry(long seq, long time, long tick, String flowId, String flowName, String groupName,
                        Result result, String error, String message, boolean truncated) {

        /**
         * @return the entry as sent to the UI
         */
        public Map<String, Object> toPayload() {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("seq", seq);
            payload.put("time", time);
            payload.put("tick", tick);
            payload.put("flowId", flowId);
            payload.put("flowName", flowName);
            payload.put("groupName", groupName);
            payload.put("result", result.wireValue());
            if (error != null) {
                payload.put("error", error);
            }
            payload.put("message", message);
            payload.put("truncated", truncated);
            return payload;
        }
    }

    private final AtomicLong sequence = new AtomicLong();
    private final Map<String, Deque<Entry>> byFlow = new ConcurrentHashMap<>();

    /**
     * Records one message of a flow.
     *
     * @param flow    the flow
     * @param group   its group
     * @param tick    global tick of the message
     * @param result  what happened to it
     * @param error   why it failed, or null
     * @param message the message, or null when it could not be generated
     */
    public void record(FlowRuntime flow, GroupRuntime group, long tick, Result result, String error, String message) {
        boolean truncated = message != null && message.length() > MAX_MESSAGE_CHARS;
        String kept = truncated ? message.substring(0, MAX_MESSAGE_CHARS) : message;
        Deque<Entry> entries = byFlow.computeIfAbsent(flow.id, id -> new ArrayDeque<>());
        synchronized (entries) {
            entries.addLast(new Entry(sequence.incrementAndGet(), System.currentTimeMillis(), tick, flow.id, flow.name,
                group.name, result, error, kept, truncated));
            while (entries.size() > CAPACITY) {
                entries.removeFirst();
            }
        }
    }

    /**
     * The messages of some flows recorded after a point, oldest first.
     *
     * @param flowIds  the flows (an output's flows, or one flow)
     * @param afterSeq only messages after this one; 0 for all
     * @return at most {@value #CAPACITY} messages, the newest ones
     */
    public List<Entry> entries(Collection<String> flowIds, long afterSeq) {
        List<Entry> found = new ArrayList<>();
        for (String flowId : flowIds) {
            Deque<Entry> entries = byFlow.get(flowId);
            if (entries == null) {
                continue;
            }
            synchronized (entries) {
                for (Entry entry : entries) {
                    if (entry.seq() > afterSeq) {
                        found.add(entry);
                    }
                }
            }
        }
        found.sort(Comparator.comparingLong(Entry::seq));
        return found.size() > CAPACITY ? new ArrayList<>(found.subList(found.size() - CAPACITY, found.size())) : found;
    }

    /**
     * @return the sequence number of the last recorded message (0 when none)
     */
    public long lastSeq() {
        return sequence.get();
    }

    /**
     * Forgets the messages of a flow, e.g. when it is deleted.
     *
     * @param flowId the flow
     */
    public void forget(String flowId) {
        byFlow.remove(flowId);
    }
}
