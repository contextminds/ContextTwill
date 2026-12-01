/**
 * Renders a property VALUE for display once its declared `datatype` has been resolved to a
 * rendering "kind" (feature 006 item detail sidebar): the precise-vs-imprecise date rule
 * (research.md D-011) for `kind: 'date'`, and the case-insensitive boolean parse (research.md
 * D-012) for `kind: 'yesNo'`. Consumed by the component layer wherever `$lib/config`'s
 * `valueDisplay()` resolves those two kinds (tasks.md T020); the localized "Yes"/"No" words
 * themselves stay at that call site via Paraglide — never here (see
 * {@link parseBooleanValue}'s own docstring).
 *
 * LEAF MODULE — zero `$lib`/`$app` imports (AGENTS.md "Leaf-module rule"): no imports at all,
 * so this module stays importable from the standalone `tests/live/vitest.config.ts` (no
 * SvelteKit runtime, no `$lib`/`$app` resolution). The active locale is always a plain
 * parameter, never read from Paraglide's `getLocale()` here — mirrors `src/lib/config/text.ts`'s
 * `resolveText(text, activeLocale, defaultLocale)` and this feature's own
 * `parseDescribed(resource, activeLocale)` (`./parse`). Callers — `.svelte` components, which
 * may import `$lib` freely — pass the active locale in; the house
 * `new Intl.DateTimeFormat(getLocale(), { dateStyle: 'medium' })` idiom already used by
 * `src/lib/components/dashboard/ItemCard.svelte` / `TableView.svelte` / `DetailSidebar.svelte`
 * is reused verbatim here, just with `getLocale()` resolved at the call site instead of inside
 * this leaf.
 *
 * Behavior source: `src/lib/item-detail/format.test.ts` (T004, red) and research.md D-011/D-012.
 */

// ---------------------------------------------------------------------------------------
// formatDateValue
// ---------------------------------------------------------------------------------------

/**
 * Formats a date-ish VALUE for display (research.md D-011): either a numeric ms epoch instant
 * — the `Item.createdAt`/`.lastModified`/`ItemNote.date` shape, already converted seconds -> ms
 * at the `parse.ts` boundary (D-002), so always precise — or a `timestamp`-datatype property's
 * raw wire string VALUE, which is often imprecise (data-model.md §1.1: every property value is
 * a string on the wire, whatever its configured datatype).
 *
 * A precise value (a finite number, or a string matching {@link isPreciseDateString}) formats
 * via `new Intl.DateTimeFormat(locale, { dateStyle: 'medium' })` — the house idiom (module
 * header). An imprecise value (a bare year, a year span, a partial `YYYY-MM`, free text, or a
 * non-finite number) is returned VERBATIM, byte for byte, never reparsed or reformatted:
 * inventing a day/month/instant the source never carried is forbidden (Constitution II).
 *
 * A precise string is parsed via `new Date(value)` directly — never reconstructed from captured
 * digits — so a date-only string parses as UTC midnight per ECMA-262, matching what every
 * caller (and this file's own tests) computes independently; using a local-timezone
 * construction instead would let the two diverge by a day on a negative-UTC-offset machine.
 *
 * @param value - A ms epoch instant, or a property's raw wire date-typed string value.
 * @param locale - The active interface locale — always an injected parameter, never read from
 *   Paraglide here (see the module header).
 * @returns The localized `dateStyle: 'medium'` rendering of a precise value, else `value`
 *   returned verbatim (a non-finite number is stringified, never thrown).
 */
export function formatDateValue(
  value: string | number,
  locale: string
): string {
  if (typeof value === 'number') {
    if (!Number.isFinite(value)) {
      return String(value);
    }
    return new Intl.DateTimeFormat(locale, { dateStyle: 'medium' }).format(
      new Date(value)
    );
  }

  if (!isPreciseDateString(value)) {
    return value;
  }

  return new Intl.DateTimeFormat(locale, { dateStyle: 'medium' }).format(
    new Date(value)
  );
}

/**
 * Matches a full, unambiguous calendar date this feature treats as PRECISE (research.md
 * D-011): a bare `YYYY-MM-DD`, optionally extended with a full ISO 8601 time-of-day (`T…`,
 * optional seconds/fraction, optional `Z`/UTC-offset). A bare year (`"2024"`), a year span
 * (`"2026-2028"`), and a partial `YYYY-MM` all deliberately do NOT match — each is missing at
 * least the day, so formatting it would invent precision the authored value never carried
 * (Constitution II). Captures the y/m/d digits so {@link isPreciseDateString} can additionally
 * reject a well-formed-but-impossible date (e.g. `"2024-02-30"`).
 */
const FULL_DATE_PATTERN =
  /^(\d{4})-(\d{2})-(\d{2})(?:T\d{2}:\d{2}(?::\d{2}(?:\.\d+)?)?(?:Z|[+-]\d{2}:?\d{2})?)?$/;

/**
 * True when `value` is a full, precise calendar date/datetime string (research.md D-011) — see
 * {@link FULL_DATE_PATTERN}. Beyond the shape match, also rejects a well-formed-but-invalid
 * calendar date (out-of-range month/day, e.g. `"2024-02-30"`): `new Date(...)` silently rolls
 * such a value over to a DIFFERENT real date (here, 1 March) rather than rejecting it, which
 * would present a date nobody authored as fact (Constitution II) — unobserved in any live
 * sample research.md cites, but guarded defensively since the failure mode is silent and
 * dangerous in exactly the way D-011 already warns about for bare years.
 */
function isPreciseDateString(value: string): boolean {
  const match = FULL_DATE_PATTERN.exec(value);
  if (!match) {
    return false;
  }

  const year = Number(match[1]);
  const month = Number(match[2]);
  const day = Number(match[3]);
  const roundTrip = new Date(Date.UTC(year, month - 1, day));

  return (
    roundTrip.getUTCFullYear() === year &&
    roundTrip.getUTCMonth() === month - 1 &&
    roundTrip.getUTCDate() === day
  );
}

// ---------------------------------------------------------------------------------------
// Date-valued property rendering
// (../bm-docs/contracts/entity-dates.md §2 + §8 "Display"; FR-016-11)
// ---------------------------------------------------------------------------------------

/**
 * The precision a normalized date string carries, derived from the SHAPE of the value alone —
 * there is no companion precision field (`../bm-docs/contracts/entity-dates.md` §2).
 */
export type DatePrecision = 'day' | 'month' | 'quarter' | 'year';

/** `YYYY-MM-DD` — day precision. Calendar validity is checked separately (see below). */
const NORMALIZED_DAY_PATTERN = /^(\d{4})-(\d{2})-(\d{2})$/;

/** `YYYY-MM` — month precision; the month must be `01`..`12`. */
const NORMALIZED_MONTH_PATTERN = /^\d{4}-(0[1-9]|1[0-2])$/;

/** `YYYY-Qn` — quarter precision; `n` is `1`..`4`. Upper-case `Q` only, as the contract writes it. */
const NORMALIZED_QUARTER_PATTERN = /^\d{4}-Q[1-4]$/;

/** `YYYY` — year precision. */
const NORMALIZED_YEAR_PATTERN = /^\d{4}$/;

/**
 * Classifies a raw wire value as one of the FOUR normalized date shapes
 * (`../bm-docs/contracts/entity-dates.md` §2 — `YYYY-MM-DD`, `YYYY-MM`, `YYYY-Qn`, `YYYY`), or
 * `null` when it matches none of them.
 *
 * The classification is deliberately STRICT — but "not one of the four shapes" means only "not
 * GUARANTEED-shape data", never "unusable": `null` here sends {@link formatDatePropertyValue}
 * down its verbatim/legacy-numeric fallback, it never suppresses a value (§8). Only `itemDate`
 * and `itemEnteredKB` are guaranteed to match at all; every other date-valued property
 * deliberately carries vague free-form values that land in that fallback.
 *
 * A `YYYY-MM-DD` shape that is not a REAL calendar date (`2024-02-30`) is rejected —
 * `new Date(...)` would silently roll it over to a different real date, presenting a day nobody
 * authored as fact (Constitution II), the same guard {@link isPreciseDateString} already applies
 * for its own reasons. Such a value still renders, verbatim.
 *
 * Deliberately NOT accepting a time-of-day suffix (`2024-06-11T00:00:00Z`), unlike
 * {@link isPreciseDateString}: §2 names exactly four shapes and an instant is not one of them.
 * An instant is handled by the fallback, which formats it exactly as it always has.
 *
 * @param value - a property's raw wire string value.
 * @returns the value's precision, or `null` when the value is not a normalized date string.
 */
export function normalizedDatePrecision(value: string): DatePrecision | null {
  const dayMatch = NORMALIZED_DAY_PATTERN.exec(value);
  if (dayMatch) {
    return isRealCalendarDate(
      Number(dayMatch[1]),
      Number(dayMatch[2]),
      Number(dayMatch[3])
    )
      ? 'day'
      : null;
  }

  if (NORMALIZED_MONTH_PATTERN.test(value)) {
    return 'month';
  }

  if (NORMALIZED_QUARTER_PATTERN.test(value)) {
    return 'quarter';
  }

  if (NORMALIZED_YEAR_PATTERN.test(value)) {
    return 'year';
  }

  return null;
}

/**
 * Renders a DATE-VALUED property's raw wire value (`../bm-docs/contracts/entity-dates.md` §8
 * "Display"; FR-016-11) — the one rule every date site shares: dashboard cards
 * (`ItemCard.svelte`), table cells (`TableView.svelte`), and item detail
 * (`PropertyValue.svelte`). TOTAL: always returns a string, and NEVER suppresses a value it does
 * not recognize (§8: "Rendering must never suppress a value it does not recognize" — hiding it
 * would lose data the user can see nowhere else).
 *
 * Three ordered branches:
 *
 * 1. One of the four NORMALIZED shapes (§2, {@link normalizedDatePrecision}): `YYYY-MM-DD` goes
 *    through the locale date formatter (`11. 6. 2024` in cs, `Jun 11, 2024` in en), delegated to
 *    {@link formatDateValue} rather than re-deriving the house
 *    `Intl.DateTimeFormat(locale, { dateStyle: 'medium' })` idiom; `YYYY-MM`, `YYYY-Qn` and
 *    `YYYY` render VERBATIM — a partial date is never expanded into a fabricated exact one.
 *    Checked FIRST, which is what keeps the old trap closed: `Number('2024')` is a perfectly
 *    finite 2024, so a numeric branch running first would render the bare year 2024 as an instant
 *    in 1970. `itemDate`/`itemEnteredKB` never leave this branch — the pipeline guarantees their
 *    shape (§2), so the two below are unreachable for them.
 * 2. A LEGACY NUMERIC value, but only when `numericIsTimestamp` says this property's declared
 *    datatype is `timestamp` — then it is epoch milliseconds and renders as a timestamp exactly
 *    as it did before FR-016-11 (§8: "Render a numeric value as a timestamp exactly as before").
 *    The flag is what keeps that path exactly where it already was: a numeric-looking value on a
 *    `string`-datatype property (e.g. a compact `20240611`) rendered verbatim before and must
 *    keep doing so, never be reinterpreted as an epoch.
 * 3. Anything else -> {@link formatDateValue}, which formats a full ISO date/date-time and hands
 *    back everything else BYTE FOR BYTE. This is where the vague free-form values that
 *    `refersToTime` / `dueDate` / `effectiveFrom` / `effectiveTo` / `reviewDue` / `deadline`
 *    deliberately carry (`Q3 2024`, `September 2023`, `within 24 hours`) land — displayed as-is,
 *    never hidden. A date STRING is still never coerced to a number here.
 *
 * @param value - a property's raw wire string value.
 * @param locale - the active interface locale — an injected parameter, never read from Paraglide
 *   here (see the module header).
 * @param numericIsTimestamp - does a numeric value mean epoch ms for this property? Pass
 *   `valueDisplay(cfg, propertyId, value).kind === 'date'` (i.e. declared `datatype: 'timestamp'`)
 *   — the exact condition under which the pre-FR-016-11 code did that parse. Defaults to `false`.
 * @returns the rendered date — always a string, never `null`, never empty for a non-empty input.
 */
export function formatDatePropertyValue(
  value: string,
  locale: string,
  numericIsTimestamp = false
): string {
  const precision = normalizedDatePrecision(value);

  if (precision !== null) {
    return precision === 'day' ? formatDateValue(value, locale) : value;
  }

  if (numericIsTimestamp) {
    const ms = Number(value);
    if (Number.isFinite(ms) && value.trim() !== '') {
      return formatDateValue(ms, locale);
    }
  }

  return formatDateValue(value, locale);
}

/**
 * Whether `(year, month, day)` (1-indexed month) is a REAL calendar date, via a UTC round-trip:
 * `Date.UTC` silently rolls overflowing components into a later date, so a mismatch on read-back
 * means the input was never a valid date to begin with. Mirrors the identical guard in
 * `src/lib/upload/dates.ts` (kept local rather than shared — this module is a zero-import leaf).
 */
function isRealCalendarDate(year: number, month: number, day: number): boolean {
  const roundTrip = new Date(Date.UTC(year, month - 1, day));
  return (
    roundTrip.getUTCFullYear() === year &&
    roundTrip.getUTCMonth() === month - 1 &&
    roundTrip.getUTCDate() === day
  );
}

// ---------------------------------------------------------------------------------------
// parseBooleanValue
// ---------------------------------------------------------------------------------------

/**
 * Parses a `boolean`-datatype property's raw wire VALUE case-insensitively (research.md D-012):
 * 005 recorded lowercase `"true"`/`"false"` as live-verified, then TestBoard's `needsBoard`
 * property was ALSO observed returning capitalized `"True"`/`"False"` for the same property —
 * neither spelling can be trusted alone, so both (and any other casing) are accepted.
 *
 * Returns the PARSE result only, never a localized "Yes"/"No" string — that string comes from
 * the component layer via Paraglide (`messages/*.json`), which this zero-`$lib` leaf must never
 * import, mirroring the layering `src/lib/components/dashboard/TableView.svelte` already draws
 * for its own (case-sensitive, lowercase-only, pre-D-012) boolean rendering:
 * `raw === 'true' ? m.dashboard_value_yes() : m.dashboard_value_no()`.
 *
 * @param raw - The property's raw wire string value.
 * @returns `true`/`false` for a recognized boolean spelling in any case, else `null` — the
 *   caller's signal to fall through and render `raw` verbatim as plain text, never a
 *   placeholder (data-model.md "Every field is total").
 */
export function parseBooleanValue(raw: string): boolean | null {
  const normalized = raw.toLowerCase();

  if (normalized === 'true') {
    return true;
  }

  if (normalized === 'false') {
    return false;
  }

  return null;
}
