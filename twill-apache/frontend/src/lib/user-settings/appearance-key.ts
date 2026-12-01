/**
 * The single `theme` key inside the shared, schema-less `/api/user/settings`
 * document — the only key this feature (007-user-settings) owns
 * (data-model.md § SettingsDocument). `readStoredAppearance` is a pure
 * extraction helper over an already-fetched document; `persistAppearance` is
 * the strict read-merge-write writer (research.md D-008) so a failed read can
 * never turn into a write that clobbers sibling keys owned by other features
 * (003's `lastOpenedWorkspaceId`, future 011 keys).
 *
 * Internal to `$lib/user-settings` — consumed by `./sync`'s `changeAppearance`
 * pipeline only; not part of the feature's public barrel (`./index.ts`).
 */

import { getUserSettingsStrict, putUserSettings } from '$lib/shell/api';

/** Saved appearance values this feature persists — mirrors 001's `AppearanceMode`. */
export type StoredAppearance = 'light' | 'dark';

/**
 * Pure extraction of the `theme` key from an already-fetched settings
 * document. Returns `'light'`/`'dark'` only when the value is exactly one of
 * those two strings; a missing key, wrong type, or any other string (e.g.
 * `'auto'`, `'Dark'`) means "no saved value" — `null`
 * (contracts/backend-usage.md § the shared settings document;
 * data-model.md § SettingsDocument).
 */
export function readStoredAppearance(
  doc: Record<string, unknown>
): StoredAppearance | null {
  const value = doc.theme;

  return value === 'light' || value === 'dark' ? value : null;
}

/**
 * Strict read-merge-write of the `theme` key (research.md D-008).
 *
 * 1. Reads the settings document via `getUserSettingsStrict` — a read failure
 *    is left to propagate as-is (this function does NOT catch it) and
 *    `putUserSettings` is never called: merging a write onto a
 *    failure-normalized `{}` would silently delete sibling keys such as
 *    003's `lastOpenedWorkspaceId` (the shared-document hazard).
 * 2. On a successful read, shallow-merges `{ theme: mode }` into a COPY of
 *    the fetched document — the fetched object itself is never mutated — and
 *    PUTs the whole merged document.
 * 3. A PUT failure also propagates.
 *
 * Callers (the `changeAppearance` pipeline in `./sync.ts`) treat any
 * rejection from this function as a save failure and revert
 * (contracts/preferences-sync.md rule 2).
 */
export async function persistAppearance(mode: StoredAppearance): Promise<void> {
  const current = await getUserSettingsStrict();
  const merged: Record<string, unknown> = { ...current, theme: mode };

  await putUserSettings(merged);
}
