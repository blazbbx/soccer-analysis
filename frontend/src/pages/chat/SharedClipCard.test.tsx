import { describe, expect, it } from 'vitest';
import { screen } from '@testing-library/react';
import { Route, Routes } from 'react-router-dom';
import { renderWithProviders } from '../../testing/renderWithProviders';
import { SharedClipCard } from './SharedClipCard';

const renderCard = () =>
  renderWithProviders(
    <Routes>
      <Route path="/chat" element={<SharedClipCard clip={{ id: 'c1', name: 'Goal', matchDisplayName: 'Falcons vs Wolves' }} />} />
      <Route path="/clip/:clipId" element={<div>clip viewer page</div>} />
    </Routes>,
    { route: '/chat' },
  );

describe('SharedClipCard', () => {
  it('a kártyára kattintva a klip oldalára visz', async () => {
    const { user } = renderCard();

    await user.click(screen.getByRole('link'));

    expect(screen.getByText('clip viewer page')).toBeInTheDocument();
  });

  it('Enter billentyűre is a klip oldalára visz', async () => {
    const { user } = renderCard();

    screen.getByRole('link').focus();
    await user.keyboard('{Enter}');

    expect(screen.getByText('clip viewer page')).toBeInTheDocument();
  });
});
