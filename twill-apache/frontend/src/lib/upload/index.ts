/**
 * Public surface of the document upload & ingestion feature
 * (010-document-upload-ingestion).
 *
 * This barrel is the ONLY sanctioned import path for code outside
 * `src/lib/upload/**` — route files and `src/lib/components/upload/**` must
 * import from `$lib/upload`, never reach into `./types`, `./validate`,
 * `./dates`, `./parse`, `./presentation`, `./folders`, `./api`, or
 * `./context/index.svelte` directly (mirrors `$lib/library`, `$lib/admin`,
 * `$lib/shell`).
 *
 * Later tasks EXTEND this file (never replace it) as each module lands:
 * - `./types` — client entities and wire shapes (`StagedFile`, `ActiveUpload`,
 *   `TrackedTask`, the `ProcessingState` display union, ingest response union,
 *   `MappingTaskRecord`, the `mapping-result` union). `ProcessingState` is re-exported
 *   below (T023, `StatusChip.svelte`'s prop type); the remaining entities are re-exported
 *   as the components/tests that need them land.
 * - `./validate` — acceptance checks (extension allowlist, 19 MB cap).
 * - `./dates` — pre-fill date detection and the ISO ⇄ epoch-seconds boundary.
 * - `./parse` — wire JSON → typed unions.
 * - `./presentation` — (local phase × queue state) → display state, duration.
 * - `./folders` — the eligible-picker projection over feature 009's reused
 *   `$lib/library` folder client (`getFolders`, `deriveFolderCapabilities`,
 *   `canAddToFolder`) — 010 owns no folders module of its own.
 * - `./api` — `ingestDocument`, `listMappingTasks`, `getMappingResult`.
 */

export { upload } from './context/index.svelte';
export type { ProcessingState } from './types';
export type { ActiveUpload } from './types';
export type { StagedFile, StagedRejection } from './types';
// FR-012-3a / ../bm-docs/contracts/entity-dates.md §6 — the prefill tiers and the
// `docCreatedDateSource` value derived from them.
export type { DatePrefill, DateSource, DocCreatedDateSource } from './types';
export type { LocalFailureKind } from './types';
export { activeUploadDisplayState } from './presentation';
export { trackedTaskDisplayState } from './presentation';
export { historyRowDuration } from './presentation';
export { ACCEPTED_EXTENSIONS, MAX_FILE_SIZE_BYTES } from './validate';
export { parseMappingTasks, extractFailureReason } from './parse';
export { toEligibleFolderOptions } from './folders';
export type { FolderOption } from './types';
export type { HistoryWindow, TrackedTask } from './types';
