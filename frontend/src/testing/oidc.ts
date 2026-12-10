import { vi } from 'vitest';
import type { AuthContextProps } from 'react-oidc-context';
import { KEYCLOAK_CLIENT_ID } from '../constants/auth';
import { ROLES, type Role } from '../types/roles';

/**
 * The stand-in of react-oidc-context (Keycloak) in the tests. setup.ts wires `useAuth` to this,
 * so nothing starts a real OIDC redirect, while the application's own AuthProvider (with the role
 * read from the JWT) runs on the real code.
 *
 * Default state before every test: signed in with the role of the fewest privileges (fan). The AuthProvider
 * renders nothing for a signed-out user, so most components can be tested this way without
 * extra setup; a test should ask explicitly for more privileges or for signing out.
 */
type OidcState = Pick<
  AuthContextProps,
  'isLoading' | 'isAuthenticated' | 'user' | 'error' | 'activeNavigator' | 'signinRedirect' | 'signoutRedirect'
>;

const DEFAULT_ROLE: Role = ROLES.FAN;

/** Unsigned JWT: the application only decodes the payload (AuthContext.parseJwt), it does not verify the signature. */
const fakeAccessToken = (roles: string[]): string => {
  const payload = { resource_access: { [KEYCLOAK_CLIENT_ID]: { roles } } };
  return `header.${btoa(JSON.stringify(payload))}.signature`;
};

const buildState = (user: OidcState['user']): OidcState => ({
  isLoading: false,
  isAuthenticated: user !== null,
  user,
  error: undefined,
  activeNavigator: undefined,
  signinRedirect: vi.fn().mockResolvedValue(undefined),
  signoutRedirect: vi.fn().mockResolvedValue(undefined),
});

const buildUser = (role: Role, profile: { sub?: string; email?: string; name?: string }): OidcState['user'] =>
  ({
    access_token: fakeAccessToken([role]),
    profile: { sub: 'user-1', email: 'user@example.com', name: 'Teszt Elek', ...profile },
  }) as unknown as OidcState['user'];

/** The current state of the mock; the `useAuth` mock returns this on every call. */
export const oidcState: { current: OidcState } = { current: buildState(buildUser(DEFAULT_ROLE, {})) };

/** A signed-in user with the given role. To be called before render. */
export const signInAs = (role: Role, profile: { sub?: string; email?: string; name?: string } = {}): void => {
  oidcState.current = buildState(buildUser(role, profile));
};

/** Signed-out state: the AuthProvider does not render the content but calls `signinRedirect`. */
export const signOut = (): void => {
  oidcState.current = buildState(null);
};

/** The session is still loading (the OIDC client is starting): there is no sign-in, and the redirect cannot start either. */
export const oidcLoading = (): void => {
  oidcState.current = { ...buildState(null), isLoading: true };
};

/** Resets to the default state (fan); setup.ts calls it after every test. */
export const resetOidc = (): void => signInAs(DEFAULT_ROLE);
