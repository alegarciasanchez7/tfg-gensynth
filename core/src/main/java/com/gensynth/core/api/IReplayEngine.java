package com.gensynth.core.api;

import com.gensynth.core.recording.RecordingIndex;
import com.gensynth.core.recording.ReplayRequest;
import com.gensynth.core.recording.ReplayStatus;

/**
 * Sends the messages of a recording again (RERUN), in their order, at the pace asked for, to
 * the outputs of the recording.
 */
public interface IReplayEngine {

    /**
     * Starts a replay in the background: the outputs open first, then the passes run.
     *
     * @param index     the open recording
     * @param request   what to send and how
     * @param outputDir folder for the files of File Output outputs
     * @throws IllegalStateException    if a replay is already running
     * @throws IllegalArgumentException if the range has nothing to send, or an output needs a
     *                                  password ({@link MissingPasswordException})
     */
    void start(RecordingIndex index, ReplayRequest request, String outputDir);

    /** Pauses the replay: it goes on from the same message on {@link #resume()}. */
    void pause();

    /** Goes on with a paused replay. */
    void resume();

    /**
     * Stops the replay and waits for its outputs to close.
     */
    void stop();

    /**
     * @return the progress of the replay running, or of the last one
     */
    ReplayStatus status();

    /**
     * Forgets the last replay once it has ended, so the next recording opened starts idle and
     * does not show the progress or the error of another one. Does nothing while one runs.
     */
    void reset();

    /**
     * An output whose password was not saved in the recording, and not given to the replay.
     */
    class MissingPasswordException extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;
        private final String outputId;
        private final String outputName;
        private final String field;

        /**
         * @param outputId   the output
         * @param outputName its name, for the message
         * @param field      the setting that holds the password
         */
        public MissingPasswordException(String outputId, String outputName, String field) {
            super("Output '" + outputName + "' needs its password: it is not saved in the recording");
            this.outputId = outputId;
            this.outputName = outputName;
            this.field = field;
        }

        /**
         * @return the output that needs it
         */
        public String outputId() {
            return outputId;
        }

        /**
         * @return the name of the output
         */
        public String outputName() {
            return outputName;
        }

        /**
         * @return the setting that holds the password, such as {@code password}
         */
        public String field() {
            return field;
        }
    }
}
