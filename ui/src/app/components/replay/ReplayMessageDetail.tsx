import type { ReactNode } from 'react';
import { Copy, X } from 'lucide-react';
import { toast } from 'sonner';
import type { RecordingOpened, ReplayMessage } from '../../types';
import { formatDateTime, formatGap, formatInteger, formatRecordedValue, recordedValueKind } from '../../core/replayFormat';

interface ReplayMessageDetailProps {
  recording: RecordingOpened;
  message: ReplayMessage;
  onClose: () => void;
  /** Sets the start of the replay range to this message; missing while the replay runs. */
  onRangeStart?: (n: number) => void;
  /** Sets the end of the replay range to this message; missing while the replay runs. */
  onRangeEnd?: (n: number) => void;
}

const BUTTON = 'flex items-center gap-1 px-2 py-1 rounded border border-[var(--c-br1)] text-[10px] text-[var(--c-tx3)] '
  + 'hover:text-[var(--c-tx1)] hover:bg-[var(--c-bg5)] disabled:opacity-50';

const MONO = { fontFamily: 'JetBrains Mono, monospace' };
const SECTION_TITLE = 'text-[9px] font-bold tracking-[0.2em] uppercase text-[var(--c-tx5)] mt-3 mb-1';

const RESULT_BADGE: Record<ReplayMessage['result'], string> = {
  sent: 'border-emerald-500/40 bg-emerald-500/10 text-emerald-600 dark:text-emerald-400',
  failed: 'border-red-500/40 bg-red-500/10 text-red-600 dark:text-red-400',
  dropped: 'border-amber-500/40 bg-amber-500/10 text-amber-600 dark:text-amber-400',
};

function Field({ label, children }: Readonly<{ label: string; children: ReactNode }>) {
  return (
    <div className="flex justify-between gap-2 py-0.5 text-[10px]">
      <span className="text-[var(--c-tx4)] shrink-0">{label}</span>
      <span className="text-[var(--c-tx1)] text-right break-all">{children}</span>
    </div>
  );
}

/**
 * One message of the recording: where and when it was sent, its exact text and the value of each
 * variable it used.
 */
export function ReplayMessageDetail({ recording, message, onClose, onRangeStart, onRangeEnd }: Readonly<ReplayMessageDetailProps>) {
  const group = recording.header.groups.find((g) => g.id === message.groupId)?.name ?? message.groupId;
  const flow = recording.flows.find((f) => f.id === message.flowId)?.name ?? message.flowId;
  const output = recording.header.outputs.find((o) => o.id === message.outputId);
  const clock = new Date(message.t);
  const millis = String(clock.getMilliseconds()).padStart(3, '0');

  const copyText = async () => {
    try {
      await navigator.clipboard.writeText(message.text ?? '');
      toast.success('Message copied');
    } catch {
      toast.error('The message could not be copied');
    }
  };

  return (
    <aside
      className="w-80 shrink-0 overflow-y-auto border-l border-[var(--c-br2)] bg-[var(--c-bg2)] p-3"
      style={MONO}
      aria-label={`Message ${message.n}`}
    >
      <div className="flex items-center gap-2">
        <span className="text-[9px] font-bold tracking-[0.2em] uppercase text-[var(--c-tx5)]">Message</span>
        <span className="text-[12px] font-bold text-[var(--c-tx1)]">#{formatInteger(message.n)}</span>
        <span className={`px-1.5 rounded border text-[9px] font-bold uppercase ${RESULT_BADGE[message.result]}`}>
          {message.result}
        </span>
        <button
          type="button"
          onClick={onClose}
          className="ml-auto p-0.5 rounded text-[var(--c-tx4)] hover:text-[var(--c-tx1)] hover:bg-[var(--c-bg5)]"
          aria-label="Close message"
        >
          <X size={12} />
        </button>
      </div>

      <div className="mt-2">
        <Field label="Timestamp">{formatDateTime(message.t)}.{millis}</Field>
        <Field label="Since previous">{formatGap(message.dt)}</Field>
        <Field label="Tick">{formatInteger(message.tick)}</Field>
        <Field label="Group / Flow">{group} / {flow}</Field>
        <Field label="Output">{output ? `${output.name} (${output.technology})` : message.outputId}</Field>
        {message.error && <Field label="Error"><span className="text-red-600 dark:text-red-400">{message.error}</span></Field>}
      </div>

      <h3 className={SECTION_TITLE}>Exact text sent</h3>
      {message.text === null
        ? <p className="text-[10px] italic text-[var(--c-tx4)]">The message could not be generated.</p>
        : (
          <pre className="max-h-64 overflow-auto rounded border border-[var(--c-br1)] bg-[var(--c-bg1)] p-2 text-[10px] text-[var(--c-tx1)] whitespace-pre-wrap break-all select-text">
            {message.text}
          </pre>
        )}

      <h3 className={SECTION_TITLE}>Variable values</h3>
      {Object.keys(message.values).length === 0
        ? <p className="text-[10px] italic text-[var(--c-tx4)]">No variables</p>
        : (
          <dl className="flex flex-col gap-0.5">
            {Object.entries(message.values).map(([name, value]) => (
              <div key={name} className="flex items-baseline gap-2 text-[10px]">
                <dt className="text-[var(--c-tx2)] shrink-0">{name}</dt>
                <span className="text-[8px] uppercase text-[var(--c-tx5)] shrink-0">{recordedValueKind(value)}</span>
                <dd className="ml-auto text-[var(--c-tx1)] text-right break-all">{formatRecordedValue(value)}</dd>
              </div>
            ))}
          </dl>
        )}

      <div className="mt-3 flex flex-wrap gap-2">
        {onRangeStart && (
          <button type="button" onClick={() => onRangeStart(message.n)} className={BUTTON}>Range starts here</button>
        )}
        {onRangeEnd && (
          <button type="button" onClick={() => onRangeEnd(message.n)} className={BUTTON}>Range ends here</button>
        )}
        <button
          type="button"
          onClick={() => { void copyText(); }}
          disabled={message.text === null}
          className={BUTTON}
        >
          <Copy size={10} /> Copy text
        </button>
      </div>
    </aside>
  );
}
