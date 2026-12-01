/**
 * Shared `/scripts/docmap-api/*` client foundation for the document upload & ingestion
 * feature (010-document-upload-ingestion) — normative semantics in
 * `specs/010-document-upload-ingestion/contracts/backend-usage.md`.
 *
 * THIS FILE STARTED AS A SKELETON (T006) laying only the shared `authFetch` session-expiry
 * posture and the error boundary every `/scripts` fetcher in this feature needs; per-endpoint
 * fetchers are layered on top by later tasks. `ingestDocument` (T021, US1) and
 * `listMappingTasks` / `getMappingResult` (T039, US2) are implemented below, all building on
 * the helpers exported here rather than re-deriving `authFetch`/error handling at each call
 * site.
 *
 * **Session-expiry posture** (the spec-009 `403` lesson — `src/lib/library/api.ts`'s
 * `SESSION_EXPIRY_STATUSES`): every `/scripts` call this feature makes goes through
 * `scriptsFetch`, which explicitly sets `authFetch`'s `sessionExpiryStatuses` to `{401}`
 * (`SCRIPTS_SESSION_EXPIRY_STATUSES`, below). `mapping-tasks.php` returns a real,
 * workspace-authorization `403` (backend-usage.md §2; php-endpoints.yaml) that must be
 * surfaced truthfully, never mistaken for session expiry.
 *
 * **Response-body shape is NOT uniform across these endpoints** (backend-usage.md §1-3):
 * `ingest_doc.php`'s 400/401/500 bodies are PLAIN TEXT (`PlainTextError`, `./types.ts`) —
 * this module never calls `.json()` on them — while `mapping-tasks.php` (403/400/405/500)
 * and `mapping-result.php` (400/404/405/500) return a JSON `ErrorObject` envelope on their
 * non-2xx responses instead (each endpoint's genuine `401` stays plain text, and stays
 * inside `{401}` so `authFetch`'s own session-expiry redirect handles it before either
 * helper below runs). `throwPlainTextError` / `throwJsonError` keep that split explicit at
 * each call site rather than papering over it with one shared error shape.
 *
 * `inferDocumentDate` (the `llm` prefill tier, FR-012-3a) is the ONE fetcher here that follows
 * neither error posture: it is best-effort by contract and resolves `null` on every failure,
 * including a 404 wherever `infer_doc_date.php` is not deployed — see its own doc comment.
 */

import { authFetch } from '$lib/auth';

import { isDayPrecisionDate } from './dates';
import {
  extractFailureReason,
  parseIngestResponse,
  parseMappingTasks
} from './parse';
import {
  PlainTextError,
  type DocCreatedDateSource,
  type ErrorObject,
  type InferredDocumentDate,
  type IngestResponse,
  type IsoDate,
  type TrackedTask
} from './types';

// ---------------------------------------------------------------------------
// Shared endpoint path constants (backend-usage.md §1-3)
// ---------------------------------------------------------------------------

/** Base path every endpoint this module calls shares (php-endpoints.yaml `/scripts/docmap-api/*`). */
const DOCMAP_API_BASE = '/scripts/docmap-api';

/**
 * `POST /scripts/docmap-api/ingest_doc.php` (backend-usage.md §1) — the ingestion call.
 * Fetcher: `ingestDocument`, below.
 */
export const INGEST_DOC_ENDPOINT = `${DOCMAP_API_BASE}/ingest_doc.php`;

/**
 * `GET /scripts/docmap-api/mapping-tasks.php` (backend-usage.md §2) — the state + history
 * source. Fetcher: `listMappingTasks`, below.
 */
export const MAPPING_TASKS_ENDPOINT = `${DOCMAP_API_BASE}/mapping-tasks.php`;

/**
 * `GET /scripts/docmap-api/mapping-result.php` (backend-usage.md §3) — the failure-reason
 * lookup. Fetcher: `getMappingResult`, below.
 */
export const MAPPING_RESULT_ENDPOINT = `${DOCMAP_API_BASE}/mapping-result.php`;

/**
 * `POST /scripts/docmap-api/infer_doc_date.php` (`twill-test/contracts/php-endpoints.yaml`) — the
 * best-effort pre-upload document-date inference behind the `llm` prefill tier (FR-012-3a).
 * Fetcher: `inferDocumentDate`, below.
 */
export const INFER_DOC_DATE_ENDPOINT = `${DOCMAP_API_BASE}/infer_doc_date.php`;

// ---------------------------------------------------------------------------
// authFetch session-expiry posture (the spec-009 403 lesson)
// ---------------------------------------------------------------------------

/**
 * Every `/scripts` call explicitly pins `authFetch`'s `sessionExpiryStatuses` to `{401}`, matching
 * the global default. `mapping-tasks.php`'s workspace-authorization `403` (backend-usage.md §2)
 * remains a normal response and surfaces as a real authorization failure. A
 * genuine `401` on any of these endpoints still triggers the session-expiry redirect via
 * `authFetch`.
 */
export const SCRIPTS_SESSION_EXPIRY_STATUSES: ReadonlySet<number> = new Set([
  401
]);

/**
 * The empty `sessionExpiryStatuses` set — NO status triggers central session-expiry handling.
 * Used by exactly one call, `inferDocumentDate` (see its doc comment for the full rationale): a
 * best-effort prefill call must never be able to clear the session and redirect to sign-in as a
 * side effect of staging a file. Never widen this to another fetcher without the same argument.
 */
const NO_SESSION_EXPIRY_STATUSES: ReadonlySet<number> = new Set();

/**
 * `authFetch` wrapper pre-bound to this feature's `/scripts` session-expiry posture
 * (`SCRIPTS_SESSION_EXPIRY_STATUSES`). Every `/scripts` fetcher this module exposes —
 * including `ingestDocument` (T021) and `listMappingTasks` / `getMappingResult` (T039) —
 * MUST route requests through this rather than calling `authFetch` directly, so the
 * `401`-only opt-out is never accidentally dropped at a new call site.
 * `SessionExpiredError` propagates unchanged (the page is being left; callers must stop) —
 * this wrapper adds no handling beyond narrowing which statuses trigger it.
 *
 * Callers building a `multipart/form-data` request (`ingest_doc.php`, T021) must NEVER set
 * a `Content-Type` header on `init` — the browser writes the multipart boundary itself
 * (backend-usage.md §1); this wrapper does not touch `init.headers` beyond what
 * `authFetch` itself already does (attaching the Bearer token), so that constraint is the
 * caller's to keep.
 */
export function scriptsFetch(
  input: RequestInfo | URL,
  init: RequestInit = {}
): Promise<Response> {
  return authFetch(input, init, {
    sessionExpiryStatuses: SCRIPTS_SESSION_EXPIRY_STATUSES
  });
}

// ---------------------------------------------------------------------------
// Error boundary (backend-usage.md §1-3; data-model.md §3)
// ---------------------------------------------------------------------------

/**
 * A `mapping-tasks.php` / `mapping-result.php` non-2xx response with a parsed JSON
 * `ErrorObject` body (backend-usage.md §2-3). Mirrors `LibraryApiError`
 * (`src/lib/library/api.ts`) / `ShellApiError` (`src/lib/shell/api/index.ts`) in shape,
 * plus the parsed error body those two don't carry (these two `/scripts` endpoints DO
 * return one on failure) so callers can surface `body.error` / `body.message` when
 * present. Never used for `ingest_doc.php` failures — those raise `PlainTextError`
 * (`./types.ts`) instead via `throwPlainTextError`, below.
 */
export class UploadApiError extends Error {
  readonly endpoint: string;
  readonly status: number;
  readonly body: ErrorObject;

  constructor(endpoint: string, status: number, body: ErrorObject) {
    super(`${endpoint} failed with status ${status}`);
    this.name = 'UploadApiError';
    this.endpoint = endpoint;
    this.status = status;
    this.body = body;
  }
}

/**
 * Raises `PlainTextError` for a non-2xx `ingest_doc.php` response (400/401/500,
 * backend-usage.md §1) — the one `/scripts` endpoint in this feature whose error bodies
 * are plain text, never JSON (`components.responses.PlainTextError`,
 * php-endpoints.yaml). Reads the raw body via `response.text()` (this module never calls
 * `.json()` on an `ingest_doc.php` error response) and throws, carrying `status` + the raw
 * `text` for diagnostics only — never rendered to the member verbatim (their
 * local-failure category is a static i18n key; `LocalFailureKind`, `./types.ts`).
 */
export async function throwPlainTextError(response: Response): Promise<never> {
  const text = await response.text();
  throw new PlainTextError(response.status, text);
}

/**
 * Raises `UploadApiError` for a non-2xx `mapping-tasks.php` (403/400/405/500) or
 * `mapping-result.php` (400/404/405/500) response (backend-usage.md §2-3) — both return a
 * JSON `ErrorObject` envelope on these statuses (their genuine `401` is plain text and is
 * instead handled by `authFetch`'s own session-expiry redirect, since it stays inside
 * `SCRIPTS_SESSION_EXPIRY_STATUSES`). Parses the body defensively: a malformed or empty
 * body resolves an empty `ErrorObject` rather than throwing an unrelated parse error — the
 * `endpoint` + `status` on `UploadApiError` still make the failure diagnosable without it.
 */
export async function throwJsonError(
  endpoint: string,
  response: Response
): Promise<never> {
  let body: ErrorObject = {};

  try {
    body = (await response.json()) as ErrorObject;
  } catch {
    // Non-JSON or empty body — fall through with the empty ErrorObject above; endpoint +
    // status alone still make the failure diagnosable to the caller.
  }

  throw new UploadApiError(endpoint, response.status, body);
}

// ---------------------------------------------------------------------------
// ingest_doc.php fetcher (backend-usage.md §1)
// ---------------------------------------------------------------------------

/**
 * `POST /scripts/docmap-api/ingest_doc.php` (backend-usage.md §1) — the ingestion call:
 * creates the document, stores the file, assigns the folder (when given), and enqueues
 * extraction. One request per submitted file; callers (`UploadContext.confirm`/`retry`,
 * T022) fire one of these per staged file, strictly one at a time
 * (the store's serial queue).
 *
 * Builds a `multipart/form-data` body: `file` (the raw `File`, submitted verbatim — no
 * resume, retry is a fresh request built from the same retained `File`) and `workspaceId`.
 * No `options` field is ever sent, so the backend applies its own extraction defaults. `folderId` is appended ONLY when a non-null, non-empty id is given — omitted
 * entirely for "no folder" (FR-007; never sent as an empty string). `docCreatedDate` is
 * appended ONLY when provided, as a `string`-ified epoch-seconds number (`FormData` fields
 * are always strings on the wire regardless of the JS value's type); callers are
 * responsible for the UTC-midnight epoch-seconds conversion (`./dates.ts`, US3) — this
 * function does not reinterpret the number, and the endpoint now REJECTS a non-integer or
 * out-of-bounds value with a 400 naming the field (`../bm-docs/contracts/entity-dates.md` §6),
 * so callers must not hand it one. `docCreatedDateSource` is likewise appended only when
 * provided — the winning prefill tier or `'userEdited'`, recorded backend-side as `inputSource`
 * in `itemDate` provenance metadata; its absence stays valid and backward compatible.
 * `Content-Type` is never set manually: the browser writes the multipart boundary itself.
 * `signal`, when given, is passed straight to `fetch`: aborting it cancels the in-flight request
 * (the promise then rejects with the abort error — `UploadContext.cancel`).
 *
 * Routes through `scriptsFetch` (this module's `{401}`-only session-expiry posture, above).
 * On a non-2xx response, throws `PlainTextError` via `throwPlainTextError` (400/401/500 are
 * plain text, never JSON, per backend-usage.md §1). On 2xx, parses the raw JSON body with
 * `parseIngestResponse` (`./parse`, T019) — which discriminates the returned
 * `TextIngestResponse | AttachmentIngestResponse` union by `graphId` presence, never by the local
 * file's extension — and returns the result.
 *
 * @throws {PlainTextError} on a non-2xx response.
 * @throws {Error} (from `parseIngestResponse`) if a 2xx body is missing a usable `taskId` —
 *   contract drift, never silently smoothed over.
 */
export async function ingestDocument(args: {
  file: File;
  workspaceId: string;
  folderId?: string | null;
  docCreatedDate?: number;
  docCreatedDateSource?: DocCreatedDateSource;
  signal?: AbortSignal;
}): Promise<IngestResponse> {
  const formData = new FormData();
  formData.set('file', args.file);
  formData.set('workspaceId', args.workspaceId);

  if (
    args.folderId !== null &&
    args.folderId !== undefined &&
    args.folderId !== ''
  ) {
    formData.set('folderId', args.folderId);
  }

  if (args.docCreatedDate !== undefined) {
    formData.set('docCreatedDate', String(args.docCreatedDate));
  }

  if (args.docCreatedDateSource !== undefined) {
    formData.set('docCreatedDateSource', args.docCreatedDateSource);
  }

  const response = await scriptsFetch(INGEST_DOC_ENDPOINT, {
    method: 'POST',
    body: formData,
    signal: args.signal
  });

  if (!response.ok) {
    return throwPlainTextError(response);
  }

  const json = await response.json();
  return parseIngestResponse(json);
}

// ---------------------------------------------------------------------------
// mapping-tasks.php fetcher (backend-usage.md §2)
// ---------------------------------------------------------------------------

/**
 * `GET /scripts/docmap-api/mapping-tasks.php` (backend-usage.md §2) — the single state +
 * history source this feature polls (`UploadContext`, T040) and re-fetches on demand for the
 * "show more" window. Builds `?scope=workspace:<id>&limit=<limit>` via `URLSearchParams`
 * (matching `tests/live/upload.live.test.ts`'s own query-building precedent for this
 * endpoint): the `scope` value is `workspace:` + the workspace id VERBATIM, never re-cased —
 * per php-endpoints.yaml, workspace ids are case-sensitive in this scope (`workspace:WS1` and
 * `workspace:ws1` are different scopes), unlike the fixed `workspace:` prefix and `user`
 * token, which the backend itself matches case-insensitively. `URLSearchParams` percent-encodes
 * the `:` in the scope value (`%3A`) as standard `application/x-www-form-urlencoded`
 * query-string encoding — the backend decodes this back to `:` like any other percent-encoded
 * query byte, so this is not the "double-encoding" the endpoint would reject; it is the same
 * encoding `tests/live/lib/session.ts`'s `buildUrl` already produces for this exact request
 * shape.
 *
 * Routes through `scriptsFetch` (this module's `{401}`-only session-expiry posture, above) —
 * the endpoint's genuine `401` stays plain text and is handled by `authFetch`'s own
 * session-expiry redirect before this function's own logic runs. On a non-2xx response
 * (403/400/405/500, all JSON `ErrorObject` bodies per backend-usage.md §2), throws
 * `UploadApiError` via `throwJsonError`. On 2xx, parses the raw JSON body with
 * `parseMappingTasks` (`./parse`, T037) — which throws on an unrecognized `state` value or a
 * missing required field (contract drift, never silently smoothed over) — and returns the
 * resulting `TrackedTask[]`, newest first exactly as the wire returned it (never re-sorted
 * here).
 *
 * @throws {UploadApiError} on a non-2xx response.
 * @throws {Error} (from `parseMappingTasks`) if a 2xx body fails to parse — contract drift.
 */
export async function listMappingTasks(
  workspaceId: string,
  limit: number
): Promise<TrackedTask[]> {
  const params = new URLSearchParams({
    scope: `workspace:${workspaceId}`,
    limit: String(limit)
  });

  const response = await scriptsFetch(
    `${MAPPING_TASKS_ENDPOINT}?${params.toString()}`
  );

  if (!response.ok) {
    return throwJsonError(MAPPING_TASKS_ENDPOINT, response);
  }

  const json = await response.json();
  return parseMappingTasks(json);
}

// ---------------------------------------------------------------------------
// mapping-result.php fetcher (backend-usage.md §3)
// ---------------------------------------------------------------------------

/**
 * `GET /scripts/docmap-api/mapping-result.php` (backend-usage.md §3) — the failure-reason
 * lookup only (research.md D-006), never a state driver: called at most once per visible
 * failed task per session (the caller, `UploadContext.failureReason`, T040, caches the
 * result). Builds `?task-id=<taskId>` — note the HYPHENATED param name, unlike every other
 * field name in this feature's wire contracts.
 *
 * Routes through `scriptsFetch` for uniformity with this module's other fetchers, even though
 * the endpoint itself is capability-secured (`security: []` in php-endpoints.yaml — the
 * `task-id` value alone authorizes the read, no Bearer token required).
 *
 * This lookup must NEVER break the page (backend-usage.md §3): on 2xx, returns
 * `extractFailureReason(body)` (`./parse`) — `null` ("no reason available") for every
 * response shape but a terminal failure. On ANY error instead — a non-2xx response
 * (400/404/405/500, all JSON `ErrorObject` bodies), a network-level rejection, or even a
 * mid-call session-expiry redirect (a real signal for a Bearer-secured endpoint, but moot for
 * this capability-secured one, and never something a best-effort failure-reason lookup should
 * itself throw over) — this function resolves `null` rather than throwing or rejecting.
 *
 * @returns The failure reason string, or `null` when unavailable or on any error.
 */
export async function getMappingResult(taskId: string): Promise<string | null> {
  try {
    const params = new URLSearchParams({ 'task-id': taskId });
    const response = await scriptsFetch(
      `${MAPPING_RESULT_ENDPOINT}?${params.toString()}`
    );

    if (!response.ok) {
      return null;
    }

    const json = await response.json();
    return extractFailureReason(json);
  } catch {
    return null;
  }
}

// ---------------------------------------------------------------------------
// infer_doc_date.php fetcher (FR-012-3a; ../bm-docs/contracts/entity-dates.md §6)
// ---------------------------------------------------------------------------

/**
 * How long a single {@link inferDocumentDate} call is allowed to take before the client gives up
 * and keeps its heuristic prefill. Not user-configurable and not workspace config (an operational
 * constant, like `POLL_INTERVAL_MS` — Constitution I). The endpoint runs a Bedrock model call, so
 * this is generous; the point of the bound is that a hung request must never leave the date field
 * showing a pending affordance for the rest of the session.
 */
export const INFER_DOC_DATE_TIMEOUT_MS = 30_000;

/**
 * `POST /scripts/docmap-api/infer_doc_date.php` (`twill-test/contracts/php-endpoints.yaml`;
 * `contracts/entity-dates.md` §6) — the `llm` prefill tier's best-effort document-date
 * inference, called once per staged file with that file as the multipart `file` field.
 *
 * BEST-EFFORT, TOTAL, AND SILENT — the single most important property of this fetcher
 * (FR-012-3a: "Inference failure, timeout, or a `null` result is silent — the heuristic value
 * stays and no error is shown"). It resolves `null`, never throws and never rejects, for every
 * one of:
 * - the documented no-result answer `{"date": null}` (HTTP 200 — an oversized or unsupported
 *   file is NOT an error by contract),
 * - any non-2xx status, INCLUDING the 404 served wherever the endpoint is not deployed yet,
 * - a network-level failure or the {@link INFER_DOC_DATE_TIMEOUT_MS} abort,
 * - a body that is not JSON, or whose `date` is not a real `YYYY-MM-DD` calendar date.
 *
 * Ingest never depends on this call: it exists only to UPGRADE a prefill that is already
 * displayed.
 *
 * THE ONE FETCHER IN THIS MODULE THAT DOES NOT ROUTE THROUGH {@link scriptsFetch}: it calls
 * `authFetch` with an EMPTY `sessionExpiryStatuses` set, so no status this endpoint returns can
 * trigger the central session-expiry path. Rationale — `scriptsFetch`'s `{401}` posture would let
 * a 401 from THIS endpoint clear the session and redirect to sign-in as a side effect of merely
 * STAGING a file, and this endpoint's auth is a separate implementation (it resolves the Bearer
 * token to a user id itself, before any model call — `twill-test/contracts/php-endpoints.yaml`) that may
 * legitimately be stricter or simply broken on a given environment while every other call
 * succeeds. A best-effort prefill must never be able to sign the member out. Nothing is lost by
 * the opt-out: a genuinely expired session is detected by the very next real call — the 5-second
 * listing poll, or the ingest request itself. The Bearer token is still attached (that is
 * `authFetch`'s other job), so the endpoint still authenticates normally.
 *
 * `confidence` is deliberately ignored. The contract offers it so clients "may use it to decide
 * whether to overwrite a heuristic prefill", but FR-012-3a states the upgrade rule in terms of
 * tiers alone (`llm` outranks every heuristic tier) — adding a second, undocumented threshold
 * here would be this client inventing policy. Revisit if the spec ever ranks a low-confidence
 * inference below a filename match.
 *
 * @param file - the staged document, sent verbatim (same formats as ingestion).
 * @returns the inferred `YYYY-MM-DD` date, or `null` — never throws.
 */
export async function inferDocumentDate(file: File): Promise<IsoDate | null> {
  try {
    const formData = new FormData();
    formData.set('file', file);

    const response = await authFetch(
      INFER_DOC_DATE_ENDPOINT,
      {
        method: 'POST',
        body: formData,
        signal: AbortSignal.timeout(INFER_DOC_DATE_TIMEOUT_MS)
      },
      // See the doc comment: no status from this best-effort endpoint may clear the session.
      { sessionExpiryStatuses: NO_SESSION_EXPIRY_STATUSES }
    );

    if (!response.ok) {
      return null;
    }

    const json = (await response.json()) as InferredDocumentDate | null;
    const date = json?.date;

    return typeof date === 'string' && isDayPrecisionDate(date) ? date : null;
  } catch {
    return null;
  }
}
