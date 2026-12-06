package com.gensynth.core.api;

import com.gensynth.core.connectors.runtime.ConnectorDescriptor;
import com.gensynth.core.model.OutputFolderInfo;
import com.gensynth.core.model.ProjectReport;
import com.gensynth.core.model.RecordingOptions;
import com.gensynth.core.model.SimulationSnapshot;
import com.gensynth.core.model.TickSettings;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;

/**
 * Runs project files headlessly for the command line. Each project file gets a session id the
 * first time it starts, assigned in start order from 1, and keeps it while the manager lives:
 * starting it again after it stopped reuses its id.
 */
public interface ISimulationManager {

    /**
     * Loads a project file and starts all its groups. A file that already ran in this session
     * keeps its id, and the new run starts its counters from zero.
     *
     * @param configFile the {@code .gsynth} project file
     * @return the started simulation
     * @throws IllegalArgumentException if the file does not exist or is not a valid project
     * @throws IllegalStateException    if the file is already running, or the project cannot
     *                                  start (e.g. cyclic variable references); the exception
     *                                  lists every reason found
     */
    default SimulationSnapshot start(Path configFile) {
        return start(configFile, null);
    }

    /**
     * Same as {@link #start(Path)}, recording every message of the run in a {@code .gsrec} file.
     *
     * @param configFile the {@code .gsynth} project file
     * @param recording  what to record, or null for no recording
     * @return the started simulation
     * @throws IllegalArgumentException if the file is not a valid project, or the recording file
     *                                  cannot be written
     * @throws IllegalStateException    if the file is already running or the project cannot start
     */
    SimulationSnapshot start(Path configFile, RecordingOptions recording);

    /**
     * Reads a project file and checks it without running it: nothing is started and no
     * connection is opened.
     *
     * @param configFile the {@code .gsynth} project file
     * @return the project with what would stop it from starting
     * @throws IllegalArgumentException if the file does not exist or is not a valid project
     */
    ProjectReport inspect(Path configFile);

    /**
     * Changes the tick of a running simulation live, without restarting it. The project file
     * is not modified.
     *
     * @param id   the session id
     * @param tick the new tick settings
     * @return the simulation with its new tick
     * @throws IllegalArgumentException if no simulation has that id
     * @throws IllegalStateException    if the simulation is stopped
     */
    SimulationSnapshot changeTick(int id, TickSettings tick);

    /**
     * Stops a running simulation and closes its connectors.
     *
     * @param id the session id
     * @return the stopped simulation with its final counters
     * @throws IllegalArgumentException if no simulation has that id
     * @throws IllegalStateException    if the simulation is already stopped
     */
    SimulationSnapshot stop(int id);

    /**
     * Stops every running simulation.
     *
     * @return the simulations that were stopped, in id order (empty if none was running)
     */
    List<SimulationSnapshot> stopAll();

    /**
     * @return every simulation of the session, running or stopped, in id order
     */
    List<SimulationSnapshot> list();

    /**
     * @return the connectors the next simulations can use (included and imported), sorted by id
     *         and version
     */
    List<ConnectorDescriptor> connectors();

    /**
     * Changes the installed connector plugins and loads them again, so the next simulations use
     * them without restarting. The imported plugins are released first, so their JAR files can
     * be replaced or deleted; they are loaded again even if the change fails.
     *
     * @param change installs or removes plugins
     * @param <T>    what the change returns
     * @return what the change returned
     * @throws IllegalStateException if a simulation is running (its connectors are in use)
     */
    <T> T changeConnectors(Supplier<T> change);

    /**
     * @return the folder where the next simulations create their output folder
     */
    OutputFolderInfo outputFolder();

    /**
     * Changes the folder where the next simulations create their output folder. It is saved as
     * a preference of this computer, shared with the desktop application; running simulations
     * keep writing where they started.
     *
     * @param folder an absolute folder, created when missing, or null to go back to the default one
     * @return the folder now in use
     * @throws IllegalArgumentException if the folder is not absolute or cannot be written
     * @throws IllegalStateException    if the preference cannot be saved
     */
    OutputFolderInfo changeOutputFolder(Path folder);

    /**
     * Stops every running simulation and releases the engines. Safe to call more than once.
     */
    void shutdown();
}
