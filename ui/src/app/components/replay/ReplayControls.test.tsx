import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useState } from 'react';
import { ReplayControls } from './ReplayControls';
import { defaultReplayOptions, type ReplayOptions } from '../../core/replayRequest';
import { openedRecording, replayStatus } from '../../../test/replayFixtures';
import type { ReplayStatus } from '../../types';

const recording = openedRecording();

function Harness({ status = null, blocked = null, onChange = vi.fn(), handlers = {} }: {
  status?: ReplayStatus | null;
  blocked?: string | null;
  onChange?: (options: ReplayOptions) => void;
  handlers?: Partial<Record<'onRerun' | 'onPause' | 'onResume' | 'onStop', () => void>>;
}) {
  const [options, setOptions] = useState(() => defaultReplayOptions(recording));
  return (
    <ReplayControls
      recording={recording}
      options={options}
      onChange={(next) => { setOptions(next); onChange(next); }}
      status={status}
      blocked={blocked}
      onRerun={handlers.onRerun ?? vi.fn()}
      onPause={handlers.onPause ?? vi.fn()}
      onResume={handlers.onResume ?? vi.fn()}
      onStop={handlers.onStop ?? vi.fn()}
    />
  );
}

describe('ReplayControls', () => {
  it('chooses the speed, the range, the repeat and what to send', async () => {
    const onChange = vi.fn();
    render(<Harness onChange={onChange} />);

    await userEvent.click(screen.getByRole('button', { name: '×100' }));
    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({ speedMode: 'pace', factor: 100 }));
    await userEvent.click(screen.getByRole('button', { name: 'Max' }));
    expect(screen.getByText('As fast as the outputs take them')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Fixed rate' }));
    fireEvent.change(screen.getByLabelText('Messages per second'), { target: { value: '50' } });
    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({ speedMode: 'rate', rate: 50 }));
    // 1,200 messages at 50 a second
    expect(screen.getByText('24s')).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('From message'), { target: { value: '101' } });
    fireEvent.change(screen.getByLabelText('To message'), { target: { value: '200' } });
    expect(screen.getByText('100 msgs')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'All' }));
    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({ fromN: 1, toN: 1200 }));

    await userEvent.click(screen.getByRole('button', { name: 'N times' }));
    fireEvent.change(screen.getByLabelText('Times'), { target: { value: '5' } });
    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({ repeat: 'times', times: 5 }));
    await userEvent.click(screen.getByRole('button', { name: '∞ Forever' }));
    expect(screen.queryByLabelText('Times')).not.toBeInTheDocument();

    expect(screen.getByLabelText('Sent')).toBeChecked();
    await userEvent.click(screen.getByLabelText('Failed'));
    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({ results: ['sent', 'failed'] }));
    await userEvent.click(screen.getByLabelText('Sent'));
    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({ results: ['failed'] }));
    // Not recorded in this file
    expect(screen.getByLabelText('Dropped')).toBeDisabled();
  });

  it('explains why RERUN cannot start', () => {
    render(<Harness blocked="Tick at least one flow" />);

    expect(screen.getByRole('button', { name: /RERUN/ })).toBeDisabled();
    expect(screen.getByText('Tick at least one flow')).toBeInTheDocument();
  });

  it('runs, pauses, resumes and stops', async () => {
    const handlers = { onRerun: vi.fn(), onPause: vi.fn(), onResume: vi.fn(), onStop: vi.fn() };
    const { rerender } = render(<Harness handlers={handlers} />);
    expect(screen.getByRole('button', { name: 'Pause' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Stop' })).toBeDisabled();
    await userEvent.click(screen.getByRole('button', { name: /RERUN/ }));
    expect(handlers.onRerun).toHaveBeenCalled();

    rerender(<Harness handlers={handlers} status={replayStatus()} />);
    expect(screen.getByRole('button', { name: /RERUN/ })).toBeDisabled();
    expect(screen.getByRole('button', { name: '×10' }).closest('fieldset')).toBeDisabled();
    await userEvent.click(screen.getByRole('button', { name: 'Pause' }));
    expect(handlers.onPause).toHaveBeenCalled();

    rerender(<Harness handlers={handlers} status={replayStatus({ state: 'paused' })} />);
    await userEvent.click(screen.getByRole('button', { name: 'Resume' }));
    await userEvent.click(screen.getByRole('button', { name: 'Stop' }));
    expect(handlers.onResume).toHaveBeenCalled();
    expect(handlers.onStop).toHaveBeenCalled();
  });

  it('shows the progress of the replay', () => {
    const { rerender } = render(<Harness status={replayStatus()} />);

    const progress = screen.getByRole('status', { name: 'Replay progress' });
    expect(progress).toHaveTextContent('REPLAYING');
    expect(progress).toHaveTextContent('Pass 2 of 3');
    expect(progress).toHaveTextContent('#600 of #1,200');
    expect(progress).toHaveTextContent('1,940 msg/s');
    expect(progress).toHaveTextContent('REPLAY_FILES_2026_12_06_19_00_00');

    rerender(<Harness status={replayStatus({ state: 'error', passes: null, failed: 3, error: "Output 'broker' could not open" })} />);
    expect(progress).toHaveTextContent('ERROR');
    expect(progress).toHaveTextContent('Pass 2 (until stopped)');
    expect(progress).toHaveTextContent("Output 'broker' could not open");
    expect(progress).not.toHaveTextContent('msg/s');

    rerender(<Harness status={replayStatus({ state: 'idle' })} />);
    expect(screen.queryByRole('status', { name: 'Replay progress' })).not.toBeInTheDocument();
  });
});
