/**
 * Guards and rebuilds a note's source-document URL for the item detail sidebar (feature 006).
 * A node note's ONLY channel to its source document is `srcDocument.url` inside
 * `note.value.metadata[]` (research.md D-001) — an ABSOLUTE URL naming the responding backend
 * host (`https://<host>/api/graphs/{graphId}/files/{fileName}`, contracts/backend-usage.md wire
 * quirk 5). This module never follows that URL verbatim: it validates it against the OP-3
 * pattern, extracts `{graphId, fileName}`, and rebuilds the RELATIVE same-origin path the app
 * actually requests through `authFetch` — so the bearer token is sent, the dev/preview `/api`
 * proxy is respected, and the app never navigates to an arbitrary host taken from response data
 * (research.md D-008; contracts/backend-usage.md OP-3, `GET|HEAD
 * /api/graphs/{graphId}/files/{fileName}`).
 *
 * LEAF MODULE — zero `$lib`/`$app` imports (this file has no imports at all): stays importable
 * from the standalone `tests/live/vitest.config.ts` (no SvelteKit runtime, no `$lib`/`$app`
 * resolution), mirroring `src/lib/dashboard/parse.ts` (AGENTS.md "Leaf-module rule"). Deliberately
 * does not depend on `./types` either — this guard takes and returns plain values; `./parse.ts`
 * (T009) is what combines its `{graphId, fileName}` result with the metadata's own `name` field
 * into the full `SourceDocument` (data-model.md §2).
 */

/**
 * Matches an absolute `srcDocument.url` of the shape
 * `{scheme}://{any-host}/api/graphs/{graphId}/files/{fileName}` and captures `graphId` and
 * `fileName`. The host segment (`[^/]+`) intentionally matches ANY host — the host itself is
 * discarded, never trusted (research.md D-008). The `fileName` segment excludes `?`/`#`, so a
 * trailing query string or fragment makes the whole URL fail to match, per
 * contracts/backend-usage.md OP-3.
 */
const SOURCE_URL_PATTERN =
  /^https?:\/\/[^/]+\/api\/graphs\/([^/]+)\/files\/([^/?#]+)$/;

/**
 * Validates a note's `srcDocument.url` value against the pattern
 * `^https?://[^/]+/api/graphs/([^/]+)/files/([^/?#]+)$` (contracts/backend-usage.md OP-3,
 * `GET|HEAD /api/graphs/{graphId}/files/{fileName}`; research.md D-008) and, on a match, rebuilds
 * the file location as a RELATIVE same-origin path — never the URL's own host. Returns `null` for
 * any non-matching input, including an empty string, `null`, or `undefined`: callers treat that as
 * the disabled-source-link path (FR-011).
 *
 * @param url - the raw `srcDocument.url` value read from a note's parsed metadata entry, or its
 *   absence (`null`/`undefined`) when the note carries no source document (research.md D-001).
 * @returns `{graphId, fileName, path}` where `path` is `/api/graphs/{graphId}/files/{fileName}`,
 *   built ONLY from the captured `{graphId, fileName}` — never from the input's own host, so the
 *   app never navigates to a host taken from response data — or `null` when `url` does not match
 *   the OP-3 shape.
 */
export function parseSourceUrl(
  url: string | null | undefined
): { graphId: string; fileName: string; path: string } | null {
  if (!url) {
    return null;
  }

  const match = SOURCE_URL_PATTERN.exec(url);
  if (!match) {
    return null;
  }

  const [, graphId, fileName] = match;

  return {
    graphId,
    fileName,
    path: `/api/graphs/${graphId}/files/${fileName}`
  };
}
