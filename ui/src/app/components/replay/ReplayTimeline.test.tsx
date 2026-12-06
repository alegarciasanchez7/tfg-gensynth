import { describe, expect, it, vi, beforeEach } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import { ReplayTimeline } from './ReplayTimeline';
import { openedRecording } from '../../../test/replayFixtures';

// Four intervals: 2, 0, 4 and 2 messages (8 in all), shown 400 px wide
const recording = openedRecording({
  messages: 8,
  timeline: { startMs: 0, binMs: 1_000, total: [2, 0, 4, 2], failed: [0, 0, 1, 0] },
});

function svg() {
  return screen.getByTestId('replay-timeline');
}

beforeEach(() => {
  vi.spyOn(SVGElement.prototype, 'getBoundingClientRect').mockReturnValue({
    left: 0, top: 0, width: 400, height: 56, right: 400, bottom: 56, x: 0, y: 0, toJSON: () => ({}),
  } as DOMRect);
});

describe('ReplayTimeline', () => {
  it('draws a bar per interval with its failed messages, the range and the message being sent', () => {
    render(<ReplayTimeline recording={recording} fromN={3} toN={6} onRangeChange={vi.fn()} currentN={4} locked />);

    expect(svg()).toHaveAccessibleName('Messages over time; the range goes from message 3 to 6');
    expect(svg().querySelectorAll('g')).toHaveLength(4);
    expect(svg().querySelectorAll('rect.fill-red-500')).toHaveLength(1);
    expect(svg().querySelectorAll('g rect.fill-cyan-500')).toHaveLength(1);
    expect(screen.getByTestId('replay-playhead')).toBeInTheDocument();
    expect(screen.getByText('sending #4')).toBeInTheDocument();
    expect(screen.getByText('The range is kept while the replay runs')).toBeInTheDocument();
  });

  it('drags across the bars for a new range', () => {
    const onRangeChange = vi.fn();
    render(<ReplayTimeline recording={recording} fromN={1} toN={8} onRangeChange={onRangeChange} currentN={null} locked={false} />);

    // From the middle of the third interval (messages 3-6: #4 is there) to the middle of the last one (#7)
    fireEvent.pointerDown(svg(), { clientX: 250, pointerId: 1 });
    fireEvent.pointerMove(svg(), { clientX: 350, pointerId: 1 });
    fireEvent.pointerUp(svg(), { pointerId: 1 });

    expect(onRangeChange).toHaveBeenNthCalledWith(1, 4, 4);
    expect(onRangeChange).toHaveBeenLastCalledWith(4, 7);
    expect(screen.queryByTestId('replay-playhead')).not.toBeInTheDocument();
  });

  it('drags an edge of the range', () => {
    const onRangeChange = vi.fn();
    // The range ends at message 8, drawn at 3.75 / 4 of the width: 375 px
    render(<ReplayTimeline recording={recording} fromN={1} toN={8} onRangeChange={onRangeChange} currentN={null} locked={false} />);

    fireEvent.pointerDown(svg(), { clientX: 372, pointerId: 1 });
    fireEvent.pointerMove(svg(), { clientX: 260, pointerId: 1 });

    expect(onRangeChange).toHaveBeenLastCalledWith(1, 5);
  });

  it('keeps the range while the replay runs', () => {
    const onRangeChange = vi.fn();
    render(<ReplayTimeline recording={recording} fromN={1} toN={8} onRangeChange={onRangeChange} currentN={2} locked />);

    fireEvent.pointerDown(svg(), { clientX: 100, pointerId: 1 });

    expect(onRangeChange).not.toHaveBeenCalled();
  });
});
