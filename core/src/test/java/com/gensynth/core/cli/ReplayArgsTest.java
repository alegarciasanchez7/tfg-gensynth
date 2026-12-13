package com.gensynth.core.cli;

import com.gensynth.core.connectors.runtime.ConnectorDescriptor;
import com.gensynth.core.recording.RecordedResult;
import com.gensynth.core.recording.RecordingReport;
import com.gensynth.core.recording.ReplayRequest;
import com.gensynth.core.recording.ReplaySpeed;
import com.gensynth.plugin.api.ConnectorField;
import com.gensynth.plugin.api.ConnectorInfo;
import org.junit.Test;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

/**
 * The arguments of {@code replay <file.gsrec>}.
 */
public class ReplayArgsTest {

    private static final Path WORK = Path.of("work").toAbsolutePath();
    private static final Path HOME = Path.of("home").toAbsolutePath();

    private static ReplayArgs parse(String... args) {
        return ReplayArgs.parse(List.of(args), WORK, HOME);
    }

    @Test
    public void withoutOptionsTheWholeRecordingOnceAtTheOriginalPace() {
        ReplayArgs args = parse("run.gsrec");

        assertEquals(WORK.resolve("run.gsrec"), args.file());
        assertEquals(1, args.request().fromN());
        assertEquals(Long.MAX_VALUE, args.request().toN());
        assertEquals(ReplaySpeed.pace(1.0), args.request().speed());
        assertEquals(Integer.valueOf(1), args.request().passes());
        assertTrue(args.request().flowIds().isEmpty());
        assertTrue(args.request().outputs().isEmpty());
        // As RERUN in the app: only what the outputs accepted
        assertEquals(Set.of(RecordedResult.SENT), args.request().results());
        assertTrue(args.flows().isEmpty());
        assertTrue(args.settings().isEmpty());
    }

    @Test
    public void readsTheResultsTheFlowsAndTheSettings() {
        ReplayArgs args = parse("r.gsrec", "--send", "Sent,DROPPED", "--flows", "Bus 12, Bus-27,",
            "--set", "my.queue.queue=Test.Q=1", "--set", "Traffic.fileName=copy");

        assertEquals(Set.of(RecordedResult.SENT, RecordedResult.DROPPED), args.request().results());
        assertEquals(List.of("Bus 12", "Bus-27"), args.flows());
        assertEquals(List.of(new ReplayArgs.Setting("my.queue", "queue", "Test.Q=1"),
            new ReplayArgs.Setting("Traffic", "fileName", "copy")), args.settings());
    }

    @Test
    public void withoutSendARecordingOfNoSentMessagesSendsWhatItHolds() {
        RecordingReport onlyFailed = new RecordingReport(Path.of("f.gsrec"), "p", 2, 0, 2, 0, List.of("failed"), 10, true,
            List.of(new RecordingReport.Flow("f1", "Bus-12", "Buses", "o1", 2)), List.of());

        // As RERUN in the app: the sent messages when recorded, otherwise every result recorded
        assertEquals(Set.of(RecordedResult.FAILED), parse("f.gsrec").resolve(onlyFailed, List.of()).results());
        assertEquals(Set.of(RecordedResult.SENT), parse("f.gsrec", "--send", "sent").resolve(onlyFailed, List.of()).results());
    }

    @Test
    public void flowsAndSettingsAreFoundInTheRecording() {
        RecordingReport report = new RecordingReport(Path.of("r.gsrec"), "p", 3, 3, 0, 0, List.of("sent"), 10, true,
            List.of(new RecordingReport.Flow("f1", "Bus-12", "Buses", "o1", 2),
                new RecordingReport.Flow("f2", "Bus-27", "Buses", "o2", 1)),
            List.of(output("o1", "Stations", Map.of("queue", "q", "port", 5672, "durable", true, "password", "")),
                output("o2", "Traffic", Map.of("fileName", "traffic"))));

        ReplayRequest request = parse("r.gsrec", "--flows", "bus-27", "--set", "stations.Queue=other",
            "--set", "Stations.port=5673", "--set", "Stations.durable=FALSE").resolve(report, List.of());

        assertEquals(Set.of("f2"), request.flowIds());
        assertEquals(Map.of("o1", Map.of("queue", "other", "port", 5673, "durable", false)), request.outputs());
        assertTrue(parse("r.gsrec").resolve(report, List.of()).flowIds().isEmpty());

        assertThrows(IllegalArgumentException.class, () -> parse("r.gsrec", "--flows", "Bus-99").resolve(report, List.of()));
        assertTrue(assertThrows(IllegalArgumentException.class,
            () -> parse("r.gsrec", "--set", "Nowhere.queue=x").resolve(report, List.of())).getMessage().contains("Stations, Traffic"));
        assertThrows(IllegalArgumentException.class, () -> parse("r.gsrec", "--set", "Stations.host=x").resolve(report, List.of()));
        assertThrows(IllegalArgumentException.class, () -> parse("r.gsrec", "--set", "Stations.port=many").resolve(report, List.of()));
        assertThrows(IllegalArgumentException.class, () -> parse("r.gsrec", "--set", "Stations.durable=yes").resolve(report, List.of()));
        // Passwords are asked for without showing them, never typed in the command
        assertTrue(assertThrows(IllegalArgumentException.class,
            () -> parse("r.gsrec", "--set", "Stations.password=x").resolve(report, List.of())).getMessage().contains("asks for it"));
    }

    @Test
    public void aSettingCanBeAnyFieldOfTheConnector() {
        ConnectorDescriptor file = new ConnectorDescriptor(new ConnectorInfo("file", "File Output", "1.0.0", "Files"),
            List.of(ConnectorField.text("fileName"), ConnectorField.integer("maxLines"),
                ConnectorField.select("encoding", "UTF-8", "ISO-8859-1"), ConnectorField.password("token")), false);
        RecordingReport report = new RecordingReport(Path.of("r.gsrec"), "p", 1, 1, 0, 0, List.of("sent"), 0, true,
            List.of(new RecordingReport.Flow("f1", "A", null, "o1", 1)),
            List.of(new RecordingReport.Output("o1", "Out", "file", Map.of(), List.of())));

        ReplayRequest request = parse("r.gsrec", "--set", "Out.fileName=copy", "--set", "Out.maxLines=10",
            "--set", "Out.encoding=utf-8").resolve(report, List.of(file));

        assertEquals(Map.of("o1", Map.of("fileName", "copy", "maxLines", 10, "encoding", "UTF-8")), request.outputs());
        assertThrows(IllegalArgumentException.class,
            () -> parse("r.gsrec", "--set", "Out.encoding=ascii").resolve(report, List.of(file)));
        assertThrows(IllegalArgumentException.class,
            () -> parse("r.gsrec", "--set", "Out.token=x").resolve(report, List.of(file)));
        // Not installed here: only the recorded settings are known
        assertThrows(IllegalArgumentException.class, () -> parse("r.gsrec", "--set", "Out.fileName=copy").resolve(report, List.of()));
    }

    private static RecordingReport.Output output(String id, String name, Map<String, Object> settings) {
        return new RecordingReport.Output(id, name, "rabbitmq", new LinkedHashMap<>(settings),
            settings.containsKey("password") ? List.of("password") : List.of());
    }

    @Test
    public void readsTheSpeedTheRangeAndThePasses() {
        assertEquals(ReplaySpeed.pace(2.0), parse("r.gsrec", "--speed", "2").request().speed());
        assertEquals(ReplaySpeed.pace(4.0), parse("r.gsrec", "--speed", "x4").request().speed());
        assertEquals(ReplaySpeed.pace(0.5), parse("r.gsrec", "--speed", "0.5x").request().speed());
        assertTrue(parse("r.gsrec", "--speed", "MAX").request().speed().isMax());
        assertEquals(ReplaySpeed.fixedRate(250), parse("r.gsrec", "--rate", "250").request().speed());

        ReplayArgs ranged = parse("--from", "10", "r.gsrec", "--to", "20", "--repeat", "3");
        assertEquals(10, ranged.request().fromN());
        assertEquals(20, ranged.request().toN());
        assertEquals(Integer.valueOf(3), ranged.request().passes());
        assertNull(parse("r.gsrec", "--repeat", "forever").request().passes());
    }

    @Test
    public void wrongArgumentsExplainTheUsage() {
        assertThrows(IllegalArgumentException.class, () -> parse());
        assertThrows(IllegalArgumentException.class, () -> parse("a.gsrec", "b.gsrec"));
        assertThrows(IllegalArgumentException.class, () -> parse("r.gsrec", "--speed"));
        assertThrows(IllegalArgumentException.class, () -> parse("r.gsrec", "--speed", "fast"));
        assertThrows(IllegalArgumentException.class, () -> parse("r.gsrec", "--speed", "0"));
        assertThrows(IllegalArgumentException.class, () -> parse("r.gsrec", "--speed", "2", "--rate", "5"));
        assertThrows(IllegalArgumentException.class, () -> parse("r.gsrec", "--from", "0"));
        assertThrows(IllegalArgumentException.class, () -> parse("r.gsrec", "--from", "9", "--to", "3"));
        assertThrows(IllegalArgumentException.class, () -> parse("r.gsrec", "--repeat", "never"));
        assertThrows(IllegalArgumentException.class, () -> parse("r.gsrec", "--send", "sent,lost"));
        assertThrows(IllegalArgumentException.class, () -> parse("r.gsrec", "--flows", " , "));
        assertThrows(IllegalArgumentException.class, () -> parse("r.gsrec", "--set", "queue=x"));
        assertThrows(IllegalArgumentException.class, () -> parse("r.gsrec", "--set", "Stations.queue"));
        assertThrows(IllegalArgumentException.class, () -> parse("r.gsrec", "--set", "Stations.=x"));
        IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class,
            () -> parse("r.gsrec", "--loop", "2"));
        assertTrue(unknown.getMessage().contains(ReplayArgs.USAGE));
    }
}
