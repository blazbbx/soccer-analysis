import { describe, expect, it, vi } from 'vitest';
import { act, screen, waitFor } from '@testing-library/react';
import { fakeApi } from '../../testing/api';
import { renderWithProviders } from '../../testing/renderWithProviders';
import type { ChatMessageResponse, TeamResponse } from '../../api/generated/model';
import { Chat } from './Chat';
import { useTeamChatSSE } from './hooks/useTeamChatSSE';

// The channel of the live messages is a fetch-based SSE reader, which jsdom does not serve. Instead we capture the callback
// passed when the hook is called, and the test "sends" a message through it as the server would (see pushFromServer).
vi.mock('./hooks/useTeamChatSSE', () => ({ useTeamChatSSE: vi.fn() }));

// The ID of the signed-in user is the default of testing/oidc.ts (profile.sub), and the name is "Teszt Elek".
const ME = 'user-1';

const falcons: TeamResponse = {
  id: 't1',
  name: 'Falcons',
  coaches: [{ id: 'c1', firstName: 'Anna', lastName: 'Kovács' }],
  players: [
    { id: 'p1', firstName: 'Béla', lastName: 'Nagy' },
    { id: 'p2', firstName: 'Csaba', lastName: 'Tóth' },
  ],
};
const eagles: TeamResponse = { id: 't2', name: 'Eagles', coaches: [], players: [] };

const message = (overrides: ChatMessageResponse): ChatMessageResponse => ({
  teamId: 't1',
  createdAt: '2026-12-10T10:00:00',
  ...overrides,
});

const ownMessage = message({ id: 'm1', senderId: ME, senderName: 'Teszt Elek', content: 'Hello team' });
const othersMessage = message({ id: 'm2', senderId: 'u2', senderName: 'Dóra Szabó', content: 'Training at six?' });

// The team list of the page is the role-based team catalog; the roster of the selected team comes from the team itself.
const catalogOf = (teams: TeamResponse[]) => ({
  items: teams.map(({ id, name }) => ({ id, name })),
  total: teams.length,
  partial: false,
  page: 0,
  size: teams.length,
  totalPages: 1,
});

const stubBackend = ({ teams = [falcons, eagles], t1 = [] as ChatMessageResponse[] } = {}) => {
  fakeApi.on('GET', '/api/teams/catalog', catalogOf(teams));
  for (const team of teams) fakeApi.on('GET', `/api/teams/${team.id}`, team);
  fakeApi.on('GET', '/api/teams/t1/chat', { messages: t1, hasMore: false });
  fakeApi.on('GET', '/api/teams/t1/chat/clips', []);
  fakeApi.on('GET', '/api/teams/t2/chat/clips', []);
};

/** The message arrives as if it had come from the server over the SSE channel. */
const pushFromServer = (incoming: ChatMessageResponse) => {
  const onMessage = vi.mocked(useTeamChatSSE).mock.lastCall![1];
  act(() => onMessage(incoming));
};

const input = () => screen.getByPlaceholderText('Type a message...');
const sendButton = () => screen.getByRole('button', { name: 'Send' });

describe('Chat', () => {
  it('csapat nélkül üzenetet mutat', async () => {
    fakeApi.on('GET', '/api/teams/catalog', catalogOf([]));
    renderWithProviders(<Chat />);
    expect(await screen.findByText('You are not a member of any team.')).toBeInTheDocument();
  });

  it('az első csapatot választja ki: fejléc, tagok listája, üres előzménynél felszólítás', async () => {
    stubBackend();
    renderWithProviders(<Chat />);

    expect(await screen.findByRole('heading', { name: 'Falcons' })).toBeInTheDocument();
    expect(await screen.findByText('Anna Kovács')).toBeInTheDocument(); // the roster is a separate request
    expect(screen.getByText('Béla Nagy')).toBeInTheDocument();
    expect(screen.getByText('Csaba Tóth')).toBeInTheDocument();
    expect(screen.getByText('Coach')).toBeInTheDocument();
    expect(screen.getAllByText('Player')).toHaveLength(2);
    expect(screen.getByText('(3)')).toBeInTheDocument(); // number of members
    expect(await screen.findByText('No messages yet. Start the conversation!')).toBeInTheDocument();
  });

  it('kirajzolja az előzményt: mások üzeneténél látszik a feladó neve, a sajátnál nem', async () => {
    stubBackend({ t1: [ownMessage, othersMessage] });
    renderWithProviders(<Chat />);

    expect(await screen.findByText('Hello team')).toBeInTheDocument();
    expect(screen.getByText('Training at six?')).toBeInTheDocument();
    expect(screen.getByText('Dóra Szabó')).toBeInTheDocument();
    expect(screen.queryByText('Teszt Elek')).not.toBeInTheDocument();
  });

  it('üzenetküldés: a levágott szöveg a szerverre megy, megjelenik, a mező kiürül, az SSE-visszhang nem duplázza', async () => {
    stubBackend();
    fakeApi.on('POST', '/api/teams/t1/chat', (request) =>
      message({ id: 'm9', senderId: ME, senderName: 'Teszt Elek', content: request.body.content }),
    );
    const { user } = renderWithProviders(<Chat />);

    await screen.findByText('No messages yet. Start the conversation!');
    await user.type(input(), '  See you at 6  {Enter}');

    expect(await screen.findByText('See you at 6')).toBeInTheDocument();
    expect(fakeApi.calls('POST', '/api/teams/t1/chat').map((call) => call.body)).toEqual([{ content: 'See you at 6' }]);
    expect(input()).toHaveValue('');

    // The server also sends the same message back over the SSE channel: by its ID it must not appear twice.
    pushFromServer(message({ id: 'm9', senderId: ME, senderName: 'Teszt Elek', content: 'See you at 6' }));
    expect(screen.getAllByText('See you at 6')).toHaveLength(1);
  });

  it('a küldés gomb üres vagy csak szóközt tartalmazó szövegnél tiltott, a Shift+Enter nem küld', async () => {
    stubBackend();
    const { user } = renderWithProviders(<Chat />);

    await screen.findByText('No messages yet. Start the conversation!');
    expect(sendButton()).toBeDisabled();

    await user.type(input(), '   ');
    expect(sendButton()).toBeDisabled();

    await user.clear(input());
    await user.type(input(), 'a{Shift>}{Enter}{/Shift}b');
    expect(input()).toHaveValue('a\nb'); // new line, not a send
    expect(sendButton()).toBeEnabled();
    expect(fakeApi.calls('POST', '/api/teams/t1/chat')).toHaveLength(0);
  });

  it('az élő csatornán érkező üzenet megjelenik, az azonos azonosítójú másodpéldány nem', async () => {
    stubBackend({ t1: [ownMessage] });
    renderWithProviders(<Chat />);
    await screen.findByText('Hello team');

    const incoming = message({ id: 'm5', senderId: 'u3', senderName: 'Gábor Varga', content: 'Running late' });
    pushFromServer(incoming);
    expect(await screen.findByText('Running late')).toBeInTheDocument();
    expect(screen.getByText('Gábor Varga')).toBeInTheDocument();

    pushFromServer(incoming);
    expect(screen.getAllByText('Running late')).toHaveLength(1);
  });

  it('csapatváltáskor a másik csapat előzményét tölti be', async () => {
    stubBackend({ t1: [othersMessage] });
    fakeApi.on('GET', '/api/teams/t2/chat', {
      messages: [message({ id: 'e1', teamId: 't2', senderId: 'u7', senderName: 'Zoltán Fehér', content: 'Eagles only' })],
      hasMore: false,
    });
    const { user } = renderWithProviders(<Chat />);
    await screen.findByText('Training at six?');

    await user.click(screen.getByRole('combobox'));
    await user.click(await screen.findByRole('option', { name: /Eagles/ }));

    expect(await screen.findByText('Eagles only')).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Eagles' })).toBeInTheDocument();
    await waitFor(() => expect(screen.queryByText('Training at six?')).not.toBeInTheDocument());
  });
});
