import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { ConnectorPluginDescriptor } from '../../../../core/types';
import type { SharedOutput } from '../../../../types';
import { CreateOutputDialog } from './CreateOutputDialog';

vi.mock('sonner', () => ({ toast: { success: vi.fn(), error: vi.fn() } }));

const connectors: ConnectorPluginDescriptor[] = [
  {
    pluginId: 'rabbitmq', displayName: 'RabbitMQ', pluginVersion: '1.0.0', description: '', apiVersion: '1.1', external: false,
    fields: [{ key: 'queue', type: 'TEXT', label: 'Queue', tooltip: '', required: true, defaultValue: null, placeholder: '', options: [] }],
  },
  {
    pluginId: 'file', displayName: 'File Output', pluginVersion: '1.0.0', description: '', apiVersion: '1.1', external: false,
    fields: [{ key: 'outputDir', type: 'TEXT', label: 'Output directory', tooltip: '', required: false, defaultValue: null, placeholder: 'Session folder', options: [] }],
  },
];
const existing: SharedOutput = { id: 'o1', name: 'readings', technology: 'file', connectorConfig: {} };

function renderDialog(onCreate = vi.fn((options: Omit<SharedOutput, 'id'>) => Promise.resolve({ ...options, id: 'new' }))) {
  const onCreated = vi.fn();
  render(<CreateOutputDialog open onOpenChange={vi.fn()} connectors={connectors} outputs={[existing]} onCreate={onCreate} onCreated={onCreated} />);
  return { onCreate, onCreated };
}

describe('CreateOutputDialog', () => {
  afterEach(cleanup);

  it('starts with File Output and creates the output with its settings', async () => {
    const { onCreate, onCreated } = renderDialog();
    expect(screen.getByLabelText('Connector')).toHaveValue('file');

    fireEvent.change(screen.getByLabelText('Output name'), { target: { value: ' plant ' } });
    fireEvent.click(screen.getByRole('button', { name: 'Create output' }));

    await vi.waitFor(() => expect(onCreated).toHaveBeenCalledWith(expect.objectContaining({ id: 'new', name: 'plant' })));
    expect(onCreate).toHaveBeenCalledWith({ name: 'plant', technology: 'file', connectorConfig: expect.any(Object) });
  });

  it('refuses a name another output has, ignoring case', () => {
    renderDialog();
    fireEvent.change(screen.getByLabelText('Output name'), { target: { value: 'READINGS' } });

    expect(screen.getByRole('alert')).toHaveTextContent('Another output is named "READINGS"');
    expect(screen.getByRole('button', { name: 'Create output' })).toBeDisabled();
  });

  it('needs the required settings of the chosen connector', () => {
    renderDialog();
    fireEvent.change(screen.getByLabelText('Output name'), { target: { value: 'queue' } });
    fireEvent.change(screen.getByLabelText('Connector'), { target: { value: 'rabbitmq' } });

    expect(screen.getByRole('button', { name: 'Create output' })).toBeDisabled();
  });
});
