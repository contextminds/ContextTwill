import { redirect } from '@sveltejs/kit';

import { getCurrentUser } from '../api/endpoints';
import { AUTH_FAILURE_STATUSES, buildSignInUrl } from './auth-fetch';
import { clearSession, readStoredToken } from './session.svelte';

/**
 * Load-time guard for protected routes: no token held → redirect to sign-in with `returnTo`.
 * Cheap — no network call; a held-but-expired token is caught one hop later by `authFetch`
 * (research.md D4, no extra probe round-trip).
 */
export function requireSession(
  currentPath: string = `${window.location.pathname}${window.location.search}`,
  storage: Pick<Storage, 'getItem'> = window.localStorage
): void {
  const token = readStoredToken(storage);

  if (token) {
    return;
  }

  const returnTo = currentPath === '/' ? undefined : currentPath;
  throw redirect(303, buildSignInUrl({ returnTo }));
}

/**
 * Guard for the signed-out `(auth)` pages: a held token is probed via `GET /api/user`
 * (FR-001a). Valid response → redirect to `/`. A genuine auth-failure response — 401
 * (`AUTH_FAILURE_STATUSES`, the very set `authFetch` treats as expiry) → clear the token and
 * stay (no alarming banner — the visitor never had an active session
 * that "expired"). Any *other* non-ok response (500, 503, …) fails **open**: the token is
 * left untouched and the form still renders. A server hiccup is not proof the held token is
 * invalid, and a stale-but-non-auth-flagged token is caught one hop later by `authFetch`
 * anyway once the visitor actually uses the app.
 *
 * Also fails **open** on any transport failure — a network error, or the `TimeoutError`
 * `DOMException` `getCurrentUser` rejects with once `AUTH_REQUEST_TIMEOUT_MS` elapses
 * (`src/lib/auth/api/endpoints.ts`): the rejection is caught and this resolves normally, so
 * the caller's `+page.ts` `load()` for `/sign-in`, `/register`, and `/forgot-password`
 * settles and the sign-in form renders instead of hanging forever (FR-001 / FR-001a — a
 * stale token must never block the sign-in page from being presented at all). The session is
 * deliberately left untouched on this path too, for the same reason: a probe that never
 * answered — or answered ambiguously — is not evidence the held token is invalid; only a
 * genuine auth-failure response is.
 * The `try` below is scoped to just the fetch call so the `throw redirect(...)` — a
 * SvelteKit control-flow throw, not an error — can never be caught by this handler.
 */
export async function requireSignedOut(
  storage: Pick<Storage, 'getItem' | 'removeItem'> = window.localStorage,
  fetchUser: (token?: string) => Promise<Response> = getCurrentUser
): Promise<void> {
  const token = readStoredToken(storage);

  if (!token) {
    return;
  }

  let response: Response;

  try {
    response = await fetchUser(token);
  } catch {
    return;
  }

  if (response.ok) {
    throw redirect(303, '/');
  }

  if (AUTH_FAILURE_STATUSES.has(response.status)) {
    clearSession(storage);
  }
}
