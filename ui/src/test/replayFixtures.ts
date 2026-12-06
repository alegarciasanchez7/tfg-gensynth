import type { RecordingOpened, ReplayMessage, ReplayStatus } from '../app/types';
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
