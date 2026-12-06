package com.gensynth.core.recording;

import java.util.Set;

/**
 * Which messages of the open recording to read: the filters, and the rows of the filtered list.
 *
 * @param offset  first row of the filtered list, from 0
 * @param limit   most rows to return
 * @param flowIds flows to keep (empty = all)
 * @param results results to keep (empty = all)
 * @param text    text the message must contain (case-insensitive), or null
 */
public record ReplayQuery(int offset, int limit, Set<String> flowIds, Set<RecordedResult> results, String text) {

    /** Most rows of one page. */
    public static final int MAX_LIMIT = 500;

    /**
     * Normalises the filters: null sets become empty, a blank text becomes null and the limit
     * stays between 1 and {@link #MAX_LIMIT}.
     */
    public ReplayQuery {
        offset = Math.max(0, offset);
        limit = Math.clamp(limit, 1, MAX_LIMIT);
        flowIds = flowIds == null ? Set.of() : Set.copyOf(flowIds);
        results = results == null ? Set.of() : Set.copyOf(results);
        text = text == null || text.isBlank() ? null : text;
    }

    /**
     * @return true when no filter applies (every message is a row)
     */
    public boolean unfiltered() {
        return flowIds.isEmpty() && results.isEmpty() && text == null;
    }
}
