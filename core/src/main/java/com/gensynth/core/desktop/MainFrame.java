package com.gensynth.core.desktop;

import com.gensynth.core.desktop.bridge.GensynthMessageRouter;
import org.cef.CefApp;
import org.cef.CefClient;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.browser.CefMessageRouter;
import org.cef.handler.CefLoadHandlerAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/**
 * Main window of the Gen-Synth Desktop application.
 * Hosts the Chromium browser component.
 */
public class MainFrame extends JFrame {
    private static final Logger logger = LoggerFactory.getLogger(MainFrame.class);
    private static final AtomicReference<MainFrame> activeFrame = new AtomicReference<>();
    private static volatile boolean restarting = false;
    /**
     * Asked when the user closes the window: true when the UI was asked to confirm (it closes the
     * window itself with {@link #closeWindow()}), false to close at once. Null closes at once.
     */
    private static final AtomicReference<BooleanSupplier> closeRequestHandler = new AtomicReference<>();
    /** Told each time the interface finishes loading in the window; null when nobody listens. */
    private static final AtomicReference<Runnable> pageLoadedHandler = new AtomicReference<>();

    /**
     * Sets who decides whether the window closes at once or after the UI confirms it (for example
     * because the project has unsaved changes).
     *
     * @param handler returns true when the UI was asked and will close the window itself
     */
    public static void setCloseRequestHandler(BooleanSupplier handler) {
        closeRequestHandler.set(handler);
    }

    /**
     * Sets who is told each time the interface finishes loading in the window, the sign that the
     * embedded browser works.
     *
     * @param handler called from the browser's thread after each load of the interface
     */
    public static void setPageLoadedHandler(Runnable handler) {
        pageLoadedHandler.set(handler);
    }

    /**
     * Closes the open window and ends the application (unless it is restarting), on the Swing
     * thread. Called once the UI confirmed the close.
     */
    public static void closeWindow() {
        SwingUtilities.invokeLater(() -> {
            MainFrame frame = activeFrame.get();
            if (frame != null) {
                frame.closeNow();
            }
        });
    }

    public static void setRestarting(boolean value) {
        restarting = value;
    }

    public static boolean isRestarting() {
        return restarting;
    }

    /**
     * Brings the open window to the front, restoring it if it was minimized: used when a project
     * is opened in it from outside (the command line, a double click on a project file). Some
     * Linux window managers ignore a plain {@code toFront}, so the window is briefly kept on top.
     */
    public static void bringToFront() {
        MainFrame frame = activeFrame.get();
        if (frame == null) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            frame.setExtendedState(frame.getExtendedState() & ~java.awt.Frame.ICONIFIED);
            frame.setVisible(true);
            frame.setAlwaysOnTop(true);
            frame.toFront();
            frame.requestFocus();
            frame.setAlwaysOnTop(false);
        });
    }

    /**
     * Closes the browser and disposes the frame that is currently open, if any.
     */
    public static void closeActiveFrame() {
        MainFrame frame = activeFrame.getAndSet(null);
        if (frame != null) {
            try {
                if (frame.browser != null) {
                    frame.browser.close(true);
                }
                frame.dispose();
            } catch (Exception ignored) {
                // Best effort: the window is going away anyway (shutdown or restart)
            }
        }
    }
    
    // Native browser objects: a window is never serialized, so they are not either
    private final transient CefClient client;
    private final transient CefBrowser browser;
    private final Component browserUI;
    private final transient CefMessageRouter messageRouter;

    public MainFrame(String title, String initialUrl, CefApp cefApp) {
        super(title);
        activeFrame.set(this);

        logger.info("Creating MainFrame for URL: {}", initialUrl);

        // 1. Create a client instance to handle browser events
        this.client = cefApp.createClient();

        // 2. Configure the Message Router (The Bridge)
        CefMessageRouter.CefMessageRouterConfig config = new CefMessageRouter.CefMessageRouterConfig();
        // These keys must match what we inject in JavaScript
        config.jsQueryFunction = "cefQuery";
        config.jsCancelFunction = "cefQueryCancel";
        this.messageRouter = CefMessageRouter.create(config);
        this.messageRouter.addHandler(new GensynthMessageRouter(this), true);
        this.client.addMessageRouter(this.messageRouter);
        
        // Add native dialog handler for <input type="file"> to work cross-platform
        this.client.addDialogHandler(new NativeDialogHandler(this));
        
        // Log all browser console and JavaScript messages to Java SLF4J logger
        this.client.addDisplayHandler(new org.cef.handler.CefDisplayHandlerAdapter() {
            @Override
            public boolean onConsoleMessage(CefBrowser browser, org.cef.CefSettings.LogSeverity level, String message, String source, int line) {
                logger.info("[BROWSER CONSOLE] [{}] {} [source: {}, line: {}]", level, message, source, line);
                return false;
            }
        });

        // 3. Inject the javaBridge object into the UI
        setupBridgeInjection();

        // 4. Create the browser instance (Windowed Rendering)
        this.browser = client.createBrowser(initialUrl, false, false);
        this.browserUI = browser.getUIComponent();
        
        // Fix for drag and drop: Attach native AWT DropTarget so files can be dropped from OS
        new java.awt.dnd.DropTarget(this.browserUI, new NativeDropHandler());

        // 3. Configure the Window layout
        configureLayout();

        // 4. Handle Window events
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                // The UI may have unsaved changes: it asks the user and closes the window itself
                BooleanSupplier handler = closeRequestHandler.get();
                if (handler != null && handler.getAsBoolean()) {
                    logger.info("Close requested: waiting for the UI to confirm");
                    return;
                }
                closeNow();
            }
        });
    }

    /** Closes the browser and the window, and ends the application unless it is restarting. */
    private void closeNow() {
        logger.info("Closing MainFrame...");
        activeFrame.compareAndSet(this, null);
        if (browser != null) {
            try {
                browser.close(true);
            } catch (Exception ex) {
                logger.warn("Error closing CEF browser: {}", ex.getMessage());
            }
        }
        dispose();
        if (!restarting) {
            System.exit(0);
        }
    }

    private void setupBridgeInjection() {
        this.client.addLoadHandler(new CefLoadHandlerAdapter() {
            @Override
            public void onLoadStart(CefBrowser browser, CefFrame frame, org.cef.network.CefRequest.TransitionType transitionType) {
                if (frame.isMain()) {
                    logger.info("[BRIDGE] Injecting javaBridge object into UI...");
                    // This script creates the window.javaBridge object expected by React
                    String script = 
                        "window.javaBridge = {" +
                        "  sendToCore: function(msg) { " +
                        "    window.cefQuery({ request: msg, onSuccess: function(r){}, onFailure: function(e,m){} }); " +
                        "  }," +
                        "  postMessage: function(msg) {" +
                        "    return new Promise((resolve, reject) => {" +
                        "      window.cefQuery({" +
                        "        request: msg," +
                        "        onSuccess: function(response) {" +
                        "          try { resolve(JSON.parse(response)); } catch(e) { resolve(response); }" +
                        "        }," +
                        "        onFailure: function(code, msg) {" +
                        "          reject(new Error(msg));" +
                        "        }" +
                        "      });" +
                        "    });" +
                        "  }," +
                        "  registerCallback: function(name, cb) { " +
                        "    if(!window._gensynthCallbacks) window._gensynthCallbacks = {}; " +
                        "    window._gensynthCallbacks[name] = cb; " +
                        "  }" +
                        "};" +
                        "window.onGensynthMessage = function(msg) { " +
                        "  if(window._gensynthCallbacks && window._gensynthCallbacks['onCoreMessage']) { " +
                        "    window._gensynthCallbacks['onCoreMessage'](msg); " +
                        "  } " +
                        "};";
                    browser.executeJavaScript(script, frame.getURL(), 0);
                }
            }

            @Override
            public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
                Runnable handler = pageLoadedHandler.get();
                if (frame.isMain() && handler != null) {
                    handler.run();
                }
            }
        });
    }

    private void configureLayout() {
        setLayout(new BorderLayout());
        
        // Add the browser component to the center of the frame
        add(browserUI, BorderLayout.CENTER);

        // Window Icon
        try {
            java.net.URL iconURL = getClass().getResource("/img/logo_azul.png");
            if (iconURL != null) {
                setIconImage(new ImageIcon(iconURL).getImage());
            }
        } catch (Exception e) {
            logger.warn("Could not load window icon: {}", e.getMessage());
        }

        // Window properties
        setSize(1280, 800);
        setMinimumSize(new Dimension(800, 600));
        setLocationRelativeTo(null);
        
        // In Phase 4, we will add a custom icon and title bar styling
        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
    }

    public void showWindow() {
        SwingUtilities.invokeLater(() -> {
            setVisible(true);
            logger.info("Gen-Synth Main Window is now visible.");
        });
    }
}
