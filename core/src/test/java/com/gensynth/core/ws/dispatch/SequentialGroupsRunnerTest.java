package com.gensynth.core.ws.dispatch;

import com.gensynth.core.model.SequentialOrder;
import com.gensynth.core.ws.runtime.FlowRuntime;
import com.gensynth.core.ws.runtime.GroupRuntime;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;

import static com.gensynth.core.ws.dispatch.FakeMessageHandler.await;
import static org.junit.Assert.*;

/**
 * Sequential groups mode: on each tick the groups send one after another, a group starts only
 * when every message of the previous one is done, and the clock never waits.
 */
public class SequentialGroupsRunnerTest {

    private final FakeMessageHandler handler = new FakeMessageHandler();
    private final FlowRuntime a = FakeMessageHandler.flow("A");
    private final FlowRuntime b = FakeMessageHandler.flow("B");
    private final FlowRuntime c = FakeMessageHandler.flow("C");
    private final FlowRuntime d = FakeMessageHandler.flow("D");
    private GroupRuntime first;
    private GroupRuntime second;
    private SequentialGroupsRunner runner;

    @Before
    public void setUp() {
        // The first group sends its flows in parallel, the second one in sequence
        first = new GroupRuntime("g1", "First", "running", "", 1, "parallel", true);
        first.flows.addAll(List.of(a, b));
        first.setDispatcher(new ParallelGroupDispatcher(first, first.flows, handler));
        second = new GroupRuntime("g2", "Second", "running", "", 1, "sequential", true);
        second.flows.addAll(List.of(c, d));
        second.setDispatcher(new SequentialGroupDispatcher(second, second.flows, handler, 100,
            SequentialOrder.FLOW, new Random()));
    }

    @After
    public void tearDown() {
        handler.blockedFlows.values().forEach(CountDownLatch::countDown);
        if (runner != null) {
            runner.shutdown();
        }
        for (GroupRuntime group : List.of(first, second)) {
            if (group.dispatcher() != null) {
                group.dispatcher().shutdown();
            }
        }
    }

    private List<SequentialGroupsRunner.GroupTick> tick(long tickNumber) {
        return List.of(
            new SequentialGroupsRunner.GroupTick(first, first.dispatcher(), List.of(a, b), tickNumber, tickNumber),
            new SequentialGroupsRunner.GroupTick(second, second.dispatcher(), List.of(c, d), tickNumber, tickNumber));
    }

    @Test
    public void theNextGroupWaitsUntilThePreviousOneHasSentItsMessages() {
        runner = new SequentialGroupsRunner(handler, 16);
        CountDownLatch slowA = new CountDownLatch(1);
        handler.blockedFlows.put("A", slowA);

        assertTrue(runner.submit(tick(1)));
        assertTrue(runner.submit(tick(2)));

        await("A is being published", () -> handler.publishStarted.contains("A1"));
        await("B is published", () -> handler.published.contains("B1"));
        assertEquals("the second group has not started", 0, handler.generated("C"));

        slowA.countDown();
        await("every message published", () -> handler.published.size() == 8);

        List<String> published = handler.published;
        for (String later : List.of("C1", "D1")) {
            assertTrue(published.toString(), published.indexOf("A1") < published.indexOf(later));
            assertTrue(published.toString(), published.indexOf("B1") < published.indexOf(later));
        }
        // The second group keeps its own order, and tick 2 starts after tick 1 has ended
        assertTrue(published.toString(), published.indexOf("C1") < published.indexOf("D1"));
        assertTrue(published.toString(), published.indexOf("D1") < published.indexOf("A2"));
        assertTrue(published.toString(), published.indexOf("D1") < published.indexOf("B2"));
        assertTrue(published.toString(), published.indexOf("A2") < published.indexOf("C2"));
        assertTrue(published.toString(), published.indexOf("C2") < published.indexOf("D2"));
    }

    @Test
    public void aFullQueueSkipsTheTickForEveryDueFlow() {
        runner = new SequentialGroupsRunner(handler, 1);
        handler.blockedFlows.put("A", new CountDownLatch(1));

        assertTrue(runner.submit(tick(1)));
        await("the runner works on tick 1", () -> handler.publishStarted.contains("A1"));
        assertTrue("one tick can wait", runner.submit(tick(2)));
        assertEquals(1, runner.pendingTicks());

        assertFalse(runner.submit(tick(3)));

        for (String flow : List.of("A", "B", "C", "D")) {
            assertEquals(flow, 1, handler.skipped(flow));
        }
    }

    @Test
    public void aGroupThatStopsIsNoLongerWaitedFor() {
        runner = new SequentialGroupsRunner(handler, 16);
        handler.blockedFlows.put("A", new CountDownLatch(1));

        assertTrue(runner.submit(tick(1)));
        await("A is being published", () -> handler.publishStarted.contains("A1"));

        // STOP of the first group: its dispatcher is shut down and cleared
        first.dispatcher().shutdown();
        first.setDispatcher(null);

        await("the second group sends", () -> handler.published.containsAll(List.of("C1", "D1")));
    }

    @Test
    public void groupsStoppedBeforeTheirTurnAreSkipped() {
        runner = new SequentialGroupsRunner(handler, 16);
        List<SequentialGroupsRunner.GroupTick> work = tick(1);
        first.dispatcher().shutdown();
        first.setDispatcher(null);

        assertTrue(runner.submit(work));

        await("the second group sends", () -> handler.published.containsAll(List.of("C1", "D1")));
        assertEquals(0, handler.generated("A"));
    }

    @Test
    public void nothingIsQueuedAfterShutdown() {
        runner = new SequentialGroupsRunner(handler, 16);
        runner.shutdown();

        assertFalse(runner.submit(tick(1)));
        assertFalse(runner.submit(List.of()));
        assertEquals(0, runner.pendingTicks());
    }
}
