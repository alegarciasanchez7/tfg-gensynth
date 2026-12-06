import { describe, expect, it } from 'vitest';
import {
  defaultReplayOptions, estimatedPassMs, invalidOptions, needsPassword, outputConfig, outputsNeedingPassword,
  startReplayPayload, type ReplayOptions,
} from './replayRequest';
import { openedRecording } from '../../test/replayFixtures';

const recording = openedRecording();
const both = new Set(['f1', 'f2']);

describe('replayRequest', () => {
  it('starts with the whole recording once, at its pace, sending what was sent', () => {
    expect(defaultReplayOptions(recording)).toEqual({
      fromN: 1, toN: 1200, speedMode: 'pace', factor: 1, rate: 100, repeat: 'once', times: 3, results: ['sent'],
    });
    const onlyFailed = openedRecording({ header: { ...recording.header, results: ['failed', 'dropped'] } });
    expect(defaultReplayOptions(onlyFailed).results).toEqual(['failed', 'dropped']);
  });

  it('builds START_REPLAY for each speed and repeat', () => {
    const options = defaultReplayOptions(recording);
    const edits = { o1: { password: 's3cret' } };

    expect(startReplayPayload(options, both, edits)).toEqual({
      fromN: 1, toN: 1200, flows: ['f1', 'f2'], results: ['sent'], speed: 'pace', factor: 1, passes: 1, outputs: edits,
    });
    expect(startReplayPayload({ ...options, factor: 'max', repeat: 'forever' }, both, {})).toMatchObject({ speed: 'max', passes: null });
    const rate = startReplayPayload({ ...options, speedMode: 'rate', rate: 50, repeat: 'times', times: 4 }, new Set(['f2']), {});
    expect(rate).toMatchObject({ speed: 'rate', rate: 50, passes: 4, flows: ['f2'] });
    expect(rate).not.toHaveProperty('factor');
  });

  it('knows which passwords are still needed', () => {
    const [broker] = recording.header.outputs;
    expect(needsPassword(broker, {})).toBe(true);
    expect(needsPassword(broker, { o1: { password: '' } })).toBe(true);
    expect(needsPassword(broker, { o1: { password: 'x' } })).toBe(false);
    expect(outputConfig(broker, { o1: { host: 'remote' } })).toEqual({ host: 'remote', port: 5672, password: null });
    expect(outputsNeedingPassword(recording, both, {}).map((output) => output.id)).toEqual(['o1']);
    expect(outputsNeedingPassword(recording, new Set(), {})).toEqual([]);
  });

  it('estimates a pass', () => {
    const options = defaultReplayOptions(recording);
    expect(estimatedPassMs(recording, { ...options, factor: 'max' })).toBeNull();
    expect(estimatedPassMs(recording, { ...options, speedMode: 'rate', rate: 100, fromN: 1, toN: 500 })).toBe(5_000);
    const wholePace = estimatedPassMs(recording, options) ?? 0;
    expect(wholePace).toBeGreaterThan(0);
    expect(estimatedPassMs(recording, { ...options, factor: 10 })).toBeCloseTo(wholePace / 10);
  });

  it('explains what blocks the RERUN', () => {
    const options: ReplayOptions = defaultReplayOptions(recording);
    expect(invalidOptions(options, 1200, both)).toBeNull();
    expect(invalidOptions(options, 1200, new Set())).toBe('Tick at least one flow');
    expect(invalidOptions({ ...options, results: [] }, 1200, both)).toContain('Choose what to send');
    expect(invalidOptions({ ...options, fromN: 9, toN: 3 }, 1200, both)).toContain('#1 to #1200');
    expect(invalidOptions({ ...options, toN: 1201 }, 1200, both)).toContain('range');
    expect(invalidOptions({ ...options, speedMode: 'rate', rate: 0 }, 1200, both)).toContain('rate');
    expect(invalidOptions({ ...options, repeat: 'times', times: 0 }, 1200, both)).toContain('once');
  });
});
