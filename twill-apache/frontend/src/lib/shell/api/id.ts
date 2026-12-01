/**
 * `Id` wire-normalization boundary (feature live-backend-testing) — exists because of the
 * 2026-07-07 no-workspace incident (array-shaped `id`/`owner` fields from the live backend
 * silently failed the shell's `string`-typed parsing); see specs/live-backend-testing/.
 *
 * Normative behavior table: specs/live-backend-testing/contracts/id-normalization.md
 * Wire `Id` shapes summary:  specs/live-backend-testing/data-model.md ("Wire Id shapes")
 *
 * LEAF MODULE — zero imports (decisions-log.md "Parsers live in a leaf module"): this file
 * must be importable from the standalone `tests/live/vitest.config.ts`, which has no
 * SvelteKit runtime and cannot resolve `$lib`/`$app`. Do not import anything here, even
 * type-only, from modules that transitively reach `$lib`/`$app` (e.g. `./index`).
 */

/**
 * Normalizes a wire `Id` (per the table above) to a plain, non-empty, trimmed string.
 *
 * Accepted shapes: a non-empty (after trim) string; a `{ name }` variant (same trim rule);
 * a `{ uri }` variant (last non-empty path segment of the URI); both `name` and `uri`
 * present (`name` wins); a flat array of variants (any `name` variant wins over any `uri`
 * variant; among array elements, the first usable one in encounter order is used). Every
 * other documented `IdVariant` form (`email`, `uuid`, `number`, …) is not a usable canonical
 * id at this boundary, even if present — the doc's union spans all entities, this boundary
 * only accepts what identifies workspaces/users (data-model.md).
 *
 * @param raw - the unparsed wire value (`Workspace.id`/`.owner`, `User.id`, …)
 * @param context - call-site label (e.g. `'workspace.id'`) carried on a thrown error, used
 *   only for diagnostics
 * @returns the normalized, non-empty id string — never `''` and never `'[object Object]'`
 * @throws {MalformedIdError} whenever no usable id can be derived; this is the ONLY failure
 *   mode (no sentinel/fallback value) so that wire drift is loud rather than silently
 *   producing a broken id.
 */
export function normalizeId(raw: unknown, context: string): string {
  const direct = tryNormalize(raw);

  if (direct !== undefined) {
    return direct;
  }

  throw new MalformedIdError(context, raw);
}

/** Attempts normalization, returning `undefined` (never throwing) when `raw` is unusable. */
function tryNormalize(raw: unknown): string | undefined {
  if (typeof raw === 'string') {
    return nonEmpty(raw);
  }

  if (Array.isArray(raw)) {
    return normalizeArray(raw);
  }

  if (isPlainVariant(raw)) {
    return normalizeVariant(raw);
  }

  return undefined;
}

/** Flat array of variants: any usable `name` wins over any `uri`; first match wins. */
function normalizeArray(items: unknown[]): string | undefined {
  let firstUri: string | undefined;

  for (const item of items) {
    if (!isPlainVariant(item)) {
      continue;
    }

    const name = normalizeName(item.name);

    if (name !== undefined) {
      return name;
    }

    if (firstUri === undefined) {
      firstUri = normalizeUri(item.uri);
    }
  }

  return firstUri;
}

/** Single variant object: `name` wins over `uri` when both are present and usable. */
function normalizeVariant(
  variant: Record<string, unknown>
): string | undefined {
  const name = normalizeName(variant.name);

  if (name !== undefined) {
    return name;
  }

  return normalizeUri(variant.uri);
}

function normalizeName(name: unknown): string | undefined {
  return typeof name === 'string' ? nonEmpty(name) : undefined;
}

/**
 * Derives the last non-empty path segment of a URI string (trailing slashes ignored).
 * The scheme + authority (`http://host`) are stripped first so a bare host with no path
 * (e.g. `http://host`) correctly yields no derivable segment.
 */
function normalizeUri(uri: unknown): string | undefined {
  if (typeof uri !== 'string') {
    return undefined;
  }

  const path = uri.replace(/^[a-zA-Z][a-zA-Z0-9+.-]*:\/\/[^/]*/, '');
  const segments = path.split('/').filter((segment) => segment.length > 0);

  if (segments.length === 0) {
    return undefined;
  }

  return nonEmpty(segments[segments.length - 1]);
}

/**
 * Upper bound on a usable trimmed id string. Real ids are short (a handful of characters,
 * see live-responses.md); a value far beyond any plausible id is treated as malformed rather
 * than silently accepted, keeping the boundary defensive against pathological wire payloads.
 */
const MAX_ID_LENGTH = 256;

function nonEmpty(value: string): string | undefined {
  const trimmed = value.trim();

  return trimmed.length > 0 && trimmed.length <= MAX_ID_LENGTH
    ? trimmed
    : undefined;
}

/** A non-array object, i.e. a candidate `IdVariant` (may still lack usable fields). */
function isPlainVariant(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/** Upper bound on `MalformedIdError#message` length (test asserts strictly below 2000). */
const MESSAGE_RAW_LIMIT = 500;

/**
 * Thrown by `normalizeId` when `raw` cannot be normalized to a usable id.
 *
 * Surfacing contract (never caught-and-degraded inside `$lib/shell/api` — see
 * specs/live-backend-testing/contracts/id-normalization.md "Surfacing"): on the workspace
 * list path this propagates exactly like `ShellApiError`, reaching the retryable error
 * boundary; on the workspace detail path a 200-with-malformed-body throws here rather than
 * being degraded to `null`.
 */
export class MalformedIdError extends Error {
  readonly context: string;
  readonly raw: unknown;

  constructor(context: string, raw: unknown) {
    super(`Malformed id at "${context}": ${safeSerialize(raw)}`);
    this.name = 'MalformedIdError';
    this.context = context;
    this.raw = raw;
  }
}

/** Bounded, safe (never-throwing) serialization of `raw` for diagnostic messages. */
function safeSerialize(raw: unknown): string {
  let serialized: string;

  try {
    serialized = JSON.stringify(raw) ?? String(raw);
  } catch {
    serialized = String(raw);
  }

  return serialized.length > MESSAGE_RAW_LIMIT
    ? `${serialized.slice(0, MESSAGE_RAW_LIMIT)}…(truncated)`
    : serialized;
}
