package com.gensynth.core.recording;

import java.util.concurrent.TimeUnit;

/**
 * The time of a replay, replaced in tests so the pace can be checked without waiting.
 */
public interface ReplayClock {

    /** The system clock. */
    ReplayClock SYSTEM = new ReplayClock() {
        @Override
        public long nanoTime() {
            return System.nanoTime();
        }

        @Override
        public void sleepNanos(long nanos) throws InterruptedException {
            TimeUnit.NANOSECONDS.sleep(nanos);
        }
    };

    /**
     * @return a monotonic time, in nanoseconds
     */
    long nanoTime();

    /**
     * Waits.
     *
     * @param nanos how long
     * @throws InterruptedException if the thread is interrupted
     */
    void sleepNanos(long nanos) throws InterruptedException;
}
