import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ReplayLeftPanel } from './ReplayLeftPanel';
import { openedRecording } from '../../../test/replayFixtures';

describe('ReplayLeftPanel', () => {
  it('shows the totals, the outputs and the flows of the recording', () => {
    render(<ReplayLeftPanel recording={openedRecording()} shownFlows={new Set(['f1', 'f2'])} onToggleFlow={vi.fn()} outputEdits={{}} />);

    expect(screen.getByText('1,200')).toBeInTheDocument();
    expect(screen.getByText('1,190 / 10')).toBeInTheDocument();
    expect(screen.getByText('not recorded')).toBeInTheDocument();
    expect(screen.getByText('12m 40s')).toBeInTheDocument();
    expect(screen.getByText('broker')).toBeInTheDocument();
    expect(screen.getByText('localhost · 5672')).toBeInTheDocument();
    expect(screen.getByText(/Password needed/)).toBeInTheDocument();
    expect(screen.getByLabelText('North')).toBeChecked();
    expect(screen.getByText('700')).toBeInTheDocument();
    expect(screen.queryByText(/GenSynth closed while recording/)).not.toBeInTheDocument();
    // Without onEditOutput (a replay running) the outputs cannot be edited
    expect(screen.queryByRole('button', { name: 'Edit output broker' })).not.toBeInTheDocument();
  });

  it('says which results were not recorded instead of counting them as 0', () => {
    const base = openedRecording();
    const recording = openedRecording({ sent: 0, failed: 23, dropped: 8, header: { ...base.header, results: ['failed', 'dropped'] } });
    render(<ReplayLeftPanel recording={recording} shownFlows={new Set(['f1', 'f2'])} onToggleFlow={vi.fn()} outputEdits={{}} />);

    expect(screen.getByText('not recorded / 23')).toBeInTheDocument();
    expect(screen.getByText('8')).toBeInTheDocument();
  });

  it('warns about a file closed abruptly and counts the dropped messages when recorded', () => {
    const base = openedRecording();
    const recording = openedRecording({
      complete: false,
      dropped: 7,
      header: { ...base.header, results: ['sent', 'failed', 'dropped'] },
    });
    render(<ReplayLeftPanel recording={recording} shownFlows={new Set(['f1'])} onToggleFlow={vi.fn()} outputEdits={{}} />);

    expect(screen.getByText(/GenSynth closed while recording/)).toBeInTheDocument();
    expect(screen.getByText('7')).toBeInTheDocument();
    expect(screen.getByLabelText('South')).not.toBeChecked();
  });

  it('toggles a flow and opens an output', async () => {
    const onToggleFlow = vi.fn();
    const onEditOutput = vi.fn();
    render(<ReplayLeftPanel recording={openedRecording()} shownFlows={new Set(['f1', 'f2'])} onToggleFlow={onToggleFlow}
      outputEdits={{}} onEditOutput={onEditOutput} />);

    await userEvent.click(screen.getByLabelText('South'));
    await userEvent.click(screen.getByRole('button', { name: 'Edit output broker' }));

    expect(onToggleFlow).toHaveBeenCalledWith('f2');
    expect(onEditOutput).toHaveBeenCalledWith('o1');
  });

  it('tells when the password was given and what changed', () => {
    render(<ReplayLeftPanel recording={openedRecording()} shownFlows={new Set(['f1'])} onToggleFlow={vi.fn()}
      outputEdits={{ o1: { host: 'broker.lan', port: 5672, password: 's3cret' } }} />);

    expect(screen.getByText(/Password given/)).toBeInTheDocument();
    expect(screen.queryByText(/Password needed/)).not.toBeInTheDocument();
    expect(screen.getByText('changed from the recording')).toBeInTheDocument();
    expect(screen.getByText('broker.lan · 5672')).toBeInTheDocument();
  });

  it('does not count a password alone as a change', () => {
    render(<ReplayLeftPanel recording={openedRecording()} shownFlows={new Set(['f1'])} onToggleFlow={vi.fn()}
      outputEdits={{ o1: { host: 'localhost', port: 5672, password: 's3cret' } }} />);

    expect(screen.queryByText('changed from the recording')).not.toBeInTheDocument();
  });
});
