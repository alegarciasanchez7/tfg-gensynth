import { act, cleanup, fireEvent, render, renderHook, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import type { ConnectorPluginDescriptor } from '../../../../core/types';
import type { SharedOutput } from '../../../../types';
import { NewOutputFields } from './NewOutputFields';
import { useNewOutputForm } from './useNewOutputForm';

const connectors: ConnectorPluginDescriptor[] = [
  {
    pluginId: 'rabbitmq', displayName: 'RabbitMQ', pluginVersion: '1.0.0', description: '', apiVersion: '1.1', external: false,
    fields: [{ key: 'queue', type: 'TEXT', label: 'Queue', tooltip: '', required: true, defaultValue: null, placeholder: '', options: [] }],
  },
  {
    pluginId: 'file', displayName: 'File Output', pluginVersion: '1.0.0', description: '', apiVersion: '1.1', external: false,
    fields: [{ key: 'outputDir', type: 'TEXT', label: 'Output directory', tooltip: '', required: false, defaultValue: './out', placeholder: '', options: [] }],
  },
];
const outputs: SharedOutput[] = [{ id: 'o1', name: 'readings', technology: 'file', connectorConfig: {} }];

function Fields({ fallbackName = '' }: Readonly<{ fallbackName?: string }>) {
  const form = useNewOutputForm(connectors, outputs, fallbackName);
  return (
    <>
      <NewOutputFields form={form} connectors={connectors} namePlaceholder={fallbackName || undefined} />
      <span data-testid="state">{JSON.stringify({ valid: form.valid, options: form.options() })}</span>
    </>
  );
}

const state = () => JSON.parse(screen.getByTestId('state').textContent ?? '{}') as { valid: boolean; options: unknown };

describe('NewOutputFields', () => {
  afterEach(cleanup);

  it('starts with File Output and its defaults, named after the fallback name', () => {
    render(<Fields fallbackName="Sensor" />);

    expect(screen.getByLabelText('Connector')).toHaveValue('file');
    expect(screen.getByLabelText('Output name')).toHaveAttribute('placeholder', 'Sensor');
    expect(state()).toEqual({ valid: true, options: { name: 'Sensor', technology: 'file', connectorConfig: { outputDir: './out' } } });
  });

  it('needs a free name and the required settings of the connector', () => {
    render(<Fields />);
    expect(state().valid).toBe(false);

    fireEvent.change(screen.getByLabelText('Output name'), { target: { value: ' Readings ' } });
    expect(screen.getByRole('alert')).toHaveTextContent('Another output is named "Readings"');
    fireEvent.change(screen.getByLabelText('Output name'), { target: { value: 'queue' } });
    fireEvent.change(screen.getByLabelText('Connector'), { target: { value: 'rabbitmq' } });
    expect(state().valid).toBe(false);

    fireEvent.change(screen.getByLabelText(/^Queue/), { target: { value: 'q' } });
    expect(state()).toEqual({ valid: true, options: { name: 'queue', technology: 'rabbitmq', connectorConfig: { queue: 'q' } } });
  });

  it('goes back to an empty name and the default connector on reset', () => {
    const { result } = renderHook(() => useNewOutputForm(connectors, outputs));
    act(() => {
      result.current.setName('queue');
      result.current.changeConnector('rabbitmq');
    });
    act(() => result.current.reset());

    expect(result.current.name).toBe('');
    expect(result.current.connector?.pluginId).toBe('file');
  });
});
