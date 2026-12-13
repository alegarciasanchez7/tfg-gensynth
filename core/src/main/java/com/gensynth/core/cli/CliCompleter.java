package com.gensynth.core.cli;

import com.gensynth.core.api.ISimulationManager;
import com.gensynth.core.connectors.runtime.ConnectorDescriptor;
import com.gensynth.core.model.SimulationSnapshot;
import com.gensynth.core.recording.RecordingFormat;
import org.jline.reader.Candidate;
import org.jline.reader.Completer;
import org.jline.reader.LineReader;
import org.jline.reader.ParsedLine;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Tab completion of the shell: command names, the ids of {@code stop}, {@code tick} and
 * {@code metrics}, the {@code fast} value of {@code tick}, the paths of {@code start} and
 * {@code see}, the ids {@code start} can start again, and the subcommands of {@code plugins} with
 * the JAR files of {@code plugins add} and the imported plugins of {@code plugins remove}. A path lists the folder typed so far, like a terminal does: {@code start }
 * lists the current folder, {@code start ../} its parent and {@code start docs/} that folder.
 * Folders end with a separator so the next Tab goes on inside them; in the list, folders are blue
 * and valid project files green.
 */
public class CliCompleter implements Completer {

    private static final boolean WINDOWS = File.separatorChar == '\\';

    private final ISimulationManager manager;
    private final Path workingDir;
    private final Path userHome;
    private final CliTheme theme;
    private final ProjectFileCheck projects;
    private final Set<String> commands;

    /**
     * Completer without colors.
     *
     * @param manager    source of the ids that {@code stop} offers
     * @param workingDir folder that relative paths are resolved against
     * @param userHome   folder that {@code ~} expands to
     */
    public CliCompleter(ISimulationManager manager, Path workingDir, Path userHome) {
        this(manager, workingDir, userHome, CliTheme.noColors(), new ProjectFileCheck(), CliShell.commands(true));
    }

    /**
     * @param manager    source of the ids that {@code stop} offers
     * @param workingDir folder that relative paths are resolved against
     * @param userHome   folder that {@code ~} expands to
     * @param theme      colors of the list: folders in blue, valid project files in green
     * @param projects   tells which files are valid projects
     * @param commands   the command names offered (see {@link CliShell#commands})
     */
    CliCompleter(ISimulationManager manager, Path workingDir, Path userHome, CliTheme theme,
                 ProjectFileCheck projects, Set<String> commands) {
        this.manager = manager;
        this.workingDir = workingDir;
        this.userHome = userHome;
        this.theme = theme;
        this.projects = projects;
        this.commands = commands;
    }

    /**
     * Adds the candidates for the word under the cursor. The reader filters them by what is
     * already typed and quotes the ones with spaces.
     *
     * @param reader     the line reader (not used)
     * @param line       the parsed line, with the word under the cursor
     * @param candidates where the candidates are added
     */
    @Override
    public void complete(LineReader reader, ParsedLine line, List<Candidate> candidates) {
        if (line.wordIndex() == 0) {
            commands.forEach(command -> candidates.add(new Candidate(command)));
            return;
        }
        String command = line.words().get(0).toLowerCase(Locale.ROOT);
        if (!commands.contains(command)) {
            return;
        }
        String typed = line.word().substring(0, line.wordCursor());
        if (line.wordIndex() == 2 && "plugins".equals(command)) {
            addPluginArgument(line.words().get(1), typed, candidates);
            return;
        }
        if (line.wordIndex() == 2 && "tick".equals(command)) {
            // A period is typed by hand (500ms, 2s, 1m); "fast" is the only fixed word
            candidates.add(new Candidate("fast", "fast", null, "as fast as possible", null, null, true));
            return;
        }
        if (line.wordIndex() >= 2 && "replay".equals(command)) {
            addReplayOption(line.words().get(line.wordIndex() - 1), candidates);
            return;
        }
        if (line.wordIndex() >= 2 && "start".equals(command)) {
            addStartOption(line.words().get(line.wordIndex() - 1), typed, candidates);
            return;
        }
        if (line.wordIndex() != 1) {
            return;
        }
        switch (command) {
            case "start" -> {
                addPaths(typed, candidates, projects::isValidProject);
                addStoppedIds(candidates);
            }
            case "see" -> addPaths(typed, candidates, entry -> projects.isValidProject(entry)
                || RecordingFormat.hasExtension(String.valueOf(entry.getFileName())));
            case "replay" -> {
                addPaths(typed, candidates, entry -> RecordingFormat.hasExtension(String.valueOf(entry.getFileName())));
                candidates.add(new Candidate("stop", "stop", null, "stop the replay", null, null, true));
                candidates.add(new Candidate("pause", "pause", null, "pause the replay", null, null, true));
                candidates.add(new Candidate("resume", "resume", null, "go on with the replay", null, null, true));
            }
            case "edit" -> {
                addPaths(typed, candidates, projects::isValidProject);
                candidates.add(new Candidate("new", "new", null, "a new project", null, null, true));
            }
            case "stop", "tick" -> addIds(candidates, true, true);
            case "metrics" -> addIds(candidates, true, false);
            case "plugins" -> PluginCommands.SUBCOMMANDS.forEach(name -> candidates.add(new Candidate(name)));
            case "output" -> {
                addPaths(typed, candidates, null);
                candidates.add(new Candidate("default", "default", null, "the default folder", null, null, true));
            }
            default -> {
                // No arguments to complete
            }
        }
    }

    /**
     * After the project of {@code start}: the recording options, the files of {@code --record}
     * and the results of {@code --record-results}.
     */
    private void addStartOption(String previous, String typed, List<Candidate> candidates) {
        if ("--record-results".equalsIgnoreCase(previous)) {
            for (String results : List.of("sent", "sent,failed", "sent,failed,dropped", "failed", "failed,dropped")) {
                candidates.add(new Candidate(results));
            }
            return;
        }
        if ("--record".equalsIgnoreCase(previous)) {
            addPaths(typed, candidates, entry -> RecordingFormat.hasExtension(String.valueOf(entry.getFileName())));
        }
        candidates.add(new Candidate("--record", "--record", null, "record its messages to replay them", null, null, true));
        candidates.add(new Candidate("--record-results", "--record-results", null, "sent,failed,dropped", null, null, true));
    }

    /** After the recording of {@code replay}: its options, and the words some of them take. */
    private static void addReplayOption(String previous, List<Candidate> candidates) {
        String option = previous.toLowerCase(Locale.ROOT);
        if ("--speed".equals(option)) {
            candidates.add(new Candidate("max", "max", null, "as fast as possible", null, null, true));
            return;
        }
        if ("--repeat".equals(option)) {
            candidates.add(new Candidate("forever", "forever", null, "until replay stop", null, null, true));
            return;
        }
        if ("--send".equals(option)) {
            for (String results : List.of("sent", "sent,failed", "sent,failed,dropped", "failed", "failed,dropped")) {
                candidates.add(new Candidate(results));
            }
            return;
        }
        if (ReplayArgs.OPTIONS.contains(option)) {
            // A number is typed by hand
            return;
        }
        ReplayArgs.OPTIONS.forEach(name -> candidates.add(new Candidate(name, name, null, null, null, null, true)));
    }

    /** After {@code plugins add}, the JAR files; after {@code plugins remove}, the imported plugins. */
    private void addPluginArgument(String subcommand, String typed, List<Candidate> candidates) {
        if ("add".equalsIgnoreCase(subcommand)) {
            addPaths(typed, candidates, entry -> PluginCommands.isJar(String.valueOf(entry.getFileName())));
        } else if ("remove".equalsIgnoreCase(subcommand)) {
            manager.connectors().stream().filter(ConnectorDescriptor::isExternal).forEach(connector ->
                candidates.add(new Candidate(connector.getPluginId(), connector.getPluginId(), null,
                    connector.getDisplayName() + " " + connector.getPluginVersion(), null, null, true)));
        }
    }

    /** The simulations that can start again by their id. */
    private void addStoppedIds(List<Candidate> candidates) {
        for (SimulationSnapshot simulation : manager.list()) {
            if (simulation.status() == SimulationSnapshot.Status.STOPPED) {
                String id = String.valueOf(simulation.id());
                candidates.add(new Candidate(id, id, null,
                    String.valueOf(simulation.configFile().getFileName()), null, null, true));
            }
        }
    }

    /**
     * @param allowsAll   whether the command accepts {@code all}
     * @param runningOnly whether the command only accepts running simulations
     */
    private void addIds(List<Candidate> candidates, boolean allowsAll, boolean runningOnly) {
        if (allowsAll) {
            candidates.add(new Candidate("all", "all", null, "every running simulation", null, null, true));
        }
        for (SimulationSnapshot simulation : manager.list()) {
            if (!runningOnly || simulation.status() == SimulationSnapshot.Status.RUNNING) {
                String id = String.valueOf(simulation.id());
                candidates.add(new Candidate(id, id, null,
                    String.valueOf(simulation.configFile().getFileName()), null, null, true));
            }
        }
    }

    /**
     * Adds the entries of the folder in {@code typed} (the text up to its last separator, or the
     * working folder when there is none). Hidden entries are offered only once the name typed
     * starts with a dot, as in a terminal.
     *
     * @param highlighted the files shown in green (valid projects, or plugin JARs), or null to
     *                    offer folders only
     */
    private void addPaths(String typed, List<Candidate> candidates, Predicate<Path> highlighted) {
        int lastSeparator = lastSeparator(typed);
        String folderPart = typed.substring(0, lastSeparator + 1);
        String namePart = typed.substring(lastSeparator + 1);
        String separator = lastSeparator >= 0 ? String.valueOf(typed.charAt(lastSeparator)) : File.separator;

        Path folder;
        try {
            folder = folderPart.isEmpty() ? workingDir : CliShell.resolvePath(folderPart, workingDir, userHome);
        } catch (IllegalArgumentException e) {
            return;
        }
        boolean showHidden = namePart.startsWith(".");
        if (namePart.equals(".") || namePart.equals("..")) {
            // The folder listing never includes them: "..<Tab>" becomes "../"
            addFolder(folderPart + namePart, namePart, separator, candidates);
        }
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder)) {
            for (Path entry : entries) {
                if (showHidden || !isHidden(entry)) {
                    addEntry(entry, folderPart, separator, candidates, highlighted);
                }
            }
        } catch (IOException | SecurityException e) {
            // Missing or unreadable folder: nothing to offer
        }
    }

    /** Adds one entry of a folder: a folder to go on with, or a file (green when highlighted). */
    private void addEntry(Path entry, String folderPart, String separator, List<Candidate> candidates,
                          Predicate<Path> highlighted) {
        String name = entry.getFileName().toString();
        if (Files.isDirectory(entry)) {
            addFolder(folderPart + name, name, separator, candidates);
        } else if (highlighted != null) {
            String display = highlighted.test(entry) ? theme.paint(name, CliTheme.SUCCESS) : name;
            candidates.add(new Candidate(folderPart + name, display, null, null, null, null, true));
        }
    }

    /**
     * A folder is not complete: no space is added after it, so Tab can go on with its content.
     * If the user types the separator right after it, the reader drops the one it added.
     */
    private void addFolder(String value, String name, String separator, List<Candidate> candidates) {
        candidates.add(new Candidate(value + separator, theme.paint(name + separator, CliTheme.INFO),
            null, null, separator, null, false));
    }

    private static int lastSeparator(String typed) {
        int slash = typed.lastIndexOf('/');
        // A backslash is a separator only on Windows; elsewhere it is a valid file name character
        return WINDOWS ? Math.max(slash, typed.lastIndexOf('\\')) : slash;
    }

    private static boolean isHidden(Path entry) {
        try {
            return entry.getFileName().toString().startsWith(".") || Files.isHidden(entry);
        } catch (IOException e) {
            return true;
        }
    }
}
