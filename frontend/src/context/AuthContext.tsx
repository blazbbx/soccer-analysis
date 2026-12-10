import {
  createContext,
  useContext,
  useMemo,
  useEffect,
  type ReactNode,
} from "react";
import { useAuth as useKeycloakAuth } from "react-oidc-context";
import { type User } from "../types/auth";
import { ROLES, type Role } from "../types/roles";
import { KEYCLOAK_CLIENT_ID } from "../constants/auth";
import { Box, CircularProgress } from "@mui/material";

interface AuthContextType {
  user: User | null;
  token: string | null;
  isLoading: boolean;
  login: () => void;
  logout: () => void;
}

const AuthContext = createContext<AuthContextType | undefined>(undefined);

// The token used to be kept in localStorage. Remove what is left there once, so no old bearer token stays on disk.
try {
  localStorage.removeItem("token");
} catch {
  // Storage can be blocked; then there is nothing to clean up either.
}


const parseJwt = (token: string) => {
  try {
    return JSON.parse(atob(token.split(".")[1]));
  } catch (e) {
    return null;
  }
};

export const AuthProvider = ({ children }: { children: ReactNode }) => {
  const auth = useKeycloakAuth();

  useEffect(() => {
    if (auth.isLoading || auth.isAuthenticated || auth.activeNavigator) {
    return;
  }

  const hasAuthParams = new URLSearchParams(window.location.search).has("code");
  if (hasAuthParams) {
    return;
  }

  if (auth.error) {
    console.error("Autentikációs hiba történt, megállítjuk az átirányítást:", auth.error.message);
    return;
  }

  if (!window.location.pathname.includes('/registration')) {
    const currentPath = window.location.pathname + window.location.search;
    if (currentPath !== '/' && currentPath !== '/login') {
      localStorage.setItem('pendingRedirectPath', currentPath);
    }
    auth.signinRedirect();
  }

  }, [auth.isLoading, auth.isAuthenticated, auth.activeNavigator]);

  // Child queries start in effects, so the token has to be stored before those run.
  // Storing it in an effect lets the first calls go out without a token, get 401,
  // and the 401 handler reloads Keycloak forever.
  // Per tab, like the oidc user it comes from: with localStorage, a second tab signed in as someone else
  // would make this tab's requests go out in that person's name.
  if (auth.isAuthenticated && auth.user?.access_token) {
    sessionStorage.setItem("token", auth.user.access_token);
  }

  const user = useMemo<User | null>(() => {
    if (!auth.isAuthenticated || !auth.user) return null;

    const decodedToken = parseJwt(auth.user.access_token);
    const rawRoles: string[] = decodedToken?.resource_access?.[KEYCLOAK_CLIENT_ID]?.roles ?? [];
    const knownRoles = Object.values(ROLES);
    const roles = rawRoles.filter((role): role is Role => knownRoles.includes(role as Role));

    let extractedRole: Role | null = null;
    switch (true) {
      case roles.includes(ROLES.ADMIN):
        extractedRole = ROLES.ADMIN;
        break;
      case roles.includes(ROLES.CLUB_ADMIN):
        extractedRole = ROLES.CLUB_ADMIN;
        break;
      case roles.includes(ROLES.COACH):
        extractedRole = ROLES.COACH;
        break;
      case roles.includes(ROLES.PLAYER):
        extractedRole = ROLES.PLAYER;
        break;
      case roles.includes(ROLES.PARENT):
        extractedRole = ROLES.PARENT;
        break;
      case roles.includes(ROLES.FAN):
        extractedRole = ROLES.FAN;
        break;
      default:
        extractedRole = null;
    }

    const profile = auth.user.profile as typeof auth.user.profile & {
      given_name?: string;
      family_name?: string;
      preferred_username?: string;
    };
    return {
      id: profile.sub,
      email: profile.email ?? "",
      name: profile.name ?? profile.preferred_username ?? "Ismeretlen",
      firstName: profile.given_name,
      lastName: profile.family_name,
      role: extractedRole ?? ROLES.FAN,
      roles,
    };
  }, [auth.isAuthenticated, auth.user]);

  const login = () => {
    auth.signinRedirect();
  };

  const logout = () => {
    sessionStorage.removeItem("token");
    auth.signoutRedirect();
  };

  const isPublicPage = window.location.pathname.includes('/registration');
  const showApp = !auth.isLoading && (auth.isAuthenticated && user) || isPublicPage;

  return (
    <AuthContext.Provider
      value={{
        user,
        token: auth.user?.access_token || null,
        isLoading: auth.isLoading,
        login,
        logout,
      }}
    >
      {showApp ? children : (
        <Box
          sx={{
            display: 'flex',
            flexDirection: 'column',
            justifyContent: 'center',
            alignItems: 'center',
            height: '100vh',
            width: '100vw',
            backgroundColor: 'background.default',
          }}
        >
          <CircularProgress size={60} thickness={4} sx={{ mb: 3 }} />

        </Box>
      )}
    </AuthContext.Provider>
  );
};


export const useAuth = () => {
  const context = useContext(AuthContext);
  if (context === undefined) {
    throw new Error(
      "A useAuth hookot csak az AuthProvider-en belül lehet használni!",
    );
  }
  return context;
};
