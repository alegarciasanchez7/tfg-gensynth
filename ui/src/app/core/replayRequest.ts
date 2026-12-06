import type { RecordedOutput, RecordingOpened, RecordingResult } from '../types';
import type { StartReplayCommandPayload } from './types';
import { timeOfMessage } from './replayTimeline';

/** The factors of the original pace offered; 'max' sends as fast as possible. */
export const PACE_FACTORS = [1, 10, 100, 1000] as const;

/** What the RERUN controls hold. */
export interface ReplayOptions {
  /** First message, from 1. */
  fromN: number;
  /** Last message (included). */
  toN: number;
  speedMode: 'pace' | 'rate';
  /** Times the original pace, or as fast as possible. */
  factor: number | 'max';
  /** Messages per second, with the fixed rate. */
  rate: number;
  repeat: 'once' | 'times' | 'forever';
  /** Passes, with repeat 'times'. */
  times: number;
  /** Results of the recording to send again. */
  results: RecordingResult[];
}

/** Edited settings of the outputs, by id: they replace the recorded ones (passwords included). */
export type OutputEdits = Readonly<Record<string, Record<string, unknown>>>;

/**
 * @returns the whole recording once at its original pace, sending again what was sent
 */
export function defaultReplayOptions(recording: RecordingOpened): ReplayOptions {
  const recorded = recording.header.results;
  return {
    fromN: 1,
    toN: Math.max(recording.messages, 1),
    speedMode: 'pace',
    factor: 1,
    rate: 100,
    repeat: 'once',
    times: 3,
    results: recorded.includes('sent') ? ['sent'] : [...recorded],
  };
}

/** @returns the settings an output opens with: the recorded ones with the edits on top */
export function outputConfig(output: RecordedOutput, edits: OutputEdits): Record<string, unknown> {
  return { ...output.connectorConfig, ...edits[output.id] };
}

/** @returns true when a password of the output is neither saved nor given */
export function needsPassword(output: RecordedOutput, edits: OutputEdits): boolean {
  const config = outputConfig(output, edits);
  return output.secretFields.some((field) => {
    const value = config[field];
    return value === null || value === undefined || value === '';
  });
}

/**
 * @returns the outputs the ticked flows send to whose password is still needed
 */
export function outputsNeedingPassword(recording: RecordingOpened, flows: ReadonlySet<string>, edits: OutputEdits): RecordedOutput[] {
  const used = new Set(recording.flows.filter((flow) => flows.has(flow.id)).map((flow) => flow.outputId));
  return recording.header.outputs.filter((output) => used.has(output.id) && needsPassword(output, edits));
}

/** @returns START_REPLAY for the options, the ticked flows and the edited outputs */
export function startReplayPayload(options: ReplayOptions, flows: ReadonlySet<string>, edits: OutputEdits): StartReplayCommandPayload {
  let speed: Pick<StartReplayCommandPayload, 'speed' | 'factor' | 'rate'>;
  if (options.speedMode === 'rate') speed = { speed: 'rate', rate: options.rate };
  else if (options.factor === 'max') speed = { speed: 'max' };
  else speed = { speed: 'pace', factor: options.factor };
  let passes: number | null = 1;
  if (options.repeat === 'forever') passes = null;
  else if (options.repeat === 'times') passes = options.times;
  return {
    fromN: options.fromN,
    toN: options.toN,
    flows: [...flows],
    results: options.results,
    ...speed,
    passes,
    outputs: { ...edits },
  };
}

/**
 * @returns how long a pass takes, in milliseconds (null when as fast as possible). At the
 *          original pace it is the time between the first and the last message of the range,
 *          as far as the timeline tells
 */
export function estimatedPassMs(recording: RecordingOpened, options: ReplayOptions): number | null {
  if (options.speedMode === 'rate') {
    return ((options.toN - options.fromN + 1) / options.rate) * 1000;
  }
  if (options.factor === 'max') return null;
  const span = timeOfMessage(recording.timeline, options.toN) - timeOfMessage(recording.timeline, options.fromN);
  return Math.max(0, span) / options.factor;
}

/** @returns the reason the options cannot be sent, or null when they can */
export function invalidOptions(options: ReplayOptions, messages: number, flows: ReadonlySet<string>): string | null {
  if (flows.size === 0) return 'Tick at least one flow';
  if (options.results.length === 0) return 'Choose what to send: Sent, Failed or Dropped';
  if (!(Number.isInteger(options.fromN) && Number.isInteger(options.toN) && options.fromN >= 1
    && options.toN >= options.fromN && options.toN <= messages)) {
    return `The range must go from #1 to #${messages}, and end after it starts`;
  }
  if (options.speedMode === 'rate' && (options.rate <= 0 || Number.isNaN(options.rate))) return 'The rate must be greater than 0';
  if (options.repeat === 'times' && !(Number.isInteger(options.times) && options.times >= 1)) return 'Repeat at least once';
  return null;
}
