import { redirect } from '@sveltejs/kit';

// Side-effect import (feature 004-domain-ui-configuration, T018): evaluating
// `$lib/config` runs its module-scope `registerConfigActivation(...)` call
// (src/lib/config/context/index.svelte.ts), which installs the config-activation
// hook that `activateWorkspace` below awaits. ES static imports evaluate the
// whole module graph before this file's own top-level code runs, so placing the
// import HERE — not in +layout.svelte, which only evaluates AFTER `load()`
// resolves — deterministically guarantees registration precedes the FIRST
// `activateWorkspace` call (contracts/config-context.md "Activation protocol",
// research.md D-003). Keep this import even though nothing else in this file
// reads `$lib/config` directly: removing it as "unused" silently breaks
// activation ordering (config would stay `idle` forever).
import '$lib/config';
import { initPreferences } from '$lib/platform';
import {
  activateWorkspace,
  persistLastOpenedWorkspaceId,
  resolveLanding
} from '$lib/shell';
import {
  getCurrentUser,
  getUserSettings,
  getWorkspaceDetail,
  getWorkspaces
} from '$lib/shell/api';
import { syncAccountPreferencesOnce } from '$lib/user-settings';

import type { LayoutLoad } from './$types';

/**
 * Workspace access guard + context hydration (contracts/shell-routes.md
 * § "Workspace access guard (`w/[workspaceId]/+layout.ts`)", FR-007/009/010/015).
 *
 * Re-runs on every `workspaceId` change (switching is navigation, `goto('/w/{id}')`),
 * so role/list/detail are always fetched fresh per workspace entry (FR-009) — this
 * naturally picks up role changes between sessions too.
 *
 * A 401 on any of the three parallel calls is handled by `authFetch` itself
 * (redirect to sign-in + `SessionExpiredError`) — not special-cased here.
 *
 * Also joins the account-authoritative preference sync (007-user-settings,
 * contracts/preferences-sync.md § Consumer wiring, research.md D-003, SC-003):
 * `syncAccountPreferencesOnce(user)` is awaited in parallel with
 * `activateWorkspace` — both are independent of each other — so the
 * account's saved locale/theme are already applied by the time this load
 * resolves and the workspace paints. It reuses the `user` already fetched
 * above (no second `GET /api/user`), is a one-shot per signed-in session (a
 * later workspace switch is a no-op call), reads the settings document only
 * when not yet synced, and never rejects — so it adds no new failure mode
 * here, including offline. Positioned after the access guard: an
 * inaccessible id never reaches this point (redirects instead), matching
 * D-003's recorded limitation that `/no-workspace` gets no sync.
 */
export const load: LayoutLoad = async ({ params }) => {
  const [user, workspaces, detail] = await Promise.all([
    getCurrentUser(),
    getWorkspaces(),
    getWorkspaceDetail(params.workspaceId)
  ]);

  const accessible =
    detail !== null &&
    workspaces.some((workspace) => workspace.id === params.workspaceId);

  if (!accessible) {
    // Access gate (FR-015): the requested id is unusable — its detail call
    // failed (e.g. a revoked membership) and/or it isn't in the accessible
    // list — so re-run the same landing resolution the root resolver uses,
    // rather than rendering broken workspace content. Exclude the unusable id
    // from the candidate list: it may still be *listed* despite its detail
    // failing (a transient failure on that one call), and `resolveLanding`
    // has no visibility into detail health — without this exclusion it could
    // legitimately resolve back to that same id (e.g. it's the stored
    // last-opened one) and redirect to the identical, still-broken URL.
    const settings = await getUserSettings();
    const otherWorkspaces = workspaces.filter(
      (workspace) => workspace.id !== params.workspaceId
    );
    const resolvedId = resolveLanding(settings, otherWorkspaces);

    // `resolveLanding` only ever returns an id present in `otherWorkspaces`
    // (or `null`), so it can never equal `params.workspaceId` — this check is
    // a defensive belt over that guarantee rather than a reachable branch.
    if (resolvedId !== null && resolvedId !== params.workspaceId) {
      throw redirect(303, `/w/${resolvedId}`);
    }

    throw redirect(303, '/no-workspace');
  }

  // Bugfix (US1 scenario 5, decisions-log.md "Bug — account-wins sync
  // ordering"): seed `preferences.*` from the device cache BEFORE the
  // account sync runs. The root layout's own `initPreferences()` call
  // (src/routes/+layout.svelte) fires at component-mount time, which is
  // AFTER every `load()` resolves — too late for `syncAccountPreferencesOnce`
  // below, whose `setTheme`/`setLanguage` early-return when the account value
  // already equals the in-memory class DEFAULT ('light'/'en'), leaving a
  // stale device value uncorrected. Calling the (idempotent, one-shot)
  // `initPreferences()` here first means the sync's early-return compares
  // against the REAL device value instead, so an account value equal to the
  // default still applies and overwrites the stale cache. The later call
  // from the root layout becomes a no-op.
  initPreferences();

  // Hydrate the shell context (T011, awaits the registered config-activation
  // hook — FR-007, 004 seam, registered above via the `$lib/config` side-effect
  // import — before the store flips to `active`) alongside the
  // account-authoritative preference sync (007-user-settings, T023): the
  // two are independent, so running them together adds no extra round-trip
  // depth beyond the sync's own internal `GET /api/user/settings`.
  await Promise.all([
    activateWorkspace({
      user,
      workspaces,
      workspace: detail.workspace,
      role: detail.role
    }),
    syncAccountPreferencesOnce(user)
  ]);

  // Persist the last-opened workspace id non-blocking (FR-001, US3-S3): fire
  // the read-merge-write and swallow a failed PUT so navigation never breaks
  // on it — it naturally retries on the next activation (T022).
  persistLastOpenedWorkspaceId(params.workspaceId).catch((error: unknown) => {
    console.error('Failed to persist lastOpenedWorkspaceId', error);
  });

  return { user, workspaces, current: detail };
};
