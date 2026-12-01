/**
 * Lazy per-workspace chat-graph resolution and persistence for the AI assistant
 * (011-ai-assistant, US4 T064 — pulled forward into the US3 wave per
 * `specs/011-ai-assistant/decisions-log.md` "US3 scheduling ruling": US3's attachment upload
 * (OP-2, T052/T055) targets this module's resolved graph id, so it lands ahead of its
 * originally-scheduled US4 slot — nothing about US4's own ordering changes, {@link
 * resolveChatGraphId} is simply satisfied early).
 *
 * Behavior source (research.md D-013; data-model.md §5 "Chat-graph bootstrap";
 * implementation-details.md "Chat-graph storage"; contracts/backend-usage.md OP-8):
 *
 * ```text
 * GET /api/user/settings  (cache: 'no-store')
 *    +- chat-graph id present for this workspace --> use it
 *    \- absent --> create via POST /api/graphs (labelled `${userId}-chat-graph`)
 *                     \-> PUT /api/user/settings (read-merge-write)  --> use it
 * ```
 *
 * **Why the settings read is never cached** (D-013's caution): `/api/user/settings` serves
 * `ETag`/`Last-Modified` with no `Cache-Control`, so a browser may serve a stale document, and
 * a same-URL `PUT` does not reliably invalidate that cache against the real backend. A stale
 * read here would re-report "absent" for a workspace this module — or an earlier resolution
 * earlier in the same session — already bootstrapped, silently creating a duplicate graph on
 * every repeat visit. Every settings GET this module issues therefore passes
 * `cache: 'no-store'` explicitly. `$lib/shell/api`'s `getUserSettingsStrict` is deliberately
 * NOT reused for the read because it omits that override (correct for its own 003/007 call
 * sites, wrong here) — see decisions-log.md "T059".
 *
 * **Two-key settings schema, and the legacy-pair reconciliation** (decisions-log.md "T059",
 * "T050"): this module owns a go-forward, namespaced key —
 * `assistantChatGraphs: Record<workspaceId, graphId>` — checked FIRST on every read. A LEGACY
 * flat pair (`assistantChatWorkspace` + `assistantChatGraph`) was found live on the shared
 * test account (T050's live probe: `assistantChatWorkspace: "ALLQA"` /
 * `assistantChatGraph: "qr8Jw"`, a real graph predating this feature — plausibly a
 * predecessor frontend's ad-hoc convention; the literal key names are undocumented anywhere
 * in bm-docs, canonical or deprecated). Nothing proves the pair is dead, so it is treated as a
 * READ-ONLY fallback for continuity with a member's pre-existing chat history:
 * `assistantChatWorkspace === workspaceId` with a usable `assistantChatGraph` counts as
 * "existing" exactly like the namespaced key, but is only consulted when the namespaced key
 * has no entry for this workspace. This module NEVER writes, deletes or migrates the legacy
 * pair — every persist is a read-merge-write that carries it through untouched, like any other
 * unrelated settings key (`theme`, `lastOpenedWorkspaceId`, …).
 *
 * **E-4 context** (contracts/backend-usage.md "Escalations"): the id this module resolves is
 * exactly what US3's attachment upload (`PUT /api/graphs/{graphId}/files/{fileName}`, OP-2)
 * targets. That endpoint currently 404s on staging regardless of which graph id is used
 * (verified against a pre-existing graph, a brand-new graph, and a raw curl request) — a
 * backend deployment gap, not a defect in the id this module produces. This module's own three
 * calls (`GET`/`PUT /api/user/settings`, `POST /api/graphs`) are unaffected by E-4.
 *
 * NOT a leaf module (tasks.md "Leaf-module rule"): imports `$lib/auth` (`authFetch`) and
 * `$lib/shell/api` (the pure `normalizeId` boundary) — the same non-leaf allowance `./api.ts`
 * and `./context.svelte.ts` have. `userId` is a CALLER-resolved parameter, never read from
 * `$lib/shell` here — mirrors `./api.ts`'s `streamTurn` (decisions-log.md "T024": "workspace
 * NAME and clientName are caller-resolved parameters ... never imported here"): `$lib/shell`'s
 * `shell.user.id` is a runes `$state` singleton with no precedent of being read from a plain
 * node-project test, so `context.svelte.ts` (T066) is the one place that reads it and passes
 * it down, exactly as it already does for `streamTurn`'s `workspace`/`clientName`.
 */

import { authFetch } from '$lib/auth';
import { normalizeId } from '$lib/shell/api';

// ---------------------------------------------------------------------------
// Endpoints (contracts/backend-usage.md OP-8; twill-test/contracts/openapi.yaml `POST /graphs`)
// ---------------------------------------------------------------------------

/** `GET | PUT /api/user/settings` — the shared, schema-less per-user settings document
 *  (contracts/backend-usage.md OP-8). */
const SETTINGS_ENDPOINT = '/api/user/settings';

/** `POST /api/graphs` — creates a new, empty graph owned by the signed-in user
 *  (`twill-test/contracts/openapi.yaml` `createGraph`). */
const GRAPHS_ENDPOINT = '/api/graphs';

// ---------------------------------------------------------------------------
// Settings schema (decisions-log.md "T059") — the two keys this module reads/writes
// ---------------------------------------------------------------------------

/** The go-forward, namespaced settings key this module owns: one entry per workspace the
 *  member has bootstrapped a chat graph for. Checked FIRST on every read. */
const NAMESPACED_KEY = 'assistantChatGraphs';

/** Legacy flat-pair settings keys (decisions-log.md "T050" live-probe finding) — a read-only
 *  fallback, NEVER written by this module (see the module header). */
const LEGACY_WORKSPACE_KEY = 'assistantChatWorkspace';
const LEGACY_GRAPH_KEY = 'assistantChatGraph';

// ---------------------------------------------------------------------------
// Public types
// ---------------------------------------------------------------------------

/** {@link resolveChatGraphId}'s parameters. */
export interface ResolveChatGraphIdParams {
  /** The workspace's **name-form** id (contracts/backend-usage.md rule 1 — e.g. `"ALLQA"`;
   *  the same convention `./api.ts`'s `StreamTurnParams.workspace` uses). Scopes both the
   *  settings lookup and, on the create path, the persisted mapping's key. */
  workspaceId: string;
  /** The signed-in member's id — CALLER-resolved (see the module header); used only to build
   *  the create label `` `${userId}-chat-graph` ``. */
  userId: string;
}

/**
 * A non-2xx response from any of the three calls {@link resolveChatGraphId} may issue (the
 * settings read, `POST /api/graphs`, or the settings write). Mirrors `AssistantApiError`
 * (`./api.ts`) / `ShellApiError` (`$lib/shell/api`) in shape — `endpoint`/`status` are for
 * logging and diagnostics only, deliberately no body-derived message.
 */
export class ChatGraphError extends Error {
  readonly endpoint: string;
  readonly status: number;

  constructor(endpoint: string, status: number) {
    super(`${endpoint} failed with status ${status}`);
    this.name = 'ChatGraphError';
    this.endpoint = endpoint;
    this.status = status;
  }
}

// ---------------------------------------------------------------------------
// Single-flight dedupe (decisions-log.md "T059" MUST-PIN 4)
// ---------------------------------------------------------------------------

/**
 * In-flight resolutions keyed by `workspaceId` only (a member has exactly one signed-in
 * `userId` per app session, so workspace alone disambiguates every real call site). Entries
 * are removed as soon as their promise settles — success OR failure — so this is dedupe of
 * concurrent races only, never permanent memoization: a call issued after the previous one
 * already settled always issues a fresh read, and a failed resolution never wedges a later
 * attempt.
 */
const inFlightResolutions = new Map<string, Promise<string>>();

// ---------------------------------------------------------------------------
// resolveChatGraphId — the only export besides the types/error above
// ---------------------------------------------------------------------------

/**
 * Resolves the signed-in member's chat-graph id for `params.workspaceId`, creating and
 * persisting one the first time this workspace is used (research.md D-013; data-model.md §5
 * "Chat-graph bootstrap" — see the module header for the full flow, the no-store rationale,
 * and the legacy-pair reconciliation).
 *
 * Concurrent calls for the SAME `workspaceId` coalesce into one underlying resolution and
 * resolve to the same id (single-flight, see {@link inFlightResolutions}); calls for
 * different workspaces never block each other.
 *
 * @throws {ChatGraphError} when the settings read, the graph creation, or the settings write
 *   fails. A creation failure never triggers the settings write (no partial persistence).
 */
export async function resolveChatGraphId(
  params: ResolveChatGraphIdParams
): Promise<string> {
  const { workspaceId, userId } = params;

  const existing = inFlightResolutions.get(workspaceId);

  if (existing) {
    return existing;
  }

  const resolution = resolveUncached(workspaceId, userId).finally(() => {
    inFlightResolutions.delete(workspaceId);
  });

  inFlightResolutions.set(workspaceId, resolution);

  return resolution;
}

/** The actual bootstrap flow (D-013), wrapped by {@link resolveChatGraphId}'s single-flight
 *  map: read the settings document once, return an existing id if one resolves, otherwise
 *  create a graph and persist it before returning the new id. */
async function resolveUncached(
  workspaceId: string,
  userId: string
): Promise<string> {
  const settings = await readSettings();
  const existingId = extractExistingGraphId(settings, workspaceId);

  if (existingId !== undefined) {
    return existingId;
  }

  const graphId = await createChatGraph(userId);

  await persistChatGraphId(settings, workspaceId, graphId);

  return graphId;
}

// ---------------------------------------------------------------------------
// Settings read (D-013's no-store rule)
// ---------------------------------------------------------------------------

/**
 * `GET /api/user/settings` with `cache: 'no-store'` (D-013 — see the module header's
 * cacheability rationale). A non-object, unparseable, or empty body degrades to `{}` (an empty
 * settings document is a legitimate "nothing bootstrapped yet" state, not a failure — the same
 * malformed-resolves-like-absent posture `./envelopes.ts` uses for the wire, decisions-log.md
 * "T014") — only a non-2xx status is a {@link ChatGraphError}.
 */
async function readSettings(): Promise<Record<string, unknown>> {
  const response = await authFetch(SETTINGS_ENDPOINT, { cache: 'no-store' });

  if (!response.ok) {
    throw new ChatGraphError(SETTINGS_ENDPOINT, response.status);
  }

  const body: unknown = await response.json().catch(() => null);

  return isPlainObject(body) ? body : {};
}

// ---------------------------------------------------------------------------
// Existing-id extraction — the two-key schema (decisions-log.md "T059")
// ---------------------------------------------------------------------------

/**
 * Looks up an existing chat-graph id for `workspaceId` in an already-read settings document:
 * the namespaced key ({@link readNamespacedGraphId}) FIRST, the legacy flat pair
 * ({@link readLegacyGraphId}) as a fallback only when the namespaced key has no entry for this
 * workspace. Returns `undefined` when neither source has one — the caller then creates.
 */
function extractExistingGraphId(
  settings: Record<string, unknown>,
  workspaceId: string
): string | undefined {
  return (
    readNamespacedGraphId(settings, workspaceId) ??
    readLegacyGraphId(settings, workspaceId)
  );
}

/** The go-forward `assistantChatGraphs[workspaceId]` entry, or `undefined`. */
function readNamespacedGraphId(
  settings: Record<string, unknown>,
  workspaceId: string
): string | undefined {
  const map = settings[NAMESPACED_KEY];

  if (!isPlainObject(map)) {
    return undefined;
  }

  return usableString(map[workspaceId]);
}

/**
 * The legacy `assistantChatWorkspace`/`assistantChatGraph` flat pair (decisions-log.md
 * "T050"), read-only and consulted only when `assistantChatWorkspace` names THIS workspace —
 * never written or migrated by this module (module header).
 */
function readLegacyGraphId(
  settings: Record<string, unknown>,
  workspaceId: string
): string | undefined {
  if (settings[LEGACY_WORKSPACE_KEY] !== workspaceId) {
    return undefined;
  }

  return usableString(settings[LEGACY_GRAPH_KEY]);
}

/** A non-empty (after trim) string value — the "usable" test both settings sources share. */
function usableString(value: unknown): string | undefined {
  return typeof value === 'string' && value.trim().length > 0
    ? value
    : undefined;
}

/** A non-array object — the shared shape guard for both the settings document itself and the
 *  namespaced map inside it. */
function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

// ---------------------------------------------------------------------------
// Create (`twill-test/contracts/openapi.yaml` `POST /graphs` `CreateGraphForm`)
// ---------------------------------------------------------------------------

/**
 * `POST /api/graphs`, form-urlencoded (openapi.yaml `CreateGraphForm`): `name` is the label
 * data-model.md §5 / research.md D-013 pin as `` `${userId}-chat-graph` ``; `isPrivate` is the
 * string `'true'` (the schema's own description: this legacy flag "should always be set to
 * `true`"); `comment` is required but unconstrained, so an empty string is valid and carries
 * no information. The form's OPTIONAL `workspace` field (assigns the graph to an org Workspace
 * resource) is DELIBERATELY never sent — conflating it with this feature's own client-side
 * `workspaceId` settings key would be a category error.
 *
 * `Graph.id` on the 200 response is a wire `Id` (openapi.yaml: "typically... `name` and `uri`
 * form"), normalized via `$lib/shell/api`'s `normalizeId` before it is ever returned or
 * persisted — never the raw wire shape.
 */
async function createChatGraph(userId: string): Promise<string> {
  const body = new URLSearchParams();
  body.set('name', `${userId}-chat-graph`);
  body.set('isPrivate', 'true');
  body.set('comment', '');

  const response = await authFetch(GRAPHS_ENDPOINT, {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body
  });

  if (!response.ok) {
    throw new ChatGraphError(GRAPHS_ENDPOINT, response.status);
  }

  const raw = (await response.json()) as { id?: unknown };

  return normalizeId(raw.id, 'Graph.id (POST /api/graphs response)');
}

// ---------------------------------------------------------------------------
// Persist (read-merge-write; module header's no-partial-write guarantee)
// ---------------------------------------------------------------------------

/**
 * `PUT /api/user/settings` with the newly-created `graphId` merged into
 * `assistantChatGraphs[workspaceId]` of the ALREADY-READ `settings` document — every other
 * top-level key (including the untouched legacy pair, per the module header) rides through the
 * spread verbatim. Hand-rolled rather than reusing `$lib/shell/api`'s `putUserSettings` so a
 * failure here rejects with the same {@link ChatGraphError} type as the rest of this module,
 * with no error-translation shim around `ShellApiError` (an internal choice this module's test
 * suite deliberately leaves unpinned — see decisions-log.md "T059").
 */
async function persistChatGraphId(
  settings: Record<string, unknown>,
  workspaceId: string,
  graphId: string
): Promise<void> {
  const rawMap = settings[NAMESPACED_KEY];
  const existingMap = isPlainObject(rawMap) ? rawMap : {};

  const document: Record<string, unknown> = {
    ...settings,
    [NAMESPACED_KEY]: { ...existingMap, [workspaceId]: graphId }
  };

  const response = await authFetch(SETTINGS_ENDPOINT, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(document)
  });

  if (!response.ok) {
    throw new ChatGraphError(SETTINGS_ENDPOINT, response.status);
  }
}
