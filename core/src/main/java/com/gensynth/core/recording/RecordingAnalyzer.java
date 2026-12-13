package com.gensynth.core.recording;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Works out the {@link ReplayAnalysis} of a range of a recording in one pass over its messages.
 *
 * The kind of each variable comes from its values: numbers, booleans and texts, and maps with
 * {@code latitude}/{@code longitude} (or their {@code ...Decimal} form) or {@code x}/{@code y}
 * for points. Date variables are left out (every value is different), and so are texts with more
 * than {@link #CATEGORY_LIMIT} different values. A variable used by several flows (a global one)
 * gives one series per flow.
 */
public final class RecordingAnalyzer {

    /** Most intervals of the charts over time. */
    public static final int TIME_BINS = 200;
    /**
     * Shortest interval of the charts over time: they count messages per second, and shorter
     * intervals than the tick hold one tick or none, so a steady rate would zigzag.
     */
    public static final long MIN_BIN_MS = 1_000L;
    /** Intervals of each histogram. */
    public static final int HISTOGRAM_BINS = 20;
    /** Values of a number variable kept for its histogram: over it, an even sample. */
    public static final int SAMPLE_LIMIT = 100_000;
    /** Most points kept of each point variable and flow. */
    public static final int POINT_LIMIT = 2_000;
    /** Texts with more different values than this are not counted. */
    public static final int CATEGORY_LIMIT = 50;
    /** Most frequent values listed of each counted variable. */
    public static final int TOP_VALUES = 20;

    private static final Set<String> DATE_TYPES = Set.of("date", "temporal");
    private static final String SEPARATOR = "\u0000";

    private RecordingAnalyzer() {
    }

    /**
     * @param index   an open recording
     * @param fromN   first message, from 1
     * @param toN     last message (past the end = the last one)
     * @param flowIds flows to take (empty = all)
     * @return the analysis
     * @throws IOException if the cache of the recording cannot be read
     */
    public static ReplayAnalysis analyze(RecordingIndex index, long fromN, long toN, Set<String> flowIds) throws IOException {
        int first = (int) Math.max(0, fromN - 1);
        int last = (int) Math.min(index.size(), toN) - 1;
        Set<String> flows = flowIds == null ? Set.of() : flowIds;

        // Times and counts come from the index, without reading the messages
        long startMs = Long.MAX_VALUE;
        long endMs = Long.MIN_VALUE;
        Map<String, Integer> perFlow = new LinkedHashMap<>();
        for (int i = first; i <= last; i++) {
            if (index.matches(i, flows, null)) {
                startMs = Math.min(startMs, index.time(i));
                endMs = Math.max(endMs, index.time(i));
                perFlow.merge(index.flowId(i), 1, Integer::sum);
            }
        }
        if (perFlow.isEmpty()) {
            return new ReplayAnalysis(fromN, Math.max(fromN, last + 1L), 0, 0, 0, 0, 0, 0, 0, 0, Map.of(),
                new ReplayAnalysis.Rate(0, 1, List.of(), List.of()), List.of(), List.of(), List.of());
        }
        long span = endMs - startMs;
        long binMs = Math.max(MIN_BIN_MS, (span + TIME_BINS) / TIME_BINS);
        int bins = (int) Math.min(TIME_BINS, span / binMs + 1);

        Pass pass = new Pass(startMs, binMs, bins, perFlow, dateVariables(index.header()));
        for (int i = first; i <= last; i++) {
            if (index.matches(i, flows, null)) {
                pass.add(index.message(i));
            }
        }
        return pass.result(fromN, last + 1L, span);
    }

    private static Set<String> dateVariables(JsonNode header) {
        Set<String> names = new HashSet<>();
        for (JsonNode variable : header.path("variables")) {
            if (DATE_TYPES.contains(variable.path("type").asText("").toLowerCase(Locale.ROOT))) {
                names.add(variable.path("name").asText());
            }
        }
        return names;
    }

    /** The totals and series of one analysis, filled message by message. */
    private static final class Pass {
        private final long startMs;
        private final long binMs;
        private final int bins;
        private final Map<String, Integer> perFlow;
        private final Set<String> dateVariables;
        private final long[] failedBins;
        private final Map<String, long[]> flowBins = new LinkedHashMap<>();
        private final Map<String, Long> failedByOutput = new LinkedHashMap<>();
        private final Map<String, NumberAcc> numbers = new LinkedHashMap<>();
        private final Map<String, CategoryAcc> categories = new LinkedHashMap<>();
        private final Map<String, PointAcc> points = new LinkedHashMap<>();
        private long sent;
        private long failed;
        private long dropped;

        Pass(long startMs, long binMs, int bins, Map<String, Integer> perFlow, Set<String> dateVariables) {
            this.startMs = startMs;
            this.binMs = binMs;
            this.bins = bins;
            this.perFlow = perFlow;
            this.dateVariables = dateVariables;
            this.failedBins = new long[bins];
            perFlow.keySet().forEach(flow -> flowBins.put(flow, new long[bins]));
        }

        void add(RecordedMessage message) {
            int bin = (int) Math.min(bins - 1L, (message.time() - startMs) / binMs);
            flowBins.get(message.flowId())[bin]++;
            switch (message.result()) {
                case SENT -> {
                    sent++;
                }
                case FAILED -> {
                    failed++;
                    failedBins[bin]++;
                    failedByOutput.merge(message.outputId(), 1L, Long::sum);
                }
                case DROPPED -> {
                    dropped++;
                }
            }
            for (Map.Entry<String, Object> entry : message.values().entrySet()) {
                addValue(entry.getKey(), message.flowId(), entry.getValue(), bin);
            }
        }

        private void addValue(String name, String flowId, Object value, int bin) {
            if (value == null || dateVariables.contains(name)) {
                return;
            }
            String key = name + SEPARATOR + flowId;
            if (value instanceof Number number) {
                numbers.computeIfAbsent(key, k -> new NumberAcc(name, flowId, bins)).add(number.doubleValue(), bin);
            } else if (value instanceof Boolean || value instanceof String) {
                categories.computeIfAbsent(key, k -> new CategoryAcc(name, flowId)).add(String.valueOf(value));
            } else if (value instanceof Map<?, ?> map) {
                double[] point = point(map);
                if (point.length == 2) {
                    int stride = Math.max(1, (perFlow.getOrDefault(flowId, 1) + POINT_LIMIT - 1) / POINT_LIMIT);
                    points.computeIfAbsent(key, k -> new PointAcc(name, flowId, isGeographic(map), stride)).add(point);
                }
            }
        }

        ReplayAnalysis result(long fromN, long toN, long span) {
            long messages = sent + failed + dropped;
            double seconds = span / 1000.0;
            long busiest = 0;
            for (int b = 0; b < bins; b++) {
                long total = 0;
                for (long[] counts : flowBins.values()) {
                    total += counts[b];
                }
                busiest = Math.max(busiest, total);
            }
            List<ReplayAnalysis.FlowCounts> flows = new ArrayList<>();
            flowBins.forEach((flow, counts) -> flows.add(new ReplayAnalysis.FlowCounts(flow, boxed(counts))));
            ReplayAnalysis.Rate rate = new ReplayAnalysis.Rate(startMs, binMs, flows, boxed(failedBins));
            double average = seconds > 0 ? messages / seconds : 0;
            // The average divides by the time from the first message to the last, a little
            // shorter than the whole intervals: the busiest one is never shown below it
            double peak = Math.max(average, busiest * 1000.0 / binMs);
            return new ReplayAnalysis(fromN, toN, messages, sent, failed, dropped, startMs, span,
                average, peak, failedByOutput,
                rate, numbers.values().stream().map(NumberAcc::series).toList(),
                categories.values().stream().filter(c -> !c.tooMany).map(CategoryAcc::series).toList(),
                points.values().stream().map(PointAcc::series).toList());
        }
    }

    private static List<Long> boxed(long[] values) {
        return Arrays.stream(values).boxed().toList();
    }

    private static boolean isGeographic(Map<?, ?> map) {
        return map.containsKey("latitude") || map.containsKey("latitudeDecimal");
    }

    /** @return {@code [latitude, longitude]}, {@code [x, y]}, or an empty array when the map is not a point */
    private static double[] point(Map<?, ?> map) {
        Object lat = map.containsKey("latitudeDecimal") ? map.get("latitudeDecimal") : map.get("latitude");
        Object lon = map.containsKey("longitudeDecimal") ? map.get("longitudeDecimal") : map.get("longitude");
        if (lat instanceof Number latitude && lon instanceof Number longitude) {
            return new double[] {latitude.doubleValue(), longitude.doubleValue()};
        }
        if (map.get("x") instanceof Number x && map.get("y") instanceof Number y) {
            return new double[] {x.doubleValue(), y.doubleValue()};
        }
        return new double[0];
    }

    /** A number variable of one flow: totals, per interval, and a sample for the histogram. */
    private static final class NumberAcc {
        private final String name;
        private final String flowId;
        private final double[] binSum;
        private final double[] binMin;
        private final double[] binMax;
        private final long[] binCount;
        // Grows up to SAMPLE_LIMIT, so a short recording takes little memory
        private double[] sample = new double[1024];
        // Fixed seed: the same recording always gives the same histogram
        private final Random random = new Random(42);
        private long count;
        private double sum;
        private double min = Double.POSITIVE_INFINITY;
        private double max = Double.NEGATIVE_INFINITY;

        NumberAcc(String name, String flowId, int bins) {
            this.name = name;
            this.flowId = flowId;
            this.binSum = new double[bins];
            this.binMin = new double[bins];
            this.binMax = new double[bins];
            this.binCount = new long[bins];
        }

        void add(double value, int bin) {
            if (!Double.isFinite(value)) {
                return;
            }
            // Reservoir sampling: every value has the same chance to be in the sample
            if (count < SAMPLE_LIMIT) {
                if (count == sample.length) {
                    sample = Arrays.copyOf(sample, Math.min(SAMPLE_LIMIT, sample.length * 2));
                }
                sample[(int) count] = value;
            } else {
                long slot = (long) (random.nextDouble() * (count + 1));
                if (slot < SAMPLE_LIMIT) {
                    sample[(int) slot] = value;
                }
            }
            count++;
            sum += value;
            min = Math.min(min, value);
            max = Math.max(max, value);
            binMin[bin] = binCount[bin] == 0 ? value : Math.min(binMin[bin], value);
            binMax[bin] = binCount[bin] == 0 ? value : Math.max(binMax[bin], value);
            binSum[bin] += value;
            binCount[bin]++;
        }

        ReplayAnalysis.NumberSeries series() {
            List<ReplayAnalysis.TimeBin> bins = new ArrayList<>(binCount.length);
            for (int b = 0; b < binCount.length; b++) {
                bins.add(binCount[b] == 0 ? null : new ReplayAnalysis.TimeBin(binSum[b] / binCount[b], binMin[b], binMax[b]));
            }
            if (count == 0) {
                return new ReplayAnalysis.NumberSeries(name, flowId, 0, 0, 0, 0, bins,
                    new ReplayAnalysis.Histogram(0, 0, List.of(), false));
            }
            return new ReplayAnalysis.NumberSeries(name, flowId, count, min, sum / count, max, bins, histogram());
        }

        private ReplayAnalysis.Histogram histogram() {
            int kept = (int) Math.min(count, SAMPLE_LIMIT);
            double width = (max - min) / HISTOGRAM_BINS;
            long[] counts = new long[width == 0 ? 1 : HISTOGRAM_BINS];
            for (int i = 0; i < kept; i++) {
                int slot = width == 0 ? 0 : (int) Math.min(HISTOGRAM_BINS - 1L, (long) ((sample[i] - min) / width));
                counts[slot]++;
            }
            return new ReplayAnalysis.Histogram(min, width, boxed(counts), count > SAMPLE_LIMIT);
        }
    }

    /** Counts of the values of a list, boolean or text variable of one flow. */
    private static final class CategoryAcc {
        private final String name;
        private final String flowId;
        private final Map<String, Long> counts = new HashMap<>();
        private long count;
        private boolean tooMany;

        CategoryAcc(String name, String flowId) {
            this.name = name;
            this.flowId = flowId;
        }

        void add(String value) {
            if (tooMany) {
                return;
            }
            if (!counts.containsKey(value) && counts.size() >= CATEGORY_LIMIT) {
                tooMany = true;
                counts.clear();
                return;
            }
            counts.merge(value, 1L, Long::sum);
            count++;
        }

        ReplayAnalysis.CategorySeries series() {
            List<ReplayAnalysis.CategoryCount> sorted = counts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .map(entry -> new ReplayAnalysis.CategoryCount(entry.getKey(), entry.getValue()))
                .toList();
            List<ReplayAnalysis.CategoryCount> top = sorted.subList(0, Math.min(TOP_VALUES, sorted.size()));
            long shown = top.stream().mapToLong(ReplayAnalysis.CategoryCount::count).sum();
            return new ReplayAnalysis.CategorySeries(name, flowId, count, List.copyOf(top), count - shown);
        }
    }

    /** The points of a point variable of one flow, one in every {@code stride}. */
    private static final class PointAcc {
        private final String name;
        private final String flowId;
        private final boolean geographic;
        private final int stride;
        private final List<double[]> kept = new ArrayList<>();
        private long count;

        PointAcc(String name, String flowId, boolean geographic, int stride) {
            this.name = name;
            this.flowId = flowId;
            this.geographic = geographic;
            this.stride = stride;
        }

        void add(double[] point) {
            if (count % stride == 0 && kept.size() < POINT_LIMIT) {
                kept.add(point);
            }
            count++;
        }

        ReplayAnalysis.PointSeries series() {
            return new ReplayAnalysis.PointSeries(name, flowId, geographic, count, List.copyOf(kept));
        }
    }
}
