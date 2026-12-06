package com.gensynth.core.cli;

import com.gensynth.core.model.RecordingOptions;
import com.gensynth.core.recording.RecordedResult;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * The arguments of {@code start}: the project (file or id) and the recording options
 * {@code --record [file.gsrec]} and {@code --record-results sent,failed,dropped}.
 *
 * @param target    the project file or id
 * @param recording what to record, or null without {@code --record}
 */
record StartArgs(String target, RecordingOptions recording) {

    static final String USAGE = "Usage: start <file.gsynth|id> [--record [file.gsrec]] [--record-results sent,failed,dropped]";
    private static final String RECORD = "--record";
    private static final String RECORD_RESULTS = "--record-results";

    /**
     * @param args      the words after {@code start}
     * @param workingDir folder that relative paths start from
     * @param userHome  folder that {@code ~} stands for
     * @return the parsed arguments
     * @throws IllegalArgumentException if they do not follow {@link #USAGE}
     */
    static StartArgs parse(List<String> args, Path workingDir, Path userHome) {
        String target = null;
        boolean record = false;
        Path recordFile = null;
        Set<RecordedResult> results = null;
        for (int i = 0; i < args.size(); i++) {
            String arg = args.get(i);
            if (RECORD.equalsIgnoreCase(arg)) {
                record = true;
                if (i + 1 < args.size() && !args.get(i + 1).startsWith("--")
                        && (target != null || i + 2 < args.size())) {
                    recordFile = CliShell.resolvePath(args.get(++i), workingDir, userHome);
                }
            } else if (RECORD_RESULTS.equalsIgnoreCase(arg)) {
                if (i + 1 >= args.size()) {
                    throw new IllegalArgumentException(USAGE);
                }
                results = EnumSet.noneOf(RecordedResult.class);
                for (String result : args.get(++i).split(",")) {
                    results.add(RecordedResult.fromWire(result));
                }
            } else if (arg.startsWith("--") || target != null) {
                throw new IllegalArgumentException(USAGE);
            } else {
                target = arg;
            }
        }
        if (target == null) {
            throw new IllegalArgumentException(USAGE);
        }
        if (results != null && !record) {
            throw new IllegalArgumentException("--record-results needs --record. " + USAGE);
        }
        return new StartArgs(target, record ? new RecordingOptions(recordFile, results) : null);
    }
}
