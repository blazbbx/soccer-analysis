import { describe, expect, it } from 'vitest';
import { screen } from '@testing-library/react';
import { Route, Routes } from 'react-router-dom';
import { renderWithProviders } from '../../testing/renderWithProviders';
import { oidcState, signInAs, signOut } from '../../testing/oidc';
import { ROLES, type Role } from '../../types/roles';
import { ViewRoute } from './ViewRoute';

const renderAdminRoute = (allowedViews: Role[]) =>
  renderWithProviders(
    <Routes>
      <Route path="/" element={<div>home page</div>} />
      <Route path="/login" element={<div>login page</div>} />
      <Route element={<ViewRoute allowedViews={allowedViews} />}>
        <Route path="/admin" element={<div>admin page</div>} />
      </Route>
    </Routes>,
    { route: '/admin' },
  );

describe('ViewRoute', () => {
  it('az engedélyezett szerepkörű felhasználónak megmutatja a beágyazott oldalt', () => {
    signInAs(ROLES.ADMIN);
    renderAdminRoute([ROLES.ADMIN]);
    expect(screen.getByText('admin page')).toBeInTheDocument();
  });

  it('a JWT-ből kiolvasott szerepkör dönt: az edzőt a főoldalra irányítja, ha csak az admin engedélyezett', () => {
    signInAs(ROLES.COACH);
    renderAdminRoute([ROLES.ADMIN]);
    expect(screen.queryByText('admin page')).not.toBeInTheDocument();
    expect(screen.getByText('home page')).toBeInTheDocument();
  });

  it('több engedélyezett szerepkör közül bármelyik elég', () => {
    signInAs(ROLES.COACH);
    renderAdminRoute([ROLES.ADMIN, ROLES.COACH]);
    expect(screen.getByText('admin page')).toBeInTheDocument();
  });

  it('bejelentkezés nélkül az AuthProvider kapuja a védett tartalmat sem rendereli, hanem bejelentkezést indít', () => {
    // Because of this, the `!user` branch of ViewRoute is practically unreachable under the real AuthProvider (only on the /registration page).
    signOut();
    renderAdminRoute([ROLES.ADMIN]);
    expect(screen.queryByText('admin page')).not.toBeInTheDocument();
    expect(screen.queryByText('login page')).not.toBeInTheDocument();
    expect(oidcState.current.signinRedirect).toHaveBeenCalledTimes(1);
  });
});
