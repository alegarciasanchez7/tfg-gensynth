package com.gensynth.core.cli;

import com.gensynth.core.connectors.runtime.ConnectorDescriptor;
import com.gensynth.core.recording.RecordedResult;
import com.gensynth.core.recording.RecordingReport;
import com.gensynth.core.recording.ReplayRequest;
import com.gensynth.core.recording.ReplaySpeed;

import com.gensynth.plugin.api.ConnectorField;
import com.gensynth.plugin.api.FieldType;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The arguments of {@code replay <file.gsrec>}, the same choices as RERUN in the app: the speed
 * ({@code --speed} times the original pace or {@code max}, or {@code --rate} messages per second),
 * the range ({@code --from}, {@code --to}), the passes ({@code --repeat N|forever}), the results
 * to send ({@code --send}; by default {@code sent}, or every result recorded when the sent
 * messages were not), the flows ({@code --flows}, all by
 * default) and the settings of the outputs ({@code --set <output>.<setting>=<value>}).
 *
 * @param file     the recording
 * @param request  what to send and how, with every flow and the recorded settings
 * @param flows    names (or ids) of the flows to send; empty = all
 * @param settings settings of the outputs to change for this replay
 * @param send     true when {@code --send} chose the results; otherwise they follow the recording
 */
record ReplayArgs(Path file, ReplayRequest request, List<String> flows, List<Setting> settings, boolean send) {

    static final String USAGE = "Usage: replay <file.gsrec> [--speed <times>|max | --rate <msg/s>] "
        + "[--from <n>] [--to <n>] [--repeat <n>|forever] [--send sent,failed,dropped] [--flows <names>] "
        + "[--set <output>.<setting>=<value>]";
    private static final String SPEED = "--speed";
    private static final String RATE = "--rate";
    private static final String FROM = "--from";
    private static final String TO = "--to";
    private static final String REPEAT = "--repeat";
    private static final String SEND = "--send";
    private static final String FLOWS = "--flows";
    private static final String SET = "--set";
    /** The options, for completion. */
    static final List<String> OPTIONS = List.of(SPEED, RATE, FROM, TO, REPEAT, SEND, FLOWS, SET);

    /**
     * A setting of an output changed for this replay, as the pencil of an output does in the app.
     *
     * @param output name (or id) of the output
     * @param field  name of the setting
     * @param value  the value typed
     */
    record Setting(String output, String field, String value) {
    }

    // Copies the lists so the arguments cannot change afterwards
    ReplayArgs {
        flows = List.copyOf(flows);
        settings = List.copyOf(settings);
    }

    /**
     * @param args       the words after {@code replay}
     * @param workingDir folder that relative paths start from
     * @param userHome   folder that {@code ~} stands for
     * @return the parsed arguments
     * @throws IllegalArgumentException if they do not follow {@link #USAGE}
     */
    static ReplayArgs parse(List<String> args, Path workingDir, Path userHome) {
        String target = null;
        ReplaySpeed speed = null;
        long from = 1;
        long to = Long.MAX_VALUE;
        Integer passes = 1;
        Set<RecordedResult> results = EnumSet.of(RecordedResult.SENT);
        List<String> flows = new ArrayList<>();
        List<Setting> settings = new ArrayList<>();
        boolean send = false;
        for (int i = 0; i < args.size(); i++) {
            String arg = args.get(i).toLowerCase(Locale.ROOT);
            if (!arg.startsWith("--")) {
                if (target != null) {
                    throw new IllegalArgumentException(USAGE);
                }
                target = args.get(i);
                continue;
            }
            if (i + 1 >= args.size()) {
                throw new IllegalArgumentException("Missing value of " + arg + ". " + USAGE);
            }
            i++;
            String raw = args.get(i);
            String value = raw.toLowerCase(Locale.ROOT);
            switch (arg) {
                case SPEED -> {
                    speed = once(speed, "max".equals(value) ? ReplaySpeed.max() : ReplaySpeed.pace(factor(value)));
                }
                case RATE -> {
                    speed = once(speed, ReplaySpeed.fixedRate(number(value, RATE)));
                }
                case FROM -> {
                    from = order(value, FROM);
                }
                case TO -> {
                    to = order(value, TO);
                }
                case REPEAT -> {
                    passes = "forever".equals(value) ? null : (int) order(value, REPEAT);
                }
                case SEND -> {
                    results = results(value);
                    send = true;
                }
                case FLOWS -> {
                    flows = names(raw);
                }
                case SET -> {
                    settings.add(setting(raw));
                }
                default -> throw new IllegalArgumentException("Unknown option " + arg + ". " + USAGE);
            }
        }
        if (target == null) {
            throw new IllegalArgumentException(USAGE);
        }
        if (to < from) {
            throw new IllegalArgumentException("--to must not be lower than --from. " + USAGE);
        }
        ReplayRequest request = new ReplayRequest(from, to, null, results,
            speed == null ? ReplaySpeed.pace(1.0) : speed, passes, Map.of());
        return new ReplayArgs(CliShell.resolvePath(target, workingDir, userHome), request, flows, settings, send);
    }

    /**
     * The request with the flows and settings given by name turned into those of the recording.
     * A setting may be one the recording holds or any other field of the output's connector,
     * as in the output dialog of the app.
     *
     * @param report     what the recording holds
     * @param connectors the installed connectors, whose fields an output can change
     * @return the request to start the replay with
     * @throws IllegalArgumentException if a flow, an output or a setting is not in the recording,
     *                                  or a value does not suit its setting
     */
    ReplayRequest resolve(RecordingReport report, List<ConnectorDescriptor> connectors) {
        Set<String> flowIds = new LinkedHashSet<>();
        for (String name : flows) {
            List<String> found = report.flows().stream()
                .filter(flow -> flow.name().equalsIgnoreCase(name) || flow.id().equals(name))
                .map(RecordingReport.Flow::id).toList();
            if (found.isEmpty()) {
                throw new IllegalArgumentException("The recording has no flow '" + name + "'. Its flows: "
                    + String.join(", ", report.flows().stream().map(RecordingReport.Flow::name).toList()));
            }
            flowIds.addAll(found);
        }
        Map<String, Map<String, Object>> outputs = new LinkedHashMap<>();
        for (Setting setting : settings) {
            RecordingReport.Output output = output(report, setting.output());
            Map<String, ConnectorField> fields = fields(output, connectors);
            Set<String> known = new LinkedHashSet<>(output.settings().keySet());
            known.addAll(fields.keySet());
            String field = known.stream().filter(key -> key.equalsIgnoreCase(setting.field())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Output '" + output.name() + "' has no setting '"
                    + setting.field() + "'. Its settings: " + String.join(", ", known)));
            ConnectorField definition = fields.get(field);
            if (output.secretFields().contains(field)
                || definition != null && definition.getType() == FieldType.PASSWORD) {
                throw new IllegalArgumentException("The " + field + " of output '" + output.name()
                    + "' is not typed in the command: replay asks for it, without showing it");
            }
            outputs.computeIfAbsent(output.id(), id -> new LinkedHashMap<>())
                .put(field, typed(setting, definition, output.settings().get(field)));
        }
        return new ReplayRequest(request.fromN(), request.toN(), flowIds, results(report), request.speed(),
            request.passes(), outputs);
    }

    /**
     * As RERUN in the app: without {@code --send}, the sent messages, or every result recorded
     * when the sent ones were not (a recording of the failed messages alone sends them).
     */
    private Set<RecordedResult> results(RecordingReport report) {
        if (send || report.recorded().contains(RecordedResult.SENT.wireValue())) {
            return request.results();
        }
        Set<RecordedResult> recorded = EnumSet.noneOf(RecordedResult.class);
        report.recorded().forEach(name -> recorded.add(RecordedResult.fromWire(name)));
        return recorded;
    }

    /**
     * @param output     an output of a recording
     * @param connectors the installed connectors
     * @return the fields its connector lets the user change, by key (none if it is not installed)
     */
    static Map<String, ConnectorField> fields(RecordingReport.Output output, List<ConnectorDescriptor> connectors) {
        Map<String, ConnectorField> fields = new LinkedHashMap<>();
        connectors.stream().filter(connector -> connector.getPluginId().equalsIgnoreCase(output.technology()))
            .findFirst().ifPresent(connector -> {
                Set<String> shown = new LinkedHashSet<>();
                connector.getFields().forEach(field -> shown.add(String.valueOf(field.get("key"))));
                connector.fieldDefinitions().stream().filter(field -> shown.contains(field.getKey()))
                    .forEach(field -> fields.put(field.getKey(), field));
            });
        return fields;
    }

    private static RecordingReport.Output output(RecordingReport report, String name) {
        return report.outputs().stream()
            .filter(output -> output.name().equalsIgnoreCase(name) || output.id().equals(name))
            .findFirst().orElseThrow(() -> new IllegalArgumentException("The recording has no output '" + name
                + "'. Its outputs: " + String.join(", ", report.outputs().stream().map(RecordingReport.Output::name).toList())));
    }

    // The value typed as its field says, or as the recorded value is: a number, true/false, an option or text
    private static Object typed(Setting setting, ConnectorField definition, Object recorded) {
        String value = setting.value();
        FieldType type = definition != null ? definition.getType() : kindOf(recorded);
        return switch (type) {
            case BOOLEAN -> {
                if (!"true".equalsIgnoreCase(value) && !"false".equalsIgnoreCase(value)) {
                    throw new IllegalArgumentException("Setting '" + setting.field() + "' takes true or false, not '" + value + "'");
                }
                yield Boolean.parseBoolean(value);
            }
            case INTEGER -> whole(setting, recorded);
            case DECIMAL -> decimal(setting);
            case SELECT -> {
                List<String> options = definition.getOptions().stream().map(ConnectorField.Option::value).toList();
                yield options.stream().filter(option -> option.equalsIgnoreCase(value)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Setting '" + setting.field() + "' takes one of "
                        + String.join(", ", options) + ", not '" + value + "'"));
            }
            default -> value;
        };
    }

    private static FieldType kindOf(Object recorded) {
        if (recorded instanceof Boolean) {
            return FieldType.BOOLEAN;
        }
        if (recorded instanceof Integer || recorded instanceof Long) {
            return FieldType.INTEGER;
        }
        return recorded instanceof Number ? FieldType.DECIMAL : FieldType.TEXT;
    }

    private static Object whole(Setting setting, Object recorded) {
        try {
            long whole = Long.parseLong(setting.value());
            if (!(recorded instanceof Long) && whole == (int) whole) {
                return (int) whole;
            }
            return whole;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Setting '" + setting.field() + "' takes a whole number, not '"
                + setting.value() + "'", e);
        }
    }

    private static double decimal(Setting setting) {
        try {
            return Double.parseDouble(setting.value());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Setting '" + setting.field() + "' takes a number, not '"
                + setting.value() + "'", e);
        }
    }

    private static Set<RecordedResult> results(String value) {
        Set<RecordedResult> results = EnumSet.noneOf(RecordedResult.class);
        for (String name : value.split(",")) {
            try {
                results.add(RecordedResult.fromWire(name));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(SEND + " takes sent, failed and dropped separated by commas, not '"
                    + value + "'", e);
            }
        }
        return results;
    }

    private static List<String> names(String value) {
        List<String> names = Arrays.stream(value.split(",")).map(String::strip).filter(name -> !name.isEmpty()).toList();
        if (names.isEmpty()) {
            throw new IllegalArgumentException(FLOWS + " needs the names of the flows, separated by commas");
        }
        return names;
    }

    private static Setting setting(String value) {
        int equals = value.indexOf('=');
        int dot = equals < 0 ? -1 : value.lastIndexOf('.', equals);
        if (dot <= 0 || equals <= dot + 1) {
            throw new IllegalArgumentException(SET + " needs <output>.<setting>=<value>, not '" + value + "'");
        }
        return new Setting(value.substring(0, dot), value.substring(dot + 1, equals), value.substring(equals + 1));
    }

    private static ReplaySpeed once(ReplaySpeed current, ReplaySpeed next) {
        if (current != null) {
            throw new IllegalArgumentException("Give --speed or --rate, once. " + USAGE);
        }
        return next;
    }

    /** {@code 2}, {@code x2} or {@code 2x}. */
    private static double factor(String value) {
        String digits = value.startsWith("x") ? value.substring(1)
            : value.endsWith("x") ? value.substring(0, value.length() - 1) : value;
        return number(digits, SPEED);
    }

    private static double number(String value, String option) {
        String problem = option + " needs a number greater than 0, not '" + value + "'";
        double number;
        try {
            number = Double.parseDouble(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(problem, e);
        }
        if (number > 0 && Double.isFinite(number)) {
            return number;
        }
        throw new IllegalArgumentException(problem);
    }

    private static long order(String value, String option) {
        String problem = option + " needs a whole number from 1, not '" + value + "'";
        long number;
        try {
            number = Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(problem, e);
        }
        if (number >= 1 && number <= Integer.MAX_VALUE) {
            return number;
        }
        throw new IllegalArgumentException(problem);
    }
}
