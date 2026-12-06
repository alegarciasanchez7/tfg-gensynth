import { describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ReplayView } from './ReplayView';
import { openedRecording, replayMessage } from '../../../test/replayFixtures';
import type { GetReplayMessagesCommandPayload } from '../../core/types';

function fetchPage() {
  return vi.fn(async (query: GetReplayMessagesCommandPayload) => {
    const all = Array.from({ length: 50 }, (_, i) => replayMessage(i + 1))
      .filter((m) => !query.flows || query.flows.includes(m.flowId));
    return { offset: query.offset, matched: all.length, messages: all.slice(query.offset, query.offset + query.limit) };
  });
}

describe('ReplayView', () => {
  it('shows the recording, its feed and the message picked', async () => {
    const fetch = fetchPage();
    render(<ReplayView recording={openedRecording()} onOpen={vi.fn()} onBack={vi.fn()} fetchPage={fetch} />);

    expect(screen.getByText('REPLAY')).toBeInTheDocument();
    await userEvent.click(await screen.findByRole('button', { name: 'Show message 4' }));

    expect(screen.getByRole('complementary', { name: 'Message 4' })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Close message' }));
    expect(screen.queryByRole('complementary', { name: 'Message 4' })).not.toBeInTheDocument();
  });

  it('hides the messages of an unticked flow', async () => {
    const fetch = fetchPage();
    render(<ReplayView recording={openedRecording()} onOpen={vi.fn()} onBack={vi.fn()} fetchPage={fetch} />);
    await screen.findByText('Rows 1–35 of 50');

    await userEvent.click(screen.getByLabelText('North'));

    await waitFor(() => expect(fetch).toHaveBeenLastCalledWith({ offset: 0, limit: 200, flows: ['f2'] }));
    expect(await screen.findByText('Rows 1–25 of 25')).toBeInTheDocument();
    await userEvent.click(screen.getByLabelText('North'));
    expect(await screen.findByText('Rows 1–35 of 50')).toBeInTheDocument();
  });

  it('goes back to the editor', async () => {
    const onBack = vi.fn();
    render(<ReplayView recording={openedRecording()} onOpen={vi.fn()} onBack={onBack} fetchPage={fetchPage()} />);

    await userEvent.click(screen.getByRole('button', { name: /Back to editor/ }));

    expect(onBack).toHaveBeenCalled();
  });
});
