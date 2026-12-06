import { useState } from 'react';
import type { RecordingOpened, ReplayMessage } from '../../types';
import type { GetReplayMessagesCommandPayload, ReplayMessagesResponsePayload } from '../../core/types';
import { ReplayHeader } from './ReplayHeader';
import { ReplayLeftPanel } from './ReplayLeftPanel';
import { ReplayFeed } from './ReplayFeed';
import { ReplayMessageDetail } from './ReplayMessageDetail';

interface ReplayViewProps {
  recording: RecordingOpened;
  /** Opens another recording. */
  onOpen: () => void;
  /** Closes the recording and goes back to the editor. */
  onBack: () => void;
  fetchPage: (query: GetReplayMessagesCommandPayload) => Promise<ReplayMessagesResponsePayload | null>;
}

/**
 * The replay mode: a recording open instead of the editor. Mount it with the recording path as
 * key, so opening another recording starts with all its flows shown and nothing selected.
 */
export function ReplayView({ recording, onOpen, onBack, fetchPage }: Readonly<ReplayViewProps>) {
  const [shownFlows, setShownFlows] = useState<ReadonlySet<string>>(() => new Set(recording.flows.map((flow) => flow.id)));
  const [selected, setSelected] = useState<ReplayMessage | null>(null);

  const toggleFlow = (flowId: string) => {
    setShownFlows((previous) => {
      const next = new Set(previous);
      if (next.has(flowId)) next.delete(flowId);
      else next.add(flowId);
      return next;
    });
  };

  return (
    <div className="flex flex-col flex-1 min-h-0">
      <ReplayHeader recording={recording} onOpen={onOpen} onBack={onBack} />
      <div className="flex flex-1 min-h-0">
        <ReplayLeftPanel recording={recording} shownFlows={shownFlows} onToggleFlow={toggleFlow} />
        <main className="flex flex-col flex-1 min-w-0 bg-[var(--c-bg1)]">
          <ReplayFeed
            recording={recording}
            shownFlows={shownFlows}
            selectedN={selected?.n ?? null}
            onSelect={setSelected}
            fetchPage={fetchPage}
          />
        </main>
        {selected && <ReplayMessageDetail recording={recording} message={selected} onClose={() => setSelected(null)} />}
      </div>
    </div>
  );
}
