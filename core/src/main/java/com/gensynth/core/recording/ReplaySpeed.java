package com.gensynth.core.recording;

/**
 * How fast a replay sends: at the original pace (times a factor, or as fast as possible) or at a
 * fixed number of messages per second.
 *
 * @param factor    original pace times this factor; null = as fast as possible (Max). Only with
 *                  {@link #rate} null
 * @param rate      messages per second, or null for the original pace
 */
public record ReplaySpeed(Double factor, Double rate) {

    // Checks the speed: a positive factor or rate, never both
    public ReplaySpeed {
        if (factor != null && rate != null) {
            throw new IllegalArgumentException("Choose the original pace or a fixed rate, not both");
        }
        if (factor != null && !(factor > 0 && Double.isFinite(factor))) {
            throw new IllegalArgumentException("The speed factor must be greater than 0");
        }
        if (rate != null && !(rate > 0 && Double.isFinite(rate))) {
            throw new IllegalArgumentException("The rate must be greater than 0 messages per second");
        }
    }

    /**
     * @param factor times the original pace, or null for Max
     * @return the original pace times the factor
     */
    public static ReplaySpeed pace(Double factor) {
        return new ReplaySpeed(factor, null);
    }

    /**
     * @return as fast as possible
     */
    public static ReplaySpeed max() {
        return new ReplaySpeed(null, null);
    }

    /**
     * @param perSecond messages per second
     * @return a fixed rate
     */
    public static ReplaySpeed fixedRate(double perSecond) {
        return new ReplaySpeed(null, perSecond);
    }

    /**
     * @return true when messages are sent without waiting
     */
    public boolean isMax() {
        return factor == null && rate == null;
    }
}
