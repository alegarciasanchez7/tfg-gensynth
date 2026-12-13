import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import { LazyReplayView } from './LazyReplayView';
import { openedRecording } from '../../../test/replayFixtures';

describe('LazyReplayView', () => {
  it('loads the replay mode on first use', async () => {
    render(
      <LazyReplayView
        recording={openedRecording()}
        status={null}
        connectors={[]}
        onOpen={vi.fn()}
        onBack={vi.fn()}
        fetchPage={vi.fn(async () => null)}
        fetchAnalysis={vi.fn(async () => null)}
        onStart={vi.fn(async () => ({ ok: true as const }))}
        onPause={vi.fn()}
        onResume={vi.fn()}
        onStop={vi.fn()}
      />,
    );

    expect(await screen.findByText('REPLAY', {}, { timeout: 5000 })).toBeInTheDocument();
  });
});
