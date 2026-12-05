import { describe, expect, it } from 'vitest';
import type { Flow, Group } from '../types';
import { connectorTag, flowsOfOutput, flowsWithOwnConnector, formatBytes, mixedOutputFormats } from './sharedOutputs';

const flow = (id: string, outputId: string | null, template = '{"v": 1}', format: Flow['format'] = 'json', enabled = true): Flow => ({
  id, name: id, technology: 'file', connectionStatus: 'disconnected', throughput: '0 msg/s', latency: 0, hasError: false,
  interval: 1000, burst: 1, everyTicks: 1, topic: '', host: '', port: 0, enabled, outputId, template, format,
});
const group = (id: string, flows: Flow[]): Group => ({
  id, name: id, status: 'stopped', throughput: '0 msg/s', description: '', threads: 1, outputMode: 'parallel',
  sequentialOrder: 'flow', startDelayTicks: 0, flows, expanded: true, enabled: true,
});

describe('sharedOutputs', () => {
  const groups = [group('A', [flow('a1', 'o1'), flow('a2', null)]), group('B', [flow('b1', 'o1'), flow('b2', 'gone')])];

  it('finds the flows of an output across groups, and the flows with their own connector', () => {
    expect(flowsOfOutput(groups, 'o1').map(({ group: g, flow: f }) => `${g.name}/${f.id}`)).toEqual(['A/a1', 'B/b1']);
    // A flow whose output does not exist sends with its own connector
    expect(flowsWithOwnConnector(groups, [{ id: 'o1', name: 'o', technology: 'file', connectorConfig: {} }]).map(({ flow: f }) => f.id))
      .toEqual(['a2', 'b2']);
  });

  it('reports different Message Formats among the enabled flows of an output only', () => {
    expect(mixedOutputFormats(groups, 'o1')).toBeNull();

    const mixed = [group('A', [flow('a1', 'o1'), flow('a2', 'o1', 'x,{{n}}', 'csv')])];
    expect([...(mixedOutputFormats(mixed, 'o1') ?? [])]).toEqual([['a1', 'JSON'], ['a2', 'CSV']]);

    const locked = [group('A', [flow('a1', 'o1'), flow('a2', 'o1', 'x,{{n}}', 'csv', false)])];
    expect(mixedOutputFormats(locked, 'o1')).toBeNull();
    // A template being edited counts, not only the stored one
    expect(mixedOutputFormats(groups, 'o1', { b1: 'x,{{n}}' })).toBeNull();
    expect(mixedOutputFormats([group('A', [flow('a1', 'o1', 'x', 'csv'), flow('a2', 'o1', 'y', 'csv')])], 'o1', { a2: '{"a": 1}' })).not.toBeNull();
  });

  it('formats connector tags and file sizes', () => {
    expect(connectorTag('rabbitmq')).toBe('AMQP');
    expect(connectorTag('file')).toBe('FILE');
    expect(formatBytes(900)).toBe('900 B');
    expect(formatBytes(1536)).toBe('1.5 KB');
    expect(formatBytes(3 * 1024 * 1024)).toBe('3.0 MB');
  });
});
