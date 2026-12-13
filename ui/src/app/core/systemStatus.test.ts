import { describe, expect, it } from 'vitest';
import { isSimulationActive } from './systemStatus';

describe('isSimulationActive', () => {
  it('is true while the run sends or is paused', () => {
    expect(isSimulationActive('running')).toBe(true);
    expect(isSimulationActive('paused')).toBe(true);
  });

  it('is false while stopped', () => {
    expect(isSimulationActive('stopped')).toBe(false);
    expect(isSimulationActive('processing')).toBe(false);
  });
});
