import { fireEvent, render, screen } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { RecordingStatus } from '../../../types';

const mockUseApp = vi.fn();

vi.mock('../../../context', () => ({
  useApp: () => mockUseApp(),
}));

import { RecordButton } from './RecordButton';

const actions = {
  updateRecording: vi.fn().mockResolvedValue(true),
  pickRecordingFile: vi.fn().mockResolvedValue(null),
};

function useState(recording: RecordingStatus, systemStatus = 'stopped', connectionMode = 'websocket') {
  mockUseApp.mockReturnValue({
    state: { recording, systemStatus, connectionMode, currentFileName: 'planta.gsynth' },
    actions,
  });
}

describe('RecordButton', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('opens the popover with a dated file in the recordings folder', () => {
    useState({ state: 'off', path: null, results: ['sent', 'failed'], messages: 0, bytes: 0, defaultFolder: '/home/ana/GenSynth/recordings' });
    render(<RecordButton />);

    const button = screen.getByLabelText('REC');
    expect(button).toHaveAttribute('data-state-rec', 'off');
    fireEvent.click(button);

    const path = (screen.getByLabelText('Recording file') as HTMLInputElement).value;
    expect(path).toMatch(/^\/home\/ana\/GenSynth\/recordings\/planta_\d{4}-\d{2}-\d{2}_\d{2}-\d{2}-\d{2}\.gsrec$/);
    // Browse needs the desktop app
    expect(screen.queryByText('Browse…')).not.toBeInTheDocument();
  });

  it('offers the save dialog in the desktop app', () => {
    useState({ state: 'armed', path: '/tmp/run.gsrec', results: ['sent'], messages: 0, bytes: 0 }, 'stopped', 'jcef');
    render(<RecordButton />);

    expect(screen.getByLabelText('REC')).toHaveAttribute('title', 'The next START records to /tmp/run.gsrec');
    fireEvent.click(screen.getByLabelText('REC'));

    expect(screen.getByText('Browse…')).toBeInTheDocument();
  });

  it('keeps showing the recording, not its settings, while the simulation is paused', () => {
    useState({ state: 'recording', path: '/tmp/run.gsrec', results: ['sent'], messages: 10, bytes: 100 }, 'paused');
    render(<RecordButton />);
    fireEvent.click(screen.getByLabelText('REC'));

    expect(screen.getByText('STOP saves the file. PAUSE keeps it open.')).toBeInTheDocument();
    expect(screen.queryByText('Browse…')).not.toBeInTheDocument();
  });

  it('shows the progress of the recording while the simulation runs', () => {
    useState({ state: 'recording', path: '/tmp/run.gsrec', results: ['sent'], messages: 2500, bytes: 3 * 1024 * 1024 }, 'running');
    render(<RecordButton />);

    expect(screen.getByTestId('rec-progress')).toHaveTextContent('2.5K msgs · 3.0 MB');
    expect(screen.getByLabelText('REC')).toHaveAttribute('data-state-rec', 'recording');
  });
});
