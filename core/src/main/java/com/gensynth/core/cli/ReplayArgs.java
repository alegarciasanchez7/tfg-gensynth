package com.gensynth.core.cli;

import com.gensynth.core.recording.ReplayRequest;
import com.gensynth.core.recording.ReplaySpeed;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The arguments of {@code replay <file.gsrec>}: the speed ({@code --speed} times the original
 * pace or {@code max}, or {@code --rate} messages per second), the range ({@code --from},
 * {@code --to}) and the passes ({@code --repeat N|forever}).
 *
 * @param file    the recording
 * @param request what to send and how (every flow and result of the recording)
 */
record ReplayArgs(Path file, ReplayRequest request) {

    static final String USAGE = "Usage: replay <file.gsrec> [--speed <times>|max | --rate <msg/s>] "
        + "[--from <n>] [--to <n>] [--repeat <n>|forever]";
    private static final String SPEED = "--speed";
    private static final String RATE = "--rate";
    private static final String FROM = "--from";
    private static final String TO = "--to";
    private static final String REPEAT = "--repeat";
    /** The options, for completion. */
    static final List<String> OPTIONS = List.of(SPEED, RATE, FROM, TO, REPEAT);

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
            String value = args.get(i).toLowerCase(Locale.ROOT);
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
                default -> throw new IllegalArgumentException("Unknown option " + arg + ". " + USAGE);
            }
        }
        if (target == null) {
            throw new IllegalArgumentException(USAGE);
        }
        ReplayRequest request = new ReplayRequest(from, to, null, null,
            speed == null ? ReplaySpeed.pace(1.0) : speed, passes, Map.of());
        return new ReplayArgs(CliShell.resolvePath(target, workingDir, userHome), request);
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
