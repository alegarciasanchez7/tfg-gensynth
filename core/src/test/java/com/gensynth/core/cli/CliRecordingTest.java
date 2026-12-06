package com.gensynth.core.cli;

import com.gensynth.core.connectors.runtime.ConnectorCatalogService;
import com.gensynth.core.model.RecordingOptions;
import com.gensynth.core.model.SimulationSnapshot;
import com.gensynth.core.recording.RecordedResult;
import com.gensynth.core.recording.RecordingCodec;
import com.gensynth.core.recording.RecordingFormat;
import com.gensynth.core.recording.RecordingIndex;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static com.gensynth.core.TestWaits.eventually;
import static org.junit.Assert.*;

/**
 * {@code start <project> --record}: the command line records a run like the REC button.
 */
public class CliRecordingTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private Path workingDir;
    private Path outputs;
    private SimulationManager manager;

    @Before
    public void setUp() throws Exception {
        workingDir = temp.newFolder("work").toPath();
        outputs = temp.newFolder("outputs").toPath();
        manager = new SimulationManager(ConnectorCatalogService::new, () -> outputs.resolve("OUTPUT").toString());
        TestProjects.fileProject(workingDir.resolve("plant.gsynth"));
    }

    @After
    public void tearDown() {
        manager.shutdown();
    }

    @Test
    public void recordsTheRunUntilItStops() throws Exception {
        Path file = workingDir.resolve("run.gsrec");
        SimulationSnapshot started = manager.start(workingDir.resolve("plant.gsynth"),
            new RecordingOptions(file, Set.of(RecordedResult.SENT)));
        assertEquals(file.toString(), started.recordingFile());
        eventually().until(() -> manager.list().get(0).recordedMessages() >= 3);

        SimulationSnapshot stopped = manager.stop(started.id());
        assertEquals(file.toString(), stopped.recordingFile());
        try (RecordingIndex index = RecordingIndex.open(file, temp.newFolder("cache").toPath(), new RecordingCodec())) {
            assertEquals(stopped.recordedMessages(), index.size());
            assertEquals("plant", index.header().path("project").asText());
            assertEquals("n=1", index.message(0).text());
            assertEquals(index.size(), index.footer().path("messages").asLong());
        }
    }

    @Test
    public void theDefaultFileGoesToTheRecordingsFolderAndEachRunGetsItsOwn() throws Exception {
        SimulationSnapshot first = manager.start(workingDir.resolve("plant.gsynth"), new RecordingOptions(null, null));
        manager.stop(first.id());
        SimulationSnapshot second = manager.start(workingDir.resolve("plant.gsynth"), new RecordingOptions(null, null));
        manager.stop(second.id());

        Path folder = outputs.resolve("recordings");
        try (Stream<Path> files = Files.list(folder)) {
            List<String> names = files.map(p -> p.getFileName().toString()).sorted().toList();
            assertEquals(names.toString(), 2, names.size());
            assertTrue(names.stream().allMatch(n -> n.startsWith("plant_") && RecordingFormat.hasExtension(n)));
        }
        assertNotEquals(first.recordingFile(), second.recordingFile());
    }

    @Test
    public void theShellShowsWhereItRecordsAndWhatWasSaved() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8);
        new CliShell(manager, CliShell.plainInput(new BufferedReader(new StringReader("""
            start plant.gsynth --record run --record-results sent,failed
            start plant.gsynth --record-results sent
            help
            stop 1
            exit
            """)), out), out, workingDir, temp.getRoot().toPath(), "9.9.9").run();
        String output = bytes.toString(StandardCharsets.UTF_8);

        Path file = workingDir.resolve("run.gsrec");
        assertTrue(output, output.contains("Recording to: " + file));
        assertTrue(output, output.contains("Error: --record-results needs --record."));
        assertTrue(output, output.contains("--record [file.gsrec]"));
        assertTrue(output, output.contains("Recording saved: " + file + " ("));
        assertTrue(Files.exists(file));
        assertFalse("options are not commands", CliShell.commands(true).contains(""));
    }
}
