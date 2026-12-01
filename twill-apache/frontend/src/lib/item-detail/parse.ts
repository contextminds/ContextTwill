/**
 * Wire-to-internal parser for the item detail sidebar (feature 006): turns one
 * `POST /api/resources` describe result (`DescribedResourceWire`, data-model.md §1.1) into a
 * presentation-ready {@link Item} (data-model.md §2), and (T040, US3) joins a
 * `POST /api/related-resources` result list against a SEPARATE, independently-fetched describe
 * batch into `RelatedItem[]` (data-model.md §1.2/§2). Wire-quirk source:
 * contracts/backend-usage.md "Wire quirks" — quirk 1 (timestamps are integer SECONDS, not
 * milliseconds; converted once here, research.md D-002 — the conversion itself now delegates to
 * the shared `normalizeEpochToMs` seam, see {@link secondsToMs}), quirk 2 (every property value is
 * a STRING), quirk 4 (`note.value.metadata[]` entries are JSON objects serialized into strings,
 * research.md D-001), quirk 5 (`srcDocument.url` is absolute and names the responding backend
 * host — guarded and rebuilt same-origin by `./source`, research.md D-008), quirk 6
 * (`RelatedResourceWire`'s `resource`/`relatedResource` fields are inverted from the intuitive
 * reading — `resource` is the RESULT's own URI and the describe-join key; `relatedResource` is
 * the submitted input echoed back and is never read here — research.md D-009), quirk 7
 * (`statuses` is already reduced to the latest value per group), quirk 8 (`tags` is a union; the
 * origin item's `itemTypeId` resolution reads it — decisions-log.md D-IMPL-1), quirk 9
 * (`TripleText.lang` is omitted live on every endpoint — research.md D-017, inherited from 005's
 * D-011, still an open, unresolved escalation this feature does not absorb).
 *
 * LEAF MODULE — imports ONLY `./source`, `./types`, and (009-document-library-folders T066,
 * "converge" phase) `../shell/api/timestamp` — all zero `$lib`/`$app` — so this module stays
 * importable from the standalone `tests/live/vitest.config.ts` (no SvelteKit runtime, no
 * `$lib`/`$app` resolution), mirroring `src/lib/dashboard/parse.ts` (AGENTS.md "Leaf-module
 * rule"). A SEPARATE leaf from `src/lib/dashboard/parse.ts` despite near-identical shapes (name
 * chain, status folding, and now the shared timestamp seam, `docs/agents/timestamps.md`) — this
 * file defines its own helpers rather than importing 005's. `activeLocale`, `knownItemTypeIds`,
 * and `parseRelated`'s `lifecyclePropertyId`/`summaryPropertyId` are all plain parameters, never
 * read from Paraglide/`$lib/config` here (mirrors `src/lib/dashboard/parse.ts`'s `activeLocale`
 * injection; the config-id injections follow decisions-log.md D-IMPL-1's pattern — supplied by
 * the store from `cfg` at the call site so this leaf stays config-blind, Constitution I).
 *
 * `parseRelated` (T040, US3) joins `related` against `describes` — a SEPARATE describe batch
 * fetched over the related URIs, never the origin item's own describe result (data-model.md
 * §1.2, research.md D-009: `RelatedResourceWire` carries no `statuses`/`createdAt`/
 * `lastModified` of its own, which is the entire reason that second batch exists).
 */

import { normalizeEpochToMs } from '../shell/api/timestamp';
import { parseSourceUrl } from './source';
import type {
  DescribedResourceWire,
  Item,
  ItemNote,
  NoteMetadataEntry,
  RelatedItem,
  RelatedResourceWire,
  ScopedNoteWire,
  ScopedTagWire,
  SourceDocument,
  StatusWire,
  Tag,
  TripleTextWire,
  ValueProvenance
} from './types';

// ---------------------------------------------------------------------------------------
// parseDescribed
// ---------------------------------------------------------------------------------------

/**
 * Parses one `POST /api/resources` describe result into an {@link Item} (data-model.md §1–2,
 * contracts/backend-usage.md OP-1). THE single seconds→ms parse boundary for this feature
 * (research.md D-002): `createdAt`, `lastModified`, and every note's `date` are converted here,
 * once — nothing downstream of this function ever sees a wire-seconds value.
 *
 * - `name` — the locale-preference chain (research.md D-011-of-005): the label matching
 *   `activeLocale`, else the label carrying `lang: null` or omitting `lang` entirely (D-017),
 *   else the first label verbatim, else — when `labels` is empty — the URI's last non-empty path
 *   segment, a truthful identifier of last resort, never an invented name.
 * - `itemTypeId` — decisions-log.md D-IMPL-1 (corrected by T055): the first OBJECT-shaped
 *   `tags[].tag` (wire quirk 8) whose `name` is one of the caller-supplied `knownItemTypeIds`,
 *   else the RAW `name` of the first object-shaped tag, preserved verbatim (never discarded) —
 *   `null` only when no object-shaped tag exists at all. The configured fallback presentation
 *   (FR-016) applies at render regardless of which branch resolves. A plain-string tag is never a
 *   type.
 * - `summary` — always `null` here: data-model.md §3 classifies it as a DERIVED value (the
 *   `roles.summary` property's value), read out of `values` by a config-aware caller — this
 *   config-blind leaf has no configured id to look it up by.
 * - `values` — `statuses[]` folded to `group -> value`; the backend has already reduced repeats
 *   to the latest per group (wire quirk 7), so this is passthrough, not re-derivation.
 * - `valueProvenance` — the same `statuses[]`, folded to `group -> ValueProvenance` for the
 *   subset carrying parseable date-provenance metadata (`../bm-docs/contracts/entity-dates.md`
 *   §5.2). Expected EMPTY today: §5.1 records that the backend does not emit status metadata
 *   yet. Tolerant end to end — an absent, non-array, non-JSON, or unrecognized entry contributes
 *   nothing and never fails the status or the record.
 * - `notes[].source` — resolved from the first `note.value.metadata[]` entry that is
 *   JSON-parseable to `{srcDocument: {name, url, ...}}` (wire quirk 4, research.md D-001); its
 *   `url` is then validated and rebuilt same-origin by `./source`'s `parseSourceUrl` (wire quirk
 *   5, research.md D-008). Absent metadata, non-JSON, JSON lacking `srcDocument`, or a `url`
 *   failing the guard all resolve to `source: null` — the disabled-link path (FR-011), never a
 *   thrown error.
 *
 * `activeLocale` and `knownItemTypeIds` are plain parameters (see module docblock). Never throws:
 * every wire field is guarded defensively even where the static wire type promises otherwise,
 * because a real response can diverge from it (data-model.md §2 "every field is total").
 *
 * @param resource - one `DescribedResourceWire` from the describe batch.
 * @param activeLocale - the interface's active locale, for the name chain's locale match.
 * @param knownItemTypeIds - the workspace's configured item-type ids (decisions-log.md D-IMPL-1),
 *   injected by the caller so this leaf never hardcodes or discovers a type vocabulary.
 */
export function parseDescribed(
  resource: DescribedResourceWire,
  activeLocale: string,
  knownItemTypeIds: readonly string[]
): Item {
  return {
    uri: resource.id,
    name: resolveName(resource.id, resource.labels, activeLocale),
    itemTypeId: resolveItemTypeId(resource.tags, knownItemTypeIds),
    summary: null,
    createdAt: secondsToMs(resource.createdAt),
    lastModified: secondsToMs(resource.lastModified),
    values: foldStatuses(resource.statuses),
    valueProvenance: foldStatusProvenance(resource.statuses),
    notes: resource.notes.map(parseNote)
  };
}

/**
 * The item-name locale-preference chain (research.md D-011-of-005, data-model.md §2): the label
 * matching `activeLocale`, else the label carrying `lang: null` OR omitting `lang` entirely (the
 * two are equivalent here — research.md D-017: the live backend omits the key on every endpoint),
 * else the first label, verbatim (knowledge-base content is never machine-translated) — else,
 * when `labels` is empty, the last non-empty `/`-segment of `uri` as a truthful identifier of
 * last resort (never an invented name).
 */
function resolveName(
  uri: string,
  labels: readonly TripleTextWire[],
  activeLocale: string
): string {
  if (labels.length === 0) {
    return lastPathSegment(uri);
  }

  const activeMatch = labels.find((label) => label.lang === activeLocale);
  if (activeMatch) {
    return activeMatch.value;
  }

  const neutralMatch = labels.find(
    (label) => label.lang === null || label.lang === undefined
  );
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
 * Folds `statuses[]` (`StatusWire[]`, data-model.md §1.1) to a `group -> value` map. The backend
 * already reduces repeats to the latest `timestamp` per `group` before this shape reaches the
 * frontend (wire quirk 7) — this is passthrough, not re-derivation: on the defensive case of a
 * group still repeating, the entry later in wire order wins (natural `Map.set` overwrite order),
 * rather than re-comparing timestamps ourselves. Every value stays the raw wire STRING (wire
 * quirk 2) — the configured datatype is applied only at render time (`format.ts`).
 */
function foldStatuses(statuses: readonly StatusWire[]): Map<string, string> {
  const values = new Map<string, string>();
  for (const status of statuses) {
    values.set(status.group, status.value);
  }
  return values;
}

/**
 * Folds `statuses[]` to `group -> ` {@link ValueProvenance} for the subset that carries parseable
 * date-provenance metadata (`../bm-docs/contracts/entity-dates.md` §5.2), using the SAME
 * serialized-JSON-entry mechanism the note-level `srcDocument` scan uses (wire quirk 4,
 * `../bm-docs/contracts/node-note-metadata.md`).
 *
 * EMPTY IS THE EXPECTED RESULT TODAY. `entity-dates.md` §5.1: the backend stores note metadata on
 * a status but "does not emit it yet"; `/api/resources` returns `{value, group, timestamp}`.
 * Absence is therefore the normal, current state — never an error, and never a placeholder at
 * render (FR-015-4a). This parser exists so that emission, when the filed backend ticket lands,
 * needs no frontend change.
 *
 * TOLERANT AT EVERY LEVEL, exactly as the contract requires ("callers must `JSON.parse` each
 * entry, and must tolerate an entry that fails to parse or carries an unknown key rather than
 * failing the note"). A status contributes NO entry — and never a throw — when its `metadata` is
 * absent, `null`, or not an array; when an individual entry is not a string, is not JSON, or is
 * JSON that is not an object; or when the parsed object carries no string `dateSource` (the one
 * key §5.2 marks required — without it the entry is some other kind of metadata, e.g. a bare
 * `srcDocument` entry, not provenance). The first qualifying entry wins; later ones are ignored.
 * Unknown keys are carried past silently, and a malformed `srcDocument`/`inputSource` degrades
 * that FIELD to `null` rather than discarding the whole entry.
 */
function foldStatusProvenance(
  statuses: readonly StatusWire[]
): Map<string, ValueProvenance> {
  const provenance = new Map<string, ValueProvenance>();

  for (const status of statuses) {
    const parsed = parseStatusProvenance(status.metadata);
    if (parsed !== null) {
      provenance.set(status.group, parsed);
    }
  }

  return provenance;
}

/**
 * Scans one status's `metadata` for the first entry that parses to a {@link ValueProvenance}
 * (`entity-dates.md` §5.2) — see {@link foldStatusProvenance} for the full tolerance rules.
 * Takes `unknown` rather than the declared type, the same posture {@link parseNoteSource} takes,
 * because the field is not emitted at all today and its eventual shape must be verified at
 * runtime rather than trusted. Never throws.
 */
function parseStatusProvenance(metadata: unknown): ValueProvenance | null {
  if (!Array.isArray(metadata)) {
    return null;
  }

  for (const entry of metadata) {
    if (typeof entry !== 'string') {
      continue;
    }

    const parsed = parseJsonObject(entry);
    if (parsed === null) {
      continue;
    }

    const { dateSource, inputSource } = parsed as {
      dateSource?: unknown;
      inputSource?: unknown;
    };
    if (typeof dateSource !== 'string') {
      continue;
    }

    return {
      dateSource,
      inputSource: typeof inputSource === 'string' ? inputSource : null,
      srcDocument: parseSrcDocument(parsed)
    };
  }

  return null;
}

/**
 * Resolves an already-`JSON.parse`d metadata object's `srcDocument` to a {@link SourceDocument},
 * or `null` when it carries none, carries a malformed one, or carries a `url` that fails
 * `./source`'s same-origin guard (wire quirk 5). Shared by the provenance scan above and
 * {@link parseNoteSource}'s own resolution, so both read the key identically.
 */
function parseSrcDocument(parsed: object): SourceDocument | null {
  const srcDocument = (parsed as { srcDocument?: unknown }).srcDocument;
  if (typeof srcDocument !== 'object' || srcDocument === null) {
    return null;
  }

  const { name, url } = srcDocument as { name?: unknown; url?: unknown };
  if (typeof name !== 'string' || typeof url !== 'string') {
    return null;
  }

  const parsedUrl = parseSourceUrl(url);
  if (parsedUrl === null) {
    return null;
  }

  return {
    name,
    graphId: parsedUrl.graphId,
    fileName: parsedUrl.fileName
  };
}

/**
 * `JSON.parse`s one serialized metadata entry to a plain object, or `null` for anything that
 * throws or parses to a non-object (including `null` itself, and a JSON array/scalar). The
 * shared tolerance primitive behind both metadata scans in this module — the "must tolerate an
 * entry that fails to parse" half of wire quirk 4, with the shape checks left to each caller.
 */
function parseJsonObject(entry: string): object | null {
  let parsed: unknown;
  try {
    parsed = JSON.parse(entry);
  } catch {
    return null;
  }

  return typeof parsed === 'object' && parsed !== null && !Array.isArray(parsed)
    ? parsed
    : null;
}

/**
 * Resolves the DISPLAYED item's own `itemTypeId` (decisions-log.md D-IMPL-1, corrected by T055):
 * the first OBJECT-shaped `tags[].tag` (wire quirk 8 — the `string | {name,uri} |
 * {type:'semantic',name}` union) whose `name` is one of the caller-injected `knownItemTypeIds`
 * (the workspace's configured item-type ids) — every tag is checked for a configured match
 * BEFORE any fallback, so a tag naming an UNDECLARED type never wins over a LATER tag that IS
 * configured, regardless of wire order (a config-intersection, not "first object tag wins").
 *
 * Else, the RAW `name` of the FIRST object-shaped tag, preserved VERBATIM (T055). Before T055
 * this fell through to `null`, discarding the observed string — which left
 * `ItemDetailHeader.svelte`'s own documented "raw id verbatim" fallback unreachable in practice
 * (FR-016: an unconfigured item type renders via the fallback icon/color, "with its raw value as
 * plain text"; the icon/color half already degraded correctly via `itemTypePresentation`'s
 * generic branch — only the text half was silently defeated). This brings the origin item's
 * resolution in line with {@link parseRelated}'s `itemTypeId` (D-019), which already preserves an
 * undeclared `stags[0]` verbatim with no membership check at all; the origin item alone still
 * needs the membership pass FIRST, since — unlike a single related-result stag — it may carry
 * several object-shaped tags and a configured one must still win over an earlier undeclared one.
 *
 * `null` is reserved for the case where NO object-shaped tag exists at all: a plain-string tag (a
 * simple user tag) is never a type and contributes no candidate, verbatim or otherwise.
 * `knownItemTypeIds` keeps this leaf itself config-blind (Constitution I): resolution only ever
 * tests membership in a caller-supplied list, and the preserved fallback is the OBSERVED string
 * itself — never a hardcoded vocabulary.
 */
function resolveItemTypeId(
  tags: readonly ScopedTagWire[],
  knownItemTypeIds: readonly string[]
): string | null {
  let firstObservedTagName: string | null = null;

  for (const { tag } of tags) {
    const name = objectTagName(tag);
    if (name === null) {
      continue;
    }
    if (knownItemTypeIds.includes(name)) {
      return name;
    }
    firstObservedTagName ??= name;
  }

  return firstObservedTagName;
}

/**
 * `tag.name` for either object-shaped {@link Tag} variant, or `null` for the plain-string variant
 * (wire quirk 8).
 */
function objectTagName(tag: Tag): string | null {
  return typeof tag === 'string' ? null : tag.name;
}

/**
 * Defensively converts a wire timestamp (integer SECONDS — `DescribedResourceWire.createdAt`/
 * `.lastModified`, `note.value.timestamp`; wire quirk 1, research.md D-002) to milliseconds. THE
 * single seconds→ms conversion point for this feature (see module docblock). THIN WRAPPER
 * (009-document-library-folders T066, "converge" phase) over the shared `normalizeEpochToMs` seam
 * (`../shell/api/timestamp`, `docs/agents/timestamps.md`) — kept as a named function, rather than
 * inlining the import at each call site, to preserve this name and minimize churn.
 *
 * The seconds-vs-milliseconds failsafe (a value at/above the year-2200 ceiling is assumed
 * already-ms rather than multiplied again) is now `normalizeEpochToMs`'s own behavior, not a
 * local guard — see its TSDoc for the full rule, including its ADDITIONAL acceptance of
 * all-digit and ISO-8601 STRING values (a superset this function's original standalone
 * `typeof value !== 'number'` guard never allowed). Numeric behavior, including the ceiling
 * itself, is unchanged by this delegation.
 */
function secondsToMs(value: unknown): number | null {
  return normalizeEpochToMs(value);
}

/**
 * Parses one `ScopedNoteWire` into an {@link ItemNote} (data-model.md §1.1/§2). `kindUri` is
 * `null` when the note carries no `subject` at all (defensive, never invented — live plumbing
 * note kinds such as `S3Key`/`AccessibleUrl` carry a `uri` but `label: null`, so `subject` itself
 * is never assumed present). `date` goes through the same {@link secondsToMs} boundary as the
 * resource-level timestamps. UNFILTERED — the declared-`visible` presentation allowlist is
 * applied downstream by `notes.ts`, never here (data-model.md §2).
 *
 * TOTAL over a note value that does not match {@link NoteWire}'s text-note shape at all (FIX
 * 2026-07-22, decisions-log.md; Constitution II) — every field is read defensively, none assumed
 * present. Live staging carries both a text note whose `value` omits `metadata` entirely (1 of 87
 * in ContextMindsIntranet) and `type: 'image'` notes whose `value` is a bare `{url}` with no
 * `subject`/`body`/`timestamp`/`metadata` at all (see {@link NoteWire.type}). Before this fix,
 * {@link parseNoteSource}'s unguarded iteration threw `TypeError: metadata is not iterable` for
 * both, failing the ENTIRE describe response — and so the whole panel — over one unreadable note.
 * `body` falls back to `''` for a value carrying none: an absent body is empty text (it would
 * otherwise reach the DOM as the literal string `"undefined"`), never invented text — and such a
 * note is in any case excluded upstream of render, since a subject-less note has no allowlist join
 * key (`notes.ts`'s `visibleNotes`, research.md D-003).
 */
function parseNote(scopedNote: ScopedNoteWire): ItemNote {
  const { subject, body, timestamp, metadata } = scopedNote.note.value;
  return {
    kindUri: subject?.uri ?? null,
    body: typeof body === 'string' ? body : '',
    date: secondsToMs(timestamp),
    source: parseNoteSource(metadata)
  };
}

/**
 * Resolves a note's `source` (data-model.md §1.4/§2, research.md D-001, D-008): scans
 * `metadata[]` for the FIRST entry that is JSON-parseable to `{srcDocument: {name, url, ...}}`
 * (via {@link parseMetadataEntry}) and hands its `url` to `./source`'s `parseSourceUrl` guard
 * (wire quirk 5). A guard failure on that candidate is NOT retried against a later entry (live
 * data never carries more than one `srcDocument` entry per note, data-model.md §1.4) — it
 * resolves straight to `null`, the `noSource` disabled-link path (FR-011). An entry-less array, a
 * non-JSON entry, and JSON lacking `srcDocument` all resolve to `null` the same way. Never
 * throws.
 *
 * Takes `unknown` rather than trusting the static `readonly string[]` type — the same posture as
 * {@link secondsToMs} (FIX 2026-07-22, decisions-log.md; Constitution II): a real response DOES
 * diverge from the schema here, omitting `metadata` outright on some text notes and on every
 * `type: 'image'` note (see {@link parseNote}). A non-array `metadata` (absent, `null`, an
 * object) resolves to `null` — the SAME `noSource` outcome as an empty array, never a throw that
 * would take the whole describe response down with it. Individual entries are likewise checked to
 * be strings before parsing, so a mixed-type array degrades entry-by-entry rather than wholesale.
 */
function parseNoteSource(metadata: unknown): SourceDocument | null {
  if (!Array.isArray(metadata)) {
    return null;
  }

  for (const entry of metadata) {
    if (typeof entry !== 'string') {
      continue;
    }

    const parsedEntry = parseMetadataEntry(entry);
    if (parsedEntry === null) {
      continue;
    }

    const parsedUrl = parseSourceUrl(parsedEntry.srcDocument.url);
    if (parsedUrl === null) {
      return null;
    }

    return {
      name: parsedEntry.srcDocument.name,
      graphId: parsedUrl.graphId,
      fileName: parsedUrl.fileName
    };
  }

  return null;
}

/**
 * Attempts to parse one `note.value.metadata[]` entry (wire quirk 4, research.md D-001) as a
 * {@link NoteMetadataEntry} — a JSON-serialized object carrying a `srcDocument` with (at least) a
 * `name` and a `url`. Returns `null` for anything that fails `JSON.parse`, or that parses to a
 * value without a well-shaped `srcDocument` (missing entirely, not an object, or missing
 * `name`/`url`) — tolerant by design (wire quirk 4: "tolerate an entry that fails to parse or
 * carries an unknown key rather than failing the note"), never throws.
 */
function parseMetadataEntry(entry: string): NoteMetadataEntry | null {
  const parsed = parseJsonObject(entry);
  if (parsed === null) {
    return null;
  }

  const srcDocument = (parsed as { srcDocument?: unknown }).srcDocument;
  if (typeof srcDocument !== 'object' || srcDocument === null) {
    return null;
  }

  const { name, url } = srcDocument as { name?: unknown; url?: unknown };
  if (typeof name !== 'string' || typeof url !== 'string') {
    return null;
  }

  return parsed as NoteMetadataEntry;
}

// ---------------------------------------------------------------------------------------
// parseRelated
// ---------------------------------------------------------------------------------------

/**
 * Joins one `POST /api/related-resources` result list to a SEPARATE, batched
 * `POST /api/resources` describe result list into `RelatedItem[]` (data-model.md §1.2/§2,
 * contracts/backend-usage.md OP-2, research.md D-009). `RelatedResourceWire` itself carries no
 * `statuses`/`createdAt`/`lastModified` — the entire reason the caller issues that second
 * describe batch, and the reason this join exists.
 *
 * - **Join key**: `related[i].resource` — the RESULT's own URI (wire quirk 6's naming trap;
 *   `.relatedResource`, the submitted input echoed back, is never read here) — matched against
 *   `describes[].id`. It doubles as `RelatedItem.uri`, the drill-down target.
 * - **Order**: reproduces `related`'s order verbatim, one `RelatedItem` per entry, regardless of
 *   `describes`' own order (research.md D-009 — the server's `sort=-modified` order is the only
 *   source of truth for it; this function never re-sorts).
 * - `name` reuses {@link resolveName} (`parseDescribed`'s own locale-preference chain) on the
 *   JOINED describe entry's `labels` — NOT `RelatedResourceWire.labels`, which data-model.md §2
 *   gives no separate derivation.
 * - `itemTypeId` is `related[i].data?.stags?.[0] ?? null`, taken verbatim. Unlike
 *   {@link Item.itemTypeId} (decisions-log.md D-IMPL-1), this performs NO configured-id
 *   membership check: the wire already names the type directly, and an undeclared or absent
 *   value passes through untouched, resolved to the configured fallback presentation only at
 *   render (research.md D-019) — never filtered or nulled-out here.
 * - `chipValue`/`snippet` read the joined describe entry's folded `values` map (reusing
 *   {@link foldStatuses}) by the caller-injected `opts.lifecyclePropertyId`/
 *   `opts.summaryPropertyId` (mirrors the `knownItemTypeIds` injection pattern — this leaf stays
 *   config-blind, Constitution I): each `null` when its id is itself `null` (no such property
 *   configured for this workspace) or the joined describe carries no value for it. `snippet` is
 *   the FULL, UNTRUNCATED value — truncation is a render-time/display concern (CSS `line-clamp`
 *   or a JS substring at the component layer), never this parser's.
 * - `date` is the joined describe entry's `lastModified`, converted seconds→ms through the same
 *   {@link secondsToMs} boundary `parseDescribed` uses (research.md D-010, D-002) — it doubles as
 *   the ordering key made visible, though the list itself is never re-sorted here.
 *
 * **No matching describe entry** for a given `related[i].resource` (unobserved live —
 * data-model.md §1.2 documents no such gap, and no single T036 case pins this path either):
 * resolved totally rather than thrown or dropped, matching this feature's "every field is total,
 * never throws" rule (data-model.md §2). `name` falls back to {@link lastPathSegment} of the
 * URI — the same truthful-identifier-of-last-resort `resolveName` itself falls back to for an
 * empty `labels` array — and every other describe-derived field (`chipValue`, `snippet`, `date`)
 * resolves to `null`. `itemTypeId` is unaffected, since it reads only `related[i]` itself, never
 * the describe join.
 *
 * @param related - the ordered `POST /api/related-resources` result list (`sort: ["-modified"]`,
 *   research.md D-009); this function's own output order follows it exactly.
 * @param describes - the second, batched describe result list fetched over `related`'s URIs;
 *   its order is irrelevant here, since every entry is looked up by id.
 * @param opts.activeLocale - the interface's active locale, for the name chain's locale match.
 * @param opts.lifecyclePropertyId - the workspace's configured `roles.lifecycle` property id, or
 *   `null` when none is configured; injected so this leaf stays config-blind (Constitution I).
 * @param opts.summaryPropertyId - the workspace's configured `roles.summary` property id, or
 *   `null` when none is configured; injected the same way as `lifecyclePropertyId`.
 */
export function parseRelated(
  related: readonly RelatedResourceWire[],
  describes: readonly DescribedResourceWire[],
  opts: {
    activeLocale: string;
    lifecyclePropertyId: string | null;
    summaryPropertyId: string | null;
  }
): RelatedItem[] {
  const describeByUri = new Map<string, DescribedResourceWire>();
  for (const describe of describes) {
    describeByUri.set(describe.id, describe);
  }

  return related.map((entry) => {
    const describe = describeByUri.get(entry.resource) ?? null;
    const values = describe ? foldStatuses(describe.statuses) : null;

    return {
      uri: entry.resource,
      name: describe
        ? resolveName(describe.id, describe.labels, opts.activeLocale)
        : lastPathSegment(entry.resource),
      itemTypeId: entry.data?.stags?.[0] ?? null,
      snippet: resolveJoinedValue(values, opts.summaryPropertyId),
      chipValue: resolveJoinedValue(values, opts.lifecyclePropertyId),
      date: describe ? secondsToMs(describe.lastModified) : null
    };
  });
}

/**
 * Reads `propertyId` out of a joined describe entry's folded `values` map (or `null` when the
 * describe join itself found no match) — the shared shape behind `chipValue` and `snippet` in
 * {@link parseRelated}: `null` when `propertyId` is itself `null` (no such property configured
 * for this workspace), or when the map carries no entry for it.
 */
function resolveJoinedValue(
  values: Map<string, string> | null,
  propertyId: string | null
): string | null {
  if (propertyId === null) {
    return null;
  }
  return values?.get(propertyId) ?? null;
}
