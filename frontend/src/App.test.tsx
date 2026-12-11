import { describe, expect, it, vi } from 'vitest';
import { screen, within } from '@testing-library/react';
import { fakeApi } from './testing/api';
import { signInAs } from './testing/oidc';
import { renderWithProviders } from './testing/renderWithProviders';
import { ROLES, type Role } from './types/roles';
import App from './App';

// The pages are replaced by simple text stand-ins: the subject of the test is the route guarding (ViewRoute) and the sidebar menu,
// not the page content (their own tests cover that). MainLayout, Sidebar, ViewRoute and the providers are real.
vi.mock('./pages/dashboard/Dashboard', () => ({ DashBoard: () => <div>dashboard page</div> }));
vi.mock('./pages/matches/Matches', () => ({ Matches: () => <div>matches page</div> }));
vi.mock('./pages/matches/MatchAnalyzer', () => ({ MatchAnalyzer: () => <div>match analyzer page</div> }));
vi.mock('./pages/clips/ClipViewer', () => ({ ClipViewer: () => <div>clip viewer page</div> }));
vi.mock('./pages/user/UserPage', () => ({ UserPage: () => <div>user page</div> }));
vi.mock('./pages/teams/Teams', () => ({ Teams: () => <div>teams page</div> }));
vi.mock('./pages/chat/Chat', () => ({ Chat: () => <div>chat page</div> }));
vi.mock('./pages/clubs/Clubs', () => ({ Clubs: () => <div>clubs page</div> }));
vi.mock('./pages/cups/Cups', () => ({ Cups: () => <div>cups page</div> }));
vi.mock('./pages/cups/CupDetailPage', () => ({ CupDetailPage: () => <div>cup detail page</div> }));
vi.mock('./pages/admin/AdminPage', () => ({ AdminPage: () => <div>admin page</div> }));
vi.mock('./pages/travel/Travel', () => ({ Travel: () => <div>travel page</div> }));
vi.mock('./pages/homework/Homework', () => ({ Homework: () => <div>homework page</div> }));
vi.mock('./pages/homework/assignee/AssignmentPage', () => ({ AssignmentPage: () => <div>assignment page</div> }));
vi.mock('./pages/homework/coach/HomeworkDetail', () => ({ HomeworkDetail: () => <div>homework detail page</div> }));
vi.mock('./pages/homework/coach/HomeworkEditor', () => ({ HomeworkEditor: () => <div>homework editor page</div> }));
vi.mock('./pages/children/ChildProfilePage', () => ({ ChildProfilePage: () => <div>child profile page</div> }));
vi.mock('./pages/registration/InviteAcceptPage', () => ({ InviteAcceptPage: () => <div>invite accept page</div> }));
vi.mock('./pages/login/Login', () => ({ Login: () => <div>login page</div> }));
vi.mock('./pages/registration/Registration', () => ({ Registration: () => <div>registration page</div> }));

const ALL_ROLES: Role[] = [ROLES.ADMIN, ROLES.CLUB_ADMIN, ROLES.COACH, ROLES.PLAYER, ROLES.PARENT, ROLES.FAN];
const WITHOUT_FANS: Role[] = [ROLES.ADMIN, ROLES.CLUB_ADMIN, ROLES.COACH, ROLES.PLAYER, ROLES.PARENT];
const STAFF: Role[] = [ROLES.ADMIN, ROLES.CLUB_ADMIN, ROLES.COACH];

/**
 * The access matrix: which role may open which page and which menu item it sees. The single source for this test:
 * both the route guard and the menu are checked against it, so a mismatch between the two (the menu points to a page
 * that the route guard forbids, or the other way round) makes the test fail.
 *
 * The matrix deliberately stands apart from the shared definition in the production code (constants/routeAccess.ts): if it were read
 * from there, the test would verify itself. The shared definition removes the possibility of the two lists diverging, while this test
 * pins its values and its wiring (which page uses which entry).
 *
 * Note: the matrix pins the current behaviour (a regression lock), it does not come from an external specification. If the
 * permissions change deliberately, it has to be updated here too; the mismatch is then a sign of the change, not a bug in the test.
 * It covers the UI only: the actual authorization is enforced by the backend.
 */
const ACCESS: { path: string; page: string; menu: string | null; roles: Role[] }[] = [
  { path: '/', page: 'dashboard page', menu: 'Dashboard', roles: ALL_ROLES },
  { path: '/matches', page: 'matches page', menu: 'Matches', roles: ALL_ROLES },
  { path: '/matches/m1', page: 'match analyzer page', menu: null, roles: ALL_ROLES },
  { path: '/clip/c1', page: 'clip viewer page', menu: null, roles: ALL_ROLES },
  { path: '/user', page: 'user page', menu: null, roles: ALL_ROLES },
  { path: '/travel', page: 'travel page', menu: 'Travel', roles: WITHOUT_FANS },
  { path: '/homework', page: 'homework page', menu: 'Homework', roles: WITHOUT_FANS },
  { path: '/homework/assignments/a1', page: 'assignment page', menu: null, roles: WITHOUT_FANS },
  { path: '/homework/new', page: 'homework editor page', menu: null, roles: STAFF },
  { path: '/homework/h1', page: 'homework detail page', menu: null, roles: STAFF },
  { path: '/homework/h1/edit', page: 'homework editor page', menu: null, roles: STAFF },
  { path: '/chat', page: 'chat page', menu: 'Team Chat', roles: WITHOUT_FANS },
  { path: '/clubs', page: 'clubs page', menu: 'Clubs', roles: [ROLES.ADMIN, ROLES.CLUB_ADMIN] },
  { path: '/teams', page: 'teams page', menu: 'Teams', roles: [ROLES.ADMIN, ROLES.COACH, ROLES.PLAYER, ROLES.PARENT] },
  { path: '/cups', page: 'cups page', menu: 'Cups', roles: ALL_ROLES },
  { path: '/cups/c1', page: 'cup detail page', menu: null, roles: ALL_ROLES },
  { path: '/admin', page: 'admin page', menu: 'Admin', roles: [ROLES.ADMIN] },
  { path: '/children/p1', page: 'child profile page', menu: null, roles: [ROLES.PARENT] },
];

const DASHBOARD = 'dashboard page';

// The sidebar asks the backend for the views (memberships) of the user and for the homework counter; the content is not the subject here.
const stubSidebarRequests = () => {
  fakeApi.on('GET', '/api/me/views', {});
  fakeApi.on('GET', '/api/me/homeworks/summary', { open: 0, toReview: 0 });
  fakeApi.on('GET', '/api/me/children', []);
};

// App uses its own BrowserRouter, so the route is given by the browser's address.
const renderAppAt = (path: string) => {
  window.history.pushState({}, '', path);
  return renderWithProviders(<App />, { withRouter: false });
};

const menuLabels = () =>
  within(screen.getByRole('list'))
    .getAllByRole('button')
    .map((button) => button.textContent)
    .sort();

for (const role of ALL_ROLES) {
  describe(`szerepkör: ${role}`, () => {
    for (const { path, page, roles } of ACCESS) {
      const allowed = roles.includes(role);

      it(`${path}: ${allowed ? 'megnyílik' : 'a főoldalra irányít'}`, () => {
        signInAs(role);
        stubSidebarRequests();
        renderAppAt(path);

        expect(screen.getByText(allowed ? page : DASHBOARD)).toBeInTheDocument();
        if (!allowed) expect(screen.queryByText(page)).not.toBeInTheDocument();
      });
    }

    it('a menü pontosan a számára elérhető oldalakat mutatja', () => {
      signInAs(role);
      stubSidebarRequests();
      renderAppAt('/');

      const expected = ACCESS.filter((row) => row.menu && row.roles.includes(role)).map((row) => row.menu as string);
      expect(menuLabels()).toEqual(expected.sort());
    });

    it('minden menüpont a saját oldalára visz', async () => {
      signInAs(role);
      stubSidebarRequests();
      const { user } = renderAppAt('/');

      for (const row of ACCESS.filter((r) => r.menu && r.roles.includes(role))) {
        // The homework item carries a counter badge, so its accessible name is "0 Homework".
        const name = new RegExp(`^(\\d+ )?${row.menu}$`);
        await user.click(within(screen.getByRole('list')).getByRole('button', { name }));
        expect(screen.getByText(row.page)).toBeInTheDocument();
      }
    });
  });
}

describe('App: további útvonalak', () => {
  it('ismeretlen útvonal a főoldalra irányít', () => {
    signInAs(ROLES.FAN);
    stubSidebarRequests();
    renderAppAt('/nincs-ilyen-oldal');
    expect(screen.getByText(DASHBOARD)).toBeInTheDocument();
  });

  it('az oldalsáv alján a profilra kattintva a felhasználói oldal nyílik meg', async () => {
    signInAs(ROLES.FAN, { name: 'Teszt Elek' });
    stubSidebarRequests();
    const { user } = renderAppAt('/');

    await user.click(screen.getByText('Teszt Elek'));

    expect(screen.getByText('user page')).toBeInTheDocument();
  });

  it('a bejelentkező oldal a menüsávos elrendezésen kívül nyílik meg', () => {
    signInAs(ROLES.FAN);
    stubSidebarRequests();
    renderAppAt('/login');

    expect(screen.getByText('login page')).toBeInTheDocument();
    expect(screen.queryByRole('list')).not.toBeInTheDocument(); // no sidebar
  });
});
