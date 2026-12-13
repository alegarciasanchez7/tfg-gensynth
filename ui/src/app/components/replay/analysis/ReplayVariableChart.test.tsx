import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import { ReplayVariableChart } from './ReplayVariableChart';
import { replayAnalysis } from '../../../../test/replayFixtures';

vi.mock('recharts', async (original) => (await import('../../../../test/chartMocks')).sizedRecharts(original));

const flowNames = { f1: 'North', f2: 'South' };
const colors = { f1: '#257de0', f2: '#f47230' };

describe('ReplayVariableChart', () => {
  it('shows the only number variable with its summary and its band', () => {
    const { container } = render(<ReplayVariableChart analysis={replayAnalysis()} flowNames={flowNames} colors={colors} />);

    const summary = screen.getByLabelText('Summary of temperature');
    expect(summary).toHaveTextContent('values700');
    expect(summary).toHaveTextContent('lowest18.5');
    expect(summary).toHaveTextContent('average21.25');
    expect(summary).toHaveTextContent('highest24');
    expect(screen.queryByRole('button', { name: /temperature/ })).not.toBeInTheDocument();
    expect(container.querySelector('.recharts-area')).not.toBeNull();
    expect(container.querySelector('.recharts-line')).not.toBeNull();
  });

  it('joins the averages over the intervals without values', () => {
    // Values in the first and the third interval only: two lone points without the join
    const { container } = render(<ReplayVariableChart analysis={replayAnalysis()} flowNames={flowNames} colors={colors} />);
    const line = container.querySelector('.recharts-line-curve');
    expect(line?.getAttribute('d')).toMatch(/^M[^M]+L[^M]+$/);
  });

  it('picks another variable of another flow', () => {
    const base = replayAnalysis();
    const speed = { ...base.numbers[0], name: 'speed', flowId: 'f2', min: 0, avg: 30, max: 90 };
    render(<ReplayVariableChart analysis={{ ...base, numbers: [base.numbers[0], speed] }} flowNames={flowNames} colors={colors} />);

    fireEvent.click(screen.getByRole('button', { name: /temperature · North/ }));
    fireEvent.click(screen.getByRole('option', { name: 'speed · South' }));

    expect(screen.getByLabelText('Summary of speed · South')).toHaveTextContent('highest90');
  });

  it('says when there are no number variables', () => {
    render(<ReplayVariableChart analysis={replayAnalysis({ numbers: [] })} flowNames={flowNames} colors={colors} />);
    expect(screen.getByText('No number variables in these messages.')).toBeInTheDocument();
  });
});
