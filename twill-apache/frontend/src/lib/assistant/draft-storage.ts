/**
 * Cross-expiry persistence for the assistant composer's DRAFT TEXT ONLY (feature 011-ai-assistant,
 * T070, Phase 7 — Polish). Backs **FR-025** ("When the member's session expires while a message is
 * typed but not yet sent, the typed input MUST be preserved locally and restored after the member
 * re-authenticates, never silently discarded") and is the sole occupant of data-model.md §6's
 * "Local, across expiry" row of the persistence-boundary table: **"The composer draft only —
 * restored after re-authentication (FR-025)"**. Every other per-page slice that same table lists
 * one row up ("Client, per page": draft ATTACHMENTS, active session id, composer state) is
 * in-memory `$state` that a session-expiry navigation away from the page legitimately discards —
 * this module exists because a session expiry unmounts `AssistantPane.svelte` outright
 * (`authFetch`'s 401 handling calls `redirectToSignIn`, a client-side `goto()` to
 * `/sign-in?reason=expired&returnTo=<path>`), so only a browser-origin store that outlives that
 * unmount (and a real reload alike) can carry the draft across it.
 *
 * SCOPE — text only, structurally: every export below reads/writes a plain `string` (`storage
 * .setItem(key, text)` / `storage.getItem(key)` — no JSON envelope), so there is no field an
 * attachment (a `File`, which cannot itself be serialized into `localStorage`) could ride along in
 * even by accident. Draft ATTACHMENTS stay `AssistantContext`'s own in-memory `draftAttachments`
 * and are never touched here.
 *
 * LEAF MODULE (AGENTS.md "Leaf-module rule"): zero `$lib`/`$app` imports. Every function takes an
 * OPTIONAL `storage` parameter — `Pick<Storage, '...'>`, defaulting to `window.localStorage` —
 * mirroring `$lib/auth/session/session.svelte.ts`'s `establishSession`/`clearSession` and
 * `$lib/auth/session/guards.ts`'s identical convention. A default parameter expression is only
 * evaluated when the argument is omitted, so this repo's `environment: 'node'` Vitest project
 * (which has no `localStorage`/`window` global at all) never trips it as long as every call passes
 * an explicit storage — which `draft-storage.test.ts` always does.
 *
 * KEY SHAPE: `` `twill.assistant.draft.${workspaceId}` `` — the established `twill.*` device-cache
 * namespace (`$lib/platform/preferences/index.svelte.ts`'s `storageKeys.theme` /
 * `.authToken`), one segment per owning feature (`assistant`) and per what it is (`draft`),
 * workspace-suffixed because this feature has exactly one page per workspace and `workspaceId` is
 * its one addressable dimension (`AssistantPane.svelte` constructs a fresh store instance per
 * workspace for the same reason).
 *
 * TOTAL / NEVER-THROWS: `localStorage` can throw (Safari private mode, quota exceeded). Every
 * export below swallows that: `saveDraft`/`clearDraft` become silent no-ops, `loadDraft` returns
 * `null` — the draft is a convenience, never load-bearing enough to crash the composer over.
 *
 * WIRING (implemented in `AssistantPane.svelte`, not here): the composer's `draftText` is a
 * WRITABLE `$derived` of `loadDraft(workspaceId) ?? ''` — re-seeded on mount and again on every
 * later `workspaceId` change, while staying directly assignable in between (so `Composer`'s
 * `bind:value` keeps working) — and a SINGLE, separate `$effect` keyed on `draftText` calls
 * `saveDraft` when it is non-empty and `clearDraft` when it is empty — one rule covering
 * persist-on-type, clear-on-send and clear-on-manual-delete alike, deliberately with no second,
 * independently-triggered `clearDraft` call site (which would race the effect: `Composer.svelte`'s
 * synchronous `value = ''` on send already drives `draftText` to `''`, and an extra explicit clear
 * could run before or after that effect's own resulting `clearDraft`, risking the effect
 * re-`saveDraft`-ing the just-emptied string after the explicit clear already ran). See
 * `AssistantPane.svelte`'s own header ("DRAFT PERSISTENCE") for the full wiring contract.
 */

/** The `twill.*` device-cache namespace segment this module owns — see the module header "KEY
 *  SHAPE". Not exported: callers only ever need the fully-formed key from {@link draftStorageKey}. */
const KEY_PREFIX = 'twill.assistant.draft.';

/**
 * The `localStorage` key holding workspace `workspaceId`'s composer draft:
 * `` `twill.assistant.draft.${workspaceId}` ``. Exported so callers/tests can address the same
 * entry without duplicating the prefix.
 */
export function draftStorageKey(workspaceId: string): string {
  return `${KEY_PREFIX}${workspaceId}`;
}

/**
 * Reads the stored draft for `workspaceId`, or `null` when nothing is stored for it (including
 * when `storage` throws — see the module header "TOTAL / NEVER-THROWS").
 *
 * @param storage - Defaults to `window.localStorage`; pass a fake in non-browser contexts (e.g.
 *   this repo's node Vitest project, which has no `localStorage` global).
 */
export function loadDraft(
  workspaceId: string,
  storage: Pick<Storage, 'getItem'> = window.localStorage
): string | null {
  try {
    return storage.getItem(draftStorageKey(workspaceId));
  } catch {
    return null;
  }
}

/**
 * Persists `text` as `workspaceId`'s draft, raw (no JSON envelope — module header "SCOPE"). A
 * throwing `storage` is swallowed as a silent no-op (module header "TOTAL / NEVER-THROWS").
 *
 * @param storage - Defaults to `window.localStorage`; pass a fake in non-browser contexts.
 */
export function saveDraft(
  workspaceId: string,
  text: string,
  storage: Pick<Storage, 'setItem'> = window.localStorage
): void {
  try {
    storage.setItem(draftStorageKey(workspaceId), text);
  } catch {
    // Quota exceeded / private-mode Safari — the draft is a convenience, never load-bearing
    // enough to crash the composer over (module header "TOTAL / NEVER-THROWS").
  }
}

/**
 * Removes `workspaceId`'s stored draft, leaving every other workspace's entry untouched. A no-op
 * — never throws — when nothing was stored for it, and a throwing `storage` is swallowed the same
 * way (module header "TOTAL / NEVER-THROWS").
 *
 * @param storage - Defaults to `window.localStorage`; pass a fake in non-browser contexts.
 */
export function clearDraft(
  workspaceId: string,
  storage: Pick<Storage, 'removeItem'> = window.localStorage
): void {
  try {
    storage.removeItem(draftStorageKey(workspaceId));
  } catch {
    // See saveDraft's identical swallow above.
  }
}
