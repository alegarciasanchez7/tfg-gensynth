import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ReplayLeftPanel } from './ReplayLeftPanel';
import { openedRecording } from '../../../test/replayFixtures';

describe('ReplayLeftPanel', () => {
  it('shows the totals, the outputs and the flows of the recording', () => {
    render(<ReplayLeftPanel recording={openedRecording()} shownFlows={new Set(['f1', 'f2'])} onToggleFlow={vi.fn()} />);

    expect(screen.getByText('1,200')).toBeInTheDocument();
    expect(screen.getByText('1,190 / 10')).toBeInTheDocument();
    expect(screen.getByText('not recorded')).toBeInTheDocument();
    expect(screen.getByText('12m 40s')).toBeInTheDocument();
    expect(screen.getByText('broker')).toBeInTheDocument();
    expect(screen.getByText('localhost · 5672')).toBeInTheDocument();
    expect(screen.getByText(/Password not saved/)).toBeInTheDocument();
    expect(screen.getByLabelText('North')).toBeChecked();
    expect(screen.getByText('700')).toBeInTheDocument();
    expect(screen.queryByText(/GenSynth closed while recording/)).not.toBeInTheDocument();
  });

  it('warns about a file closed abruptly and counts the dropped messages when recorded', () => {
    const base = openedRecording();
    const recording = openedRecording({
      complete: false,
      dropped: 7,
      header: { ...base.header, results: ['sent', 'failed', 'dropped'] },
    });
    render(<ReplayLeftPanel recording={recording} shownFlows={new Set(['f1'])} onToggleFlow={vi.fn()} />);

    expect(screen.getByText(/GenSynth closed while recording/)).toBeInTheDocument();
    expect(screen.getByText('7')).toBeInTheDocument();
    expect(screen.getByLabelText('South')).not.toBeChecked();
  });

  it('toggles a flow', async () => {
    const onToggleFlow = vi.fn();
    render(<ReplayLeftPanel recording={openedRecording()} shownFlows={new Set(['f1', 'f2'])} onToggleFlow={onToggleFlow} />);

    await userEvent.click(screen.getByLabelText('South'));

    expect(onToggleFlow).toHaveBeenCalledWith('f2');
  });
});
