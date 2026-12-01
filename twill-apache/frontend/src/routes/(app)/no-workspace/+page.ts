import { redirect } from '@sveltejs/kit';

import { getWorkspaces, ShellApiError } from '$lib/shell/api';

import type { PageLoad } from './$types';

/**
 * Guard for the no-workspace empty state (contracts/shell-routes.md route table):
 * a signed-in user who DOES have accessible workspaces is redirected to `/`
 * (the landing resolver takes it from there) instead of seeing the empty state.
 *
 * `getWorkspaces()` throws `ShellApiError` when the list itself cannot be
 * established (non-401 failure) — the shell has no evidence of workspaces
 * either way, so it stays on this page rather than guessing (never a broken
 * page, SC-006). A 401 is handled by `authFetch` itself (redirect to sign-in +
 * `SessionExpiredError`) and is left to propagate unhandled here.
 */
export const load: PageLoad = async () => {
  let workspaces: Awaited<ReturnType<typeof getWorkspaces>>;

  try {
    workspaces = await getWorkspaces();
  } catch (error) {
    if (error instanceof ShellApiError) {
      return;
    }

    throw error;
  }

  if (workspaces.length > 0) {
    throw redirect(303, '/');
  }
};
