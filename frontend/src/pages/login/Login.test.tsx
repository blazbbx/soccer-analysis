import { describe, expect, it } from 'vitest';
import { render, screen } from '@testing-library/react';
import { oidcLoading, oidcState, signOut } from '../../testing/oidc';
import { Login } from './Login';

// We do not render with renderWithProviders: when signed out, it would not show even the Login page through the gate of the real
// AuthProvider, whereas here the subject is exactly the page's own redirect logic. Login uses only the Keycloak hook
// and the translation, which need no provider.
describe('Login', () => {
  it('bejelentkezés nélkül átirányít a Keycloak bejelentkezésre, és közben jelzi ezt', () => {
    signOut();
    render(<Login />);
    expect(screen.getByText('Redirecting to Keycloak login...')).toBeInTheDocument();
    expect(oidcState.current.signinRedirect).toHaveBeenCalledTimes(1);
  });

  it('amíg az OIDC-kliens tölt, nem irányít át (a munkamenet még visszaállhat)', () => {
    oidcLoading();
    render(<Login />);
    expect(oidcState.current.signinRedirect).not.toHaveBeenCalled();
  });

  it('bejelentkezett felhasználót nem irányít át újra', () => {
    render(<Login />);
    expect(oidcState.current.signinRedirect).not.toHaveBeenCalled();
  });
});
