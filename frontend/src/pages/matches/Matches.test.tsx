import { describe, expect, it, vi } from 'vitest';
import { act, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { Route, Routes } from 'react-router-dom';
import { fakeApi } from '../../testing/api';
import { signInAs } from '../../testing/oidc';
import { renderWithProviders } from '../../testing/renderWithProviders';
import { ROLES } from '../../types/roles';
import type { MatchResponse } from '../../api/generated/model/matchResponse';
import type { TeamResponse } from '../../api/generated/model';
import { Matches } from './Matches';

const readyMatch: MatchResponse = {
  id: 'm1',
  homeTeamId: 't1',
  homeTeamName: 'Falcons',
  awayTeamName: 'Wolves',
  matchDate: '2026-11-20T18:00:00',
  encodingStatus: 'COMPLETED',
  mlStatus: 'COMPLETED',
  overallStatus: 'COMPLETED',
};

const analyzingMatch: MatchResponse = {
  id: 'm2',
  homeTeamId: 't9',
  homeTeamName: 'Eagles',
  awayTeamName: 'Bears',
  matchDate: '2026-11-27T10:30:00',
  encodingStatus: 'COMPLETED',
  mlStatus: 'PENDING',
  overallStatus: 'PROCESSING',
};

const ownTeam: TeamResponse = { id: 't1', name: 'Falcons' };

// The list pages come as {items, total, ...}; the own teams are the role-based team catalog.
const pageOf = <T,>(items: T[]) => ({ items, page: 1, size: 20, total: items.length, totalPages: 1 });

// The list lives off three sources: the matches, the own teams and (per card) the match query for status polling.
const stubBackend = ({ matches = [] as MatchResponse[], teams = [] as TeamResponse[] } = {}) => {
  fakeApi.on('GET', '/api/matches', pageOf(matches));
  matches.forEach((match) => fakeApi.on('GET', `/api/matches/${match.id}`, match));
  fakeApi.on('GET', '/api/teams/catalog', {
    ...pageOf(teams.map(({ id, name }) => ({ id, name }))),
    partial: false,
  });
};

const renderMatches = () =>
  renderWithProviders(
    <Routes>
      <Route path="/matches" element={<Matches />} />
      <Route path="/matches/:id" element={<div>match page</div>} />
    </Routes>,
    { route: '/matches' },
  );

describe('Matches', () => {
  it('a mérkőzéseket kártyákon listázza a csapatokkal, a dátummal és az állapottal', async () => {
    stubBackend({ matches: [readyMatch, analyzingMatch] });
    renderMatches();

    expect(await screen.findByText('Falcons')).toBeInTheDocument();
    expect(screen.getByText('Wolves')).toBeInTheDocument();
    expect(screen.getByText('2026-11-20')).toBeInTheDocument();
    expect(screen.getByText('READY')).toBeInTheDocument();

    expect(screen.getByText('Eagles')).toBeInTheDocument();
    expect(screen.getByText('Bears')).toBeInTheDocument();
    expect(screen.getByText('ANALYZING')).toBeInTheDocument();
  });

  it('mérkőzés nélkül üzenetet mutat', async () => {
    stubBackend();
    renderMatches();
    expect(await screen.findByText('No matches available.')).toBeInTheDocument();
  });

  it('a szurkoló nem tölthet fel és nem törölhet, a kártyán "View" áll', async () => {
    stubBackend({ matches: [readyMatch], teams: [ownTeam] });
    signInAs(ROLES.FAN);
    renderMatches();

    await screen.findByText('Falcons');
    expect(screen.queryByRole('button', { name: 'Upload Match' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Delete' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'View' })).toBeInTheDocument();
  });

  it('az edző csak a saját csapata (hazai) mérkőzését törölheti', async () => {
    stubBackend({ matches: [readyMatch, analyzingMatch], teams: [ownTeam] });
    signInAs(ROLES.COACH);
    renderMatches();

    await screen.findByText('Falcons');
    expect(screen.getByRole('button', { name: 'Upload Match' })).toBeInTheDocument();
    expect(screen.getAllByRole('button', { name: 'Delete' })).toHaveLength(1);
  });

  it('az adminisztrátor minden mérkőzést törölhet', async () => {
    stubBackend({ matches: [readyMatch, analyzingMatch], teams: [ownTeam] });
    signInAs(ROLES.ADMIN);
    renderMatches();

    await screen.findByText('Falcons');
    expect(screen.getAllByRole('button', { name: 'Delete' })).toHaveLength(2);
  });

  // The delete dialog asks the user to hold the red button for 5 seconds (HoldToDeleteDialog): the hold runs on
  // requestAnimationFrame and performance.now, which the test drives with a fake clock.
  const HOLD_MS = 5000;

  it('törlés: a gombot 5 másodpercig tartva DELETE kérés megy, és a lista újratöltődik', async () => {
    stubBackend({ matches: [readyMatch], teams: [ownTeam] });
    fakeApi.on('DELETE', '/api/matches/m1', undefined);
    signInAs(ROLES.COACH);
    const { user } = renderMatches();

    await screen.findByText('Falcons');
    await user.click(screen.getByRole('button', { name: 'Delete' }));

    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getByText('Delete Match')).toBeInTheDocument();
    const holdButton = within(dialog).getByText('Hold the red button for 5 seconds');

    vi.useFakeTimers({ toFake: ['requestAnimationFrame', 'cancelAnimationFrame', 'performance'] });
    try {
      // Released too early: nothing is deleted.
      fireEvent.pointerDown(holdButton);
      act(() => void vi.advanceTimersByTime(HOLD_MS / 2));
      fireEvent.pointerUp(holdButton);
      act(() => void vi.advanceTimersByTime(HOLD_MS));
      expect(fakeApi.calls('DELETE', '/api/matches/m1')).toHaveLength(0);

      // The reload after the deletion already gets the empty list back.
      fakeApi.on('GET', '/api/matches', pageOf([]));
      fireEvent.pointerDown(holdButton);
      act(() => void vi.advanceTimersByTime(HOLD_MS + 100));
    } finally {
      vi.useRealTimers();
    }

    await waitFor(() => expect(fakeApi.calls('DELETE', '/api/matches/m1')).toHaveLength(1));
    expect(await screen.findByText('No matches available.')).toBeInTheDocument();
    expect(fakeApi.calls('GET', '/api/matches').length).toBeGreaterThanOrEqual(2);
  });

  it('a megerősítő dialógus mégse gombja nem töröl', async () => {
    stubBackend({ matches: [readyMatch], teams: [ownTeam] });
    signInAs(ROLES.COACH);
    const { user } = renderMatches();

    await screen.findByText('Falcons');
    await user.click(screen.getByRole('button', { name: 'Delete' }));
    const dialog = await screen.findByRole('dialog');
    await user.click(within(dialog).getByRole('button', { name: 'Cancel' }));

    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    expect(fakeApi.calls('DELETE', '/api/matches/m1')).toHaveLength(0);
  });

  it('csak a kész mérkőzés szerkesztő gombja kattintható, és a mérkőzés oldalára visz', async () => {
    stubBackend({ matches: [readyMatch, analyzingMatch], teams: [ownTeam] });
    signInAs(ROLES.COACH);
    const { user } = renderMatches();

    await screen.findByText('Falcons');
    // The chip of a match being processed is not a button (no onClick), only that of a finished one is.
    const editorButtons = screen.getAllByRole('button', { name: 'Editor' });
    expect(editorButtons).toHaveLength(1);

    await user.click(editorButtons[0]);
    expect(await screen.findByText('match page')).toBeInTheDocument();
  });

  it('a feltöltés gomb megnyitja a feltöltő dialógust', async () => {
    stubBackend({ teams: [ownTeam] });
    signInAs(ROLES.COACH);
    const { user } = renderMatches();

    await user.click(await screen.findByRole('button', { name: 'Upload Match' }));
    expect(await screen.findByRole('dialog', { name: 'Upload Match' })).toBeInTheDocument();
  });
});
