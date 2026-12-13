package com.gensynth.core.cli;

import com.gensynth.core.api.ISimulationManager;
import com.gensynth.core.model.SimulationSnapshot;
import com.gensynth.core.recording.RecordingFormat;
import org.jline.reader.Highlighter;
import org.jline.reader.LineReader;
import org.jline.utils.AttributedString;
import org.jline.utils.AttributedStringBuilder;
import org.jline.utils.AttributedStyle;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Colors the line while it is typed: known commands in cyan and unknown ones in red; after
 * {@code start} or {@code see}, a valid project file in green, a folder in blue and any other
 * existing file in yellow (after {@code start}, the id of a stopped simulation in magenta); after
 * {@code stop}, {@code tick} or {@code metrics}, an id the command accepts (or {@code all}) in
 * magenta and anything else in red. A path that does
 * not exist yet keeps the default color, as it is usually still being typed.
 */
class CliHighlighter implements Highlighter {

    /** A word of the line: where it is and its text without quotes. */
    record Word(int start, int end, String text) {
    }

    /** The words that {@code replay} takes instead of a recording. */
    private static final Set<String> REPLAY_WORDS = Set.of("stop", "pause", "resume", "status");

    private final ISimulationManager manager;
    private final ProjectFileCheck projects;
    private final Path workingDir;
    private final Path userHome;
    private final Set<String> commands;

    /**
     * Highlighter of every command.
     *
     * @param manager    source of the running ids
     * @param projects   tells which files are valid projects
     * @param workingDir folder that relative paths are resolved against
     * @param userHome   folder that {@code ~} expands to
     */
    CliHighlighter(ISimulationManager manager, ProjectFileCheck projects, Path workingDir, Path userHome) {
        this(manager, projects, workingDir, userHome, CliShell.commands(true));
    }

    /**
     * @param manager    source of the running ids
     * @param projects   tells which files are valid projects
     * @param workingDir folder that relative paths are resolved against
     * @param userHome   folder that {@code ~} expands to
     * @param commands   the known commands; any other is shown as unknown (see {@link CliShell#commands})
     */
    CliHighlighter(ISimulationManager manager, ProjectFileCheck projects, Path workingDir, Path userHome,
                   Set<String> commands) {
        this.manager = manager;
        this.projects = projects;
        this.workingDir = workingDir;
        this.userHome = userHome;
        this.commands = commands;
    }

    /**
     * @param reader the line reader (not used)
     * @param buffer the line typed so far
     * @return the line with its colors
     */
    @Override
    public AttributedString highlight(LineReader reader, String buffer) {
        List<Word> words = words(buffer);
        AttributedStyle[] styles = new AttributedStyle[buffer.length()];
        if (!words.isEmpty()) {
            Word command = words.get(0);
            String name = command.text().toLowerCase(Locale.ROOT);
            boolean known = commands.contains(name);
            paint(styles, command, known ? CliTheme.PRIMARY.bold() : CliTheme.ERROR);
            if (known && "plugins".equals(name)) {
                paintPluginsArguments(styles, words);
            } else if (known && words.size() == 2 || words.size() == 3 && "tick".equals(name)) {
                // The argument is colored while it is the last word (tick also takes a value after it)
                paint(styles, words.get(1), argumentStyle(name, words.get(1).text()));
            }
        }
        AttributedStringBuilder line = new AttributedStringBuilder();
        for (int i = 0; i < buffer.length(); i++) {
            line.append(String.valueOf(buffer.charAt(i)), styles[i] != null ? styles[i] : CliTheme.PLAIN);
        }
        return line.toAttributedString();
    }

    /**
     * @param command  the command, in lower case
     * @param argument the word after it
     * @return the color of the argument, or null to leave it plain
     */
    private AttributedStyle argumentStyle(String command, String argument) {
        return switch (command) {
            case "start" -> startStyle(argument);
            case "see" -> RecordingFormat.hasExtension(argument) ? replayStyle(argument) : pathStyle(argument);
            case "replay" -> replayStyle(argument);
            case "edit" -> "new".equalsIgnoreCase(argument) ? CliTheme.ACCENT : pathStyle(argument);
            case "stop", "tick" -> idStyle(argument, true, true);
            case "metrics" -> idStyle(argument, true, false);
            case "output" -> "default".equalsIgnoreCase(argument) ? CliTheme.ACCENT : folderStyle(argument);
            default -> null;
        };
    }

    /**
     * After {@code plugins}: the subcommand in magenta (red if unknown); then a JAR file of
     * {@code add} in green, or the id of an imported plugin of {@code remove} in magenta.
     */
    private void paintPluginsArguments(AttributedStyle[] styles, List<Word> words) {
        if (words.size() < 2) {
            return;
        }
        String subcommand = words.get(1).text().toLowerCase(Locale.ROOT);
        boolean known = PluginCommands.SUBCOMMANDS.contains(subcommand);
        paint(styles, words.get(1), known ? CliTheme.ACCENT : CliTheme.ERROR);
        if (!known || words.size() != 3) {
            return;
        }
        String argument = words.get(2).text();
        AttributedStyle style = "add".equals(subcommand) ? jarStyle(argument) : importedPluginStyle(argument);
        paint(styles, words.get(2), style);
    }

    private AttributedStyle jarStyle(String raw) {
        Path path;
        try {
            path = CliShell.resolvePath(raw, workingDir, userHome);
        } catch (IllegalArgumentException e) {
            return CliTheme.ERROR;
        }
        if (Files.isDirectory(path)) {
            return CliTheme.INFO;
        }
        if (Files.isRegularFile(path)) {
            return PluginCommands.isJar(raw) ? CliTheme.SUCCESS : CliTheme.WARNING;
        }
        return null;
    }

    /** A folder in blue; a file, which cannot be the output folder, in yellow. */
    private AttributedStyle folderStyle(String raw) {
        Path path;
        try {
            path = CliShell.resolvePath(raw, workingDir, userHome);
        } catch (IllegalArgumentException e) {
            return CliTheme.ERROR;
        }
        if (Files.isDirectory(path)) {
            return CliTheme.INFO;
        }
        return Files.exists(path) ? CliTheme.WARNING : null;
    }

    private AttributedStyle importedPluginStyle(String raw) {
        return PluginCommands.imported(manager, raw).isPresent() ? CliTheme.ACCENT : CliTheme.ERROR;
    }

    /**
     * A recording in green, another file in yellow, a folder in blue; {@code stop}, {@code pause},
     * {@code resume} and {@code status} in magenta.
     */
    private AttributedStyle replayStyle(String raw) {
        if (REPLAY_WORDS.contains(raw.toLowerCase(Locale.ROOT))) {
            return CliTheme.ACCENT;
        }
        Path path;
        try {
            path = CliShell.resolvePath(raw, workingDir, userHome);
        } catch (IllegalArgumentException e) {
            return CliTheme.ERROR;
        }
        if (Files.isDirectory(path)) {
            return CliTheme.INFO;
        }
        if (!Files.isRegularFile(path)) {
            return null;
        }
        return RecordingFormat.hasExtension(String.valueOf(path.getFileName())) ? CliTheme.SUCCESS : CliTheme.WARNING;
    }

    /** A path, or the id of a stopped simulation to start again. */
    private AttributedStyle startStyle(String raw) {
        AttributedStyle style = pathStyle(raw);
        if (style != null || raw.isEmpty() || !raw.chars().allMatch(Character::isDigit)) {
            return style;
        }
        boolean stopped = manager.list().stream().anyMatch(s ->
            s.status() == SimulationSnapshot.Status.STOPPED && String.valueOf(s.id()).equals(raw));
        return stopped ? CliTheme.ACCENT : null;
    }

    private AttributedStyle pathStyle(String raw) {
        Path path;
        try {
            path = CliShell.resolvePath(raw, workingDir, userHome);
        } catch (IllegalArgumentException e) {
            return CliTheme.ERROR;
        }
        if (projects.isValidProject(path)) {
            return CliTheme.SUCCESS;
        }
        if (Files.isDirectory(path)) {
            return CliTheme.INFO;
        }
        return Files.exists(path) ? CliTheme.WARNING : null;
    }

    /**
     * @param allowsAll   whether the command accepts {@code all}
     * @param runningOnly whether the command only accepts running simulations
     */
    private AttributedStyle idStyle(String raw, boolean allowsAll, boolean runningOnly) {
        if ("all".equalsIgnoreCase(raw)) {
            return allowsAll ? CliTheme.ACCENT : CliTheme.ERROR;
        }
        for (SimulationSnapshot simulation : manager.list()) {
            boolean accepted = !runningOnly || simulation.status() == SimulationSnapshot.Status.RUNNING;
            if (accepted && String.valueOf(simulation.id()).equals(raw)) {
                return CliTheme.ACCENT;
            }
        }
        return CliTheme.ERROR;
    }

    private static void paint(AttributedStyle[] styles, Word word, AttributedStyle style) {
        for (int i = word.start(); i < word.end(); i++) {
            styles[i] = style;
        }
    }

    /**
     * Splits the line like {@link CliShell#tokenize}, but keeps where each word is and accepts a
     * quote that is not closed yet.
     *
     * @param line the line typed so far
     * @return its words
     */
    static List<Word> words(String line) {
        List<Word> words = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        int start = -1;
        char quote = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quote != 0) {
                quote = CliShell.continueQuote(c, quote, text);
            } else if (Character.isWhitespace(c)) {
                start = endWord(words, text, start, i);
            } else {
                if (start < 0) {
                    start = i;
                }
                quote = openQuoteOrAppend(c, text);
            }
        }
        if (start >= 0) {
            words.add(new Word(start, line.length(), text.toString()));
        }
        return words;
    }

    /**
     * Adds the word being read, if any, ending at {@code end}.
     *
     * @return -1: no word is being read any more
     */
    private static int endWord(List<Word> words, StringBuilder text, int start, int end) {
        if (start >= 0) {
            words.add(new Word(start, end, text.toString()));
            text.setLength(0);
        }
        return -1;
    }

    /**
     * Reads a character outside quotes that is not a space.
     *
     * @return the quote it opens, or 0 when it is part of the word
     */
    private static char openQuoteOrAppend(char c, StringBuilder text) {
        if (c == '"' || c == '\'') {
            return c;
        }
        text.append(c);
        return 0;
    }
}
