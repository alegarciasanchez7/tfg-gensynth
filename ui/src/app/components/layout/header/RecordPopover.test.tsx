import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { RecordPopover } from './RecordPopover';
import type { RecordingStatus } from '../../../types';

const OFF: RecordingStatus = { state: 'off', path: null, results: ['sent', 'failed'], messages: 0, bytes: 0 };
const PROPOSED = '/home/ana/GenSynth/recordings/planta_2026-12-06_09-05-07.gsrec';

function renderPopover(overrides: Partial<Parameters<typeof RecordPopover>[0]> = {}) {
  const props = {
    recording: OFF,
    running: false,
    proposedPath: PROPOSED,
    onArm: vi.fn().mockResolvedValue(true),
    onDisarm: vi.fn().mockResolvedValue(true),
    onClose: vi.fn(),
    ...overrides,
  };
  render(<RecordPopover {...props} />);
  return props;
}

describe('RecordPopover', () => {
  it('proposes a dated file and the default results, and arms REC', async () => {
    const props = renderPopover();

    expect(screen.getByLabelText('Recording file')).toHaveValue(PROPOSED);
    expect(screen.getByLabelText('Sent')).toBeChecked();
    expect(screen.getByLabelText('Failed')).toBeChecked();
    expect(screen.getByLabelText('Dropped')).not.toBeChecked();
    expect(screen.getByText(/Passwords of the outputs are not saved/)).toBeInTheDocument();
    expect(screen.queryByText('Turn off')).not.toBeInTheDocument();

    fireEvent.click(screen.getByLabelText('Dropped'));
    fireEvent.click(screen.getByText('Record next run'));

    await waitFor(() => expect(props.onClose).toHaveBeenCalled());
    expect(props.onArm).toHaveBeenCalledWith({ path: PROPOSED, results: ['sent', 'failed', 'dropped'] });
  });

  it('adds the extension and refuses relative paths and no results', () => {
    const props = renderPopover();
    const input = screen.getByLabelText('Recording file');

    fireEvent.change(input, { target: { value: 'run' } });
    expect(screen.getByText('Write the full path of the file')).toBeInTheDocument();
    expect(screen.getByText('Record next run')).toBeDisabled();

    fireEvent.change(input, { target: { value: '/tmp/run' } });
    expect(screen.getByText('Saved as run.gsrec')).toBeInTheDocument();

    fireEvent.click(screen.getByLabelText('Sent'));
    fireEvent.click(screen.getByLabelText('Failed'));
    expect(screen.getByText('Choose at least one')).toBeInTheDocument();
    expect(screen.getByText('Record next run')).toBeDisabled();
    expect(props.onArm).not.toHaveBeenCalled();
  });

  it('keeps the popover open when the Core refuses the file', async () => {
    const props = renderPopover({ onArm: vi.fn().mockResolvedValue(false) });

    fireEvent.click(screen.getByText('Record next run'));

    await waitFor(() => expect(props.onArm).toHaveBeenCalled());
    expect(props.onClose).not.toHaveBeenCalled();
  });

  it('browses for the file in the desktop app', async () => {
    const onBrowse = vi.fn().mockResolvedValue('/data/chosen.gsrec');
    renderPopover({ onBrowse });

    fireEvent.click(screen.getByText('Browse…'));

    await waitFor(() => expect(screen.getByLabelText('Recording file')).toHaveValue('/data/chosen.gsrec'));
    expect(onBrowse).toHaveBeenCalledWith(PROPOSED);
  });

  it('shows the armed file and turns REC off', async () => {
    const props = renderPopover({
      recording: { state: 'armed', path: '/tmp/armed.gsrec', results: ['failed'], messages: 0, bytes: 0 },
    });

    expect(screen.getByLabelText('Recording file')).toHaveValue('/tmp/armed.gsrec');
    expect(screen.getByLabelText('Sent')).not.toBeChecked();
    expect(screen.getByText('Update')).toBeInTheDocument();

    fireEvent.click(screen.getByText('Turn off'));

    await waitFor(() => expect(props.onDisarm).toHaveBeenCalled());
  });

  it('only shows the recording in progress while the simulation runs', () => {
    renderPopover({
      running: true,
      recording: { state: 'recording', path: '/tmp/run.gsrec', results: ['sent'], messages: 1500, bytes: 2048 },
    });

    expect(screen.getByText('run.gsrec')).toBeInTheDocument();
    expect(screen.getByText('1.5K msgs · 2.0 KB · sent')).toBeInTheDocument();
    expect(screen.queryByLabelText('Recording file')).not.toBeInTheDocument();
  });

  it('says a running simulation without REC is not recorded', () => {
    renderPopover({ running: true });

    expect(screen.getByText('This run is not recorded. Turn REC on before START.')).toBeInTheDocument();
  });
});
