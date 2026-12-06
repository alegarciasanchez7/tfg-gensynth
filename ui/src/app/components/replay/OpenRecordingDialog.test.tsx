import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { OpenRecordingDialog } from './OpenRecordingDialog';

describe('OpenRecordingDialog', () => {
  it('opens the typed path, adding the extension', async () => {
    const onOpen = vi.fn().mockResolvedValue(true);
    render(<OpenRecordingDialog isOpen onCancel={vi.fn()} onOpen={onOpen} />);

    await userEvent.type(screen.getByLabelText('Recording file'), '/data/runs/plant');
    await userEvent.click(screen.getByRole('button', { name: 'Open' }));

    expect(onOpen).toHaveBeenCalledWith('/data/runs/plant.gsrec');
    expect(screen.getByLabelText('Recording file')).toHaveValue('');
  });

  it('needs a full path', async () => {
    const onOpen = vi.fn();
    render(<OpenRecordingDialog isOpen onCancel={vi.fn()} onOpen={onOpen} />);

    expect(screen.getByRole('button', { name: 'Open' })).toBeDisabled();
    await userEvent.type(screen.getByLabelText('Recording file'), 'runs/plant.gsrec');

    expect(screen.getByText(/Write the full path/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Open' })).toBeDisabled();
  });

  it('keeps the path when the recording does not open, and cancels', async () => {
    const onOpen = vi.fn().mockResolvedValue(false);
    const onCancel = vi.fn();
    render(<OpenRecordingDialog isOpen onCancel={onCancel} onOpen={onOpen} />);

    await userEvent.type(screen.getByLabelText('Recording file'), 'C:\\runs\\a.gsrec{Enter}');
    expect(onOpen).toHaveBeenCalledWith('C:\\runs\\a.gsrec');
    expect(screen.getByLabelText('Recording file')).toHaveValue('C:\\runs\\a.gsrec');

    await userEvent.click(screen.getByRole('button', { name: 'Cancel' }));
    expect(onCancel).toHaveBeenCalled();
  });
});
