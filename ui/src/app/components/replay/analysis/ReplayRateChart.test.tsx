import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import { ReplayRateChart } from './ReplayRateChart';
import { replayAnalysis } from '../../../../test/replayFixtures';

vi.mock('recharts', async (original) => (await import('../../../../test/chartMocks')).sizedRecharts(original));

const flowNames = { f1: 'North', f2: 'South' };
const colors = { f1: '#257de0', f2: '#f47230' };

describe('ReplayRateChart', () => {
  it('draws a line per flow and the failed ones, with their legend', () => {
    const { container } = render(<ReplayRateChart analysis={replayAnalysis()} flowNames={flowNames} colors={colors} />);

    expect(screen.getByRole('region', { name: 'Messages per second' })).toHaveTextContent('per flow · 10 s intervals');
    expect(screen.getByRole('list', { name: 'Legend' })).toHaveTextContent('NorthSouthfailed');
    expect(screen.getByRole('img', { name: /40 msg\/s on average, peak 52\.5 msg\/s/ })).toBeInTheDocument();
    expect(container.querySelectorAll('.recharts-line')).toHaveLength(3);
  });

  it('marks the only point of a recording shorter than one interval', () => {
    const analysis = replayAnalysis({ rate: { startMs: 0, binMs: 1000, flows: [{ flowId: 'f1', counts: [7] }], failed: [1] } });
    const { container } = render(<ReplayRateChart analysis={analysis} flowNames={flowNames} colors={colors} />);
    expect(container.querySelectorAll('.recharts-line-dot').length).toBeGreaterThan(0);
  });

  it('leaves out the failed line and the legend when one flow sent everything', () => {
    const analysis = replayAnalysis({
      failed: 0,
      rate: { startMs: 0, binMs: 500, flows: [{ flowId: 'f1', counts: [1, 2] }], failed: [0, 0] },
    });
    const { container } = render(<ReplayRateChart analysis={analysis} flowNames={flowNames} colors={colors} />);

    expect(screen.queryByRole('list', { name: 'Legend' })).not.toBeInTheDocument();
    expect(container.querySelectorAll('.recharts-line')).toHaveLength(1);
    expect(screen.getByText(/0\.5 s intervals/)).toBeInTheDocument();
  });
});
