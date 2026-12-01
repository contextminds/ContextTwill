/**
 * Staged-file acceptance boundary for the document upload & ingestion feature
 * (010-document-upload-ingestion, US1) — normative behavior in
 * specs/010-document-upload-ingestion/data-model.md ("Validation rules") and
 * specs/010-document-upload-ingestion/contracts/upload-flow.md §5 ("Test obligations").
 *
 * LEAF MODULE — imports ONLY the type-only `./types` (mirrors `src/lib/library/types.ts`'s
 * leaf precedent): this file must be importable from the standalone
 * `tests/live/vitest.config.ts` and from every other `src/lib/upload/*` leaf without pulling in
 * `$lib`/`$app`. Never throws — `validateFile` always resolves to `null` (accepted) or a
 * `StagedRejection` describing why the file is excluded from submission (FR-004/FR-005).
 */

import type { StagedRejection } from './types';

/**
 * The case-insensitive extension allowlist (data-model.md "Validation rules"), kept identical
 * to the set `ingest_doc.php` accepts: its plain-text path (`.txt`, `.md`) plus its
 * attachment path (`.pdf` and the Word/Excel/PowerPoint formats the worker converts to PDF
 * before extraction). See `../bm-docs/openspec/specs/document-upload-ingestion/spec.md`,
 * "Supported documents are prepared asynchronously for complete extraction". Order is the
 * display order used when naming the accepted set in a rejection's `params`, and the
 * `Dropzone` file-picker `accept` filter is derived from this same list.
 */
export const ACCEPTED_EXTENSIONS = [
  '.pdf',
  '.doc',
  '.docx',
  '.xls',
  '.xlsx',
  '.ppt',
  '.pptx',
  '.txt',
  '.md'
];

/**
 * The staging-time file size ceiling: 19 MiB (data-model.md "Validation rules";
 * contracts/upload-flow.md §5 — "exactly 19 MB passes, one byte over rejects"). Compared
 * inclusively against `File.size` (`sizeBytes <= MAX_FILE_SIZE_BYTES`).
 */
export const MAX_FILE_SIZE_BYTES = 19 * 1024 * 1024;

/**
 * Extracts a filename's extension (including the leading dot), lowercased for case-insensitive
 * comparison against `ACCEPTED_EXTENSIONS`. A filename with no `.` (e.g. `README`) yields `''`,
 * which never matches an entry in `ACCEPTED_EXTENSIONS`.
 */
function extensionOf(filename: string): string {
  const dotIndex = filename.lastIndexOf('.');
  return dotIndex === -1 ? '' : filename.slice(dotIndex).toLowerCase();
}

/**
 * Validates one staged `File` against the acceptance boundary (data-model.md "Validation
 * rules", evaluated at staging time, before upload — SC-002): the case-insensitive extension
 * allowlist, then the 19 MiB size ceiling. Returns `null` when the file is acceptable; otherwise
 * a `StagedRejection` whose `reasonKey` selects the i18n message and whose `params` carries that
 * message's interpolation values. Rejected files are excluded from submission but stay
 * individually removable, exactly like accepted ones (`./context.svelte.ts`'s concern, not
 * this leaf's).
 *
 * Extension is checked before size — an unsupported extension is reported even when the file is
 * also oversized (only one rejection is ever produced per file).
 */
export function validateFile(file: File): StagedRejection | null {
  const extension = extensionOf(file.name);

  if (!ACCEPTED_EXTENSIONS.includes(extension)) {
    return {
      reasonKey: 'upload_rejected_format',
      params: {
        extension,
        accepted: ACCEPTED_EXTENSIONS.join(', ')
      }
    };
  }

  if (file.size > MAX_FILE_SIZE_BYTES) {
    return {
      reasonKey: 'upload_rejected_size',
      params: {
        limit: MAX_FILE_SIZE_BYTES,
        size: file.size
      }
    };
  }

  return null;
}
