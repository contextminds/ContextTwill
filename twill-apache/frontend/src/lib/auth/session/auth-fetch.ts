import { goto } from '$app/navigation';
import { resolve } from '$app/paths';
import type { Pathname } from '$app/types';

import { clearSession, readStoredToken } from './session.svelte';

export const SIGN_IN_PATH = '/sign-in';

export class SessionExpiredError extends Error {
  constructor() {
    super('Session expired');
    this.name = 'SessionExpiredError';
  }
}

/**
 * The status that counts as a genuine session-expiry / auth failure. A 403 means that the
 * authenticated user is not authorized for the requested operation and must never clear the
 * session.
 *
 * Exported as the single source of truth so it can never drift between this fetch wrapper's
 * expiry interception and `requireSignedOut()`'s FR-001a probe (`guards.ts`, T077) — an
 * ambiguous non-auth status (500, …) must NOT be treated the same way. Typed `ReadonlySet`
 * so neither consumer can mutate the shared set and silently change auth behavior in both.
 */
export const AUTH_FAILURE_STATUSES: ReadonlySet<number> = new Set([401]);

export type RedirectToSignInOptions = {
  reason?: 'expired';
  returnTo?: string;
};

export function buildSignInUrl(opts: RedirectToSignInOptions = {}): string {
  const params = new URLSearchParams();

  if (opts.reason) {
    params.set('reason', opts.reason);
  }

  if (opts.returnTo) {
    params.set('returnTo', opts.returnTo);
  }

  const query = params.toString();
  return query ? `${SIGN_IN_PATH}?${query}` : SIGN_IN_PATH;
}

export function redirectToSignIn(
  opts: RedirectToSignInOptions = {},
  navigate: (url: string) => void = goto
): void {
  const returnTo =
    opts.returnTo ?? `${window.location.pathname}${window.location.search}`;

  // buildSignInUrl only ever produces app-internal /sign-in URLs, so the cast is sound.
  navigate(
    resolve(
      buildSignInUrl({
        ...opts,
        returnTo: returnTo === '/' ? undefined : returnTo
      }) as Pathname
    )
  );
}

export type AuthFetchDeps = {
  fetchImpl?: typeof fetch;
  storage?: Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>;
  navigate?: (url: string) => void;
  currentPath?: () => string;
  /**
   * Which HTTP statuses trigger central session-expiry handling; defaults to {401}
   * (`AUTH_FAILURE_STATUSES`). Callers can override the set for endpoints with different
   * authentication semantics.
   */
  sessionExpiryStatuses?: ReadonlySet<number>;
};

/**
 * fetch wrapper that attaches the held token and centrally intercepts session expiry
 * (contracts/session.md; research.md D5). On 401 — or whichever statuses
 * `deps.sessionExpiryStatuses` designates instead (see {@link AuthFetchDeps}) — it clears
 * the session, redirects to sign-in with `reason=expired` + the current path as `returnTo`,
 * and throws so callers stop processing — the page is being left. Every other status
 * passes the response through untouched.
 */
export async function authFetch(
  input: RequestInfo | URL,
  init: RequestInit = {},
  deps: AuthFetchDeps = {}
): Promise<Response> {
  const fetchImpl = deps.fetchImpl ?? fetch;
  const storage = deps.storage ?? window.localStorage;

  const token = readStoredToken(storage);
  const headers = new Headers(init.headers);

  if (token) {
    headers.set('Authorization', `Bearer ${token}`);
  }

  const response = await fetchImpl(input, { ...init, headers });

  const sessionExpiryStatuses =
    deps.sessionExpiryStatuses ?? AUTH_FAILURE_STATUSES;

  if (sessionExpiryStatuses.has(response.status)) {
    clearSession(storage);

    const currentPath =
      deps.currentPath ??
      (() => `${window.location.pathname}${window.location.search}`);

    redirectToSignIn(
      { reason: 'expired', returnTo: currentPath() },
      deps.navigate ?? goto
    );
    throw new SessionExpiredError();
  }

  return response;
}
