/**
 * Client-side length gate for workspace/team NAMES — the backend's `NameForm` request body, whose
 * `name` is the `Name` schema (`twill-test/contracts/openapi.yaml`), shared by workspace create/rename and
 * team create/rename. Shared by `TeamsSection.svelte` (team create/rename, T027) and
 * `WorkspaceSection.svelte` (workspace-name rename, T037) so both fields enforce the identical
 * bound and can never drift apart.
 *
 * LEAF MODULE — zero imports (mirrors `./wildcard.ts`): importable from the standalone
 * `tests/live/vitest.config.ts`, which has no SvelteKit runtime and cannot resolve `$lib`/`$app`.
 * Pure constant only.
 */

/**
 * Maximum length (inclusive) the live backend enforces on workspace/team names via the
 * `NameForm` request body's `Name` schema — **50** characters, confirmed against the live staging
 * backend (`specs/008-workspace-team-admin/decisions-log.md` D-018 item 4). `twill-test/contracts/openapi.yaml`
 * documents this via the dedicated `Name` schema (`maxLength: 50`, reconciled 2026-07-13) — no
 * longer the old 160 drift. Enforcing 50 here client-side surfaces the length error immediately
 * instead of only after a backend 400 (data-model.md "Validation rules").
 *
 * Does NOT apply to member emails (the `Email` schema is genuinely 160 chars — see
 * `./wildcard.ts`'s `EMAIL_MAX_LENGTH`).
 */
export const MAX_NAME_LENGTH = 50;
