import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ReplayHeader } from './ReplayHeader';
import { openedRecording } from '../../../test/replayFixtures';

describe('ReplayHeader', () => {
  it('shows the recording and its project', () => {
    render(<ReplayHeader recording={openedRecording()} onOpen={vi.fn()} onBack={vi.fn()} />);

    expect(screen.getByText('REPLAY')).toBeInTheDocument();
    expect(screen.getByTitle('/home/me/recordings/weather_2026-12-06_18-30-12.gsrec'))
      .toHaveTextContent('weather_2026-12-06_18-30-12.gsrec');
    expect(screen.getByText('recorded from weather')).toBeInTheDocument();
  });

  it('opens another recording and goes back to the editor', async () => {
    const onOpen = vi.fn();
    const onBack = vi.fn();
    const recording = openedRecording({ header: { ...openedRecording().header, project: null } });
    render(<ReplayHeader recording={recording} onOpen={onOpen} onBack={onBack} />);

    expect(screen.queryByText(/recorded from/)).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: /Open/ }));
    await userEvent.click(screen.getByRole('button', { name: /Back to editor/ }));

    expect(onOpen).toHaveBeenCalledTimes(1);
    expect(onBack).toHaveBeenCalledTimes(1);
  });
});
