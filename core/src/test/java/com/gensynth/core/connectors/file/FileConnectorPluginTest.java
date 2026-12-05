package com.gensynth.core.connectors.file;

import com.gensynth.plugin.api.ConnectorConfig;
import com.gensynth.plugin.api.ConnectorContext;
import com.gensynth.plugin.api.ConnectorSession;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Two File Output flows must never write to the same file by mistake: the second one fails to
 * connect with a clear message until the first closes its session. Flows that turn on Share file
 * write one file together, which stays a valid document.
 */
public class FileConnectorPluginTest {

    /** Date of the files created in these tests. */
    private static final String DATE = "2026-11-30_21-05-12";
    private final FileConnectorPlugin plugin = new FileConnectorPlugin(
        java.time.Clock.fixed(java.time.Instant.parse("2026-11-30T21:05:12Z"), java.time.ZoneOffset.UTC));
    private final List<ConnectorSession> sessions = new ArrayList<>();
    private Path outputDir;

    @Before
    public void setUp() throws IOException {
        outputDir = Files.createTempDirectory("gensynth-file-connector-");
    }

    @After
    public void tearDown() throws Exception {
        for (ConnectorSession session : sessions) {
            session.close();
        }
    }

    @Test
    public void namesThatSanitizeToTheSameFileAreRefused() throws IOException {
        open("Sensor 1", "Plant", null);

        IOException error = openExpectingFailure("Sensor_1", "Plant", null);

        Path file = outputDir.resolve("Plant").resolve("Sensor_1_" + DATE + ".json").toAbsolutePath().normalize();
        assertEquals(FileConnectorPlugin.fileInUseMessage(file), error.getMessage());
        assertEquals("File \"" + file + "\" is already used by another flow; give this flow a different name or File name",
                error.getMessage());
    }

    @Test
    public void theSameExplicitFileNameIsRefused() throws IOException {
        open("Sensor", "Plant", "readings");

        IOException error = openExpectingFailure("Pump", "Plant", "readings");

        assertTrue(error.getMessage(), error.getMessage().contains("is already used by another flow"));
    }

    @Test
    public void groupsMappedToTheSameFolderAreRefused() throws IOException {
        open("Sensor", "Plant A", null);

        IOException error = openExpectingFailure("Sensor", "Plant_A", null);

        assertTrue(error.getMessage(), error.getMessage().contains("is already used by another flow"));
    }

    @Test
    public void closingASessionFreesItsFile() throws Exception {
        ConnectorSession first = open("Sensor 1", "Plant", null);
        first.send("{\"a\":1}".getBytes(StandardCharsets.UTF_8), Map.of());
        first.close();
        sessions.remove(first);

        ConnectorSession second = open("Sensor_1", "Plant", null);

        assertTrue(second.isHealthy());
    }

    @Test
    public void differentNamesWriteToDifferentFiles() throws IOException {
        open("Sensor 1", "Plant", null);
        open("Sensor 2", "Plant", null);
        open("Sensor 1", "Other", null);

        assertEquals(3, sessions.size());
    }

    @Test
    public void aFailedOpenDoesNotKeepTheFileTaken() throws IOException {
        // A regular file where the group folder should be makes the open fail
        Path blocker = Files.createFile(outputDir.resolve("Plant"));

        IOException first = openExpectingFailure("Sensor", "Plant", null);
        IOException second = openExpectingFailure("Sensor", "Plant", null);

        assertNotEquals("the second attempt must fail for the same reason, not as a duplicate",
                FileConnectorPlugin.fileInUseMessage(outputDir.resolve("Plant").resolve("Sensor_" + DATE + ".json")
                        .toAbsolutePath().normalize()), second.getMessage());
        assertEquals(first.getClass(), second.getClass());

        Files.delete(blocker);
        assertNotNull(open("Sensor", "Plant", null));
    }

    @Test
    public void sharedSessionsWriteOneJsonArrayClosedByTheLastOne() throws Exception {
        ConnectorSession sensor = openShared("Sensor", "Plant A", "readings", "json", outputDir);
        ConnectorSession pump = openShared("Pump", "Plant B", "readings", "json", outputDir);
        Path file = outputDir.resolve("readings_" + DATE + ".json");

        send(sensor, "{\"a\":1}");
        send(pump, "{\"b\":2}");
        close(sensor);
        assertTrue("the file stays open for the other flow", pump.isHealthy());
        send(pump, "{\"b\":3}");
        assertEquals("[\n{\"a\":1},\n{\"b\":2},\n{\"b\":3}", read(file));

        close(pump);

        assertEquals("[\n{\"a\":1},\n{\"b\":2},\n{\"b\":3}\n]", read(file));
        assertFalse("no group sub-folder", Files.exists(outputDir.resolve("Plant_A")));
    }

    @Test
    public void sharedXmlKeepsOneDataset() throws Exception {
        ConnectorSession first = openShared("Sensor", "Plant", "readings", "xml", outputDir);
        ConnectorSession second = openShared("Pump", "Plant", "readings", "xml", outputDir);

        send(first, "<r>1</r>");
        send(second, "<r>2</r>");
        close(second);
        close(first);

        assertEquals("<dataset>\n<r>1</r>\n<r>2</r>\n</dataset>", read(outputDir.resolve("readings_" + DATE + ".xml")));
    }

    @Test
    public void aFileIsOnlySharedWhenEveryFlowSharesIt() throws IOException {
        // Mapped to the same file: <dir>/Plant/readings.json
        openShared("Sensor", "Other", "readings", "json", outputDir.resolve("Plant"));

        IOException error = openExpectingFailure("Pump", "Plant", "readings");

        Path file = outputDir.resolve("Plant").resolve("readings_" + DATE + ".json").toAbsolutePath().normalize();
        assertEquals(FileConnectorPlugin.shareFileOffMessage(file), error.getMessage());
    }

    @Test
    public void flowsThatShareAFileNeedTheSameFormat() throws IOException {
        openShared("Sensor", "Plant", "readings", "json", outputDir);

        IOException error = expectFailure(() -> openShared("Pump", "Plant", "readings", "csv", outputDir));

        Path file = outputDir.resolve("readings_" + DATE + ".json").toAbsolutePath().normalize();
        assertEquals(FileConnectorPlugin.formatMismatchMessage(file, "json"), error.getMessage());
        assertTrue(error.getMessage(), error.getMessage().contains("Message Format is JSON"));
        // A file that is not shared keeps its own name, whatever its format
        assertNotNull(openShared("Pump", "Plant", "other", "csv", outputDir));
    }

    @Test
    public void sharedCsvRejectsMessagesWithOtherColumns() throws Exception {
        ConnectorSession sensor = openShared("Sensor", "Plant", "readings", "csv", outputDir);
        ConnectorSession pump = openShared("Pump", "Plant", "readings", "csv", outputDir);
        Path file = outputDir.resolve("readings_" + DATE + ".csv").toAbsolutePath().normalize();

        send(sensor, "1,2,3");
        IOException error = expectFailure(() -> send(pump, "4,5"));
        send(pump, "\"a,b\",5,6");
        close(sensor);
        close(pump);

        assertEquals(FileConnectorPlugin.csvColumnsMessage(file, 2, 3), error.getMessage());
        assertEquals("1,2,3\n\"a,b\",5,6\n", read(file));
    }

    @Test
    public void concurrentSharedWritesKeepEveryLineWhole() throws Exception {
        int flows = 4;
        int messages = 200;
        List<ConnectorSession> shared = new ArrayList<>();
        for (int f = 0; f < flows; f++) {
            shared.add(openShared("Flow " + f, "Group " + f, "all", "txt", outputDir));
        }
        List<Thread> threads = new ArrayList<>();
        List<Throwable> failures = java.util.Collections.synchronizedList(new ArrayList<>());
        for (int f = 0; f < flows; f++) {
            ConnectorSession session = shared.get(f);
            String flow = "flow" + f;
            Thread thread = new Thread(() -> {
                try {
                    for (int i = 0; i < messages; i++) {
                        send(session, flow + "-" + i);
                    }
                } catch (Exception e) {
                    failures.add(e);
                }
            });
            threads.add(thread);
            thread.start();
        }
        for (Thread thread : threads) {
            thread.join();
        }
        for (ConnectorSession session : shared) {
            close(session);
        }

        assertTrue(failures.toString(), failures.isEmpty());
        List<String> lines = Files.readAllLines(outputDir.resolve("all_" + DATE + ".txt"), StandardCharsets.UTF_8);
        assertEquals(flows * messages, lines.size());
        assertTrue(lines.stream().allMatch(line -> line.matches("flow\\d-\\d+")));
    }

    @Test
    public void closingEverySharedSessionFreesTheFile() throws Exception {
        ConnectorSession first = openShared("Sensor", "Plant", "readings", "json", outputDir.resolve("Plant"));
        ConnectorSession second = openShared("Pump", "Plant", "readings", "json", outputDir.resolve("Plant"));
        close(first);
        close(second);

        // Now a flow that does not share it can write it
        assertTrue(open("Pump", "Plant", "readings").isHealthy());
    }

    @Test
    public void everyRunWritesANewFileNamedWithItsDate() throws Exception {
        ConnectorSession first = open("Sensor", "Plant", null);
        send(first, "{\"run\":1}");
        close(first);
        // Started again in the same second: a second file, the first one is left as it was
        ConnectorSession second = open("Sensor", "Plant", null);
        send(second, "{\"run\":2}");
        close(second);

        Path folder = outputDir.resolve("Plant");
        assertEquals("[\n{\"run\":1}\n]", read(folder.resolve("Sensor_" + DATE + ".json")));
        assertEquals("[\n{\"run\":2}\n]", read(folder.resolve("Sensor_" + DATE + "_2.json")));
    }

    @Test
    public void flowsNamingTheSameFileCollideWhateverTheSecondTheyStart() throws IOException {
        open("Sensor", "Plant", "readings");
        FileConnectorPlugin later = new FileConnectorPlugin(
            java.time.Clock.fixed(java.time.Instant.parse("2026-11-30T21:06:00Z"), java.time.ZoneOffset.UTC));

        IOException error = expectFailure(() -> sessions.add(later.connect(config("readings"),
            new ConnectorContext("Pump", "Plant", null))));

        Path file = outputDir.resolve("Plant").resolve("readings_" + DATE + ".json").toAbsolutePath().normalize();
        assertEquals(FileConnectorPlugin.fileInUseMessage(file), error.getMessage());
    }

    @Test
    public void aFlowThatStartsLaterJoinsTheSharedFileOfTheFirstOne() throws Exception {
        ConnectorSession sensor = openShared("Sensor", "Plant", "readings", "txt", outputDir);
        FileConnectorPlugin later = new FileConnectorPlugin(
            java.time.Clock.fixed(java.time.Instant.parse("2026-11-30T21:06:00Z"), java.time.ZoneOffset.UTC));
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("outputDir", outputDir.toString());
        raw.put("fileName", "readings");
        raw.put(FileConnectorPlugin.FORMAT, "txt");
        raw.put(FileConnectorPlugin.SHARE_FILE, true);
        ConnectorSession pump = later.connect(ConnectorConfig.resolve(later.fields(), raw),
            new ConnectorContext("Pump", "Other", null));
        sessions.add(pump);

        send(sensor, "a");
        send(pump, "b");
        close(sensor);
        close(pump);

        assertEquals("a\nb\n", read(outputDir.resolve("readings_" + DATE + ".txt")));
    }

    @Test
    public void csvColumnsIgnoreCommasInQuotesAndLaterLines() {
        assertEquals(1, FileConnectorPlugin.csvColumns("abc".getBytes(StandardCharsets.UTF_8)));
        assertEquals(3, FileConnectorPlugin.csvColumns("a,\"b,c\",d".getBytes(StandardCharsets.UTF_8)));
        assertEquals(2, FileConnectorPlugin.csvColumns("a,b\nc,d,e".getBytes(StandardCharsets.UTF_8)));
    }

    private ConnectorSession open(String flowName, String groupName, String fileName) throws IOException {
        ConnectorSession session = plugin.connect(config(fileName), new ConnectorContext(flowName, groupName, null));
        sessions.add(session);
        return session;
    }

    private ConnectorSession openShared(String flowName, String groupName, String fileName, String format, Path dir)
            throws IOException {
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("outputDir", dir.toString());
        raw.put("fileName", fileName);
        raw.put(FileConnectorPlugin.FORMAT, format);
        raw.put(FileConnectorPlugin.SHARE_FILE, true);
        ConnectorSession session = plugin.connect(ConnectorConfig.resolve(plugin.fields(), raw),
            new ConnectorContext(flowName, groupName, null));
        sessions.add(session);
        return session;
    }

    private static void send(ConnectorSession session, String message) throws Exception {
        session.send(message.getBytes(StandardCharsets.UTF_8), Map.of());
    }

    private void close(ConnectorSession session) throws Exception {
        session.close();
        sessions.remove(session);
    }

    private static String read(Path file) throws IOException {
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    private interface Action {
        void run() throws Exception;
    }

    private static IOException expectFailure(Action action) {
        try {
            action.run();
        } catch (IOException ex) {
            return ex;
        } catch (Exception ex) {
            throw new AssertionError("Expected an IOException", ex);
        }
        fail("The action must fail");
        return null;
    }

    private IOException openExpectingFailure(String flowName, String groupName, String fileName) {
        try {
            open(flowName, groupName, fileName);
        } catch (IOException ex) {
            return ex;
        }
        fail("Opening flow " + flowName + " in group " + groupName + " must fail");
        return null;
    }

    private ConnectorConfig config(String fileName) {
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("outputDir", outputDir.toString());
        if (fileName != null) {
            raw.put("fileName", fileName);
        }
        return ConnectorConfig.resolve(plugin.fields(), raw);
    }
}
