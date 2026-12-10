import type { ReactNode } from 'react';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { screen } from '@testing-library/react';
import { Route, Routes } from 'react-router-dom';
import { renderWithProviders } from '../../../testing/renderWithProviders';
import { PlayerProvider } from '../../../player/PlayerProvider';
import { LabelsProvider } from '../../../context/LabelsContext';
import { ViewModeProvider } from '../../../context/ViewModeContext';
import { AnnotationProvider } from '../../../annotation/AnnotationProvider';
import { RecordingProvider } from '../../../context/RecordingContext';
import type { MatchResponse } from '../../../api/generated/model';
import { MatchAnalyzerEditor } from './MatchAnalyzerEditor';

// The providers are in the order of the MatchAnalyzer page. Without a video URL the player is not built (no hls.js,
// no HTMLMediaElement), and for the fan role neither is the right panel (clips, drawing tools), so there is no query.
const Providers = ({ children }: { children: ReactNode }) => (
  <PlayerProvider>
    <LabelsProvider>
      <ViewModeProvider>
        <AnnotationProvider>
          <RecordingProvider>{children}</RecordingProvider>
        </AnnotationProvider>
      </ViewModeProvider>
    </LabelsProvider>
  </PlayerProvider>
);

const match: MatchResponse = {
  id: 'm1',
  homeTeamName: 'Falcons',
  awayTeamName: 'Wolves',
  matchDate: '2026-11-20T18:00:00',
};

// jsdom has no navigator.mediaDevices, but the audio device list (useAudioDevices) queries it on mount.
beforeEach(() => {
  Object.defineProperty(navigator, 'mediaDevices', {
    configurable: true,
    value: {
      enumerateDevices: () => Promise.resolve([]),
      addEventListener: () => {},
      removeEventListener: () => {},
    },
  });
});
afterEach(() => {
  Reflect.deleteProperty(navigator, 'mediaDevices');
});

describe('MatchAnalyzerEditor', () => {
  it('a vissza gomb a mérkőzések listájára visz', async () => {
    const { user } = renderWithProviders(
      <Routes>
        <Route
          path="/matches/:id"
          element={
            <Providers>
              <MatchAnalyzerEditor matchData={match} />
            </Providers>
          }
        />
        <Route path="/matches" element={<div>matches page</div>} />
      </Routes>,
      { route: '/matches/m1' },
    );
    expect(screen.getByText('Falcons')).toBeInTheDocument(); // the editor has been built

    await user.click(screen.getByRole('button', { name: 'Back' }));

    expect(screen.getByText('matches page')).toBeInTheDocument();
    expect(screen.queryByText('Falcons')).not.toBeInTheDocument();
  });
});
