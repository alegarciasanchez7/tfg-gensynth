package com.gensynth.core.recording;

import java.util.Locale;

/**
 * What happened to a recorded message, with its one-letter code in the file and its name on the Bridge.
 */
public enum RecordedResult {
    /** Accepted by the connector. */
    SENT("S"),
    /** Could not be generated or published. */
    FAILED("F"),
    /** Generated but lost on purpose by the flow's event loss. */
    DROPPED("D");

    private final String code;

    RecordedResult(String code) {
        this.code = code;
    }

    /**
     * @return the letter written in the {@code r} field of a message line
     */
    public String code() {
        return code;
    }

    /**
     * @return the lower-case name used on the Bridge and in the header ({@code sent}, {@code failed}, {@code dropped})
     */
    public String wireValue() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * @param code letter of a message line
     * @return the result
     * @throws IllegalArgumentException if the letter is unknown
     */
    public static RecordedResult fromCode(String code) {
        for (RecordedResult result : values()) {
            if (result.code.equals(code)) {
                return result;
            }
        }
        throw new IllegalArgumentException("Unknown message result: " + code);
    }

    /**
     * @param value {@code sent}, {@code failed} or {@code dropped} (case-insensitive)
     * @return the result
     * @throws IllegalArgumentException if the value is unknown
     */
    public static RecordedResult fromWire(String value) {
        for (RecordedResult result : values()) {
            if (result.wireValue().equalsIgnoreCase(value == null ? "" : value.strip())) {
                return result;
            }
        }
        throw new IllegalArgumentException("Unknown message result '" + value + "': use sent, failed or dropped");
    }
}
