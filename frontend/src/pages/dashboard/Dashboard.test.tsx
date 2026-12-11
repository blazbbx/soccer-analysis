import { describe, expect, it } from 'vitest';
import { screen } from '@testing-library/react';
import { Route, Routes } from 'react-router-dom';
import { fakeApi } from '../../testing/api';
import { signInAs } from '../../testing/oidc';
import { renderWithProviders } from '../../testing/renderWithProviders';
import { ROLES } from '../../types/roles';
import { DashBoard } from './Dashboard';

// The home page fires three queries (matches, own teams, cups); the subject of the test is the button, the content is empty.
const emptyPage = { items: [], page: 1, size: 20, total: 0, totalPages: 1 };
const stubBackend = () => {
  fakeApi.on('GET', '/api/matches', emptyPage);
  fakeApi.on('GET', '/api/teams/catalog', { ...emptyPage, partial: false });
  fakeApi.on('GET', '/api/cups', emptyPage);
  fakeApi.on('GET', '/api/clubs', emptyPage);
  fakeApi.on('GET', '/api/me/homeworks/summary', { open: 0, toReview: 0 }); // the staff roles see the homework card
};

describe('DashBoard', () => {
  it('a "View All" gomb a mérkőzések oldalára visz', async () => {
    stubBackend();
    const { user } = renderWithProviders(
      <Routes>
        <Route path="/" element={<DashBoard />} />
        <Route path="/matches" element={<div>matches page</div>} />
      </Routes>,
    );
    await screen.findByText('No matches yet.'); // wait for the loading so that the queries do not run after the click

    await user.click(screen.getByRole('button', { name: 'View All' }));

    expect(screen.getByText('matches page')).toBeInTheDocument();
    expect(screen.queryByText('No matches yet.')).not.toBeInTheDocument();
  });

  it('a klubadminisztrátornál a "View All" gomb a klubok oldalára visz', async () => {
    stubBackend();
    signInAs(ROLES.CLUB_ADMIN);
    const { user } = renderWithProviders(
      <Routes>
        <Route path="/" element={<DashBoard />} />
        <Route path="/clubs" element={<div>clubs page</div>} />
      </Routes>,
    );
    await screen.findByText('View All');

    await user.click(screen.getByRole('button', { name: 'View All' }));

    expect(screen.getByText('clubs page')).toBeInTheDocument();
  });
});
