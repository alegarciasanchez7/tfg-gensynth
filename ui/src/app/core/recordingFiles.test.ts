import { describe, expect, it } from 'vitest';
import {
  defaultRecordingPath,
  fileNameOf,
  formatDuration,
  formatFileSize,
  isAbsolutePath,
  recordingProjectName,
  withRecordingExtension,
} from './recordingFiles';

describe('recordingFiles', () => {
  const date = new Date(2026, 11, 6, 9, 5, 7);

  it('names a recording after the project and the date, with the separator of the folder', () => {
    expect(defaultRecordingPath('/home/ana/GenSynth/recordings', 'planta', date))
      .toBe('/home/ana/GenSynth/recordings/planta_2026-12-06_09-05-07.gsrec');
    expect(defaultRecordingPath('C:\\Users\\ana\\GenSynth\\recordings\\', 'mi planta', date))
      .toBe('C:\\Users\\ana\\GenSynth\\recordings\\mi_planta_2026-12-06_09-05-07.gsrec');
    expect(defaultRecordingPath('/tmp', '  ', date)).toBe('/tmp/simulation_2026-12-06_09-05-07.gsrec');
    expect(defaultRecordingPath('/tmp', 'a/b:c', date)).toBe('/tmp/a_b_c_2026-12-06_09-05-07.gsrec');
  });

  it('takes the project name from the open file', () => {
    expect(recordingProjectName('planta.gsynth')).toBe('planta');
    expect(recordingProjectName('Planta.GSYNTH')).toBe('Planta');
    expect(recordingProjectName(null)).toBe('simulation');
  });

  it('adds the extension and recognizes full paths', () => {
    expect(withRecordingExtension(' /tmp/run ')).toBe('/tmp/run.gsrec');
    expect(withRecordingExtension('/tmp/run.GSREC')).toBe('/tmp/run.GSREC');
    expect(withRecordingExtension('')).toBe('');
    expect(isAbsolutePath('/tmp/run.gsrec')).toBe(true);
    expect(isAbsolutePath('C:\\runs\\run.gsrec')).toBe(true);
    expect(isAbsolutePath('\\\\server\\share\\run.gsrec')).toBe(true);
    expect(isAbsolutePath('run.gsrec')).toBe(false);
    expect(fileNameOf('C:\\runs\\run.gsrec')).toBe('run.gsrec');
    expect(fileNameOf('/tmp/run.gsrec')).toBe('run.gsrec');
  });

  it('formats sizes and durations', () => {
    expect(formatFileSize(0)).toBe('0 B');
    expect(formatFileSize(512)).toBe('512 B');
    expect(formatFileSize(1536)).toBe('1.5 KB');
    expect(formatFileSize(3.2 * 1024 * 1024)).toBe('3.2 MB');
    expect(formatDuration(45_000)).toBe('45s');
    expect(formatDuration(185_000)).toBe('3m 05s');
    expect(formatDuration(7_260_000)).toBe('2h 01m');
  });
});
