package com.gensynth.core.ws;

import com.gensynth.core.connectors.file.FileConnectorPlugin;
import com.gensynth.core.connectors.plugin.PluginInstallerImpl;
import com.gensynth.core.connectors.runtime.ConnectorCatalogService;
import com.gensynth.core.persistence.JsonStateRepositoryImpl;
import com.gensynth.core.ws.runtime.FlowRuntime;
import com.gensynth.core.ws.runtime.GroupRuntime;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static com.gensynth.core.TestWaits.eventually;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Starting a group whose flows send to two File Output outputs that map to the same file: the
 * first flow connects, the second one is marked as failed with a clear message, and STOP/START
 * never leaves a file taken. Locked flows open no connector, so they never take a file an enabled
 * flow needs. Flows that send to one output write one file together.
 */
public class FileTargetConflictTest {

    private UiBridgeWebSocketServer server;
    private GroupRuntime group;
    private FlowRuntime first;
    private FlowRuntime second;
    private Path tempDir;

    @Before
    public void setUp() throws Exception {
        tempDir = Files.createTempDirectory("gensynth-file-conflict-");
        server = new UiBridgeWebSocketServer(
                new InetSocketAddress("localhost", 0),
                new ConnectorCatalogService(),
                new JsonStateRepositoryImpl(tempDir.toString()),
                new PluginInstallerImpl(tempDir));

        group = new GroupRuntime("g1", "Plant", "stopped", "", 1, "parallel", true);
        first = newFlow("f1", "Sensor 1");
        second = newFlow("f2", "Sensor_1");
        group.flows.add(first);
        group.flows.add(second);
        server.groupsById.put(group.id, group);
    }

    @After
    public void tearDown() {
        synchronized (server.stateLock) {
            server.flowCommandHandler.stopGroupInternal(group);
        }
        server.shutdown();
    }

    @Test
    public void theSecondFlowOnTheSameFileFailsWithAClearMessage() {
        start();

        assertConnected(first);
        assertFileInUse(second);
    }

    @Test
    public void stopAndStartDoNotLeaveTheFileTaken() {
        start();
        stop();
        assertTrue("STOP must close every session", server.connectorByFlowId.isEmpty());

        start();
        assertConnected(first);
        assertFileInUse(second);

        // Restarting a running group (as when resuming) must reopen the first flow as well
        start();
        assertConnected(first);
        assertFileInUse(second);
    }

    @Test
    public void renamingTheOutputAfterAStopLetsBothFlowsStart() {
        start();
        stop();

        rename(second, "Sensor 2");
        start();

        assertConnected(first);
        assertConnected(second);
    }

    @Test
    public void aLockedFlowDoesNotTakeTheFileOfAnEnabledOne() {
        first.enabled = false;
        start();

        assertEquals("disconnected", first.connectionStatus);
        assertFalse(first.hasError);
        assertFalse(server.connectorByFlowId.containsKey(first.id));
        assertConnected(second);
    }

    @Test
    public void aLockedGroupOpensNoConnectorAndCreatesNoFile() throws Exception {
        group.enabled = false;
        first.enabled = false;
        second.enabled = false;
        start();

        assertTrue(server.connectorByFlowId.isEmpty());
        try (var files = Files.list(tempDir)) {
            assertTrue("no output file", files.noneMatch(file -> file.getFileName().toString().startsWith("Sensor")));
        }
    }

    @Test
    public void unlockingAFlowWhileRunningOpensItsConnector() {
        rename(second, "Sensor 2");
        first.enabled = false;
        start();
        assertFalse(server.connectorByFlowId.containsKey(first.id));

        first.enabled = true;
        synchronized (server.stateLock) {
            server.flowCommandHandler.openSessionsOfUnlockedFlows(group, List.of(first));
        }

        assertConnected(first);
        assertConnected(second);
        assertNotNull("the dispatcher must be rebuilt with the new flow", group.dispatcher());
    }

    @Test
    public void unlockingAFlowOnATakenFileWhileRunningReportsTheConflict() {
        second.enabled = false;
        start();
        assertConnected(first);

        second.enabled = true;
        synchronized (server.stateLock) {
            server.flowCommandHandler.openSessionsOfUnlockedFlows(group, List.of(second));
        }

        assertConnected(first);
        assertFileInUse(second);
    }

    @Test
    public void flowsOfOneOutputWriteOneFileInTheOrderOfASequentialGroup() throws Exception {
        group.outputMode = "sequential";
        server.outputsById.put("o1", new com.gensynth.core.model.SharedOutput("o1", "readings", "file",
            Map.of("outputDir", tempDir.toString())));
        for (FlowRuntime flow : group.flows) {
            flow.template = "{\"flow\":\"{{flow.name}}\"}";
            flow.outputId = "o1";
        }
        start();
        assertConnected(first);
        assertConnected(second);

        for (long tick = 1; tick <= 3; tick++) {
            assertTrue(server.flowCommandHandler.onTick(tick));
        }
        eventually().until(() -> first.sent.get() == 3 && second.sent.get() == 3);
        stop();

        String row = "{\"flow\":\"Sensor 1\"},\n{\"flow\":\"Sensor_1\"}";
        assertEquals("[\n" + row + ",\n" + row + ",\n" + row + "\n]",
            Files.readString(com.gensynth.core.TestFiles.dated(tempDir, "readings", ".json")));
    }

    /** A flow with an output of its own named after the flow, as old projects are loaded. */
    private FlowRuntime newFlow(String id, String name) {
        FlowRuntime flow = new FlowRuntime(id, name, "file", "disconnected", 0, 0, false, null,
                1000, 1, "", "", 0, "{}", "json", true, Map.of());
        server.outputsById.put("out-" + id, new com.gensynth.core.model.SharedOutput("out-" + id, name, "file",
            Map.of("outputDir", tempDir.toString())));
        flow.outputId = "out-" + id;
        return flow;
    }

    private void rename(FlowRuntime flow, String outputName) {
        server.outputsById.get(flow.outputId).setName(outputName);
    }

    private void start() {
        synchronized (server.stateLock) {
            server.flowCommandHandler.startGroupInternal(group);
        }
    }

    private void stop() {
        synchronized (server.stateLock) {
            server.flowCommandHandler.stopGroupInternal(group);
        }
    }

    private void assertConnected(FlowRuntime flow) {
        assertEquals(flow.errorMessage, "connected", flow.connectionStatus);
        assertFalse(flow.hasError);
        assertNull(flow.errorMessage);
        assertTrue(server.connectorByFlowId.containsKey(flow.id));
    }

    private void assertFileInUse(FlowRuntime flow) {
        assertEquals("error", flow.connectionStatus);
        assertTrue(flow.hasError);
        // The message names the file the other flow writes, with its date (each START creates a new one)
        String folder = tempDir.toAbsolutePath().normalize() + java.io.File.separator;
        String message = FileConnectorPlugin.fileInUseMessage(java.nio.file.Paths.get(folder, "Sensor_1_DATE.json"));
        String[] parts = message.split("Sensor_1_DATE", -1);
        assertTrue(flow.errorMessage, flow.errorMessage.startsWith(parts[0] + "Sensor_1_"));
        assertTrue(flow.errorMessage, flow.errorMessage.endsWith(parts[1]));
        assertFalse(server.connectorByFlowId.containsKey(flow.id));
    }
}
