import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ReplayOutputDialog } from './ReplayOutputDialog';
import { openedRecording, rabbitConnector } from '../../../test/replayFixtures';

const [broker] = openedRecording().header.outputs;

describe('ReplayOutputDialog', () => {
  it('edits the settings and the password of an output', async () => {
    const onSave = vi.fn();
    render(<ReplayOutputDialog output={broker} connector={rabbitConnector} config={broker.connectorConfig} onSave={onSave} onCancel={vi.fn()} />);

    expect(screen.getByText('Output broker')).toBeInTheDocument();
    expect(screen.getByText(/The password was not saved/)).toBeInTheDocument();
    await userEvent.type(screen.getByLabelText(/^Password/), 's3cret');
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));

    expect(onSave).toHaveBeenCalledWith({ host: 'localhost', port: 5672, password: 's3cret' });
  });

  it('cannot send to a connector that is not installed', async () => {
    const onCancel = vi.fn();
    render(<ReplayOutputDialog output={broker} connector={null} config={broker.connectorConfig} onSave={vi.fn()} onCancel={onCancel} />);

    expect(screen.getByText(/No connector "rabbitmq" is installed/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Save' })).toBeDisabled();
    await userEvent.click(screen.getByRole('button', { name: 'Cancel' }));
    expect(onCancel).toHaveBeenCalled();
  });

  it('is closed without an output', () => {
    render(<ReplayOutputDialog output={null} connector={null} config={{}} onSave={vi.fn()} onCancel={vi.fn()} />);

    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  });
});
