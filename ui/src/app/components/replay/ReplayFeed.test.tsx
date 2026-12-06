import { beforeEach, describe, expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { FEED_COLUMNS_KEY, FEED_PAGE_SIZE, ReplayFeed } from './ReplayFeed';
import { openedRecording, replayMessage } from '../../../test/replayFixtures';
import type { GetReplayMessagesCommandPayload } from '../../core/types';

const TOTAL = 1200;

/** A Core that serves TOTAL messages and applies the flow and result filters. */
function fakeCore() {
  return vi.fn(async (query: GetReplayMessagesCommandPayload) => {
    const all = Array.from({ length: TOTAL }, (_, i) => replayMessage(i + 1))
      .filter((m) => !query.flows || query.flows.includes(m.flowId))
      .filter((m) => !query.results || query.results.includes(m.result))
      .filter((m) => !query.text || (m.text ?? '').includes(query.text));
    return { offset: query.offset, matched: all.length, messages: all.slice(query.offset, query.offset + query.limit) };
  });
}

function renderFeed(fetchPage = fakeCore(), shownFlows = new Set(['f1', 'f2']), onSelect = vi.fn()) {
  const view = render(
    <ReplayFeed recording={openedRecording()} shownFlows={shownFlows} selectedN={null} onSelect={onSelect} fetchPage={fetchPage} />,
  );
  return { ...view, fetchPage, onSelect };
}

describe('ReplayFeed', () => {
  beforeEach(() => {
    localStorage.removeItem(FEED_COLUMNS_KEY);
  });

  it('reads the first page and renders only the rows in view', async () => {
    const { fetchPage } = renderFeed();

    expect(await screen.findByText('Rows 1–35 of 1,200')).toBeInTheDocument();
    expect(fetchPage).toHaveBeenCalledWith({ offset: 0, limit: FEED_PAGE_SIZE });
    expect(screen.getByRole('button', { name: 'Show message 1' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Show message 100' })).not.toBeInTheDocument();
    // Names instead of ids, the gap and the result
    const firstRow = screen.getByRole('button', { name: 'Show message 1' }).closest('tr') as HTMLElement;
    expect(within(firstRow).getByText('North')).toBeInTheDocument();
    expect(within(firstRow).getByText('broker')).toBeInTheDocument();
    expect(within(firstRow).getByText('+0 ms')).toBeInTheDocument();
    expect(within(firstRow).getByText('sent')).toBeInTheDocument();
  });

  it('reads the pages of the rows scrolled into view', async () => {
    const { fetchPage } = renderFeed();
    await screen.findByText('Rows 1–35 of 1,200');

    const viewport = screen.getByTestId('replay-feed-viewport');
    act(() => {
      viewport.scrollTop = 24 * 500;
      fireEvent.scroll(viewport);
    });

    await waitFor(() => expect(fetchPage).toHaveBeenCalledWith({ offset: 400, limit: FEED_PAGE_SIZE }));
    expect(await screen.findByRole('button', { name: 'Show message 500' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Show message 1' })).not.toBeInTheDocument();
  });

  it('filters by flow, result and text', async () => {
    const { fetchPage, rerender, onSelect } = renderFeed();
    await screen.findByText('Rows 1–35 of 1,200');

    rerender(<ReplayFeed recording={openedRecording()} shownFlows={new Set(['f2'])} selectedN={null} onSelect={onSelect} fetchPage={fetchPage} />);
    expect(await screen.findByText('Rows 1–35 of 600')).toBeInTheDocument();
    expect(fetchPage).toHaveBeenLastCalledWith({ offset: 0, limit: FEED_PAGE_SIZE, flows: ['f2'] });

    await userEvent.selectOptions(screen.getByLabelText('Result'), 'failed');
    expect(await screen.findByText('Rows 1–35 of 120')).toBeInTheDocument();
    expect(screen.getByText('(1,200 in the recording)')).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('Find in messages'), { target: { value: ' "reading":20} ' } });
    await waitFor(() => expect(fetchPage).toHaveBeenLastCalledWith(
      { offset: 0, limit: FEED_PAGE_SIZE, flows: ['f2'], results: ['failed'], text: '"reading":20}' }));
    expect(await screen.findByText('Rows 1–1 of 1')).toBeInTheDocument();
  });

  it('asks for nothing when no flow is ticked', async () => {
    const { fetchPage } = renderFeed(fakeCore(), new Set());

    expect(await screen.findByText('No flow is ticked')).toBeInTheDocument();
    expect(fetchPage).not.toHaveBeenCalled();
  });

  it('shows a message when its row is clicked', async () => {
    const { onSelect } = renderFeed();
    await screen.findByText('Rows 1–35 of 1,200');

    await userEvent.click(screen.getByRole('button', { name: 'Show message 3' }));

    expect(onSelect).toHaveBeenCalledWith(expect.objectContaining({ n: 3 }));
  });

  it('sets the range with Shift+click and dims the rows outside it', async () => {
    const onSelect = vi.fn();
    const onRangeTo = vi.fn();
    render(
      <ReplayFeed recording={openedRecording()} shownFlows={new Set(['f1', 'f2'])} selectedN={2} onSelect={onSelect}
        onRangeTo={onRangeTo} range={{ fromN: 2, toN: 5 }} fetchPage={fakeCore()} />,
    );
    const row = (n: number) => screen.getByRole('button', { name: `Show message ${n}` }).closest('tr') as HTMLElement;
    await screen.findByText('Rows 1–35 of 1,200');

    fireEvent.click(row(7), { shiftKey: true });
    fireEvent.click(row(8));

    expect(onRangeTo).toHaveBeenCalledWith(expect.objectContaining({ n: 7 }));
    expect(onSelect).toHaveBeenCalledWith(expect.objectContaining({ n: 8 }));
    expect(onSelect).not.toHaveBeenCalledWith(expect.objectContaining({ n: 7 }));
    expect(row(1)).toHaveClass('opacity-45');
    expect(row(3)).not.toHaveClass('opacity-45');
    expect(row(6)).toHaveClass('opacity-45');
    expect(screen.getByText(/Shift\+click a row/)).toBeInTheDocument();
  });

  it('hides a column and remembers it on this device', async () => {
    renderFeed();
    await screen.findByText('Rows 1–35 of 1,200');
    expect(screen.getByRole('columnheader', { name: 'Tick' })).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Tick' }));

    expect(screen.queryByRole('columnheader', { name: 'Tick' })).not.toBeInTheDocument();
    expect(JSON.parse(localStorage.getItem(FEED_COLUMNS_KEY) ?? '{}')).toMatchObject({ tick: false });
  });

  it('keeps the rows it could not read for later', async () => {
    const fetchPage = vi.fn().mockResolvedValueOnce(null);
    renderFeed(fetchPage);

    expect(await screen.findByText('Loading…')).toBeInTheDocument();
    expect(fetchPage).toHaveBeenCalledTimes(1);
  });
});
