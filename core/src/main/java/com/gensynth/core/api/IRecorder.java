package com.gensynth.core.api;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gensynth.core.recording.RecordedResult;
import com.gensynth.core.recording.RecordingSettings;
import com.gensynth.core.recording.RecordingStatus;
import com.gensynth.core.recording.RecordingSummary;

import java.util.Map;
import java.util.Optional;

/**
 * Records the messages of a simulation in a {@code .gsrec} file.
 *
 * The user arms it before START; the file is created when the simulation starts and closed when
 * it stops (a pause keeps it open). Each START with the recorder armed writes a new file.
 */
public interface IRecorder {

    /**
     * Arms the recorder for the next start.
     *
     * @param settings where to write and which results to keep
     * @throws IllegalStateException while a recording is being written
     */
    void arm(RecordingSettings settings);

    /**
     * Disarms the recorder.
     *
     * @throws IllegalStateException while a recording is being written
     */
    void disarm();

    /**
     * @return the armed settings, if any
     */
    Optional<RecordingSettings> settings();

    /**
     * Opens a new file when the recorder is armed (does nothing otherwise).
     *
     * @param header header of the file, without the results (added from the settings)
     * @throws java.io.IOException if the file cannot be created
     */
    void start(ObjectNode header) throws java.io.IOException;

    /**
     * Closes the file being written.
     *
     * @return its totals, empty when nothing was being recorded
     * @throws java.io.IOException if the recording failed or the file cannot be closed
     */
    Optional<RecordingSummary> stop() throws java.io.IOException;

    /**
     * @return true while a file is being written
     */
    boolean isRecording();

    /**
     * @param result a message result
     * @return true if a file is being written and it keeps that result
     */
    boolean wants(RecordedResult result);

    /**
     * Records one message, giving it the next order of the recording. Call it from inside the
     * output's send lock so the order is the one the output received.
     *
     * @param groupId  its group
     * @param flowId   its flow
     * @param outputId the output
     * @param tick     its global tick
     * @param result   what happened to it
     * @param error    why it failed, or null
     * @param text     the exact text, or null when it could not be generated
     * @param values   the variable values by name
     */
    void record(String groupId, String flowId, String outputId, long tick, RecordedResult result,
                String error, String text, Map<String, Object> values);

    /**
     * @return what the recorder is doing now
     */
    RecordingStatus status();
}
