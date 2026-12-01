/**
 * Source-file resolution for the document library & folders feature
 * (009-document-library-folders) — normative behavior in
 * specs/009-document-library-folders/data-model.md ("Derived, never stored" —
 * `resolveSourceFile`), specs/009-document-library-folders/implementation-details.md
 * ("Resolving the document's source file to view", steps 1-5), and
 * specs/009-document-library-folders/research.md D-008 (oldest-`lastModified` tie-break).
 *
 * LEAF MODULE — imports ONLY `./types` (mirrors `src/lib/shell/api/id.ts`, `./tree.ts`): no
 * Paraglide, no `$lib`/`$app`.
 */

import type { DocumentFile } from './types';

/**
 * Resolves which attachment is a document's "source file" (data-model.md D-008): the first
 * file ever attached to the graph, treated as the original.
 *
 * Returns `null` for zero files ("no source file available", not a thrown error); the sole
 * file, unconditionally, for exactly one; otherwise the file with the OLDEST (numerically
 * smallest) `lastModified` epoch-millis. Ties (equal minimum `lastModified`) are broken by
 * the FIRST-encountered file in `files` order — a stable, non-mutating min-scan. Does not
 * mutate the input array (no sort-in-place, no reorder).
 */
export function resolveSourceFile(files: DocumentFile[]): DocumentFile | null {
  if (files.length === 0) {
    return null;
  }

  let oldest = files[0];
  for (let i = 1; i < files.length; i++) {
    const candidate = files[i];
    if (candidate.lastModified < oldest.lastModified) {
      oldest = candidate;
    }
  }

  return oldest;
}
