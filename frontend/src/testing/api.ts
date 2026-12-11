import type { Mock } from 'vitest';
import { vi } from 'vitest';

/**
 * A fake backend server for the component tests, at the shared seam of the orval-generated clients: in place of
 * `customInstance` (src/api/axiosInstance.ts). The real generated hooks, query keys
 * and React Query run, only the HTTP layer is fake. It is wired in by setup.ts, and the tests drive it
 * through `fakeApi`:
 *
 *   fakeApi.on('GET', '/api/teams', [{ id: 't1', name: 'Falcons' }]);
 *   fakeApi.on('POST', '/api/teams/t1/chat', (request) => ({ id: 'm1', content: request.body.content }));
 *
 * A request that was not registered fails with an error, and the test fails at the end (setup.ts), so a
 * forgotten request cannot hide behind an empty or an error state.
 */
export type HttpMethod = 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';

export interface ApiRequest {
  method: HttpMethod;
  /** The full URL, including the query parameters. */
  url: string;
  /** The URL without the query parameters: `fakeApi.on` matches against this. */
  path: string;
  /** The body sent as JSON, parsed. */
  body?: any; // eslint-disable-line @typescript-eslint/no-explicit-any
}

const responders = new Map<string, unknown>();
const calls: ApiRequest[] = [];
const unmocked: string[] = [];

const keyOf = (method: HttpMethod, path: string) => `${method} ${path}`;

/** JSON round trip: the component must not share the object with the test, just as a real response would not share it. */
const freshCopy = <T>(value: T): T => (value === undefined ? value : (JSON.parse(JSON.stringify(value)) as T));

/**
 * The response can be a value, or a function that computes it from the request (the function may also throw: an error response).
 * An overload is needed because the union `unknown | function` collapses to `unknown`, and the parameter of the function would get no type.
 */
function on(method: HttpMethod, path: string, respond: (request: ApiRequest) => unknown): void;
function on(method: HttpMethod, path: string, response: unknown): void;
function on(method: HttpMethod, path: string, response: unknown): void {
  responders.set(keyOf(method, path), response);
}

export const fakeApi = {
  on,
  /** The requests received so far for `path` (without query parameters). */
  calls(method: HttpMethod, path: string): ApiRequest[] {
    return calls.filter((call) => call.method === method && call.path === path);
  },
  unmockedRequests: (): string[] => [...unmocked],
  reset(): void {
    responders.clear();
    calls.length = 0;
    unmocked.length = 0;
  },
};

const fakeCustomInstance = async <T>(url: string, config: { method?: string; body?: unknown }): Promise<T> => {
  const method = (config.method ?? 'GET').toUpperCase() as HttpMethod;
  const path = url.split('?')[0];
  const body = typeof config.body === 'string' ? JSON.parse(config.body) : config.body;
  const request: ApiRequest = { method, url, path, body };
  calls.push(request);

  const key = keyOf(method, path);
  if (!responders.has(key)) {
    unmocked.push(key);
    throw new Error(`Unmocked API request: ${key}. Register it with fakeApi.on('${method}', '${path}', response).`);
  }
  const responder = responders.get(key);
  const data = typeof responder === 'function' ? await (responder as (request: ApiRequest) => unknown)(request) : responder;
  return freshCopy(data) as T;
};

/** Instead of the direct axios instance (`api`): it must not be called directly in a test, the caller has to be mocked. */
const directAxiosUse: Mock = vi.fn(() => {
  throw new Error('The axios instance was used directly in a component test: mock the hook or module that calls it.');
});
const unusedAxios = Object.assign(directAxiosUse, {
  get: directAxiosUse,
  post: directAxiosUse,
  put: directAxiosUse,
  patch: directAxiosUse,
  delete: directAxiosUse,
});

/** The stand-in of the `src/api/axiosInstance` module (the `vi.mock` in setup.ts returns this). */
export const axiosInstanceMock = {
  customInstance: fakeCustomInstance,
  api: unusedAxios,
  default: unusedAxios,
};
