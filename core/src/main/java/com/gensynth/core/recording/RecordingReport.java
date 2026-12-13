package com.gensynth.core.recording;

import com.fasterxml.jackson.databind.JsonNode;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a recording holds, for the command line: its totals, its flows and its outputs with their
 * settings (passwords are never saved, so they are null).
 *
 * @param file       the {@code .gsrec} file
 * @param project    the project it was recorded from, or null
 * @param messages   messages in the file
 * @param sent       messages the output accepted
 * @param failed     messages the output refused
 * @param dropped    messages lost on purpose
 * @param recorded   results that were recorded ({@code sent}, {@code failed}, {@code dropped})
 * @param durationMs time from the first message to the last
 * @param complete   whether the file was closed properly
 * @param flows      the flows, in the order of the recording
 * @param outputs    the outputs, in the order of the recording
 */
public record RecordingReport(Path file, String project, long messages, long sent, long failed, long dropped,
                              List<String> recorded, long durationMs, boolean complete, List<Flow> flows,
                              List<Output> outputs) {

    /**
     * @param id       flow id
     * @param name     flow name
     * @param group    name of its group, or null
     * @param outputId the output its messages went to
     * @param messages messages it has in the recording
     */
    public record Flow(String id, String name, String group, String outputId, int messages) {
    }

    /**
     * @param id           output id
     * @param name         output name
     * @param technology   connector id ({@code file}, {@code rabbitmq}…)
     * @param settings     its settings, in the recorded order (passwords are null)
     * @param secretFields the settings that were not saved and are asked for on replay
     */
    public record Output(String id, String name, String technology, Map<String, Object> settings,
                         List<String> secretFields) {

        // Keeps the settings in their order, null values included, and read-only
        public Output {
            settings = Collections.unmodifiableMap(new LinkedHashMap<>(settings));
            secretFields = List.copyOf(secretFields);
        }
    }

    // Copies the lists so the report cannot change afterwards
    public RecordingReport {
        recorded = List.copyOf(recorded);
        flows = List.copyOf(flows);
        outputs = List.copyOf(outputs);
    }

    /**
     * @param index an opened recording
     * @return what it holds
     */
    public static RecordingReport of(RecordingIndex index) {
        JsonNode header = index.header();
        Map<String, String> groups = new LinkedHashMap<>();
        header.path("groups").forEach(group ->
            groups.put(group.path("id").asText(), group.path("name").asText(group.path("id").asText())));
        Map<String, Integer> counts = index.flowCounts();
        List<Flow> flows = new ArrayList<>();
        header.path("flows").forEach(flow -> {
            String id = flow.path("id").asText();
            flows.add(new Flow(id, flow.path("name").asText(id), groups.get(flow.path("groupId").asText()),
                flow.path("outputId").asText(null), counts.getOrDefault(id, 0)));
        });
        List<Output> outputs = new ArrayList<>();
        header.path("outputs").forEach(output -> {
            String id = output.path("id").asText();
            Map<String, Object> settings = new LinkedHashMap<>();
            output.path("connectorConfig").properties().forEach(field ->
                settings.put(field.getKey(), plain(field.getValue())));
            List<String> secrets = new ArrayList<>();
            output.path("secretFields").forEach(secret -> secrets.add(secret.asText()));
            outputs.add(new Output(id, output.path("name").asText(id), output.path("technology").asText("file"),
                settings, secrets));
        });
        List<String> recorded = new ArrayList<>();
        header.path("results").forEach(result -> recorded.add(result.asText()));
        long first = index.size() == 0 ? 0 : index.time(0);
        long last = index.size() == 0 ? 0 : index.time(index.size() - 1);
        String project = header.path("project").asText(null);
        return new RecordingReport(index.file(), project, index.size(), index.count(RecordedResult.SENT),
            index.count(RecordedResult.FAILED), index.count(RecordedResult.DROPPED), recorded,
            Math.max(0, last - first), index.footer() != null, flows, outputs);
    }

    // A recorded setting as a plain Java value: text, number, boolean or null
    private static Object plain(JsonNode value) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (value.isNumber()) {
            return value.numberValue();
        }
        if (value.isBoolean()) {
            return value.booleanValue();
        }
        return value.isValueNode() ? value.asText() : value.toString();
    }
}
