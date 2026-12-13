package com.gensynth.core.cli;

import com.gensynth.core.connectors.runtime.ConnectorCatalogService;
import org.jline.reader.Candidate;
import org.jline.reader.Parser;
import org.jline.reader.impl.DefaultParser;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

public class CliCompleterTest {

    /**
     * Separator added after a folder when the user has not typed one yet: the one of the system
     * (a backslash on Windows). Once typed, the user's own separator is kept.
     */
    private static final String SEP = File.separator;

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private Path workingDir;
    private SimulationManager manager;
    private CliCompleter completer;
    private final DefaultParser parser = new DefaultParser();

    @Before
    public void setUp() throws Exception {
        // Folders and files: the root holds other.gsynth, outputs and work (with a.gsynth, notes.txt,
        // .secret and docs/inner.gsynth) and home/projects
        Path root = temp.getRoot().toPath();
        workingDir = Files.createDirectories(root.resolve("work"));
        Path home = Files.createDirectories(root.resolve("home"));
        Files.createDirectories(home.resolve("projects"));
        Files.createFile(root.resolve("other.gsynth"));
        Files.createFile(workingDir.resolve("a.gsynth"));
        Files.createFile(workingDir.resolve("notes.txt"));
        Files.createFile(workingDir.resolve(".secret"));
        Files.createDirectories(workingDir.resolve("docs"));
        Files.createFile(workingDir.resolve("docs").resolve("inner.gsynth"));

        Path outputs = temp.newFolder("outputs").toPath();
        manager = new SimulationManager(ConnectorCatalogService::new, () -> outputs.resolve("OUTPUT").toString());
        completer = new CliCompleter(manager, workingDir, home);
        parser.setEscapeChars(null);
    }

    @After
    public void tearDown() {
        manager.shutdown();
    }

    private List<Candidate> complete(String line) {
        List<Candidate> candidates = new ArrayList<>();
        completer.complete(null, parser.parse(line, line.length(), Parser.ParseContext.COMPLETE), candidates);
        return candidates;
    }

    private Set<String> values(String line) {
        return complete(line).stream().map(Candidate::value).collect(Collectors.toSet());
    }

    @Test
    public void firstWordCompletesCommands() {
        assertEquals(Set.of("start", "replay", "see", "edit", "stop", "tick", "metrics", "list", "output", "plugins", "clear", "help", "exit"), values(""));
        assertEquals(Set.of("start", "replay", "see", "edit", "stop", "tick", "metrics", "list", "output", "plugins", "clear", "help", "exit"), values("st"));
    }

    @Test
    public void pluginsCompletesItsSubcommandsTheJarsAndTheImportedPlugins() throws Exception {
        assertEquals(Set.of("add", "remove"), values("plugins "));
        Files.createFile(workingDir.resolve("kafka.jar"));
        assertEquals(Set.of("a.gsynth", "notes.txt", "kafka.jar", "docs" + SEP), values("plugins add "));
        assertTrue("only the included connectors: nothing to remove", values("plugins remove ").isEmpty());
        assertTrue(values("plugins list ").isEmpty());
        assertTrue(PluginCommands.isJar("Kafka.JAR"));
    }

    @Test
    public void startListsTheWorkingFolderWithoutHiddenEntries() {
        assertEquals(Set.of("a.gsynth", "notes.txt", "docs" + SEP), values("start "));

        Candidate folder = complete("start ").stream().filter(c -> c.value().equals("docs" + SEP)).findFirst().orElseThrow();
        assertFalse("a folder leaves the cursor inside it", folder.complete());
        Candidate file = complete("start ").stream().filter(c -> c.value().equals("a.gsynth")).findFirst().orElseThrow();
        assertTrue(file.complete());
    }

    @Test
    public void startListsTheFolderTypedSoFar() {
        assertEquals(Set.of("docs/inner.gsynth"), values("start docs/"));
        assertEquals(Set.of("docs/inner.gsynth"), values("start docs/in"));
        assertEquals(Set.of("../other.gsynth", "../outputs/", "../work/", "../home/"), values("start ../"));
        assertEquals(Set.of("~/projects/"), values("start ~/"));
        assertEquals(Set.of("docs/../a.gsynth", "docs/../notes.txt", "docs/../docs/"), values("start docs/../"));
    }

    @Test
    public void dotsAndHiddenEntriesAppearOnceADotIsTyped() {
        assertTrue(values("start ..").contains(".." + SEP));
        assertTrue(values("start .").containsAll(Set.of("." + SEP, ".secret")));
    }

    @Test
    public void missingFoldersAndOtherWordsOfferNothing() {
        assertTrue(values("start missing/").isEmpty());
        // After the project only the recording options
        assertEquals(Set.of("--record", "--record-results"), Set.copyOf(values("start a.gsynth ")));
        assertTrue(values("start a.gsynth --record-results ").contains("sent,failed"));
        assertTrue(values("list ").isEmpty());
        assertTrue(values("hello ").isEmpty());
    }

    @Test
    public void editCompletesPathsAndNew() {
        Set<String> expected = new java.util.HashSet<>(values("see "));
        expected.add("new");
        assertEquals(expected, values("edit "));
    }

    @Test
    public void theCliEditionNeitherOffersNorCompletesEdit() {
        completer = new CliCompleter(manager, workingDir, temp.getRoot().toPath().resolve("home"), CliTheme.noColors(), new ProjectFileCheck(),
            CliShell.commands(false));

        assertEquals(Set.of("start", "replay", "see", "stop", "tick", "metrics", "list", "output", "plugins", "clear", "help", "exit"), values(""));
        assertTrue(values("edit ").isEmpty());
        assertFalse(values("see ").isEmpty());
    }

    @Test
    public void outputCompletesFoldersAndDefault() {
        assertEquals(Set.of("docs" + SEP, "default"), values("output "));
        assertEquals(Set.of("../outputs/", "../work/", "../home/", "default"), values("output ../"));
        assertTrue(values("output docs ").isEmpty());
    }

    @Test
    public void seeCompletesPathsLikeStart() {
        assertEquals(values("start "), values("see "));
        assertEquals(Set.of("docs/inner.gsynth"), values("see docs/"));
    }

    @Test
    public void tickOffersTheRunningIdsAndThenFast() throws Exception {
        manager.start(TestProjects.fileProject(workingDir.resolve("one.gsynth")));
        manager.start(TestProjects.fileProject(workingDir.resolve("two.gsynth")));
        manager.stop(1);

        assertEquals(Set.of("all", "2"), values("tick "));
        assertEquals(Set.of("fast"), values("tick 2 "));
        // metrics also shows stopped simulations
        assertEquals(Set.of("all", "1", "2"), values("metrics "));
        assertTrue(values("metrics 1 ").isEmpty());
        // start offers the stopped ones, to start them again
        assertTrue(values("start ").contains("1"));
        assertFalse(values("start ").contains("2"));
    }

    @Test
    public void stopOffersAllAndTheRunningIds() throws Exception {
        assertEquals(Set.of("all"), values("stop "));

        manager.start(TestProjects.fileProject(workingDir.resolve("one.gsynth")));
        manager.start(TestProjects.fileProject(workingDir.resolve("two.gsynth")));
        manager.stop(1);

        assertEquals(Set.of("all", "2"), values("stop "));
        Candidate id = complete("stop ").stream().filter(c -> c.value().equals("2")).findFirst().orElseThrow();
        assertEquals("two.gsynth", id.descr());
    }

    @Test
    public void replayCompletesRecordingsStopAndItsOptions() throws Exception {
        java.nio.file.Files.writeString(workingDir.resolve("run.gsrec"), "x");

        Set<String> first = values("replay ");
        assertTrue(first.toString(), first.contains("run.gsrec"));
        assertTrue(first.containsAll(Set.of("stop", "pause", "resume")));
        assertEquals(Set.of("--speed", "--rate", "--from", "--to", "--repeat", "--send", "--flows", "--set"),
            values("replay run.gsrec "));
        assertTrue(values("replay run.gsrec --send ").containsAll(Set.of("sent", "sent,failed", "sent,failed,dropped")));
        assertTrue(values("replay run.gsrec --flows ").isEmpty());
        assertTrue(values("see ").contains("run.gsrec"));
        assertEquals(Set.of("max"), values("replay run.gsrec --speed "));
        assertEquals(Set.of("forever"), values("replay run.gsrec --repeat "));
        assertTrue(values("replay run.gsrec --rate ").isEmpty());
    }
}
