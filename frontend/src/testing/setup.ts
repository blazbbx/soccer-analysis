// The shared setup of the component-test project (vite.config.ts: "components"), it runs before every test.
import '@testing-library/jest-dom/vitest';
import { cleanup } from '@testing-library/react';
import { afterEach, beforeEach, vi } from 'vitest';
import i18n from '../i18n';
import { fakeApi } from './api';
import { resetOidc } from './oidc';

// State driven by the tests instead of the Keycloak client (see oidc.ts). The app only uses useAuth.
vi.mock('react-oidc-context', async () => {
  const { oidcState } = await import('./oidc');
  return { useAuth: () => oidcState.current };
});

// A fake backend server instead of the HTTP layer (see api.ts): the generated clients are real, only the request is fake.
// The other exports of the module (the error handlers, the unauthorized handling) stay real.
vi.mock('../api/axiosInstance', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../api/axiosInstance')>()),
  ...(await import('./api')).axiosInstanceMock,
}));

// jsdom does not implement some browser APIs that the components use.
Element.prototype.scrollIntoView = vi.fn();

beforeEach(async () => {
  // Deterministic language: the LanguageDetector would otherwise choose from the navigator.language of jsdom and from localStorage.
  await i18n.changeLanguage('en');
});

afterEach(() => {
  // Without Vitest globals, Testing Library does not clean up automatically.
  cleanup();
  localStorage.clear();
  sessionStorage.clear();
  resetOidc();

  // An unregistered API request returns an error to the component, which could hide behind an error state: that is why the test fails here.
  const unmocked = fakeApi.unmockedRequests();
  fakeApi.reset();
  if (unmocked.length > 0) {
    throw new Error(`Unmocked API requests during the test: ${[...new Set(unmocked)].join(', ')}`);
  }
});
