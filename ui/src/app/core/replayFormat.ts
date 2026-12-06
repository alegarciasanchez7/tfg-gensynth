/**
 * Formatting of the replay screen: times, gaps between messages and variable values.
 */

const pad = (value: number, width = 2) => String(value).padStart(width, '0');

/** A whole number with thousands separators: `19,937`. */
export function formatInteger(value: number): string {
  return Math.round(value).toLocaleString('en-US');
}

/** The local time of day of an epoch time, with milliseconds: `18:30:12.104`. */
export function formatClock(epochMs: number): string {
  const date = new Date(epochMs);
  return `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}.${pad(date.getMilliseconds(), 3)}`;
}

/** The local date and time of an epoch time: `2026-12-06 18:30:12`. */
export function formatDateTime(epochMs: number): string {
  const date = new Date(epochMs);
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} `
    + `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
}

/** The time since the previous message: `+0 ms`, `+250 ms`, `+1.25 s`, `+2m 05s`. */
export function formatGap(ms: number): string {
  const value = Math.max(0, ms);
  if (value < 1000) return `+${Math.round(value)} ms`;
  if (value < 60_000) return `+${(value / 1000).toFixed(2)} s`;
  const seconds = Math.round(value / 1000);
  return `+${Math.floor(seconds / 60)}m ${pad(seconds % 60)}s`;
}

/** Kind of a recorded variable value, shown next to it. */
export type RecordedValueKind = 'number' | 'text' | 'boolean' | 'point' | 'list' | 'object' | 'null';

/** The kind of a recorded value: a point is an object with latitude/longitude or x/y. */
export function recordedValueKind(value: unknown): RecordedValueKind {
  if (value === null || value === undefined) return 'null';
  if (typeof value === 'number') return 'number';
  if (typeof value === 'boolean') return 'boolean';
  if (typeof value === 'string') return 'text';
  if (Array.isArray(value)) return 'list';
  const keys = Object.keys(value);
  const isPoint = (keys.includes('latitude') && keys.includes('longitude')) || (keys.includes('x') && keys.includes('y'));
  return isPoint ? 'point' : 'object';
}

/** A recorded value as text: numbers and text as they are, the rest as JSON. */
export function formatRecordedValue(value: unknown): string {
  if (value === null || value === undefined) return 'null';
  if (typeof value === 'string') return value;
  if (typeof value === 'number' || typeof value === 'boolean') return String(value);
  return JSON.stringify(value);
}
