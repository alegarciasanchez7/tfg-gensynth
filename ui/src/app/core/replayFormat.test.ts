import { describe, expect, it } from 'vitest';
import {
  formatClock,
  formatDateTime,
  formatGap,
  formatInteger,
  formatRecordedValue,
  recordedValueKind,
} from './replayFormat';

describe('replayFormat', () => {
  it('formats counts and local times', () => {
    expect(formatInteger(19937)).toBe('19,937');
    const time = new Date(2026, 11, 6, 18, 30, 12, 4).getTime();
    expect(formatClock(time)).toBe('18:30:12.004');
    expect(formatDateTime(time)).toBe('2026-12-06 18:30:12');
  });

  it('formats the gap since the previous message', () => {
    expect(formatGap(0)).toBe('+0 ms');
    expect(formatGap(250)).toBe('+250 ms');
    expect(formatGap(1250)).toBe('+1.25 s');
    expect(formatGap(125_000)).toBe('+2m 05s');
    expect(formatGap(-5)).toBe('+0 ms');
  });

  it('names the kind of each recorded value', () => {
    expect(recordedValueKind(1.5)).toBe('number');
    expect(recordedValueKind('OK')).toBe('text');
    expect(recordedValueKind(false)).toBe('boolean');
    expect(recordedValueKind(null)).toBe('null');
    expect(recordedValueKind([1, 2])).toBe('list');
    expect(recordedValueKind({ latitude: 36.5, longitude: -6.2 })).toBe('point');
    expect(recordedValueKind({ x: 1, y: 2 })).toBe('point');
    expect(recordedValueKind({ a: 1 })).toBe('object');
  });

  it('shows text as it is and the rest as JSON', () => {
    expect(formatRecordedValue('OK')).toBe('OK');
    expect(formatRecordedValue(18.42)).toBe('18.42');
    expect(formatRecordedValue(true)).toBe('true');
    expect(formatRecordedValue(null)).toBe('null');
    expect(formatRecordedValue({ latitude: 1, longitude: 2 })).toBe('{"latitude":1,"longitude":2}');
  });
});
