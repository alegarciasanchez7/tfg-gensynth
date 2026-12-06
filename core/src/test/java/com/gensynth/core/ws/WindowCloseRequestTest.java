package com.gensynth.core.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gensynth.core.connectors.runtime.ConnectorCatalogService;
import com.gensynth.core.persistence.NoOpStateRepository;
import org.java_websocket.WebSocket;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Closing the desktop window asks its UI first (CLOSE_REQUESTED), which closes it with
 * CLOSE_WINDOW once the user confirms, so unsaved changes are never lost by a click on the X.
 */
public class WindowCloseRequestTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private UiBridgeWebSocketServer server;
    private WebSocket desktop;
    private final AtomicInteger closed = new AtomicInteger();
    private final AtomicLong now = new AtomicLong(1_000_000);

    @Before
    public void setUp() {
        server = UiBridgeWebSocketServer.createHeadless(new ConnectorCatalogService(), new NoOpStateRepository());
        server.closeClock = now::get;
        desktop = mock(WebSocket.class);
        when(desktop.isOpen()).thenReturn(true);
    }

    @After
    public void tearDown() {
        server.shutdown();
    }

    private void connectDesktopWindow() {
        server.setWindowCloser(closed::incrementAndGet);
        server.desktopSocket.set(desktop);
    }

    private void closeWindowCommand(String commandId, boolean confirmed) {
        server.onMessage(desktop, "{\"type\":\"CLOSE_WINDOW\",\"commandId\":\"" + commandId
            + "\",\"protocolVersion\":\"1.0.0\",\"payload\":{\"confirmed\":" + confirmed + "}}");
    }

    private List<JsonNode> sent() throws Exception {
        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(desktop, atLeastOnce()).send(captor.capture());
        List<JsonNode> messages = new ArrayList<>();
        for (String message : captor.getAllValues()) {
            messages.add(MAPPER.readTree(message));
        }
        return messages;
    }

    private long closeRequests() throws Exception {
        return sent().stream().filter(m -> "CLOSE_REQUESTED".equals(m.path("type").asText())).count();
    }

    @Test
    public void withoutADesktopUiTheWindowClosesAtOnce() {
        server.setWindowCloser(closed::incrementAndGet);

        assertFalse(server.requestWindowClose());
    }

    @Test
    public void theUiIsAskedAndClosesTheWindowOnceConfirmed() throws Exception {
        connectDesktopWindow();

        assertTrue(server.requestWindowClose());
        assertEquals(1, closeRequests());
        assertEquals("nothing closes until the UI confirms", 0, closed.get());

        closeWindowCommand("close", true);

        assertEquals(1, closed.get());
    }

    @Test
    public void whileTheUserIsAskedAnotherClickDoesNotCloseTheWindow() throws Exception {
        connectDesktopWindow();
        assertTrue(server.requestWindowClose());
        // Unsaved changes: the UI shows its dialog
        closeWindowCommand("asking", false);

        now.addAndGet(60_000);
        assertTrue(server.requestWindowClose());

        assertEquals(2, closeRequests());
        assertEquals(0, closed.get());
    }

    @Test
    public void aUiThatNeverAnswersCannotKeepTheWindowOpen() throws Exception {
        connectDesktopWindow();
        assertTrue(server.requestWindowClose());

        // A quick second click still waits for the UI
        now.addAndGet(500);
        assertTrue(server.requestWindowClose());
        // Later, with no answer at all, the window closes at once
        now.addAndGet(UiBridgeWebSocketServer.CLOSE_ANSWER_TIMEOUT_MS);
        assertFalse(server.requestWindowClose());
    }

    @Test
    public void closeWindowNeedsADesktopWindow() throws Exception {
        server.desktopSocket.set(desktop);

        closeWindowCommand("browser", true);

        JsonNode error = sent().stream()
            .filter(m -> "ERROR".equals(m.path("type").asText()) && "browser".equals(m.path("commandId").asText()))
            .findFirst().orElseThrow();
        assertEquals("NO_DESKTOP_WINDOW", error.path("payload").path("code").asText());
        assertEquals(0, closed.get());
    }
}
