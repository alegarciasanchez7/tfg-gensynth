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
 * Two File Output sessions must never write to the same file by mistake: the second one fails to
 * connect with a clear message until the first closes its session. The Core opens one session per
 * output, named after the output, and the file goes straight into the output folder.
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

        Path file = outputDir.resolve("Sensor_1_" + DATE + ".json").toAbsolutePath().normalize();
        assertEquals(FileConnectorPlugin.fileInUseMessage(file), error.getMessage());
        assertEquals("File \"" + file + "\" is already used by another output; give this output a different name or File name",
                error.getMessage());
    }

    @Test
    public void theSameExplicitFileNameIsRefused() throws IOException {
        open("Sensor", "Plant", "readings");

        IOException error = openExpectingFailure("Pump", "Plant", "readings");

        assertTrue(error.getMessage(), error.getMessage().contains("is already used by another output"));
    }

    @Test
    public void theGroupOfTheSessionDoesNotChangeTheFile() throws IOException {
        open("Sensor", "Plant A", null);

        IOException error = openExpectingFailure("Sensor", "Plant B", null);

        assertTrue(error.getMessage(), error.getMessage().contains("is already used by another output"));
        assertFalse("no group sub-folder", Files.exists(outputDir.resolve("Plant_A")));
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
        open("Sensor 3", "Other", null);

        assertEquals(3, sessions.size());
    }

    @Test
    public void aFailedOpenDoesNotKeepTheFileTaken() throws IOException {
        // A regular file where the output folder should be makes the open fail
        Path blocker = Files.createFile(outputDir.resolve("blocked"));
        Path folder = blocker.resolve("files");

        IOException first = expectFailure(() -> openIn(folder, "Sensor"));
        IOException second = expectFailure(() -> openIn(folder, "Sensor"));

        assertNotEquals("the second attempt must fail for the same reason, not as a duplicate",
                FileConnectorPlugin.fileInUseMessage(folder.resolve("Sensor_" + DATE + ".json")
                        .toAbsolutePath().normalize()), second.getMessage());
        assertEquals(first.getClass(), second.getClass());

        Files.delete(blocker);
        assertNotNull(openIn(folder, "Sensor"));
    }

    @Test
    public void theFileGoesStraightIntoTheOutputFolder() throws Exception {
        ConnectorSession session = openShared("lecturas", "Plant A", "json");
        send(session, "{\"a\":1}");
        close(session);

        assertEquals("[\n{\"a\":1}\n]", read(outputDir.resolve("lecturas_" + DATE + ".json")));
        assertFalse("no group sub-folder", Files.exists(outputDir.resolve("Plant_A")));
    }

    @Test
    public void aCsvFileKeepsTheColumnsOfItsFirstLine() throws Exception {
        ConnectorSession session = openShared("lecturas", "Plant", "csv");
        Path file = outputDir.resolve("lecturas_" + DATE + ".csv").toAbsolutePath().normalize();

        send(session, "1,2,3");
        IOException error = expectFailure(() -> send(session, "4,5"));
        send(session, "\"a,b\",5,6");
        close(session);

        assertEquals(FileConnectorPlugin.csvColumnsMessage(file, 2, 3), error.getMessage());
        assertEquals("1,2,3\n\"a,b\",5,6\n", read(file));
    }

    @Test
    public void concurrentSendsToOneSessionKeepEveryMessageWhole() throws Exception {
        // The Core shares one session between the flows of an output
        ConnectorSession session = openShared("all", "Plant", "json");
        int threads = 4;
        int messages = 200;
        List<Thread> workers = new ArrayList<>();
        List<Throwable> failures = java.util.Collections.synchronizedList(new ArrayList<>());
        for (int t = 0; t < threads; t++) {
            String flow = "flow" + t;
            Thread worker = new Thread(() -> {
                try {
                    for (int i = 0; i < messages; i++) {
                        send(session, "{\"f\":\"" + flow + "\",\"i\":" + i + "}");
                    }
                } catch (Exception e) {
                    failures.add(e);
                }
            });
            workers.add(worker);
            worker.start();
        }
        for (Thread worker : workers) {
            worker.join();
        }
        close(session);

        assertTrue(failures.toString(), failures.isEmpty());
        String text = read(outputDir.resolve("all_" + DATE + ".json"));
        assertTrue(text.startsWith("[\n") && text.endsWith("\n]"));
        assertEquals(threads * messages, text.split("\\{\"f\":").length - 1);
    }

    @Test
    public void theSessionTellsWhichFileItWritesAndHowManyMessages() throws Exception {
        ConnectorSession session = openShared("lecturas", "Plant", "txt");
        send(session, "a");
        send(session, "b");

        assertTrue(session instanceof com.gensynth.core.connectors.runtime.FileTarget);
        com.gensynth.core.connectors.runtime.FileTarget target = (com.gensynth.core.connectors.runtime.FileTarget) session;
        assertEquals(outputDir.resolve("lecturas_" + DATE + ".txt").toAbsolutePath().normalize(), target.file());
        assertEquals(2, target.messagesWritten());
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

        assertEquals("[\n{\"run\":1}\n]", read(outputDir.resolve("Sensor_" + DATE + ".json")));
        assertEquals("[\n{\"run\":2}\n]", read(outputDir.resolve("Sensor_" + DATE + "_2.json")));
    }

    @Test
    public void flowsNamingTheSameFileCollideWhateverTheSecondTheyStart() throws IOException {
        open("Sensor", "Plant", "readings");
        FileConnectorPlugin later = new FileConnectorPlugin(
            java.time.Clock.fixed(java.time.Instant.parse("2026-11-30T21:06:00Z"), java.time.ZoneOffset.UTC));

        IOException error = expectFailure(() -> sessions.add(later.connect(config("readings"),
            new ConnectorContext("Pump", "Plant", null))));

        Path file = outputDir.resolve("readings_" + DATE + ".json").toAbsolutePath().normalize();
        assertEquals(FileConnectorPlugin.fileInUseMessage(file), error.getMessage());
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

    /** A session as the Core opens it for an output: named after the output, in the flows' format. */
    private ConnectorSession openShared(String outputName, String groupName, String format) throws IOException {
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("outputDir", outputDir.toString());
        raw.put(FileConnectorPlugin.FORMAT, format);
        ConnectorSession session = plugin.connect(ConnectorConfig.resolve(plugin.fields(), raw),
            new ConnectorContext(outputName, groupName, null));
        sessions.add(session);
        return session;
    }

    /** A session writing in another folder. */
    private ConnectorSession openIn(Path folder, String outputName) throws IOException {
        ConnectorSession session = plugin.connect(
            ConnectorConfig.resolve(plugin.fields(), Map.of("outputDir", folder.toString())),
            new ConnectorContext(outputName, "Plant", null));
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
