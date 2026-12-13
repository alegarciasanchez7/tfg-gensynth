import { beforeAll, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import { ReplayRoutes } from './ReplayRoutes';
import { replayAnalysis } from '../../../../test/replayFixtures';
import { stubResizeObserver } from '../../../../test/chartMocks';

vi.mock('recharts', async (original) => (await import('../../../../test/chartMocks')).sizedRecharts(original));
vi.mock('react-leaflet', async () => (await import('../../../../test/chartMocks')).plainLeaflet());

beforeAll(stubResizeObserver);

const flowNames = { f1: 'North', f2: 'South' };
const colors = { f1: '#257de0', f2: '#f47230' };

describe('ReplayRoutes', () => {
  it('draws each geographic route on the map in the colour of its flow', () => {
    render(<ReplayRoutes analysis={replayAnalysis()} flowNames={flowNames} colors={colors} />);

    expect(screen.getByRole('img', { name: 'Map of the routes of North, South' })).toBeInTheDocument();
    const routes = screen.getAllByTestId('route');
    expect(routes.map((route) => route.dataset.color)).toEqual(['#257de0', '#f47230']);
    expect(routes[0].dataset.points).toBe('2');
    expect(screen.getByText(/Up to 2,000 points of each flow/)).toBeInTheDocument();
    expect(screen.getByRole('slider', { name: /up to a share of the messages/ })).toHaveAttribute('aria-valuenow', '100');
  });

  it('shows the routes up to a share of the messages', () => {
    render(<ReplayRoutes analysis={replayAnalysis()} flowNames={flowNames} colors={colors} />);

    const slider = screen.getByRole('slider', { name: /up to a share of the messages/ });
    slider.focus();
    fireEvent.keyDown(slider, { key: 'Home' });

    expect(screen.getByText('Up to 1% of the messages')).toBeInTheDocument();
    expect(screen.getAllByTestId('route')[0].dataset.points).toBe('1');
  });

  it('draws x/y points on a plane, and picks between point variables', () => {
    const base = replayAnalysis();
    const plane = { name: 'grid', flowId: 'f1', geographic: false, count: 3, points: [[1, 2], [2, 3], [3, 5]] as [number, number][] };
    const { container } = render(<ReplayRoutes analysis={{ ...base, points: [...base.points, plane] }} flowNames={flowNames} colors={colors} />);

    fireEvent.click(screen.getByRole('button', { name: 'position' }));
    fireEvent.click(screen.getByRole('option', { name: 'grid' }));

    expect(screen.getByRole('img', { name: 'Plane of the routes of North' })).toBeInTheDocument();
    expect(container.querySelector('.recharts-scatter')).not.toBeNull();
    expect(screen.getByText(/Every point sent/)).toBeInTheDocument();
  });

  it('says when there are no point variables', () => {
    render(<ReplayRoutes analysis={replayAnalysis({ points: [] })} flowNames={flowNames} colors={colors} />);
    expect(screen.getByText('No point variables in these messages.')).toBeInTheDocument();
  });
});
