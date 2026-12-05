import { useMemo, useState } from 'react';
import { Eraser, FileText, FolderOpen, Pause, Play } from 'lucide-react';
import { toast } from 'sonner';
import { CoreCommands } from '../../../core/bridge';
import { commandErrorMessage } from '../../../core/errorMessage';
import { formatBytes } from '../../../core/sharedOutputs';
import { formatRate } from '../../../core/metricsFormat';
import type { MonitorMessage, MonitorResult, MonitorTarget } from '../../../types';
import { MONITOR_CAPACITY, monitorTime, useOutputMonitor } from './useOutputMonitor';

const MONO = { fontFamily: 'JetBrains Mono, monospace' };

const RESULT_CLASS: Record<MonitorResult, string> = {
  sent: 'text-emerald-600 dark:text-emerald-400 bg-emerald-500/10',
  dropped: 'text-amber-600 dark:text-amber-400 bg-amber-500/10',
  failed: 'text-red-600 dark:text-red-400 bg-red-500/10',
};

/** The text of a message, with the reason when it failed. */
function messageText(message: MonitorMessage): string {
  const text = message.message ?? '(not generated)';
  const cut = message.truncated ? `${text}…` : text;
  return message.error ? `${cut} — ${message.error}` : cut;
}

interface LiveMonitorProps {
  /** What to watch: a shared output (every flow that sends to it) or one flow. */
  target: MonitorTarget;
  /** The flows the filter offers (a shared output's flows); no filter with one or none. */
  flows?: readonly { id: string; name: string }[];
  /** Messages per second sent to the target now. */
  rate?: number;
  /** 'table' for the output workspace, 'list' for the bottom panel. */
  variant?: 'table' | 'list';
}

/**
 * Live monitor of an output: the last messages GenSynth sent to it (time, tick, flow, result and
 * message), newest first, with pause, clear and a filter by flow. A File Output also shows its
 * file, with Open file. It shows what GenSynth sends; it never reads the destination back.
 * Key it by the target so another target starts empty.
 */
export function LiveMonitor({ target, flows = [], rate, variant = 'table' }: Readonly<LiveMonitorProps>) {
  const { messages, file } = useOutputMonitor(target);
  const [frozen, setFrozen] = useState<MonitorMessage[] | null>(null);
  const [clearedAfter, setClearedAfter] = useState(0);
  const [flowFilter, setFlowFilter] = useState('');

  const shown = useMemo(() => {
    const source = frozen ?? messages;
    return source
      .filter((message) => message.seq > clearedAfter && (!flowFilter || message.flowId === flowFilter))
      .slice()
      .reverse();
  }, [frozen, messages, clearedAfter, flowFilter]);

  const counts = useMemo(() => {
    const result: Record<MonitorResult, number> = { sent: 0, dropped: 0, failed: 0 };
    for (const message of shown) result[message.result] += 1;
    return result;
  }, [shown]);

  const togglePause = () => setFrozen(frozen ? null : messages);
  const clear = () => {
    const last = messages[messages.length - 1];
    if (last) setClearedAfter(last.seq);
    if (frozen) setFrozen(null);
  };

  const openFile = () => {
    CoreCommands.openOutputFile(target).catch((error: unknown) => {
      toast.error(commandErrorMessage(error, 'Unable to open the file'));
    });
  };

  const paused = frozen !== null;
  const badge = paused
    ? <span className="px-2 py-0.5 rounded text-[10px] font-bold text-amber-700 dark:text-amber-300 bg-amber-500/15" style={MONO}>Ⅱ PAUSED</span>
    : (
      <span className="flex items-center gap-1.5 px-2 py-0.5 rounded text-[10px] font-bold text-emerald-700 dark:text-emerald-300 bg-emerald-500/15" style={MONO}>
        <span className="w-1.5 h-1.5 rounded-full bg-emerald-500 animate-pulse" />
        LIVE{rate === undefined ? '' : ` · ${formatRate(rate)} msg/s`}
      </span>
    );

  return (
    <div className="flex-1 flex flex-col overflow-hidden min-h-0">
      {file && (
        <div className="flex items-center gap-2 px-3 py-2 border-b border-[var(--c-br2)] bg-[var(--c-bg1)] shrink-0 text-[10px]" style={MONO}>
          <FileText size={11} className="text-cyan-500 shrink-0" />
          <span className="truncate text-[var(--c-tx2)]" title={file.path}>{file.path}</span>
          <span className="text-[var(--c-tx4)] whitespace-nowrap">{formatBytes(file.bytes)} · {file.messages} messages</span>
          <button
            type="button"
            onClick={openFile}
            style={MONO}
            className="ml-auto flex items-center gap-1 px-2 py-1 rounded border text-[10px] border-cyan-500/40 bg-cyan-500/10 text-cyan-600 dark:text-cyan-400 hover:bg-cyan-500/20 transition-colors whitespace-nowrap"
          >
            <FolderOpen size={10} /> Open file
          </button>
        </div>
      )}

      <div className="flex items-center gap-2 px-3 py-1.5 border-b border-[var(--c-br2)] shrink-0 text-[10px]" style={MONO}>
        {badge}
        <span className="text-[var(--c-tx4)] whitespace-nowrap">
          {counts.sent} sent · {counts.dropped} dropped · {counts.failed} failed
        </span>
        {flows.length > 1 && (
          <select
            aria-label="Filter by flow"
            value={flowFilter}
            onChange={(event) => setFlowFilter(event.target.value)}
            className="ml-2 bg-[var(--c-bg1)] border border-[var(--c-br1)] rounded px-1.5 py-0.5 text-[10px] text-[var(--c-tx2)] outline-none"
            style={MONO}
          >
            <option value="">All flows</option>
            {flows.map((flow) => <option key={flow.id} value={flow.id}>{flow.name}</option>)}
          </select>
        )}
        <div className="ml-auto flex items-center gap-1">
          <button
            type="button"
            onClick={togglePause}
            className="flex items-center gap-1 px-2 py-0.5 rounded border border-[var(--c-br2)] text-[10px] text-[var(--c-tx3)] hover:text-[var(--c-tx1)] hover:bg-[var(--c-bg4)] transition-colors"
            style={MONO}
          >
            {paused ? <Play size={9} /> : <Pause size={9} />} {paused ? 'Resume' : 'Pause'}
          </button>
          <button
            type="button"
            onClick={clear}
            className="flex items-center gap-1 px-2 py-0.5 rounded border border-[var(--c-br2)] text-[10px] text-[var(--c-tx3)] hover:text-[var(--c-tx1)] hover:bg-[var(--c-bg4)] transition-colors"
            style={MONO}
          >
            <Eraser size={9} /> Clear
          </button>
        </div>
      </div>

      <div className="flex-1 overflow-auto min-h-0" data-testid="live-monitor-messages">
        {shown.length === 0 && (
          <div className="flex items-center justify-center h-full p-4 text-center text-[11px] text-[var(--c-tx5)]" style={MONO}>
            No messages yet. They appear here as soon as its flows send.
          </div>
        )}
        {shown.length > 0 && variant === 'table' && <MonitorTable messages={shown} />}
        {shown.length > 0 && variant === 'list' && <MonitorList messages={shown} />}
      </div>

      {variant === 'table' && (
        <div className="px-3 py-1.5 border-t border-[var(--c-br2)] text-[9px] text-[var(--c-tx5)] shrink-0" style={MONO}>
          What GenSynth has sent, newest first: the last {MONITOR_CAPACITY} messages. It works the same for any
          connector; nothing is read back from the destination.
        </div>
      )}
    </div>
  );
}

/** The messages as a table: time, tick, flow, result and message. */
function MonitorTable({ messages }: Readonly<{ messages: readonly MonitorMessage[] }>) {
  return (
    <table className="w-full text-[10px] border-collapse" style={MONO}>
      <thead className="sticky top-0 bg-[var(--c-bg2)] text-[var(--c-tx5)] uppercase tracking-wider">
        <tr>
          <th className="text-left font-normal px-3 py-1">Time</th>
          <th className="text-left font-normal px-2 py-1">Tick</th>
          <th className="text-left font-normal px-2 py-1">Flow</th>
          <th className="text-left font-normal px-2 py-1">Result</th>
          <th className="text-left font-normal px-2 py-1 w-full">Message</th>
        </tr>
      </thead>
      <tbody>
        {messages.map((message) => (
          <tr key={message.seq} className="border-t border-[var(--c-br2)] align-top">
            <td className="px-3 py-1 text-[var(--c-tx4)] whitespace-nowrap">{monitorTime(message.time)}</td>
            <td className="px-2 py-1 text-[var(--c-tx4)]">{message.tick}</td>
            <td className="px-2 py-1 text-[var(--c-tx2)] whitespace-nowrap" title={message.groupName}>{message.flowName}</td>
            <td className="px-2 py-1">
              <span className={`px-1.5 py-0.5 rounded ${RESULT_CLASS[message.result]}`}>{message.result}</span>
            </td>
            <td className="px-2 py-1 text-[var(--c-tx2)] break-all select-text">{messageText(message)}</td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}

/** The messages as a compact list: time, result and message. */
function MonitorList({ messages }: Readonly<{ messages: readonly MonitorMessage[] }>) {
  return (
    <ul className="text-[10px] p-2 flex flex-col gap-0.5" style={MONO}>
      {messages.map((message) => (
        <li key={message.seq} className="flex gap-2 items-start">
          <span className="text-[var(--c-tx5)] whitespace-nowrap">{monitorTime(message.time)}</span>
          <span className={`px-1 rounded ${RESULT_CLASS[message.result]}`}>{message.result}</span>
          <span className="text-[var(--c-tx2)] break-all select-text">{messageText(message)}</span>
        </li>
      ))}
    </ul>
  );
}
