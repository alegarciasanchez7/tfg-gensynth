package com.gensynth.core.model;

import java.nio.file.Path;
import java.util.List;

/**
 * Point-in-time view of a simulation started from the command line.
 *
 * @param id              session id, assigned in start order from 1
 * @param configFile      the project file the simulation runs
 * @param outputDir       folder of the output files of the session (file connector)
 * @param status          whether the simulation is running or stopped
 * @param groups          number of groups in the project
 * @param flows           number of flows in the project
 * @param startedAt       start time, in epoch milliseconds
 * @param stoppedAt       stop time in epoch milliseconds, or 0 while running
 * @param messagesSent    messages sent so far
 * @param errors          errors counted so far (failed sends and connector errors)
 * @param connectorProblems flows that will not send because of their connector (not installed,
 *                          invalid settings or failed connection)
 * @param warnings        other problems found when starting (e.g. the chosen output folder cannot be written)
 * @param messagesPerSecond  messages sent during the last second (0 once stopped)
 * @param ticksPerSecond     ticks of the clock during the last second (0 once stopped)
 * @param networkUpPerSecond bytes sent during the last second (0 once stopped)
 * @param tick               tick settings of its clock
 * @param recordingFile      the .gsrec file being written (running) or saved (stopped), or null
 * @param recordedMessages   messages written to that file
 */
public record SimulationSnapshot(
    int id,
    Path configFile,
    String outputDir,
    Status status,
    int groups,
    int flows,
    long startedAt,
    long stoppedAt,
    long messagesSent,
    long errors,
    List<StartProblem> connectorProblems,
    List<String> warnings,
    double messagesPerSecond,
    double ticksPerSecond,
    double networkUpPerSecond,
    TickSettings tick,
    String recordingFile,
    long recordedMessages
) {

    /** Lifecycle state of a command line simulation. */
    public enum Status { RUNNING, STOPPED }

    /**
     * @param now current time in epoch milliseconds
     * @return how long the simulation has run (until now, or until it stopped)
     */
    public long uptimeMillis(long now) {
        return (status == Status.RUNNING ? now : stoppedAt) - startedAt;
    }
}
