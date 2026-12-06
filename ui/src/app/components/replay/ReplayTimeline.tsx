import { useRef, useState, type PointerEvent } from 'react';
import type { RecordingOpened } from '../../types';
import { fractionOfMessage, messageAtFraction } from '../../core/replayTimeline';
import { formatClock, formatInteger } from '../../core/replayFormat';

interface ReplayTimelineProps {
  recording: RecordingOpened;
  fromN: number;
  toN: number;
  onRangeChange: (fromN: number, toN: number) => void;
  /** Message being sent by the replay, or null when none runs. */
  currentN: number | null;
  /** The range cannot change while the replay runs. */
  locked: boolean;
}

const MONO = { fontFamily: 'JetBrains Mono, monospace' };
const WIDTH = 1000;
const HEIGHT = 56;
/** Distance, in pixels of the screen, at which a press grabs an edge of the range. */
const EDGE_GRAB_PX = 8;
const LABELS = 5;

type Drag = { edge: 'from' | 'to' } | { anchor: number };

/**
 * Timeline of the replay mode: the messages of the recording over time (failed ones in red),
 * the range to send (drag its edges, or drag across the bars for a new one) and the message
 * being sent.
 */
export function ReplayTimeline({ recording, fromN, toN, onRangeChange, currentN, locked }: Readonly<ReplayTimelineProps>) {
  const { timeline } = recording;
  const bins = timeline.total.length;
  const highest = Math.max(1, ...timeline.total);
  const svgRef = useRef<SVGSVGElement>(null);
  const [drag, setDrag] = useState<Drag | null>(null);

  const left = fractionOfMessage(timeline, fromN) * WIDTH;
  const right = fractionOfMessage(timeline, toN) * WIDTH;
  const barWidth = bins > 0 ? WIDTH / bins : WIDTH;

  const fractionAt = (event: PointerEvent): number => {
    const box = svgRef.current?.getBoundingClientRect();
    if (!box || box.width === 0) return 0;
    return Math.min(Math.max((event.clientX - box.left) / box.width, 0), 1);
  };

  const moveTo = (current: Drag, fraction: number) => {
    const n = messageAtFraction(timeline, fraction);
    if ('edge' in current) {
      if (current.edge === 'from') onRangeChange(Math.min(n, toN), toN);
      else onRangeChange(fromN, Math.max(n, fromN));
    } else {
      onRangeChange(Math.min(current.anchor, n), Math.max(current.anchor, n));
    }
  };

  const onPointerDown = (event: PointerEvent<SVGSVGElement>) => {
    if (locked || recording.messages === 0) return;
    const box = svgRef.current?.getBoundingClientRect();
    const fraction = fractionAt(event);
    const pixels = (box?.width ?? WIDTH) / WIDTH;
    const nearFrom = Math.abs(fraction * WIDTH - left) * pixels <= EDGE_GRAB_PX;
    const nearTo = Math.abs(fraction * WIDTH - right) * pixels <= EDGE_GRAB_PX;
    let next: Drag;
    if (nearTo) next = { edge: 'to' };
    else if (nearFrom) next = { edge: 'from' };
    else next = { anchor: messageAtFraction(timeline, fraction) };
    setDrag(next);
    event.currentTarget.setPointerCapture?.(event.pointerId);
    moveTo(next, fraction);
  };

  const onPointerMove = (event: PointerEvent<SVGSVGElement>) => {
    if (drag) moveTo(drag, fractionAt(event));
  };

  const endDrag = () => setDrag(null);

  const playhead = currentN !== null && currentN > 0 ? fractionOfMessage(timeline, currentN) * WIDTH : null;
  const labels = Array.from({ length: LABELS }, (_, i) => timeline.startMs + (i / (LABELS - 1)) * bins * timeline.binMs);

  return (
    <section className="px-3 pt-2 pb-1.5 border-b border-[var(--c-br2)] shrink-0" style={MONO} aria-label="Timeline">
      <div className="flex flex-wrap items-center gap-3 mb-1 text-[9px] text-[var(--c-tx4)]">
        <span className="font-bold tracking-[0.2em] uppercase text-[var(--c-tx5)]">Timeline</span>
        <span className="flex items-center gap-1"><span className="inline-block w-2 h-2 bg-cyan-500" />in range</span>
        <span className="flex items-center gap-1"><span className="inline-block w-2 h-2 bg-[var(--c-br3)]" />outside</span>
        <span className="flex items-center gap-1"><span className="inline-block w-2 h-2 bg-red-500" />failed</span>
        {playhead !== null && (
          <span className="flex items-center gap-1"><span className="inline-block w-0.5 h-2.5 bg-red-700" />sending #{formatInteger(currentN ?? 0)}</span>
        )}
        <span className="ml-auto">{locked ? 'The range is kept while the replay runs' : 'Drag the edges, or across the bars, to change the range'}</span>
      </div>
      <svg
        ref={svgRef}
        role="img"
        aria-label={`Messages over time; the range goes from message ${fromN} to ${toN}`}
        viewBox={`0 0 ${WIDTH} ${HEIGHT}`}
        preserveAspectRatio="none"
        className={`block w-full h-14 select-none touch-none ${locked ? '' : 'cursor-ew-resize'}`}
        onPointerDown={onPointerDown}
        onPointerMove={onPointerMove}
        onPointerUp={endDrag}
        onPointerCancel={endDrag}
        data-testid="replay-timeline"
      >
        <rect x={left} y={0} width={Math.max(right - left, 1)} height={HEIGHT} className="fill-cyan-500/10" />
        {timeline.total.map((total, i) => {
          const height = (total / highest) * (HEIGHT - 6);
          const failed = (timeline.failed[i] / highest) * (HEIGHT - 6);
          const middle = (i + 0.5) * barWidth;
          const inRange = middle >= left - barWidth / 2 && middle <= right + barWidth / 2;
          return (
            // Bars of a recording never move or reorder: their start time is their identity
            <g key={timeline.startMs + i * timeline.binMs}>
              <rect x={i * barWidth + 0.3} y={HEIGHT - height} width={Math.max(barWidth - 0.6, 0.5)} height={height}
                className={inRange ? 'fill-cyan-500' : 'fill-[var(--c-br3)]'} />
              {failed > 0 && (
                <rect x={i * barWidth + 0.3} y={HEIGHT - failed} width={Math.max(barWidth - 0.6, 0.5)} height={failed} className="fill-red-500" />
              )}
            </g>
          );
        })}
        <rect x={left - 1} y={0} width={2} height={HEIGHT} className="fill-cyan-700" />
        <rect x={right - 1} y={0} width={2} height={HEIGHT} className="fill-cyan-700" />
        {playhead !== null && <rect x={playhead - 1} y={0} width={2} height={HEIGHT} className="fill-red-700" data-testid="replay-playhead" />}
      </svg>
      <div className="flex justify-between mt-0.5 text-[9px] text-[var(--c-tx4)]">
        {labels.map((time) => <span key={time}>{formatClock(time)}</span>)}
      </div>
    </section>
  );
}
