/**
 * Typed callers for backend auth endpoints.
 * Bodies are `application/x-www-form-urlencoded` (URLSearchParams sets that automatically).
 * Each function returns the raw Response — callers branch on `.ok`/`.status` and map
 * failures via `src/lib/auth/api/errors.ts`; success bodies are parsed by the caller.
 *
 * Every fetcher below is bound by {@link AUTH_REQUEST_TIMEOUT_MS} and accepts an optional
 * trailing `deps` parameter (see {@link AuthApiDeps}) purely as a fetch-injection test seam.
 */

/**
 * Shared request-timeout bound applied to auth fetchers below (tasks.md T073;
 * SC-001 / FR-005 — maintainer-reported: "the login timeout seems extra long; display an
 * error after about 15 seconds"). Each fetcher passes
 * `AbortSignal.timeout(AUTH_REQUEST_TIMEOUT_MS)` as its request `signal`, so a hung backend
 * rejects with a `DOMException` named `"TimeoutError"` (not `"AbortError"` — verified
 * empirically on Node 24) instead of leaving a caller's `submitting` state pending
 * indefinitely. `mapAuthTransportError` in `src/lib/auth/api/errors.ts` keys on exactly
 * that name to project a distinct, truthful `auth_error_timeout` message.
 *
 * Scoped to these fetchers, outside `authFetch`
 * (`src/lib/auth/session/auth-fetch.ts`): `authFetch` is the shared fetch wrapper for the
 * *whole app*, and feature 011's `streamTurn` (SSE assistant streaming) and
 * `uploadAttachment` (large file uploads) route through it with their own long-lived
 * caller-supplied `signal` (`src/lib/assistant/api.ts`). A blanket bound inside `authFetch`
 * would abort those mid-flight. Do not "helpfully" relocate this constant or its usage into
 * `authFetch`.
 */
export const AUTH_REQUEST_TIMEOUT_MS = 15_000;
export const DEFAULT_LOGIN_LIFETIME_MINUTES = 43_200;

/**
 * Optional fetch-injection seam for the endpoint functions below, mirroring
 * `AuthFetchDeps.fetchImpl` in `src/lib/auth/session/auth-fetch.ts`. Production call sites
 * never pass this — it exists so unit tests can assert on the outgoing request (and on the
 * `AUTH_REQUEST_TIMEOUT_MS` bound firing) without a real network call or a real 15s wait.
 */
type AuthApiDeps = { fetchImpl?: typeof fetch };
type Invitation = { email: string; code: string };

const INVITATION_API_PATH = '/api/login-with-invitation-code';

function authHeaders(token: string): HeadersInit {
  return { Authorization: `Bearer ${token}` };
}

/** `POST /api/login` — bounded by {@link AUTH_REQUEST_TIMEOUT_MS}. */
export function login(
  email: string,
  password: string,
  deps: AuthApiDeps = {}
): Promise<Response> {
  const fetchImpl = deps.fetchImpl ?? fetch;
  return fetchImpl('/api/login', {
    method: 'POST',
    body: new URLSearchParams({
      email,
      password,
      lifetime: String(DEFAULT_LOGIN_LIFETIME_MINUTES)
    }),
    signal: AbortSignal.timeout(AUTH_REQUEST_TIMEOUT_MS)
  });
}

/** `GET /api/user` — bounded by {@link AUTH_REQUEST_TIMEOUT_MS}. */
export function getCurrentUser(
  token?: string,
  deps: AuthApiDeps & { fresh?: boolean } = {}
): Promise<Response> {
  const fetchImpl = deps.fetchImpl ?? fetch;
  return fetchImpl('/api/user', {
    headers: token ? authHeaders(token) : undefined,
    ...(deps.fresh ? { cache: 'no-store', referrerPolicy: 'no-referrer' } : {}),
    signal: AbortSignal.timeout(AUTH_REQUEST_TIMEOUT_MS)
  });
}

/** `POST /api/register` — bounded by {@link AUTH_REQUEST_TIMEOUT_MS}. */
export function register(
  params: {
    email: string;
    password: string;
    nick?: string;
    locale: 'cs' | 'en';
    masterKey?: string;
  },
  deps: AuthApiDeps = {}
): Promise<Response> {
  const form = new URLSearchParams({
    email: params.email,
    password: params.password,
    locale: params.locale
  });

  if (params.nick) {
    form.set('nick', params.nick);
  }
  if (params.masterKey !== undefined) {
    form.set('masterKey', params.masterKey);
  }

  const fetchImpl = deps.fetchImpl ?? fetch;
  return fetchImpl('/api/register', {
    method: 'POST',
    body: form,
    signal: AbortSignal.timeout(AUTH_REQUEST_TIMEOUT_MS)
  });
}

/** `GET /api/activate-account` — bounded by {@link AUTH_REQUEST_TIMEOUT_MS}. */
export function activateAccount(
  code: string,
  deps: AuthApiDeps = {}
): Promise<Response> {
  const fetchImpl = deps.fetchImpl ?? fetch;
  return fetchImpl(`/api/activate-account?code=${encodeURIComponent(code)}`, {
    signal: AbortSignal.timeout(AUTH_REQUEST_TIMEOUT_MS)
  });
}

export function validateInvitationCode(
  { email, code }: Invitation,
  deps: AuthApiDeps = {}
): Promise<Response> {
  const fetchImpl = deps.fetchImpl ?? fetch;
  const query = new URLSearchParams({ email, code });
  return fetchImpl(`${INVITATION_API_PATH}?${query}`, {
    cache: 'no-store',
    referrerPolicy: 'no-referrer',
    signal: AbortSignal.timeout(AUTH_REQUEST_TIMEOUT_MS)
  });
}

export function loginWithInvitationCode(
  { email, code, newPassword }: Invitation & { newPassword: string },
  deps: AuthApiDeps = {}
): Promise<Response> {
  const fetchImpl = deps.fetchImpl ?? fetch;
  return fetchImpl(INVITATION_API_PATH, {
    method: 'POST',
    body: new URLSearchParams({ email, code, newPassword }),
    referrerPolicy: 'no-referrer',
    signal: AbortSignal.timeout(AUTH_REQUEST_TIMEOUT_MS)
  });
}

/** `POST /api/reset-password` — bounded by {@link AUTH_REQUEST_TIMEOUT_MS}. */
export function resetPassword(
  params: {
    email: string;
  },
  deps: AuthApiDeps = {}
): Promise<Response> {
  const fetchImpl = deps.fetchImpl ?? fetch;
  return fetchImpl('/api/reset-password', {
    method: 'POST',
    body: new URLSearchParams({ email: params.email }),
    signal: AbortSignal.timeout(AUTH_REQUEST_TIMEOUT_MS)
  });
}

/** `POST /api/change-password` — bounded by {@link AUTH_REQUEST_TIMEOUT_MS}. */
export function changePassword(
  params: {
    code: string;
    password: string;
  },
  deps: AuthApiDeps = {}
): Promise<Response> {
  const fetchImpl = deps.fetchImpl ?? fetch;
  return fetchImpl('/api/change-password', {
    method: 'POST',
    body: new URLSearchParams({
      code: params.code,
      password: params.password
    }),
    signal: AbortSignal.timeout(AUTH_REQUEST_TIMEOUT_MS)
  });
}

/** `GET /api/logout` — bounded by {@link AUTH_REQUEST_TIMEOUT_MS}. */
export function logout(
  token: string,
  deps: AuthApiDeps = {}
): Promise<Response> {
  const fetchImpl = deps.fetchImpl ?? fetch;
  return fetchImpl('/api/logout', {
    headers: authHeaders(token),
    signal: AbortSignal.timeout(AUTH_REQUEST_TIMEOUT_MS)
  });
}
