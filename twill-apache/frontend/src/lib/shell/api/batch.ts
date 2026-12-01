/**
 * Shared request-collection batching boundary — the ONE seam that keeps a caller-assembled URI
 * list under the backend's UNDOCUMENTED per-request collection cap, wherever in the app that
 * list is sent.
 *
 * ## The constraint (measured, not documented)
 *
 * `POST /api/resources` (the batched describe) rejects a request whose repeated `uri` collection
 * holds more than 100 entries. Measured against the real staging backend on 2026-08-25 (account
 * `LIVE_TEST_EMAIL`, workspace `A8Ex9`/TestClinicCompliance):
 *
 * ```
 * n=100  status=200  returned=100
 * n=101  status=400  {"code":"InvalidArgument",
 *                     "message":"INVALID_ARGUMENT: Collection has greater size than max size: 100."}
 * ```
 *
 * Three properties of that measurement drive everything below:
 *
 * 1. **It is a hard 400, never a silent truncation.** An over-cap describe returns NO data at
 *    all, so the caller does not degrade to a partial view — it fails outright. In the dashboard
 *    that collapses the whole view load to the generic `error { retry }` state
 *    (005 data-model.md §4): a workspace with more than 100 items in its active view simply
 *    cannot open until the request is split.
 * 2. **The check is on request SIZE, before resolution.** 100 URIs that resolve to nothing still
 *    answer 200 (with stub rows); 101 synthetic URIs still answer 400. So the cap depends on
 *    nothing about the data, and the fix cannot be "ask for fewer real items".
 * 3. **It is specific to `/api/resources`.** The same probe run against `POST /api/direct-paths`
 *    (500 repeated `resource` values) and `POST /api/related-resources` (150) answered 200 — so
 *    this module deliberately does NOT batch those call sites, and no blanket "cap every
 *    collection" rule is invented here from one endpoint's behavior.
 *
 * The cap appears nowhere in `twill-test/contracts/openapi.yaml` — neither as a `maxItems` on the `uri`
 * array nor in prose — which is exactly why the constant lives in ONE place with the evidence
 * attached, and why `tests/live/dashboard.live.test.ts` pins it against the real backend: if the
 * backend ever raises or drops the cap, that live pin is what tells us, and nothing else would.
 *
 * ## Consumers
 *
 * Both `describeResources` implementations — `src/lib/dashboard/api.ts` (the union of view-item
 * and related-structure URIs, unbounded: `QUERY_LIMIT` is 500 PER ITEM TYPE) and
 * `src/lib/item-detail/api.ts` (today bounded by `RELATED_MAX_LIMIT`, which coincides EXACTLY
 * with {@link DESCRIBE_URI_LIMIT} — see that module's own docblock — but exported through the
 * feature barrel as an unbounded "describe a BATCH" API). Two sibling implementations of one
 * wire call, one shared limit — so they cannot diverge again.
 *
 * LEAF MODULE (mirrors `./id.ts` / `./timestamp.ts`): zero `$lib`/`$app` imports, so it stays
 * importable from the standalone `tests/live/vitest.config.ts`, which has no SvelteKit runtime
 * and cannot resolve `$lib`/`$app`. Do not import anything here, even type-only, from modules
 * that transitively reach `$lib`/`$app` (e.g. `./index`).
 */

/**
 * The maximum number of `uri` entries one `POST /api/resources` request may carry (see this
 * module's docblock for the measurement). A request at EXACTLY this size is accepted — the
 * backend rejects at 101 — so this is an inclusive bound, not an exclusive one.
 *
 * A fixed TRANSPORT bound, not a domain or config value: never read from customization.json,
 * never surfaced to a user, and never tuned per workspace (mirrors `EDGE_LIMIT` /`QUERY_LIMIT`
 * in `src/lib/dashboard/`). Lowering it is always safe; raising it above 100 requires a fresh
 * live measurement, not an assumption.
 */
export const DESCRIBE_URI_LIMIT = 100;

/**
 * Splits `uris` into consecutive batches of at most `size` entries — the caller then issues one
 * request per batch and concatenates the results.
 *
 * Total and order-preserving: `batchUris(x).flat()` always equals `[...x]`, so nothing is
 * dropped, duplicated or reordered, and an empty input yields NO batches at all (zero requests —
 * never one empty request, which every describe call site short-circuits anyway). Each batch is
 * a fresh array; the input is never mutated or aliased.
 *
 * Deduplication is deliberately NOT performed here — both call sites document their `uris`
 * argument as already-deduplicated by the caller (the dashboard's `uniqueUris` union), and
 * silently collapsing duplicates at the transport seam would change the result length a caller
 * may be counting on.
 *
 * @param uris - the caller-assembled list, in the order it should be sent.
 * @param size - maximum entries per batch; defaults to {@link DESCRIBE_URI_LIMIT}. Values below
 *   1 are clamped to 1, so a caller mistake can never produce an infinite loop of empty batches.
 */
export function batchUris(
  uris: readonly string[],
  size: number = DESCRIBE_URI_LIMIT
): string[][] {
  const batchSize = Math.max(1, Math.floor(size));
  const batches: string[][] = [];

  for (let start = 0; start < uris.length; start += batchSize) {
    batches.push(uris.slice(start, start + batchSize));
  }

  return batches;
}
