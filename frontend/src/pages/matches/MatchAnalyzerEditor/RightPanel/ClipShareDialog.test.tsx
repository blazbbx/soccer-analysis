import { describe, expect, it, vi } from 'vitest';
import { screen } from '@testing-library/react';
import { renderWithProviders } from '../../../../testing/renderWithProviders';
import { ClipShareDialog } from './ClipShareDialog';

describe('ClipShareDialog', () => {
  it('a megosztási hivatkozás a klip megtekintő oldalára mutat, a böngésző címével', () => {
    renderWithProviders(<ClipShareDialog open onClose={vi.fn()} clipId="c-7" />);

    expect(screen.getByRole('textbox')).toHaveValue(`${window.location.origin}/clip/c-7`);
  });
});
