import { describe, expect, it, vi } from 'vitest';
import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { fakeApi } from '../../../testing/api';
import { renderWithProviders } from '../../../testing/renderWithProviders';
import type { TeamResponse } from '../../../api/generated/model/teamResponse';
import type { FieldDetectionPayload, GoalDetectionState } from '../hooks/useMatchUploadFlow';
import { UploadDialog } from './UploadDialog';


// The corner editor is a canvas, which jsdom does not draw. The real component reports the initial corners on mount
// (CornerPreview.tsx: onChange(corners) in an effect); the stand-in imitates this, the rest (dragging, zooming) is not
// part of the dialog's test.
vi.mock('./CornerPreview', async () => {
  const { useEffect } = await import('react');
  return {
    CornerPreview: ({ initialCorners, onChange }: { initialCorners: unknown[]; onChange: (corners: unknown[]) => void }) => {
      useEffect(() => {
        onChange(initialCorners);
      }, [initialCorners, onChange]);
      return <div>corner preview</div>;
    },
  };
});

const teams: TeamResponse[] = [
  { id: 't1', name: 'Falcons' },
  { id: 't2', name: 'Eagles' },
];

const cornersOfField = [
  { x: 10, y: 10 },
  { x: 90, y: 10 },
  { x: 90, y: 60 },
  { x: 10, y: 60 },
];

const fieldDetection: FieldDetectionPayload = {
  defishedImageUrl: 'http://localhost/preview.jpg',
  corners: cornersOfField,
};

const completedGoals = (goals: GoalDetectionState['goals']): GoalDetectionState => ({ status: 'COMPLETED', goals });
const pendingGoals: GoalDetectionState = { status: 'PENDING', goals: [] };

/** A goal with four filled corners, in the order of the model (P1 top left, P2 top right, P3 bottom left, P4 bottom right). */
const fullGoal = {
  corners: [
    { x: 20, y: 20, source: 'detected' },
    { x: 40, y: 20, source: 'detected' },
    { x: 20, y: 40, source: 'detected' },
    { x: 40, y: 40, source: 'detected' },
  ],
};

/** A goal two of whose corners the model did not find: with two missing it does not estimate, the user has to place them. */
const goalMissingTwoCorners = {
  corners: [
    { x: 20, y: 20, source: 'detected' },
    { x: 40, y: 20, source: 'detected' },
    { x: null, y: null, source: 'needs_manual_review' },
    { x: null, y: null, source: 'needs_manual_review' },
  ],
};

type DialogProps = Partial<React.ComponentProps<typeof UploadDialog>>;

const renderDialog = ({ props = {} }: { props?: DialogProps } = {}) => {
  // The home team picker searches the role-based team catalog.
  fakeApi.on('GET', '/api/teams/catalog', {
    items: teams.map(({ id, name }) => ({ id, name })),
    total: teams.length,
    partial: false,
    page: 1,
    size: 20,
    totalPages: 1,
  });
  const handlers = {
    onClose: vi.fn(),
    onUpload: vi.fn(),
    onConfirmCorners: vi.fn().mockResolvedValue(undefined),
  };
  const view = renderWithProviders(
    <UploadDialog
      open
      uploadPhase="idle"
      uploadProgress={null}
      fieldDetection={null}
      goalDetection={pendingGoals}
      error={null}
      teams={teams}
      {...handlers}
      {...props}
    />,
  );
  return { ...view, ...handlers };
};

const mp4 = () => new File(['video'], 'match.mp4', { type: 'video/mp4' });
const fileInput = () => document.querySelector('input[type="file"]') as HTMLInputElement;

type User = ReturnType<typeof userEvent.setup>;

const pickHomeTeam = async (user: User, name: string) => {
  await user.click(screen.getByRole('combobox', { name: /Home Team/ }));
  await user.click(await screen.findByRole('option', { name }));
};

// The match setup: the pitch size, the venue and whether the camera has a fisheye lens (no = no lens correction).
const chooseMatchSetup = async (user: User) => {
  await user.click(screen.getByRole('combobox', { name: /Pitch size/ }));
  await user.click(await screen.findByRole('option', { name: 'Futsal (3 m goals)' }));
  await user.click(screen.getByRole('combobox', { name: /Venue/ }));
  await user.click(await screen.findByRole('option', { name: 'Indoor' }));
  await user.click(screen.getByRole('radio', { name: 'No' }));
};

const fillForm = async (user: User) => {
  await pickHomeTeam(user, 'Falcons');
  await user.type(screen.getByLabelText('Away Team (Name)'), 'Wolves');
  await user.type(screen.getByLabelText('Match Date'), '2026-12-10');
  await chooseMatchSetup(user);
  await user.upload(fileInput(), mp4());
  await screen.findByText(/match\.mp4/);
};

const startButton = () => screen.getByRole('button', { name: 'Start Upload' });

describe('UploadDialog: űrlap', () => {
  it('a feltöltés addig tiltott, amíg a csapat, az ellenfél, a dátum, a pálya- és kameraadatok és a videó nincs megadva', async () => {
    const { user } = renderDialog();
    expect(startButton()).toBeDisabled();

    await pickHomeTeam(user, 'Falcons');
    await user.type(screen.getByLabelText('Away Team (Name)'), 'Wolves');
    await user.type(screen.getByLabelText('Match Date'), '2026-12-10');
    expect(startButton()).toBeDisabled(); // no match setup and no video yet

    await chooseMatchSetup(user);
    expect(startButton()).toBeDisabled(); // no video yet

    await user.upload(fileInput(), mp4());
    await screen.findByText(/match\.mp4/);
    expect(startButton()).toBeEnabled();
  });

  it('a kitöltött űrlap elküldi a csapatot, az ellenfelet, a dátumot, a pálya- és kameraadatokat és a fájlt', async () => {
    const { user, onUpload } = renderDialog();
    await fillForm(user);
    await user.click(startButton());

    expect(onUpload).toHaveBeenCalledTimes(1);
    expect(onUpload).toHaveBeenCalledWith({
      file: expect.objectContaining({ name: 'match.mp4' }),
      homeTeamId: 't1',
      awayTeamName: 'Wolves',
      matchDate: '2026-12-10',
      pitchType: 'FUTSAL',
      venueType: 'INDOOR',
      hasFisheyeLens: false,
      cameraId: null,
    });
  });

  it('nem MP4 fájlt elutasít, hibát mutat, és nem engedi a feltöltést', async () => {
    renderDialog();
    // The browser's file picker would filter by `accept`; here we test the dropzone's own rejection, so the filtering is switched off.
    const lenient = userEvent.setup({ applyAccept: false });
    await lenient.upload(fileInput(), new File(['text'], 'notes.txt', { type: 'text/plain' }));

    expect(await screen.findByText('Only MP4 format videos can be uploaded!')).toBeInTheDocument();
    expect(screen.queryByText(/notes\.txt/)).not.toBeInTheDocument();
    expect(startButton()).toBeDisabled();
  });

  it('a mégse bezárja a dialógust', async () => {
    const { user, onClose } = renderDialog();
    await user.click(screen.getByRole('button', { name: 'Cancel' }));
    expect(onClose).toHaveBeenCalledTimes(1);
  });
});

describe('UploadDialog: feltöltés és feldolgozás közben', () => {
  it('feltöltés közben az előrehaladást mutatja, és nem lehet bezárni', async () => {
    const { user, onClose } = renderDialog({ props: { uploadPhase: 'uploading', uploadProgress: 40 } });

    expect(screen.getByText('Uploading... 40%')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Close' })).toBeDisabled();
    await user.keyboard('{Escape}');
    expect(onClose).not.toHaveBeenCalled();
  });

  it('az előfeldolgozás alatt nem tiltott a bezárás (a háttérben tovább fut, a lista mutatja az állapotot)', async () => {
    const { user, onClose } = renderDialog({ props: { uploadPhase: 'preprocessing' } });

    expect(screen.getByText('Preprocessing...')).toBeInTheDocument();
    expect(screen.getByText('Detecting field corners. This may take up to a minute.')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Close' }));
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it('hibánál a hibaüzenetet mutatja, üzenet nélkül az általánosat', () => {
    const { unmount } = renderDialog({ props: { uploadPhase: 'error', error: 'Upload rejected by the server' } });
    expect(screen.getByText('Upload rejected by the server')).toBeInTheDocument();
    unmount();

    renderDialog({ props: { uploadPhase: 'error', error: null } });
    expect(screen.getByText('Something went wrong. Please try again.')).toBeInTheDocument();
  });
});

describe('UploadDialog: a pálya és a kapuk megerősítése', () => {
  const awaitingCorners = (goalDetection: GoalDetectionState, extra: Partial<FieldDetectionPayload> = {}): DialogProps => ({
    uploadPhase: 'awaiting-corners',
    fieldDetection: { ...fieldDetection, ...extra },
    goalDetection,
  });

  const sendButton = () => screen.getByRole('button', { name: 'Send' });

  it('amíg a kapudetekció fut, a küldés tiltott; a várakozás átugrása után lehetséges', async () => {
    const { user } = renderDialog({ props: awaitingCorners(pendingGoals) });

    expect(screen.getByText('Confirm field corners and jersey colors')).toBeInTheDocument();
    expect(screen.getByText('Looking for goals...')).toBeInTheDocument();
    expect(sendButton()).toBeDisabled();

    await user.click(screen.getByRole('button', { name: 'Continue without waiting' }));
    expect(sendButton()).toBeEnabled();
  });

  it('a megerősítés a pálya sarkait, a javasolt mezszíneket és a kapukat adja át, majd bezár', async () => {
    const suggestedColors = { home: '#ff0000', away: '#0000ff', referee: '#00ff00' };
    const { user, onConfirmCorners, onClose } = renderDialog({
      props: awaitingCorners(completedGoals([fullGoal]), { suggestedColors }),
    });

    expect(screen.getByText('Goal 1')).toBeInTheDocument();
    expect(screen.getByText('4/4 corners')).toBeInTheDocument();
    await user.click(sendButton());

    expect(onConfirmCorners).toHaveBeenCalledTimes(1);
    expect(onConfirmCorners).toHaveBeenCalledWith(
      cornersOfField,
      suggestedColors,
      [{ corners: [{ x: 20, y: 20 }, { x: 40, y: 20 }, { x: 20, y: 40 }, { x: 40, y: 40 }] }],
    );
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it('javaslat nélkül az alapértelmezett (fehér) mezszínekkel és kapu nélkül is elküldhető', async () => {
    const { user, onConfirmCorners } = renderDialog({ props: awaitingCorners(completedGoals([])) });

    expect(screen.getByText(/The system found no goal/)).toBeInTheDocument();
    await user.click(sendButton());

    expect(onConfirmCorners).toHaveBeenCalledWith(
      cornersOfField,
      { home: '#ffffff', away: '#ffffff', referee: '#ffffff' },
      [],
    );
  });

  it('a hiányos kapu (két hiányzó sarok) tiltja a küldést, amíg nincs kitöltve vagy törölve', async () => {
    const { user } = renderDialog({ props: awaitingCorners(completedGoals([goalMissingTwoCorners])) });

    expect(screen.getByText('2 missing')).toBeInTheDocument();
    expect(screen.getByText(/Every corner of every goal must be placed/)).toBeInTheDocument();
    expect(sendButton()).toBeDisabled();

    await user.click(screen.getByRole('button', { name: 'Delete goal' }));
    expect(sendButton()).toBeEnabled();
  });

  it('ha a megerősítés hibázik, a dialógus nyitva marad az újrapróbáláshoz', async () => {
    const { user, onConfirmCorners, onClose } = renderDialog({ props: awaitingCorners(completedGoals([fullGoal])) });
    onConfirmCorners.mockRejectedValueOnce(new Error('server said no'));

    await user.click(sendButton());

    expect(onConfirmCorners).toHaveBeenCalledTimes(1);
    expect(onClose).not.toHaveBeenCalled();
    expect(sendButton()).toBeEnabled();
  });
});
