package com.gensynth.core.persistence;

import com.gensynth.core.config.AppPaths;
import com.gensynth.core.config.FolderAccess;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.gensynth.core.model.GroupDefinition;
import com.gensynth.core.model.ProjectSettings;
import com.gensynth.core.model.SharedOutput;
import com.gensynth.core.model.Variable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * JSON-based implementation of StateRepository.
 *
 * Persists state to JSON files in a configurable directory:
 * - groups.json: All GroupDefinition objects with nested FlowDefinition
 * - variables.json: All Variable objects
 * - settings.json: Project settings (tick clock configuration)
 *
 * Files are automatically created if they don't exist. If loading from a
 * non-existent file, returns an empty list.
 */
public class JsonStateRepositoryImpl implements StateRepository {

    private static final Logger logger = LoggerFactory.getLogger(JsonStateRepositoryImpl.class);

    private static final String GROUPS_FILE = "groups.json";
    private static final String VARIABLES_FILE = "variables.json";
    private static final String SETTINGS_FILE = "settings.json";
    private static final String OUTPUTS_FILE = "outputs.json";

    private final String stateDirectory;
    private final ObjectMapper objectMapper;
    private boolean initialized = false;

    /**
     * Creates a JsonStateRepositoryImpl with a custom state directory.
     *
     * @param stateDirectory Path to directory where state files will be stored
     */
    public JsonStateRepositoryImpl(String stateDirectory) {
        this.stateDirectory = stateDirectory != null ? stateDirectory : AppPaths.current().stateDir().toString();
        this.objectMapper = new ObjectMapper();
        this.objectMapper.enable(SerializationFeature.INDENT_OUTPUT);
        this.initialized = initializeDirectory();
    }

    /**
     * Creates a JsonStateRepositoryImpl with the default state directory ({@link AppPaths#stateDir()}).
     */
    public JsonStateRepositoryImpl() {
        this(null);
    }

    /**
     * Initializes the state directory if it doesn't exist.
     *
     * @return true if directory is ready, false if initialization failed
     */
    private boolean initializeDirectory() {
        try {
            Path path = Paths.get(stateDirectory);
            Files.createDirectories(path);
            return true;
        } catch (IOException e) {
            logger.error("Failed to initialize state directory: {}", stateDirectory, e);
            return false;
        }
    }

    @Override
    public List<GroupDefinition> loadGroups() throws StateRepositoryException {
        if (!initialized) {
            throw new StateRepositoryException("Repository not initialized");
        }

        File file = new File(stateDirectory, GROUPS_FILE);
        if (!file.exists()) {
            return new ArrayList<>();
        }

        try {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> data = objectMapper.readValue(file, List.class);
            List<GroupDefinition> groups = new ArrayList<>();
            for (Map<String, Object> groupData : data) {
                groups.add(GroupDefinition.fromPayload(groupData));
            }
            return groups;
        } catch (IOException e) {
            throw new StateRepositoryException("Failed to load groups from " + file.getAbsolutePath(), e);
        }
    }

    @Override
    public void saveGroups(List<GroupDefinition> groups) throws StateRepositoryException {
        if (!initialized) {
            throw new StateRepositoryException("Repository not initialized");
        }

        File file = new File(stateDirectory, GROUPS_FILE);
        try {
            List<Map<String, Object>> data = new ArrayList<>();
            for (GroupDefinition group : groups) {
                data.add(group.toPayload());
            }
            objectMapper.writeValue(file, data);
        } catch (IOException e) {
            throw new StateRepositoryException("Failed to save groups to " + file.getAbsolutePath(), e);
        }
    }

    @Override
    public List<Variable> loadVariables() throws StateRepositoryException {
        if (!initialized) {
            throw new StateRepositoryException("Repository not initialized");
        }

        File file = new File(stateDirectory, VARIABLES_FILE);
        if (!file.exists()) {
            return new ArrayList<>();
        }

        try {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> data = objectMapper.readValue(file, List.class);
            List<Variable> variables = new ArrayList<>();
            for (Map<String, Object> varData : data) {
                variables.add(Variable.fromPayload(varData));
            }
            return variables;
        } catch (IOException e) {
            throw new StateRepositoryException("Failed to load variables from " + file.getAbsolutePath(), e);
        }
    }

    @Override
    public void saveVariables(List<Variable> variables) throws StateRepositoryException {
        if (!initialized) {
            throw new StateRepositoryException("Repository not initialized");
        }

        File file = new File(stateDirectory, VARIABLES_FILE);
        try {
            List<Map<String, Object>> data = new ArrayList<>();
            for (Variable variable : variables) {
                data.add(variable.toPayload());
            }
            objectMapper.writeValue(file, data);
        } catch (IOException e) {
            throw new StateRepositoryException("Failed to save variables to " + file.getAbsolutePath(), e);
        }
    }

    @Override
    public ProjectSettings loadSettings() throws StateRepositoryException {
        if (!initialized) {
            throw new StateRepositoryException("Repository not initialized");
        }

        File file = new File(stateDirectory, SETTINGS_FILE);
        if (!file.exists()) {
            return ProjectSettings.defaults();
        }

        try {
            return ProjectSettings.fromPayload(objectMapper.readValue(file, Map.class));
        } catch (IOException e) {
            throw new StateRepositoryException("Failed to load settings from " + file.getAbsolutePath(), e);
        }
    }

    @Override
    public void saveSettings(ProjectSettings settings) throws StateRepositoryException {
        if (!initialized) {
            throw new StateRepositoryException("Repository not initialized");
        }

        File file = new File(stateDirectory, SETTINGS_FILE);
        try {
            objectMapper.writeValue(file, settings.toPayload());
        } catch (IOException e) {
            throw new StateRepositoryException("Failed to save settings to " + file.getAbsolutePath(), e);
        }
    }

    @Override
    public List<SharedOutput> loadOutputs() throws StateRepositoryException {
        if (!initialized) {
            throw new StateRepositoryException("Repository not initialized");
        }
        File file = new File(stateDirectory, OUTPUTS_FILE);
        if (!file.exists()) {
            return new ArrayList<>();
        }
        try {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> data = objectMapper.readValue(file, List.class);
            List<SharedOutput> outputs = new ArrayList<>();
            for (Map<String, Object> outputData : data) {
                outputs.add(SharedOutput.fromPayload(outputData));
            }
            return outputs;
        } catch (IOException | IllegalArgumentException e) {
            throw new StateRepositoryException("Failed to load shared outputs from " + file.getAbsolutePath(), e);
        }
    }

    @Override
    public void saveOutputs(List<SharedOutput> outputs) throws StateRepositoryException {
        if (!initialized) {
            throw new StateRepositoryException("Repository not initialized");
        }
        File file = new File(stateDirectory, OUTPUTS_FILE);
        try {
            List<Map<String, Object>> data = new ArrayList<>();
            for (SharedOutput output : outputs) {
                data.add(output.toPayload());
            }
            objectMapper.writeValue(file, data);
        } catch (IOException e) {
            throw new StateRepositoryException("Failed to save shared outputs to " + file.getAbsolutePath(), e);
        }
    }

    @Override
    public void clear() throws StateRepositoryException {
        try {
            for (String fileName : List.of(GROUPS_FILE, VARIABLES_FILE, SETTINGS_FILE, OUTPUTS_FILE)) {
                Files.deleteIfExists(new File(stateDirectory, fileName).toPath());
            }
        } catch (IOException e) {
            throw new StateRepositoryException("Failed to clear state directory", e);
        }
    }

    @Override
    public void exportState(Path targetFile, List<GroupDefinition> groups, List<Variable> variables,
                            List<SharedOutput> outputs, ProjectSettings settings) throws StateRepositoryException {
        try {
            Map<String, Object> exportData = new java.util.LinkedHashMap<>();
            
            List<Map<String, Object>> groupsData = new ArrayList<>();
            for (GroupDefinition group : groups) {
                groupsData.add(group.toPayload());
            }
            
            List<Map<String, Object>> variablesData = new ArrayList<>();
            for (Variable variable : variables) {
                variablesData.add(variable.toPayload());
            }
            
            exportData.put("format", ProjectFileFormat.FORMAT_ID);
            exportData.put("version", ProjectFileFormat.VERSION);
            exportData.put("exportedAt", java.time.Instant.now().toString());
            exportData.put("groups", groupsData);
            exportData.put("variables", variablesData);
            List<Map<String, Object>> outputsData = new ArrayList<>();
            for (SharedOutput output : outputs) {
                outputsData.add(output.toPayload());
            }
            exportData.put("outputs", outputsData);
            exportData.put("settings", (settings != null ? settings : ProjectSettings.defaults()).toPayload());

            // NIO streams report a missing permission as AccessDeniedException (java.io only gives
            // a generic FileNotFoundException), so the message can explain the cause
            try (OutputStream out = Files.newOutputStream(targetFile)) {
                objectMapper.writeValue(out, exportData);
            }
        } catch (IOException e) {
            throw new StateRepositoryException(exportFailureMessage(targetFile, e), e);
        }
    }

    /**
     * Builds the message of a failed export, naming the cause so the user knows what to change.
     *
     * @param targetFile the file that could not be written
     * @param error      the error raised while writing it
     * @return the message for the user
     */
    static String exportFailureMessage(Path targetFile, IOException error) {
        Path absolute = targetFile.toAbsolutePath();
        if (error instanceof AccessDeniedException) {
            Path folder = absolute.getParent() != null ? absolute.getParent() : absolute;
            return FolderAccess.noPermissionMessage(folder);
        }
        String cause = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
        return "Could not write " + absolute + ": " + cause;
    }

    @Override
    public String getStateDirectory() {
        return stateDirectory;
    }

    @Override
    public boolean isReady() {
        return initialized;
    }
}
