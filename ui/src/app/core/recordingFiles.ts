/**
 * Helpers of the recordings (.gsrec files written by REC): default names, sizes and durations.
 * The names follow RecordingFormat in the Core.
 */

import type { RecordingResult } from '../types';
import { PROJECT_FILE_EXTENSION } from './fileStorage';

export const RECORDING_FILE_EXTENSION = '.gsrec';

/** Every result a recording can keep, in the order the Core lists them. */
export const RECORDING_RESULTS: readonly RecordingResult[] = ['sent', 'failed', 'dropped'];

/** Name of the project in the recording: the open file without extension, or "simulation". */
export function recordingProjectName(fileName: string | null): string {
  if (!fileName) return 'simulation';
  return fileName.toLowerCase().endsWith(PROJECT_FILE_EXTENSION)
    ? fileName.slice(0, -PROJECT_FILE_EXTENSION.length)
    : fileName;
}

const pad = (value: number) => String(value).padStart(2, '0');

/**
 * Default file of a recording: `<folder>/<project>_<yyyy-MM-dd_HH-mm-ss>.gsrec`, with the
 * separator the folder uses. Characters not allowed in file names become `_`.
 */
export function defaultRecordingPath(folder: string, projectName: string, date: Date): string {
  const safeName = (projectName.trim() || 'simulation').replace(/[\\/:*?"<>|\s]+/g, '_');
  const stamp = `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
    + `_${pad(date.getHours())}-${pad(date.getMinutes())}-${pad(date.getSeconds())}`;
  const separator = folder.includes('\\') && !folder.includes('/') ? '\\' : '/';
  const base = folder.endsWith(separator) ? folder.slice(0, -1) : folder;
  return `${base}${separator}${safeName}_${stamp}${RECORDING_FILE_EXTENSION}`;
}

/** The path with the .gsrec extension, added when missing (as the Core does). */
export function withRecordingExtension(path: string): string {
  const trimmed = path.trim();
  return trimmed === '' || trimmed.toLowerCase().endsWith(RECORDING_FILE_EXTENSION)
    ? trimmed
    : `${trimmed}${RECORDING_FILE_EXTENSION}`;
}

/** Whether a path is absolute on Linux, macOS or Windows (the Core refuses relative ones). */
export function isAbsolutePath(path: string): boolean {
  return path.startsWith('/') || /^[a-zA-Z]:[\\/]/.test(path) || path.startsWith('\\\\');
}

/** The file name of a path, with either separator. */
export function fileNameOf(path: string): string {
  const parts = path.split(/[\\/]/);
  return parts[parts.length - 1] || path;
}

/** A file size: `512 B`, `1.5 KB`, `3.2 MB`, `1.1 GB`. */
export function formatFileSize(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return '0 B';
  const units = ['B', 'KB', 'MB', 'GB'];
  let value = bytes;
  let unit = 0;
  while (value >= 1024 && unit < units.length - 1) {
    value /= 1024;
    unit++;
  }
  return unit === 0 ? `${Math.round(value)} B` : `${value.toFixed(1)} ${units[unit]}`;
}

/** A duration: `45s`, `3m 05s`, `2h 01m`. */
export function formatDuration(ms: number): string {
  const seconds = Math.max(0, Math.round(ms / 1000));
  if (seconds < 60) return `${seconds}s`;
  const minutes = Math.floor(seconds / 60);
  if (minutes < 60) return `${minutes}m ${pad(seconds % 60)}s`;
  return `${Math.floor(minutes / 60)}h ${pad(minutes % 60)}m`;
}
