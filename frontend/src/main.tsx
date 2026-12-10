import "@fontsource/roboto/400.css";
import "@fontsource/roboto/500.css";
import "@fontsource/roboto/700.css";
import "./i18n";
import React from "react";
import ReactDOM from "react-dom/client";
import App from "./App.tsx";
import { LocalizationProvider } from "@mui/x-date-pickers/LocalizationProvider";
import { AdapterDayjs } from "@mui/x-date-pickers/AdapterDayjs";

import { AuthProvider as KeycloakAuthProvider } from "react-oidc-context";

import { AuthProvider } from "./context/AuthContext.tsx";
import { ViewProvider } from "./context/ViewContext.tsx";
import { CustomThemeProvider } from "./context/ThemeContext.tsx";
import { getKeycloakAuthority } from "./api/apiBase";
import { SnackbarProvider } from "./context/SnackbarContext.tsx";
import { KEYCLOAK_CLIENT_ID } from "./constants/auth.ts";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import type { AxiosError } from "axios";

const frontendUrl = import.meta.env.VITE_FRONTEND_URL || window.location.origin;

const oidcConfig = {
  authority: getKeycloakAuthority(),
  client_id: KEYCLOAK_CLIENT_ID,
  redirect_uri: frontendUrl,
  post_logout_redirect_uri: frontendUrl,

  automaticSilentRenew: true,

  onSigninCallback: () => {
    const pendingPath = localStorage.getItem('pendingRedirectPath');
    localStorage.removeItem('pendingRedirectPath');
    window.history.replaceState(
      {},
      document.title,
      pendingPath || '/'
    );
  }
};

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      retry: (failureCount, error) => {
        const status = (error as AxiosError | undefined)?.response?.status;
        if (status === 401 || status === 403) return false;
        return failureCount < 2;
      },
    },
    mutations: {
      retry: false,
    },
  },
});

ReactDOM.createRoot(document.getElementById("root")!).render(
  <React.StrictMode>
    <KeycloakAuthProvider {...oidcConfig}>
      <CustomThemeProvider>
        <SnackbarProvider>
          <QueryClientProvider client={queryClient}>
            <AuthProvider>
              <ViewProvider>
              <LocalizationProvider dateAdapter={AdapterDayjs}>
                <App />
              </LocalizationProvider>
              </ViewProvider>
            </AuthProvider>
          </QueryClientProvider>
        </SnackbarProvider>
      </CustomThemeProvider>
    </KeycloakAuthProvider>
  </React.StrictMode>,
);
