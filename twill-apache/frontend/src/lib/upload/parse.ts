/**
 * Wire-to-internal parsers for the document upload & ingestion feature
 * (010-document-upload-ingestion) — normative behavior in
 * `specs/010-document-upload-ingestion/contracts/backend-usage.md` §1-3 (`ingest_doc.php`
 * response 200, `mapping-tasks.php` listing, `mapping-result.php` failure lookup) and
 * `data-model.md` §2-3 ("Display-state mapping" / "Wire-format boundaries").
 *
 * LEAF MODULE — imports ONLY `./types` (type-only), mirroring `src/lib/shell/api/parse.ts`:
 * no `$lib`/`$app` imports, so this file stays importable from the standalone
 * `tests/live/vitest.config.ts` and from every other `src/lib/upload/*` leaf.
 *
 * SCOPE: `parseIngestResponse` (US1) plus `parseMappingTasks` and `extractFailureReason`
 * (US2, T037) — all three are exported here, still importing only `./types`.
 */

import type { IngestResponse, MappingTaskState, TrackedTask } from './types';

/**
 * Parses a raw `ingest_doc.php` 200 response body into the internal `IngestResponse` union,
 * discriminating by `graphId` PRESENCE — never by any local file-extension hint
 * (`data-model.md` §3, `contracts/backend-usage.md` §1): present ⇒ `AttachmentIngestResponse
 * {taskId, graphId, accessibleUrl}` (PDF and Office uploads); absent ⇒ `TextIngestResponse {taskId}`.
 *
 * `taskId` is required on both union members and validated here: missing, non-string, or
 * blank (whitespace-only) throws, since a response without a usable `taskId` cannot be joined
 * to its queue record — contract drift, never silently smoothed over.
 *
 * @throws {Error} when `json` is not a non-null, non-array object, or when `taskId` is
 *   missing, not a string, or blank.
 */
export function parseIngestResponse(json: unknown): IngestResponse {
  if (typeof json !== 'object' || json === null || Array.isArray(json)) {
    throw new Error(
      'parseIngestResponse: expected a JSON object response from ingest_doc.php'
    );
  }

  const value = json as Record<string, unknown>;

  if (typeof value.taskId !== 'string' || value.taskId.trim() === '') {
    throw new Error(
      'parseIngestResponse: missing or blank "taskId" in ingest_doc.php response'
    );
  }

  if ('graphId' in value) {
    return {
      taskId: value.taskId,
      graphId: String(value.graphId),
      accessibleUrl: String(value.accessibleUrl)
    };
  }

  return { taskId: value.taskId };
}

// ---------------------------------------------------------------------------
// US2 — parseMappingTasks (mapping-tasks.php) + extractFailureReason
// (mapping-result.php). Normative: contracts/backend-usage.md §2-3, data-model.md §2-3.
// ---------------------------------------------------------------------------

const MAPPING_TASK_STATES: readonly MappingTaskState[] = [
  'pending',
  'in_progress',
  'completed',
  'failed'
];

function isMappingTaskState(value: unknown): value is MappingTaskState {
  return (
    typeof value === 'string' &&
    (MAPPING_TASK_STATES as readonly string[]).includes(value)
  );
}

/** Parses a required ISO 8601 wire date string into a `Date`; throws on anything else. */
function parseRequiredDate(value: unknown, field: string): Date {
  if (typeof value !== 'string' || value.trim() === '') {
    throw new Error(
      `parseMappingTasks: missing or invalid "${field}" in MappingTaskRecord`
    );
  }
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    throw new Error(
      `parseMappingTasks: invalid "${field}" date value in MappingTaskRecord: ${value}`
    );
  }
  return date;
}

/** Parses a nullable ISO 8601 wire date string (`startedAt`/`finishedAt`) — absent/`null` ⇒ `null`. */
function parseNullableDate(value: unknown, field: string): Date | null {
  if (value === null || value === undefined) {
    return null;
  }
  if (typeof value !== 'string') {
    throw new Error(
      `parseMappingTasks: invalid "${field}" date value in MappingTaskRecord`
    );
  }
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    throw new Error(
      `parseMappingTasks: invalid "${field}" date value in MappingTaskRecord: ${value}`
    );
  }
  return date;
}

/** Loosely parses a nullable wire string field (`graphId`/`filename`/`documentName`/`docCreatedDate`): anything not a `string` becomes `null` rather than throwing. */
function parseNullableString(value: unknown): string | null {
  return typeof value === 'string' ? value : null;
}

/**
 * Parses one raw `MappingTaskRecord` into a `TrackedTask` (data-model.md §1 "TrackedTask",
 * §3 "docCreatedDate asymmetry" — `docCreatedDate` stays a `string | null`, never a `Date`).
 *
 * @throws {Error} when `record` is not a non-null, non-array object, when `taskId` is missing/
 *   blank, when `state` is not one of the four known `MappingTaskState` values (contract drift
 *   — mirrors `parseIngestResponse`'s drift-throw idiom, never silently smoothed over), or when
 *   `dateUploaded` is missing/unparseable.
 */
function parseMappingTaskRecord(record: unknown): TrackedTask {
  if (typeof record !== 'object' || record === null || Array.isArray(record)) {
    throw new Error(
      'parseMappingTasks: expected a MappingTaskRecord object in the tasks list'
    );
  }

  const value = record as Record<string, unknown>;

  if (typeof value.taskId !== 'string' || value.taskId.trim() === '') {
    throw new Error(
      'parseMappingTasks: missing or blank "taskId" in MappingTaskRecord'
    );
  }

  if (!isMappingTaskState(value.state)) {
    throw new Error(
      `parseMappingTasks: unrecognized "state" value in MappingTaskRecord: ${String(value.state)}`
    );
  }

  return {
    taskId: value.taskId,
    state: value.state,
    dateUploaded: parseRequiredDate(value.dateUploaded, 'dateUploaded'),
    startedAt: parseNullableDate(value.startedAt, 'startedAt'),
    finishedAt: parseNullableDate(value.finishedAt, 'finishedAt'),
    graphId: parseNullableString(value.graphId),
    filename: parseNullableString(value.filename),
    documentName: parseNullableString(value.documentName),
    docCreatedDate: parseNullableString(value.docCreatedDate)
  };
}

/**
 * Parses a raw `mapping-tasks.php` 200 body into `TrackedTask[]`, preserving listing order
 * (newest first — FR-014; never re-sorted here). Accepts either the documented
 * `MappingTaskList { scope, count, tasks }` wrapper or a bare `tasks` array (defensive
 * tolerance — contracts/backend-usage.md §2).
 *
 * @throws {Error} when `json` is neither a bare array nor an object with an array `tasks`
 *   field, or when any individual record fails `parseMappingTaskRecord` (contract drift).
 */
export function parseMappingTasks(json: unknown): TrackedTask[] {
  let records: unknown[];

  if (Array.isArray(json)) {
    records = json;
  } else if (
    typeof json === 'object' &&
    json !== null &&
    Array.isArray((json as Record<string, unknown>).tasks)
  ) {
    records = (json as Record<string, unknown>).tasks as unknown[];
  } else {
    throw new Error(
      'parseMappingTasks: expected a MappingTaskList wrapper or a bare tasks array'
    );
  }

  return records.map(parseMappingTaskRecord);
}

/**
 * Derives a non-empty string reason from a raw `error` value of unknown shape (php-endpoints.yaml
 * `JsonValue` — per FR-010/review regression, `MappingResultFile.error` is not guaranteed to be a
 * bare string): a `string` passes through unchanged; a non-null OBJECT prefers its own `.message`
 * when that's a non-empty string, else falls back to a `JSON.stringify` of the whole object (still
 * a non-empty, human-inspectable reason rather than silently dropping the structured detail);
 * anything else (`null`/`undefined`/a number/boolean/array-without-message-shape handled by the
 * stringify fallback) resolves to `null` ("no reason available").
 */
function deriveErrorReason(error: unknown): string | null {
  if (typeof error === 'string') {
    return error;
  }

  if (typeof error === 'object' && error !== null) {
    const message = (error as Record<string, unknown>).message;
    if (typeof message === 'string' && message.trim() !== '') {
      return message;
    }

    try {
      return JSON.stringify(error);
    } catch {
      return null;
    }
  }

  return null;
}

/**
 * Extracts a human-readable failure reason from a raw `mapping-result.php` 200 body
 * (contracts/backend-usage.md §3, data-model.md §3 "mapping-result.php union") — the ONLY
 * thing this feature reads off that endpoint (research.md D-006), never a state driver.
 *
 * Resolves `MappingFailed.error` when `state === 'failed'`, or a terminal result-file's
 * `error` when `state` is `'error'` or `'timeout'`; every other shape (including
 * `MappingWaiting`, non-terminal/finished result files, and arbitrary JSON) resolves to
 * `null` ("no reason available"). `error` itself may be a bare string OR a structured
 * `JsonValue` object (php-endpoints.yaml) — {@link deriveErrorReason} normalizes either shape
 * into a single non-empty string; `null`/absent `error` still resolves to `null`, unchanged.
 *
 * Never throws on shape — this is a best-effort lookup, not a contract boundary: malformed or
 * unexpected `json` (including `null`, arrays, and scalars) simply resolves to `null`.
 */
export function extractFailureReason(json: unknown): string | null {
  if (typeof json !== 'object' || json === null || Array.isArray(json)) {
    return null;
  }

  const value = json as Record<string, unknown>;

  if (
    value.state === 'failed' ||
    value.state === 'error' ||
    value.state === 'timeout'
  ) {
    return deriveErrorReason(value.error);
  }

  return null;
}
