import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Flow, Group, SharedOutput } from '../../../../types';
import type { ConnectorPluginDescriptor } from '../../../../core/types';
import type { CreateFlowOptions, CreateOutputOptions } from '../../../../context/crudTypes';

const { mockToast } = vi.hoisted(() => ({ mockToast: { success: vi.fn(), error: vi.fn() } }));
vi.mock('sonner', () => ({ toast: mockToast }));

import { CreateFlowDialog } from './CreateFlowDialog';

const fileConnector: ConnectorPluginDescriptor = {
  pluginId: 'file',
  displayName: 'File Output',
  pluginVersion: '1.0.0',
  description: 'Writes to a file',
  apiVersion: '1.0',
  external: false,
  fields: [
    { key: 'outputDir', type: 'TEXT', label: 'Output directory', tooltip: 'Where files go', required: false, defaultValue: './out', placeholder: '', options: [] },
  ],
};

const brokerConnector: ConnectorPluginDescriptor = {
  pluginId: 'broker',
  displayName: 'Broker',
  pluginVersion: '1.0.0',
  description: '',
  apiVersion: '1.0',
  external: true,
  fields: [
    { key: 'address', type: 'TEXT', label: 'Address', tooltip: '', required: true, defaultValue: null, placeholder: '', options: [] },
  ],
};

const createdFlow = (id: string, name: string): Flow => ({
  id,
  name,
  technology: 'file',
  connectionStatus: 'disconnected',
  throughput: '0 msg/s',
  hasError: false,
  interval: 1000,
  burst: 1,
  everyTicks: 1,
  topic: '',
  host: 'localhost',
  port: 8080,
  latency: 0,
  enabled: true,
});

describe('CreateFlowDialog', () => {
  const onOpenChange = vi.fn();
  const onSelectFlow = vi.fn();
  let counter = 0;
  const onCreateFlow = vi.fn(
    async (_groupId: string, options: CreateFlowOptions) => createdFlow(`f${++counter}`, options.name),
  );
  const onCreateOutput = vi.fn(async (options: CreateOutputOptions): Promise<SharedOutput> => ({ ...options, id: 'new-output' }));
  const readings: SharedOutput = { id: 'o1', name: 'readings', technology: 'broker', connectorConfig: { address: 'tcp://a:1' } };

  beforeEach(() => {
    counter = 0;
    vi.clearAllMocks();
  });

  afterEach(() => cleanup());

  const group: Group = {
    id: 'g1',
    name: 'Sensors',
    status: 'stopped',
    throughput: '0 msg/s',
    description: '',
    threads: 1,
    outputMode: 'parallel',
    sequentialOrder: 'flow' as const,
    startDelayTicks: 0,
    expanded: true,
    enabled: true,
    flows: [createdFlow('e1', 'Sensor 1'), createdFlow('e2', 'Sensor 2')],
  };

  const renderDialog = (repeat = false, groups?: Group[], outputs: SharedOutput[] = []) =>
    render(
      <CreateFlowDialog
        open
        onOpenChange={onOpenChange}
        groups={groups}
        groupId="g1"
        latestConnectors={[fileConnector, brokerConnector]}
        onCreateFlow={onCreateFlow}
        onSelectFlow={onSelectFlow}
        repeat={repeat}
        outputs={outputs}
        onCreateOutput={onCreateOutput}
      />,
    );

  const flowName = () => screen.getByLabelText(/^(Name|Base name)$/);

  async function fillBasics(user: ReturnType<typeof userEvent.setup>, name: string) {
    await user.type(flowName(), name);
  }

  it('sends the "every N ticks" value in the options', async () => {
    const user = userEvent.setup();
    renderDialog();
    await fillBasics(user, 'Sensor');
    const everyTicks = screen.getByLabelText('Every N ticks');
    await user.clear(everyTicks);
    await user.type(everyTicks, '4');

    await user.click(screen.getByRole('button', { name: 'Create flow' }));

    expect(onCreateFlow).toHaveBeenCalledTimes(1);
    const [, options] = onCreateFlow.mock.calls[0];
    expect(options.name).toBe('Sensor');
    expect(options.burst).toBeUndefined(); // legacy burst
    expect(options.everyTicks).toBe(4);
    expect(onSelectFlow).toHaveBeenCalledWith('g1', 'f1');
    expect(onOpenChange).toHaveBeenCalledWith(false);
  });

  it('disables creation for an invalid tick value', async () => {
    const user = userEvent.setup();
    renderDialog();
    await fillBasics(user, 'Sensor');
    const everyTicks = screen.getByLabelText('Every N ticks');

    for (const invalid of ['0', '1.5']) {
      await user.clear(everyTicks);
      await user.type(everyTicks, invalid);
      expect(screen.getByRole('button', { name: 'Create flow' })).toBeDisabled();
    }
  });

  it('creates N flows in order with the naming pattern in Repeater mode', async () => {
    const user = userEvent.setup();
    renderDialog(true);
    expect(screen.getByRole('heading', { name: 'Repeater' })).toBeInTheDocument();
    await fillBasics(user, 'Sensor');
    const count = screen.getByLabelText('Number of flows');
    await user.clear(count);
    await user.type(count, '3');

    await user.click(screen.getByRole('button', { name: 'Create 3 flows' }));

    await waitFor(() => expect(onCreateFlow).toHaveBeenCalledTimes(3));
    expect(onCreateFlow.mock.calls.map((call) => call[1].name)).toEqual(['Sensor 1', 'Sensor 2', 'Sensor 3']);
    // One new output, named after the base name, for all of them
    expect(onCreateOutput).toHaveBeenCalledTimes(1);
    expect(onCreateOutput.mock.calls[0][0].name).toBe('Sensor');
    expect(onCreateFlow.mock.calls.every((call) => call[1].outputId === 'new-output')).toBe(true);
    expect(onSelectFlow).toHaveBeenCalledWith('g1', 'f1');
    expect(mockToast.success).toHaveBeenCalledWith('3 flows created');
  });

  it('stops at the first failure and reports how many flows were created', async () => {
    const user = userEvent.setup();
    onCreateFlow
      .mockImplementationOnce(async (_g: string, options: CreateFlowOptions) => createdFlow('f1', options.name))
      .mockImplementationOnce(async () => { throw new Error('Core unavailable'); });
    renderDialog(true);
    await fillBasics(user, 'Sensor');
    const count = screen.getByLabelText('Number of flows');
    await user.clear(count);
    await user.type(count, '3');

    await user.click(screen.getByRole('button', { name: 'Create 3 flows' }));

    await waitFor(() => expect(mockToast.error).toHaveBeenCalledWith('Created 1 of 3 flows: Core unavailable'));
    expect(onCreateFlow).toHaveBeenCalledTimes(2);
    expect(onSelectFlow).toHaveBeenCalledWith('g1', 'f1');
  });

  it('creates a new output with the flow, named after it, blocked until its required settings are filled', async () => {
    const user = userEvent.setup();
    renderDialog();
    expect(screen.getByLabelText('Output')).toHaveValue('__new__');
    expect(screen.getByLabelText('Connector')).toHaveValue('file');
    await fillBasics(user, 'Sensor');
    await user.selectOptions(screen.getByLabelText('Connector'), 'broker');

    expect(screen.getByText('Connection · Broker')).toBeInTheDocument();
    const create = screen.getByRole('button', { name: 'Create flow' });
    expect(create).toBeDisabled();

    await user.type(screen.getByLabelText(/^Address/), 'tcp://host:1');
    expect(create).toBeEnabled();
    await user.click(create);

    await waitFor(() => expect(onCreateFlow).toHaveBeenCalledTimes(1));
    expect(onCreateOutput).toHaveBeenCalledWith({ name: 'Sensor', technology: 'broker', connectorConfig: { address: 'tcp://host:1' } });
    expect(onCreateFlow.mock.calls[0][1]).toMatchObject({ outputId: 'new-output', technology: 'broker' });
    expect(onCreateFlow.mock.calls[0][1].connectorConfig).toBeUndefined();
  });

  it('sends to the first output of the project by default, with no connector fields', async () => {
    const user = userEvent.setup();
    renderDialog(false, undefined, [readings]);
    expect(screen.getByLabelText('Output')).toHaveValue('o1');
    expect(screen.queryByLabelText('Connector')).not.toBeInTheDocument();
    await fillBasics(user, 'Sensor');

    await user.click(screen.getByRole('button', { name: 'Create flow' }));

    await waitFor(() => expect(onCreateFlow).toHaveBeenCalledTimes(1));
    expect(onCreateOutput).not.toHaveBeenCalled();
    expect(onCreateFlow.mock.calls[0][1]).toMatchObject({ outputId: 'o1', technology: 'broker' });
  });

  it('refuses a new output named like another one', async () => {
    const user = userEvent.setup();
    renderDialog(false, undefined, [readings]);
    await user.selectOptions(screen.getByLabelText('Output'), '__new__');
    await fillBasics(user, 'Readings');

    expect(screen.getByRole('alert')).toHaveTextContent('Another output is named "Readings"');
    expect(screen.getByRole('button', { name: 'Create flow' })).toBeDisabled();
    await user.type(screen.getByLabelText('Output name'), 'plant');
    expect(screen.getByRole('button', { name: 'Create flow' })).toBeEnabled();
  });

  it('uses the new output when trying again after the flow failed', async () => {
    const user = userEvent.setup();
    onCreateFlow.mockImplementationOnce(async () => { throw new Error('Core unavailable'); });
    const { rerender } = renderDialog();
    await fillBasics(user, 'Sensor');
    await user.click(screen.getByRole('button', { name: 'Create flow' }));
    await waitFor(() => expect(mockToast.error).toHaveBeenCalledWith('Core unavailable'));

    // The Core now lists the new output
    rerender(
      <CreateFlowDialog open onOpenChange={onOpenChange} groupId="g1" latestConnectors={[fileConnector, brokerConnector]}
        onCreateFlow={onCreateFlow} onSelectFlow={onSelectFlow} onCreateOutput={onCreateOutput}
        outputs={[{ id: 'new-output', name: 'Sensor', technology: 'file', connectorConfig: {} }]} />,
    );
    expect(screen.getByLabelText('Output')).toHaveValue('new-output');
    await user.click(screen.getByRole('button', { name: 'Create flow' }));

    await waitFor(() => expect(onCreateFlow).toHaveBeenCalledTimes(2));
    expect(onCreateOutput).toHaveBeenCalledTimes(1);
  });

  it('blocks a name already used in the group (trimmed, ignoring case)', async () => {
    const user = userEvent.setup();
    renderDialog(false, [group]);
    await fillBasics(user, '  sensor 2 ');

    expect(screen.getByRole('alert')).toHaveTextContent('A flow named "sensor 2" already exists in this group');
    expect(screen.getByRole('button', { name: 'Create flow' })).toBeDisabled();

    await user.clear(flowName());
    await user.type(flowName(), 'Sensor 3');
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Create flow' })).toBeEnabled();
  });

  it('shows the message of a Core error (CRUD error object) instead of a generic text', async () => {
    const user = userEvent.setup();
    onCreateFlow.mockImplementationOnce(async () => {
      throw { code: 'UNKNOWN_ERROR', message: 'A flow named "Sensor" already exists in this group' };
    });
    renderDialog();
    await fillBasics(user, 'Sensor');
    await user.click(screen.getByRole('button', { name: 'Create flow' }));

    await waitFor(() => expect(mockToast.error).toHaveBeenCalledWith('A flow named "Sensor" already exists in this group'));
    expect(onOpenChange).not.toHaveBeenCalledWith(false);
  });

  it('lets the Repeater rename taken names and previews the final names', async () => {
    const user = userEvent.setup();
    onCreateFlow.mockImplementation(async (_g: string, { name }: CreateFlowOptions) =>
      createdFlow(`f${++counter}`, name === 'Sensor 1' ? 'Sensor 1 (2)' : name));
    renderDialog(true, [group]);
    await fillBasics(user, 'Sensor');

    expect(screen.getByText('Sensor 1 (2)')).toBeInTheDocument();
    expect(screen.getByText('Sensor 2 (2)')).toBeInTheDocument();
    expect(screen.getByRole('status')).toHaveTextContent('2 names are already used');

    await user.click(screen.getByRole('button', { name: 'Create 2 flows' }));

    await waitFor(() => expect(onCreateFlow).toHaveBeenCalledTimes(2));
    expect(onCreateFlow.mock.calls.every((call) => call[1].autoRename === true)).toBe(true);
    expect(mockToast.success).toHaveBeenCalledWith('2 flows created (1 renamed to keep the names unique)');
  });

  it('fills the defaults of the connector of the new output', async () => {
    const user = userEvent.setup();
    renderDialog();
    await fillBasics(user, 'Sensor');

    expect(screen.getByLabelText(/^Output directory/)).toHaveValue('./out');
  });

  it('resets the form when the dialog closes, and keeps it while the parent re-renders', async () => {
    const user = userEvent.setup();
    const connectors = [fileConnector, brokerConnector];
    const dialog = (open: boolean) => (
      <CreateFlowDialog
        open={open}
        onOpenChange={onOpenChange}
        groupId="g1"
        latestConnectors={connectors}
        onCreateFlow={onCreateFlow}
        onCreateOutput={onCreateOutput}
      />
    );
    const { rerender } = render(dialog(true));
    await fillBasics(user, 'Sensor');
    const outputDir = screen.getByLabelText(/^Output directory/);
    await user.clear(outputDir);
    await user.type(outputDir, './data');

    // A parent re-render with the same catalog keeps what was typed
    rerender(dialog(true));
    expect(screen.getByLabelText(/^Output directory/)).toHaveValue('./data');

    rerender(dialog(false));
    rerender(dialog(true));
    expect(flowName()).toHaveValue('');
    expect(screen.getByLabelText(/^Output directory/)).toHaveValue('./out');
  });
});

