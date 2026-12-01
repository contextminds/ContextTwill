/**
 * Wire and internal types for the document upload & ingestion feature
 * (010-document-upload-ingestion).
 *
 * Source of truth: `specs/010-document-upload-ingestion/data-model.md` (§1 client-side
 * entities, §2 display-state mapping, §3 wire-format boundaries), which this file restates
 * (never redefines), and `twill-test/contracts/php-endpoints.yaml` for the wire shapes. Folder types
 * are NOT defined here — they are reused as-is from feature 009's `$lib/library`
 * (`ParsedFolder`, `PermissionLevel`, `FolderCapabilities`); this leaf only defines the flat
 * picker-projection target (`FolderOption`).
 *
 * LEAF MODULE — zero imports (mirrors `src/lib/shell/api/id.ts` and `src/lib/library/types.ts`):
 * pure types (plus two small error-carrier classes, which need no imports either) so this file
 * stays importable from the standalone `tests/live/vitest.config.ts` and from every other
 * `src/lib/upload/*` leaf without pulling in `$lib`/`$app`.
 */

// ---------------------------------------------------------------------------
// Client-side entities (data-model.md §1)
// ---------------------------------------------------------------------------

/**
 * A calendar date in `YYYY-MM-DD` form (the `<input type="date">` value format).
 *
 * A documented alias, not a runtime-branded type — nothing in this leaf enforces the format
 * at the type level (the same "deliberately loose" posture as `WorkspaceRole` in
 * `src/lib/shell/api/types.ts`). `./dates.ts` is the sole producer/validator of values with
 * this shape: filename-pattern / `File.lastModified` / today-fallback detection, and the
 * UTC-midnight epoch-seconds serialization boundary for `ingest_doc.php`'s `docCreatedDate`
 * (see `docCreatedDate asymmetry` below). Consumers must never treat an arbitrary `string` as
 * interchangeable with this type without going through `dates.ts`.
 */
export type IsoDate = string;

/**
 * Where a staged file's pre-filled `IsoDate` came from — the prefill TIERS, highest priority
 * first (`../bm-docs/frontend-specification.md` FR-012-3a; `contracts/entity-dates.md` §6;
 * research.md D-004 for the three original tiers):
 *
 * - `'llm'` — `infer_doc_date.php`'s inference over the staged file's own content. Resolved
 *   ASYNCHRONOUSLY (it is a network call), so it can only ever arrive as an UPGRADE over an
 *   already-displayed synchronous tier; see `./dates.ts`'s `detectPrefillDate`.
 * - `'filename'` — a recognized date pattern in the file name.
 * - `'metadata'` — the file's own `lastModified`, when plausible.
 * - `'fallback'` — today.
 *
 * Kept per staged file so tests/UI can distinguish provenance, and reported to the backend as
 * `docCreatedDateSource` at ingest ({@link DocCreatedDateSource}); the resolved date itself is
 * always user-editable (FR-008) regardless of source.
 */
export type DateSource = 'llm' | 'filename' | 'metadata' | 'fallback';

/**
 * The `docCreatedDateSource` value sent with `ingest_doc.php`
 * (`twill-test/contracts/php-endpoints.yaml`; `contracts/entity-dates.md` §6) — the winning prefill tier,
 * or `'userEdited'` when the member changed the field themselves, which outranks every tier.
 * Recorded backend-side as `inputSource` in `itemDate` provenance metadata.
 */
export type DocCreatedDateSource = DateSource | 'userEdited';

/** The detection result backing a staged file's initial `date` (research.md D-004). */
export interface DatePrefill {
  date: IsoDate;
  source: DateSource;
}

/**
 * `components.schemas.InferredDocumentDate` — `infer_doc_date.php`'s 200 body
 * (`twill-test/contracts/php-endpoints.yaml`). BEST-EFFORT by contract: `date` is `null` whenever no
 * confident date could be produced, INCLUDING the guarded oversized/unsupported-file cases,
 * which the endpoint answers with HTTP 200 rather than an error. Fields are typed `unknown`
 * here (never trusted at the type level, the same posture as {@link MappingTaskRecord}) — the
 * fetcher validates the shape at runtime and degrades to `null` on anything unexpected.
 */
export interface InferredDocumentDate {
  date?: unknown;
  confidence?: unknown;
}

/**
 * Why a staged file was rejected at validation time (`./validate.ts`) and is excluded from
 * submission (FR-004/FR-005). `reasonKey` is an i18n message key
 * (`upload_rejected_format` | `upload_rejected_size`); `params` carries whatever
 * interpolation values that message needs (the offending extension, or the byte limit and the
 * file's own size) — left as a loose bag since it is purely a Paraglide interpolation payload,
 * never programmatically inspected.
 */
export interface StagedRejection {
  reasonKey: string;
  params?: Record<string, unknown>;
}

/**
 * One file the member has selected but not yet submitted (spec "Staged file"; data-model.md
 * §1). Memory-only — never persisted; `confirm()` reads `file`/`date`/rejection state off this
 * row to build an `ActiveUpload`.
 *
 * Invariant: `rejection !== null` rows are excluded from submission and are individually
 * removable, exactly like valid rows (data-model.md "Validation rules").
 */
export interface StagedFile {
  /** Monotonic counter id, unique within the session (never `Date.now()`/random — research.md D-010). */
  localId: string;
  /** The browser file handle; submitted verbatim as the multipart `file` field. */
  file: File;
  /** `file.name` — displayed, and the basis for the document name ingest sees. */
  name: string;
  /** `file.size`, checked against the 19 MB acceptance boundary (`./validate.ts`). */
  sizeBytes: number;
  /** The member's current (editable) per-file creation date; initialized from `prefill.date`. */
  date: IsoDate;
  /**
   * The detection result `date` currently reflects. Initialized from the SYNCHRONOUS tiers
   * (`filename` → `metadata` → `fallback`) at stage time and upgraded in place to
   * `source: 'llm'` if `infer_doc_date.php` later returns a date and {@link dateEdited} is still
   * false (FR-012-3a). Never rewritten by a member edit — that is what `dateEdited` records.
   */
  prefill: DatePrefill;
  /**
   * True while the asynchronous `llm` tier's `infer_doc_date.php` call is in flight for this row
   * (FR-012-3a: "while inference is in flight the field shows a pending affordance"). Always
   * ends up false — on success, failure, timeout, and the `{"date": null}` no-result answer
   * alike, since inference is best-effort and its failure is SILENT.
   */
  datePending: boolean;
  /**
   * True once the member has edited this row's date themselves. Two consequences (FR-012-3a):
   * a late-arriving inference result must NOT overwrite the member's own value, and the ingest
   * request reports `docCreatedDateSource: 'userEdited'` instead of the winning tier.
   */
  dateEdited: boolean;
  /** Non-null ⇒ this row renders as rejected and is never submitted. */
  rejection: StagedRejection | null;
}

/**
 * Local (client-observed) reasons an ingest request never reached `queued` (FR-017): a
 * network-level failure, a mid-call session expiry (`SessionExpiredError` from `authFetch`),
 * a non-2xx server response, or `'cancelled'` — the member cancelled the upload, whether it
 * was still waiting its turn or already in flight. Rendered via the
 * `upload_failure_network|session|server|cancelled` i18n keys — never the raw transport detail.
 */
export type LocalFailureKind = 'network' | 'session' | 'server' | 'cancelled';

/**
 * `ActiveUpload`'s local lifecycle (data-model.md §1/§2) — distinct from the backend-owned
 * `TrackedTask.state` it eventually joins to. Uploads are sent one at a time, oldest
 * confirmed date first: `'pending'` is a confirmed row still waiting its turn in that serial
 * queue (nothing sent yet); `'uploading'` is the local transfer in flight; `'queued'` means
 * `ingest_doc.php` responded 2xx (a `taskId` now exists to join on); `'local-failed'` means
 * the request itself never succeeded (see `LocalFailureKind`).
 */
export type ActiveUploadPhase =
  'pending' | 'uploading' | 'queued' | 'local-failed';

/**
 * One submitted file for the current session, from confirm until the session ends
 * (data-model.md §1) — drives the "Current uploads" section. Session-scoped only: gone after
 * reload by design (spec Clarifications 2026-07-10 — a transfer aborted by reload/close leaves
 * no artifact anywhere).
 */
export interface ActiveUpload {
  /** Carried over from the staged entry this upload was confirmed from. */
  localId: string;
  /** The workspace this upload belongs to; the store is keyed per workspace. */
  workspaceId: string;
  /** Shown while no `TrackedTask` is joined yet (before/without a `taskId`). */
  documentName: string;
  /** The confirmed per-file date; serialized to epoch seconds on submit (`./dates.ts`, §3). */
  date: IsoDate;
  /**
   * Where {@link date} came from, frozen at confirm time and sent as `ingest_doc.php`'s
   * `docCreatedDateSource` (`contracts/entity-dates.md` §6): the staged row's winning prefill
   * tier, or `'userEdited'` when the member had changed the field. Carried on the row (not
   * re-derived at submit time) so a session-scoped Retry reports the same provenance the
   * original submission did.
   */
  dateSource: DocCreatedDateSource;
  /** The picker's selection at confirm time; `null` = unassigned (FR-007), omitted on the wire. */
  folderId: string | null;
  /** Retained for session-scoped Retry (research.md D-002); never persisted across reload. */
  file: File;
  phase: ActiveUploadPhase;
  /** Set once `ingest_doc.php` responds 2xx; joins this entry to its `TrackedTask`. */
  taskId: string | null;
  /** Attachment-path ingests only — PDF and Office (wire: `AttachmentIngestResponse`); `null` for text/markdown uploads. */
  graphId: string | null;
  /** Set when `phase === 'local-failed'` (FR-017); the rendered failure reason. */
  localFailure: { kind: LocalFailureKind } | null;
}

/**
 * `mapping-tasks.php` queue-record state (php-endpoints.yaml `MappingTaskRecord.state` enum).
 * `./parse.ts` throws on any other string — an unrecognized state is contract drift, never
 * smoothed over (data-model.md §3).
 */
export type MappingTaskState =
  'pending' | 'in_progress' | 'completed' | 'failed';

/**
 * A parsed `MappingTaskRecord` (`./parse.ts`) — the backend-owned truth this feature polls
 * (data-model.md §1). Drives both live processing state (joined to an `ActiveUpload` by
 * `taskId`) and history rows; the frontend never invents a transition the wire didn't show.
 */
export interface TrackedTask {
  taskId: string;
  state: MappingTaskState;
  /** When the queue record was created (wire: ISO 8601 UTC string, parsed to `Date`). */
  dateUploaded: Date;
  /** `null` until processing starts. */
  startedAt: Date | null;
  /** `null` until completion or terminal failure; set on either. */
  finishedAt: Date | null;
  graphId: string | null;
  /** Stored attachment filename — the display fallback below `documentName`. */
  filename: string | null;
  /** Original document name — the preferred display name (`documentName` → `filename` → `taskId`). */
  documentName: string | null;
  /**
   * Original creation date **as a string**, outbound from the listing — display only. Never
   * round-tripped into the epoch-seconds `docCreatedDate` ingest input (see "docCreatedDate
   * asymmetry" below).
   */
  docCreatedDate: string | null;
}

/** The workspace upload-history listing window (research.md D-005). */
export interface HistoryWindow {
  /** Fixed windows only — `mapping-tasks.php` has no offset paging. */
  size: 50 | 1000;
  /** Listing order preserved verbatim (backend returns newest first — FR-014; never re-sorted). */
  entries: TrackedTask[];
  /** `true` once `entries.length < size` after a fetch, or `size === 1000`; hides "Show more". */
  exhausted: boolean;
}

/**
 * The five member-visible processing states (spec FR-009) — the target of the
 * (local phase × queue state) derivation in `./presentation.ts` (data-model.md §2). The
 * frontend renders exactly these values; it never invents a sixth.
 */
export type ProcessingState =
  'uploading' | 'waiting' | 'processing' | 'processed' | 'failed';

/**
 * The eligible-folder picker projection target (data-model.md §1 "Eligible folder option").
 * Produced by `./folders.ts` from feature 009's `[ParsedFolder, PermissionLevel[]]` tuples
 * (`$lib/library`) — the folder tuple/permission types themselves are 009's and are reused
 * here, never redefined (and never imported by this leaf module).
 */
export interface FolderOption {
  /** `ParsedFolder.id` (already `normalizeId`-normalized by 009's parser). */
  id: string;
  /** `ParsedFolder.name`; the picker sorts these alphabetically (research.md D-007). */
  name: string;
}

// ---------------------------------------------------------------------------
// Wire shapes (raw, as received — data-model.md §3)
// ---------------------------------------------------------------------------

/**
 * `components.schemas.MappingTaskRecord` — one raw `mapping-tasks.php` listing record,
 * exactly as it arrives over the wire, before `./parse.ts` validates it. `taskId`/`state`/
 * `dateUploaded` are required by php-endpoints.yaml but modeled here as `unknown` (never
 * trusted at the type level, matching `Folder.id`'s precedent in `src/lib/library/types.ts`)
 * — `./parse.ts` checks presence/format at runtime and throws on drift, most notably an
 * unrecognized `state` string (contract drift, not silently ignored). The remaining fields are
 * nullable/optional on the wire and are likewise left `unknown` here for the same reason.
 */
export interface MappingTaskRecord {
  taskId: unknown;
  state: unknown;
  dateUploaded: unknown;
  startedAt?: unknown;
  finishedAt?: unknown;
  graphId?: unknown;
  filename?: unknown;
  documentName?: unknown;
  docCreatedDate?: unknown;
}

/** `components.schemas.MappingTaskList` — the raw `mapping-tasks.php` 200 body. */
export interface MappingTaskList {
  /** Echoes the request's `scope` param verbatim. */
  scope: string;
  count: number;
  tasks: MappingTaskRecord[];
}

/**
 * `components.schemas.TextIngestResponse` — `ingest_doc.php`'s 200 body for the plain-text/
 * Markdown ingestion path.
 */
export interface TextIngestResponse {
  /** Shared queue id, pollable via `mapping-result.php` and joinable to a `TrackedTask`. */
  taskId: string;
}

/**
 * `ingest_doc.php`'s 200 body for the ATTACHMENT path: PDF and Office (Word, Excel,
 * PowerPoint) uploads, which create a graph and upload the source as an attachment
 * before mapping (php-endpoints.yaml names this schema `PdfIngestResponse`). The presence
 * of `graphId` (absent on `TextIngestResponse`) is the sole discriminator `./parse.ts` uses
 * to resolve `IngestResponse` — never the local file extension (data-model.md §3).
 */
export interface AttachmentIngestResponse {
  taskId: string;
  /** Newly-created graph id/name — kept for attachment-path ingests only; never shown to the member. */
  graphId: string;
  /** Backend file URL for the uploaded attachment; unused by this feature. */
  accessibleUrl: string;
}

/**
 * `ingest_doc.php`'s 200-response union, discriminated by `graphId` presence
 * (`'graphId' in response`) rather than by the local file extension (data-model.md §3).
 */
export type IngestResponse = TextIngestResponse | AttachmentIngestResponse;

/**
 * `components.schemas.MappingWaiting` — one `mapping-result.php` union member: the task is
 * still queued/running with no result file yet. php-endpoints.yaml marks both `state` and
 * `message` required; `message` is modeled as optional here for defensive parsing since this
 * feature only ever reads this variant to conclude "not a failure yet" (data-model.md §3) and
 * never depends on `message`'s presence.
 */
export interface MappingWaiting {
  state: 'waiting';
  message?: string;
}

/**
 * `components.schemas.MappingFailed` — one `mapping-result.php` union member: a terminal
 * failure with an optional reason. `error` is the ONLY failure-reason source this feature
 * extracts (research.md D-006, `./parse.ts` reason extraction); absent ⇒ "no reason
 * available", never treated as a parse error.
 */
export interface MappingFailed {
  state: 'failed';
  error?: string;
}

/**
 * `components.schemas.MappingResultFile` — the completed result-file shape
 * (`additionalProperties: true` on the wire; modeled loosely per data-model.md §3). This
 * feature reads only `state` (`'error' | 'timeout'` ⇒ a possible terminal failure) and `error`
 * when present — every other field is ignored.
 */
export interface MappingResultFile {
  state?: 'inProgress' | 'finished' | 'error' | 'timeout';
  progress?: number;
  error?: unknown;
  [key: string]: unknown;
}

/** `components.schemas.JsonValue` — arbitrary JSON; the union's catch-all member. */
export type JsonValue =
  string | number | boolean | null | JsonValue[] | { [key: string]: JsonValue };

/**
 * `mapping-result.php`'s full 200-response union (data-model.md §3). `./parse.ts` extracts
 * only a failure reason (`MappingFailed.error`, or a terminal `MappingResultFile`'s `error`
 * when present) — every other shape resolves to "no reason available" (`null`).
 */
export type MappingResult =
  MappingWaiting | MappingFailed | MappingResultFile | JsonValue;

// ---------------------------------------------------------------------------
// Error carriers (data-model.md §3)
// ---------------------------------------------------------------------------

/**
 * `components.schemas.ErrorObject` — the JSON error envelope `mapping-tasks.php` and
 * `mapping-result.php` return on most non-2xx responses (never `ingest_doc.php`, which is
 * plain text — see `PlainTextError`). All fields optional / `additionalProperties: true` on
 * the wire.
 */
export interface ErrorObject {
  error?: string;
  details?: string;
  message?: string;
  [key: string]: unknown;
}

/**
 * Carrier for the plain-text error bodies `ingest_doc.php` returns on 400/401/500
 * (`components.responses.PlainTextError` — "some PHP endpoints set JSON headers before
 * emitting plain text", php-endpoints.yaml) and `mapping-tasks.php`'s 401. `./api.ts` never
 * calls `.json()` on these responses; it wraps the raw body in this carrier instead.
 *
 * `status` is the HTTP status code; `text` is the raw (untrusted) response body, kept for
 * diagnostics only — never rendered to the member verbatim (their local-failure category is a
 * static i18n key; see `LocalFailureKind`).
 */
export class PlainTextError extends Error {
  readonly status: number;
  readonly text: string;

  constructor(status: number, text: string) {
    super(`Plain-text error response (status ${status})`);
    this.name = 'PlainTextError';
    this.status = status;
    this.text = text;
  }
}
