/**
 * Backend fetchers for the item detail sidebar (feature 006-item-detail-sidebar, US1/US3):
 * {@link describeResource} (the panel's own displayed item), {@link describeResources} (the
 * batched form the related-item join uses) — the two shapes of `POST /api/resources`,
 * form-encoded, per contracts/backend-usage.md OP-1 — and {@link relatedResources} (US3, T041,
 * OP-2), which resolves and JOINS a full related-items result in one call (see below).
 *
 * NOT a leaf module (tasks.md "Leaf-module rule"): imports `$lib/auth` (`authFetch`) and, for
 * {@link relatedResources}'s describe-join (see below), `$lib/config` (the `config` store,
 * narrowed to `status: 'active'`) and `$lib/paraglide/runtime`'s `getLocale` — so this file,
 * together with `context.svelte.ts` (T019/T042), is the only part of `src/lib/item-detail/`
 * allowed to import `$lib`/`$app`; every sibling module (`types.ts`, `parse.ts`, `source.ts`,
 * `format.ts`) stays `$lib`-free so the live tier can import them directly.
 *
 * {@link describeResource}/{@link describeResources} do NOT parse their response: both resolve
 * the raw `DescribedResourceWire[]` array unchanged, so `./parse.ts`'s `parseDescribed`
 * (including its D-002 seconds→ms conversion) stays the single parse boundary for the item
 * itself. In particular, an empty `[]` result from {@link describeResource} is NOT treated as an
 * error here — contracts/backend-usage.md OP-1 documents "supplying no `uri` returns `[]` per
 * contract", and the caller (`context.svelte.ts`) is what interprets that as the `unavailable`
 * panel state (FR-015).
 *
 * {@link relatedResources} is DELIBERATELY different: it returns already-joined `RelatedItem[]`,
 * not a raw wire array — see its own docblock for why.
 *
 * Extended later in the story sequence, never replaced (tasks.md "Cross-story file notes"):
 * {@link downloadSourceFile}, a `GET /api/graphs/{graphId}/files/{fileName}` fetcher, lands here
 * in US2 (T032, OP-3).
 *
 * **Session behavior: every OP-1/OP-2 call below (`describeResource`, `describeResources`,
 * `relatedResources`, via `postForm`) uses `authFetch`'s default `{401}` expiry set.** A 403 is
 * returned to the caller as an authorization failure and never clears the session.
 *
 * **{@link downloadSourceFile} (OP-3) is a DELIBERATE, SCOPED EXCEPTION to the paragraph above —
 * see {@link FILE_SESSION_EXPIRY_STATUSES}'s docblock for the full rationale (decisions-log.md
 * 2026-07-19, T053, revisiting D-016 for this ONE endpoint only; FR-011/SC-003).** A permission-
 * guarded DOCUMENT can genuinely 403 as an authorization outcome about that one file — unlike
 * OP-1/OP-2's row-scoped describe/related surface — so `getBlob` narrows to `{401}` instead.
 */

import { authFetch } from '$lib/auth';
import { config } from '$lib/config';
import { getLocale } from '$lib/paraglide/runtime';

import { batchUris } from '../shell/api/batch';
import { parseRelated } from './parse';
import { RELATED_MAX_LIMIT, RELATED_PAGE_SIZE } from './related-window';
import type {
  DescribedResourceWire,
  RelatedItem,
  RelatedResourceWire
} from './types';

// Re-exported so this module's own docblock references (below) and any other call site that
// imports through `./api` rather than `./related-window` directly (this file's own former
// `RELATED_LIMIT` consumers, e.g. `context.svelte.ts`) keep resolving, while the constants
// themselves stay declared in `./related-window` (openspec change
// `related-items-filter-and-lazy-load`, Task 4/5): a LEAF module with zero `$lib`/`$app` imports,
// so the standalone live tier (`tests/live/item-detail.live.test.ts`) can eventually import them
// directly without pulling in `$lib/auth` through this file. `RELATED_LIMIT` (this module's own
// former name for the first-page size) is retired by this re-export, not replaced 1:1 — Task 5
// turns the limit into a caller-supplied {@link relatedResources} parameter instead of a fixed
// module constant, so there is no longer a single "the" limit this module enforces on its own.
export { RELATED_PAGE_SIZE, RELATED_MAX_LIMIT };

const RESOURCES_ENDPOINT = '/api/resources';
const RELATED_RESOURCES_ENDPOINT = '/api/related-resources';

/**
 * A non-2xx response from any of this module's fetchers (contracts/backend-usage.md OP-1).
 * `endpoint` and `status` are for logging/debugging only — this feature collapses every pipeline
 * failure to one generic `error {message, retry}` panel state (data-model.md §4), mirroring
 * `DashboardApiError`'s (`src/lib/dashboard/api.ts`) and `AdminApiError`'s
 * (`src/lib/admin/api.ts`) identical role in their own features.
 */
export class ItemDetailApiError extends Error {
  readonly endpoint: string;
  readonly status: number;

  constructor(endpoint: string, status: number) {
    super(`${endpoint} failed with status ${status}`);
    this.name = 'ItemDetailApiError';
    this.endpoint = endpoint;
    this.status = status;
  }
}

/**
 * Shared `application/x-www-form-urlencoded` POST-and-parse-JSON helper for this module. Uses
 * `authFetch`'s DEFAULT session behavior (see module docblock — no `sessionExpiryStatuses`
 * override, research.md D-016). A non-ok response throws {@link ItemDetailApiError}.
 */
async function postForm<T>(url: string, body: URLSearchParams): Promise<T> {
  const response = await authFetch(url, {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body
  });

  if (!response.ok) {
    throw new ItemDetailApiError(url, response.status);
  }

  return (await response.json()) as T;
}

/**
 * Builds OP-1's form body (contracts/backend-usage.md OP-1): one repeated `uri` field per entry
 * of `uris`, plus `scope=workspace:{workspaceId}` (×1) — shared by {@link describeResource}'s
 * single-URI call and {@link describeResources}'s batched one.
 */
function describeForm(
  uris: readonly string[],
  workspaceId: string
): URLSearchParams {
  const body = new URLSearchParams();
  for (const uri of uris) {
    body.append('uri', uri);
  }
  body.append('scope', `workspace:${workspaceId}`);
  return body;
}

/**
 * Describes the panel's OWN displayed item: one `POST /api/resources` carrying exactly one
 * `uri` plus `scope=workspace:{workspaceId}` (contracts/backend-usage.md OP-1 "the item
 * itself"). Returns the RAW wire array — UNPARSED. An empty `[]` result is a VALID outcome (the
 * URI is unresolvable, or resolves outside the caller's scope — indistinguishable on the wire,
 * wire quirk 11) and is never thrown as an error here; the caller maps `[]` to the `unavailable`
 * panel state (FR-015) and a non-empty result through `parseDescribed`.
 *
 * @param itemUri - the item's URI to describe (the seam's `itemUri`, or a drill-down/back
 *   target once US3 lands).
 * @param workspaceId - the workspace id sent as `scope=workspace:{workspaceId}`.
 * @throws {ItemDetailApiError} on a non-2xx transport response.
 */
export async function describeResource(
  itemUri: string,
  workspaceId: string
): Promise<DescribedResourceWire[]> {
  return postForm<DescribedResourceWire[]>(
    RESOURCES_ENDPOINT,
    describeForm([itemUri], workspaceId)
  );
}

/**
 * Describes a BATCH of items via `POST /api/resources`, form-encoded with one repeated `uri`
 * field per entry of `itemUris` plus `scope=workspace:{workspaceId}` (contracts/backend-usage.md
 * OP-1 "the related batch") — the form US3's related-item join uses to resolve each related
 * item's chip/date/snippet, which the `/api/related-resources` response itself does not carry
 * (research.md D-009). This task exposes the fetcher only — `relatedResources` (T041) is its
 * first caller. Returns the RAW wire array — UNPARSED, same as {@link describeResource}.
 *
 * **Split under the backend's undocumented 100-URI cap** (`DESCRIBE_URI_LIMIT`,
 * `../shell/api/batch` — read that module for the measurement): over 100 repeated `uri` values
 * this endpoint answers 400 outright, never a truncated 200. `relatedResources`, this module's
 * only caller today, stays AT MOST at the cap by construction: as of Task 5 (openspec change
 * `related-items-filter-and-lazy-load`) its caller-supplied `options.limit` is bounded by
 * {@link RELATED_MAX_LIMIT} (100), which coincides EXACTLY with `DESCRIBE_URI_LIMIT` (not merely
 * "well under" it, as when the limit was a fixed 25) — so the describe join for one page of
 * related items still never splits into more than one batch, by that coincidence, not by a
 * comfortable margin. This function is exported through the feature barrel taking an unbounded
 * caller-supplied list regardless, which is exactly the shape that DID fail in
 * `src/lib/dashboard/api.ts`'s sibling `describeResources`. Batches run concurrently and their
 * raw rows are concatenated in batch order; any batch failing rejects the whole call.
 *
 * An empty `itemUris` resolves `[]` WITHOUT issuing any request — matching OP-1's own contract
 * ("supplying no `uri` returns `[]`") defensively rather than relying on a network round-trip to
 * prove it (mirrors `src/lib/dashboard/api.ts`'s `describeResources`).
 *
 * @param itemUris - the URIs to describe (already deduplicated by the caller — this function
 *   performs no deduplication of its own).
 * @param workspaceId - the workspace id sent as `scope=workspace:{workspaceId}`.
 * @throws {ItemDetailApiError} if ANY batch's request responds non-2xx.
 */
export async function describeResources(
  itemUris: readonly string[],
  workspaceId: string
): Promise<DescribedResourceWire[]> {
  if (itemUris.length === 0) {
    return [];
  }

  const batches = await Promise.all(
    batchUris(itemUris).map((batch) =>
      postForm<DescribedResourceWire[]>(
        RESOURCES_ENDPOINT,
        describeForm(batch, workspaceId)
      )
    )
  );

  return batches.flat();
}

// ---------------------------------------------------------------------------------------
// OP-2 (contracts/backend-usage.md, research.md D-009/D-020): the related-items lookup, US3
// (T041). One `POST /api/related-resources` for the ordered related-URI list, joined against a
// second, batched `POST /api/resources` describe call for the chip/date/snippet the related
// response itself does not carry.
// ---------------------------------------------------------------------------------------

/**
 * Retired by Task 5 (openspec change `related-items-filter-and-lazy-load`): the fixed
 * `limit={25}` this feature used to request unconditionally is now a caller-supplied
 * {@link relatedResources} parameter, so there is no longer a single constant this module
 * enforces on its own — see {@link RELATED_PAGE_SIZE} (the re-exported former value of this
 * constant, unchanged at 25) and {@link RELATED_MAX_LIMIT} (the new ceiling a caller may grow
 * the window to), both declared in `./related-window` and re-exported above.
 */

/**
 * Builds OP-2's form body (contracts/backend-usage.md OP-2, research.md D-009/D-020):
 * `resource={itemUri}` (×1), `scope=workspace:{workspaceId}` (×1), `limit={limit}` (×1),
 * `sort=-modified` (×1, EXPLICIT — the endpoint's own default is `score` descending
 * (relevance), documented only in prose on the `sort` property, never as a JSON Schema
 * `default:`) and — T058, decisions-log.md D-IMPL-13, generalized by Task 5 (openspec change
 * `related-items-filter-and-lazy-load`) — one REPEATED `stag` field per entry of `itemTypeIds`: a
 * CALLER-SUPPLIED POSITIVE type allowlist that excludes non-item GRAPH ("map") results from the
 * response SERVER-SIDE. A graph row carries no `stag` at all (D-IMPL-13's live probe), so it can
 * never satisfy a positive filter and is excluded by construction — no `map`/`Graph` vocabulary
 * appears here (Constitution I). See contracts/backend-usage.md OP-2 "Scope note" and
 * decisions-log.md D-IMPL-13 for this filter's fuller consequences beyond graph exclusion.
 * Repeated `stag` is DISJUNCTIVE/OR,
 * live-measured 2026-08-11 (`stag=topic` → 11 rows, `stag=entity` → 6, both → 17, the union) —
 * the fact that makes sending a multi-type allowlist viable instead of a per-type fan-out (005
 * research.md D-001 had left this semantics question open). The backend SILENTLY IGNORES
 * unrecognized form field names (a probe with `nstag` returned 200 with an UNCHANGED result,
 * D-IMPL-13) — so the exact field name `stag` is load-bearing and cannot be verified by response
 * status alone.
 *
 * An EMPTY `itemTypeIds` appends NO `stag` field at all — never an empty-but-present one, which
 * would ask the backend to match nothing rather than leave the result unfiltered. A graph row
 * carries no `stag` of its own and therefore can never satisfy a POSITIVE filter — sending a
 * non-empty allowlist is how non-item graph results get excluded server-side; sending an EMPTY
 * allowlist would instead ask the backend to exclude everything, which is never what an
 * unfiltered/no-configuration request means. This keeps the helper PURE: `itemTypeIds` is an
 * ordinary parameter, never a `$lib/config` read of its own — as of Task 5, NEITHER this function
 * NOR {@link relatedResources} reads `$lib/config` to derive it; the caller (a later task's
 * window/filter state machine, using `related-window.ts`'s `stagFor`) resolves the selection and
 * hands the already-derived array straight in.
 *
 * Never includes `gr` / `or` / `boostResource` / `boostGr` / `boostOr` / `tag` / `ntag` /
 * `options` — this feature asks for one item's neighbours, nothing about boosting or free-text
 * tag filtering; `stag` is the one deliberate exception, added specifically to exclude non-item
 * graph results (see above).
 *
 * @param itemTypeIds - the caller-supplied `stag` selection — these ARE the backend `stag` ids
 *   (`src/lib/config/types.ts`'s `RawItemType.id` docblock). NOT necessarily "every configured
 *   item-type id" (this docblock's claim before Task 5): `related-window.ts`'s `stagFor` is what
 *   decides that — the selection's members when a filter is active, the full configured allowlist
 *   when unfiltered, or an empty array when no configuration is available — and this function
 *   sends exactly whatever array it is given, verbatim, without inspecting it further.
 * @param limit - the `limit` field's value, sent verbatim — the caller-chosen window size
 *   (`related-window.ts`'s `RELATED_PAGE_SIZE`/`nextLimit`, clamped to `RELATED_MAX_LIMIT`), no
 *   longer a fixed module constant.
 */
function relatedResourcesForm(
  itemUri: string,
  workspaceId: string,
  itemTypeIds: readonly string[],
  limit: number
): URLSearchParams {
  const body = new URLSearchParams();
  body.append('resource', itemUri);
  body.append('scope', `workspace:${workspaceId}`);
  body.append('limit', String(limit));
  body.append('sort', '-modified');
  for (const itemTypeId of itemTypeIds) {
    body.append('stag', itemTypeId);
  }
  return body;
}

/**
 * Resolves the CURRENT related-items list for `itemUri` (contracts/backend-usage.md OP-2;
 * research.md D-009, D-020) — called once per displayed item (the origin, and again on every
 * drill-down target, FR-012/FR-013), never on `back()` (data-model.md §4, D-014: back is served
 * from the per-session cache with zero requests).
 *
 * As of Task 5 (openspec change `related-items-filter-and-lazy-load`), the window size and the
 * type filter are both CALLER-SUPPLIED via `options` — this function derives NEITHER from
 * `$lib/config` any more (that used to be step 0's job below, deleted by this task). The caller
 * resolves `options.itemTypeIds` via `related-window.ts`'s `stagFor` — this function's own job is
 * NOT to call `stagFor` itself, only to send exactly the ids it is given — and chooses
 * `options.limit` via that same module's `RELATED_PAGE_SIZE`/`nextLimit`, clamped to
 * `RELATED_MAX_LIMIT`.
 *
 * Pipeline:
 * 1. One `POST /api/related-resources`, form-encoded per {@link relatedResourcesForm} — the
 *    server's `sort=-modified` order is preserved VERBATIM (research.md D-009): this function
 *    never re-sorts, and the describe batch's own response order (step 3) is never used as the
 *    ordering key either. Carries `options.itemTypeIds` as the `stag` allowlist verbatim, which
 *    excludes non-item (graph) results SERVER-SIDE when non-empty (D-IMPL-13) — omitted entirely
 *    (never an empty-but-present field) when `options.itemTypeIds` is empty. See
 *    {@link relatedResourcesForm}'s own docblock, contracts/backend-usage.md OP-2 "Scope note",
 *    and decisions-log.md D-IMPL-13 for this filter's fuller consequences beyond graph exclusion.
 * 2. `truncated` is `true` iff the response length equals the PASSED `options.limit` (D-020) —
 *    computed from the RAW (already server-filtered) response length against the caller's own
 *    requested limit, never a module constant; the `stag` allowlist never triggers its own
 *    client-side re-derivation.
 * 3. One batched {@link describeResources} call (OP-1) over every returned `resource` URI (wire
 *    quirk 6 — `resource`, NOT `relatedResource`, is the related result's own URI) — the SEPARATE
 *    describe call that resolves each related item's chip/date/snippet, which
 *    `RelatedResourceWire` itself does not carry (research.md D-009).
 * 4. `./parse.ts`'s `parseRelated` joins the two into `RelatedItem[]`, using the ACTIVE
 *    `$lib/config` snapshot's `roles.lifecycle`/`roles.summary` property ids and
 *    `$lib/paraglide/runtime`'s `getLocale()`. This config read is the ONE that survives Task 5
 *    (the OTHER one, which used to derive the `stag` allowlist for step 1, is gone — see above) —
 *    read fresh, ONCE, BEFORE either network call (Task 6 review fix: an earlier revision of this
 *    function read it here instead, right before this, its one USE — correct in isolation, but it
 *    widened the window in which a config refresh racing this call could yield a role-id snapshot
 *    that never matched what was active when the request was issued, since the read then landed
 *    AFTER both awaits rather than before them; hoisted back to narrow that window to zero, the
 *    same posture `context.svelte.ts`'s own `#parseAndCache` takes for its own describe call).
 *    Falls back to `null` role ids (no chip/snippet, but still a resolved name/date) when
 *    `$lib/config` is not currently `active` — defensive, unreachable in practice since the
 *    ancestor 004 config gate guarantees an active snapshot by the time this panel can ever
 *    mount, mirrors `#parseAndCache`'s identical fallback.
 *
 * This is DELIBERATELY where the wire-to-domain parse happens for the related pipeline, unlike
 * {@link describeResource}/{@link describeResources} (which return the raw, unparsed wire array
 * and leave parsing to `context.svelte.ts`): `ItemDetailContext` (`./context.svelte`) calls this
 * with `(itemUri, workspaceId, options)` and receives already-joined `RelatedItem[]` back, so it
 * only classifies the result into its `RelatedItemsState` (`empty` vs `ready`), never re-derives
 * the join's role-id parameter itself.
 *
 * Uses `authFetch`'s DEFAULT session behavior throughout, on both requests (see module docblock,
 * research.md D-016).
 *
 * @param itemUri - the currently-displayed item's URI, sent as `resource`.
 * @param workspaceId - the workspace id sent as `scope=workspace:{workspaceId}` on BOTH the
 *   related-resources call and the describe-join batch.
 * @param options.limit - the `limit` field's value, sent verbatim (see
 *   {@link relatedResourcesForm}).
 * @param options.itemTypeIds - the `stag` allowlist, sent verbatim (see
 *   {@link relatedResourcesForm} and `related-window.ts`'s `stagFor`).
 * @throws {ItemDetailApiError} on a non-2xx transport response from either request.
 */
export async function relatedResources(
  itemUri: string,
  workspaceId: string,
  options: { limit: number; itemTypeIds: readonly string[] }
): Promise<{ items: RelatedItem[]; truncated: boolean }> {
  const { limit, itemTypeIds } = options;

  // The ONE `$lib/config` read left in this function (Task 5 deleted the other one, which used to
  // derive the `stag` allowlist above — the caller supplies it now via `options.itemTypeIds`) —
  // read fresh here, ONCE, BEFORE either network call below (Task 6 review fix), so a config
  // refresh racing this call can never yield a role-id snapshot that does not match what was
  // active when the request was issued. See this function's own docblock, step 4, for the fuller
  // rationale.
  const configSnapshot = config.state;
  const resolved =
    configSnapshot.status === 'active' ? configSnapshot.resolved : null;

  const related = await postForm<RelatedResourceWire[]>(
    RELATED_RESOURCES_ENDPOINT,
    relatedResourcesForm(itemUri, workspaceId, itemTypeIds, limit)
  );

  const truncated = related.length === limit;

  const describes = await describeResources(
    related.map((entry) => entry.resource),
    workspaceId
  );

  const items = parseRelated(related, describes, {
    activeLocale: getLocale(),
    lifecyclePropertyId: resolved?.roles.lifecycle?.id ?? null,
    summaryPropertyId: resolved?.roles.summary?.id ?? null
  });

  return { items, truncated };
}

// ---------------------------------------------------------------------------------------
// OP-3 (contracts/backend-usage.md, research.md D-008): the note source-document download,
// US2 (T032). GET-only — never HEAD; the app issues zero file requests until a note's source
// link is activated.
// ---------------------------------------------------------------------------------------

/**
 * Explicitly pins `authFetch`'s `sessionExpiryStatuses` to `{401}` for
 * {@link getBlob}/{@link downloadSourceFile}, matching the global default.
 *
 * OP-3 is different in kind, not degree: it names one SPECIFIC document by `{graphId, fileName}`
 * and the backend enforces per-document access server-side
 * (contracts/item-detail-panel.md:185-187 "Access is enforced server-side; the frontend reflects
 * the outcome, it never decides it" — the third, previously-unhandled cause of `noSource`
 * alongside "missing metadata" and "pattern-guard failure"). A 403 here is therefore a genuine,
 * per-document authorization outcome, not session expiry — mirrors `src/lib/library/api.ts`'s
 * `fetchBlob`/`fetchSourceFileBlob` (the SAME `/api/graphs/{graphId}/files/{fileName}` endpoint
 * family) and `src/lib/admin/api.ts`, both of which narrow for the identical reason.
 *
 * A 403 reaches `getBlob` as a normal response so `NoteRow` can state the authorization failure.
 * A real 401 remains a genuine session expiry and redirects.
 */
const FILE_SESSION_EXPIRY_STATUSES = new Set([401]);

/**
 * Shared GET-blob helper for {@link downloadSourceFile} (contracts/backend-usage.md OP-3).
 * Explicitly sets `authFetch`'s `sessionExpiryStatuses` to `{401}` via
 * {@link FILE_SESSION_EXPIRY_STATUSES}. A non-ok response throws {@link ItemDetailApiError},
 * including a 403 (a normal
 * response this function inspects, not an intercepted redirect).
 */
async function getBlob(url: string): Promise<Blob> {
  const response = await authFetch(
    url,
    {},
    { sessionExpiryStatuses: FILE_SESSION_EXPIRY_STATUSES }
  );

  if (!response.ok) {
    throw new ItemDetailApiError(url, response.status);
  }

  return await response.blob();
}

/**
 * Fetches a node note's source document and downloads it to the user's device
 * (contracts/backend-usage.md OP-3, `GET /api/graphs/{graphId}/files/{fileName}`; research.md
 * D-008). `graphId`/`fileName` are the pair `./source.ts`'s `parseSourceUrl` already extracted
 * from the note's `srcDocument.url` (an ABSOLUTE URL naming the responding backend host, wire
 * quirk 5) — this function rebuilds the SAME-ORIGIN RELATIVE path exactly the way `source.ts`
 * does: plain template-literal interpolation of the already-captured, already-percent-encoded
 * segments. It deliberately does NOT re-`encodeURIComponent` them — they were captured out of an
 * already-valid absolute URL, so re-encoding would double-encode any `%XX` escape already present
 * and corrupt the path. The wire host itself is never consulted here — only the relative path is
 * ever requested, so the bearer token is sent and the dev/preview `/api` proxy is respected
 * (research.md D-008).
 *
 * Called ONLY on activation of a note's source link (`NoteRow`, T033) — per D-008 this feature
 * issues ZERO file requests otherwise, and never issues a `HEAD` pre-probe: the disabled-link
 * state (FR-011) is decided entirely from an absent or non-matching `srcDocument`, with no
 * request at all. Uses `authFetch` via {@link getBlob}, narrowed to `{401}`-only session-expiry
 * handling (see {@link FILE_SESSION_EXPIRY_STATUSES} — T053, a scoped revisit of research.md
 * D-016): a 403 here surfaces as a normal {@link ItemDetailApiError} rather than an intercepted
 * session-expiry redirect.
 *
 * On success, downloads the fetched `Blob` via a short-lived `URL.createObjectURL` and a
 * synthetic, invisible `<a download>` click, then revokes the object URL on the next tick
 * (`setTimeout(…, 0)` — an immediate, synchronous revoke can race the browser actually starting
 * the download). This sidesteps the popup-blocker constraint an async `window.open` would hit:
 * `src/lib/library/api.ts`'s `openInNewTab` documents that constraint at length and works around
 * it by requiring an ALREADY-open tab handle from a synchronous caller; a `download`-attributed
 * anchor click never opens a new browsing context, so no such choreography is needed here.
 *
 * @param graphId - the graph id segment of the same-origin file path.
 * @param fileName - the file name segment of the same-origin file path; also used as the
 *   downloaded file's suggested name.
 * @throws {ItemDetailApiError} on a non-2xx transport response (e.g. the documented `404` "the
 *   file does not exist") — the caller surfaces this truthfully rather than silently doing
 *   nothing (Constitution II).
 */
export async function downloadSourceFile(
  graphId: string,
  fileName: string
): Promise<void> {
  const path = `/api/graphs/${graphId}/files/${fileName}`;
  const blob = await getBlob(path);

  const objectUrl = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = objectUrl;
  anchor.download = fileName;
  document.body.appendChild(anchor);
  anchor.click();
  anchor.remove();
  setTimeout(() => URL.revokeObjectURL(objectUrl), 0);
}
