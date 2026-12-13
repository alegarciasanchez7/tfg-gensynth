import type { RecordingOpened, ReplayAnalysis, ReplayMessage, ReplayStatus } from '../app/types';
import type { ConnectorPluginDescriptor } from '../app/core/types';

/** A recording of two flows (North, South) to one RabbitMQ output whose password was not saved. */
export function openedRecording(overrides: Partial<RecordingOpened> = {}): RecordingOpened {
  return {
    path: '/home/me/recordings/weather_2026-12-06_18-30-12.gsrec',
    fileName: 'weather_2026-12-06_18-30-12.gsrec',
    bytes: 2_200_000,
    header: {
      format: 'gensynth-recording',
      version: '1.0.0',
      gensynth: '0.7.0',
      project: 'weather',
      startedAt: 1_796_567_412_000,
      results: ['sent', 'failed'],
      groups: [{ id: 'g1', name: 'Stations' }],
      flows: [
        { id: 'f1', name: 'North', groupId: 'g1', outputId: 'o1' },
        { id: 'f2', name: 'South', groupId: 'g1', outputId: 'o1' },
      ],
      outputs: [{
        id: 'o1',
        name: 'broker',
        technology: 'rabbitmq',
        connectorConfig: { host: 'localhost', port: 5672, password: null },
        secretFields: ['password'],
      }],
      variables: [{ id: 'v1', name: 'temperature', type: 'float', scope: 'local' }],
    },
    complete: true,
    messages: 1200,
    sent: 1190,
    failed: 10,
    dropped: 0,
    firstTime: 1_796_567_412_104,
    durationMs: 760_000,
    flows: [
      { id: 'f1', name: 'North', groupId: 'g1', outputId: 'o1', messages: 700 },
      { id: 'f2', name: 'South', groupId: 'g1', outputId: 'o1', messages: 500 },
    ],
    timeline: { startMs: 1_796_567_412_104, binMs: 1_520, total: [3, 5, 2], failed: [0, 1, 0] },
    ...overrides,
  };
}

/** Message n of the feed: odd ones from North, every tenth one failed. */
export function replayMessage(n: number, overrides: Partial<ReplayMessage> = {}): ReplayMessage {
  const failed = n % 10 === 0;
  return {
    n,
    t: 1_796_567_412_104 + n * 250,
    dt: n === 1 ? 0 : 250,
    tick: Math.ceil(n / 2),
    groupId: 'g1',
    flowId: n % 2 === 1 ? 'f1' : 'f2',
    outputId: 'o1',
    result: failed ? 'failed' : 'sent',
    ...(failed ? { error: 'Broker down' } : {}),
    text: `{"station":"${n % 2 === 1 ? 'north' : 'south'}","reading":${n}}`,
    values: { temperature: 18 + n / 10, status: 'OK' },
    ...overrides,
  };
}

/** A replay of the whole fixture recording, sending its second pass of three. */
/**
 * An analysis of the two flows of {@link openedRecording}: three intervals of 10 s, the
 * temperature of North, the state of South (a text), and a route of each flow.
 */
export function replayAnalysis(overrides: Partial<ReplayAnalysis> = {}): ReplayAnalysis {
  return {
    fromN: 1,
    toN: 1200,
    messages: 1200,
    sent: 1150,
    failed: 40,
    dropped: 10,
    startMs: 1_000_000,
    durationMs: 30_000,
    averagePerSecond: 40,
    peakPerSecond: 52.5,
    failedByOutput: { o1: 40 },
    rate: {
      startMs: 1_000_000,
      binMs: 10_000,
      flows: [
        { flowId: 'f1', counts: [200, 300, 200] },
        { flowId: 'f2', counts: [150, 150, 200] },
      ],
      failed: [10, 20, 10],
    },
    numbers: [{
      name: 'temperature',
      flowId: 'f1',
      count: 700,
      min: 18.5,
      avg: 21.25,
      max: 24,
      bins: [{ avg: 20, min: 18.5, max: 21 }, null, { avg: 22.5, min: 21, max: 24 }],
      histogram: { min: 18.5, width: 2.75, counts: [300, 400], sampled: false },
    }],
    categories: [{
      name: 'state',
      flowId: 'f2',
      count: 500,
      values: [{ value: 'open', count: 300 }, { value: 'closed', count: 150 }],
      others: 50,
    }],
    points: [
      { name: 'position', flowId: 'f1', geographic: true, count: 700, points: [[36.5, -6.28], [36.51, -6.29]] },
      { name: 'position', flowId: 'f2', geographic: true, count: 500, points: [[36.52, -6.27], [36.53, -6.26]] },
    ],
    ...overrides,
  };
}

export function replayStatus(overrides: Partial<ReplayStatus> = {}): ReplayStatus {
  return {
    state: 'running',
    pass: 2,
    passes: 3,
    fromN: 1,
    toN: 1200,
    perPass: 1190,
    currentN: 600,
    sent: 1790,
    failed: 0,
    perSecond: 1940,
    outputDir: '/home/me/GenSynth/REPLAY_FILES_2026_12_06_19_00_00',
    error: null,
    ...overrides,
  };
}

/** The RabbitMQ connector of the fixture output, with its password field. */
export const rabbitConnector: ConnectorPluginDescriptor = {
  pluginId: 'rabbitmq',
  displayName: 'RabbitMQ',
  pluginVersion: '1.1.0',
  description: 'Publishes to an exchange.',
  apiVersion: '1.1',
  external: false,
  fields: [
    { key: 'host', type: 'TEXT', label: 'Host', tooltip: '', required: true, defaultValue: 'localhost', placeholder: '', options: [] },
    { key: 'port', type: 'INTEGER', label: 'Port', tooltip: '', required: false, defaultValue: 5672, placeholder: '', min: 1, max: 65535, options: [] },
    { key: 'password', type: 'PASSWORD', label: 'Password', tooltip: '', required: false, defaultValue: null, placeholder: '', options: [] },
  ],
};
