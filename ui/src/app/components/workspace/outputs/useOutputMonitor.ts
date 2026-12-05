import { useEffect, useState } from 'react';
import { bridge, CoreCommands } from '../../../core/bridge';
import type { OutputMonitorPayload } from '../../../core/types';
import type { MonitorFileInfo, MonitorMessage, MonitorTarget } from '../../../types';

/** Messages the monitor keeps, like the Core. */
export const MONITOR_CAPACITY = 200;

/** What the live monitor shows: the last messages, oldest first, and the file being written. */
export interface OutputMonitorState {
  messages: MonitorMessage[];
  file: MonitorFileInfo | null;
}

/** Whether an OUTPUT_MONITOR event belongs to the target. */
function isFor(target: MonitorTarget, payload: OutputMonitorPayload): boolean {
  return 'outputId' in target ? payload.outputId === target.outputId : payload.flowId === target.flowId;
}

/** Adds a batch to the messages: replaces them on a reset, and keeps the newest ones. */
export function withBatch(messages: readonly MonitorMessage[], payload: OutputMonitorPayload): MonitorMessage[] {
  const next = payload.reset ? payload.messages : [...messages, ...payload.messages];
  return next.length > MONITOR_CAPACITY ? next.slice(next.length - MONITOR_CAPACITY) : next;
}

/** hh:mm:ss.mmm of a message. */
export function monitorTime(time: number): string {
  const date = new Date(time);
  const pad = (value: number, size = 2) => String(value).padStart(size, '0');
  return `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}.${pad(date.getMilliseconds(), 3)}`;
}

const EMPTY: OutputMonitorState = { messages: [], file: null };

/**
 * Watches what GenSynth sends to a shared output or a flow: subscribes to the Core's live
 * monitor while mounted (and again after a reconnection) and unsubscribes when it unmounts.
 * Key the component by the target, so another target starts with an empty monitor.
 */
export function useOutputMonitor(target: MonitorTarget): OutputMonitorState {
  const [state, setState] = useState<OutputMonitorState>(EMPTY);
  const outputId = 'outputId' in target ? target.outputId : undefined;
  const flowId = 'flowId' in target ? target.flowId : undefined;

  useEffect(() => {
    const watched: MonitorTarget = outputId === undefined ? { flowId: flowId ?? '' } : { outputId };
    const subscribe = () => {
      CoreCommands.subscribeOutputMonitor(watched).catch(() => undefined);
    };
    const offMonitor = bridge.on('output-monitor', (payload: OutputMonitorPayload) => {
      if (!isFor(watched, payload)) return;
      setState((previous) => ({
        messages: withBatch(previous.messages, payload),
        file: payload.file ?? (payload.reset ? null : previous.file),
      }));
    });
    // A new connection has no subscriptions: the Core sends what it keeps again (reset)
    const offConnected = bridge.on('connected', subscribe);
    subscribe();
    return () => {
      offMonitor();
      offConnected();
      CoreCommands.unsubscribeOutputMonitor(watched).catch(() => undefined);
    };
  }, [outputId, flowId]);

  return state;
}
