import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { ChevronRight, Search } from 'lucide-react';
import type { RecordingOpened, RecordingResult, ReplayMessage } from '../../types';
import type { GetReplayMessagesCommandPayload, ReplayMessagesResponsePayload } from '../../core/types';
import { Input } from '../ui/input';
import { useVirtualRows } from './useVirtualRows';
import { formatClock, formatGap, formatInteger } from '../../core/replayFormat';

/** Rows asked to the Core at once. */
export const FEED_PAGE_SIZE = 200;
/** Height of a row of the feed, in pixels. */
const ROW_HEIGHT = 24;
/** Wait after the last key before searching. */
const SEARCH_DELAY_MS = 300;
/** Where the chosen columns are kept on this device. */
export const FEED_COLUMNS_KEY = 'gensynth-replay-columns';

export type FeedColumn = 'n' | 'time' | 'gap' | 'tick' | 'group' | 'flow' | 'output' | 'result' | 'text';

const COLUMNS: { key: FeedColumn; label: string; width?: string }[] = [
  { key: 'n', label: '#', width: '72px' },
  { key: 'time', label: 'Timestamp', width: '104px' },
  { key: 'gap', label: 'Δt', width: '76px' },
  { key: 'tick', label: 'Tick', width: '56px' },
  { key: 'group', label: 'Group', width: '110px' },
  { key: 'flow', label: 'Flow', width: '120px' },
  { key: 'output', label: 'Output', width: '110px' },
  { key: 'result', label: 'Result', width: '68px' },
  { key: 'text', label: 'Message' },
];

const ALL_COLUMNS: Record<FeedColumn, boolean> = {
  n: true, time: true, gap: true, tick: true, group: false, flow: true, output: true, result: true, text: true,
};

const RESULT_FILTERS: { value: '' | RecordingResult; label: string }[] = [
  { value: '', label: 'All results' },
  { value: 'sent', label: 'Sent' },
  { value: 'failed', label: 'Failed' },
  { value: 'dropped', label: 'Dropped' },
];

const RESULT_CLASS: Record<RecordingResult, string> = {
  sent: 'text-emerald-600 dark:text-emerald-400',
  failed: 'text-red-600 dark:text-red-400',
  dropped: 'text-amber-600 dark:text-amber-400',
};

const MONO = { fontFamily: 'JetBrains Mono, monospace' };

/** The rows read from the Core for one set of filters ({@code key}). */
interface LoadedRows {
  key: string;
  /** How many messages pass the filters; null until the first page arrives. */
  matched: number | null;
  /** Rows read, by page. */
  pages: ReadonlyMap<number, ReplayMessage[]>;
}

const EMPTY_PAGES: ReadonlyMap<number, ReplayMessage[]> = new Map();

function readColumns(): Record<FeedColumn, boolean> {
  if (typeof localStorage === 'undefined') return ALL_COLUMNS;
  try {
    const stored = JSON.parse(localStorage.getItem(FEED_COLUMNS_KEY) ?? 'null') as Partial<Record<FeedColumn, boolean>> | null;
    return stored && typeof stored === 'object' ? { ...ALL_COLUMNS, ...stored } : ALL_COLUMNS;
  } catch {
    return ALL_COLUMNS;
  }
}

interface ReplayFeedProps {
  recording: RecordingOpened;
  /** Flows whose messages are shown. */
  shownFlows: ReadonlySet<string>;
  /** Order of the message shown in the detail, or null. */
  selectedN: number | null;
  onSelect: (message: ReplayMessage) => void;
  /** Shift+click: the range goes from the selected message to this one. */
  onRangeTo?: (message: ReplayMessage) => void;
  /** Messages outside the range are dimmed. */
  range?: { fromN: number; toN: number };
  /** Reads a page of messages from the Core; null when it could not be read. */
  fetchPage: (query: GetReplayMessagesCommandPayload) => Promise<ReplayMessagesResponsePayload | null>;
}

/**
 * The messages of the recording, in order. Only the rows in view are rendered and read from the
 * Core, page by page, so a recording of millions of messages scrolls like a short one.
 */
export function ReplayFeed({ recording, shownFlows, selectedN, onSelect, onRangeTo, range, fetchPage }: Readonly<ReplayFeedProps>) {
  const [columns, setColumns] = useState<Record<FeedColumn, boolean>>(readColumns);
  const [search, setSearch] = useState('');
  const [text, setText] = useState('');
  const [result, setResult] = useState<'' | RecordingResult>('');
  // What was read for one set of filters: rows read for older filters are ignored
  const [loaded, setLoaded] = useState<LoadedRows>({ key: '', matched: null, pages: new Map() });
  const requested = useRef(new Set<number>());
  const currentKey = useRef('');
  const viewportRef = useRef<HTMLDivElement>(null);

  const names = useMemo(() => ({
    group: new Map(recording.header.groups.map((group) => [group.id, group.name])),
    flow: new Map(recording.flows.map((flow) => [flow.id, flow.name])),
    output: new Map(recording.header.outputs.map((output) => [output.id, output.name])),
    technology: new Map(recording.header.outputs.map((output) => [output.id, output.technology])),
  }), [recording]);

  // All flows ticked: no flow filter. None ticked: nothing to ask for.
  const allFlowsShown = recording.flows.every((flow) => shownFlows.has(flow.id));
  const flowFilter = useMemo(
    () => (allFlowsShown ? undefined : [...shownFlows].sort((a, b) => a.localeCompare(b))),
    [allFlowsShown, shownFlows],
  );
  const noFlows = flowFilter !== undefined && flowFilter.length === 0;
  const filterKey = JSON.stringify([recording.path, flowFilter, result, text]);

  useEffect(() => {
    const timer = setTimeout(() => setText(search.trim()), SEARCH_DELAY_MS);
    return () => clearTimeout(timer);
  }, [search]);

  const loadPage = useCallback((page: number, key: string) => {
    requested.current.add(page);
    fetchPage({
      offset: page * FEED_PAGE_SIZE,
      limit: FEED_PAGE_SIZE,
      ...(flowFilter ? { flows: flowFilter } : {}),
      ...(result ? { results: [result] } : {}),
      ...(text ? { text } : {}),
    }).then((response) => {
      if (key !== currentKey.current) return;
      if (!response) {
        // Asked again when the rows come back into view
        requested.current.delete(page);
        return;
      }
      setLoaded((previous) => ({
        key,
        matched: response.matched,
        pages: new Map(previous.key === key ? previous.pages : []).set(page, response.messages),
      }));
    }, () => requested.current.delete(page));
  }, [fetchPage, flowFilter, result, text]);

  // New filters: start again from the top
  useEffect(() => {
    currentKey.current = filterKey;
    requested.current = new Set();
    viewportRef.current?.scrollTo?.({ top: 0 });
    if (!noFlows) {
      loadPage(0, filterKey);
    }
  }, [filterKey, noFlows, loadPage]);

  const current = loaded.key === filterKey;
  const pages = current ? loaded.pages : EMPTY_PAGES;
  let matched: number | null = current ? loaded.matched : null;
  if (noFlows) matched = 0;
  const rowCount = matched ?? 0;
  const { start, end, totalHeight, offsetTop, onScroll } = useVirtualRows(viewportRef, rowCount, ROW_HEIGHT);

  useEffect(() => {
    if (matched === null || matched === 0) return;
    const lastPage = Math.floor(Math.max(start, end - 1) / FEED_PAGE_SIZE);
    for (let page = Math.floor(start / FEED_PAGE_SIZE); page <= lastPage; page++) {
      if (!requested.current.has(page)) {
        loadPage(page, filterKey);
      }
    }
  }, [start, end, matched, loadPage, filterKey]);

  const toggleColumn = (key: FeedColumn) => {
    setColumns((previous) => {
      const next = { ...previous, [key]: !previous[key] };
      if (typeof localStorage !== 'undefined') localStorage.setItem(FEED_COLUMNS_KEY, JSON.stringify(next));
      return next;
    });
  };

  const visibleColumns = COLUMNS.filter((column) => columns[column.key]);
  const cell = (message: ReplayMessage, key: FeedColumn) => {
    switch (key) {
      case 'n': return formatInteger(message.n);
      case 'time': return formatClock(message.t);
      case 'gap': return formatGap(message.dt);
      case 'tick': return formatInteger(message.tick);
      case 'group': return names.group.get(message.groupId) ?? message.groupId;
      case 'flow': return names.flow.get(message.flowId) ?? message.flowId;
      case 'output': return names.output.get(message.outputId) ?? message.outputId;
      case 'result': return <span className={`uppercase text-[9px] font-bold ${RESULT_CLASS[message.result]}`}>{message.result}</span>;
      case 'text': return message.text ?? <span className="italic text-[var(--c-tx5)]">not generated</span>;
    }
  };

  const rows: { index: number; message: ReplayMessage | undefined }[] = [];
  for (let index = start; index < end; index++) {
    rows.push({ index, message: pages.get(Math.floor(index / FEED_PAGE_SIZE))?.[index % FEED_PAGE_SIZE] });
  }

  let summary: string;
  if (noFlows) summary = 'No flow is ticked';
  else if (matched === null) summary = 'Loading…';
  else if (matched === 0) summary = 'No messages match';
  else summary = `Rows ${formatInteger(start + 1)}–${formatInteger(Math.min(end, matched))} of ${formatInteger(matched)}`;

  return (
    <section className="flex flex-col flex-1 min-h-0 min-w-0" style={MONO} aria-label="Replay feed">
      <div className="flex flex-wrap items-center gap-1.5 px-3 py-2 border-b border-[var(--c-br2)] shrink-0">
        <span className="text-[9px] font-bold tracking-[0.2em] uppercase text-[var(--c-tx5)] mr-1">Columns</span>
        {COLUMNS.map((column) => (
          <button
            key={column.key}
            type="button"
            aria-pressed={columns[column.key]}
            onClick={() => toggleColumn(column.key)}
            className={`px-1.5 py-0.5 rounded border text-[10px] transition-all ${columns[column.key]
              ? 'border-cyan-500/50 bg-cyan-500/15 text-cyan-700 dark:text-cyan-300'
              : 'border-[var(--c-br1)] text-[var(--c-tx4)] hover:text-[var(--c-tx2)]'}`}
          >
            {column.label}
          </button>
        ))}
        <div className="flex-1" />
        <select
          aria-label="Result"
          value={result}
          onChange={(event) => setResult(event.target.value as '' | RecordingResult)}
          className="h-7 rounded border border-[var(--c-br1)] bg-[var(--c-bg1)] px-1.5 text-[10px] text-[var(--c-tx2)]"
        >
          {RESULT_FILTERS.map((option) => <option key={option.value} value={option.value}>{option.label}</option>)}
        </select>
        <div className="relative w-56">
          <Search size={11} className="absolute left-2 top-1/2 -translate-y-1/2 text-[var(--c-tx5)]" />
          <Input
            aria-label="Find in messages"
            placeholder="Find in messages"
            value={search}
            onChange={(event) => setSearch(event.target.value)}
            className="h-7 pl-6 text-[10px]"
          />
        </div>
      </div>

      <div ref={viewportRef} onScroll={onScroll} className="flex-1 min-h-0 overflow-auto" data-testid="replay-feed-viewport">
        <table className="w-full table-fixed border-collapse text-[10px]">
          <colgroup>
            <col style={{ width: '24px' }} />
            {visibleColumns.map((column) => <col key={column.key} style={column.width ? { width: column.width } : undefined} />)}
          </colgroup>
          <thead className="sticky top-0 z-10 bg-[var(--c-bg4)]">
            <tr>
              <th aria-label="Show" />
              {visibleColumns.map((column) => (
                <th key={column.key} className="text-left font-semibold text-[var(--c-tx4)] px-2 py-1 border-b border-[var(--c-br2)]">
                  {column.label}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {offsetTop > 0 && <tr aria-hidden="true" style={{ height: offsetTop }} />}
            {rows.map(({ index, message }) => (
              <tr
                key={index}
                style={{ height: ROW_HEIGHT }}
                onClick={message ? (event) => (event.shiftKey && onRangeTo ? onRangeTo(message) : onSelect(message)) : undefined}
                aria-selected={message !== undefined && message.n === selectedN}
                className={`border-b border-[var(--c-br2)]/50 ${message && message.n === selectedN
                  ? 'bg-cyan-500/15'
                  : 'hover:bg-[var(--c-bg5)] cursor-pointer'} ${message && range && (message.n < range.fromN || message.n > range.toN)
                  ? 'opacity-45'
                  : ''}`}
              >
                <td className="px-1 text-center">
                  {message && (
                    <button
                      type="button"
                      aria-label={`Show message ${message.n}`}
                      onClick={(event) => { event.stopPropagation(); onSelect(message); }}
                      className="text-[var(--c-tx4)] hover:text-[var(--c-tx1)]"
                    >
                      <ChevronRight size={11} />
                    </button>
                  )}
                </td>
                {visibleColumns.map((column) => (
                  <td key={column.key} className="px-2 truncate text-[var(--c-tx2)]">
                    {message ? cell(message, column.key) : <span className="text-[var(--c-tx5)]">…</span>}
                  </td>
                ))}
              </tr>
            ))}
            {totalHeight - offsetTop - rows.length * ROW_HEIGHT > 0 && (
              <tr aria-hidden="true" style={{ height: totalHeight - offsetTop - rows.length * ROW_HEIGHT }} />
            )}
          </tbody>
        </table>
      </div>

      <div className="flex items-center gap-3 px-3 py-1 border-t border-[var(--c-br2)] text-[9px] text-[var(--c-tx4)] shrink-0">
        <span role="status">{summary}</span>
        {matched !== null && matched !== recording.messages && !noFlows && (
          <span>({formatInteger(recording.messages)} in the recording)</span>
        )}
        {onRangeTo && <span className="ml-auto">Shift+click a row: range from the selected message to it</span>}
      </div>
    </section>
  );
}
