package com.gensynth.core.connectors.runtime;

import com.gensynth.plugin.api.ConnectorSession;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The connector sessions of the shared outputs: one session per output, opened when the first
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
     * @param outputId the shared output
     * @param opener   opens the session when there is none
     * @return a handle for one flow; close it when the flow stops
     * @throws Exception if the session cannot be opened
     */
    public synchronized ConnectorSession acquire(String outputId, Opener opener) throws Exception {
        Entry entry = open.get(outputId);
        if (entry == null) {
            entry = new Entry(opener.open());
            open.put(outputId, entry);
        }
        entry.users++;
        return new Handle(outputId, entry);
    }

    /**
     * @param outputId a shared output
     * @return the open session of the output, empty when no running flow uses it
     */
    public synchronized Optional<ConnectorSession> session(String outputId) {
        Entry entry = open.get(outputId);
        return entry == null ? Optional.empty() : Optional.of(entry.session);
    }

    /**
     * @param outputId a shared output
     * @return how many flows use its open session (0 when it is closed)
     */
    public synchronized int users(String outputId) {
        Entry entry = open.get(outputId);
        return entry == null ? 0 : entry.users;
    }

    /** Releases one flow; the last one closes the session. */
    private void release(String outputId, Entry entry) throws Exception {
        synchronized (this) {
            entry.users--;
            if (entry.users > 0 || open.get(outputId) != entry) {
                return;
            }
            open.remove(outputId);
        }
        entry.session.close();
    }

    /**
     * The session of one flow on a shared output. Unwraps to the shared session for the live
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
            synchronized (entry) {
                entry.session.send(payload, headers);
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
            release(outputId, entry);
        }
    }
}
