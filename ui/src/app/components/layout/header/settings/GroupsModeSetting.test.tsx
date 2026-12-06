import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { OutputMode } from '../../../../types';

const { mockUseApp } = vi.hoisted(() => ({ mockUseApp: vi.fn() }));

vi.mock('../../../../context', () => ({
  useApp: () => mockUseApp(),
}));

import { GroupsModeSetting } from './GroupsModeSetting';

const updateGroupsMode = vi.fn();

function renderWith(groupsMode: OutputMode) {
  mockUseApp.mockReturnValue({
    state: { settings: { tick: { mode: 'FIXED_RATE', value: 1, unit: 'SECONDS' }, groupsMode } },
    actions: { updateGroupsMode },
  });
  return render(<GroupsModeSetting />);
}

describe('GroupsModeSetting', () => {
  beforeEach(() => {
    updateGroupsMode.mockReset();
    updateGroupsMode.mockResolvedValue(undefined);
  });

  afterEach(() => cleanup());

  it('shows how the groups run now', () => {
    renderWith('sequential');

    expect(screen.getByRole('radio', { name: 'Sequential' })).toHaveAttribute('aria-checked', 'true');
    expect(screen.getByRole('radio', { name: 'Parallel' })).toHaveAttribute('aria-checked', 'false');
  });

  it('changes the groups mode', async () => {
    renderWith('parallel');

    fireEvent.click(screen.getByRole('radio', { name: 'Sequential' }));

    await waitFor(() => expect(updateGroupsMode).toHaveBeenCalledWith('sequential'));
  });

  it('does nothing when the current mode is chosen again', () => {
    renderWith('parallel');

    fireEvent.click(screen.getByRole('radio', { name: 'Parallel' }));

    expect(updateGroupsMode).not.toHaveBeenCalled();
  });

  it('keeps working when the Core rejects the change', async () => {
    updateGroupsMode.mockRejectedValue(new Error('rejected'));
    renderWith('parallel');

    fireEvent.click(screen.getByRole('radio', { name: 'Sequential' }));

    await waitFor(() => expect(updateGroupsMode).toHaveBeenCalledTimes(1));
    expect(screen.queryByLabelText('Applying')).not.toBeInTheDocument();
  });
});
