import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ReplayMessageDetail } from './ReplayMessageDetail';
import { openedRecording, replayMessage } from '../../../test/replayFixtures';

vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn() } }));

describe('ReplayMessageDetail', () => {
  it('shows where the message went, its exact text and its values', () => {
    const message = replayMessage(10, { values: { temperature: 19, position: { latitude: 36.5, longitude: -6.2 } } });
    render(<ReplayMessageDetail recording={openedRecording()} message={message} onClose={vi.fn()} />);

    expect(screen.getByText('#10')).toBeInTheDocument();
    expect(screen.getByText('failed')).toBeInTheDocument();
    expect(screen.getByText('Stations / South')).toBeInTheDocument();
    expect(screen.getByText('broker (rabbitmq)')).toBeInTheDocument();
    expect(screen.getByText('Broker down')).toBeInTheDocument();
    expect(screen.getByText('+250 ms')).toBeInTheDocument();
    expect(screen.getByText('{"station":"south","reading":10}')).toBeInTheDocument();
    expect(screen.getByText('19')).toBeInTheDocument();
    expect(screen.getByText('point')).toBeInTheDocument();
    expect(screen.getByText('{"latitude":36.5,"longitude":-6.2}')).toBeInTheDocument();
  });

  it('copies the text and closes', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true });
    const onClose = vi.fn();
    render(<ReplayMessageDetail recording={openedRecording()} message={replayMessage(1)} onClose={onClose} />);

    await userEvent.click(screen.getByRole('button', { name: /Copy text/ }));
    await userEvent.click(screen.getByRole('button', { name: 'Close message' }));

    expect(writeText).toHaveBeenCalledWith('{"station":"north","reading":1}');
    expect(onClose).toHaveBeenCalled();
  });

  it('sets the range from the message, when it may change', async () => {
    const onRangeStart = vi.fn();
    const onRangeEnd = vi.fn();
    const { rerender } = render(<ReplayMessageDetail recording={openedRecording()} message={replayMessage(7)} onClose={vi.fn()}
      onRangeStart={onRangeStart} onRangeEnd={onRangeEnd} />);

    await userEvent.click(screen.getByRole('button', { name: 'Range starts here' }));
    await userEvent.click(screen.getByRole('button', { name: 'Range ends here' }));
    expect(onRangeStart).toHaveBeenCalledWith(7);
    expect(onRangeEnd).toHaveBeenCalledWith(7);

    rerender(<ReplayMessageDetail recording={openedRecording()} message={replayMessage(7)} onClose={vi.fn()} />);
    expect(screen.queryByRole('button', { name: 'Range starts here' })).not.toBeInTheDocument();
  });

  it('says when the message could not be generated', () => {
    render(<ReplayMessageDetail recording={openedRecording()} message={replayMessage(2, { text: null, values: {} })} onClose={vi.fn()} />);

    expect(screen.getByText('The message could not be generated.')).toBeInTheDocument();
    expect(screen.getByText('No variables')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Copy text/ })).toBeDisabled();
  });
});
