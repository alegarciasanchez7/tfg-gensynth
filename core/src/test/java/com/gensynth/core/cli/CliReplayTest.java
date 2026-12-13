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

    /**
     * Writes a recording of two flows of group Plant, each to its File Output: Temperature
     * (output Temps) with 4 sent and 2 failed messages, Pressure (output Press) with 3 sent.
     */
    private Path twoFlows(String name) throws Exception {
        RecordingCodec codec = new RecordingCodec();
        ObjectNode header = codec.mapper().createObjectNode();
        header.put("format", RecordingFormat.FORMAT_ID);
        header.put("version", RecordingFormat.VERSION);
        header.put("project", "plant");
        header.putArray("results").add("sent").add("failed");
        header.putArray("groups").addObject().put("id", "g1").put("name", "Plant");
        var flows = header.putArray("flows");
        flows.addObject().put("id", "f1").put("name", "Temperature").put("groupId", "g1").put("outputId", "o1").put("fileFormat", "txt");
        flows.addObject().put("id", "f2").put("name", "Pressure").put("groupId", "g1").put("outputId", "o2").put("fileFormat", "txt");
        var outputs = header.putArray("outputs");
        ObjectNode temps = outputs.addObject().put("id", "o1").put("name", "Temps").put("technology", "file");
        temps.putObject("connectorConfig").put("fileName", "temps");
        temps.putArray("secretFields");
        ObjectNode press = outputs.addObject().put("id", "o2").put("name", "Press").put("technology", "file");
        press.putObject("connectorConfig").put("fileName", "press");
        press.putArray("secretFields");
        header.putArray("variables");
        Path recording = workingDir.resolve(name);
        try (RecordingWriter writer = RecordingWriter.create(recording, header, codec, null)) {
            long n = 1;
            for (int i = 0; i < 6; i++) {
                RecordedResult result = i < 4 ? RecordedResult.SENT : RecordedResult.FAILED;
                writer.append(new RecordedMessage(n, 1_000 + n * 10, n, "g1", "f1", "o1", result,
                    result == RecordedResult.FAILED ? "refused" : null, "t" + i, Map.of()));
                n++;
                if (i < 3) {
                    writer.append(new RecordedMessage(n, 1_000 + n * 10, n, "g1", "f2", "o2", RecordedResult.SENT, null,
                        "p" + i, Map.of()));
                    n++;
                }
            }
            writer.finish(2_000);
        }
        return recording;
    }

    @Test
    public void seeShowsTheFlowsAndOutputsOfARecording() throws Exception {
        twoFlows("two.gsrec");

        shell.execute("see two.gsrec");

        assertTrue(output(), output().contains("two.gsrec (recorded from plant)"));
        assertTrue(output(), output().contains("9 messages over 00:00:00: 7 sent, 2 failed, dropped not recorded"));
        assertTrue(output(), output().contains("\"Temperature\" (Plant) -> output \"Temps\", 6 messages"));
        assertTrue(output(), output().contains("\"Pressure\" (Plant) -> output \"Press\", 3 messages"));
        assertTrue(output(), output().contains("\"Temps\" (file): fileName=temps"));
    }

    @Test
    public void flowsResultsAndSettingsChooseWhatIsSentAsInTheApp() throws Exception {
        twoFlows("two.gsrec");

        shell.execute("replay two.gsrec --speed max --flows temperature --send sent,failed --set Temps.fileName=copy");

        assertTrue(output(), output().contains("Sends: sent,failed messages of temperature (6 a pass)"));
        assertTrue(output(), output().contains("Output 'Temps': fileName = copy"));
        eventually().until(() -> "finished".equals(manager.replayStatus().state()));
        assertEquals(6, manager.replayStatus().sent());
        Path written = onlyFile(replayFolder(outputs));
        assertTrue(written.toString(), written.getFileName().toString().startsWith("copy"));
        assertEquals(List.of("t0", "t1", "t2", "t3", "t4", "t5"), Files.readAllLines(written));

        // Without options, as RERUN: every flow, only the messages the outputs accepted
        shell.execute("replay two.gsrec --speed max");
        eventually().until(() -> "finished".equals(manager.replayStatus().state()));
        assertEquals(7, manager.replayStatus().sent());

        shell.execute("replay two.gsrec --flows Wind");
        assertTrue(output(), output().contains("The recording has no flow 'Wind'. Its flows: Temperature, Pressure"));
    }

    @Test
    public void aReplayPausesAndResumes() throws Exception {
        twoFlows("two.gsrec");
        twoFlows("other.gsrec");
        shell.execute("replay pause");
        assertTrue(output(), output().contains("No replay is running"));

        shell.execute("replay two.gsrec --rate 20 --repeat forever");
        eventually().until(() -> "running".equals(manager.replayStatus().state()));
        shell.execute("replay pause");
        assertTrue(output(), output().contains("Replay paused"));
        assertEquals("paused", manager.replayStatus().state());

        // Another recording can be seen meanwhile, without closing the one being replayed
        shell.execute("see other.gsrec");
        assertTrue(output(), output().contains("other.gsrec (recorded from plant)"));
        shell.execute("replay resume");
        assertEquals("running", manager.replayStatus().state());
        shell.execute("replay resume");
        assertTrue(output(), output().contains("No replay is paused"));

        shell.execute("replay stop");
        assertFalse(manager.replayStatus().isActive());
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
