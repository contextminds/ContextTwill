/**
 * Backend fetchers for the knowledge-base dashboard (feature 005, US1 + US2): the three
 * read-only backend operations `contracts/backend-usage.md` documents —
 *
 * - **OP-1** `GET /api/resources/fulltext` (contracts/backend-usage.md OP-1): used here for
 *   per-item-type view-item discovery ({@link fetchViewItems}, research.md D-001), the
 *   mount-time KB-emptiness probe ({@link probeKnowledgeBase}, research.md D-007), and — US2 —
 *   the unfiltered related-structure fetch for a `byRelatedItemType` grouping
 *   ({@link fetchRelatedStructure}, research.md D-005).
 * - **OP-2** `POST /api/resources` (contracts/backend-usage.md OP-2): the batched, form-encoded
 *   describe ({@link describeResources}).
 * - **OP-3** `POST /api/direct-paths` (contracts/backend-usage.md OP-3, research.md D-005): US2's
 *   related-item column assignment ({@link fetchDirectPaths}).
 *
 * {@link assembleDashboardItems} is the domain-blind join (data-model.md §3.1) that turns one
 * {@link fetchViewItems} result plus one {@link describeResources} result into `DashboardItem[]`
 * — placed HERE rather than in the page store, chosen so US1's store and US2's extended
 * pipeline (whose `describeResources` call describes a SUPERSET of `hits`' URIs — the view-item
 * union PLUS related-item URIs, contracts/backend-usage.md OP-2) share one join implementation
 * instead of duplicating it in `context.svelte.ts`.
 *
 * NOT a leaf module (tasks.md "Leaf-module rule"): imports `$lib/auth` (`authFetch`) plus this
 * feature's own leaves — `./query` (`discoveryParams`/`probeParams`/`QUERY_LIMIT`), `./parse`
 * (wire-to-internal parsers, incl. {@link parseDirectPaths}), and `./types` (wire/internal
 * shapes, incl. `DirectPath`). The leaves themselves stay `$lib`-free; only this file and
 * `context.svelte.ts` (T018, extended at T034) import `$lib`.
 *
 * **`QUERY_LIMIT` is owned by `./query`, not redefined here** (decisions-log.md "T015" —
 * `discoveryParams` must embed the limit in its own leaf-pure output, so `query.ts` owns the
 * constant; this file imports it, the single source of truth for the transport bound,
 * research.md D-012). **`EDGE_LIMIT` (D-012's other constant, for `POST /api/direct-paths`) IS
 * defined here** (see the "Fixed transport bounds" section below): unlike `QUERY_LIMIT`, it
 * belongs to a call `./query` — a LEAF — never builds, so it has no leaf-module owner to import
 * from instead; {@link fetchDirectPaths} is its only user (decisions-log.md "T015"/"T017").
 *
 * **Session behavior (research.md D-013, contracts/backend-usage.md wire quirk 7): every call
 * below — including US2's {@link fetchRelatedStructure} and {@link fetchDirectPaths} — uses
 * `authFetch`'s default `sessionExpiryStatuses` ({401}) — no override is passed anywhere in this
 * file.** A 403 remains a normal authorization response and never clears the session.
 */

import { authFetch } from '$lib/auth';

import { batchUris } from '../shell/api/batch';
import {
  parseDescribed,
  parseDirectPaths,
  parseFulltextHit,
  type ParsedDescribedResource,
  type ParsedDirectPath,
  type ParsedFulltextHit
} from './parse';
import { discoveryParams, probeParams, QUERY_LIMIT } from './query';
import type {
  DashboardItem,
  DescribedResource,
  DirectPath,
  FulltextResource
} from './types';

const FULLTEXT_ENDPOINT = '/api/resources/fulltext';
const DESCRIBE_ENDPOINT = '/api/resources';
const DIRECT_PATHS_ENDPOINT = '/api/direct-paths';

// ---------------------------------------------------------------------------------------
// Fixed transport bounds (research.md D-012) — mirrors `./query`'s own "Fixed transport bounds"
// section; `QUERY_LIMIT` is owned there and imported above. `EDGE_LIMIT` is the other D-012
// constant, owned HERE because it belongs to a `direct-paths` request `./query` (a LEAF) never
// builds.
// ---------------------------------------------------------------------------------------

/**
 * The `limit` sent on `POST /api/direct-paths` (contracts/backend-usage.md OP-3; research.md
 * D-012) — a fixed technical bound, not a domain/config value (never read from
 * customization.json), mirroring `./query`'s `QUERY_LIMIT`. {@link fetchDirectPaths} is this
 * constant's only user (decisions-log.md "T015"/"T017").
 */
export const EDGE_LIMIT = 2000;

// ---------------------------------------------------------------------------------------
// Transport error + shared request helpers (private)
// ---------------------------------------------------------------------------------------

/**
 * A non-2xx response from any of this module's fetchers (contracts/backend-usage.md
 * OP-1/OP-2/OP-3). `endpoint` (the exact request URL, including its query string for GET calls)
 * and `status` are for logging/debugging only — the page store (T018, extended at T034)
 * collapses every failure from any pipeline request to one generic `error { retry }` state
 * (data-model.md §4, research.md D-013): this feature never differentiates user-facing behavior
 * by status code.
 */
export class DashboardApiError extends Error {
  readonly endpoint: string;
  readonly status: number;

  constructor(endpoint: string, status: number) {
    super(`${endpoint} failed with status ${status}`);
    this.name = 'DashboardApiError';
    this.endpoint = endpoint;
    this.status = status;
  }
}

/**
 * Shared GET-and-parse-JSON helper. Uses `authFetch`'s DEFAULT session behavior (see module
 * docblock — no `sessionExpiryStatuses` override). A non-ok response throws
 * {@link DashboardApiError}; a session-expiry redirect surfaces as `authFetch`'s own
 * `SessionExpiredError`, let through unchanged (the page is already being left).
 */
async function getJson<T>(url: string): Promise<T> {
  const response = await authFetch(url);

  if (!response.ok) {
    throw new DashboardApiError(url, response.status);
  }

  return (await response.json()) as T;
}

/**
 * Shared `application/x-www-form-urlencoded` POST-and-parse-JSON helper. Uses `authFetch`'s
 * DEFAULT session behavior (see module docblock). A non-ok response throws
 * {@link DashboardApiError}.
 */
async function postForm<T>(url: string, body: URLSearchParams): Promise<T> {
  const response = await authFetch(url, {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body
  });

  if (!response.ok) {
    throw new DashboardApiError(url, response.status);
  }

  return (await response.json()) as T;
}

/**
 * `GET /api/resources/fulltext` with pre-built `params` (contracts/backend-usage.md OP-1) —
 * shared by {@link fetchViewItems} and {@link fetchRelatedStructure} (both via
 * `fetchItemTypeHits`) and {@link probeKnowledgeBase}.
 */
async function fetchFulltext(
  params: URLSearchParams
): Promise<FulltextResource[]> {
  return getJson<FulltextResource[]>(
    `${FULLTEXT_ENDPOINT}?${params.toString()}`
  );
}

// ---------------------------------------------------------------------------------------
// fetchViewItems — per-item-type discovery (research.md D-001, contracts/backend-usage.md OP-1
// "View items (per item type)" row)
// ---------------------------------------------------------------------------------------

/**
 * One {@link fetchViewItems} result: every discovery hit across all per-item-type queries
 * (duplicates possible by design — an item matching several of the view's types yields one hit
 * per matching type, data-model.md §3.1 "provenance"), plus whether ANY per-type response
 * reached {@link QUERY_LIMIT} in length (research.md D-012 — the caller ORs this into the
 * view's overall `truncated` flag, data-model.md §3.4, alongside {@link fetchRelatedStructure}'s
 * and {@link fetchDirectPaths}'s own truncation signals when a byRelatedItemType grouping is
 * active).
 *
 * Reused verbatim (T033) as {@link fetchRelatedStructure}'s return shape: its single
 * related-structure `fulltext` call has exactly the same per-type discovery shape as one entry of
 * `fetchViewItems`'s parallel set — `hits` are that one call's results (tagged with
 * `relatedItemTypeId`), `truncated` is that one call's own limit check.
 */
export interface ViewItemDiscovery {
  readonly hits: readonly ParsedFulltextHit[];
  readonly truncated: boolean;
}

/**
 * One `GET /api/resources/fulltext` call for one item type (research.md D-001) — the unit
 * {@link fetchViewItems} runs in parallel, once per entry of `itemTypeIds`; also called
 * directly, a single time, by {@link fetchRelatedStructure} (US2) for the related item type —
 * see that function's TSDoc for why the shapes coincide exactly (it never passes
 * `statusConditions`, so its call stays unfiltered regardless of this parameter's addition).
 */
async function fetchItemTypeHits(
  workspaceId: string,
  itemTypeId: string,
  statusConditions: readonly string[] = []
): Promise<{ hits: ParsedFulltextHit[]; truncated: boolean }> {
  const raw = await fetchFulltext(
    discoveryParams({ workspaceId, itemTypeId, statusConditions })
  );

  return {
    hits: raw.map((hit) => parseFulltextHit(hit, itemTypeId)),
    truncated: raw.length === QUERY_LIMIT
  };
}

/**
 * Discovers a view's items: one `GET /api/resources/fulltext` per entry of `itemTypeIds`, run
 * IN PARALLEL (`Promise.all`), each carrying the SAME `statusConditions` (contracts/backend-usage.md
 * OP-1 "View items (per item type)" row; research.md D-001/D-003). Omitted or empty ->
 * `discoveryParams` emits no `status` parameter at all (US1's unfiltered load). Each hit is
 * tagged with the item type of the call that returned it via `parseFulltextHit` — the sole
 * authoritative item-type provenance source (never derived from `DescribedResource.tags`,
 * contracts/backend-usage.md wire quirk 3).
 *
 * **`statusConditions` parameter added at T034 (US2)** — a necessary completion, not a T033
 * follow-on: decisions-log.md "T015" describes `discoveryParams`'s OWN `statusConditions` slot as
 * fully wired ("T031 ... only needs to start PASSING a non-empty array"), but neither
 * {@link fetchItemTypeHits} nor this function ever actually THREADED such an argument through to
 * `discoveryParams` before now — every call was hardcoded to the unfiltered shape. `context.svelte.ts`
 * (T034) is this function's only caller and needs a per-view-filter-state-compiled array here;
 * {@link fetchRelatedStructure} (T033) deliberately keeps calling {@link fetchItemTypeHits} with
 * no third argument, preserving its documented always-unfiltered behavior unchanged.
 *
 * Callers pass the DEDUPLICATED set of `hits[].uri` (e.g.
 * `new Set(hits.map((hit) => hit.uri))`) as {@link describeResources}'s `uris` argument — this
 * function does not dedupe its own `hits`: the (possibly repeated) per-type hit list is exactly
 * the provenance a later {@link assembleDashboardItems} call needs.
 *
 * An empty `itemTypeIds` resolves `{ hits: [], truncated: false }` without issuing any request.
 *
 * @throws {DashboardApiError} if any per-type request responds non-2xx — the whole discovery
 * fails together (data-model.md §4 "any request fails" — no partial view is ever assembled from
 * a subset of item types).
 */
export async function fetchViewItems(
  workspaceId: string,
  itemTypeIds: readonly string[],
  statusConditions: readonly string[] = []
): Promise<ViewItemDiscovery> {
  const perType = await Promise.all(
    itemTypeIds.map((itemTypeId) =>
      fetchItemTypeHits(workspaceId, itemTypeId, statusConditions)
    )
  );

  return {
    hits: perType.flatMap((result) => result.hits),
    truncated: perType.some((result) => result.truncated)
  };
}

// ---------------------------------------------------------------------------------------
// describeResources — batched describe (research.md D-001, contracts/backend-usage.md OP-2)
// ---------------------------------------------------------------------------------------

/**
 * Describes `uris` via `POST /api/resources`, form-encoded with one repeated `uri` field per
 * entry of `uris` plus `scope=workspace:{workspaceId}` (contracts/backend-usage.md OP-2;
 * research.md D-001 — POST, not GET, to keep hundreds of URIs out of URL-length limits).
 * `uris` is expected to already be the deduplicated union the caller assembled — this feature's
 * only caller (`context.svelte.ts`, T018) forms it from {@link fetchViewItems}'s `hits` (and,
 * from US2 on, also `fetchRelatedStructure`'s hits, T033) — this function performs no
 * deduplication of its own.
 *
 * **Batched under the backend's undocumented 100-URI cap** (`DESCRIBE_URI_LIMIT`,
 * `../shell/api/batch` — read that module for the measurement and its consequences): `uris` is
 * split into consecutive batches of at most 100 and one request is issued per batch, the batches
 * running CONCURRENTLY (`Promise.all`) and their results concatenated in batch order, so the
 * describe stays ONE round-trip's latency wide rather than N sequential ones — matching how
 * {@link fetchViewItems} already fans out per item type. This is not an optimization: over the
 * cap the backend answers 400 outright (never a truncated 200), so an unbatched describe fails
 * the ENTIRE view load for any view holding more than 100 items — `QUERY_LIMIT` alone allows 500
 * per item type. Any batch failing rejects the whole call, exactly as the single-request form
 * did: a partially-described view is never assembled and passed off as complete.
 *
 * Each `DescribedResource` is parsed via `parseDescribed(_, activeLocale)` (`./parse`,
 * research.md D-011); `activeLocale` is a plain parameter supplied by the caller (the store),
 * never read from Paraglide here — mirroring every leaf parser in this feature.
 *
 * An empty `uris` resolves `[]` WITHOUT issuing any request — matching
 * contracts/backend-usage.md OP-2 ("supplying no `uri` returns `[]`") defensively rather than
 * relying on a network round-trip to prove it.
 *
 * @throws {DashboardApiError} if ANY batch's request responds non-2xx.
 */
export async function describeResources(
  workspaceId: string,
  uris: readonly string[],
  activeLocale: string
): Promise<ParsedDescribedResource[]> {
  if (uris.length === 0) {
    return [];
  }

  const batches = await Promise.all(
    batchUris(uris).map((batch) => {
      const body = new URLSearchParams();
      for (const uri of batch) {
        body.append('uri', uri);
      }
      body.append('scope', `workspace:${workspaceId}`);

      return postForm<DescribedResource[]>(DESCRIBE_ENDPOINT, body);
    })
  );

  return batches
    .flat()
    .map((resource) => parseDescribed(resource, activeLocale));
}

// ---------------------------------------------------------------------------------------
// probeKnowledgeBase — mount-time KB-emptiness probe (research.md D-007,
// contracts/backend-usage.md OP-1 "KB-emptiness probe" row)
// ---------------------------------------------------------------------------------------

/**
 * The mount-time KB-emptiness probe: one `GET /api/resources/fulltext` with `limit=1`, unscoped
 * by item type, no status conditions (`probeParams`, research.md D-007). Resolves `true` when
 * the workspace's knowledge base holds at least one item at all, `false` when it holds none —
 * the sole discriminator between the `kbEmpty` state and a view's own `noMatch` state
 * (data-model.md §4; a view scoped to item types that happen to hold zero items must NOT be
 * mistaken for an empty knowledge base).
 *
 * @throws {DashboardApiError} if the request responds non-2xx.
 */
export async function probeKnowledgeBase(
  workspaceId: string
): Promise<boolean> {
  const raw = await fetchFulltext(probeParams({ workspaceId }));

  return raw.length > 0;
}

// ---------------------------------------------------------------------------------------
// assembleDashboardItems — the domain-blind join (data-model.md §3.1, research.md D-001)
// ---------------------------------------------------------------------------------------

/**
 * Joins one {@link fetchViewItems} result's `hits` with one {@link describeResources} result
 * into the `DashboardItem[]` data-model.md §3.1 defines. This is the "final `DashboardItem[]`
 * assembly" tasks.md's T017 text leaves optional to place here or in the page store — placed
 * HERE (see module docblock for why).
 *
 * For each entry of `described`, looks up its accumulated `itemTypeIds` — every DISTINCT
 * `itemTypeId` any `hits` entry recorded for that URI, in first-seen order (data-model.md §3.1
 * "≥1 entry", research.md D-001) — and emits one `DashboardItem`. A `described` entry whose URI
 * matches NO `hits` entry is skipped (never becomes a `DashboardItem`): from US2 on, this is the
 * expected, normal case for a related-item description sharing the same batched
 * `describeResources` call (contracts/backend-usage.md OP-2) — those results feed
 * related-structure column building (tasks.md T032/T034), not the view's own item list.
 * `described` is trusted to carry at most one entry per URI (the caller's `uris` argument to
 * {@link describeResources} is itself expected to be deduplicated) — a repeat would simply
 * overwrite the earlier `DashboardItem` in construction order, mirroring `parse.ts`
 * `foldStatuses`'s documented "later entry wins" convention.
 *
 * Pure — issues no request, never throws.
 */
export function assembleDashboardItems(
  hits: readonly ParsedFulltextHit[],
  described: readonly ParsedDescribedResource[]
): DashboardItem[] {
  const itemTypeIdsByUri = new Map<string, string[]>();

  for (const hit of hits) {
    const itemTypeIds = itemTypeIdsByUri.get(hit.uri);
    if (itemTypeIds === undefined) {
      itemTypeIdsByUri.set(hit.uri, [hit.itemTypeId]);
    } else if (!itemTypeIds.includes(hit.itemTypeId)) {
      itemTypeIds.push(hit.itemTypeId);
    }
  }

  const items: DashboardItem[] = [];

  for (const resource of described) {
    const itemTypeIds = itemTypeIdsByUri.get(resource.uri);
    if (itemTypeIds === undefined) {
      continue;
    }

    items.push({
      uri: resource.uri,
      itemTypeIds,
      name: resource.name,
      values: resource.values,
      createdAt: resource.createdAt,
      lastModified: resource.lastModified
    });
  }

  return items;
}

// ---------------------------------------------------------------------------------------
// fetchRelatedStructure — related-structure fetch for a byRelatedItemType grouping (US2,
// research.md D-005, contracts/backend-usage.md OP-1 "Related-structure fetch" row)
// ---------------------------------------------------------------------------------------

/**
 * Fetches the full item set of `relatedItemTypeId` — the column structure for a
 * `byRelatedItemType` grouping (research.md D-005; contracts/backend-usage.md OP-1
 * "Related-structure fetch" row): ONE `GET /api/resources/fulltext` call, deliberately
 * UNFILTERED (no `status` conditions) — a closed/hidden related item must still surface its own
 * open items (D-005 "visibility over hiding"; the view's OWN filters bind only to the view's
 * item set, never to the related structure). The request shape is exactly
 * {@link fetchItemTypeHits}'s — `discoveryParams({ workspaceId, itemTypeId: relatedItemTypeId
 * })` with `statusConditions` omitted — reused verbatim rather than duplicated
 * (decisions-log.md "T015": "no separate function [for this row] ... T033 reuses
 * `discoveryParams` rather than adding a redundant third function").
 *
 * Returns the same per-type discovery shape {@link fetchViewItems} computes internally for each
 * of ITS item types ({@link ViewItemDiscovery} — hits tagged with `relatedItemTypeId`, plus this
 * single call's own `truncated` signal); the caller ORs `truncated` into the view's overall flag
 * alongside {@link fetchViewItems}'s (data-model.md §3.4, research.md D-012). Response consumed:
 * `resource` URIs only (labels/scopes ignored, same as every other fulltext use in this file) —
 * the related items' DISPLAY labels are resolved later, from the SAME batched
 * {@link describeResources} call the store issues for the view's own items
 * (contracts/backend-usage.md OP-2 "also the related-structure URIs when a byRelatedItemType
 * grouping is active"); this function deliberately takes no `activeLocale` parameter because it
 * never itself produces a name (mirrors {@link fetchViewItems}'s own two-parameter shape).
 *
 * Called by the store ONLY when a byRelatedItemType grouping is active (T034 decides that); this
 * function is unconditionally callable.
 *
 * @throws {DashboardApiError} if the request responds non-2xx.
 */
export async function fetchRelatedStructure(
  workspaceId: string,
  relatedItemTypeId: string
): Promise<ViewItemDiscovery> {
  return fetchItemTypeHits(workspaceId, relatedItemTypeId);
}

// ---------------------------------------------------------------------------------------
// fetchDirectPaths — related-item column assignment (US2, research.md D-005,
// contracts/backend-usage.md OP-3)
// ---------------------------------------------------------------------------------------

/**
 * {@link fetchDirectPaths}'s wire body (contracts/backend-usage.md OP-3; data-model.md §1.3):
 * one repeated `resource` per entry of `resourceUris` — already the UNION the caller assembled
 * (all view-item URIs plus all related-item URIs) — plus `scope=workspace:{workspaceId}` and
 * `limit={EDGE_LIMIT}`. `exclude` is never sent (this feature never omits already-seen edges).
 */
function directPathsBody(
  workspaceId: string,
  resourceUris: readonly string[]
): URLSearchParams {
  const body = new URLSearchParams();
  for (const uri of resourceUris) {
    body.append('resource', uri);
  }
  body.append('scope', `workspace:${workspaceId}`);
  body.append('limit', String(EDGE_LIMIT));
  return body;
}

/**
 * Assigns view items to related-item columns for a `byRelatedItemType` grouping: ONE
 * `POST /api/direct-paths` call (contracts/backend-usage.md OP-3; research.md D-005),
 * form-encoded via {@link directPathsBody} — `resourceUris` is the caller-assembled union of all
 * view-item URIs plus all related-item URIs (data-model.md §1.3); `scope=workspace:{workspaceId}`;
 * `limit={EDGE_LIMIT}`.
 *
 * Returns the parsed `{source, target}` edge pairs via {@link parseDirectPaths} — `edgeUri`/
 * `edgeLabel` are dropped (no typed-relationship semantics in v1, contracts/backend-usage.md
 * OP-3). The caller feeds these into `derive.ts`'s `GroupingSpec.edges` for direction-agnostic
 * column membership (research.md D-005) and separately checks `result.length === EDGE_LIMIT`
 * itself for truncation — this function returns a plain array, not a `{ paths, truncated }`
 * wrapper (unlike {@link fetchViewItems}/{@link fetchRelatedStructure}'s
 * {@link ViewItemDiscovery}), since {@link EDGE_LIMIT} is exported precisely so callers can make
 * that check themselves.
 *
 * Called by the store ONLY when a byRelatedItemType grouping is active (T034 decides that); this
 * function is unconditionally callable.
 *
 * @throws {DashboardApiError} if the request responds non-2xx.
 */
export async function fetchDirectPaths(
  workspaceId: string,
  resourceUris: readonly string[]
): Promise<ParsedDirectPath[]> {
  const raw = await postForm<DirectPath[]>(
    DIRECT_PATHS_ENDPOINT,
    directPathsBody(workspaceId, resourceUris)
  );

  return parseDirectPaths(raw);
}
