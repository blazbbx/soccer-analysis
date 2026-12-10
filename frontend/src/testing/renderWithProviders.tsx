import type { ReactElement, ReactNode } from 'react';
import { render, type RenderOptions } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { LocalizationProvider } from '@mui/x-date-pickers/LocalizationProvider';
import { AdapterDayjs } from '@mui/x-date-pickers/AdapterDayjs';
import { AuthProvider } from '../context/AuthContext';
import { ViewProvider } from '../context/ViewContext';
import { ChildrenProvider } from '../context/ChildrenContext';
import { CustomThemeProvider } from '../context/ThemeContext';
import { SnackbarProvider } from '../context/SnackbarContext';

interface RenderWithProvidersOptions extends Omit<RenderOptions, 'wrapper'> {
  /** Initial URL in the MemoryRouter. */
  route?: string;
  /**
   * By default the component runs inside a MemoryRouter. `App` contains its own BrowserRouter, and a Router cannot
   * be nested into another, so for the `App` test this is `false`: the route is then given by the browser's address
   * (`window.history.pushState`), the `route` option has no effect.
   */
  withRouter?: boolean;
}

/**
 * Renders the component with the providers of the application, in the order of main.tsx
 * (the mock of oidc.ts stands in for KeycloakAuthProvider). If main.tsx gets a new provider,
 * it has to be added here too: a missing provider reports itself with an error ("must be used within ...").
 *
 * By default it runs with a user signed in with the fan role; for another role call
 * `signInAs(role)` before render, for the signed-out state `signOut()` (oidc.ts).
 */
export function renderWithProviders(
  ui: ReactElement,
  { route = '/', withRouter = true, ...options }: RenderWithProvidersOptions = {},
) {
  // A new client per test instance: the cache does not leak between tests, and retrying does not slow down the error cases.
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });

  const Wrapper = ({ children }: { children: ReactNode }) => (
    <CustomThemeProvider>
      <SnackbarProvider>
        <QueryClientProvider client={queryClient}>
          <AuthProvider>
            <ViewProvider>
              <ChildrenProvider>
                <LocalizationProvider dateAdapter={AdapterDayjs}>
                  {withRouter ? <MemoryRouter initialEntries={[route]}>{children}</MemoryRouter> : children}
                </LocalizationProvider>
              </ChildrenProvider>
            </ViewProvider>
          </AuthProvider>
        </QueryClientProvider>
      </SnackbarProvider>
    </CustomThemeProvider>
  );

  return {
    user: userEvent.setup(),
    queryClient,
    ...render(ui, { wrapper: Wrapper, ...options }),
  };
}
