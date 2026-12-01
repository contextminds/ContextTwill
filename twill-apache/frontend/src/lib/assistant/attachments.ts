/**
 * Client-side attachment acceptance boundary for the AI assistant composer (011-ai-assistant,
 * US3) — normative behavior in `specs/011-ai-assistant/implementation-details.md` "Fixed
 * Constants" and `research.md` D-019 ("Attachments upload before the turn, and are referenced,
 * never inlined").
 *
 * LEAF MODULE — imports only the type-only `./types` (mirrors `src/lib/upload/validate.ts`'s
 * leaf precedent, the sibling attachment-shaped validator this file is deliberately consistent
 * with): stays importable from the standalone `tests/live/vitest.config.ts` and from every other
 * `src/lib/assistant/*` leaf without pulling in `$lib`/`$app`. Never throws —
 * `validateAttachment` always resolves to `null` (accepted) or a typed rejection describing why
 * the file is excluded from the turn (FR-019, FR-020).
 *
 * D-019: format/size are validated client-side **before** upload, so a rejected file costs no
 * round trip. This module performs no network access and is the sole gate a caller
 * (`Composer.svelte` / `context.svelte.ts`, T055) checks before ever reaching `api.ts`'s
 * `uploadAttachment()` (T052).
 *
 * `validateAttachment` never renames, normalizes or otherwise touches the DISPLAY filename it is
 * given: `SentAttachment.name` (`./types.ts`) is what the backend later reads to infer the
 * Bedrock document format from the extension, server-side (implementation-details.md "Attachment
 * flow" — "deriving the document format from the display filename extension"). Deriving that
 * format is entirely the backend's job; this validator has no output field to derive, normalize
 * or rename a filename into — it only decides accept/reject.
 *
 * `remoteNameFor` (T076, below) is the one exception to that "never renames" posture, and it
 * renames a DIFFERENT string: not the display name, but the OP-2 upload PATH SEGMENT. `PUT
 * /api/graphs/{graphId}/files/{fileName}` accepts an undocumented, narrow grammar — roughly
 * `[a-zA-Z0-9]*\.[a-zA-Z]*` — and answers anything else (hyphens, spaces, underscores,
 * non-ASCII, …) with a misleading 404, live-confirmed by manual testing
 * (contracts/backend-usage.md OP-2). `remoteNameFor` derives an OP-2-safe name from an arbitrary
 * display filename; the display filename itself (`SentAttachment.name`) is still never touched —
 * see that function's own doc comment.
 *
 * `remoteAttachmentKey` (T086, below) is a THIRD, independent wire-shaping helper: not a name
 * transform at all, but the OP-1 JOIN KEY builder — `POST
 * /scripts/llm-api/tools/aws-claude-tools.php`'s `attachments[].remoteFileName` needs the FULL S3
 * key `maps/{graphId}/{bareName}` (contracts/backend-usage.md "OP-1 request grammar";
 * implementation-details.md:191, "full S3 key"), the OPPOSITE convention from OP-6/OP-7
 * (`persistAttachmentReference`/`removeAttachmentReference`, `./api.ts`), which reject that same
 * prefixed form and require the bare one (decisions-log.md "T077", live-confirmed). One stored
 * field, `SentAttachment.remoteFileName`, therefore has TWO required wire forms depending which
 * endpoint reads it — this function builds the OP-1 one, on demand, at the call boundary that
 * needs it (`context.svelte.ts`'s `#runTurn`), and never touches the stored bare value itself.
 */

import type { DraftAttachment } from './types';

/**
 * The case-insensitive extension allowlist (implementation-details.md "Fixed Constants" —
 * "client offers/accepts only these; effective LLM support is limited to the Bedrock document
 * formats the backend dependency currently recognizes", FR-019/FR-020). Order is the doc's own
 * listing order.
 */
export const ACCEPTED_EXTENSIONS = [
  '.pdf',
  '.csv',
  '.doc',
  '.docx',
  '.xls',
  '.xlsx',
  '.html',
  '.txt',
  '.md'
];

/**
 * The attachment size ceiling: 4.5 MB, 1024-based (implementation-details.md "Fixed Constants" —
 * "Attachment maximum file size: 4.5 MB. Enforced client-side before upload", FR-020). Follows
 * the same 1024-based interpretation as the sibling `src/lib/upload/validate.ts`'s
 * `MAX_FILE_SIZE_BYTES`. Compared inclusively against a file's `size`
 * (`size <= MAX_ATTACHMENT_BYTES` passes; exactly at the limit passes).
 */
export const MAX_ATTACHMENT_BYTES = 4.5 * 1024 * 1024;

/**
 * Extracts a filename's extension (including the leading dot), lowercased for case-insensitive
 * comparison against `ACCEPTED_EXTENSIONS`. A filename with no `.` (e.g. `README`) yields `''`,
 * which never matches an entry in `ACCEPTED_EXTENSIONS` and so always rejects as `'format'`,
 * regardless of size. A multi-dot filename's extension is everything after the LAST dot
 * (`report.v2.pdf` -> `.pdf`).
 */
function extensionOf(filename: string): string {
  const dotIndex = filename.lastIndexOf('.');
  return dotIndex === -1 ? '' : filename.slice(dotIndex).toLowerCase();
}

/**
 * Validates one local attachment against the acceptance boundary (implementation-details.md
 * "Fixed Constants"; D-019 — evaluated client-side, before upload): the case-insensitive
 * extension allowlist, then the 4.5 MB size ceiling. Returns `null` when the file is acceptable;
 * otherwise a rejection shaped exactly like {@link DraftAttachment.rejected} (`./types.ts`), so
 * the two never drift apart. Rejected drafts stay individually removable, exactly like accepted
 * ones — that is `Composer.svelte` / `context.svelte.ts`'s concern, not this leaf's.
 *
 * Extension is checked before size — an unsupported extension is reported even when the file is
 * also oversized (only one rejection is ever produced per file). A zero-byte file is not
 * specially rejected: only a MAXIMUM is enforced, never a minimum.
 *
 * Accepts the minimal structural shape `{name, size}` rather than a DOM `File`, so this leaf
 * carries no DOM-lib type dependency; a real `File` (a structural superset of `{name, size}`)
 * satisfies the parameter just as well.
 */
export function validateAttachment(file: {
  name: string;
  size: number;
}): NonNullable<DraftAttachment['rejected']> | null {
  const extension = extensionOf(file.name);

  if (!ACCEPTED_EXTENSIONS.includes(extension)) {
    return { reason: 'format' };
  }

  if (file.size > MAX_ATTACHMENT_BYTES) {
    return { reason: 'size' };
  }

  return null;
}

/**
 * Reduces an ASCII-hostile character to nothing, case-folded first — the shared step
 * `remoteNameFor` applies identically to both the filename base and the disambiguator token, so
 * the two concatenate into one grammar-valid run with no separator needed.
 */
function reduceToAlnum(value: string): string {
  return value.toLowerCase().replace(/[^a-z0-9]/g, '');
}

/**
 * The default `disambiguator` for {@link remoteNameFor}: a fresh, unpredictable token on every
 * call, via the global `crypto.randomUUID()` (available both in every real browser and, as of
 * this repo's Node 24 toolchain, as a Node global — no `node:crypto` import needed, so this leaf
 * stays usable from a plain browser bundle too). Deliberately NOT a monotonic in-memory counter:
 * a counter restarts at a low value on every fresh `AssistantContext` (a page reload), which
 * could collide with an already-uploaded attachment from an earlier instance still referenced in
 * the same chat graph — uniqueness here must hold for the graph's whole lifetime, not just one
 * running instance.
 */
function defaultDisambiguator(): string {
  return crypto.randomUUID();
}

/**
 * Derives an OP-2-safe remote path segment from an arbitrary local/display filename (T076;
 * contracts/backend-usage.md OP-2). `PUT /api/graphs/{graphId}/files/{fileName}` accepts an
 * undocumented, narrow grammar — alphanumerics, exactly one dot, a purely alphabetic extension,
 * roughly `[a-zA-Z0-9]*\.[a-zA-Z]*` — and answers anything else with a misleading 404 rather
 * than a validation error; percent-encoding a hyphen/space/underscore/non-ASCII byte does NOT
 * satisfy it, so real member-selected filenames (which routinely carry all of those) failed to
 * upload before this function existed. This function exists solely to produce a name the
 * endpoint will actually accept; it never touches `SentAttachment.name`, the DISPLAY filename the
 * member sees and the backend later reads server-side to infer the Bedrock document format
 * (`validateAttachment`'s own doc comment above) — that string is a completely separate value,
 * constructed and owned by the caller.
 *
 * Total and never throws, mirroring {@link validateAttachment}'s posture: an extension that
 * cannot survive the grammar (absent, empty, or containing anything but `[a-zA-Z]`) returns the
 * SAME typed-rejection shape `validateAttachment` already returns
 * (`NonNullable<DraftAttachment['rejected']>`) rather than throwing. In practice every
 * `ACCEPTED_EXTENSIONS` entry is already purely alphabetic, so a real caller — which only ever
 * reaches this function after `validateAttachment` has already accepted the file — never
 * observes this branch; it exists for this function's own total posture regardless of what is
 * passed.
 *
 * On an accepted extension: the base (everything before the last `.`) and the `disambiguator()`
 * token are both case-folded and reduced to `[a-z0-9]` only (every other character — hyphen,
 * space, underscore, extra dots, diacritics, emoji, … — is DROPPED, not replaced), then
 * concatenated `` `${reducedBase}${reducedToken}` `` — base first, token as a suffix — and
 * rejoined with the lowercased extension behind a single dot. The base alone may reduce to `''`
 * (an all-symbol name, or a name in a script with no `[a-z0-9]` transliteration); the
 * disambiguator suffix is what guarantees the result is still non-empty, never starts with a
 * dot, and — critically — that two DIFFERENT display names which happen to reduce to the SAME
 * base (or both reduce to `''`) still resolve to two DIFFERENT remote names, so both upload
 * successfully into the same chat graph instead of one silently overwriting the other.
 *
 * @param name - The local/display filename (e.g. `draft.name` from a `DraftAttachment`).
 *   Untouched by this function; only read.
 * @param disambiguator - Returns a fresh token once per call, folded into the result the same
 *   way as the base. Defaults to {@link defaultDisambiguator}. Callers pass an explicit function
 *   only for deterministic testing.
 * @returns the derived OP-2 path segment, or `{ reason: 'format' }` when `name`'s extension
 *   cannot survive the grammar.
 */
export function remoteNameFor(
  name: string,
  disambiguator: () => string = defaultDisambiguator
): string | { reason: 'format' } {
  const dotIndex = name.lastIndexOf('.');
  if (dotIndex === -1) {
    return { reason: 'format' };
  }

  const base = name.slice(0, dotIndex);
  const extension = name.slice(dotIndex + 1);
  if (extension.length === 0 || !/^[a-zA-Z]+$/.test(extension)) {
    return { reason: 'format' };
  }

  const reducedBase = reduceToAlnum(base);
  const reducedToken = reduceToAlnum(disambiguator());

  return `${reducedBase}${reducedToken}.${extension.toLowerCase()}`;
}

/**
 * Builds OP-1's attachment join key — the FULL S3 key `` `maps/${graphId}/${remoteFileName}` ``
 * (T086; contracts/backend-usage.md "OP-1 request grammar"; implementation-details.md:191, "full
 * S3 key") — from an already-uploaded attachment's BARE `SentAttachment.remoteFileName`
 * (`./api.ts`'s `uploadAttachment`, T076/T077's corrected OP-2 return value) and the chat-graph id
 * it was uploaded into.
 *
 * ONE FIELD, TWO REQUIRED WIRE FORMS — the reason this function exists at all
 * (decisions-log.md "T077"/"T086"): `SentAttachment.remoteFileName` is a single stored value, but
 * the backend expects it in two INCOMPATIBLE shapes depending which endpoint reads it:
 *
 * - OP-1 (`POST .../aws-claude-tools.php`) needs THIS function's output, the graphId-prefixed
 *   full S3 key. Live-confirmed (T086): the bare form does not error — the backend simply never
 *   resolves it, so the model silently never sees the file and the member gets a confident answer
 *   that ignored their attachment, with no observable symptom beyond that.
 * - OP-6/OP-7 (`persistAttachmentReference`/`removeAttachmentReference`, `./api.ts`) need the
 *   OPPOSITE, BARE form. Live-confirmed (T077, staging graph `q4gwn`): the prefixed form is
 *   REJECTED there with `400 InvalidInputData`.
 *
 * `SentAttachment.remoteFileName` therefore STAYS bare everywhere it is stored (on a
 * `UserMessage`, and everywhere OP-6/OP-7 read it) — this function is the ONLY place the prefixed
 * form is ever constructed, and it is called exclusively at the OP-1 wire boundary
 * (`context.svelte.ts`'s `#runTurn`, via its own `#resolveWireAttachments` step), never inside
 * `uploadAttachment`'s own return statement: doing it there would silently regress OP-6/OP-7,
 * which read that exact same stored value — the one-line "fix" that looks right and undoes a
 * finding that cost a live investigation to make.
 *
 * NO percent-encoding of either segment: this is a JSON body VALUE (an S3 object key), not a URL
 * path segment — contrast `uploadAttachment`'s own OP-2 endpoint construction (`./api.ts`), which
 * percent-encodes deliberately because that IS a URL path. Applying that same idiom here would
 * corrupt the key with literal `%2F`-etc. escape sequences the backend does not decode back.
 *
 * Pure and total: a plain string join, never validates or normalizes either argument — both are
 * already-trusted values by the time a caller has them (a resolved chat-graph id; an
 * already-uploaded attachment's own derived name).
 *
 * @param graphId - the chat graph the attachment was uploaded into (the SAME id passed to
 *   `uploadAttachment`'s own OP-2 call).
 * @param remoteFileName - the BARE derived name (`SentAttachment.remoteFileName`) — never an
 *   already-prefixed value; calling this on its own output would double-prefix the key.
 * @returns the OP-1 join key, `` `maps/${graphId}/${remoteFileName}` ``.
 */
export function remoteAttachmentKey(
  graphId: string,
  remoteFileName: string
): string {
  return `maps/${graphId}/${remoteFileName}`;
}
