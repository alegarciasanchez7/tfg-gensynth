package com.gensynth.core.ws.dispatch;

import com.gensynth.core.api.IFlowMessageHandler;
import com.gensynth.core.api.IGroupDispatcher;
import com.gensynth.core.ws.runtime.FlowRuntime;
import com.gensynth.core.ws.runtime.GroupRuntime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Sequential groups mode: on each tick the running groups send one after another, in the order
 * of the group list. A group hands its due flows to its own dispatcher, which follows the group's
 * output mode (parallel or sequential), and the next group starts only once every message of the
 * previous one for that tick has been published, dropped or skipped.
 *
 * The clock never waits: it queues the work of each tick and a single runner thread goes through
 * it. Backpressure: the queue holds a few ticks; when it is full, the tick is skipped for every
 * flow due on it. The queue is short so that a lagging tick stays within the ticks whose GROUP and
 * GLOBAL values are kept, and every flow gets the shared value of its own tick.
 *
 * A group that stops, pauses or restarts while the runner waits for it (its dispatcher changes) is
 * no longer waited for.
 */
public class SequentialGroupsRunner {

    /** Default number of ticks that can wait to run. */
    public static final int DEFAULT_TICK_CAPACITY = 16;

    private static final Logger logger = LoggerFactory.getLogger(SequentialGroupsRunner.class);
    private static final long WAIT_STEP_MS = 100;

    /**
     * The flows of one group due on a tick.
     *
     * @param group      the group
     * @param dispatcher the group's dispatcher when the tick was due
     * @param dueFlows   flows that must send on this tick, in group order
     * @param tickNumber global tick number
     * @param groupTick  simulation ticks since the group started
     */
    public record GroupTick(GroupRuntime group, IGroupDispatcher dispatcher, List<FlowRuntime> dueFlows,
                            long tickNumber, long groupTick) {
        /** Keeps its own copy of the due flows, so the list cannot change while the tick waits. */
        public GroupTick {
            dueFlows = List.copyOf(dueFlows);
        }
    }

    private final IFlowMessageHandler handler;
    private final BlockingQueue<List<GroupTick>> ticks;
    private final Thread runner;
    private volatile boolean closed;

    /**
     * Creates the queue and starts the runner thread.
     *
     * @param handler      told about the ticks that are skipped because the queue is full
     * @param tickCapacity maximum number of ticks waiting to run
     */
    public SequentialGroupsRunner(IFlowMessageHandler handler, int tickCapacity) {
        this.handler = handler;
        this.ticks = new ArrayBlockingQueue<>(Math.max(1, tickCapacity));
        this.runner = new Thread(this::runLoop, "gensynth-groups-runner");
        this.runner.setDaemon(true);
        this.runner.start();
    }

    /**
     * Queues the work of one tick, groups in the order they must send. Never blocks.
     *
     * @param work the due flows of each group, in group order
     * @return true if the tick was queued; false if it was skipped (queue full or shut down)
     */
    public boolean submit(List<GroupTick> work) {
        if (closed || work.isEmpty()) {
            return false;
        }
        if (!ticks.offer(List.copyOf(work))) {
            for (GroupTick groupTick : work) {
                for (FlowRuntime flow : groupTick.dueFlows()) {
                    handler.onTickSkipped(groupTick.group(), flow);
                }
            }
            return false;
        }
        return true;
    }

    private void runLoop() {
        while (!closed) {
            try {
                List<GroupTick> work = ticks.poll(WAIT_STEP_MS, TimeUnit.MILLISECONDS);
                if (work != null) {
                    runTick(work);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException e) {
                // Keep the runner alive whatever happens to a single tick
                logger.warn("Sequential groups runner failed on a tick: {}", e.getMessage(), e);
            }
        }
    }

    /** Runs the groups of one tick, one after another. */
    private void runTick(List<GroupTick> work) throws InterruptedException {
        for (GroupTick groupTick : work) {
            if (closed) {
                return;
            }
            if (!isCurrent(groupTick)) {
                // Stopped, paused or restarted since the tick was due
                continue;
            }
            CountDownLatch done = new CountDownLatch(groupTick.dueFlows().size());
            groupTick.dispatcher().dispatch(groupTick.dueFlows(), groupTick.tickNumber(), groupTick.groupTick(),
                done::countDown);
            while (!done.await(WAIT_STEP_MS, TimeUnit.MILLISECONDS)) {
                if (closed || !isCurrent(groupTick)) {
                    break;
                }
            }
        }
    }

    private static boolean isCurrent(GroupTick groupTick) {
        return groupTick.group().dispatcher() == groupTick.dispatcher();
    }

    /**
     * @return number of ticks waiting to run
     */
    public int pendingTicks() {
        return ticks.size();
    }

    /**
     * Stops the runner: ticks waiting to run are dropped. Non-blocking: messages being published
     * finish on their own threads.
     */
    public void shutdown() {
        closed = true;
        ticks.clear();
    }
}
