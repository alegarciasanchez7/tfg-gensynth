package com.gensynth.core.recording;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the Analysis tab draws for a range of a recording and some of its flows: totals, the
 * messages per second of each flow, and the values of the variables (numbers over time and as
 * histograms, counts of lists, booleans and texts, and the points of point variables).
 *
 * @param fromN            first message of the range, from 1
 * @param toN              last message of the range
 * @param messages         messages of the range of the flows chosen
 * @param sent             of them, sent
 * @param failed           of them, failed
 * @param dropped          of them, dropped
 * @param startMs          time of the first one, in epoch milliseconds (0 when none)
 * @param durationMs       from the first to the last one
 * @param averagePerSecond messages per second over the duration
 * @param peakPerSecond    messages per second of the busiest interval of {@link #rate}
 * @param failedByOutput   failed messages by output id (outputs without failures left out)
 * @param rate             messages over time
 * @param numbers          number variables
 * @param categories       lists, booleans and texts with few different values
 * @param points           point variables
 */
public record ReplayAnalysis(long fromN, long toN, long messages, long sent, long failed, long dropped,
                             long startMs, long durationMs, double averagePerSecond, double peakPerSecond,
                             Map<String, Long> failedByOutput, Rate rate, List<NumberSeries> numbers,
                             List<CategorySeries> categories, List<PointSeries> points) {

    // Copies the collections: an analysis never changes once made
    public ReplayAnalysis {
        failedByOutput = Collections.unmodifiableMap(new LinkedHashMap<>(failedByOutput));
        numbers = List.copyOf(numbers);
        categories = List.copyOf(categories);
        points = List.copyOf(points);
    }

    /**
     * Messages over time, in equal intervals.
     *
     * @param startMs start of the first interval, in epoch milliseconds
     * @param binMs   length of each interval
     * @param flows   messages of each flow in each interval
     * @param failed  failed messages (all flows) in each interval
     */
    public record Rate(long startMs, long binMs, List<FlowCounts> flows, List<Long> failed) {
        // Copies the lists
        public Rate {
            flows = List.copyOf(flows);
            failed = List.copyOf(failed);
        }
    }

    /**
     * @param flowId the flow
     * @param counts its messages in each interval
     */
    public record FlowCounts(String flowId, List<Long> counts) {
        // Copies the list
        public FlowCounts {
            counts = List.copyOf(counts);
        }
    }

    /**
     * A number variable in the messages of one flow.
     *
     * @param name      variable name
     * @param flowId    the flow
     * @param count     values seen
     * @param min       lowest value
     * @param avg       average
     * @param max       highest value
     * @param bins      average, lowest and highest in each interval of {@link Rate} (null when none)
     * @param histogram how the values spread
     */
    public record NumberSeries(String name, String flowId, long count, double min, double avg, double max,
                               List<TimeBin> bins, Histogram histogram) {
        // Copies the list, which holds null for the intervals without values
        public NumberSeries {
            bins = Collections.unmodifiableList(new ArrayList<>(bins));
        }
    }

    /**
     * @param avg average of the interval
     * @param min lowest of the interval
     * @param max highest of the interval
     */
    public record TimeBin(double avg, double min, double max) {
    }

    /**
     * Values in equal intervals from {@code min}; the last interval includes the highest value.
     * Over {@link RecordingAnalyzer#SAMPLE_LIMIT} values it is drawn from an even sample.
     *
     * @param min    start of the first interval
     * @param width  width of each interval (0 when every value is the same)
     * @param counts values in each interval
     * @param sampled whether it was drawn from a sample
     */
    public record Histogram(double min, double width, List<Long> counts, boolean sampled) {
        // Copies the list
        public Histogram {
            counts = List.copyOf(counts);
        }
    }

    /**
     * Counts of the values of a list, boolean or text variable in the messages of one flow.
     *
     * @param name   variable name
     * @param flowId the flow
     * @param count  values seen
     * @param values the most frequent values, most frequent first
     * @param others values seen that are not in {@code values}
     */
    public record CategorySeries(String name, String flowId, long count, List<CategoryCount> values, long others) {
        // Copies the list
        public CategorySeries {
            values = List.copyOf(values);
        }
    }

    /**
     * @param value the value, as text
     * @param count how many times it was seen
     */
    public record CategoryCount(String value, long count) {
    }

    /**
     * The points of a point variable in the messages of one flow, in order, thinned out evenly
     * to at most {@link RecordingAnalyzer#POINT_LIMIT}.
     *
     * @param name       variable name
     * @param flowId     the flow
     * @param geographic true for latitude and longitude, false for x and y
     * @param count      points seen
     * @param points     {@code [latitude, longitude]} or {@code [x, y]} of the points kept
     */
    public record PointSeries(String name, String flowId, boolean geographic, long count, List<double[]> points) {
        // Copies the list and each point
        public PointSeries {
            points = points.stream().map(double[]::clone).toList();
        }

        @Override
        public List<double[]> points() {
            return points.stream().map(double[]::clone).toList();
        }
    }
}
