import { upload } from '$lib/upload';
import { resetPreferenceSync } from '$lib/user-settings';

import type { User, Workspace, WorkspaceWithRole } from '../api/types';

/**
 * Workspace-context runes store (feature 003-workspace-shell-navigation, T011).
 *
 * Normative sources:
 * - specs/003-workspace-shell-navigation/contracts/workspace-context.md
 *   (read surface `shell.status/user/workspaces/current`; `registerConfigActivation`
 *   last-registration-wins with a default no-op that resolves immediately).
 * - specs/003-workspace-shell-navigation/data-model.md § WorkspaceContext and the
 *   shell lifecycle state machine (FR-003/007/009/014/015).
 *
 * SPA-only (`ssr = false`): a single module-level store instance is the one shell
 * context of the running app. Hydrated by the `w/[workspaceId]` layout load (T030);
 * consumed by features 004–011 via `$lib/shell` (re-export added in T012).
 */

export type ShellStatus = 'resolving' | 'active' | 'no-workspace';

/**
 * Seam for feature 004 (FR-007): awaited after the workspace detail (incl. role) is
 * fetched and before workspace content renders — on landing and on every switch.
 * Receives the activating pair; MUST NOT navigate.
 */
export type ConfigActivationHook = (
  current: WorkspaceWithRole
) => Promise<void>;

class ShellContext {
  status = $state<ShellStatus>('resolving');
  /** Signed-in identity (FR-008); present in `active` and `no-workspace`. */
  user = $state<User | null>(null);
  /** Accessible list, verbatim backend order — never sorted, filtered, or re-ranked. */
  workspaces = $state<Workspace[]>([]);
  /**
   * Non-null exactly in `active`. Swapped as one pair so `role` always belongs to
   * `workspace` (FR-009) — a torn pair is never reactively observable.
   */
  current = $state<WorkspaceWithRole | null>(null);
}

/** The shell read surface (contracts/workspace-context.md). */
export const shell = new ShellContext();

/** Until feature 004 registers, the no-op resolves immediately (contract). */
const noopConfigActivation: ConfigActivationHook = async () => {};

let configActivationHook: ConfigActivationHook = noopConfigActivation;

/**
 * Monotonic token invalidating in-flight activations: a newer activation,
 * `enterNoWorkspace`, or `resetShellContext` supersedes any activation still
 * awaiting its config-activation hook, so a late settle never clobbers newer state
 * (state machine rule 3 / FR-014).
 */
let activationSeq = 0;

/** Last registration wins; earlier hooks are never invoked (FR-007 seam for 004). */
export function registerConfigActivation(hook: ConfigActivationHook): void {
  configActivationHook = hook;
}

/**
 * Registered {@link resetShellContext} teardown hooks — the general inversion this file uses for
 * EVERY feature-owned, sign-out-sensitive module-level state, not just {@link
 * ConfigActivationHook}'s single-slot activation seam: `$lib/shell` must never import a feature
 * module (see `resetShellContext`'s own doc for why), so a feature registers its own teardown
 * here instead of `$lib/shell` reaching into it. Unlike `configActivationHook`'s "last wins" single
 * slot, this holds zero or more hooks — every registered feature's teardown must actually run, not
 * just the most recently loaded one's.
 */
const signOutTeardownHooks: Array<() => void> = [];

/**
 * Registers `hook` to run synchronously, in registration order, on every {@link
 * resetShellContext} call (sign-out or test-isolation reset) — the seam a feature with its own
 * module-level, sign-out-sensitive state (e.g. `$lib/assistant`'s per-workspace turn registry)
 * uses instead of `$lib/shell` importing that feature directly. Call once, at the registering
 * module's own top level — mirrors {@link registerConfigActivation}'s calling convention. No
 * deduplication: registering the same hook twice runs it twice on every reset.
 */
export function registerSignOutTeardown(hook: () => void): void {
  signOutTeardownHooks.push(hook);
}

/**
 * One atomic hydration per landing/switch — everything the `w/[workspaceId]` layout
 * load fetched. Awaits the registered config-activation hook first (FR-007), then
 * applies user/list/pair/status in one synchronous batch, so during a switch the
 * previous pair stays visible until the new activation settles (rule 3) and the
 * (workspace, role) pair is only ever observable intact (FR-009).
 *
 * Hook rejection propagates and leaves the store untouched — the shell's obligation
 * ends at awaiting the hook; what a failed config load renders is 004's contract.
 */
export async function activateWorkspace(input: {
  user: User;
  workspaces: Workspace[];
  workspace: Workspace;
  role: string;
}): Promise<void> {
  const seq = ++activationSeq;
  const pair: WorkspaceWithRole = {
    workspace: input.workspace,
    role: input.role
  };

  await configActivationHook(pair);

  if (seq !== activationSeq) return; // superseded while awaiting the hook

  shell.user = input.user;
  shell.workspaces = input.workspaces;
  shell.current = pair;
  shell.status = 'active';
}

/**
 * Accessible list empty (FR-003) or re-resolution found none (FR-015). Keeps the
 * user — the empty state still renders identity + sign-out (FR-013).
 */
export function enterNoWorkspace(input: { user: User }): void {
  activationSeq++;
  shell.status = 'no-workspace';
  shell.user = input.user;
  shell.workspaces = [];
  shell.current = null;
}

/**
 * Sign-out teardown back to the initial `resolving` state (FR-014, T052).
 * Deliberately does NOT unregister the config-activation hook — a later sign-in
 * in the same app instance must still await feature 004's hook.
 *
 * Also re-arms the account-preference session sync (007-user-settings,
 * contracts/preferences-sync.md rule 4, § Consumer wiring): `resetPreferenceSync()`
 * clears the one-shot flag and both preferences' last-confirmed tracking, so the
 * next sign-in re-syncs from the account — including a different account signing
 * in on the same device (US1 scenario 5).
 *
 * Also clears the document upload & ingestion store (010-document-upload-ingestion,
 * research.md D-002: "The store resets when the shell context resets on sign-out"):
 * `upload.reset()` discards every workspace's staged files and in-flight/finished
 * uploads so a different account signing in on the same device never sees the
 * previous member's staged uploads.
 *
 * Also runs every hook registered via {@link registerSignOutTeardown} — feature-owned,
 * sign-out-sensitive module-level state registers its own teardown there instead of this file
 * importing the feature. As of T079 follow-up (Phase 8 Convergence bugfix), the AI assistant
 * store (011-ai-assistant) is one such registrant: `$lib/assistant/context.svelte.ts` calls
 * `registerSignOutTeardown(resetAssistantStore)` at its own module top level, so this function
 * needs no assistant-specific knowledge at all — `resetAssistantStore()` still tears down and
 * forgets every registered per-workspace `AssistantContext` (module-level state that otherwise
 * survives the whole SPA session so an in-flight turn can outlive an in-app navigation away and
 * back, `$lib/assistant`'s own "PAGE-SURVIVING LIFETIME & SHARED EXIT GUARD" header), so a
 * different account signing in on the same device never sees a previous member's conversation
 * and any in-flight turn's `AbortController` is genuinely aborted rather than left running past
 * sign-out — it is simply invoked through the registry rather than a direct import.
 *
 * GENERAL RULE THIS ENCODES, AND WHY (T079 follow-up — a real regression this rule fixes):
 * `$lib/shell` must NEVER import a feature module, statically OR dynamically — not even lazily.
 * A first cut of the assistant teardown wired a `void import('$lib/assistant').then(...)` directly
 * into this function (working around a genuine static-import cycle: `$lib/assistant` imports
 * `$lib/config`, and `$lib/config/context/index.svelte.ts` calls `registerConfigActivation`,
 * exported from THIS file, at its own top level — so a static
 * `import { resetAssistantStore } from '$lib/assistant'` here would close the cycle
 * shell -> assistant -> config -> shell and throw `ReferenceError: Cannot access
 * 'configActivationHook' before initialization` the moment any module imports `$lib/shell`
 * first). The dynamic import avoided THAT crash but traded it for a subtler one: every test
 * calling `resetShellContext()` — including tests wholly unrelated to the assistant, e.g.
 * `workspace-switcher.svelte.test.ts` — asynchronously pulled the WHOLE `$lib/assistant` module
 * graph into that test's runtime mid-test, resolving after the test had already moved on, and
 * something reachable from it issued an `authFetch` that 401'd and drove a real
 * `goto('/sign-in?reason=expired...')` sign-expiry redirect bleeding into a test that should
 * never trigger one — exactly the kind of cross-test, load-order-dependent bleed a shared module
 * registry makes possible. The fix is this file's {@link registerSignOutTeardown}: `$lib/shell`
 * imports nothing feature-specific, ever; a feature registers WITH shell instead, mirroring
 * {@link registerConfigActivation}'s existing inversion for 004's activation seam. Do not
 * reintroduce a dynamic `import('$lib/assistant')` (or any other feature) here as a
 * "simplification" — it reproduces this exact bug.
 */
export function resetShellContext(): void {
  activationSeq++;
  shell.status = 'resolving';
  shell.user = null;
  shell.workspaces = [];
  shell.current = null;
  resetPreferenceSync();
  upload.reset();
  for (const hook of signOutTeardownHooks) {
    hook();
  }
}
