import type { RecordingTimeline } from '../types';

/**
 * Where a message of a recording falls on its timeline. The timeline only counts the messages
 * of each interval, and the messages are in the order of their time, so message n is in the
 * interval where the running count reaches n; inside it, the messages are spread evenly.
 */

/** Messages before each interval: {@code before[i]} = messages of the intervals 0..i-1. */
export function messagesBefore(timeline: RecordingTimeline): number[] {
  const before: number[] = [];
  let count = 0;
  for (const total of timeline.total) {
    before.push(count);
    count += total;
  }
  before.push(count);
  return before;
}

/**
 * @returns where message {@code n} (from 1) is on the timeline, from 0 (start) to 1 (end)
 */
export function fractionOfMessage(timeline: RecordingTimeline, n: number): number {
  const bins = timeline.total.length;
  if (bins === 0) return 0;
  const before = messagesBefore(timeline);
  for (let i = 0; i < bins; i++) {
    const total = timeline.total[i];
    if (total > 0 && n <= before[i + 1]) {
      const inside = (Math.max(n, before[i] + 1) - before[i] - 0.5) / total;
      return (i + inside) / bins;
    }
  }
  return 1;
}

/**
 * @returns the message (from 1) at a point of the timeline, from 0 to 1; the first message of
 *          the next interval with messages when the point falls on an empty one
 */
export function messageAtFraction(timeline: RecordingTimeline, fraction: number): number {
  const bins = timeline.total.length;
  const before = messagesBefore(timeline);
  const messages = before[bins] ?? 0;
  if (bins === 0 || messages === 0) return 1;
  const position = Math.min(Math.max(fraction, 0), 1) * bins;
  const i = Math.min(Math.floor(position), bins - 1);
  const total = timeline.total[i];
  const n = total === 0 ? before[i] + 1 : before[i] + Math.ceil((position - i) * total);
  return Math.min(Math.max(n, 1), messages);
}

/**
 * @returns the time of message {@code n}, in epoch milliseconds (to the interval it falls in)
 */
export function timeOfMessage(timeline: RecordingTimeline, n: number): number {
  return timeline.startMs + fractionOfMessage(timeline, n) * timeline.total.length * timeline.binMs;
}
