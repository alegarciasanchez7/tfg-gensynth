import { beforeAll, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { ReplayAnalysisView } from './ReplayAnalysisView';
import { openedRecording, replayAnalysis } from '../../../../test/replayFixtures';
import { stubResizeObserver } from '../../../../test/chartMocks';
import type { GetReplayAnalysisCommandPayload } from '../../../core/types';
import type { ReplayAnalysis } from '../../../types';

vi.mock('recharts', async (original) => (await import('../../../../test/chartMocks')).sizedRecharts(original));
vi.mock('react-leaflet', async () => (await import('../../../../test/chartMocks')).plainLeaflet());

beforeAll(stubResizeObserver);

function renderView({ shownFlows = new Set(['f1', 'f2']), fetchAnalysis = vi.fn(async (_query: GetReplayAnalysisCommandPayload): Promise<ReplayAnalysis | null> => replayAnalysis()) } = {}) {
  const onToggleFlow = vi.fn();
  render(
    <ReplayAnalysisView
      recording={openedRecording()}
      range={{ fromN: 101, toN: 5000 }}
      shownFlows={shownFlows}
      onToggleFlow={onToggleFlow}
      fetchAnalysis={fetchAnalysis}
    />,
  );
  return { fetchAnalysis, onToggleFlow };
}

describe('ReplayAnalysisView', () => {
  it('analyses the whole recording with the flows ticked, and shows its totals and charts', async () => {
    const { fetchAnalysis } = renderView();

    expect(await screen.findByText('1,200')).toBeInTheDocument();
    expect(fetchAnalysis).toHaveBeenCalledWith({ fromN: 1, flows: ['f1', 'f2'] });
    expect(screen.getByText('1,150 sent · 10 dropped · over 30s')).toBeInTheDocument();
    expect(screen.getByText('40 msg/s')).toBeInTheDocument();
    expect(screen.getByText('3.33% · output broker')).toBeInTheDocument();
    expect(screen.getByText('2 · 1')).toBeInTheDocument();
    for (const card of ['Messages per second', 'Variable over time', 'Distribution of values', 'Routes']) {
      expect(screen.getByRole('region', { name: card })).toBeInTheDocument();
    }
  });

  it('analyses the replay range, up to the last message', async () => {
    const { fetchAnalysis } = renderView();
    await screen.findByText('1,200');

    fireEvent.click(screen.getByRole('button', { name: 'Replay range #101–#1,200' }));

    await waitFor(() => expect(fetchAnalysis).toHaveBeenLastCalledWith({ fromN: 101, toN: 1200, flows: ['f1', 'f2'] }));
  });

  it('toggles a flow from its chip', async () => {
    const { onToggleFlow } = renderView();
    await screen.findByText('1,200');

    fireEvent.click(screen.getByRole('button', { name: 'South' }));

    expect(onToggleFlow).toHaveBeenCalledWith('f2');
  });

  it('asks nothing when no flow is ticked', () => {
    const { fetchAnalysis } = renderView({ shownFlows: new Set() });

    expect(screen.getByText(/Tick a flow/)).toBeInTheDocument();
    expect(fetchAnalysis).not.toHaveBeenCalled();
  });

  it('says when the analysis could not be read, or has no messages', async () => {
    renderView({ fetchAnalysis: vi.fn(async () => null) });
    expect(await screen.findByText(/could not be read/)).toBeInTheDocument();
  });

  it('says when the flows sent nothing in the range', async () => {
    renderView({ fetchAnalysis: vi.fn(async () => replayAnalysis({ messages: 0, sent: 0, failed: 0, dropped: 0, failedByOutput: {} })) });
    expect(await screen.findByText('No messages of these flows in this range.')).toBeInTheDocument();
  });
});
