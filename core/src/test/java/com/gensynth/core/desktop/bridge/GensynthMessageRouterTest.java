package com.gensynth.core.desktop.bridge;

import com.gensynth.core.ws.UiBridgeWebSocketServer;
import org.cef.browser.CefBrowser;
import org.cef.callback.CefQueryCallback;
import org.java_websocket.WebSocket;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import javax.swing.SwingUtilities;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Only one save, load or folder dialog may be open at a time: a request that arrives while one
 * is open (as when the UI sends the same command again) must not open a second dialog.
 */
public class GensynthMessageRouterTest {

    private static final String LOAD = "{\"type\":\"LOAD_STATE\",\"commandId\":\"cmd_1\",\"payload\":{}}";

    @Test
    public void aSecondDialogRequestIsRejectedWhileTheFirstIsOpen() throws Exception {
        GensynthMessageRouter router = new GensynthMessageRouter(null);
        CountDownLatch dialogOpen = new CountDownLatch(1);
        CountDownLatch closeDialog = new CountDownLatch(1);
        AtomicInteger dialogsShown = new AtomicInteger();

        CefQueryCallback first = mock(CefQueryCallback.class);
        router.runFileDialog(LOAD, first, () -> {
            dialogsShown.incrementAndGet();
            dialogOpen.countDown();
            awaitQuietly(closeDialog);
        });
        assertTrue(dialogOpen.await(5, TimeUnit.SECONDS));

        CefQueryCallback second = mock(CefQueryCallback.class);
        router.runFileDialog(LOAD, second, dialogsShown::incrementAndGet);
        verify(second).failure(409, "A file dialog is already open");

        closeDialog.countDown();
        SwingUtilities.invokeAndWait(() -> { });
        assertEquals(1, dialogsShown.get());
        verify(first, never()).failure(anyInt(), anyString());

        // Once the dialog is closed, the next request opens one again
        CefQueryCallback third = mock(CefQueryCallback.class);
        router.runFileDialog(LOAD, third, dialogsShown::incrementAndGet);
        SwingUtilities.invokeAndWait(() -> { });
        assertEquals(2, dialogsShown.get());
        verify(third, never()).failure(anyInt(), anyString());
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    public void commandsAreRoutedByTheirTypeNotByTheirText() {
        // A folder named after another command must not change what the command is
        String load = "{\"type\":\"LOAD_STATE\",\"commandId\":\"c1\",\"payload\":{\"filePath\":\"/home/me/SAVE_STATE/a.gsynth\"}}";

        assertEquals("LOAD_STATE", GensynthMessageRouter.parse(load).path("type").asText());
        assertEquals("/home/me/SAVE_STATE/a.gsynth",
            GensynthMessageRouter.parse(load).path("payload").path("filePath").asText());
        assertEquals("", GensynthMessageRouter.parse("{ not json").path("type").asText(""));
        assertEquals("", GensynthMessageRouter.parse("").path("type").asText(""));
    }

    @Test
    public void everyCommandGoesThroughTheSameDesktopSocket() {
        // The Core keeps pushing messages to the socket of the window, so it must not change
        GensynthMessageRouter router = new GensynthMessageRouter(null);
        UiBridgeWebSocketServer server = mock(UiBridgeWebSocketServer.class);
        CefBrowser browser = mock(CefBrowser.class);
        CefQueryCallback first = mock(CefQueryCallback.class);
        CefQueryCallback second = mock(CefQueryCallback.class);

        router.dispatch(server, "first", first, browser);
        router.dispatch(server, "second", second, browser);

        ArgumentCaptor<WebSocket> sockets = ArgumentCaptor.forClass(WebSocket.class);
        verify(server, times(2)).handleDesktopCommand(anyString(), sockets.capture());
        assertSame(sockets.getAllValues().get(0), sockets.getAllValues().get(1));

        // The answer goes to the query being answered now, not to the previous one
        sockets.getValue().send("{\"type\":\"OK\"}");
        verify(second).success("{\"type\":\"OK\"}");
        verify(first, never()).success(anyString());
    }

    @Test
    public void aRecordingChosenInLoadIsOpenedWithTheSameCommandId() {
        // The UI waits for the answer of its LOAD_STATE: OPEN_RECORDING keeps that command id
        com.fasterxml.jackson.databind.JsonNode command = GensynthMessageRouter.parse(
            GensynthMessageRouter.openRecordingCommand("cmd_9", "C:\\runs\\a \"b\".gsrec"));

        assertEquals("OPEN_RECORDING", command.path("type").asText());
        assertEquals("cmd_9", command.path("commandId").asText());
        assertEquals("1.0.0", command.path("protocolVersion").asText());
        assertEquals("C:\\runs\\a \"b\".gsrec", command.path("payload").path("filePath").asText());
    }
}
