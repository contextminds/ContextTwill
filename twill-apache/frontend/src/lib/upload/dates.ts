/**
 * Pre-fill document-creation-date detection, and the ISO ⇄ epoch-seconds UTC-midnight
 * serialization boundary, for the document upload & ingestion feature
 * (010-document-upload-ingestion, US3) — normative behavior in research.md D-004 and
 * implementation-details.md "Pre-filled document creation date detection".
 *
 * LEAF MODULE — imports ONLY the type-only `./types` (mirrors `src/lib/upload/validate.ts`):
 * this file must be importable from the standalone `tests/live/vitest.config.ts` and from
 * every other `src/lib/upload/*` leaf without pulling in `$lib`/`$app`.
 *
 * All date arithmetic is done exclusively via `Date`'s UTC accessors (`getUTC*`/`Date.UTC`) —
 * never local-time accessors — so behavior is independent of the machine's timezone.
 */

import type { DatePrefill, DateSource, IsoDate } from './types';

/**
 * The prefill tiers in PRIORITY order, highest first (FR-012-3a;
 * `../bm-docs/contracts/entity-dates.md` §6) — the single declaration of that ordering, used by
 * {@link detectPrefillDate} (which resolves it) and by {@link isPrefillUpgrade} (which compares
 * two results). `'llm'` sits at the top: `infer_doc_date.php` reads the document's own content,
 * which beats every filesystem-level heuristic below it.
 *
 * A member EDIT is deliberately not a member of this list — it is not a tier that competes here
 * but an override that wins over all of them, tracked as `StagedFile.dateEdited` and reported to
 * ingest as the separate `'userEdited'` source (`DocCreatedDateSource`, `./types`).
 */
export const PREFILL_TIERS: readonly DateSource[] = [
  'llm',
  'filename',
  'metadata',
  'fallback'
];

/**
 * True when `candidate` comes from a strictly HIGHER-priority tier than `current`
 * ({@link PREFILL_TIERS}) — the guard for upgrading a staged row's already-displayed prefill
 * once the asynchronous `llm` tier lands. Equal tiers are NOT an upgrade (a second answer from
 * the same tier never churns the field). An unrecognized source ranks last, so it can never
 * displace a known tier.
 */
export function isPrefillUpgrade(
  current: DateSource,
  candidate: DateSource
): boolean {
  const rank = (source: DateSource) => {
    const index = PREFILL_TIERS.indexOf(source);
    return index === -1 ? PREFILL_TIERS.length : index;
  };
  return rank(candidate) < rank(current);
}

/** One candidate date found in a filename, at the string offset it started at. */
interface FilenameDateCandidate {
  index: number;
  year: number;
  month: number;
  day: number;
}

/**
 * The four unambiguous, digit-bounded `YYYY`-first filename patterns (research.md D-004):
 * `YYYY-MM-DD`, `YYYY_MM_DD`, `YYYY.MM.DD`, and compact `YYYYMMDD`. Each capture group is
 * `(year, month, day)` in that order. `(?<!\d)`/`(?!\d)` require the whole match to be bounded
 * by a non-digit or a string edge, so an 8-digit compact date is never read out of a LONGER
 * digit run, and none of these accidentally matches inside the (deliberately unrecognized)
 * ambiguous dashed `DD-MM-YYYY`/`MM-DD-YYYY` shape (a 2-2-4 digit grouping, never 4-2-2 or
 * 8 contiguous digits).
 */
const YEAR_FIRST_PATTERNS: readonly RegExp[] = [
  /(?<!\d)(\d{4})-(\d{2})-(\d{2})(?!\d)/g,
  /(?<!\d)(\d{4})_(\d{2})_(\d{2})(?!\d)/g,
  /(?<!\d)(\d{4})\.(\d{2})\.(\d{2})(?!\d)/g,
  /(?<!\d)(\d{4})(\d{2})(\d{2})(?!\d)/g
];

/**
 * The European `D.M.YYYY` filename pattern (1–2 digit day/month, dots) — capture groups are
 * `(day, month, year)`, the reverse order of {@link YEAR_FIRST_PATTERNS}. Deliberately distinct
 * from the ambiguous DASHED `DD-MM-YYYY`/`MM-DD-YYYY` shape, which is never recognized at all.
 */
const EUROPEAN_PATTERN = /(?<!\d)(\d{1,2})\.(\d{1,2})\.(\d{4})(?!\d)/g;

/** Every recognized filename-date match, in the order they occur in `filename` (unsorted-by-validity — validity is checked by the caller). */
function collectFilenameCandidates(filename: string): FilenameDateCandidate[] {
  const candidates: FilenameDateCandidate[] = [];

  for (const pattern of YEAR_FIRST_PATTERNS) {
    for (const match of filename.matchAll(pattern)) {
      candidates.push({
        index: match.index ?? 0,
        year: Number(match[1]),
        month: Number(match[2]),
        day: Number(match[3])
      });
    }
  }

  for (const match of filename.matchAll(EUROPEAN_PATTERN)) {
    candidates.push({
      index: match.index ?? 0,
      year: Number(match[3]),
      month: Number(match[2]),
      day: Number(match[1])
    });
  }

  return candidates.sort((a, b) => a.index - b.index);
}

/**
 * Whether `(year, month, day)` (1-indexed month) is a REAL calendar date — rejects e.g.
 * `2026-02-30` or a `month` outside 1..12 — via a UTC round-trip: `Date.UTC` silently rolls
 * overflowing components into a later date, so a mismatch on read-back means the input was
 * never a valid date to begin with.
 */
function isRealCalendarDate(year: number, month: number, day: number): boolean {
  const roundTrip = new Date(Date.UTC(year, month - 1, day));
  return (
    roundTrip.getUTCFullYear() === year &&
    roundTrip.getUTCMonth() === month - 1 &&
    roundTrip.getUTCDate() === day
  );
}

/** Formats UTC date components as an `IsoDate` (`YYYY-MM-DD`), zero-padding month/day. */
function toIsoDate(year: number, month: number, day: number): IsoDate {
  const mm = String(month).padStart(2, '0');
  const dd = String(day).padStart(2, '0');
  return `${year}-${mm}-${dd}`;
}

/**
 * Resolves the filename tier (research.md D-004 step 1): the FIRST (leftmost) recognized
 * pattern match in `filename` that is both a real calendar date and within the accepted year
 * window `1990..(now's UTC year + 1)`. Earlier matches that fail either check are skipped in
 * favor of later ones — `null` when nothing in `filename` qualifies.
 */
function detectFilenameDate(filename: string, now: Date): IsoDate | null {
  const minYear = 1990;
  const maxYear = now.getUTCFullYear() + 1;

  for (const candidate of collectFilenameCandidates(filename)) {
    if (candidate.year < minYear || candidate.year > maxYear) {
      continue;
    }
    if (!isRealCalendarDate(candidate.year, candidate.month, candidate.day)) {
      continue;
    }
    return toIsoDate(candidate.year, candidate.month, candidate.day);
  }

  return null;
}

/**
 * Resolves the `File.lastModified` metadata tier (research.md D-004 step 2): plausible means
 * strictly AFTER 1990-01-01T00:00:00Z and not after `now` (`now` itself counts as plausible,
 * not "in the future"). `null` when implausible.
 */
function detectMetadataDate(lastModified: number, now: Date): IsoDate | null {
  const exclusiveLowerBound = Date.UTC(1990, 0, 1);

  if (lastModified > exclusiveLowerBound && lastModified <= now.getTime()) {
    const date = new Date(lastModified);
    return toIsoDate(
      date.getUTCFullYear(),
      date.getUTCMonth() + 1,
      date.getUTCDate()
    );
  }

  return null;
}

/**
 * Detects the pre-filled document-creation date for a staged `file` (research.md D-004;
 * FR-012-3a; `../bm-docs/contracts/entity-dates.md` §6), in {@link PREFILL_TIERS} order:
 *
 * 0. `inferredDate`, when supplied and shaped `YYYY-MM-DD` — source `'llm'`, the highest tier.
 * 1. Else a recognized FILENAME date pattern yielding a real calendar date within the accepted
 *    year window — source `'filename'` (wins even when `file.lastModified` is ALSO plausible).
 * 2. Else `file.lastModified`, when plausible — source `'metadata'`.
 * 3. Else today, taken from `now` — source `'fallback'`.
 *
 * WHY THE TOP TIER IS A PARAMETER, not resolved here: `infer_doc_date.php` is a NETWORK call and
 * this function is pure and synchronous — FR-012-3a requires the best synchronous tier to show
 * IMMEDIATELY and the field to be upgraded in place only if inference later returns something.
 * The store therefore calls this twice per staged file: once with no `inferredDate` at stage
 * time, and again (or, equivalently, via {@link isPrefillUpgrade}) if and when the inference
 * settles. Inference failure/timeout/`{"date": null}` is SILENT: the caller simply never supplies
 * an `inferredDate` and the heuristic result stands, with no error surfaced.
 *
 * `inferredDate` is re-validated here rather than trusted: a value that is not a real
 * `YYYY-MM-DD` calendar date is ignored and the synchronous tiers decide, so a malformed
 * inference answer can never install a bogus prefill.
 *
 * `now` defaults to the real wall clock (`new Date()`) but SHOULD be passed explicitly by
 * callers that need deterministic/testable behavior — this function never calls `Date.now()`
 * directly, so an injected `now` fully controls tiers 1's year window, tier 2's plausibility
 * window, and tier 3's fallback value.
 */
export function detectPrefillDate(
  file: File,
  now: Date = new Date(),
  inferredDate: IsoDate | null = null
): DatePrefill {
  if (inferredDate !== null && isDayPrecisionDate(inferredDate)) {
    return { date: inferredDate, source: 'llm' };
  }

  const filenameDate = detectFilenameDate(file.name, now);
  if (filenameDate !== null) {
    return { date: filenameDate, source: 'filename' };
  }

  const metadataDate = detectMetadataDate(file.lastModified, now);
  if (metadataDate !== null) {
    return { date: metadataDate, source: 'metadata' };
  }

  return {
    date: toIsoDate(
      now.getUTCFullYear(),
      now.getUTCMonth() + 1,
      now.getUTCDate()
    ),
    source: 'fallback'
  };
}

/**
 * Whether `value` is a strict, real `YYYY-MM-DD` calendar date — the ONE shape
 * `infer_doc_date.php` may return (`twill-test/contracts/php-endpoints.yaml`: "Only day precision is
 * returned; the vaguer shapes come from extraction, not from this endpoint") and the shape
 * `<input type="date">` round-trips. Rejects a well-formed-but-impossible date (`2024-02-30`)
 * via the same UTC round-trip {@link isRealCalendarDate} performs for filename candidates.
 */
export function isDayPrecisionDate(value: string): boolean {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
  if (!match) {
    return false;
  }
  return isRealCalendarDate(
    Number(match[1]),
    Number(match[2]),
    Number(match[3])
  );
}

/**
 * Converts a confirmed `IsoDate` (`YYYY-MM-DD`) to UTC-midnight epoch SECONDS — the wire format
 * `ingest_doc.php` expects for `docCreatedDate` (data-model.md §3 "docCreatedDate asymmetry";
 * `../bm-docs/contracts/entity-dates.md` §6; `twill-test/contracts/php-endpoints.yaml`). Never the inverse
 * direction: the `mapping-tasks.php` listing's `docCreatedDate` is a display-only string and is
 * never round-tripped back through this function.
 *
 * `Date.UTC` returns whole milliseconds at a day boundary, so a well-formed input always yields
 * an INTEGER — which the endpoint now requires, rejecting anything else (and anything outside
 * 1900..2200) with a 400 naming the field. A malformed input (e.g. the empty string a cleared
 * `<input type="date">` produces) yields `NaN` instead; callers must therefore check
 * `Number.isInteger` before sending, and omit the field rather than putting `"NaN"` on the wire
 * — `../context/index.svelte.ts`'s `#submitUpload` is where that guard lives.
 */
export function isoDateToEpochSeconds(date: IsoDate): number {
  const [year, month, day] = date.split('-').map(Number);
  return Date.UTC(year, month - 1, day) / 1000;
}
