package com.gensynth.core.ws;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gensynth.core.api.IFolderOpener;
import com.gensynth.core.api.IPluginInstaller;
import com.gensynth.core.api.IRecorder;
import com.gensynth.core.api.IReplayEngine;
import com.gensynth.core.api.IReplayService;
import com.gensynth.core.api.ITickClock;
import com.gensynth.core.config.AppPaths;
import com.gensynth.core.config.DevicePreferences;
import com.gensynth.core.connectors.runtime.ConnectorCatalogService;
import com.gensynth.core.flow.TemplateEngine;
import com.gensynth.core.model.OutputMode;
import com.gensynth.core.model.ProjectSettings;
import com.gensynth.core.model.SharedOutput;
import com.gensynth.core.connectors.runtime.SharedSessionRegistry;
import com.gensynth.core.ws.runtime.OutputMonitor;
import com.gensynth.core.model.Variable;
import com.gensynth.core.persistence.StateRepository;
import com.gensynth.core.ws.runtime.GroupRuntime;
import org.java_websocket.WebSocket;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Shared context that encapsulates the state and dependencies of the UiBridgeWebSocketServer.
 * Allows CommandHandlers to access and mutate simulation state without direct coupling
 * to the network layers of the server.
 */
public class BridgeContext {
    private final UiBridgeWebSocketServer server;

    public BridgeContext(UiBridgeWebSocketServer server) {
        this.server = server;
    }

    public UiBridgeWebSocketServer getServer() {
        return server;
    }

    public Map<String, GroupRuntime> getGroupsById() {
        return server.groupsById;
    }

    /**
     * @return the last messages of every flow, for the live monitor
     */
    public OutputMonitor getOutputMonitor() {
        return server.outputMonitor;
    }

    /**
     * @return the open connector sessions of the outputs
     */
    public SharedSessionRegistry getSharedSessions() {
        return server.sharedSessions;
    }

    /**
     * @return the shared outputs of the project, by id, in their order (guarded by the state lock)
     */
    public Map<String, SharedOutput> getOutputsById() {
        return server.outputsById;
    }

    public Map<String, Variable> getVariablesById() {
        return server.variablesById;
    }

    /**
     * @return open connector sessions by flow id (only for flows of running groups)
     */
    public Map<String, com.gensynth.plugin.api.ConnectorSession> getConnectorByFlowId() {
        return server.connectorByFlowId;
    }

    public Set<WebSocket> getMetricSubscribers() {
        return server.metricSubscribers;
    }

    public Object getStateLock() {
        return server.stateLock;
    }

    public ScheduledExecutorService getScheduler() {
        return server.scheduler;
    }

    public TemplateEngine getTemplateEngine() {
        return server.templateEngine;
    }

    public ConnectorCatalogService getConnectorCatalogService() {
        return server.connectorCatalogService;
    }

    public StateRepository getStateRepository() {
        return server.stateRepository;
    }

    public IPluginInstaller getPluginInstaller() {
        return server.pluginInstaller;
    }

    public AtomicLong getTotalMessages() {
        return server.totalMessages;
    }

    /**
     * @return the global message sequence used by the {{n}} template tag
     */
    public AtomicLong getMessageSequence() {
        return server.messageSequence;
    }

    public AtomicLong getTotalErrors() {
        return server.totalErrors;
    }

    public AtomicLong getMessagesLastWindow() {
        return server.messagesLastWindow;
    }

    public AtomicLong getBytesSentLastWindow() {
        return server.bytesSentLastWindow;
    }

    public ObjectMapper getObjectMapper() {
        return server.getObjectMapper();
    }

    public boolean isSystemRunning() {
        return server.systemRunning;
    }

    /**
     * Sets whether the system is running and starts or stops the global tick clock accordingly.
     * Every start/stop/import path goes through here, so the clock runs exactly while the
     * system is running, and a recording covers exactly one run: it starts when the system goes
     * from stopped to running and is saved when it goes back to stopped (a pause keeps it open).
     *
     * @param systemRunning true if at least one group is running
     */
    public void setSystemRunning(boolean systemRunning) {
        // The state lock (taken first by every caller) makes "was it running?" and the change one step
        synchronized (server.stateLock) {
            boolean wasRunning = server.systemRunning;
            server.systemRunning = systemRunning;
            if (systemRunning) {
                if (!wasRunning) {
                    // The recording file opens before the first tick, so no message is missed
                    server.recordingCommandHandler.onSimulationStarted();
                }
                server.tickClock.start();
            } else {
                server.tickClock.stop();
                if (wasRunning) {
                    server.recordingCommandHandler.onSimulationStopped();
                }
            }
        }
    }

    /**
     * @return the recorder of simulations (REC)
     */
    public IRecorder getRecorder() {
        return server.recorder;
    }

    /**
     * @return the recording open in replay mode
     */
    public IReplayService getReplayService() {
        return server.replayService;
    }

    /**
     * @return what sends a recording again (RERUN)
     */
    public IReplayEngine getReplayEngine() {
        return server.replayEngine;
    }

    /**
     * Picks the folder of a replay's files inside the chosen output folder (the default one when
     * none was chosen or it is no longer writable).
     *
     * @return absolute path of the replay output folder (created by the first file written)
     */
    public String newReplayOutputDir() {
        Path base = server.devicePreferences.sessionsFolder(AppPaths.current().outputsHome(),
            warning -> server.sendLogToAll("warn", "REPLAY", warning));
        return AppPaths.newReplayOutputDir(base);
    }

    /**
     * @return the global simulation tick clock
     */
    public ITickClock getTickClock() {
        return server.tickClock;
    }

    /**
     * @return the last measured tick rate (ticks per second)
     */
    public double getTicksPerSecond() {
        return server.ticksPerSecond;
    }

    /**
     * @param ticksPerSecond the measured tick rate (ticks per second)
     */
    public void setTicksPerSecond(double ticksPerSecond) {
        server.ticksPerSecond = ticksPerSecond;
    }

    /**
     * Returns the current project settings. The tick clock is the single source of truth for the
     * tick.
     *
     * @return the current project settings
     */
    public ProjectSettings getProjectSettings() {
        return new ProjectSettings(server.tickClock.getSettings(), server.groupsMode);
    }

    /**
     * Applies project settings to the runtime (reschedules the tick clock live if running; the
     * groups mode applies from the next tick).
     *
     * @param settings the settings to apply
     */
    public void applyProjectSettings(ProjectSettings settings) {
        server.tickClock.applySettings(settings.tick());
        server.groupsMode = settings.groupsMode();
    }

    /**
     * @return how the groups run relative to each other on each tick (project setting)
     */
    public OutputMode getGroupsMode() {
        return server.groupsMode;
    }

    public long getSystemStartedAt() {
        return server.systemStartedAt;
    }

    public void setSystemStartedAt(long systemStartedAt) {
        server.systemStartedAt = systemStartedAt;
    }

    public String getCurrentOutputDir() {
        return server.currentOutputDir;
    }

    public void setCurrentOutputDir(String currentOutputDir) {
        server.currentOutputDir = currentOutputDir;
    }

    /**
     * @return the preferences of this computer (output folder)
     */
    public DevicePreferences getDevicePreferences() {
        return server.devicePreferences;
    }

    /**
     * @return how OPEN_OUTPUT_FOLDER shows a folder in the file explorer
     */
    public IFolderOpener getFolderOpener() {
        return server.folderOpener.get();
    }

    /**
     * Finds the folder that OPEN_OUTPUT_FOLDER shows: the folder of the current (or last) session
     * when it exists, otherwise the folder where each START creates its session folder. The
     * session folder only exists once a connector writes a file in it.
     *
     * @return absolute path of the folder to show; it may not exist yet when it is the base folder
     */
    public Path folderToOpen() {
        String session = server.currentOutputDir;
        if (session != null) {
            Path sessionPath = Path.of(session).toAbsolutePath();
            if (Files.isDirectory(sessionPath)) {
                return sessionPath;
            }
        }
        return server.devicePreferences.sessionsFolder(AppPaths.current().outputsHome(), warning -> { })
            .toAbsolutePath();
    }

    /**
     * Describes the folder where each START creates its session folder.
     *
     * @return map with {@code path} (folder in use), {@code defaultPath} and {@code custom}
     *         (whether the user chose the folder)
     */
    public Map<String, Object> outputFolderPayload() {
        Path defaultPath = AppPaths.current().outputsHome().toAbsolutePath();
        Path chosen = server.devicePreferences.outputFolder().orElse(null);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("path", (chosen != null ? chosen : defaultPath).toString());
        payload.put("defaultPath", defaultPath.toString());
        payload.put("custom", chosen != null);
        return payload;
    }

    /**
     * Starts a new output session: picks its folder inside the chosen output folder (or the
     * default one when none was chosen or it is no longer writable) and tells every client where
     * the files go.
     *
     * @return absolute path of the session output folder
     */
    public String startOutputSession() {
        Path base = server.devicePreferences.sessionsFolder(AppPaths.current().outputsHome(),
            warning -> server.sendLogToAll("warn", "SYSTEM", warning));
        String sessionDir = AppPaths.newSessionOutputDir(base);
        server.currentOutputDir = sessionDir;
        server.sendLogToAll("info", "SYSTEM", "Output folder of this session: " + sessionDir);
        return sessionDir;
    }

    public double getMessagesPerSecond() {
        return server.messagesPerSecond;
    }

    public void setMessagesPerSecond(double messagesPerSecond) {
        server.messagesPerSecond = messagesPerSecond;
    }

    public double getNetworkUpPerSecond() {
        return server.networkUpPerSecond;
    }

    public void setNetworkUpPerSecond(double networkUpPerSecond) {
        server.networkUpPerSecond = networkUpPerSecond;
    }

    public WebSocket getDesktopSocket() {
        return server.getDesktopSocket();
    }
}
