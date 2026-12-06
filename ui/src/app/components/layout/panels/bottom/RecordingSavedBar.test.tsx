import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { RecordingSavedBar } from './RecordingSavedBar';
import type { RecordingSaved } from '../../../../types';

const SAVED: RecordingSaved = {
  path: '/home/ana/GenSynth/recordings/planta_2026-12-06_09-05-07.gsrec',
  messages: 12_400,
  sent: 12_000,
  failed: 400,
  dropped: 0,
  durationMs: 185_000,
  bytes: 1536 * 1024,
};

describe('RecordingSavedBar', () => {
  it('shows the file and its totals', () => {
    render(<RecordingSavedBar recording={SAVED} />);

    expect(screen.getByTitle(SAVED.path)).toHaveTextContent('planta_2026-12-06_09-05-07.gsrec');
    expect(screen.getByText('12.4K msgs · 400 failed · 3m 05s · 1.5 MB')).toBeInTheDocument();
    expect(screen.queryByLabelText('Show recording in folder')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('Open recording in replay')).not.toBeInTheDocument();
  });

  it('shows the folder, opens the replay and hides itself', () => {
    const onShowInFolder = vi.fn();
    const onOpenInReplay = vi.fn();
    const onDismiss = vi.fn();
    render(
      <RecordingSavedBar recording={SAVED} onShowInFolder={onShowInFolder} onOpenInReplay={onOpenInReplay} onDismiss={onDismiss} />,
    );

    fireEvent.click(screen.getByLabelText('Show recording in folder'));
    fireEvent.click(screen.getByLabelText('Open recording in replay'));
    fireEvent.click(screen.getByLabelText('Hide recording saved'));

    expect(onShowInFolder).toHaveBeenCalledWith(SAVED.path);
    expect(onOpenInReplay).toHaveBeenCalledWith(SAVED.path);
    expect(onDismiss).toHaveBeenCalled();
  });
});
