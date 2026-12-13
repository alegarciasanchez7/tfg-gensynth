import { beforeAll, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ReplayView } from './ReplayView';
import { openedRecording, rabbitConnector, replayAnalysis, replayMessage, replayStatus } from '../../../test/replayFixtures';
import type { GetReplayMessagesCommandPayload, StartReplayCommandPayload } from '../../core/types';
import type { StartReplayResult } from '../../context/actions/replayActions';
import type { ReplayStatus } from '../../types';
import { stubResizeObserver } from '../../../test/chartMocks';

vi.mock('recharts', async (original) => (await import('../../../test/chartMocks')).sizedRecharts(original));
vi.mock('react-leaflet', async () => (await import('../../../test/chartMocks')).plainLeaflet());

beforeAll(stubResizeObserver);

function fetchPage() {
  return vi.fn(async (query: GetReplayMessagesCommandPayload) => {
    const all = Array.from({ length: 50 }, (_, i) => replayMessage(i + 1))
      .filter((m) => !query.flows || query.flows.includes(m.flowId));
    return { offset: query.offset, matched: all.length, messages: all.slice(query.offset, query.offset + query.limit) };
  });
}

function renderView({ status = null, onStart = vi.fn(async (): Promise<StartReplayResult> => ({ ok: true })), onBack = vi.fn() }: {
  status?: ReplayStatus | null;
  onStart?: (request: StartReplayCommandPayload) => Promise<StartReplayResult>;
  onBack?: () => void;
} = {}) {
  const fetch = fetchPage();
  const props = {
    recording: openedRecording(),
    connectors: [rabbitConnector],
    onOpen: vi.fn(),
    onBack,
    fetchPage: fetch,
    fetchAnalysis: vi.fn(async () => replayAnalysis()),
    onStart,
    onPause: vi.fn(),
    onResume: vi.fn(),
    onStop: vi.fn(),
  };
  const view = render(<ReplayView {...props} status={status} />);
  return { ...view, props, fetch, onStart, rerenderWith: (next: ReplayStatus | null) => view.rerender(<ReplayView {...props} status={next} />) };
}

async function givePassword() {
  const dialog = await screen.findByRole('dialog');
  await userEvent.type(within(dialog).getByLabelText(/^Password/), 's3cret');
  await userEvent.click(within(dialog).getByRole('button', { name: 'Save' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
}

describe('ReplayView', () => {
  it('shows the recording, its feed and the message picked', async () => {
    renderView();

    expect(screen.getByText('REPLAY')).toBeInTheDocument();
    await userEvent.click(await screen.findByRole('button', { name: 'Show message 4' }));

    expect(screen.getByRole('complementary', { name: 'Message 4' })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Close message' }));
    expect(screen.queryByRole('complementary', { name: 'Message 4' })).not.toBeInTheDocument();
  });

  it('hides the messages of an unticked flow', async () => {
    const { fetch } = renderView();
    await screen.findByText('Rows 1–35 of 50');

    await userEvent.click(screen.getByLabelText('North'));

    await waitFor(() => expect(fetch).toHaveBeenLastCalledWith({ offset: 0, limit: 200, flows: ['f2'] }));
    expect(await screen.findByText('Rows 1–25 of 25')).toBeInTheDocument();
    await userEvent.click(screen.getByLabelText('North'));
    expect(await screen.findByText('Rows 1–35 of 50')).toBeInTheDocument();
  });

  it('asks for the password not saved, then sends the range again', async () => {
    const { onStart } = renderView();
    await userEvent.click(screen.getByRole('button', { name: '×10' }));
    await userEvent.click(screen.getByLabelText('South'));

    await userEvent.click(screen.getByRole('button', { name: /RERUN/ }));
    // The output of the ticked flows needs its password first; saving it goes on with RERUN
    expect(onStart).not.toHaveBeenCalled();
    await givePassword();

    await waitFor(() => expect(onStart).toHaveBeenCalledWith({
      fromN: 1, toN: 1200, flows: ['f1'], results: ['sent'], speed: 'pace', factor: 10, passes: 1,
      outputs: { o1: { host: 'localhost', port: 5672, password: 's3cret' } },
    }));
    expect(screen.getByText(/Password given/)).toBeInTheDocument();
  });

  it('does not start when the password asked for is cancelled, nor after a later save', async () => {
    const { onStart } = renderView();
    await userEvent.click(screen.getByRole('button', { name: /RERUN/ }));
    await userEvent.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Cancel' }));

    await userEvent.click(screen.getByRole('button', { name: 'Edit output broker' }));
    await givePassword();

    expect(onStart).not.toHaveBeenCalled();
  });

  it('opens the output the Core asks a password for', async () => {
    const onStart = vi.fn(async (): Promise<StartReplayResult> => ({ ok: false, passwordFor: 'o1' }));
    renderView({ onStart });
    await userEvent.click(screen.getByRole('button', { name: 'Edit output broker' }));
    await givePassword();

    await userEvent.click(screen.getByRole('button', { name: /RERUN/ }));

    expect(onStart).toHaveBeenCalled();
    expect(await screen.findByRole('dialog')).toHaveTextContent('Output broker');
  });

  it('sets the range with Shift+click and from the message detail', async () => {
    renderView();
    await userEvent.click(await screen.findByRole('button', { name: 'Show message 4' }));
    const row9 = (await screen.findByRole('button', { name: 'Show message 9' })).closest('tr');
    if (!row9) throw new Error('row 9 not shown');

    fireEvent.click(row9, { shiftKey: true });
    expect(screen.getByLabelText('From message')).toHaveValue(4);
    expect(screen.getByLabelText('To message')).toHaveValue(9);

    await userEvent.click(screen.getByRole('button', { name: 'Range starts here' }));
    expect(screen.getByLabelText('From message')).toHaveValue(4);
    await userEvent.click(screen.getByRole('button', { name: 'Range ends here' }));
    expect(screen.getByLabelText('To message')).toHaveValue(4);
    expect(screen.getByText('1 msgs')).toBeInTheDocument();
  });

  it('keeps the range and the outputs while the replay runs', async () => {
    renderView({ status: replayStatus() });

    expect(screen.queryByRole('button', { name: 'Edit output broker' })).not.toBeInTheDocument();
    expect(screen.getByTestId('replay-playhead')).toBeInTheDocument();
    await userEvent.click(await screen.findByRole('button', { name: 'Show message 4' }));
    expect(screen.queryByRole('button', { name: 'Range starts here' })).not.toBeInTheDocument();
  });

  it('shows the analysis of the flows ticked in its own tab', async () => {
    const { props } = renderView();

    await userEvent.click(screen.getByRole('tab', { name: 'Analysis' }));

    expect(await screen.findByText('1,150 sent · 10 dropped · over 30s', {}, { timeout: 5000 })).toBeInTheDocument();
    expect(props.fetchAnalysis).toHaveBeenCalledWith({ fromN: 1, flows: ['f1', 'f2'] });

    // A flow unticked in the left panel is left out of the analysis too
    await userEvent.click(screen.getByLabelText('North'));
    await waitFor(() => expect(props.fetchAnalysis).toHaveBeenLastCalledWith({ fromN: 1, flows: ['f2'] }));

    await userEvent.click(screen.getByRole('tab', { name: 'Feed' }));
    expect(screen.queryByRole('region', { name: 'Messages per second' })).not.toBeInTheDocument();
  });

  it('goes back to the editor', async () => {
    const onBack = vi.fn();
    renderView({ onBack });

    await userEvent.click(screen.getByRole('button', { name: /Back to editor/ }));

    expect(onBack).toHaveBeenCalled();
  });
});
