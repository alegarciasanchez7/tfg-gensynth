package com.gensynth.core.api;

import com.gensynth.core.ws.runtime.FlowRuntime;

import java.util.List;

/**
 * Generates and sends the messages of one running group, following its output mode.
 * A dispatcher is created when the group starts and shut down when it stops or pauses.
 */
public interface IGroupDispatcher {

    /**
     * Handles one global tick for the flows of the group that are due on it.
     * Called from the clock thread (or the sequential groups runner thread); it must never block
     * on network I/O.
     *
     * @param dueFlows   flows that must send a message on this tick, in group order
     * @param tickNumber global tick number; passed on to {@link IFlowMessageHandler#generate} so
     *                   GROUP and GLOBAL variables give one value per tick to every flow
     * @param groupTick  simulation ticks since the group started (0 = its first tick); passed on
     *                   to {@link IFlowMessageHandler#publish} so event loss is decided per tick
     * @return true if at least one message was generated (messages later dropped by event loss
     *         count as generated)
     */
    default boolean dispatch(List<FlowRuntime> dueFlows, long tickNumber, long groupTick) {
        return dispatch(dueFlows, tickNumber, groupTick, () -> { });
    }

    /**
     * Handles one global tick like {@link #dispatch(List, long, long)}, and tells when each due
     * flow is done with it, so the groups can run one after another (sequential groups mode).
     * It must never block on network I/O.
     *
     * @param dueFlows   flows that must send a message on this tick, in group order
     * @param tickNumber global tick number
     * @param groupTick  simulation ticks since the group started
     * @param onFlowDone run exactly once per due flow when its message of this tick is finished:
     *                   published, dropped, failed, or not generated (the flow was busy, has no
     *                   connector or the dispatcher was shut down); from any thread
     * @return true if at least one message was generated
     */
    boolean dispatch(List<FlowRuntime> dueFlows, long tickNumber, long groupTick, Runnable onFlowDone);

    /**
     * Stops accepting work and drops pending messages. Non-blocking: a publish already in
     * progress finishes on its own thread, which then exits.
     */
    void shutdown();
}
