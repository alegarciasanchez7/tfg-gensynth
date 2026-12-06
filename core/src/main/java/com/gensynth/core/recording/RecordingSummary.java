package com.gensynth.core.recording;

import java.nio.file.Path;

/**
 * Totals of a closed recording.
 *
 * @param file     the file
 * @param messages messages written
 * @param sent     of which sent
 * @param failed   of which failed
 * @param dropped  of which dropped
 * @param bytes    size of the file
 */
public record RecordingSummary(Path file, long messages, long sent, long failed, long dropped, long bytes) {
}
