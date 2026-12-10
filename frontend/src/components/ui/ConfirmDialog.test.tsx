import { describe, expect, it, vi } from 'vitest';
import { screen } from '@testing-library/react';
import { renderWithProviders } from '../../testing/renderWithProviders';
import { ConfirmDialog } from './ConfirmDialog';

const renderDialog = (props: Partial<React.ComponentProps<typeof ConfirmDialog>> = {}) => {
  const onConfirm = vi.fn();
  const onClose = vi.fn();
  const view = renderWithProviders(
    <ConfirmDialog open title="Delete team" description="This cannot be undone." onConfirm={onConfirm} onClose={onClose} {...props} />,
  );
  return { ...view, onConfirm, onClose };
};

describe('ConfirmDialog', () => {
  it('megjeleníti a címet, a leírást és az alapértelmezett (fordított) gombfeliratokat', () => {
    renderDialog();
    expect(screen.getByRole('dialog', { name: 'Delete team' })).toBeInTheDocument();
    expect(screen.getByText('This cannot be undone.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Cancel' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Delete' })).toBeInTheDocument();
  });

  it('nem danger módban az alapértelmezett megerősítő felirat a "Confirm"', () => {
    renderDialog({ tone: 'default' });
    expect(screen.getByRole('button', { name: 'Confirm' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Delete' })).not.toBeInTheDocument();
  });

  it('a megerősítés meghívja az onConfirm-et, majd bezárja a dialógust', async () => {
    const { user, onConfirm, onClose } = renderDialog();
    await user.click(screen.getByRole('button', { name: 'Delete' }));
    expect(onConfirm).toHaveBeenCalledTimes(1);
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it('a mégse csak bezár, megerősítés nélkül', async () => {
    const { user, onConfirm, onClose } = renderDialog();
    await user.click(screen.getByRole('button', { name: 'Cancel' }));
    expect(onClose).toHaveBeenCalledTimes(1);
    expect(onConfirm).not.toHaveBeenCalled();
  });

  it('a megadott feliratok felülírják az alapértelmezetteket', () => {
    renderDialog({ confirmLabel: 'Remove', cancelLabel: 'Keep' });
    expect(screen.getByRole('button', { name: 'Remove' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Keep' })).toBeInTheDocument();
  });
});
