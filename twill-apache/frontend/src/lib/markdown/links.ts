/**
 * Classifies a raw markdown-link href for the AI assistant's renderer (feature 011) into one of
 * three buckets so the caller (`tokenize.ts`, T010) can decide how to render it: an item-detail
 * reference, an ordinary external anchor, or inert plain text. Mirrors the house posture already
 * established by `src/lib/item-detail/source.ts`: match directly against the RAW string with
 * prefix checks — never `new URL()`, `decodeURIComponent`, or any other normalization.
 *
 * This matters because real wire hrefs (research.md D-009; `contracts/backend-usage.md` "Item
 * reference hrefs") carry percent-encoding that is heavy and LOSSY to touch: `%26`, `%3A`, `%27`,
 * `%E2%80%93`, `%C3%A1`, and decisively `%2F` — an encoded slash *inside* the opaque item-name
 * segment (`…EUR%2FCZK…`). Decoding and re-encoding would corrupt the URI. `classifyHref` never
 * calls a decode/normalize primitive and never returns a modified copy of its input — only a
 * classification tag — so the caller can carry the identical string through to
 * `itemRef.uri`/`link.href` byte-for-byte (D-009's verbatim-passthrough requirement).
 *
 * LEAF MODULE — zero imports (no `$lib`/`$app`, no imports at all): stays importable from the
 * standalone `tests/live/vitest.config.ts` (no SvelteKit runtime, no `$lib`/`$app` resolution),
 * mirroring `src/lib/item-detail/source.ts` and `src/lib/dashboard/parse.ts` (AGENTS.md
 * "Leaf-module rule").
 */

/**
 * The exact, case-sensitive literal prefix that marks an inline link as an item reference
 * (research.md D-009: scheme is `http`, not `https` — matched literally, not inferred). The
 * trailing `/` closes the host-boundary hole by construction: `http://rknown.com.evil.com/...`
 * does not start with this string (the character at this prefix's last index is `.`, not `/`), so
 * a suffix-spoofed host can never be misread as the trusted `rknown.com` host.
 */
const ITEM_HREF_PREFIX = 'http://rknown.com/';

/**
 * Case-sensitive scheme prefixes that make an href an ordinary external link once it has already
 * failed the item-reference check above (D-011 "scheme allowlist for the residual sink"; mirrors
 * `contracts/backend-usage.md` "Item reference hrefs"). Every other scheme (`javascript:`,
 * `data:`, ...) and every scheme-less or relative href is left unmatched here and therefore falls
 * through `classifyHref` to `'unsafe'` — the 3-value return type has no fourth bucket to put it
 * in.
 */
const EXTERNAL_HREF_PREFIXES = ['https://', 'http://', 'mailto:'] as const;

/**
 * Classifies a raw, untouched markdown-link `href` for rendering:
 *
 * - `'item'` — starts with the exact, case-sensitive {@link ITEM_HREF_PREFIX}. The caller hands
 *   this href to the 006 item-detail panel verbatim as `itemUri` (D-009, D-020) — never decoded.
 * - `'external'` — starts with one of {@link EXTERNAL_HREF_PREFIXES} and is not an item
 *   reference; renders as an ordinary external anchor (D-011).
 * - `'unsafe'` — the catch-all: `javascript:`, `data:`, any other scheme, a scheme-less or
 *   relative href (`/foo`, `foo/bar`), the empty string, an href with a leading whitespace or
 *   control character, or (see below) a case-only variant of the protected item host. Renders as
 *   inert plain text, never a live link (D-011's "anything else" branch).
 *
 * Matching is case-SENSITIVE throughout — no `i` flag, no `.toLowerCase()` of the whole input —
 * mirroring `src/lib/item-detail/source.ts`'s regex posture (no live evidence the model ever
 * emits an uppercase scheme or host). One narrow exception folds case deliberately: an `http://`
 * href whose scheme-plus-host segment case-INsensitively equals the protected `rknown.com` item
 * host, but is not a byte-exact match, is classified `'unsafe'` rather than falling through to
 * `'external'`. Ordinary DNS is case-insensitive, so such an href would still resolve to the very
 * host {@link ITEM_HREF_PREFIX} exists to intercept; letting it through as an ordinary anchor
 * would produce a real, navigable link to the internal item namespace, which D-009 requires must
 * never happen. A genuinely different host such as `rknown.com.evil.com` is unaffected by this
 * check (it fails the comparison at a later character) and is classified normally.
 *
 * A control character occurring AFTER an already-matched item prefix does not disqualify the
 * match — `classifyHref` classifies only; it never validates what follows a matched prefix (the
 * opaque item-name segment is not this function's concern).
 *
 * Total and synchronous: never throws, for any string input, including the empty string.
 *
 * @param href - the raw href captured from a markdown inline link, exactly as it arrived on the
 *   wire — never decoded, re-encoded, or otherwise normalized before this call.
 * @returns the href's classification; always exactly one of the three literal values.
 */
export function classifyHref(href: string): 'item' | 'external' | 'unsafe' {
  if (href.startsWith(ITEM_HREF_PREFIX)) {
    return 'item';
  }

  if (
    href.slice(0, ITEM_HREF_PREFIX.length).toLowerCase() === ITEM_HREF_PREFIX
  ) {
    return 'unsafe';
  }

  if (EXTERNAL_HREF_PREFIXES.some((prefix) => href.startsWith(prefix))) {
    return 'external';
  }

  return 'unsafe';
}
