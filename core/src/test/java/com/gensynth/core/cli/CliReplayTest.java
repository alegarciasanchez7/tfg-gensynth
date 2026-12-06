package com.gensynth.core.cli;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gensynth.core.connectors.runtime.ConnectorCatalogService;
import com.gensynth.core.model.RecordingOptions;
import com.gensynth.core.model.SimulationSnapshot;
import com.gensynth.core.recording.RecordedMessage;
import com.gensynth.core.recording.RecordedResult;
import com.gensynth.core.recording.RecordingCodec;
import com.gensynth.core.recording.RecordingFormat;
import com.gensynth.core.recording.RecordingWriter;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static com.gensynth.core.TestWaits.eventually;
import static org.junit.Assert.*;

/**
 * {@code replay <file.gsrec>}: the command line sends a recording again, as RERUN in the app.
 */
public class CliReplayTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private Path workingDir;
    private Path outputs;
    private SimulationManager manager;
    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    private final List<String> secretPrompts = new ArrayList<>();
    private CliShell shell;

    @Before
    public void setUp() throws Exception {
        workingDir = temp.newFolder("work").toPath();
        outputs = temp.newFolder("outputs").toPath();
        manager = new SimulationManager(ConnectorCatalogService::new, () -> outputs.resolve("OUTPUT").toString());
        TestProjects.fileProject(workingDir.resolve("plant.gsynth"));
        PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8);
        CliShell.LineSource input = new CliShell.LineSource() {
            @Override
            public String readLine(String prompt) {
                return null;
            }

            @Override
            public String readSecret(String prompt) {
                secretPrompts.add(prompt);
                return "s3cret";
            }
        };
        shell = new CliShell(manager, input, out, workingDir, temp.getRoot().toPath(), "9.9.9");
    }

    @After
    public void tearDown() {
        manager.shutdown();
    }

    private String output() {
        return bytes.toString(StandardCharsets.UTF_8);
    }

    private static Path onlyFile(Path folder) throws Exception {
        try (Stream<Path> files = Files.walk(folder)) {
            List<Path> found = files.filter(Files::isRegularFile).toList();
            assertEquals(found.toString(), 1, found.size());
            return found.get(0);
        }
    }

    private static Path replayFolder(Path outputs) throws Exception {
        try (Stream<Path> files = Files.list(outputs)) {
            return files.filter(p -> p.getFileName().toString().startsWith("REPLAY_FILES_")).findFirst().orElseThrow();
        }
    }

    @Test
    public void aRecordedRunIsSentAgainWithTheSameBytes() throws Exception {
        Path recording = workingDir.resolve("run.gsrec");
        SimulationSnapshot started = manager.start(workingDir.resolve("plant.gsynth"), new RecordingOptions(recording, null));
        eventually().until(() -> manager.list().get(0).recordedMessages() >= 5);
        SimulationSnapshot stopped = manager.stop(started.id());
        byte[] original = Files.readAllBytes(onlyFile(Path.of(stopped.outputDir())));

        shell.execute("replay run.gsrec --speed max");
        assertTrue(output(), output().contains("Replay started 'run.gsrec': messages #1 to #" + stopped.recordedMessages()));
        assertTrue(output(), output().contains("REPLAY_FILES_"));
        eventually().until(() -> "finished".equals(manager.replayStatus().state()));

        shell.execute("replay");
        assertTrue(output(), output().contains("Replay finished: pass 1 of 1"));
        assertTrue(output(), output().contains(stopped.recordedMessages() + " sent"));
        assertArrayEquals(original, Files.readAllBytes(onlyFile(replayFolder(outputs))));
    }

    @Test
    public void untilStoppedRunsUntilReplayStop() throws Exception {
        Path recording = workingDir.resolve("run.gsrec");
        SimulationSnapshot started = manager.start(workingDir.resolve("plant.gsynth"), new RecordingOptions(recording, null));
        eventually().until(() -> manager.list().get(0).recordedMessages() >= 2);
        manager.stop(started.id());

        shell.execute("replay run.gsrec --rate 1000 --repeat forever");
        assertTrue(output(), output().contains("1.0K messages per second, until stopped"));
        eventually().until(() -> manager.replayStatus().pass() >= 2);
        shell.execute("replay run.gsrec");
        assertTrue(output(), output().contains("A replay is already running"));

        shell.execute("replay stop");
        assertTrue(output(), output().contains("Replay stopped: pass "));
        assertTrue(output(), output().contains("(until stopped)"));
        assertFalse(manager.replayStatus().isActive());
    }

    @Test
    public void aPasswordNotSavedIsAskedForWithoutShowingIt() throws Exception {
        RecordingCodec codec = new RecordingCodec();
        ObjectNode header = codec.mapper().createObjectNode();
        header.put("format", RecordingFormat.FORMAT_ID);
        header.put("version", RecordingFormat.VERSION);
        header.putArray("results").add("sent");
        header.putArray("groups").addObject().put("id", "g1").put("name", "Plant");
        header.putArray("flows").addObject().put("id", "f1").put("name", "Pressure").put("outputId", "o1");
        ObjectNode broker = header.putArray("outputs").addObject().put("id", "o1").put("name", "queue").put("technology", "nowhere");
        broker.putObject("connectorConfig").putNull("password");
        broker.putArray("secretFields").add("password");
        header.putArray("variables");
        Path recording = workingDir.resolve("broker.gsrec");
        try (RecordingWriter writer = RecordingWriter.create(recording, header, codec, null)) {
            writer.append(new RecordedMessage(1, 1_000, 1, "g1", "f1", "o1", RecordedResult.SENT, null, "{}", Map.of()));
            writer.finish(2_000);
        }

        shell.execute("replay broker.gsrec");

        assertEquals(List.of("Password of output 'queue' (password): "), secretPrompts);
        // The connector does not exist here: the replay starts, then ends with the reason
        eventually().until(() -> "error".equals(manager.replayStatus().state()));
        assertTrue(manager.replayStatus().error(), manager.replayStatus().error().contains("queue"));
        shell.execute("replay");
        assertTrue(output(), output().contains("Replay error"));
        assertFalse(output(), output().contains("s3cret"));
    }

    @Test
    public void errorsAndTheIdleStatus() {
        shell.execute("replay");
        assertTrue(output(), output().contains("No replay in this session. Usage: replay <file.gsrec>"));
        shell.execute("replay missing.gsrec");
        assertTrue(output(), output().contains("File not found"));
        shell.execute("replay run.gsrec --speed fast");
        assertTrue(output(), output().contains("--speed needs a number greater than 0"));
        assertTrue(CliShell.commands(false).contains("replay"));
    }
}
