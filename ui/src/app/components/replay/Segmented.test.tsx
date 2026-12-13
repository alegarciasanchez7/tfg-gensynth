import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import { Segmented } from './Segmented';

describe('Segmented', () => {
  it('marks the chosen button and tells which one is picked', () => {
    const onPick = vi.fn();
    render(<Segmented label="Speed" items={[{ value: 1, text: '×1' }, { value: 10, text: '×10' }]} value={1} onPick={onPick} />);

    expect(screen.getByRole('group', { name: 'Speed' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '×1' })).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByRole('button', { name: '×10' })).toHaveAttribute('aria-pressed', 'false');

    fireEvent.click(screen.getByRole('button', { name: '×10' }));
    expect(onPick).toHaveBeenCalledWith(10);
  });
});
