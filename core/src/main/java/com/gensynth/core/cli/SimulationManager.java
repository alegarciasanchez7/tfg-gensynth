package com.gensynth.core.cli;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gensynth.core.api.IReplayEngine;
import com.gensynth.core.api.IReplayService;
import com.gensynth.core.api.ISimulationManager;
import com.gensynth.core.config.AppPaths;
import com.gensynth.core.config.DevicePreferences;
import com.gensynth.core.config.FolderAccess;
import com.gensynth.core.connectors.runtime.ConnectorCatalogService;
import com.gensynth.core.connectors.runtime.ConnectorDescriptor;
import com.gensynth.core.model.OutputFolderInfo;
import com.gensynth.core.model.ProjectReport;
import com.gensynth.core.model.RecordingOptions;
import com.gensynth.core.model.SimulationSnapshot;
import com.gensynth.core.model.TickSettings;
import com.gensynth.core.persistence.ProjectFileFormat;
import com.gensynth.core.recording.RecordingCodec;
import com.gensynth.core.recording.RecordingFormat;
import com.gensynth.core.recording.RecordingIndex;
import com.gensynth.core.recording.RecordingReport;
import com.gensynth.core.recording.ReplayClock;
import com.gensynth.core.recording.ReplayEngine;
import com.gensynth.core.recording.ReplayRequest;
import com.gensynth.core.recording.ReplayService;
import com.gensynth.core.recording.ReplayStatus;
import com.gensynth.core.ws.handler.RecordingCommandHandler;
import com.gensynth.plugin.api.ConnectorContext;
import com.gensynth.plugin.api.ConnectorSession;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Keeps the simulations of one command line session. Each project file gets an id the first time
 * it starts (1, 2, 3... in that order) and keeps it for the whole session: starting it again
 * after it stopped is a new run with the same id, its counters back at zero. A failed start does
 * not use an id, and a project file can only run once at a time.
 */
public class SimulationManager implements ISimulationManager {

    /**
     * Opens the output folder of a new simulation.
     */
    @FunctionalInterface
    public interface OutputFolders {

        /**
         * @param warnings receives what the user should know about the folder (for example, that
         *                 the chosen one cannot be written and the default one is used instead)
         * @return base path of the session folder; the simulation id is appended to it
         */
        String newSession(Consumer<String> warnings);

        /**
         * @param warnings receives what the user should know about the folder
         * @return folder of the files written by a replay: {@code REPLAY_FILES_<date>} next to
         *         the session folders
         */
        default String newReplay(Consumer<String> warnings) {
            Path session = Path.of(newSession(warnings)).toAbsolutePath();
            Path parent = session.getParent();
            return AppPaths.newReplayOutputDir(parent != null ? parent : session);
        }

        /**
         * @return the folder where the next sessions create their folder
         * @throws IllegalStateException if these folders have no preference to read
         */
        default OutputFolderInfo current() {
            throw new IllegalStateException(NO_OUTPUT_PREFERENCE);
        }

        /**
         * Changes the folder where the next sessions create their folder.
         *
         * @param folder an absolute folder, or null for the default one
         * @return the folder now in use
         * @throws IllegalArgumentException if the folder is not absolute or cannot be written
         * @throws IllegalStateException    if these folders have no preference, or it cannot be saved
         */
        default OutputFolderInfo change(Path folder) {
            throw new IllegalStateException(NO_OUTPUT_PREFERENCE);
        }
    }

    /** Folder of the uncompressed copy of the recording of {@code replay}, in the state folder. */
    static final String REPLAY_CACHE_FOLDER = "replay-cache-cli";
    private static final String NO_OUTPUT_PREFERENCE = "The output folder cannot be changed in this session";

    /**
     * Output folders inside the folder saved in the preferences file of the desktop application.
     * The file is read again on every use, so a folder changed in the desktop application applies
     * without reopening the command line, and one changed here applies to the desktop application
     * the next time it opens.
     *
     * @param preferencesFile the preferences file of the desktop application
     * @param defaultFolder   folder used when none was chosen or the chosen one cannot be written
     */
    record PreferredOutputFolders(Path preferencesFile, Path defaultFolder) implements OutputFolders {

        @Override
        public String newSession(Consumer<String> warnings) {
            return AppPaths.newSessionOutputDir(preferences().sessionsFolder(defaultFolder, warnings));
        }

        @Override
        public String newReplay(Consumer<String> warnings) {
            return AppPaths.newReplayOutputDir(preferences().sessionsFolder(defaultFolder, warnings));
        }

        @Override
        public OutputFolderInfo current() {
            Path defaultPath = defaultFolder.toAbsolutePath();
            Path chosen = preferences().outputFolder().orElse(null);
            return new OutputFolderInfo(chosen != null ? chosen : defaultPath, defaultPath, chosen != null);
        }

        @Override
        public OutputFolderInfo change(Path folder) {
            if (folder != null) {
                if (!folder.isAbsolute()) {
                    throw new IllegalArgumentException("The output folder must be a full path: " + folder);
                }
                if (!DevicePreferences.isWritableFolder(folder)) {
                    throw new IllegalArgumentException(FolderAccess.noPermissionMessage(folder));
                }
            }
            try {
                preferences().setOutputFolder(folder);
            } catch (IOException e) {
                throw new IllegalStateException("Could not save the output folder: " + e.getMessage(), e);
            }
            return current();
        }

        private DevicePreferences preferences() {
            return new DevicePreferences(preferencesFile);
        }
    }

    /** Loads the connector plugins: once at the start and again after every plugin change. */
    private final Supplier<ConnectorCatalogService> catalogFactory;
    /** Catalog of the next simulations (the running ones keep the catalog they started with). */
    private final AtomicReference<ConnectorCatalogService> connectorCatalog = new AtomicReference<>();
    private final OutputFolders outputFolders;
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private final Map<Integer, HeadlessSimulation> simulations = new LinkedHashMap<>();
    /** The recording of {@code replay}, with its cache apart from the desktop application's. */
    private final IReplayService replayService = new ReplayService(
        AppPaths.current().stateDir().resolve(REPLAY_CACHE_FOLDER), new RecordingCodec());
    private final IReplayEngine replayEngine = new ReplayEngine(this::openReplayOutput, ReplayClock.SYSTEM, status -> { });
    private final Object replayLock = new Object();
    private int nextId = 1;

    /**
     * Uses the installed connector plugins and the output folder chosen in the desktop
     * application (Settings → Save &amp; Storage), or the default one of {@link AppPaths}.
     */
    public SimulationManager() {
        this(() -> new ConnectorCatalogService(AppPaths.current().pluginsDir(), AppPaths.current().sharedLibsDir()),
             preferredOutputFolders(AppPaths.current().stateDir().resolve(DevicePreferences.FILE_NAME),
                 AppPaths.current().outputsHome()));
    }

    /**
     * @param catalogFactory   loads the connector plugins; called now and after every plugin change
     *                         ({@link #changeConnectors})
     * @param outputDirFactory builds the base output folder of a new session; the simulation id
     *                         is appended so two simulations never share a folder
     */
    public SimulationManager(Supplier<ConnectorCatalogService> catalogFactory, Supplier<String> outputDirFactory) {
        this(catalogFactory, warnings -> outputDirFactory.get());
    }

    /**
     * @param catalogFactory loads the connector plugins; called now and after every plugin change
     *                       ({@link #changeConnectors})
     * @param outputFolders  opens the output folder of each new simulation
     */
    public SimulationManager(Supplier<ConnectorCatalogService> catalogFactory, OutputFolders outputFolders) {
        this.catalogFactory = catalogFactory;
        this.connectorCatalog.set(catalogFactory.get());
        this.outputFolders = outputFolders;
    }

    /**
     * Output folders in the folder chosen in the desktop application, as its own sessions do.
     * The preferences file is read on every start, so a folder changed in the desktop
     * application applies without reopening the command line.
     *
     * @param preferencesFile the preferences file of the desktop application
     * @param defaultFolder   folder used when none was chosen or the chosen one cannot be written
     * @return the output folders
     */
    static OutputFolders preferredOutputFolders(Path preferencesFile, Path defaultFolder) {
        return new PreferredOutputFolders(preferencesFile, defaultFolder);
    }

    @Override
    public OutputFolderInfo outputFolder() {
        return outputFolders.current();
    }

    @Override
    public OutputFolderInfo changeOutputFolder(Path folder) {
        return outputFolders.change(folder);
    }

    @Override
    public synchronized SimulationSnapshot start(Path configFile, RecordingOptions recording) {
        Path file = resolveProjectFile(configFile);
        Integer knownId = null;
        for (Map.Entry<Integer, HeadlessSimulation> entry : simulations.entrySet()) {
            if (entry.getValue().configFile().equals(file)) {
                if (entry.getValue().isRunning()) {
                    throw new IllegalStateException("'" + file.getFileName() + "' is already running with id "
                        + entry.getKey());
                }
                knownId = entry.getKey();
            }
        }
        JsonNode project = readProject(file);

        // A file started before keeps its id; a new one gets the next free id
        int id = knownId != null ? knownId : nextId;
        List<String> warnings = new ArrayList<>();
        String outputDir = outputFolders.newSession(warnings::add) + "_sim" + id;
        Path recordingFile = recording == null ? null : recordingFile(recording, file, Path.of(outputDir));
        HeadlessSimulation simulation = new HeadlessSimulation(
            id, file, project, outputDir, warnings, connectorCatalog.get());
        if (recordingFile != null) {
            simulation.record(recordingFile, recording.results());
        }
        simulation.start();
        if (knownId == null) {
            nextId++;
        }
        // Replacing the entry keeps its place in the list
        simulations.put(id, simulation);
        return simulation.snapshot();
    }

    /**
     * The file of a recording: the one asked for, or {@code recordings/<project>_<date>.gsrec} in
     * the folder of the output folders (next to the session folder). Its folder is created and
     * must be writable.
     */
    private static Path recordingFile(RecordingOptions recording, Path projectFile, Path sessionFolder) {
        Path target;
        if (recording.file() != null) {
            target = Path.of(RecordingFormat.ensureExtension(recording.file().toAbsolutePath().toString()));
        } else {
            String name = projectFile.getFileName().toString();
            if (name.endsWith(ProjectFileFormat.EXTENSION)) {
                name = name.substring(0, name.length() - ProjectFileFormat.EXTENSION.length());
            }
            Path base = sessionFolder.toAbsolutePath().getParent();
            target = base.resolve(RecordingCommandHandler.RECORDINGS_FOLDER)
                .resolve(RecordingFormat.defaultFileName(name, LocalDateTime.now()));
        }
        Path folder = target.getParent();
        try {
            Files.createDirectories(folder);
        } catch (IOException | SecurityException e) {
            throw new IllegalArgumentException(FolderAccess.noPermissionMessage(folder));
        }
        if (!FolderAccess.canWriteIn(folder)) {
            throw new IllegalArgumentException(FolderAccess.noPermissionMessage(folder));
        }
        return target;
    }

    @Override
    public ProjectReport inspect(Path configFile) {
        Path file = resolveProjectFile(configFile);
        JsonNode project = readProject(file);
        ConnectorCatalogService catalog = connectorCatalog.get();
        Map<String, String> connectors = new HashMap<>();
        List<String> technologies = new ArrayList<>();
        for (JsonNode group : project.path("groups")) {
            for (JsonNode flow : group.path("flows")) {
                // Same default as FlowDefinition.fromPayload
                technologies.add(flow.path("technology").asText("rabbitmq"));
            }
        }
        for (JsonNode output : project.path("outputs")) {
            technologies.add(output.path("technology").asText(""));
        }
        for (String technology : technologies) {
            catalog.findLatestConnector(technology).ifPresent(descriptor ->
                connectors.put(technology, descriptor.getDisplayName() + " " + descriptor.getPluginVersion()));
        }
        return new ProjectReport(file, project, HeadlessSimulation.check(project, catalog), connectors);
    }

    @Override
    public synchronized SimulationSnapshot stop(int id) {
        HeadlessSimulation simulation = running(id);
        simulation.stop();
        return simulation.snapshot();
    }

    @Override
    public synchronized SimulationSnapshot changeTick(int id, TickSettings tick) {
        HeadlessSimulation simulation = running(id);
        simulation.changeTick(tick);
        return simulation.snapshot();
    }

    private HeadlessSimulation running(int id) {
        HeadlessSimulation simulation = simulations.get(id);
        if (simulation == null) {
            throw new IllegalArgumentException("There is no simulation with id " + id);
        }
        if (!simulation.isRunning()) {
            throw new IllegalStateException("Simulation " + id + " is already stopped");
        }
        return simulation;
    }

    @Override
    public synchronized List<SimulationSnapshot> stopAll() {
        List<SimulationSnapshot> stopped = new ArrayList<>();
        for (HeadlessSimulation simulation : simulations.values()) {
            if (simulation.isRunning()) {
                simulation.stop();
                stopped.add(simulation.snapshot());
            }
        }
        return stopped;
    }

    @Override
    public synchronized List<SimulationSnapshot> list() {
        List<SimulationSnapshot> snapshots = new ArrayList<>();
        for (HeadlessSimulation simulation : simulations.values()) {
            snapshots.add(simulation.snapshot());
        }
        return snapshots;
    }

    @Override
    public List<ConnectorDescriptor> connectors() {
        return connectorCatalog.get().listAvailableConnectors();
    }

    @Override
    public synchronized <T> T changeConnectors(Supplier<T> change) {
        if (simulations.values().stream().anyMatch(HeadlessSimulation::isRunning)) {
            throw new IllegalStateException("Stop the running simulations before changing the connector plugins");
        }
        connectorCatalog.get().getPluginManager().unloadExternalPlugins();
        try {
            return change.get();
        } finally {
            connectorCatalog.set(catalogFactory.get());
        }
    }

    @Override
    public RecordingReport inspectRecording(Path recording) {
        synchronized (replayLock) {
            Path file = existingRecording(recording);
            Optional<RecordingIndex> open = replayService.current().filter(index -> index.file().equals(file));
            if (open.isPresent()) {
                return RecordingReport.of(open.get());
            }
            if (!replayEngine.status().isActive()) {
                return RecordingReport.of(openRecording(file));
            }
            // A replay of another file is running: read this one apart, without closing it
            try (RecordingIndex index = RecordingIndex.open(file,
                AppPaths.current().stateDir().resolve(REPLAY_CACHE_FOLDER + "-see"), new RecordingCodec())) {
                return RecordingReport.of(index);
            } catch (IOException e) {
                throw new IllegalArgumentException("Cannot read " + recording + ": " + e.getMessage(), e);
            }
        }
    }

    @Override
    public ReplayStatus startReplay(Path recording, ReplayRequest request) {
        synchronized (replayLock) {
            if (replayEngine.status().isActive()) {
                throw new IllegalStateException("A replay is already running: stop it first (replay stop)");
            }
            Path file = existingRecording(recording);
            RecordingIndex index = replayService.current()
                .filter(open -> open.file().equals(file))
                .orElseGet(() -> openRecording(file));
            replayEngine.start(index, request, outputFolders.newReplay(warning -> { }));
            return replayEngine.status();
        }
    }

    private static Path existingRecording(Path recording) {
        if (!Files.isRegularFile(recording)) {
            throw new IllegalArgumentException("File not found: " + recording);
        }
        return recording.toAbsolutePath().normalize();
    }

    private RecordingIndex openRecording(Path file) {
        try {
            return replayService.open(file);
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot read " + file + ": " + e.getMessage(), e);
        }
    }

    @Override
    public ReplayStatus pauseReplay() {
        if (!"running".equals(replayEngine.status().state())) {
            throw new IllegalStateException("No replay is running: start one with replay <file.gsrec>");
        }
        replayEngine.pause();
        return replayEngine.status();
    }

    @Override
    public ReplayStatus resumeReplay() {
        if (!"paused".equals(replayEngine.status().state())) {
            throw new IllegalStateException("No replay is paused");
        }
        replayEngine.resume();
        return replayEngine.status();
    }

    @Override
    public ReplayStatus replayStatus() {
        return replayEngine.status();
    }

    @Override
    public ReplayStatus stopReplay() {
        replayEngine.stop();
        return replayEngine.status();
    }

    // Opens an output of a replay with the connectors of the next simulations
    private ConnectorSession openReplayOutput(String technology, Map<String, Object> config,
                                              ConnectorContext context) throws Exception {
        return connectorCatalog.get().openSession(technology, config, context);
    }

    @Override
    public synchronized void shutdown() {
        stopAll();
        replayEngine.stop();
        replayService.close();
    }

    /**
     * Reads a project file, with the same checks and messages as {@link #start}.
     *
     * @param configFile the {@code .gsynth} project file
     * @return the parsed and validated project
     * @throws IllegalArgumentException if the file does not exist or is not a valid project
     */
    static JsonNode readProjectFile(Path configFile) {
        return readProject(resolveProjectFile(configFile));
    }

    private static Path resolveProjectFile(Path configFile) {
        if (!Files.isRegularFile(configFile)) {
            throw new IllegalArgumentException("File not found: " + configFile);
        }
        try {
            return configFile.toRealPath();
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot read " + configFile + ": " + e.getMessage(), e);
        }
    }

    private static JsonNode readProject(Path file) {
        try {
            return ProjectFileFormat.read(file, OBJECT_MAPPER);
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot read " + file + ": " + e.getMessage(), e);
        }
    }
}
