package com.gensynth.core.cli;

import com.gensynth.core.connectors.runtime.ConnectorDescriptor;
import com.gensynth.core.recording.RecordedResult;
import com.gensynth.core.recording.RecordingReport;
import org.jline.utils.AttributedString;
import org.jline.utils.AttributedStyle;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The summary that {@code see <file.gsrec>} prints: the totals of a recording, its flows (the
 * names {@code replay --flows} takes) and its outputs with their settings (those that
 * {@code replay --set} changes), as an ASCII tree like the one of a project.
 */
final class RecordingSummaryLines {

    private static final String BRANCH = "+-- ";
    private static final String LAST = "`-- ";

    private RecordingSummaryLines() {
    }

    /**
     * @param report     what the recording holds
     * @param connectors the installed connectors, for the settings of an output not recorded
     * @return the lines of the summary, from top to bottom
     */
    static List<AttributedString> lines(RecordingReport report, List<ConnectorDescriptor> connectors) {
        List<AttributedString> lines = new ArrayList<>();
        String title = String.valueOf(report.file().getFileName())
            + (report.project() == null ? "" : " (recorded from " + report.project() + ")");
        lines.add(new AttributedString(title, AttributedStyle.BOLD));
        lines.add(plain(BRANCH + report.messages() + " messages over " + CliFormat.duration(report.durationMs())
            + ": " + result(report, RecordedResult.SENT, report.sent()) + ", "
            + result(report, RecordedResult.FAILED, report.failed()) + ", "
            + result(report, RecordedResult.DROPPED, report.dropped())));
        lines.add(plain(BRANCH + "Flows"));
        Map<String, String> outputNames = report.outputs().stream()
            .collect(Collectors.toMap(RecordingReport.Output::id, RecordingReport.Output::name, (a, b) -> a));
        for (int i = 0; i < report.flows().size(); i++) {
            RecordingReport.Flow flow = report.flows().get(i);
            String prefix = "|   " + (i == report.flows().size() - 1 ? LAST : BRANCH);
            lines.add(plain(prefix + '"' + flow.name() + '"' + (flow.group() == null ? "" : " (" + flow.group() + ")")
                + " -> output \"" + outputNames.getOrDefault(flow.outputId(), String.valueOf(flow.outputId()))
                + "\", " + flow.messages() + " messages"));
        }
        lines.add(plain(LAST + "Outputs"));
        for (int i = 0; i < report.outputs().size(); i++) {
            RecordingReport.Output output = report.outputs().get(i);
            String prefix = "    " + (i == report.outputs().size() - 1 ? LAST : BRANCH);
            List<String> settings = new ArrayList<>();
            output.settings().forEach((field, value) -> settings.add(field + "="
                + (output.secretFields().contains(field) ? "(not saved: asked on replay)" : value)));
            List<String> others = ReplayArgs.fields(output, connectors).keySet().stream()
                .filter(field -> !output.settings().containsKey(field)).toList();
            lines.add(plain(prefix + '"' + output.name() + "\" (" + output.technology() + ")"
                + (settings.isEmpty() ? "" : ": " + String.join(", ", settings))
                + (others.isEmpty() ? "" : (settings.isEmpty() ? ": " : "; ") + "not set: " + String.join(", ", others))));
        }
        if (!report.complete()) {
            lines.add(plain("The file was not closed properly: it is read up to its last complete message."));
        }
        return lines;
    }

    private static String result(RecordingReport report, RecordedResult result, long count) {
        return report.recorded().contains(result.wireValue()) ? count + " " + result.wireValue()
            : result.wireValue() + " not recorded";
    }

    private static AttributedString plain(String text) {
        return new AttributedString(text);
    }
}
