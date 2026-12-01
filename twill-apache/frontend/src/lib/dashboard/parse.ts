/**
 * Wire-to-internal parsers for the knowledge-base dashboard (feature 005): turn the three
 * backend response shapes `./types` declares (`FulltextResource`, `DescribedResource`,
 * `DirectPath` — data-model.md §1) into the plain, presentation-ready shapes the rest of the
 * feature builds on. Wire-quirk source: contracts/backend-usage.md "Wire quirks" — quirk 1
 * ("property values are statuses", `foldStatuses`), quirk 2 ("labels are RDF literals",
 * `resolveName`'s locale-preference chain), quirk 3 ("`tags` is a union",
 * `extractSemanticTags`), quirk 4 (`parseTimestamp` — that doc still says "integer milliseconds";
 * the wire actually sends integer SECONDS, per specs/006-item-detail-sidebar/research.md D-002).
 * Name-chain and inherent-timestamp behavior additionally: research.md D-011, D-016.
 * `parseTimestamp` itself is now a thin wrapper (009-document-library-folders T066, "converge"
 * phase) over the shared `normalizeEpochToMs` seam (`../shell/api/timestamp`,
 * `docs/agents/timestamps.md`) — see its own TSDoc for the boundary conversion this module
 * applies.
 *
 * LEAF MODULE — zero `$lib`/`$app` imports (tasks.md "Leaf-module rule"): relative imports
 * only (`./types`, plus `../shell/api/timestamp` — itself a zero-`$lib`/`$app` leaf,
 * `docs/agents/timestamps.md`), so this module stays importable from the standalone
 * `tests/live/vitest.config.ts` (no SvelteKit runtime, no `$lib`/`$app` resolution) — mirroring
 * `src/lib/config/parse.ts` / `src/lib/shell/api/parse.ts` / `src/lib/admin/parse.ts`. The
 * active locale is always a plain parameter, never read from Paraglide here (mirrors
 * `src/lib/config/text.ts`'s `resolveText(text, activeLocale, defaultLocale)`).
 *
 * `parseDescribed`'s return is deliberately NOT `DashboardItem` (data-model.md §3.1): it omits
 * `itemTypeIds`, the discovery-provenance field a single `DescribedResource` cannot supply on
 * its own — assembling the final item from this result plus `parseFulltextHit`'s provenance
 * across the (possibly several) discovery calls that surfaced it is later orchestration
 * (`query.ts`, US1), not this leaf. `semanticTags` is a cross-check field only (research.md
 * D-001, contracts/backend-usage.md wire quirk 3): callers MUST NOT use it to populate
 * `DashboardItem.itemTypeIds` — discovery provenance is the sole authoritative source.
 */

import { normalizeEpochToMs } from '../shell/api/timestamp';
import type {
  DescribedResource,
  DirectPath,
  FulltextResource,
  Status,
  Tag,
  TripleText
} from './types';

// ---------------------------------------------------------------------------------------
// parseDescribed
// ---------------------------------------------------------------------------------------

/**
 * One entry of `DescribedResource.tags` — the wire's `ScopedTag` aggregation envelope, which
 * `./types` deliberately keeps un-exported (it is only ever consumed embedded in
 * `DescribedResource`). Derived structurally via indexed access rather than depending on a
 * separately-exported name, mirroring `parse.test.ts`'s own `TagsEntry` fixture-helper type.
 */
type ScopedTagEntry = DescribedResource['tags'][number];

/**
 * `parseDescribed`'s result: every `DashboardItem` field (data-model.md §3.1) EXCEPT
 * `itemTypeIds`, plus `semanticTags` — a cross-check field `DashboardItem` itself never
 * carries. See the module docblock for why `itemTypeIds` is out of scope for this leaf, and
 * why `semanticTags` must never be used to reconstruct it.
 */
export interface ParsedDescribedResource {
  /** `DescribedResource.id`, verbatim — stable identity and dedupe/sort key. */
  uri: string;
  /** Display name, chosen by the locale-preference chain (research.md D-011). */
  name: string;
  /** `statuses[]` folded to `group -> value`, one entry per property with a value (§1.2/§3.1). */
  values: ReadonlyMap<string, string>;
  /** `DescribedResource.createdAt` (ms), or `null` when missing/unparseable (D-016). */
  createdAt: number | null;
  /** `DescribedResource.lastModified` (ms), or `null` when missing/unparseable (D-016). */
  lastModified: number | null;
  /**
   * `.name` of every OBJECT-shaped tag, in wire order, with plain-string tags dropped
   * (contracts/backend-usage.md wire quirk 3). Cross-check only (research.md D-001) — callers
   * MUST NOT use this to populate `DashboardItem.itemTypeIds`; discovery provenance
   * (`parseFulltextHit`) is the sole authoritative source.
   */
  semanticTags: readonly string[];
}

/**
 * Parses one `POST /api/resources` describe result into a {@link ParsedDescribedResource}
 * (data-model.md §1.2/§3.1). `activeLocale` is a plain parameter, never read from Paraglide
 * here (see module docblock). `resource` is trusted to already match the `DescribedResource`
 * shape — this leaf's caller (a future `api.ts`) owns wire-shape validation — with one
 * deliberate exception: `createdAt`/`lastModified` are still guarded defensively despite their
 * static `number` type, because a real response can diverge from it (data-model.md §1.2,
 * D-016). Never throws.
 */
export function parseDescribed(
  resource: DescribedResource,
  activeLocale: string
): ParsedDescribedResource {
  return {
    uri: resource.id,
    name: resolveName(resource.id, resource.labels, activeLocale),
    values: foldStatuses(resource.statuses),
    createdAt: parseTimestamp(resource.createdAt),
    lastModified: parseTimestamp(resource.lastModified),
    semanticTags: extractSemanticTags(resource.tags)
  };
}

/**
 * The item-name locale-preference chain (research.md D-011, data-model.md §3.1): the label
 * matching `activeLocale`, else the `lang: null` label, else the first label, verbatim
 * (knowledge-base content is never machine-translated) — else, when `labels` is empty, the
 * last non-empty `/`-segment of `uri` as a truthful identifier of last resort (never an
 * invented name).
 */
function resolveName(
  uri: string,
  labels: readonly TripleText[],
  activeLocale: string
): string {
  if (labels.length === 0) {
    return lastPathSegment(uri);
  }

  const activeMatch = labels.find((label) => label.lang === activeLocale);
  if (activeMatch) {
    return activeMatch.value;
  }

  const neutralMatch = labels.find((label) => label.lang === null);
  if (neutralMatch) {
    return neutralMatch.value;
  }

  return labels[0].value;
}

/** The last non-empty `/`-separated segment of `uri`, falling back to `uri` itself if none. */
function lastPathSegment(uri: string): string {
  const segments = uri.split('/').filter((segment) => segment.length > 0);
  return segments[segments.length - 1] ?? uri;
}

/**
 * Folds `statuses[]` (`Status[]`, data-model.md §1.2) to a `group -> value` map. The backend
 * already reduces repeats to the latest `timestamp` per `group` before this shape reaches the
 * frontend (`./types` `Status` TSDoc) — this is passthrough, not re-derivation: on the
 * defensive case of a group still repeating, the entry later in wire order wins (natural
 * `Map.set` overwrite order), rather than re-comparing timestamps ourselves.
 */
function foldStatuses(
  statuses: readonly Status[]
): ReadonlyMap<string, string> {
  const values = new Map<string, string>();
  for (const status of statuses) {
    values.set(status.group, status.value);
  }
  return values;
}

/**
 * Defensively parses a wire timestamp (`DescribedResource.createdAt`/`.lastModified`) into
 * `number | null` milliseconds. THIN WRAPPER (009-document-library-folders T066, "converge"
 * phase) over the shared `normalizeEpochToMs` seam (`../shell/api/timestamp`,
 * `docs/agents/timestamps.md`) — kept as a named function, rather than inlining the import at
 * each `parseDescribed` call site, to preserve this name and minimize churn. The wire sends
 * integer SECONDS, converted to ms here — NOT "integer milliseconds" as
 * contracts/backend-usage.md wire quirk 4 previously (incorrectly) documented; corrected by
 * specs/006-item-detail-sidebar/research.md D-002, which also traces the defect this function
 * shipped with: passing the value through unconverted made every live dashboard date render as
 * "Jan 21, 1970". Conversion happens EXACTLY ONCE, at this boundary — everything downstream of
 * `parseDescribed` sees ms only, never seconds.
 *
 * The seconds-vs-milliseconds failsafe (a value at/above the year-2200 ceiling is assumed
 * already-ms rather than multiplied again) is now `normalizeEpochToMs`'s own behavior, not a
 * local guard — see its TSDoc for the full rule, including its ADDITIONAL acceptance of
 * all-digit and ISO-8601 STRING values (a superset this function's original standalone
 * `typeof value !== 'number'` guard never allowed). Numeric behavior, including the ceiling
 * itself, is unchanged by this delegation.
 */
function parseTimestamp(value: unknown): number | null {
  return normalizeEpochToMs(value);
}

/**
 * Extracts the `.name` of every OBJECT-shaped tag from `DescribedResource.tags`
 * (contracts/backend-usage.md wire quirk 3), preserving wire order and dropping plain-string
 * tags (simple user tags, never item types). Never throws — `Tag`'s three shapes (plain
 * `string`, `{name,uri}`, `{type:'semantic',name}`) are all tolerated by construction.
 */
function extractSemanticTags(
  tags: readonly ScopedTagEntry[]
): readonly string[] {
  const names: string[] = [];
  for (const entry of tags) {
    const name = semanticTagName(entry.tag);
    if (name !== null) {
      names.push(name);
    }
  }
  return names;
}

/** `tag.name` for either object-shaped `Tag` variant, or `null` for the plain-string variant. */
function semanticTagName(tag: Tag): string | null {
  return typeof tag === 'string' ? null : tag.name;
}

// ---------------------------------------------------------------------------------------
// parseFulltextHit
// ---------------------------------------------------------------------------------------

/**
 * `parseFulltextHit`'s result: the item's URI paired with the item-type id the caller supplied
 * (research.md D-001) — never derived from the hit's own content.
 */
export interface ParsedFulltextHit {
  uri: string;
  itemTypeId: string;
}

/**
 * Parses one `GET /api/resources/fulltext` discovery hit (data-model.md §1.1) into a
 * {@link ParsedFulltextHit}. `itemTypeId` is CALLER-supplied — the `stag` of the per-item-type
 * query that produced `hit` (research.md D-001) — because a discovery hit cannot name its own
 * item type; `hit.labels`/`hit.scopes` are ignored (the batched describe response is the
 * single display source, research.md D-001). Never throws.
 */
export function parseFulltextHit(
  hit: FulltextResource,
  itemTypeId: string
): ParsedFulltextHit {
  return { uri: hit.resource, itemTypeId };
}

// ---------------------------------------------------------------------------------------
// parseDirectPaths
// ---------------------------------------------------------------------------------------

/** `parseDirectPaths`'s per-edge result: an endpoint pair, direction-agnostic (research.md D-005). */
export interface ParsedDirectPath {
  source: string;
  target: string;
}

/**
 * Parses a whole `POST /api/direct-paths` response (data-model.md §1.3) into
 * {@link ParsedDirectPath} pairs, dropping `edgeUri`/`edgeLabel` (no typed-relationship
 * semantics in v1, contracts/backend-usage.md OP-3). Unlike `parseDescribed`/`parseFulltextHit`
 * (per-item), this processes the whole response array at once, matching the task text's plural
 * "yields {source,target} pairs". Never throws; an empty input yields an empty array.
 */
export function parseDirectPaths(
  paths: readonly DirectPath[]
): ParsedDirectPath[] {
  return paths.map((path) => ({ source: path.source, target: path.target }));
}
