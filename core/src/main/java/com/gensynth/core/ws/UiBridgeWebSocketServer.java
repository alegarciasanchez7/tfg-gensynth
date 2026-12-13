package com.gensynth.core.ws;

import com.gensynth.core.config.AppPaths;
import com.gensynth.core.config.DevicePreferences;
import com.gensynth.core.update.GitHubUpdateService;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gensynth.core.api.IFolderOpener;
import com.gensynth.core.api.IPluginInstaller;
import com.gensynth.core.api.IRecorder;
import com.gensynth.core.api.IReplayEngine;
import com.gensynth.core.api.IReplayService;
import com.gensynth.core.recording.Recorder;
import com.gensynth.plugin.api.ConnectorContext;
import com.gensynth.core.recording.ReplayClock;
import com.gensynth.core.recording.ReplayEngine;
import com.gensynth.core.recording.ReplayService;
import com.gensynth.core.recording.RecordingCodec;
import com.gensynth.core.api.ITickClock;
import com.gensynth.core.desktop.DesktopFolderOpener;
import com.gensynth.core.clock.TickClockImpl;
import com.gensynth.core.connectors.plugin.PluginInstallerImpl;
import com.gensynth.core.connectors.runtime.ConnectorCatalogService;
import com.gensynth.plugin.api.ConnectorSession;
import com.gensynth.core.model.OutputMode;
import com.gensynth.core.model.SharedOutput;
import com.gensynth.core.connectors.runtime.SharedSessionRegistry;
import com.gensynth.core.ws.runtime.OutputMonitor;
import com.gensynth.core.model.Variable;
import com.gensynth.core.model.StartProblem;
import com.gensynth.core.model.TickSettings;
import com.gensynth.core.flow.TemplateEngine;
import com.gensynth.core.persistence.JsonStateRepositoryImpl;
import com.gensynth.core.persistence.StateRepository;
import com.gensynth.core.ws.handler.*;
import com.gensynth.core.ws.runtime.*;
import org.java_websocket.WebSocket;
import org.java_websocket.drafts.Draft;
import org.java_websocket.exceptions.InvalidDataException;
import org.java_websocket.framing.CloseFrame;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.handshake.ServerHandshakeBuilder;
import org.java_websocket.server.WebSocketServer;

import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import static com.gensynth.core.ws.BridgeProtocol.CLIENT_REQUEST_ID;
import static com.gensynth.core.ws.BridgeProtocol.COMMAND_ID;
import static com.gensynth.core.ws.BridgeProtocol.ERROR;
import static com.gensynth.core.ws.BridgeProtocol.MESSAGE;
import static com.gensynth.core.ws.BridgeProtocol.RESULT;
import static com.gensynth.core.ws.BridgeProtocol.STATUS;
import static com.gensynth.core.ws.BridgeProtocol.TIMESTAMP;

/**
 * Lightweight WebSocket bridge between the user interface (ui/) and the core runtime.
 */
public class UiBridgeWebSocketServer extends WebSocketServer {
    private static final String CONNECTION_STATUS = "CONNECTION_STATUS";

    private static final Logger logger = LoggerFactory.getLogger(UiBridgeWebSocketServer.class);
    private static final String PROTOCOL_VERSION = "1.0.0";
    private static final Set<String> SUPPORTED_COMMANDS = Set.of(
        "START_SYSTEM",
        "STOP_SYSTEM",
        "PAUSE_SYSTEM",
        "RESUME_SYSTEM",
        "START_GROUP",
        "STOP_GROUP",
        "CREATE_GROUP",
        "DELETE_GROUP",
        "UPDATE_GROUP_CONFIG",
        "REORDER_GROUPS",
        "CREATE_OUTPUT",
        "UPDATE_OUTPUT",
        "DELETE_OUTPUT",
        "SUBSCRIBE_OUTPUT_MONITOR",
        "UNSUBSCRIBE_OUTPUT_MONITOR",
        "OPEN_OUTPUT_FILE",
        "CREATE_FLOW",
        "DELETE_FLOW",
        "UPDATE_FLOW_CONFIG",
        "CREATE_VARIABLE",
        "DELETE_VARIABLE",
        "UPDATE_VARIABLE",
        "GET_INITIAL_STATE",
        "LOAD_STATE",
        "SAVE_STATE",
        "IMPORT_STATE",
        "GET_CONNECTOR_CATALOG",
        "GET_LATEST_CONNECTOR",
        "SUBSCRIBE_METRICS",
        "UNSUBSCRIBE_METRICS",
        "VALIDATE_PLUGIN",
        "INSTALL_PLUGIN",
        "UNINSTALL_PLUGIN",
        "EXPORT_STATE",
        "PICK_DIRECTORY",
        "CLONE_GROUP",
        "CLONE_FLOW",
        "PAUSE_GROUP",
        "UI_LOG",
        "CONVERT_MESSAGE_FORMAT",
        "UPDATE_SETTINGS",
        "UPDATE_OUTPUT_FOLDER",
        "OPEN_OUTPUT_FOLDER",
        "CHECK_FOR_UPDATES",
        "INSTALL_UPDATE",
        "CANCEL_UPDATE",
        "REQUEST_OPEN_PROJECT",
        "CLOSE_WINDOW",
        "UPDATE_RECORDING",
        "OPEN_RECORDING_FOLDER",
        "OPEN_RECORDING",
        "CLOSE_RECORDING",
        "GET_REPLAY_MESSAGES",
        "START_REPLAY",
        "GET_REPLAY_ANALYSIS",
        "PAUSE_REPLAY",
        "RESUME_REPLAY",
        "STOP_REPLAY"
    );

    /** Commands refused while a recording is open: the replay mode owns the outputs. */
    private static final Set<String> REFUSED_IN_REPLAY = Set.of("START_SYSTEM", "RESUME_SYSTEM", "START_GROUP");

    /** Folder of the uncompressed copies of the recordings open in replay mode, in the state folder. */
    public static final String REPLAY_CACHE_FOLDER = "replay-cache";

    /** Time the desktop UI has to answer a close request before a new click closes at once. */
    static final long CLOSE_ANSWER_TIMEOUT_MS = 2_000;

    private final ObjectMapper objectMapper = createConfiguredMapper();
    
    public ObjectMapper getObjectMapper() {
        return objectMapper;
    }

    private static ObjectMapper createConfiguredMapper() {
        ObjectMapper mapper = new ObjectMapper();
        // Increase the string length limit to allow uploading large plugin JARs (100MB)
        mapper.getFactory().setStreamReadConstraints(
            StreamReadConstraints.builder().maxStringLength(100_000_000).build()
        );
        return mapper;
    }
    final Object stateLock = new Object();

    final ConnectorCatalogService connectorCatalogService;
    final StateRepository stateRepository;
    final IPluginInstaller pluginInstaller;
    /** Preferences of this computer, stored next to the autosaved state. */
    final DevicePreferences devicePreferences;

    final Map<String, GroupRuntime> groupsById = new LinkedHashMap<>();
    /** Shared outputs of the project, in their order. Guarded by the state lock. */
    final Map<String, SharedOutput> outputsById = new LinkedHashMap<>();
    final Map<String, Variable> variablesById = new ConcurrentHashMap<>();
    final Map<String, ConnectorSession> connectorByFlowId = new ConcurrentHashMap<>();
    /** One connector session per shared output while flows that use it run. */
    final SharedSessionRegistry sharedSessions = new SharedSessionRegistry();
    /** Last messages of every flow, for the live monitor of the outputs. */
    final OutputMonitor outputMonitor = new OutputMonitor();
    final Set<WebSocket> metricSubscribers = ConcurrentHashMap.newKeySet();

    final ScheduledExecutorService scheduler;

    final AtomicLong totalMessages = new AtomicLong(0);
    /** Sequence behind {{n}}: incremented once per generated message, never reset. */
    final AtomicLong messageSequence = new AtomicLong(0);
    final AtomicLong totalErrors = new AtomicLong(0);
    final AtomicLong messagesLastWindow = new AtomicLong(0);
    final AtomicLong bytesSentLastWindow = new AtomicLong(0);
    volatile double messagesPerSecond = 0.0;
    volatile double networkUpPerSecond = 0.0;
    volatile double ticksPerSecond = 0.0;

    volatile boolean systemRunning = false;
    volatile long systemStartedAt = 0;

    final TemplateEngine templateEngine = new TemplateEngine();
    String currentOutputDir = null;
    /** How the groups run relative to each other on each tick (project setting); read by the clock thread. */
    volatile OutputMode groupsMode = OutputMode.PARALLEL;
    /** Shows the session folder in the file explorer (OPEN_OUTPUT_FOLDER); replaceable in tests. */
    final AtomicReference<IFolderOpener> folderOpener = new AtomicReference<>(new DesktopFolderOpener());
    /** Set on the browser thread, read when a project arrives from outside (WebSocket, macOS). */
    final AtomicReference<WebSocket> desktopSocket = new AtomicReference<>();
    /** Project file the desktop window opens once its UI connects (from --open or a double click). */
    private final AtomicReference<String> pendingOpenProject = new AtomicReference<>();
    /** Makes "keep the file until the UI connects" and "the UI connected" happen one after the other. */
    private final Object openProjectLock = new Object();
    /** Brings the desktop window to the front; null when there is no window (browser mode, CLI). */
    private final AtomicReference<Runnable> windowActivator = new AtomicReference<>();
    /** Closes the desktop window and ends the application; null when there is no window. */
    private final AtomicReference<Runnable> windowCloser = new AtomicReference<>();
    /** When the last CLOSE_REQUESTED was sent (0 = none waiting) and whether the UI answered it. Guarded by closeLock. */
    private long closeRequestedAt;
    private boolean closeRequestAnswered;
    private final Object closeLock = new Object();
    /** Clock of the close requests; replaced in tests. */
    java.util.function.LongSupplier closeClock = System::currentTimeMillis;
    final BridgeContext bridgeContext = new BridgeContext(this);
    public final FlowCommandHandler flowCommandHandler = new FlowCommandHandler(bridgeContext);
    public final GroupCommandHandler groupCommandHandler = new GroupCommandHandler(bridgeContext, flowCommandHandler);
    public final OutputCommandHandler outputCommandHandler = new OutputCommandHandler(bridgeContext);
    public final MonitorCommandHandler monitorCommandHandler = new MonitorCommandHandler(bridgeContext);
    public final VariableCommandHandler variableCommandHandler = new VariableCommandHandler(bridgeContext);
    public final PluginCommandHandler pluginCommandHandler = new PluginCommandHandler(bridgeContext);
    public final StateCommandHandler stateCommandHandler = new StateCommandHandler(bridgeContext);
    public final SystemCommandHandler systemCommandHandler = new SystemCommandHandler(bridgeContext);
    public final SettingsCommandHandler settingsCommandHandler = new SettingsCommandHandler(bridgeContext);
    /** Arms REC and opens and closes the recording file of each run. */
    public final RecordingCommandHandler recordingCommandHandler = new RecordingCommandHandler(bridgeContext);
    /** Records the messages of a run in a .gsrec file (armed by UPDATE_RECORDING or start --record). */
    final IRecorder recorder = new Recorder(new RecordingCodec(), System::currentTimeMillis,
        recordingCommandHandler::onWriteFailed);
    /** Replay mode: opens a recording and reads its feed (OPEN_RECORDING, GET_REPLAY_MESSAGES). */
    public final ReplayCommandHandler replayCommandHandler = new ReplayCommandHandler(bridgeContext);
    /** The recording open in replay mode, with its cache in the state folder. */
    final IReplayService replayService = new ReplayService(
        AppPaths.current().stateDir().resolve(REPLAY_CACHE_FOLDER), new RecordingCodec());
    /** Sends the open recording again (RERUN), through the connectors of the catalog. */
    final IReplayEngine replayEngine = new ReplayEngine(
        this::openReplayOutput,
        ReplayClock.SYSTEM, replayCommandHandler::onReplayStatus);
    public final UpdateCommandHandler updateCommandHandler =
        new UpdateCommandHandler(bridgeContext, GitHubUpdateService.forCurrentInstallation());
    /** Global simulation clock; runs exactly while the system is running (see BridgeContext#setSystemRunning). */
    final ITickClock tickClock = new TickClockImpl(flowCommandHandler);
    
    /**
     * @return the virtual socket of the desktop window, or null when no desktop UI has connected
     */
    public WebSocket getDesktopSocket() {
        return desktopSocket.get();
    }

    /**
     * Marks this engine as the one of a desktop window and sets how to bring that window to the
     * front, so projects can be opened in it (see {@link #requestOpenProject}).
     *
     * @param windowActivator brings the window to the front
     */
    public void setWindowActivator(Runnable windowActivator) {
        this.windowActivator.set(windowActivator);
    }

    /**
     * Sets how the desktop window closes once its UI confirms it (CLOSE_WINDOW).
     *
     * @param windowCloser closes the window and ends the application
     */
    public void setWindowCloser(Runnable windowCloser) {
        this.windowCloser.set(windowCloser);
    }

    /**
     * Called when the user closes the desktop window: asks its UI to confirm (CLOSE_REQUESTED), so
     * a project with unsaved changes is not lost. The UI answers with CLOSE_WINDOW: confirmed when
     * the window can close, unconfirmed while it asks the user. If the UI never answered the last
     * request (it is not connected or has failed), a click after {@value #CLOSE_ANSWER_TIMEOUT_MS} ms
     * closes at once, so the window can always be closed.
     *
     * @return true if the UI was asked and will close the window; false to close it at once
     */
    public boolean requestWindowClose() {
        WebSocket desktop = desktopSocket.get();
        if (desktop == null) {
            return false;
        }
        long now = closeClock.getAsLong();
        synchronized (closeLock) {
            if (closeRequestedAt > 0 && !closeRequestAnswered && now - closeRequestedAt >= CLOSE_ANSWER_TIMEOUT_MS) {
                logger.warn("The UI did not answer the close request: closing at once");
                return false;
            }
            if (closeRequestedAt == 0 || closeRequestAnswered) {
                closeRequestedAt = now;
                closeRequestAnswered = false;
            }
        }
        sendMessage(desktop, "CLOSE_REQUESTED", null, Map.of());
        return true;
    }

    /**
     * Handles CLOSE_WINDOW from the desktop UI: {@code confirmed: true} closes the window and ends
     * the application; {@code confirmed: false} means the UI is asking the user (unsaved changes).
     *
     * @param conn      the UI connection
     * @param commandId the command identifier
     * @param payload   {@code { confirmed }}
     */
    void handleCloseWindow(WebSocket conn, String commandId, JsonNode payload) {
        Runnable closer = windowCloser.get();
        if (closer == null) {
            sendError(conn, commandId, "NO_DESKTOP_WINDOW", "There is no GenSynth window to close", Map.of());
            return;
        }
        boolean confirmed = payload != null && payload.path("confirmed").asBoolean(false);
        synchronized (closeLock) {
            closeRequestAnswered = true;
            if (confirmed) {
                closeRequestedAt = 0;
            }
        }
        sendAck(conn, commandId, confirmed ? "window_closing" : "close_pending");
        if (confirmed) {
            logger.info("The UI confirmed closing the window");
            closer.run();
        }
    }

    /**
     * Sets how OPEN_OUTPUT_FOLDER shows a folder in the file explorer.
     *
     * @param folderOpener the opener to use (tests replace the desktop one)
     */
    public void setFolderOpener(IFolderOpener folderOpener) {
        this.folderOpener.set(folderOpener);
    }

    /**
     * @return whether a desktop window belongs to this engine (its UI may not have connected yet)
     */
    public boolean hasWindow() {
        return windowActivator.get() != null;
    }

    /**
     * Sets the project file the desktop window opens once its UI connects.
     *
     * @param filePath absolute path of the {@code .gsynth} file
     */
    public void setPendingOpenProject(String filePath) {
        pendingOpenProject.set(filePath);
    }

    /**
     * @return the project file waiting for the desktop UI, now taken (null if none)
     */
    public String takePendingOpenProject() {
        return pendingOpenProject.getAndSet(null);
    }

    /**
     * Asks the desktop window to open a project file, or a new project: the window comes to the
     * front and its UI goes through the same steps as Load or New, asking first when there are
     * unsaved changes. If its UI has not connected yet, the file waits until it does.
     *
     * @param filePath absolute path of the {@code .gsynth} file, or null for a new project
     */
    public void requestOpenProject(String filePath) {
        Runnable activator = windowActivator.get();
        if (activator != null) {
            activator.run();
        }
        synchronized (openProjectLock) {
            WebSocket desktop = desktopSocket.get();
            if (desktop == null) {
                // A new window starts with an empty project: only a file has to wait
                if (filePath != null) {
                    pendingOpenProject.set(filePath);
                }
                return;
            }
            sendOpenProjectRequested(desktop, filePath);
        }
    }

    /**
     * Sends the desktop UI the project that was waiting for it (see {@link #requestOpenProject}).
     * Called once the UI has its initial state.
     *
     * @param desktop the desktop UI connection
     */
    public void deliverPendingOpenProject(WebSocket desktop) {
        synchronized (openProjectLock) {
            String pending = pendingOpenProject.getAndSet(null);
            if (pending != null) {
                sendOpenProjectRequested(desktop, pending);
            }
        }
    }

    private void sendOpenProjectRequested(WebSocket desktop, String filePath) {
        Map<String, Object> payload = new LinkedHashMap<>();
        if (filePath != null) {
            payload.put("filePath", filePath);
        }
        sendMessage(desktop, "OPEN_PROJECT_REQUESTED", null, payload);
    }

    public UiBridgeWebSocketServer(String host, int port) {
        this(host, port, AppPaths.current().pluginsDir());
    }

    /**
     * Constructor with external plugins directory support.
     *
     * @param host             WebSocket host
     * @param port             WebSocket port
     * @param pluginsDirectory path to the directory containing external plugin JARs
     */
    public UiBridgeWebSocketServer(String host, int port, Path pluginsDirectory) {
        this(new InetSocketAddress(host, port),
             new ConnectorCatalogService(pluginsDirectory, AppPaths.current().sharedLibsDir()),
             new JsonStateRepositoryImpl(),
             new PluginInstallerImpl(pluginsDirectory, AppPaths.current().sharedLibsDir()));
    }

    UiBridgeWebSocketServer(InetSocketAddress address, ConnectorCatalogService connectorCatalogService) {
        this(address, connectorCatalogService, new JsonStateRepositoryImpl(),
             new PluginInstallerImpl(AppPaths.current().pluginsDir(), AppPaths.current().sharedLibsDir()));
    }

    UiBridgeWebSocketServer(
        InetSocketAddress address,
        ConnectorCatalogService connectorCatalogService,
        StateRepository stateRepository,
        IPluginInstaller pluginInstaller
    ) {
        super(address);
        // A restart (e.g. after installing a plugin) must be able to bind while old connections are
        // in TIME_WAIT. Not on Windows, where SO_REUSEADDR would let two instances share the port.
        setReuseAddr(!System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows"));
        this.connectorCatalogService = connectorCatalogService;
        this.stateRepository = stateRepository;
        this.pluginInstaller = pluginInstaller;
        this.devicePreferences = DevicePreferences.inFolder(stateRepository.getStateDirectory());
        if (this.pluginInstaller instanceof PluginInstallerImpl installer) {
            installer.setPluginManager(this.connectorCatalogService.getPluginManager());
        }
        this.scheduler = Executors.newScheduledThreadPool(Math.max(4, Runtime.getRuntime().availableProcessors() * 2));
        initializeRuntime();
    }

    /**
     * Rejects connections from web pages other than the GenSynth UI (see {@link AllowedOrigins}),
     * so a site open in the user's browser cannot send commands to the Core.
     */
    @Override
    public ServerHandshakeBuilder onWebsocketHandshakeReceivedAsServer(WebSocket conn, Draft draft, ClientHandshake request)
            throws InvalidDataException {
        ServerHandshakeBuilder response = super.onWebsocketHandshakeReceivedAsServer(conn, draft, request);
        String origin = request.getFieldValue("Origin");
        if (!AllowedOrigins.isAllowed(origin)) {
            logger.warn("Rejected a WebSocket connection from origin '{}'", origin);
            throw new InvalidDataException(CloseFrame.POLICY_VALIDATION, "Origin not allowed");
        }
        return response;
    }

    @Override
    public void onOpen(WebSocket conn, ClientHandshake handshake) {
        systemCommandHandler.sendSystemStatus(conn, null);
        systemCommandHandler.sendGroupsUpdate(conn);
    }

    @Override
    public void onClose(WebSocket conn, int code, String reason, boolean remote) {
        metricSubscribers.remove(conn);
        monitorCommandHandler.forget(conn);
    }

    /** Sends the live monitor's new messages; never lets an error stop the scheduler. */
    private void flushOutputMonitor() {
        try {
            monitorCommandHandler.flush();
        } catch (RuntimeException e) {
            logger.warn("Live monitor update failed: {}", e.getMessage());
        }
    }

    @Override
    public void onMessage(WebSocket conn, String message) {
        handleCommand(conn, message);
    }

    @Override
    public void onError(WebSocket conn, Exception ex) {
        totalErrors.incrementAndGet();
        if (conn != null) {
            sendError(conn, null, "INTERNAL_ERROR", "WebSocket error: " + ex.getMessage(), Map.of(
                "exception", ex.getClass().getSimpleName()
            ));
        }
    }

    @Override
    public void onStart() {
        startBackgroundTasks();
        setConnectionLostTimeout(30);
    }

    /**
     * Schedules the periodic metrics tick (throughput rates) and groups heartbeat. Called once
     * when the network server starts, or directly by a headless engine that never opens a port.
     */
    public void startBackgroundTasks() {
        scheduler.scheduleAtFixedRate(systemCommandHandler::emitMetricsTick, 1, 1, TimeUnit.SECONDS);
        scheduler.scheduleAtFixedRate(systemCommandHandler::emitGroupsHeartbeat, 1, 2, TimeUnit.SECONDS);
        // Live monitor: new messages to its subscribers in batches, a few times per second
        scheduler.scheduleAtFixedRate(this::flushOutputMonitor, 250, 250, TimeUnit.MILLISECONDS);
        scheduler.scheduleAtFixedRate(recordingCommandHandler::emitStatusTick, 1, 1, TimeUnit.SECONDS);
        scheduler.scheduleAtFixedRate(replayCommandHandler::emitStatusTick, 1, 1, TimeUnit.SECONDS);
    }

    /**
     * Creates an engine for the headless command line: it is never started as a network server
     * (no port is opened), so several engines can run side by side in one process and next to
     * the desktop application.
     *
     * @param connectorCatalogService the connector catalog, shared by every headless engine
     * @param stateRepository         where imported state is persisted (a no-op repository keeps
     *                                the desktop autosave untouched)
     * @return a new engine; call {@link #startBackgroundTasks()} once to enable the rate metrics
     */
    public static UiBridgeWebSocketServer createHeadless(ConnectorCatalogService connectorCatalogService,
                                                         StateRepository stateRepository) {
        return new UiBridgeWebSocketServer(
            new InetSocketAddress("localhost", 0),
            connectorCatalogService,
            stateRepository,
            new PluginInstallerImpl(AppPaths.current().pluginsDir(), AppPaths.current().sharedLibsDir()));
    }

    /**
     * @return the number of messages sent since the engine was created
     */
    public long getTotalMessages() {
        return totalMessages.get();
    }

    /**
     * @return the number of errors (failed sends, connector errors...) since the engine was created
     */
    public long getTotalErrors() {
        return totalErrors.get();
    }

    /**
     * @return messages sent during the last second (updated by the background tasks)
     */
    public double getMessagesPerSecond() {
        return bridgeContext.getMessagesPerSecond();
    }

    /**
     * @return ticks of the clock during the last second (updated by the background tasks)
     */
    public double getTicksPerSecond() {
        return bridgeContext.getTicksPerSecond();
    }

    /**
     * @return the tick settings of the clock now in use
     */
    public TickSettings getTickSettings() {
        return bridgeContext.getProjectSettings().tick();
    }

    /**
     * @return bytes sent during the last second (updated by the background tasks)
     */
    public double getNetworkUpPerSecond() {
        return bridgeContext.getNetworkUpPerSecond();
    }

    /**
     * Lists the flows whose connector failed to start, naming the connector and its version
     * when it is installed.
     *
     * @return one {@link StartProblem.Kind#CONNECTOR_FAILED} problem per flow in error, empty when
     *         every connector is up
     */
    public List<StartProblem> getConnectorErrors() {
        synchronized (stateLock) {
            List<StartProblem> errors = new ArrayList<>();
            for (GroupRuntime group : groupsById.values()) {
                for (FlowRuntime flow : group.flows) {
                    if (flow.hasError) {
                        String connector = connectorCatalogService.findLatestConnector(flow.technology)
                            .map(d -> d.getDisplayName() + " " + d.getPluginVersion() + ": ")
                            .orElse("");
                        errors.add(new StartProblem(StartProblem.Kind.CONNECTOR_FAILED, group.name, flow.name,
                            connector + flow.errorMessage, null));
                    }
                }
            }
            return errors;
        }
    }

    // Opens an output of a replay with the connector of the catalog
    private ConnectorSession openReplayOutput(String technology, Map<String, Object> config,
                                              ConnectorContext context) throws Exception {
        return connectorCatalogService.openSession(technology, config, context);
    }

    /**
     * Stops every group, the clock and the background tasks, writes any state still waiting to
     * be saved and closes the server.
     */
    public void shutdown() {
        stateCommandHandler.flushPendingState();
        synchronized (stateLock) {
            for (GroupRuntime group : groupsById.values()) {
                flowCommandHandler.stopGroupInternal(group);
            }
            // Through the context, so a recording being written is saved with its footer
            bridgeContext.setSystemRunning(false);
        }

        // Stops a replay and deletes the cache of the recording open in replay mode
        replayEngine.stop();
        replayService.close();
        tickClock.shutdown();
        flowCommandHandler.shutdown();
        scheduler.shutdownNow();
        try {
            stop(1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void initializeRuntime() {
        // Start empty as requested by user
        synchronized (stateLock) {
            groupsById.clear();
            variablesById.clear();
            connectorByFlowId.clear();
            systemRunning = false;
        }
    }

    /**
     * Writes the whole state to the repository now (see {@link StateCommandHandler#persistState()}).
     */
    public void persistState() {
        stateCommandHandler.persistState();
    }

    /**
     * Writes the whole state to the repository a little later, once for several edits in a row
     * (see {@link StateCommandHandler#schedulePersistState()}).
     */
    public void schedulePersistState() {
        stateCommandHandler.schedulePersistState();
    }

    /**
     * Entry point for desktop-mode commands (JCEF bridge).
     * This bypasses the WebSocket network layer but reuses the same business logic.
     * The virtual socket is created by the desktop package, so this engine has no JCEF reference.
     *
     * @param rawMessage the command received from the desktop UI
     * @param socket     the virtual socket of the desktop window, already set up to answer
     *                   this command; it becomes the desktop connection of this engine
     */
    public void handleDesktopCommand(String rawMessage, WebSocket socket) {
        desktopSocket.set(socket);
        handleCommand(socket, rawMessage);
    }

    private void handleCommand(WebSocket conn, String rawMessage) {
        String commandId = null;
        long startTime = System.currentTimeMillis();
        try {
            JsonNode root = objectMapper.readTree(rawMessage);
            String type = root.path("type").asText("");
            
            // Normalize commandId: prefer 'commandId', fallback to 'id' (backward compatibility)
            commandId = root.has(COMMAND_ID) ? root.path(COMMAND_ID).asText(null) : root.path("id").asText(null);
            
            String protocolVersion = root.path("protocolVersion").asText("");
            JsonNode payload = root.path("payload");
            String clientRequestId = payload != null ? payload.path(CLIENT_REQUEST_ID).asText(null) : null;

            if (type.isBlank() || commandId == null || commandId.isBlank()) {
                sendError(conn, commandId, clientRequestId, "INVALID_ENVELOPE", "Invalid command envelope", Map.of(
                    "reason", "Missing type or id/commandId"
                ));
                return;
            }

            MDC.put(COMMAND_ID, commandId);
            sendTrace(conn, commandId, "START", type, null, null);

            if (!PROTOCOL_VERSION.equals(protocolVersion)) {
                sendError(conn, commandId, clientRequestId, "PROTOCOL_VERSION_MISMATCH", "Unsupported protocol version: " + protocolVersion, Map.of(
                    "expected", PROTOCOL_VERSION,
                    "received", protocolVersion
                ));
                sendTrace(conn, commandId, "END", type, System.currentTimeMillis() - startTime, ERROR);
                return;
            }

            if (!SUPPORTED_COMMANDS.contains(type)) {
                sendError(conn, commandId, clientRequestId, "UNSUPPORTED_COMMAND", "Unsupported command: " + type, Map.of(
                    "command", type
                ));
                sendTrace(conn, commandId, "END", type, System.currentTimeMillis() - startTime, ERROR);
                return;
            }

            if (REFUSED_IN_REPLAY.contains(type) && replayService.isOpen()) {
                sendError(conn, commandId, clientRequestId, "REPLAY_MODE_ACTIVE",
                    "A recording is open: go back to the editor to run the simulation", Map.of("command", type));
                sendTrace(conn, commandId, "END", type, System.currentTimeMillis() - startTime, ERROR);
                return;
            }

            if (!dispatchProjectCommand(conn, type, payload, commandId)) {
                dispatchApplicationCommand(conn, type, payload, commandId);
            }
            sendTrace(conn, commandId, "END", type, System.currentTimeMillis() - startTime, "ok");
        } catch (Exception ex) {
            totalErrors.incrementAndGet();
            logger.error("Failed to process command {}: {}", commandId, ex.getMessage(), ex);
            sendError(conn, commandId, "INTERNAL_ERROR", "Failed to process command: " + ex.getMessage(), Map.of(
                "exception", ex.getClass().getSimpleName()
            ));
            if (commandId != null) {
                sendTrace(conn, commandId, "END", "UNKNOWN", System.currentTimeMillis() - startTime, ERROR);
            }
        } finally {
            MDC.remove(COMMAND_ID);
        }
    }

    /**
     * Runs a command that edits or runs the project: its groups, flows and variables.
     *
     * @return false when the command is not one of them
     */
    private boolean dispatchProjectCommand(WebSocket conn, String type, JsonNode payload, String commandId) {
        switch (type) {
            case "PAUSE_GROUP" -> groupCommandHandler.handlePauseGroup(conn, payload, commandId);
            case "CLONE_GROUP" -> groupCommandHandler.handleCloneGroup(conn, payload, commandId);
            case "CLONE_FLOW" -> flowCommandHandler.handleCloneFlow(conn, payload, commandId);
            case "START_GROUP" -> groupCommandHandler.handleStartGroup(conn, payload, commandId);
            case "STOP_GROUP" -> groupCommandHandler.handleStopGroup(conn, payload, commandId);
            case "CREATE_GROUP" -> groupCommandHandler.handleCreateGroup(conn, payload, commandId);
            case "DELETE_GROUP" -> groupCommandHandler.handleDeleteGroup(conn, payload, commandId);
            case "UPDATE_GROUP_CONFIG" -> groupCommandHandler.handleUpdateGroupConfig(conn, payload, commandId);
            case "REORDER_GROUPS" -> groupCommandHandler.handleReorderGroups(conn, payload, commandId);
            case "CREATE_OUTPUT" -> outputCommandHandler.handleCreateOutput(conn, payload, commandId);
            case "UPDATE_OUTPUT" -> outputCommandHandler.handleUpdateOutput(conn, payload, commandId);
            case "DELETE_OUTPUT" -> outputCommandHandler.handleDeleteOutput(conn, payload, commandId);
            case "SUBSCRIBE_OUTPUT_MONITOR" -> monitorCommandHandler.handleSubscribe(conn, payload, commandId);
            case "UNSUBSCRIBE_OUTPUT_MONITOR" -> monitorCommandHandler.handleUnsubscribe(conn, payload, commandId);
            case "OPEN_OUTPUT_FILE" -> monitorCommandHandler.handleOpenFile(conn, payload, commandId);
            case "CREATE_FLOW" -> flowCommandHandler.handleCreateFlow(conn, payload, commandId);
            case "DELETE_FLOW" -> flowCommandHandler.handleDeleteFlow(conn, payload, commandId);
            case "UPDATE_FLOW_CONFIG" -> flowCommandHandler.handleUpdateFlowConfig(conn, payload, commandId);
            case "CREATE_VARIABLE" -> variableCommandHandler.handleCreateVariable(conn, payload, commandId);
            case "DELETE_VARIABLE" -> variableCommandHandler.handleDeleteVariable(conn, payload, commandId);
            case "UPDATE_VARIABLE" -> variableCommandHandler.handleUpdateVariable(conn, payload, commandId);
            default -> {
                return false;
            }
        }
        return true;
    }

    /** Runs the commands about the state, the system, plugins, settings and updates. */
    private void dispatchApplicationCommand(WebSocket conn, String type, JsonNode payload, String commandId) {
        switch (type) {
            case "GET_INITIAL_STATE" -> stateCommandHandler.handleGetInitialState(conn, commandId);
            case "LOAD_STATE" -> stateCommandHandler.handleLoadState(conn, commandId);
            case "REQUEST_OPEN_PROJECT" -> stateCommandHandler.handleRequestOpenProject(conn, commandId, payload);
            case "CLOSE_WINDOW" -> handleCloseWindow(conn, commandId, payload);
            case "UPDATE_RECORDING" -> recordingCommandHandler.handleUpdateRecording(conn, payload, commandId);
            case "OPEN_RECORDING_FOLDER" -> recordingCommandHandler.handleOpenRecordingFolder(conn, payload, commandId);
            case "OPEN_RECORDING" -> replayCommandHandler.handleOpenRecording(conn, payload, commandId);
            case "CLOSE_RECORDING" -> replayCommandHandler.handleCloseRecording(conn, commandId);
            case "GET_REPLAY_MESSAGES" -> replayCommandHandler.handleGetReplayMessages(conn, payload, commandId);
            case "START_REPLAY" -> replayCommandHandler.handleStartReplay(conn, payload, commandId);
            case "GET_REPLAY_ANALYSIS" -> replayCommandHandler.handleGetReplayAnalysis(conn, payload, commandId);
            case "PAUSE_REPLAY" -> replayCommandHandler.handlePauseReplay(conn, commandId);
            case "RESUME_REPLAY" -> replayCommandHandler.handleResumeReplay(conn, commandId);
            case "STOP_REPLAY" -> replayCommandHandler.handleStopReplay(conn, commandId);
            case "SAVE_STATE" -> stateCommandHandler.handleSaveState(conn, commandId);
            case "SUBSCRIBE_METRICS" -> systemCommandHandler.handleSubscribeMetrics(conn, commandId);
            case "UNSUBSCRIBE_METRICS" -> systemCommandHandler.handleUnsubscribeMetrics(conn, commandId);
            case "GET_CONNECTOR_CATALOG" -> systemCommandHandler.handleGetConnectorCatalog(conn, commandId);
            case "GET_LATEST_CONNECTOR" -> systemCommandHandler.handleGetLatestConnector(conn, payload, commandId);
            case "START_SYSTEM" -> systemCommandHandler.handleStartSystem(conn, commandId);
            case "STOP_SYSTEM" -> systemCommandHandler.handleStopSystem(conn, commandId);
            case "PAUSE_SYSTEM" -> systemCommandHandler.handlePauseSystem(conn, commandId);
            case "RESUME_SYSTEM" -> systemCommandHandler.handleResumeSystem(conn, commandId);
            case "UI_LOG" -> systemCommandHandler.handleUiLog(conn, payload, commandId);
            case "VALIDATE_PLUGIN" -> pluginCommandHandler.handleValidatePlugin(conn, payload, commandId);
            case "INSTALL_PLUGIN" -> pluginCommandHandler.handleInstallPlugin(conn, payload, commandId);
            case "UNINSTALL_PLUGIN" -> pluginCommandHandler.handleUninstallPlugin(conn, payload, commandId);
            case "EXPORT_STATE" -> stateCommandHandler.handleExportState(conn, commandId, payload);
            case "IMPORT_STATE" -> stateCommandHandler.handleImportState(conn, commandId, payload);
            case "CONVERT_MESSAGE_FORMAT" -> handleConvertMessageFormat(conn, payload, commandId);
            case "UPDATE_SETTINGS" -> settingsCommandHandler.handleUpdateSettings(conn, payload, commandId);
            case "UPDATE_OUTPUT_FOLDER" -> settingsCommandHandler.handleUpdateOutputFolder(conn, payload, commandId);
            case "OPEN_OUTPUT_FOLDER" -> settingsCommandHandler.handleOpenOutputFolder(conn, commandId);
            case "CHECK_FOR_UPDATES" -> updateCommandHandler.handleCheckForUpdates(conn, commandId);
            case "INSTALL_UPDATE" -> updateCommandHandler.handleInstallUpdate(conn, payload, commandId);
            case "CANCEL_UPDATE" -> updateCommandHandler.handleCancelUpdate(conn, commandId);
            default -> sendError(conn, commandId, "UNSUPPORTED_COMMAND", "Unsupported command: " + type, Map.of(
                "command", type
            ));
        }
    }

    public void handleConvertMessageFormat(WebSocket conn, JsonNode payload, String commandId) {
        if (payload == null || !payload.isObject()) {
            sendError(conn, commandId, "INVALID_PAYLOAD", "CONVERT_MESSAGE_FORMAT requires a JSON object payload", null);
            return;
        }

        String content = payload.path("content").asText("");
        String sourceFormat = payload.path("sourceFormat").asText("json");
        String targetFormat = payload.path("targetFormat").asText("xml");
        String clientRequestId = payload.path(CLIENT_REQUEST_ID).asText(null);

        String converted = com.gensynth.core.flow.MessageFormatConverter.convert(content, sourceFormat, targetFormat);

        Map<String, Object> respPayload = new LinkedHashMap<>();
        respPayload.put(STATUS, "ok");
        respPayload.put(RESULT, "format_converted");
        respPayload.put("sourceFormat", sourceFormat);
        respPayload.put("targetFormat", targetFormat);
        respPayload.put("convertedContent", converted);
        if (clientRequestId != null) {
            respPayload.put(CLIENT_REQUEST_ID, clientRequestId);
        }

        sendMessage(conn, CONNECTION_STATUS, commandId, respPayload);
    }

    public String requireTextField(WebSocket conn, String commandId, JsonNode payload, String fieldName, String code, String commandName) {
        if (payload == null || !payload.isObject()) {
            sendError(conn, commandId, code, commandName + " requires a JSON object payload", Map.of(
                "field", fieldName
            ));
            return null;
        }

        String value = payload.path(fieldName).asText("");
        if (value.isBlank()) {
            sendError(conn, commandId, code, commandName + " requires " + fieldName, Map.of(
                "field", fieldName
            ));
            return null;
        }

        return value;
    }





    // ============ Plugin Management Handlers ============



    /**
     * Replaces the current runtime state with a complete state provided by the UI.
     * This is typically used after loading a project file from the UI in desktop mode.
     *
     * @param conn The WebSocket connection
     * @param commandId The ID of the command
     * @param payload The payload containing groups and variables
     */
    public void sendVariablesUpdate() {
        List<Map<String, Object>> payload = new ArrayList<>();
        synchronized (stateLock) {
            for (Variable variable : variablesById.values()) {
                payload.add(VariableCommandHandler.normalizeVariablePayloadForUi(variable.toPayload()));
            }
        }
        broadcastMessage("VARIABLE_UPDATE", payload);
    }

    /**
     * Sends the UI one variable that changed ({@code VARIABLE_CHANGED}), instead of every
     * variable as {@link #sendVariablesUpdate()} does.
     *
     * @param variable the variable as it is now
     */
    public void sendVariableChanged(Variable variable) {
        broadcastMessage("VARIABLE_CHANGED", VariableCommandHandler.normalizeVariablePayloadForUi(variable.toPayload()));
    }

    /**
     * Sends a standardized creation response to the client.
     *
     * @param conn The WebSocket connection
     * @param commandId The ID of the command being responded to
     * @param clientRequestId The client-side request ID for optimistic UI reconciliation
     * @param payload The entity payload (Group or Flow data)
     * @param resultType A string identifying the result type (e.g., "group_created")
     */
    public void sendCreatedResponse(WebSocket conn, String commandId, String clientRequestId, Map<String, Object> payload, String resultType) {
        Map<String, Object> responsePayload = new LinkedHashMap<>(payload);
        // The UI maps this payload as the created entity: an entity status (a group's "stopped")
        // must win over the generic "ok", which is only added when the entity has no status.
        responsePayload.putIfAbsent(STATUS, "ok");
        responsePayload.put(RESULT, resultType);
        if (clientRequestId != null) {
            responsePayload.put(CLIENT_REQUEST_ID, clientRequestId);
        }
        sendMessage(conn, CONNECTION_STATUS, commandId, responsePayload);
    }

    public void broadcastGroupsUpdate() {
        systemCommandHandler.broadcastGroupsUpdate();
    }

    /**
     * Broadcasts the live metrics of every flow (FLOWS_METRICS).
     */
    public void broadcastFlowsMetrics() {
        systemCommandHandler.broadcastFlowsMetrics();
    }

    public List<Map<String, Object>> toGroupsPayload() {
        synchronized (stateLock) {
            List<Map<String, Object>> groupsPayload = new ArrayList<>();
            for (GroupRuntime group : groupsById.values()) {
                groupsPayload.add(group.toPayload());
            }
            return groupsPayload;
        }
    }

    /**
     * @return every shared output of the project, as sent to the UI
     */
    public List<Map<String, Object>> toOutputsPayload() {
        synchronized (stateLock) {
            List<Map<String, Object>> outputsPayload = new ArrayList<>();
            for (SharedOutput output : outputsById.values()) {
                outputsPayload.add(output.toPayload());
            }
            return outputsPayload;
        }
    }

    /**
     * Broadcasts every shared output of the project (OUTPUTS_UPDATE).
     */
    public void broadcastOutputsUpdate() {
        broadcastMessage("OUTPUTS_UPDATE", toOutputsPayload());
    }

    public void broadcastSystemStatus() {
        systemCommandHandler.broadcastSystemStatus();
    }

    public void sendAck(WebSocket conn, String commandId, String result) {
        sendAck(conn, commandId, null, result);
    }

    public void sendAck(WebSocket conn, String commandId, String clientRequestId, String result) {
        sendAck(conn, commandId, clientRequestId, result, Map.of());
    }

    /**
     * Sends a successful acknowledgement including additional result fields
     * (e.g. the file path written by EXPORT_STATE).
     *
     * @param conn the WebSocket connection
     * @param commandId the command identifier
     * @param result the result code
     * @param extraFields additional fields merged into the ack payload
     */
    public void sendAck(WebSocket conn, String commandId, String result, Map<String, Object> extraFields) {
        sendAck(conn, commandId, null, result, extraFields);
    }

    private void sendAck(WebSocket conn, String commandId, String clientRequestId, String result,
            Map<String, Object> extraFields) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(COMMAND_ID, commandId);
        if (clientRequestId != null) {
            payload.put(CLIENT_REQUEST_ID, clientRequestId);
        }
        payload.put(STATUS, "ok");
        payload.put(RESULT, result);
        payload.putAll(extraFields);
        sendMessage(conn, CONNECTION_STATUS, commandId, payload);
    }



    public void sendError(WebSocket conn, String commandId, String code, String message, Map<String, Object> details) {
        sendError(conn, commandId, null, code, message, details);
    }

    public void sendError(WebSocket conn, String commandId, String clientRequestId, String code, String message, Map<String, Object> details) {
        Map<String, Object> payload = new LinkedHashMap<>();
        if (commandId != null) {
            payload.put(COMMAND_ID, commandId);
        }
        if (clientRequestId != null) {
            payload.put(CLIENT_REQUEST_ID, clientRequestId);
        }
        payload.put(STATUS, ERROR);
        payload.put("code", code);
        payload.put(MESSAGE, message);
        if (details != null && !details.isEmpty()) {
            payload.put("details", details);
        }
        sendMessage(conn, "ERROR", commandId, payload);
    }



    public void logToBackend(String level, String source, String message, String commandId) {
        if (commandId != null) {
            MDC.put(COMMAND_ID, commandId);
        }
        String formattedMessage = String.format("[%s] %s", source, message);
        switch (level.toLowerCase()) {
            case ERROR -> logger.error(formattedMessage);
            case "warn" -> logger.warn(formattedMessage);
            case "debug" -> logger.debug(formattedMessage);
            default -> logger.info(formattedMessage);
        }
        if (commandId != null) {
            MDC.remove(COMMAND_ID);
        }
    }

    public void sendLog(WebSocket conn, String level, String source, String message) {
        sendLog(conn, level, source, message, MDC.get(COMMAND_ID));
    }

    public void sendLog(WebSocket conn, String level, String source, String message, String commandId) {
        logToBackend(level, source, message, commandId);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", UUID.randomUUID().toString());
        payload.put(TIMESTAMP, Instant.now().toString());
        payload.put("level", level);
        payload.put("source", source);
        payload.put(MESSAGE, message);
        if (commandId != null) {
            payload.put(COMMAND_ID, commandId);
        }
        sendMessage(conn, "LOG_ENTRY", commandId, payload);
    }

    public void sendLogToAll(String level, String source, String message) {
        sendLogToAll(level, source, message, MDC.get(COMMAND_ID));
    }

    public void sendLogToAll(String level, String source, String message, String commandId) {
        logToBackend(level, source, message, commandId);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", UUID.randomUUID().toString());
        payload.put(TIMESTAMP, Instant.now().toString());
        payload.put("level", level);
        payload.put("source", source);
        payload.put(MESSAGE, message);
        if (commandId != null) {
            payload.put(COMMAND_ID, commandId);
        }
        broadcastMessage("LOG_ENTRY", commandId, payload);
    }

    private void sendTrace(WebSocket conn, String commandId, String type, String operation, Long durationMs, String status) {
        String msg = String.format("[%s] %s%s", type, operation, durationMs != null ? " (" + durationMs + "ms)" : "");
        logToBackend(status != null && status.equals(ERROR) ? ERROR : "debug", "TRACE", msg, commandId);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(COMMAND_ID, commandId);
        payload.put("type", type);
        payload.put("operation", operation);
        payload.put(TIMESTAMP, System.currentTimeMillis());
        if (durationMs != null) {
            payload.put("durationMs", durationMs);
        }
        if (status != null) {
            payload.put(STATUS, status);
        }
        sendMessage(conn, "TRACE_EVENT", commandId, payload);
    }


    public void broadcastMessage(String type, Object payload) {
        broadcastMessage(type, null, payload);
    }

    public void broadcastMessage(String type, String commandId, Object payload) {
        for (WebSocket connection : getConnections()) {
            if (connection != null && connection.isOpen()) {
                sendMessage(connection, type, commandId, payload);
            }
        }
        WebSocket desktop = desktopSocket.get();
        if (desktop != null) {
            sendMessage(desktop, type, commandId, payload);
        }
    }

    public void sendMessage(WebSocket conn, String type, Object payload) {
        sendMessage(conn, type, null, payload);
    }

    public void sendMessage(WebSocket conn, String type, String commandId, Object payload) {
        if (conn == null || !conn.isOpen()) {
            return;
        }

        try {
            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("type", type);
            envelope.put(TIMESTAMP, System.currentTimeMillis());
            envelope.put("protocolVersion", PROTOCOL_VERSION);
            if (commandId != null) {
                envelope.put(COMMAND_ID, commandId);
            }
            envelope.put("payload", payload);
            conn.send(objectMapper.writeValueAsString(envelope));
        } catch (Exception ex) {
            totalErrors.incrementAndGet();
            logger.error("Failed to send message: {}", ex.getMessage());
        }
    }
}
