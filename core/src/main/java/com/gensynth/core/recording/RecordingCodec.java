package com.gensynth.core.recording;

import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Turns recorded messages into lines of a {@code .gsrec} file and back.
 */
public final class RecordingCodec {

    /** Longest text accepted in one line (the same limit as the Bridge). */
    private static final int MAX_STRING_LENGTH = 100 * 1024 * 1024;

    private static final TypeReference<LinkedHashMap<String, Object>> VALUES = new TypeReference<>() { };

    private final ObjectMapper mapper;

    /**
     * Creates a codec with its own JSON mapper.
     */
    public RecordingCodec() {
        mapper = new ObjectMapper();
        mapper.getFactory().setStreamReadConstraints(
            StreamReadConstraints.builder().maxStringLength(MAX_STRING_LENGTH).build());
    }

    /**
     * @return the JSON mapper of the codec
     */
    public ObjectMapper mapper() {
        return mapper;
    }

    /**
     * @param message a message
     * @return its line, without the line break
     * @throws IOException if a value cannot be written as JSON
     */
    public byte[] encode(RecordedMessage message) throws IOException {
        ObjectNode line = mapper.createObjectNode();
        line.put("n", message.n());
        line.put("t", message.time());
        line.put("tick", message.tick());
        line.put("g", message.groupId());
        line.put("f", message.flowId());
        line.put("o", message.outputId());
        line.put("r", message.result().code());
        if (message.error() != null) {
            line.put("e", message.error());
        }
        line.put("m", message.text());
        line.set("v", mapper.valueToTree(message.values()));
        return mapper.writeValueAsBytes(line);
    }

    /**
     * @param node an object to write as one line (header or footer)
     * @return its line, without the line break
     * @throws IOException if it cannot be written
     */
    public byte[] encode(JsonNode node) throws IOException {
        return mapper.writeValueAsBytes(node);
    }

    /**
     * @param line a line of the file, without the line break
     * @return the parsed object
     * @throws IOException if the line is not valid JSON
     */
    public JsonNode parse(byte[] line) throws IOException {
        return mapper.readTree(line);
    }

    /**
     * @param node a parsed message line
     * @return true if it is the footer line
     */
    public static boolean isFooter(JsonNode node) {
        return node.path("end").asBoolean(false);
    }

    /**
     * @param node a parsed message line
     * @return the message
     * @throws IllegalArgumentException if the line is not a message
     */
    public RecordedMessage decode(JsonNode node) {
        if (!node.isObject() || !node.path("n").canConvertToLong() || !node.path("r").isTextual()) {
            throw new IllegalArgumentException("Invalid GenSynth recording: a message line has no 'n' or 'r'");
        }
        JsonNode values = node.path("v");
        Map<String, Object> map = values.isObject() ? mapper.convertValue(values, VALUES) : Map.of();
        return new RecordedMessage(node.path("n").asLong(), node.path("t").asLong(), node.path("tick").asLong(),
            text(node, "g"), text(node, "f"), text(node, "o"), RecordedResult.fromCode(node.path("r").asText()),
            text(node, "e"), text(node, "m"), map);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
