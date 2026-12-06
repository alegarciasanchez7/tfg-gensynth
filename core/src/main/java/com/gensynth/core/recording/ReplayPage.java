package com.gensynth.core.recording;

import java.util.List;

/**
 * A page of the open recording.
 *
 * @param offset  row of the first message in the filtered list
 * @param matched how many messages pass the filters
 * @param rows    the messages of the page, in order
 */
public record ReplayPage(int offset, int matched, List<Row> rows) {

    /**
     * Keeps an unmodifiable copy of the rows.
     */
    public ReplayPage {
        rows = List.copyOf(rows);
    }

    /**
     * One message of the page.
     *
     * @param message       the recorded message
     * @param sincePrevious milliseconds since the message before it in the recording
     */
    public record Row(RecordedMessage message, long sincePrevious) {
    }
}
