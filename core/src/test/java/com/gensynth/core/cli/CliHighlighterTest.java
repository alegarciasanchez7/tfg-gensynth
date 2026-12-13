package com.gensynth.core.cli;

import com.gensynth.core.connectors.runtime.ConnectorCatalogService;
import org.jline.utils.AttributedString;
import org.jline.utils.AttributedStyle;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.*;

public class CliHighlighterTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private Path workingDir;
    private SimulationManager manager;
    private CliHighlighter highlighter;

    @Before
    public void setUp() throws Exception {
        workingDir = temp.newFolder("work").toPath();
        TestProjects.fileProject(workingDir.resolve("good.gsynth"));
        Files.writeString(workingDir.resolve("broken.gsynth"), "{\"hello\":1}");
        Files.writeString(workingDir.resolve("notes.txt"), "text");
        Files.createDirectories(workingDir.resolve("docs"));
        Path outputs = temp.newFolder("outputs").toPath();
        manager = new SimulationManager(ConnectorCatalogService::new, () -> outputs.resolve("OUTPUT").toString());
        highlighter = new CliHighlighter(manager, new ProjectFileCheck(), workingDir, temp.getRoot().toPath());
    }

    @After
    public void tearDown() {
        manager.shutdown();
    }

    /** Style of the character at {@code index} once the line is highlighted. */
    private AttributedStyle styleAt(String line, int index) {
        AttributedString highlighted = highlighter.highlight(null, line);
        assertEquals(line, highlighted.toString());
        return highlighted.styleAt(index);
    }

    @Test
    public void commandsAreCyanAndUnknownWordsRed() {
        assertEquals(CliTheme.PRIMARY.bold(), styleAt("start", 0));
        assertEquals(CliTheme.PRIMARY.bold(), styleAt("  LIST", 2));
        assertEquals(CliTheme.ERROR, styleAt("hello", 0));
        assertEquals(CliTheme.PLAIN, styleAt("  hello", 0));
    }

    @Test
    public void startPathsAreColoredByWhatTheyPointTo() {
        assertEquals(CliTheme.SUCCESS, styleAt("start good.gsynth", 6));
        assertEquals(CliTheme.SUCCESS, styleAt("start './good.gsynth'", 6));
        assertEquals(CliTheme.WARNING, styleAt("start broken.gsynth", 6));
        assertEquals(CliTheme.WARNING, styleAt("start notes.txt", 6));
        assertEquals(CliTheme.INFO, styleAt("start docs", 6));
        assertEquals(CliTheme.PLAIN, styleAt("start goo", 6));
    }

    @Test
    public void pluginsColorsItsSubcommandAndArgument() throws Exception {
        Files.createFile(workingDir.resolve("kafka.jar"));

        assertEquals(CliTheme.ACCENT, styleAt("plugins add", 8));
        assertEquals(CliTheme.ERROR, styleAt("plugins update", 8));
        assertEquals(CliTheme.SUCCESS, styleAt("plugins add kafka.jar", 12));
        assertEquals(CliTheme.WARNING, styleAt("plugins add notes.txt", 12));
        assertEquals(CliTheme.INFO, styleAt("plugins add docs", 12));
        assertEquals(CliTheme.PLAIN, styleAt("plugins add kaf", 12));
        assertEquals("only imported plugins can be removed", CliTheme.ERROR, styleAt("plugins remove rabbitmq", 15));
    }

    @Test
    public void replayColorsRecordingsAndItsSubcommands() throws Exception {
        Files.writeString(workingDir.resolve("run.gsrec"), "x");

        assertEquals(CliTheme.PRIMARY.bold(), styleAt("replay", 0));
        assertEquals(CliTheme.SUCCESS, styleAt("replay run.gsrec", 7));
        assertEquals(CliTheme.WARNING, styleAt("replay notes.txt", 7));
        assertEquals(CliTheme.INFO, styleAt("replay docs", 7));
        assertEquals(CliTheme.PLAIN, styleAt("replay ru", 7));
        assertEquals(CliTheme.ACCENT, styleAt("replay stop", 7));
        assertEquals(CliTheme.ACCENT, styleAt("replay pause", 7));
        assertEquals(CliTheme.ACCENT, styleAt("replay resume", 7));
        assertEquals(CliTheme.SUCCESS, styleAt("see run.gsrec", 4));
    }

    @Test
    public void stopIdsAreVioletWhenRunning() throws Exception {
        assertEquals(CliTheme.ERROR, styleAt("stop 1", 5));
        manager.start(workingDir.resolve("good.gsynth"));

        assertEquals(CliTheme.ACCENT, styleAt("stop 1", 5));
        assertEquals(CliTheme.ACCENT, styleAt("stop all", 5));
        assertEquals(CliTheme.ERROR, styleAt("stop 2", 5));
    }

    @Test
    public void editIsUnknownInTheCliEdition() {
        highlighter = new CliHighlighter(manager, new ProjectFileCheck(), workingDir, temp.getRoot().toPath(),
            CliShell.commands(false));

        assertEquals(CliTheme.ERROR, styleAt("edit good.gsynth", 0));
        assertEquals("its argument keeps the default color", CliTheme.PLAIN, styleAt("edit good.gsynth", 5));
        assertEquals(CliTheme.PRIMARY.bold(), styleAt("see good.gsynth", 0));
    }

    @Test
    public void seeEditAndOutputPathsAreColored() {
        assertEquals(CliTheme.SUCCESS, styleAt("see good.gsynth", 4));
        assertEquals(CliTheme.SUCCESS, styleAt("edit good.gsynth", 5));
        assertEquals(CliTheme.ACCENT, styleAt("edit new", 5));
        assertEquals(CliTheme.INFO, styleAt("see docs", 4));
        assertEquals(CliTheme.INFO, styleAt("output docs", 7));
        assertEquals(CliTheme.ACCENT, styleAt("output default", 7));
        assertEquals(CliTheme.WARNING, styleAt("output good.gsynth", 7));
        assertEquals(CliTheme.PLAIN, styleAt("output new-folder", 7));
    }

    @Test
    public void tickMetricsAndStartIdsAreColored() throws Exception {
        manager.start(workingDir.resolve("good.gsynth"));

        assertEquals(CliTheme.ACCENT, styleAt("tick 1 500ms", 5));
        assertEquals(CliTheme.ACCENT, styleAt("tick all", 5));
        assertEquals(CliTheme.ERROR, styleAt("tick 3", 5));
        assertEquals(CliTheme.ACCENT, styleAt("metrics 1", 8));
        assertEquals(CliTheme.ACCENT, styleAt("metrics all", 8));
        assertEquals(CliTheme.PLAIN, styleAt("start 1", 6));
        manager.stop(1);
        assertEquals("a stopped id can start again", CliTheme.ACCENT, styleAt("start 1", 6));
    }

    @Test
    public void wordsKeepTheirPositionAndAcceptAnOpenQuote() {
        assertEquals(List.of(new CliHighlighter.Word(1, 6, "start"), new CliHighlighter.Word(7, 16, "my file")),
            CliHighlighter.words(" start 'my file' "));
        assertEquals(List.of(new CliHighlighter.Word(0, 5, "start"), new CliHighlighter.Word(6, 10, "a b")),
            CliHighlighter.words("start \"a b"));
    }
}
