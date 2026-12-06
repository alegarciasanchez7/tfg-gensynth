package com.gensynth.core.recording;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.zip.GZIPOutputStream;

/**
 * Writes one {@code .gsrec} file while a simulation runs.
 *
 * Messages are queued by the sending threads and written by a thread of its own, so a slow disk
 * does not slow each send. The queue is bounded: when it is full the senders wait (a recording
 * must be complete). The gzip stream is flushed every second, so a file left without footer by
 * an abrupt exit is readable up to then. A write error stops the recording (later messages are
 * ignored), tells the failure listener and leaves the simulation running.
 */
public final class RecordingWriter implements AutoCloseable {

    private static final Logger logger = LoggerFactory.getLogger(RecordingWriter.class);

    /** Messages that can wait to be written before the senders wait. */
    static final int QUEUE_CAPACITY = 10_000;

    private static final long FLUSH_INTERVAL_MS = 1000;
    private static final int BUFFER_SIZE = 64 * 1024;
    private static final Object END = new Object();

    private final Path file;
    private final RecordingCodec codec;
    private final OutputStream out;
    private final BlockingQueue<Object> queue = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
    private final Consumer<IOException> onFailure;
    private final Thread thread;
    private final long[] counts = new long[RecordedResult.values().length];

    private volatile IOException failure;
    private volatile long written;
    private boolean closed;

    private RecordingWriter(Path file, RecordingCodec codec, OutputStream out, Consumer<IOException> onFailure) {
        this.file = file;
        this.codec = codec;
        this.out = out;
        this.onFailure = onFailure;
        this.thread = new Thread(this::run, "gensynth-recording-writer");
        this.thread.setDaemon(true);
    }

    /**
     * Creates the file, writes its header and starts the writing thread.
     *
     * @param file      the new file (it must not exist)
     * @param header    the header line ({@link RecordingFormat})
     * @param codec     the line codec
     * @param onFailure told once when a write fails (from the writing thread)
     * @return the open writer
     * @throws IOException if the file cannot be created or the header written
     */
    public static RecordingWriter create(Path file, ObjectNode header, RecordingCodec codec,
                                         Consumer<IOException> onFailure) throws IOException {
        Path folder = file.toAbsolutePath().getParent();
        if (folder != null) {
            Files.createDirectories(folder);
        }
        OutputStream raw = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        OutputStream gzip;
        try {
            gzip = new GZIPOutputStream(new BufferedOutputStream(raw, BUFFER_SIZE), BUFFER_SIZE, true);
            gzip.write(codec.encode(header));
            gzip.write('\n');
            gzip.flush();
        } catch (IOException ex) {
            raw.close();
            throw ex;
        }
        RecordingWriter writer = new RecordingWriter(file, codec, gzip, onFailure);
        writer.thread.start();
        return writer;
    }

    /**
     * @return the file being written
     */
    public Path file() {
        return file;
    }

    /**
     * @return how many messages have been written so far
     */
    public long written() {
        return written;
    }

    /**
     * @return the write error that stopped the recording, or null
     */
    public IOException failure() {
        return failure;
    }

    /**
     * Queues a message; waits while the queue is full. Ignored after a write error or once closed.
     *
     * @param message the message, with its final order
     */
    public void append(RecordedMessage message) {
        if (failure != null || closed) {
            return;
        }
        try {
            queue.put(message);
        } catch (InterruptedException ex) {
            // The sending thread is stopping: keep its interrupt, the message is not recorded
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Writes the queued messages and the footer, and closes the file.
     *
     * @param endedAt when the simulation stopped, in epoch milliseconds
     * @return the totals of the file
     * @throws IOException if the recording failed or the file cannot be closed
     */
    public synchronized RecordingSummary finish(long endedAt) throws IOException {
        if (closed) {
            throw new IllegalStateException("Recording already closed");
        }
        closed = true;
        boolean interrupted = false;
        while (true) {
            try {
                queue.put(END);
                thread.join();
                break;
            } catch (InterruptedException ex) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        try {
            if (failure == null) {
                ObjectNode footer = codec.mapper().createObjectNode();
                footer.put("end", true);
                footer.put("endedAt", endedAt);
                footer.put("messages", written);
                for (RecordedResult result : RecordedResult.values()) {
                    footer.put(result.wireValue(), counts[result.ordinal()]);
                }
                out.write(codec.encode(footer));
                out.write('\n');
            }
        } finally {
            out.close();
        }
        if (failure != null) {
            throw failure;
        }
        return new RecordingSummary(file, written, counts[RecordedResult.SENT.ordinal()],
            counts[RecordedResult.FAILED.ordinal()], counts[RecordedResult.DROPPED.ordinal()], Files.size(file));
    }

    /**
     * Closes the file without caring about errors (shutdown path).
     */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        try {
            finish(System.currentTimeMillis());
        } catch (IOException ex) {
            logger.warn("Recording {} closed with an error: {}", file, ex.getMessage());
        }
    }

    private void run() {
        long lastFlush = System.currentTimeMillis();
        while (true) {
            Object next;
            try {
                next = queue.poll(FLUSH_INTERVAL_MS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            }
            if (next == END) {
                flushQuietly();
                return;
            }
            if (next instanceof RecordedMessage message && failure == null) {
                write(message);
            }
            long now = System.currentTimeMillis();
            if (failure == null && now - lastFlush >= FLUSH_INTERVAL_MS) {
                lastFlush = now;
                flushQuietly();
            }
        }
    }

    private void write(RecordedMessage message) {
        try {
            out.write(codec.encode(message));
            out.write('\n');
            counts[message.result().ordinal()]++;
            written++;
        } catch (IOException ex) {
            fail(ex);
        } catch (RuntimeException ex) {
            // A value Jackson cannot write: unexpected, so the recording stops instead of skipping it
            fail(new IOException("Message " + message.n() + " cannot be written: " + ex.getMessage(), ex));
        }
    }

    private void flushQuietly() {
        if (failure != null) {
            return;
        }
        try {
            out.flush();
        } catch (IOException ex) {
            fail(ex);
        }
    }

    private void fail(IOException ex) {
        failure = ex;
        // Senders blocked on a full queue go on: the thread keeps taking (and dropping) until END
        logger.error("Recording {} stopped: {}", file, ex.getMessage());
        if (onFailure != null) {
            onFailure.accept(ex);
        }
    }
}
