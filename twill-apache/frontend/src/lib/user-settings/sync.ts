/**
 * Preference change pipeline + account-authoritative session sync
 * (007-user-settings). Normative behavior: contracts/preferences-sync.md
 * (Exported surface, rules 1-4); data-model.md § State transitions
 * (pipeline + session sync + Concurrent-change guard).
 *
 * Naming note (decisions-log.md, T017): plan.md sketched `sync.svelte.ts`, but
 * this module holds no Svelte runes state — the one-shot flag and the
 * per-preference "last-confirmed" tracking below are plain module-level
 * variables — so it is a node-testable `sync.ts` (tasks.md context note 2).
 */

import {
  preferences,
  setLanguage,
  setTheme,
  type AppearanceMode,
  type AppLanguage
} from '$lib/platform';
import { getUserSettingsStrict } from '$lib/shell/api';
import type { User } from '$lib/shell/api/types';

import { updateUser } from './api';
import { persistAppearance, readStoredAppearance } from './appearance-key';

/**
 * Result of a `changeAppearance`/`changeLanguage` call. The pipeline has
 * already applied and, on failure, reverted the preference by the time this
 * resolves — the caller only needs `ok` to decide whether to show the
 * FR-012 save-failure notice. Never rejects.
 */
export type ChangeResult = { ok: boolean };

/** The subset of `User` the session sync needs — just the saved locale. */
export type SyncUser = Pick<User, 'locale'>;

/**
 * Module-level "last-confirmed" value per preference — the value most
 * recently persisted successfully via `changeAppearance`/`changeLanguage`
 * (or seeded by a successful `syncAccountPreferencesOnce`). This is the
 * revert target on a persistence failure (data-model.md § Concurrent-change
 * guard) — deliberately tracked separately from `preferences.theme`/
 * `.language`, which reflects the transient, possibly-unconfirmed applied
 * value. `undefined` means "nothing confirmed yet this module lifetime";
 * the implicit baseline is then whatever `preferences.*` already holds.
 */
let lastConfirmedTheme: AppearanceMode | undefined;
let lastConfirmedLanguage: AppLanguage | undefined;

/** One-shot guard for `syncAccountPreferencesOnce` — see that function's TSDoc. */
let synced = false;

/**
 * Apply→persist→revert-on-failure pipeline for appearance
 * (contracts/preferences-sync.md rule 2; data-model.md § Preference change
 * pipeline). Applies `mode` immediately via 001's `setTheme` (same-interaction
 * effect, FR-002), then persists via `persistAppearance`. On success, records
 * `mode` as the new last-confirmed value and resolves `{ ok: true }`. On a
 * persistence failure, re-applies the last **successfully saved** value —
 * read fresh at failure time, never a value captured before the persist
 * attempt, so a superseded call's eventual failure cannot clobber a value a
 * newer call has since confirmed (the Concurrent-change guard) — and resolves
 * `{ ok: false }`. Never throws for a save failure.
 */
export async function changeAppearance(
  mode: AppearanceMode
): Promise<ChangeResult> {
  if (lastConfirmedTheme === undefined) {
    lastConfirmedTheme = preferences.theme;
  }

  setTheme(mode);

  try {
    await persistAppearance(mode);
    lastConfirmedTheme = mode;
    return { ok: true };
  } catch {
    // `lastConfirmedTheme` is guaranteed defined by this point (initialized
    // above if it was still unset) — read fresh, not a value captured before
    // the `await` above, per the Concurrent-change guard.
    setTheme(lastConfirmedTheme as AppearanceMode);
    return { ok: false };
  }
}

/**
 * Apply→persist→revert-on-failure pipeline for the interface language — same
 * shape as `changeAppearance`, persisting via `updateUser({ locale: lang })`
 * (contracts/preferences-sync.md rule 2). Applies `lang` immediately via
 * 001's `setLanguage`, then persists; on success records `lang` as the new
 * last-confirmed value and resolves `{ ok: true }`; on failure re-applies the
 * last successfully-saved value (read fresh, same guard as
 * `changeAppearance`) and resolves `{ ok: false }`. Never throws.
 */
export async function changeLanguage(lang: AppLanguage): Promise<ChangeResult> {
  if (lastConfirmedLanguage === undefined) {
    lastConfirmedLanguage = preferences.language;
  }

  setLanguage(lang);

  try {
    await updateUser({ locale: lang });
    lastConfirmedLanguage = lang;
    return { ok: true };
  } catch {
    setLanguage(lastConfirmedLanguage as AppLanguage);
    return { ok: false };
  }
}

/**
 * Account-authoritative, one-shot preference sync for a signed-in session
 * (contracts/preferences-sync.md rule 3-4; data-model.md § Session preference
 * sync). Intended caller: `w/[workspaceId]/+layout.ts`, awaited alongside its
 * other parallel fetches so the account's saved preferences are already
 * applied before first paint (SC-003) — this function therefore NEVER
 * rejects, since its caller must render regardless (including offline).
 *
 * - No-ops immediately if a previous call already completed a successful
 *   sync this session (`synced`).
 * - Applies `user.locale` via `setLanguage` only when it is exactly `'cs'` or
 *   `'en'` (any other value, including `null`, means "no saved value" — the
 *   device value stands) — this never depends on the network call below.
 * - Reads the shared settings document via the STRICT read
 *   (`getUserSettingsStrict`, contracts/backend-usage.md § Read) so a failed
 *   read is distinguishable from an empty document. On a failed read, the
 *   error is swallowed and the session is left NOT synced (a later layout
 *   load retries the read). On a successful read, `readStoredAppearance`
 *   extracts a usable `theme` value and applies it via `setTheme` (a
 *   missing/unusable key just means the device value stands) — and the
 *   session is marked synced regardless of whether a usable key was present.
 * - Seeds the pipeline's last-confirmed trackers from the account values just
 *   applied, but only on a successful sync — so a subsequent
 *   `changeAppearance`/`changeLanguage` call's revert target already agrees
 *   with the account, not merely with `preferences.*`'s device-cache origin.
 */
export async function syncAccountPreferencesOnce(
  user: SyncUser
): Promise<void> {
  if (synced) {
    return;
  }

  const appliedLocale =
    user.locale === 'cs' || user.locale === 'en' ? user.locale : null;

  if (appliedLocale !== null) {
    setLanguage(appliedLocale);
  }

  let doc: Record<string, unknown>;

  try {
    doc = await getUserSettingsStrict();
  } catch {
    // Read failed: never reject, leave `synced` unarmed (retry next load).
    return;
  }

  const appliedTheme = readStoredAppearance(doc);

  if (appliedTheme !== null) {
    setTheme(appliedTheme);
  }

  synced = true;

  if (appliedLocale !== null) {
    lastConfirmedLanguage = appliedLocale;
  }

  if (appliedTheme !== null) {
    lastConfirmedTheme = appliedTheme;
  }
}

/**
 * Session boundary reset, called from `resetShellContext()` (sign-out).
 * Re-arms the one-shot sync flag AND clears BOTH preferences' last-confirmed
 * tracking, so a newly signed-in session — possibly a different account on
 * the same device (US1 scenario 5) — re-syncs from the account and never
 * reverts a failed change towards a previous account's confirmed value.
 */
export function resetPreferenceSync(): void {
  synced = false;
  lastConfirmedTheme = undefined;
  lastConfirmedLanguage = undefined;
}
