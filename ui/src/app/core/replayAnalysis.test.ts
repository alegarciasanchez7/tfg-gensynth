import { describe, expect, it } from 'vitest';
import {
  OTHER_FLOW_COLOR, SERIES_DARK, SERIES_LIGHT, categoryRows, flowColors, formatNumber, formatRate, histogramRows,
  pointVariables, rateRows, seriesKey, seriesLabel, variableRows,
} from './replayAnalysis';
import { replayAnalysis } from '../../test/replayFixtures';

const flow = (id: string) => ({ id, name: id.toUpperCase(), groupId: null, outputId: null, messages: 1 });

describe('replayAnalysis', () => {
  it('gives each flow the colour of its place in the recording, and grey past the eighth', () => {
    const flows = Array.from({ length: 9 }, (_, i) => flow(`f${i}`));
    const light = flowColors(flows, false);
    expect(light.f0).toBe(SERIES_LIGHT[0]);
    expect(light.f7).toBe(SERIES_LIGHT[7]);
    expect(light.f8).toBe(OTHER_FLOW_COLOR);
    expect(flowColors(flows, true).f1).toBe(SERIES_DARK[1]);
  });

  it('turns the counts of each interval into messages per second', () => {
    const rows = rateRows(replayAnalysis().rate);
    expect(rows).toHaveLength(3);
    expect(rows[1]).toEqual({ t: 1_010_000, failed: 2, s0: 30, s1: 15 });
  });

  it('breaks the variable line at empty intervals', () => {
    const analysis = replayAnalysis();
    const rows = variableRows(analysis.numbers[0], analysis.rate);
    expect(rows[0]).toEqual({ t: 1_000_000, avg: 20, range: [18.5, 21] });
    expect(rows[1]).toEqual({ t: 1_010_000, avg: null, range: null });
  });

  it('builds the bars of histograms and counts', () => {
    const analysis = replayAnalysis();
    expect(histogramRows(analysis.numbers[0])).toEqual([
      { from: 18.5, to: 21.25, count: 300 },
      { from: 21.25, to: 24, count: 400 },
    ]);
    expect(categoryRows(analysis.categories[0])).toEqual([
      { value: 'open', count: 300 }, { value: 'closed', count: 150 }, { value: 'other values', count: 50 },
    ]);
    expect(categoryRows({ ...analysis.categories[0], others: 0 })).toHaveLength(2);
  });

  it('names a series by its flow only when several flows are analysed', () => {
    const a = { name: 'speed', flowId: 'f1' };
    const b = { name: 'speed', flowId: 'f2' };
    expect(seriesLabel(a, [a], { f1: 'Bus-12' })).toBe('speed');
    expect(seriesLabel(a, [a, b], { f1: 'Bus-12' })).toBe('speed · Bus-12');
    expect(seriesKey(a)).not.toBe(seriesKey(b));
  });

  it('lists point variables once, geographic ones first', () => {
    const route = (name: string, geographic: boolean) => ({ name, flowId: 'f1', geographic, count: 1, points: [] });
    expect(pointVariables([route('grid', false), route('gps', true), route('gps', true)])).toEqual(['gps', 'grid']);
  });

  it('formats numbers and rates', () => {
    expect(formatNumber(1234.567)).toBe('1,234.6');
    expect(formatNumber(21.3749)).toBe('21.37');
    expect(formatNumber(0.004213)).toBe('0.0042');
    expect(formatRate(52.53)).toBe('52.5 msg/s');
    expect(formatRate(0.05)).toBe('0.05 msg/s');
  });
});
