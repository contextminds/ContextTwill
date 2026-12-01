/**
 * Config store — runes singleton exposing the resolved workspace configuration to every
 * downstream feature (005 dashboard, 006 item detail, 011 assistant) via `$lib/config`
 * (feature 004-domain-ui-configuration, T017).
 *
 * Normative sources: specs/004-domain-ui-configuration/contracts/config-context.md
 * (`config.state` shape, the activation protocol, "a cached copy never masks an invalid
 * fresh document"), data-model.md §3 (the engine state machine), research.md D-003
 * (activation via feature 003's `registerConfigActivation` seam; failure is a STATE, never
 * an exception) and D-005 (configured display text is resolved by the leaf `resolveText`
 * helper against a reactively-bound active locale — never pre-flattened by this store).
 *
 * At module scope this registers feature 003's config-activation hook
 * (`registerConfigActivation`, `$lib/shell`): the `w/[workspaceId]` layout awaits it on
 * landing and on every workspace switch, before workspace content renders. The hook ALWAYS
 * resolves, NEVER throws, NEVER navigates (003's hook constraint) — see
 * `activateConfigForWorkspace` below for the fetch -> parse -> validate -> resolve pipeline
 * that drives `config.state` through `loading -> active | invalid | unavailable`.
 *
 * `resolved` is kept as the EXACT object `resolve()` returns (already deep-frozen; never
 * copied here) and its `LocalizedText` fields stay raw — resolving them for display is a
 * consumer's job (`resolveText` + `$lib/platform`'s reactive `currentLanguage()`), so a
 * locale change re-resolves configured text without this store doing anything special
 * (D-005): it neither binds nor caches a locale itself.
 *
 * NOT a leaf module (research.md D-001, AGENTS.md "Leaf-module rule"): imports `$lib/shell`
 * for the activation seam and the sibling `../api` for the network fetch. The
 * parse/validate/resolve pipeline it drives stays leaf.
 */

import { registerConfigActivation } from '$lib/shell';
import type { WorkspaceWithRole } from '$lib/shell';

import { fetchWorkspaceSettings } from '../api';
import { parse } from '../parse';
import { resolve } from '../resolve';
import type { ConfigFinding, ResolvedConfig } from '../types';
import { validate } from '../validate';

/**
 * The config engine's state machine (data-model.md §3): `idle -> loading -> active |
 * invalid | unavailable`, one snapshot per workspace activation. `status === 'active'` is
 * the ONLY state carrying a resolved configuration (contracts/config-context.md) — consumers
 * render configuration-driven content in that state alone, and only for their current
 * workspace (SC-002: never a partial mix of two workspaces' concepts).
 */
export type ConfigState =
  | { status: 'idle' }
  | { status: 'loading'; workspaceId: string }
  | {
      status: 'active';
      workspaceId: string;
      /** Deep-frozen `resolve()` snapshot, unmodified. `LocalizedText` fields stay raw —
       *  resolve display text via `resolveText` + the active interface locale (D-005). */
      resolved: ResolvedConfig;
      /** `'cache'` ⇒ the platform staleness indication applies (FR-002a). */
      provenance: 'live' | 'cache';
      fetchedAt: Date | null;
    }
  | {
      status: 'invalid';
      workspaceId: string;
      /** Every Layer-1 (structural) or Layer-2 (cross-reference) finding, in rule order
       *  (FR-013). Never masked by cache provenance — a cache-marked-but-invalid body is
       *  STILL `invalid` (FR-002a). */
      findings: ConfigFinding[];
    }
  | { status: 'unavailable'; workspaceId: string };

class ConfigContext {
  /** {@link ConfigState} — see the module header for the full activation-driven state
   *  machine. */
  state = $state<ConfigState>({ status: 'idle' });

  async reload(current: WorkspaceWithRole): Promise<boolean> {
    await activateConfigForWorkspace(current);
    const state = this.state;
    return (
      state.status === 'active' &&
      state.workspaceId === current.workspace.id &&
      state.provenance === 'live'
    );
  }
}

/**
 * The config read surface (contracts/config-context.md) — a runes singleton, one instance
 * for the running app, mirroring `$lib/shell`'s `shell`.
 */
export const config = new ConfigContext();

/**
 * Monotonic activation counter — the COMPLETE workspace-switch re-entrancy mechanism for
 * this store (US2/SC-002; contracts/config-context.md "Activation protocol" § Re-entrancy;
 * data-model.md §3 "any state — workspace switch — loading, previous snapshot discarded
 * atomically"). Mirrors `$lib/shell`'s `activationSeq` idiom: incremented synchronously at the
 * start of every activation, with the value captured at that point (`seq` below) compared
 * against the — possibly-since-advanced — module value once the fetch's `await` returns, so
 * only the newest activation may ever commit a terminal state and an older in-flight
 * activation whose settle arrives late is dropped.
 *
 * No further guard is needed, by construction:
 * - `loading` is written unconditionally, BEFORE the function's only `await`. JS's
 *   run-to-completion semantics mean a call's synchronous prefix (increment + `loading` write)
 *   always finishes before a later call's prefix can begin, so `loading` writes — and thus the
 *   discarding of the previous snapshot — are strictly ordered by invocation order; a stale
 *   `loading` clobbering a newer one is impossible.
 * - Every terminal-state write (`active`, `invalid`, `unavailable`, including from `catch`)
 *   happens only after that `await` and is gated on `seq === activationSeq`: once a newer
 *   activation has started, an older one's late settle — whichever order the two fetches
 *   resolve in — is dropped instead of committing.
 */
let activationSeq = 0;

/**
 * Feature 003's config-activation hook (`registerConfigActivation`, `$lib/shell`; research.md
 * D-003): the workspace layout's load awaits this on landing and on every workspace switch,
 * before workspace content renders. Drives `config.state` through
 * `loading -> active | invalid | unavailable` for `current.workspace.id`:
 *
 * 1. `loading` immediately — the previous snapshot is discarded atomically, before the fetch
 *    itself settles (data-model.md §3; SC-002).
 * 2. `fetchWorkspaceSettings` (`../api`). `{ ok: false }` (network error, non-200 status — a
 *    retrieval failure, NOT a config error, FR-002a) -> `unavailable`.
 * 3. Otherwise the leaf pipeline: `parse`, then (only if it produced a document) `validate`.
 *    Any Layer-1 structural or Layer-2 cross-reference finding -> `invalid` with the
 *    collected findings — a cache-marked-but-invalid body is STILL `invalid`; its provenance
 *    never masks a bad document (FR-002a). Clean -> `active` with the frozen `resolve()`
 *    snapshot and the fetch's `provenance`/`fetchedAt` verbatim.
 *
 * ALWAYS resolves, NEVER throws (the whole body is wrapped so an unexpected throw also lands
 * `unavailable` rather than propagating out to the shell), NEVER navigates (003's hook
 * constraint).
 */
async function activateConfigForWorkspace(
  current: WorkspaceWithRole
): Promise<void> {
  const workspaceId = current.workspace.id;
  const seq = ++activationSeq;

  config.state = { status: 'loading', workspaceId };

  try {
    const result = await fetchWorkspaceSettings(workspaceId);

    if (seq !== activationSeq) {
      return; // superseded by a newer activation while the fetch was in flight
    }

    if (!result.ok) {
      config.state = { status: 'unavailable', workspaceId };
      return;
    }

    const { document, findings: structuralFindings } = parse(result.body);

    if (!document) {
      config.state = {
        status: 'invalid',
        workspaceId,
        findings: [...structuralFindings]
      };
      return;
    }

    const crossReferenceFindings = validate(document);

    if (crossReferenceFindings.length > 0) {
      config.state = {
        status: 'invalid',
        workspaceId,
        findings: crossReferenceFindings
      };
      return;
    }

    config.state = {
      status: 'active',
      workspaceId,
      resolved: resolve(document),
      provenance: result.provenance,
      fetchedAt: result.fetchedAt
    };
  } catch {
    if (seq === activationSeq) {
      config.state = { status: 'unavailable', workspaceId };
    }
  }
}

registerConfigActivation(activateConfigForWorkspace);
