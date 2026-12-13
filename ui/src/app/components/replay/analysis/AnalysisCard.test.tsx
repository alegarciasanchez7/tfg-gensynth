import { describe, expect, it } from 'vitest';
import { render, screen } from '@testing-library/react';
import { AnalysisCard, ChartLegend, EmptyChart, TooltipBox } from './AnalysisCard';
import { axisClock, tipRow } from './chartStyle';

describe('AnalysisCard', () => {
  it('shows its title, what it shows, its controls and its content', () => {
    render(
      <AnalysisCard title="Routes" subtitle="point variables" controls={<button type="button">Pick</button>}>
        <EmptyChart>No point variables.</EmptyChart>
      </AnalysisCard>,
    );
    const card = screen.getByRole('region', { name: 'Routes' });
    expect(card).toHaveTextContent('point variables');
    expect(screen.getByRole('button', { name: 'Pick' })).toBeInTheDocument();
    expect(screen.getByText('No point variables.')).toBeInTheDocument();
  });

  it('lists the series of a legend and the values of a tooltip', () => {
    render(
      <>
        <ChartLegend items={[{ label: 'North', color: '#257de0' }, { label: 'failed', color: '#dc3c3d', dashed: true }]} />
        <TooltipBox title="18:30:12" rows={[{ label: 'North', value: '12 msg/s', color: '#257de0' }]} />
      </>,
    );
    expect(screen.getByRole('list', { name: 'Legend' })).toHaveTextContent('Northfailed');
    expect(screen.getByText('12 msg/s').tagName).toBe('STRONG');
  });

  it('reads the row under the pointer only while the tooltip is shown', () => {
    expect(tipRow({ active: true, payload: [{ payload: { t: 1 } }] })).toEqual({ t: 1 });
    expect(tipRow({ active: false, payload: [{ payload: { t: 1 } }] })).toBeNull();
    expect(tipRow({ active: true, payload: [] })).toBeNull();
    expect(axisClock(new Date(2026, 11, 6, 18, 30, 12, 104).getTime())).toBe('18:30:12');
  });
});
