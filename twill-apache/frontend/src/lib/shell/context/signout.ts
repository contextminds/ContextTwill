import { goto } from '$app/navigation';
import { resolve } from '$app/paths';

import { authFetch, clearSession, SIGN_IN_PATH } from '$lib/auth';
import { clearApiCache } from '$lib/platform';

import { resetShellContext } from './index.svelte';

/**
 * Ends the session on every layer and leaves for the sign-in page
 * (contracts/workspace-context.md § "Seam for feature 002 — session boundary";
 * FR-013/014, SC-007).
 *
 * Chain, strictly in order: `GET /api/logout` via `authFetch` (awaited to
 * settlement) → `clearApiCache()` → `clearSession()` → `resetShellContext()` →
 * `goto(resolve(SIGN_IN_PATH), { replaceState: true })`.
 *
 * The local teardown and the redirect run even when the logout request fails —
 * a shared device must not keep cached workspace responses (SC-007). The
 * request error is reported truthfully by rejecting *after* the teardown has
 * completed; on success the returned promise never settles (the page is being
 * left), hence `Promise<never>`.
 *
 * The redirect replaces the current history entry rather than pushing a new
 * one: the just-left workspace page must not remain a browser Back target
 * once the session is torn down (FR-013/014).
 */
export async function signOut(): Promise<never> {
  let failed = false;
  let logoutError: unknown;

  try {
    await authFetch('/api/logout');
  } catch (error) {
    failed = true;
    logoutError = error;
  }

  await clearApiCache();
  clearSession();
  resetShellContext();
  await goto(resolve(SIGN_IN_PATH), { replaceState: true });

  if (failed) {
    throw logoutError;
  }

  return new Promise<never>(() => {});
}
