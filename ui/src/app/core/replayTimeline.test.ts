import { describe, expect, it } from 'vitest';
import { fractionOfMessage, messageAtFraction, messagesBefore, timeOfMessage } from './replayTimeline';
import type { RecordingTimeline } from '../types';

// Four intervals of 1 s: 2 messages, none, 4, 2 (8 in all)
const timeline: RecordingTimeline = { startMs: 10_000, binMs: 1_000, total: [2, 0, 4, 2], failed: [0, 0, 1, 0] };

describe('replayTimeline', () => {
  it('counts the messages before each interval', () => {
    expect(messagesBefore(timeline)).toEqual([0, 2, 2, 6, 8]);
  });

  it('places each message inside the interval where it falls', () => {
    expect(fractionOfMessage(timeline, 1)).toBeCloseTo(0.25 * 0.25);
    expect(fractionOfMessage(timeline, 2)).toBeCloseTo(0.25 * 0.75);
    // Messages 3..6 are in the third interval, skipping the empty one
    expect(fractionOfMessage(timeline, 3)).toBeCloseTo((2 + 0.125) / 4);
    expect(fractionOfMessage(timeline, 6)).toBeCloseTo((2 + 0.875) / 4);
    expect(fractionOfMessage(timeline, 8)).toBeCloseTo((3 + 0.75) / 4);
    expect(fractionOfMessage(timeline, 99)).toBe(1);
    expect(fractionOfMessage({ ...timeline, total: [] }, 1)).toBe(0);
  });

  it('finds the message at a point, the next one on an empty interval', () => {
    expect(messageAtFraction(timeline, 0)).toBe(1);
    expect(messageAtFraction(timeline, 0.2)).toBe(2);
    expect(messageAtFraction(timeline, 0.3)).toBe(3);
    expect(messageAtFraction(timeline, 0.6)).toBe(4);
    expect(messageAtFraction(timeline, 1)).toBe(8);
    expect(messageAtFraction(timeline, 7)).toBe(8);
    expect(messageAtFraction({ ...timeline, total: [0, 0] }, 0.5)).toBe(1);
  });

  it('gives the time of a message from its interval', () => {
    expect(timeOfMessage(timeline, 1)).toBeCloseTo(10_250);
    expect(timeOfMessage(timeline, 8)).toBeCloseTo(13_750);
  });
});
