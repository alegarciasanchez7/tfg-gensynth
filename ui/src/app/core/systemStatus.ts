import type { SystemStatus } from '../types';

/**
 * True while a run is going on, sending or paused: its outputs, counters and recording are open
 * until STOP.
 */
export function isSimulationActive(status: SystemStatus): boolean {
  return status === 'running' || status === 'paused';
}
