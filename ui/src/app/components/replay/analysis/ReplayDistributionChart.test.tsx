import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import { ReplayDistributionChart } from './ReplayDistributionChart';
import { replayAnalysis } from '../../../../test/replayFixtures';

vi.mock('recharts', async (original) => (await import('../../../../test/chartMocks')).sizedRecharts(original));

const flowNames = { f1: 'North', f2: 'South' };
const colors = { f1: '#257de0', f2: '#f47230' };

describe('ReplayDistributionChart', () => {
  it('starts with the histogram of the first number variable', () => {
    const { container } = render(<ReplayDistributionChart analysis={replayAnalysis()} flowNames={flowNames} colors={colors} />);

    expect(screen.getByRole('img', { name: 'Histogram of temperature · North' })).toBeInTheDocument();
    expect(container.querySelectorAll('.recharts-bar-rectangle')).toHaveLength(2);
    expect(screen.queryByText(/taken evenly/)).not.toBeInTheDocument();
  });

  it('counts the values of a text variable, with the rest as other values', () => {
    const { container } = render(<ReplayDistributionChart analysis={replayAnalysis()} flowNames={flowNames} colors={colors} />);

    fireEvent.click(screen.getByRole('button', { name: /temperature · North/ }));
    fireEvent.click(screen.getByRole('option', { name: 'state · South' }));

    expect(screen.getByRole('img', { name: 'Counts of the values of state · South' })).toBeInTheDocument();
    expect(container.querySelectorAll('.recharts-bar-rectangle')).toHaveLength(3);
    expect(screen.getByText('other values')).toBeInTheDocument();
  });

  it('says when the histogram comes from a sample', () => {
    const base = replayAnalysis();
    const big = { ...base.numbers[0], count: 3_000_000, histogram: { ...base.numbers[0].histogram, sampled: true } };
    render(<ReplayDistributionChart analysis={{ ...base, numbers: [big], categories: [] }} flowNames={flowNames} colors={colors} />);

    expect(screen.getByText('Drawn from 100,000 of its 3,000,000 values, taken evenly.')).toBeInTheDocument();
  });

  it('says when no variable can be drawn', () => {
    render(<ReplayDistributionChart analysis={replayAnalysis({ numbers: [], categories: [] })} flowNames={flowNames} colors={colors} />);
    expect(screen.getByText(/No number, list, boolean or text variables/)).toBeInTheDocument();
  });
});
