package com.gensynth.core.ws.dispatch;

import com.gensynth.core.TestWaits;
import com.gensynth.core.ws.runtime.FlowRuntime;
import com.gensynth.core.ws.runtime.GroupRuntime;
import org.junit.After;
import org.junit.Test;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import static com.gensynth.core.ws.dispatch.FakeMessageHandler.await;
import static org.junit.Assert.*;

public class ParallelGroupDispatcherTest {

    private final FakeMessageHandler handler = new FakeMessageHandler();
    private final FlowRuntime a = FakeMessageHandler.flow("A");
    private final FlowRuntime b = FakeMessageHandler.flow("B");
    private final GroupRuntime group = FakeMessageHandler.group("parallel", a, b);
    private ParallelGroupDispatcher dispatcher;

    @After
    public void tearDown() {
        handler.blockedFlows.values().forEach(CountDownLatch::countDown);
        if (dispatcher != null) {
            dispatcher.shutdown();
        }
    }

    @Test
    public void everyDueFlowIsDoneOnceWhateverHappensToIt() {
        FlowRuntime noConnector = FakeMessageHandler.flow("C");
        dispatcher = new ParallelGroupDispatcher(group, List.of(a, b), handler);
        CountDownLatch slowA = new CountDownLatch(1);
        handler.blockedFlows.put("A", slowA);
        java.util.concurrent.atomic.AtomicInteger done = new java.util.concurrent.atomic.AtomicInteger();

        dispatcher.dispatch(List.of(a, b, noConnector), 1L, 1L, done::incrementAndGet);
        await("A is being published", () -> handler.publishStarted.contains("A1"));
        await("B and the flow without connector are done", () -> done.get() == 2);
        // A is still busy: its next tick is skipped, and done at once
        dispatcher.dispatch(List.of(a), 2L, 2L, done::incrementAndGet);
        assertEquals(3, done.get());

        slowA.countDown();
        await("A is done once published", () -> done.get() == 4);
        dispatcher.shutdown();
        dispatcher.dispatch(List.of(a, b), 3L, 3L, done::incrementAndGet);
        assertEquals("after shutdown every flow is done at once", 6, done.get());
    }

    @Test
    public void eachFlowSendsOnItsOwnThread() throws Exception {
        dispatcher = new ParallelGroupDispatcher(group, List.of(a, b), handler);

        assertTrue(dispatcher.dispatch(List.of(a, b), 0L, 0L));

        await("both flows should publish", () -> handler.published.size() == 2);
        assertEquals(2, new HashSet<>(handler.publishThreads).size());
        assertTrue(handler.publishThreads.stream().allMatch(name -> name.startsWith("gensynth-G-")));
    }

    @Test
    public void publishReceivesTheDispatchedGroupTick() throws Exception {
        dispatcher = new ParallelGroupDispatcher(group, List.of(a), handler);

        assertTrue(dispatcher.dispatch(List.of(a), 7L, 7L));

        await("the flow should publish", () -> handler.published.size() == 1);
        assertEquals(List.of(7L), handler.publishedTicks);
    }

    @Test
    public void busyFlowSkipsTicksWithoutBlockingTheOthers() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        handler.blockedFlows.put("A", release);
        dispatcher = new ParallelGroupDispatcher(group, List.of(a, b), handler);

        for (int tick = 0; tick < 5; tick++) {
            dispatcher.dispatch(List.of(a), 0L, 0L);
            // B's worker clears its busy flag just after recording the send: retry until B takes it
            await("B keeps accepting ticks while A is blocked", () -> dispatcher.dispatch(List.of(b), 0L, 0L));
            int expected = tick + 1;
            await("B keeps sending while A is blocked", () -> b.sent.get() == expected);
        }

        assertEquals("A generated only the message that is still in progress", 1, handler.generated("A"));
        assertEquals(4, handler.skipped("A"));
        assertEquals(0, a.sent.get());

        release.countDown();
        await("A finishes its message", () -> a.sent.get() == 1);
        await("A accepts ticks again", () -> dispatcher.dispatch(List.of(a), 0L, 0L));
        await("A sends again", () -> a.sent.get() == 2);
    }

    @Test
    public void flowsWithoutWorkerAreIgnored() {
        dispatcher = new ParallelGroupDispatcher(group, List.of(a), handler);
        assertFalse(dispatcher.dispatch(List.of(b), 0L, 0L));
    }

    @Test
    public void nothingIsSentAfterShutdown() throws Exception {
        dispatcher = new ParallelGroupDispatcher(group, List.of(a, b), handler);
        dispatcher.shutdown();

        assertFalse(dispatcher.dispatch(List.of(a, b), 0L, 0L));
        TestWaits.eventually().during(Duration.ofMillis(50)).until(handler.published::isEmpty);
    }
}
