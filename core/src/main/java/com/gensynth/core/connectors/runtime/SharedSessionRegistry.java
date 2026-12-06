package com.gensynth.core.connectors.runtime;

import com.gensynth.plugin.api.ConnectorSession;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The connector sessions of the outputs: one session per output, opened when the first
 * flow that uses it starts and closed when the last one stops, whatever their groups.
 *
 * Each flow gets its own handle ({@link #acquire}); closing the handle releases the flow, and the
 * session closes with the last handle. Sends through the handles are serialized, so any connector
 * works, also a plugin whose session is not meant to be used by several threads at once.
 */
public final class SharedSessionRegistry {

    /** Opens the session of an output. */
    @FunctionalInterface
    public interface Opener {
        /**
         * @return a new connector session for the output
         * @throws Exception if the connector cannot open it
         */
        // Any exception on purpose: it passes on what the plugin throws when it connects
        @SuppressWarnings("java:S112")
        ConnectorSession open() throws Exception;
    }

    private static final class Entry {
        private final ConnectorSession session;
        private int users;

        private Entry(ConnectorSession session) {
            this.session = session;
        }
    }

    private final Map<String, Entry> open = new HashMap<>();

    /**
     * Joins the session of an output, opening it if no flow uses it yet.
     *
     * @param outputId the output
     * @param opener   opens the session when there is none
     * @return a handle for one flow; close it when the flow stops
     * @throws Exception if the session cannot be opened
     */
    public synchronized ConnectorSession acquire(String outputId, Opener opener) throws Exception {
        if (!open.containsKey(outputId)) {
            open.put(outputId, new Entry(opener.open()));
        }
        Entry entry = open.get(outputId);
        entry.users++;
        return new Handle(outputId, entry);
    }

    /**
     * @param outputId an output
     * @return the open session of the output, empty when no running flow uses it
     */
    public synchronized Optional<ConnectorSession> session(String outputId) {
        Entry entry = open.get(outputId);
        return entry == null ? Optional.empty() : Optional.of(entry.session);
    }

    /**
     * @param outputId an output
     * @return how many flows use its open session (0 when it is closed)
     */
    public synchronized int users(String outputId) {
        Entry entry = open.get(outputId);
        return entry == null ? 0 : entry.users;
    }

    /**
     * The session of one flow on an output. Unwraps to the shared session for the live
     * monitor ({@link #shared()}).
     */
    public final class Handle implements ConnectorSession {
        private final String outputId;
        private final Entry entry;
        private boolean closed;

        private Handle(String outputId, Entry entry) {
            this.outputId = outputId;
            this.entry = entry;
        }

        /**
         * @return the session shared by every flow of the output
         */
        public ConnectorSession shared() {
            return entry.session;
        }

        @Override
        public void send(byte[] payload, Map<String, String> headers) throws Exception {
            send(payload, headers, null);
        }

        /**
         * Sends a message and, once the session accepted it, runs {@code afterSend} while still
         * holding the output's lock: what it records happens in the order the output received
         * the messages of every flow.
         *
         * @param payload   the message
         * @param headers   its headers
         * @param afterSend run after a successful send, or null
         * @throws Exception if the session cannot send it
         */
        public void send(byte[] payload, Map<String, String> headers, Runnable afterSend) throws Exception {
            synchronized (entry) {
                entry.session.send(payload, headers);
                if (afterSend != null) {
                    afterSend.run();
                }
            }
        }

        @Override
        public boolean isHealthy() {
            return entry.session.isHealthy();
        }

        @Override
        public void close() throws Exception {
            synchronized (this) {
                if (closed) {
                    return;
                }
                closed = true;
            }
            release();
        }

        /** Releases this flow; the last one closes the session. */
        private void release() throws Exception {
            synchronized (SharedSessionRegistry.this) {
                entry.users--;
                if (entry.users > 0 || open.get(outputId) != entry) {
                    return;
                }
                open.remove(outputId);
            }
            entry.session.close();
        }
    }
}
