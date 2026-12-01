/**
 * Backend transport for the AI assistant chat feature (011-ai-assistant): {@link streamTurn}
 * (US1, T024), the ONLY generator this feature calls — `POST
 * /scripts/llm-api/tools/aws-claude-tools.php?m=auto` (contracts/backend-usage.md OP-1;
 * data-model.md §2 `TurnRequest`) — {@link uploadAttachment} (US3, T052), `PUT
 * /api/graphs/{graphId}/files/{fileName}` (contracts/backend-usage.md OP-2) — and, landed here
 * at US4/T065, the stored-session lifecycle: {@link listChatSessions}/{@link createChatSession}
 * (OP-3), {@link readChatSession}/{@link deleteChatSession} (OP-4), {@link appendQaPair}/
 * {@link readQaPairs} (OP-5), and {@link persistAttachmentReference}/
 * {@link removeAttachmentReference} (OP-6/OP-7). This file is EXTENDED in place, never replaced
 * (`./index.ts`'s own header); no further extension to it is scheduled in tasks.md beyond this
 * task.
 *
 * **Session-lifecycle wire quirks, all live-confirmed 2026-07-20** (decisions-log.md
 * "T060–T063" — the live pair authored ahead of this task, `tests/live/assistant.live.test.ts`,
 * carries the raw evidence the choices below cite):
 *
 * 1. **`GraphChatSession.id` wires as the `uuid` `IdVariant`** (`{uuid: "<uuid>"}`), never the
 *    `name`/`uri` forms `$lib/shell/api`'s `normalizeId` handles — reusing that function here
 *    throws `MalformedIdError` by design (it is deliberately narrow to `name`/`uri`). This file
 *    therefore extracts chat ids with its own small local extractor, mirroring the live test's
 *    identically-purposed helper rather than reusing `normalizeId`.
 * 2. **`PUT /graphs/{graphId}/chat` (create) requires `header.context: {}`** — undocumented on
 *    `GraphChatSummary` (`twill-test/contracts/openapi.yaml` lists only `[title, contentStyle, types]`),
 *    but omitting it fails a real `400 "Object is missing required member 'context'"`.
 *    {@link createChatSession}'s own request builder sends it.
 * 3. **`summary.types`**, documented `required` on the same schema, **is absent from every
 *    observed response** — nothing in this module reads it.
 * 4. **`SessionSummary.snippet` has no wire source**: `GraphChatSummary` carries only
 *    `title`/`contentStyle`/`types`, none of them a free-text conversation preview. Only
 *    {@link createChatSession} has a better source — the `firstMessageText` parameter it
 *    already holds — and uses it; {@link listChatSessions}/{@link readChatSession}, which only
 *    ever see a bare `GraphChatSession`, honestly report `''` rather than fabricate one.
 *
 * **OP-6 is now live-confirmed (T077, 2026-07-21)**: a real OP-2 upload's `remoteFileName` — the
 * BARE `remoteNameFor(fileName)` value, not the `graphId`-prefixed form this module used to
 * construct (see {@link uploadAttachment}'s own doc comment for the full evidence) — is accepted
 * by OP-6 with a `200`. `decisions-log.md "T060–T063"` records the earlier, now-superseded
 * finding (a synthetic, never-uploaded `realName` passing the request-shape check but failing a
 * value-level check) that this task's live probe resolved. See {@link persistAttachmentReference}
 * and {@link uploadAttachment}'s own doc comments for the corrected value.
 *
 * **CORRECTION (T086) — that finding is scoped to OP-6/OP-7, NOT universal.** Read on its own,
 * the paragraph above could be (mis)read as "a `graphId`-prefixed `remoteFileName` is wrong,
 * full stop" — it is not. OP-1 itself (`POST .../aws-claude-tools.php`, {@link streamTurn})
 * requires the OPPOSITE convention on its OWN `attachments[].remoteFileName`: the FULL S3 key
 * `` `maps/{graphId}/{bareName}` `` (contracts/backend-usage.md "OP-1 request grammar";
 * implementation-details.md:191, "full S3 key") — live-confirmed (T086): the bare form does not
 * error there either, it just never resolves, so the model silently never sees the file. One
 * stored field, two required wire forms depending which endpoint reads it
 * (decisions-log.md "T077"/"T086"). This module's OWN `remoteNameFor`/`uploadAttachment` return
 * value STAYS bare (unchanged by T086 — see {@link uploadAttachment}'s own doc for why the
 * prefix must never move into that function's return statement); the OP-1-prefixed form is built
 * separately, on demand, at the `streamTurn` call boundary in `context.svelte.ts`'s `#runTurn`
 * (via `./attachments.ts`'s `remoteAttachmentKey`) — {@link StreamTurnParams.attachments}'s own
 * doc below records the contract this module's side of that boundary honors.
 *
 * **OP-6 is now WIRED for real (T085)**: `context.svelte.ts`'s `#persistCompletedTurn` calls
 * {@link persistAttachmentReference} for every normally-completed turn whose user message
 * carried attachments — the WRITE side is fully live-confirmed end to end. The READ side is
 * DELIBERATELY left unwired ({@link parseQaPairs}'s own doc comment carries the live evidence
 * and the reasoning): a second live probe (T085) showed `attachment` entries are a SESSION-level
 * group with no wire-level correlation to any one question/answer pair, so guessing one would
 * risk misrepresenting which message actually carried a file. {@link removeAttachmentReference}
 * (OP-7) remains exported but uncalled from `context.svelte.ts` — no member-facing action
 * removes an attachment from an already-sent message (`UserMessage.svelte`'s own header: sent
 * attachment chips are display-only, unlike `DraftAttachment.svelte`'s pre-send remove) — mirrors
 * {@link readChatSession}'s own long-standing "exported for completeness/symmetry, never called"
 * posture.
 *
 * NOT a leaf module (tasks.md "Leaf-module rule"): this is the first file in
 * `src/lib/assistant/` to import `$lib/auth` (`authFetch`), alongside `context.svelte.ts`
 * (T025) and `chat-graph.ts` (T064) — every sibling (`types.ts`, `ndjson.ts`, `envelopes.ts`,
 * `attachments.ts`) stays `$lib`-free so the live tier can import them directly.
 *
 * **Deliberately a thin transport layer** — mirrors `src/lib/item-detail/api.ts` /
 * `src/lib/admin/api.ts`: build the wire request, call `authFetch`, throw on a non-2xx response.
 * {@link streamTurn} hands the caller back the raw, unconsumed `Response` (there is a stream to
 * drain); every other function in this module instead returns a small parsed value in this
 * feature's own shapes (`SentAttachment`, `SessionSummary`, `ChatQaPair`) — never a raw wire
 * shape — because none of their own 2xx bodies are worth exposing raw (OP-2's is empty; OP-4
 * DELETE's is `NoData`; the rest are `GraphChatSession`/`GraphChatOutput[]` this module parses
 * down to its own model). No function here imports `$lib/config` — `clientName` (the configured
 * `companyName`, research.md D-017), `workspace`, and every `graphId`/`chatId` are always
 * CALLER-SUPPLIED parameters, never read or hardcoded here (Constitution I: no domain/org
 * vocabulary baked into code).
 *
 * ⚠ **Silent-scope trap (research.md D-012, contracts/backend-usage.md OP-1)**: `workspace`
 * MUST be the workspace's **`name` form** (e.g. `"ALLQA"`), not its `uri` form. A wrong or
 * malformed value does **not** error — the endpoint silently falls back to the single-user
 * `user` scope and answers from an empty knowledge base, still HTTP 200 (measured:
 * `"0 items found."` vs `"6 items found."` for the identical question). A member would read the
 * empty answer as "my knowledge base has nothing in it." This module cannot validate the form of
 * `workspace` — it has no independent source of truth for it — so getting it right is entirely
 * the caller's responsibility.
 *
 * **`authFetch`'s default `sessionExpiryStatuses` ({401}) is used throughout — no override is
 * passed.** A 403 remains a normal authorization response and never clears the session.
 *
 * **Never a `system` message, never a locale field** (data-model.md §2 "Never sent";
 * implementation-details.md "two constraints that shape the feature"; FR-024a): the endpoint
 * silently discards a leading `system` message and substitutes its own `skills/system-prompt.txt`
 * template, so there is no channel for this frontend to steer the model, and no locale field
 * exists on `ClaudeToolsRequest` at all. {@link TurnMessage}'s own `role` type makes sending a
 * system message a compile error here, not merely a documented discipline; no function in this
 * module accepts or forwards anything locale-shaped.
 */

import { authFetch } from '$lib/auth';

import { normalizeEpochToMs } from '../shell/api/timestamp';
import { remoteNameFor } from './attachments';
import type { SentAttachment, SessionSummary } from './types';

// ---------------------------------------------------------------------------
// Endpoint (contracts/backend-usage.md OP-1)
// ---------------------------------------------------------------------------

/**
 * `POST /scripts/llm-api/tools/aws-claude-tools.php?m=auto` (contracts/backend-usage.md OP-1) —
 * the only endpoint {@link streamTurn} calls. `m=auto` is the endpoint's CLASSIFIER route, not a
 * pin: a Haiku turn classifies the request and routes it to either the information (Sonnet) or
 * the deliverable (Opus) model. It is one of four `m` outcomes the endpoint now supports —
 * `auto`, an alias (`haiku`/`sonnet`/`opus`), a verbatim Bedrock model id, or absent — and an
 * alias or id SKIPS the classifier, so `?m=opus` is NOT the same request as `?m=auto`
 * (php-endpoints.yaml, `assistant-model-selection`).
 *
 * This feature wants the routing, not a pin, so the query string stays a fixed part of the path
 * here, never a per-call option.
 */
const TURN_ENDPOINT = '/scripts/llm-api/tools/aws-claude-tools.php?m=auto';

// ---------------------------------------------------------------------------
// Request grammar (data-model.md §2) and {@link streamTurn}'s parameters
// ---------------------------------------------------------------------------

/**
 * One entry of `TurnRequest.messages` (data-model.md §2) — the flattened WIRE shape, distinct
 * from this feature's INTERNAL per-message model (`./types.ts`'s `UserMessage`/
 * `AssistantMessage`, which additionally carry a client-generated `id`, attachments, and
 * streaming state — `role` here is a different concept from those types' own `kind`
 * discriminant). `context.svelte.ts` (T025) maps its own history down to this shape before
 * calling {@link streamTurn}; this module performs no further sorting or transformation of the
 * array it is given. `role` excludes `'system'` at the type level (data-model.md §2 "never
 * sent: a `system` message") — constructing one is a compile error here, not just a runtime
 * discipline.
 */
export interface TurnMessage {
  role: 'user' | 'assistant';
  content: string;
}

/**
 * {@link streamTurn}'s first parameter — everything OP-1's `TurnRequest` grammar needs
 * (data-model.md §2) that this module does not resolve itself.
 */
export interface StreamTurnParams {
  /** The workspace's **`name` form** (e.g. `"ALLQA"`) — see the module header's silent-scope
   *  trap warning (research.md D-012). This module does not, and cannot, validate its form. */
  workspace: string;
  /** The active workspace's configured `companyName` (`$lib/config`'s `ResolvedConfig`,
   *  research.md D-017). This module never imports `$lib/config` itself — the caller resolves
   *  and passes it. Substituted into the backend's own system prompt. */
  clientName: string;
  /** The full message history to send, oldest first — passed through VERBATIM: no re-sorting,
   *  no injected `system` entry, no locale (see the module header). */
  messages: readonly TurnMessage[];
  /** Already-uploaded attachment references (`SentAttachment`, data-model.md §2/§3) for this
   *  turn only. Omit entirely (`undefined`) for a turn with no attachments — raw bytes never
   *  reach this endpoint directly (research.md D-019); uploading is the separate {@link
   *  uploadAttachment} OP-2 call, below — its result is what a caller passes here.
   *
   *  ⚠ **T086 — `remoteFileName` here MUST already be OP-1's wire-ready form, the FULL S3 key**
   *  `` `maps/{graphId}/{bareName}` `` (contracts/backend-usage.md "OP-1 request grammar"), built
   *  via `./attachments.ts`'s `remoteAttachmentKey` — **NOT** the bare value {@link
   *  uploadAttachment} returns and stores on a `UserMessage`/passes to OP-6/OP-7, which this same
   *  `SentAttachment` shape ALSO carries in that other context (decisions-log.md "T077"/"T086": one
   *  field, two required wire forms). This module performs NO such transform itself — {@link
   *  buildTurnRequest} forwards whatever `params.attachments` already is, verbatim, exactly as
   *  before T086; the caller (`context.svelte.ts`'s `#runTurn`, via its own
   *  `#resolveWireAttachments`) is the ONLY place that builds the prefixed value, precisely
   *  because it is the one place that already knows the resolved chat-graph id. A caller passing
   *  the bare form here would not error — the backend simply never resolves the key, so the
   *  member gets a confident answer that silently ignored their file. */
  attachments?: readonly SentAttachment[];
  /** A request-DEFAULT tool allow-list — explicitly NOT an access control; the backend
   *  authorizes each tool call independently regardless of this value
   *  (implementation-details.md "Request shape"). */
  toolsToUse?: readonly string[];
}

/**
 * {@link streamTurn}'s second parameter — currently just the abort signal (research.md D-007:
 * the stop control is a client-side `AbortController.abort()`; nothing is sent to the backend to
 * cancel, and the server-side turn may run to completion regardless). Threaded straight into
 * `authFetch`'s own `init.signal`, which forwards it to `fetch` unchanged.
 */
export interface StreamTurnInit {
  signal?: AbortSignal;
}

/**
 * OP-1's wire request body (data-model.md §2 `TurnRequest`) — this module's PRIVATE
 * `JSON.stringify` target; {@link StreamTurnParams} is the public shape callers build. Kept as a
 * distinct type (rather than stringifying `StreamTurnParams` directly) so a future parameter
 * this module resolves itself, rather than forwards, never leaks onto the wire by accident.
 */
interface TurnRequest {
  workspace: string;
  clientName: string;
  messages: readonly TurnMessage[];
  attachments?: readonly SentAttachment[];
  toolsToUse?: readonly string[];
}

/**
 * Builds {@link streamTurn}'s wire body from {@link StreamTurnParams} — a direct field-for-field
 * copy, in the exact shape `twill-test/contracts/php-endpoints.yaml`'s `ClaudeToolsRequest` /
 * data-model.md §2 `TurnRequest` document. `attachments`/`toolsToUse` are optional on the wire;
 * when the caller omits them here they stay `undefined` on this object, which `JSON.stringify`
 * drops from the emitted body entirely (never serialized as `null` or a bare empty array).
 * Performs no reordering, filtering, or defaulting of `messages`.
 */
function buildTurnRequest(params: StreamTurnParams): TurnRequest {
  return {
    workspace: params.workspace,
    clientName: params.clientName,
    messages: params.messages,
    attachments: params.attachments,
    toolsToUse: params.toolsToUse
  };
}

// ---------------------------------------------------------------------------
// Error boundary (contracts/backend-usage.md OP-1; research.md D-006)
// ---------------------------------------------------------------------------

/**
 * A non-2xx response from {@link streamTurn} (contracts/backend-usage.md OP-1). Mirrors
 * `ItemDetailApiError` (`src/lib/item-detail/api.ts`) / `AdminApiError`
 * (`src/lib/admin/api.ts`) in shape — `endpoint`/`status` are for logging and the retry
 * affordance (FR-017) only.
 *
 * Deliberately carries no body-derived message: OP-1 has no typed error envelope to parse
 * (contracts/backend-usage.md Escalations E-2) — its documented non-2xx bodies are either plain
 * text (400) or, on a mid-stream 500, "may emit a final NDJSON error line" shaped exactly like
 * ordinary answer text (`{"data":"Error: ..."}`). Per research.md D-006, failure is classified
 * from the HTTP status alone, never from body content — reading and surfacing that body here
 * would invite exactly the content-sniffing D-006 forbids, so this class does not attempt it.
 */
export class AssistantApiError extends Error {
  readonly endpoint: string;
  readonly status: number;

  constructor(endpoint: string, status: number) {
    super(`${endpoint} failed with status ${status}`);
    this.name = 'AssistantApiError';
    this.endpoint = endpoint;
    this.status = status;
  }
}

// ---------------------------------------------------------------------------
// streamTurn (OP-1) — the only generator this feature calls
// ---------------------------------------------------------------------------

/**
 * Starts one assistant turn: `POST /scripts/llm-api/tools/aws-claude-tools.php?m=auto`
 * (contracts/backend-usage.md OP-1), JSON body per {@link StreamTurnParams} / data-model.md §2,
 * same-origin relative URL — matches every other `api.ts` in this codebase (the mocked e2e route
 * and the dev/preview `/scripts` proxy both rely on a relative path).
 *
 * Routes through `authFetch` with its DEFAULT `sessionExpiryStatuses` — no override is passed
 * (see the module header, research.md D-018). `init.signal` is threaded straight into
 * `authFetch`'s own `init` (which forwards it to `fetch` unchanged): aborting it stops this call
 * from reading further and sends nothing to the backend (research.md D-007) — the server-side
 * turn may still run to completion.
 *
 * On a non-2xx response, throws {@link AssistantApiError} — the ONLY failure signal this
 * function recognizes (research.md D-006): it never inspects the response body to decide success
 * or failure, on either branch. On a 2xx response, returns the raw `Response` UNCONSUMED — this
 * function does not read or interpret `response.body` itself. The caller drains it as NDJSON via
 * `readNdjsonLines` (`./ndjson`) and interprets each line via `parseEnvelope` (`./envelopes`);
 * `response.status` remains available on the returned object for any caller diagnostics, though
 * by construction it is always in the 2xx range by the time this function returns.
 *
 * @param params - the turn to send (see {@link StreamTurnParams}, and the module header's
 *   silent-scope-trap warning about `params.workspace`).
 * @param init - `{signal}` only, for cancellation (see {@link StreamTurnInit}).
 * @returns the successful, still-streaming `Response`.
 * @throws {AssistantApiError} on a non-2xx response.
 */
export async function streamTurn(
  params: StreamTurnParams,
  init: StreamTurnInit = {}
): Promise<Response> {
  const response = await authFetch(TURN_ENDPOINT, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(buildTurnRequest(params)),
    signal: init.signal
  });

  if (!response.ok) {
    throw new AssistantApiError(TURN_ENDPOINT, response.status);
  }

  return response;
}

// ---------------------------------------------------------------------------
// uploadAttachment (OP-2) — attachment upload ahead of a turn
// ---------------------------------------------------------------------------

/**
 * {@link uploadAttachment}'s first parameter — everything OP-2 needs that this module does not
 * resolve itself (mirrors {@link StreamTurnParams}'s caller-supplied posture).
 */
export interface UploadAttachmentParams {
  /** The per-user, per-workspace chat graph to upload into (research.md D-013;
   *  implementation-details.md "Attachment flow" — files upload "into the current chat graph").
   *  This module has no independent way to obtain or validate a graph id: the caller resolves it
   *  (`./chat-graph.ts`'s `resolveChatGraphId`, T064) and supplies it here — exactly the
   *  caller-resolved convention {@link StreamTurnParams.workspace}/`.clientName` already use. */
  graphId: string;
  /** The local file's display name. Becomes {@link SentAttachment.name} verbatim — this function
   *  does not inspect, validate, or rename the DISPLAY name it returns; its extension is how the
   *  backend later infers the Bedrock document format server-side (implementation-details.md
   *  "Attachment flow"). It is NOT used verbatim as the upload URL's filename segment: `PUT
   *  /api/graphs/{graphId}/files/{fileName}` accepts only an undocumented, narrow grammar
   *  (`./attachments.ts`'s `remoteNameFor` doc comment), so this function derives a
   *  grammar-safe path segment from it internally instead. */
  fileName: string;
  /** The raw bytes to upload, sent as the PUT request body verbatim — never read, transformed,
   *  or re-wrapped here. A `File` (the composer's selected attachment) satisfies this as a
   *  structural `Blob` subtype; a plain `Blob` works identically for callers that already hold
   *  one (e.g. tests). */
  body: Blob | File;
}

/**
 * {@link uploadAttachment}'s second parameter — the same shape and purpose as
 * {@link StreamTurnInit}: just the abort signal, threaded straight into `authFetch`'s own
 * `init.signal`. Kept as its own named type, rather than reusing `StreamTurnInit` verbatim, so
 * neither export's name implies it belongs to the other function's operation.
 */
export interface UploadAttachmentInit {
  signal?: AbortSignal;
}

/**
 * Uploads one local attachment ahead of a turn: `PUT /api/graphs/{graphId}/files/{fileName}`
 * (contracts/backend-usage.md OP-2; data-model.md §2/§3) — `params.body`'s raw bytes as the
 * request body, never JSON, never multipart (`twill-test/contracts/openapi.yaml` `uploadGraphFile`'s
 * requestBody is declared under the wildcard media type — "Any content type can be saved," its
 * own words). Sets no `Content-Type` header itself: `fetch` derives one from `params.body`'s own
 * `.type` when the caller's `File`/`Blob` carries one (a real `File` from a file input normally
 * does), otherwise sends none — the endpoint accepts either.
 *
 * The `fileName` path segment is NOT `params.fileName` (the display name) run through
 * `encodeURIComponent` — that was this function's ORIGINAL approach, and it was wrong:
 * `encodeURIComponent` percent-encodes a hyphen/space/underscore/non-ASCII byte into a form OP-2
 * still answers with a misleading 404 (percent-encoding satisfies URL-segment SYNTAX, not OP-2's
 * own narrower, undocumented filename GRAMMAR — live-confirmed by manual testing;
 * `./attachments.ts`'s `remoteNameFor` doc comment). The path segment actually sent is
 * `remoteNameFor(params.fileName)`'s derived, grammar-safe name instead — see below. `graphId` is
 * still percent-encoded via `encodeURIComponent`, matching the wire shape
 * `tests/live/assistant.live.test.ts`'s own OP-2 `it()` sends — a no-op for the short, safe-token
 * graph ids this app produces (`./chat-graph.ts`), but byte-exact with the live test's own
 * request either way.
 *
 * Routes through `authFetch` with its DEFAULT `sessionExpiryStatuses` — no override is passed,
 * mirroring {@link streamTurn} (research.md D-018, this module's own header): this feature
 * defines no "not permitted for this attachment" state, so a 403 here is deliberately still
 * treated as session expiry. `init.signal` threads straight into `authFetch`'s own `init` (which
 * forwards it to `fetch` unchanged).
 *
 * On a non-2xx response, throws {@link AssistantApiError} — reused, not a new class: OP-2 has no
 * typed error envelope either (mirrors {@link streamTurn}'s own error posture). On a 2xx
 * response, returns a {@link SentAttachment} — but **`remoteFileName` is NOT read from the
 * response body**: OP-2's only documented 200 shape is an empty body plus an `ETag` header
 * (`twill-test/contracts/openapi.yaml` `NoData`; no field discloses the backend's internal S3 key), so
 * `remoteFileName` is instead **constructed client-side** as `remoteNameFor(fileName)`'s DERIVED,
 * grammar-safe name — the same value already sent as the OP-2 upload path segment, unchanged and
 * unprefixed. `SentAttachment.name` on the same returned value is still the unchanged display
 * name (`params.fileName`), never the derived one — the two fields are deliberately built from
 * different strings (T076).
 *
 * That gap used to be attributed to **E-4** as originally (WRONGLY) diagnosed: "OP-2 returns a
 * graph-independent `404` on staging ... the endpoint appears unrouted/undeployed there rather
 * than rejecting a specific request." **That diagnosis was corrected T077 (live 2026-07-21;
 * contracts/backend-usage.md "Escalations" / "OP-2 request grammar"): the endpoint was never
 * undeployed.** It accepts only an undocumented, narrow `fileName` grammar (alphanumerics plus
 * exactly one dot introducing a purely alphabetic extension) and answers any other name —
 * including a percent-encoded one — with a misleading `404` instead of a `400`; every earlier
 * probe filename happened to carry a hyphen, which is why the failure looked graph-independent
 * rather than name-specific. `remoteNameFor(fileName)` above exists exactly to avoid ever sending
 * a name that grammar rejects (T076).
 *
 * **The `graphId`-prefixed join formula this function used to construct here
 * (`` `${graphId}/${remoteNameFor(fileName)}` ``) was CONFIRMED WRONG and has been REMOVED**
 * (T077 convergence, live 2026-07-21, staging graph `q4gwn`): a live OP-6
 * ({@link persistAttachmentReference}) probe against a REAL upload showed the prefixed form
 * REJECTED (`400 "Invalid input format for graph chat streaming attachment item."`) while the
 * BARE `remoteNameFor(fileName)` value — identical to the OP-2 upload path segment — was
 * ACCEPTED (`200`, session updated). Independently corroborating: `GET
 * /api/graphs/{graphId}/files` echoes each entry's `path` back as that same bare name, with no
 * `graphId` prefix. The return statement below now constructs the CONFIRMED-CORRECT bare form
 * (decisions-log.md "T077"; contracts/backend-usage.md "OP-6" carries the same evidence). T085,
 * which wires OP-6 into the store for real, can now trust this value as-is.
 *
 * ⚠ **T086 — this finding is scoped to OP-6/OP-7; it is NOT "a `graphId` prefix is wrong
 * everywhere."** OP-1 itself ({@link streamTurn}) needs the OPPOSITE convention on its OWN
 * `attachments[].remoteFileName`: the FULL S3 key `` `maps/{graphId}/{bareName}` ``
 * (contracts/backend-usage.md "OP-1 request grammar") — live-confirmed separately (T086): the
 * bare form does not error there either, it just never resolves, so the model silently never
 * sees the file. **Do NOT "fix" that by changing the return statement below** — this function's
 * return value is consumed by BOTH OP-1 (prefixed) and OP-6/OP-7 (bare) call sites, so it must
 * stay exactly what it is now (bare); the OP-1 prefix is instead built, on demand, at the
 * `streamTurn` call boundary in `context.svelte.ts`'s `#runTurn` (via `./attachments.ts`'s
 * `remoteAttachmentKey`), the one place that already knows which turn is about to use this
 * reference. See `./attachments.ts`'s `remoteAttachmentKey` and `StreamTurnParams.attachments`'s
 * own doc comment for the other half of this one-field-two-forms split.
 *
 * Performs NO client-side format/size validation of its own — **D-019** requires that to happen
 * BEFORE a file ever reaches this function (`./attachments.ts`'s `validateAttachment`, checked by
 * the caller — `Composer.svelte` / `context.svelte.ts`, T055): a rejected file is never uploaded,
 * so by the time `uploadAttachment` runs its caller has already decided the file is acceptable.
 * This function does not re-check extension or size.
 *
 * @param params - `{graphId, fileName, body}` — see {@link UploadAttachmentParams}.
 * @param init - `{signal}` only, for cancellation (see {@link UploadAttachmentInit}).
 * @returns the uploaded attachment's BARE `SentAttachment` reference — store it on the
 *   `UserMessage` and pass it to `persistAttachmentReference`/`removeAttachmentReference` (OP-6/
 *   OP-7) as-is; the turn this upload precedes needs it prefixed first (T086, see this doc's own
 *   warning above) — {@link StreamTurnParams.attachments}'s own doc comment records that step.
 * @throws {AssistantApiError} on a non-2xx response.
 * @throws {Error} if `remoteNameFor(params.fileName)` rejects — unreachable in practice, since
 *   every caller runs `./attachments.ts`'s `validateAttachment` first and every entry in its
 *   `ACCEPTED_EXTENSIONS` is already purely alphabetic; kept explicit rather than cast away.
 */
export async function uploadAttachment(
  params: UploadAttachmentParams,
  init: UploadAttachmentInit = {}
): Promise<SentAttachment> {
  const remoteName = remoteNameFor(params.fileName);
  if (typeof remoteName !== 'string') {
    throw new Error(
      `uploadAttachment: "${params.fileName}" has no OP-2-safe remote name (unreachable once validateAttachment has already accepted this file)`
    );
  }

  const endpoint = `/api/graphs/${encodeURIComponent(params.graphId)}/files/${encodeURIComponent(remoteName)}`;

  const response = await authFetch(endpoint, {
    method: 'PUT',
    body: params.body,
    signal: init.signal
  });

  if (!response.ok) {
    throw new AssistantApiError(endpoint, response.status);
  }

  return {
    remoteFileName: remoteName,
    name: params.fileName
  };
}

// ---------------------------------------------------------------------------
// Session lifecycle (OP-3, OP-4, OP-5) — US4, T065
// ---------------------------------------------------------------------------

/**
 * One persisted question-answer entry (contracts/backend-usage.md OP-5) — this feature's own
 * flattened collapse of the wire's split shapes: the WRITE side's `answer` is a plain string
 * (`twill-test/contracts/openapi.yaml` `GraphChatQuestionAnswer`), the READ side's is `{text, createdAt}`
 * (`GraphChatQuestionAnswerOutput`) — confirmed live 2026-07-20 to be a genuine asymmetry, not a
 * documentation typo (decisions-log.md "T060–T063"). {@link appendQaPair}/{@link readQaPairs}
 * reconcile both down to this one plain-text pair, the shape `context.svelte.ts` (T066) actually
 * holds and persists.
 *
 * First designed as a test-file-local interface by T060's Red suite (`context.svelte.test.ts`,
 * which keeps its own structurally-identical local copy rather than importing this one — this
 * task's assigned file is `api.ts` only, so the two are not unified here; a later cleanup task
 * may promote this type to `./types.ts` for the barrel to re-export, mirroring how
 * `SentAttachment`/`SessionSummary` already live there).
 *
 * `attachments` (T085) is deliberately OPTIONAL and, as of this task, NEVER populated by
 * {@link parseQaPairs} for a real session — see that function's own doc comment for the
 * live-confirmed reason (attachment entries are a SESSION-level group with no wire-level
 * correlation to any one question/answer pair). The field exists so
 * `context.svelte.ts`'s `#messagesFromQaPair` has a stable shape to read (`pair.attachments ??
 * []`) if a later, more precise backend correlation ever becomes available — not because this
 * task wires one today.
 */
export interface ChatQaPair {
  question: string;
  answer: string;
  attachments?: SentAttachment[];
}

/** `/api/graphs/{graphId}/chat` (OP-3) — list/create. */
function sessionsPath(graphId: string): string {
  return `/api/graphs/${encodeURIComponent(graphId)}/chat`;
}

/** `/api/graphs/{graphId}/chat/{chatId}` (OP-4) — read/delete one session. */
function sessionPath(graphId: string, chatId: string): string {
  return `${sessionsPath(graphId)}/${encodeURIComponent(chatId)}`;
}

/** `/api/graphs/{graphId}/chat/{chatId}/qa` (OP-5) — read/append the conversation. */
function qaPath(graphId: string, chatId: string): string {
  return `${sessionPath(graphId, chatId)}/qa`;
}

/** A non-array, non-null object — the shared tolerant-parsing shape guard every wire reader
 *  below uses before indexing into a `response.json()` result (mirrors `./chat-graph.ts`'s
 *  identically-named, identically-shaped helper; not imported from it — this task's assigned
 *  file is `api.ts` only). */
function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/**
 * Extracts the plain string chat id from a `GraphChatSession.id` field
 * (`twill-test/contracts/openapi.yaml` `Id`/`IdVariant` — "ID in UUID form. It is used rarely, for
 * example for `GraphChatSession`"). Confirmed live 2026-07-20 to wire as a single
 * `{uuid: "<uuid>"}` object, NEVER the `name`/`uri` forms `$lib/shell/api`'s `normalizeId`
 * handles — reusing that function here throws `MalformedIdError` by design (its own doc
 * comment: deliberately narrow to `name`/`uri`), so this is instead a small, LOCAL,
 * chat-id-specific extractor, mirroring `tests/live/assistant.live.test.ts`'s own
 * identically-purposed `extractChatId` helper rather than reusing `normalizeId`
 * (decisions-log.md "T060–T063"). Tolerates the general `Id` schema's array-of-variants form
 * defensively (never observed live for a chat session, but a documented legal `Id` shape) by
 * scanning for a `uuid` entry; throws — loudly, never a silent fallback — when neither shape
 * yields one, since an unusable session id can never be safely defaulted (unlike, say, a
 * missing title).
 */
function extractChatId(raw: unknown): string {
  const direct = usableUuid(raw);

  if (direct !== undefined) {
    return direct;
  }

  if (Array.isArray(raw)) {
    for (const entry of raw) {
      const uuid = usableUuid(entry);

      if (uuid !== undefined) {
        return uuid;
      }
    }
  }

  throw new Error(
    `Expected a {uuid} GraphChatSession.id, got ${JSON.stringify(raw)}`
  );
}

/** A single `{uuid: string}` `IdVariant`'s usable (non-empty after trim) uuid, or `undefined`. */
function usableUuid(variant: unknown): string | undefined {
  if (!isPlainObject(variant)) {
    return undefined;
  }

  const uuid = variant.uuid;

  return typeof uuid === 'string' && uuid.trim().length > 0 ? uuid : undefined;
}

/**
 * Wire→internal mapping shared by every call below that receives a raw `GraphChatSession`
 * (`twill-test/contracts/openapi.yaml`): `id` via {@link extractChatId}; `title` from `summary.title`
 * (confirmed live to echo back verbatim what {@link createChatSession} sent) defaulting to
 * `''` when malformed or absent — this module's established "malformed reads like absent"
 * posture, mirrored from `./envelopes.ts` (decisions-log.md "T014"); `updatedAt` from
 * `editedAt` (a `Timestamp` — nominally epoch milliseconds per its `twill-test/contracts/openapi.yaml`
 * schema, but `twill-test/contracts/php-endpoints.yaml` does not cover this field at all, and per
 * `docs/agents/timestamps.md` a documented unit is not reliably trusted on its own), routed
 * through the shared `normalizeEpochToMs` seam (`../shell/api/timestamp.ts`, T061) so a
 * seconds-valued wire reading is defensively scaled to milliseconds (the year-2200 seconds/ms
 * failsafe) rather than passed through verbatim, defaulting to `0` when nothing derivable is
 * present (absent, or present but not a normalizable shape).
 *
 * `snippet` has NO wire source at all: `GraphChatSummary` carries only `title`/`contentStyle`/
 * `types`, none of them a free-text conversation preview (and even `types`, documented
 * `required`, is confirmed absent from every observed response — decisions-log.md
 * "T060–T063" — which is exactly why this function never reads it). Every caller therefore
 * supplies `options.snippet` explicitly: {@link listChatSessions}/{@link readChatSession},
 * which only ever see a bare `GraphChatSession` with nothing else to offer, pass `''` — an
 * honest "nothing else is on the wire", never a fabricated duplicate of `title`. Only
 * {@link createChatSession} has a genuinely better source (the `firstMessageText` parameter
 * it already holds, the session's real first question) and supplies that instead.
 */
function toSessionSummary(
  raw: unknown,
  options: { snippet: string }
): SessionSummary {
  const session = isPlainObject(raw) ? raw : {};
  const summary = isPlainObject(session.summary) ? session.summary : {};

  return {
    id: extractChatId(session.id),
    title: typeof summary.title === 'string' ? summary.title : '',
    snippet: options.snippet,
    updatedAt: normalizeEpochToMs(session.editedAt) ?? 0
  };
}

/**
 * `GET /api/graphs/{graphId}/chat` (OP-3) — lists every stored chat session for `graphId`
 * (contracts/backend-usage.md; data-model.md §5), in the order the backend's own
 * `GraphChatSession[]` response returns them (this function performs no re-sorting). Every
 * entry's `snippet` is `''` (see {@link toSessionSummary}'s own doc comment for why).
 *
 * @throws {AssistantApiError} on a non-2xx response.
 */
export async function listChatSessions(
  graphId: string
): Promise<SessionSummary[]> {
  const endpoint = sessionsPath(graphId);
  const response = await authFetch(endpoint);

  if (!response.ok) {
    throw new AssistantApiError(endpoint, response.status);
  }

  const raw: unknown = await response.json();
  const sessions = Array.isArray(raw) ? raw : [];

  return sessions.map((session) => toSessionSummary(session, { snippet: '' }));
}

/** No length limit is documented on `GraphChatSummary.title` (`twill-test/contracts/openapi.yaml`) —
 *  this bound is a deliberate, UNDOCUMENTED UI-hygiene choice by this module (SessionRow
 *  renders a single ellipsized line, design/design-notes.md "Session row"), not a backend
 *  constraint. The full, untruncated first message survives separately as this session's
 *  `snippet` (see {@link createChatSession}). */
const SESSION_TITLE_MAX_LENGTH = 80;

/** Derives a short, storable session title from the member's (already-trimmed) first message:
 *  unchanged when short enough, otherwise cut to {@link SESSION_TITLE_MAX_LENGTH} and marked
 *  with a trailing ellipsis. */
function deriveSessionTitle(trimmedMessage: string): string {
  return trimmedMessage.length > SESSION_TITLE_MAX_LENGTH
    ? `${trimmedMessage.slice(0, SESSION_TITLE_MAX_LENGTH).trimEnd()}…`
    : trimmedMessage;
}

/**
 * Builds the OP-3 PUT (create) request body: a single `header` entry, `GraphChatInput`'s own
 * array shape (`twill-test/contracts/openapi.yaml`) — no `context`/`attachment`/QA stream entries at
 * create time (those are added by the separate {@link appendQaPair} call once a turn
 * completes). `contentStyle`/`types` mirror `tests/live/assistant.live.test.ts`'s own
 * `buildCreateSessionInput`: `contentStyle: 'text'` (a free-text field with no enum — this
 * feature's chat sessions hold nothing else) and an empty `types` map (no required keys within
 * it; nothing is attached to the context at creation).
 *
 * `context: {}` — an empty object, UNDOCUMENTED on `GraphChatSummary` at all (that schema's own
 * `required` list names only `[title, contentStyle, types]`) — is nonetheless REQUIRED for a
 * real `200`, live-confirmed 2026-07-20 (decisions-log.md "T060–T063"): omitting it fails
 * `400 {"code":"InvalidInputData","message":"Object is missing required member 'context'"}`.
 */
function buildCreateSessionBody(title: string): unknown[] {
  return [
    {
      header: {
        title,
        contentStyle: 'text',
        types: {},
        context: {}
      }
    }
  ];
}

/**
 * `PUT /api/graphs/{graphId}/chat` (OP-3) — creates a new stored chat session, lazily, on the
 * member's first message in a thread (FR-021a, data-model.md §5 "Session lifecycle": "New chat"
 * itself issues no request; this function is called only once `send()` actually has a first
 * message to persist).
 *
 * `firstMessageText` becomes both this session's title AND its `SessionSummary.snippet` — see
 * {@link deriveSessionTitle} (title: short, ellipsized, a UI-hygiene bound this module invents)
 * and {@link toSessionSummary}'s own doc comment (snippet: the full, untruncated text — the one
 * call site in this module with a genuine free-text signal to report). The backend echoes the
 * sent title back verbatim on the 200 (live-confirmed), so the returned `SessionSummary.title`
 * is read from the RESPONSE, not recomputed locally.
 *
 * @throws {AssistantApiError} on a non-2xx response.
 */
export async function createChatSession(
  graphId: string,
  firstMessageText: string
): Promise<SessionSummary> {
  const trimmedMessage = firstMessageText.trim();
  const endpoint = sessionsPath(graphId);

  const response = await authFetch(endpoint, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(
      buildCreateSessionBody(deriveSessionTitle(trimmedMessage))
    )
  });

  if (!response.ok) {
    throw new AssistantApiError(endpoint, response.status);
  }

  const raw: unknown = await response.json();

  return toSessionSummary(raw, { snippet: trimmedMessage });
}

/**
 * `GET /api/graphs/{graphId}/chat/{chatId}` (OP-4) — reads one stored session's metadata.
 * Designed for completeness/symmetry with OP-4's own DELETE (decisions-log.md "T060–T063": "no
 * case below requires `openSession()` to call it" — {@link listChatSessions}'s own
 * `SessionSummary` already carries the title a reopened session's row needs, so whether
 * `context.svelte.ts` (T066) also calls this is left to that task). `snippet` is `''` for the
 * same reason as {@link listChatSessions} — see {@link toSessionSummary}'s own doc comment.
 *
 * @throws {AssistantApiError} on a non-2xx response (including a documented `404` when
 *   `chatId` does not exist).
 */
export async function readChatSession(
  graphId: string,
  chatId: string
): Promise<SessionSummary> {
  const endpoint = sessionPath(graphId, chatId);
  const response = await authFetch(endpoint);

  if (!response.ok) {
    throw new AssistantApiError(endpoint, response.status);
  }

  const raw: unknown = await response.json();

  return toSessionSummary(raw, { snippet: '' });
}

/**
 * `DELETE /api/graphs/{graphId}/chat/{chatId}` (OP-4) — deletes a stored session (FR-023). The
 * 200 body is `NoData` (`twill-test/contracts/openapi.yaml`, `text/plain`) — drained via `.text()` and
 * discarded, never parsed as JSON (mirrors `src/lib/library/api.ts`'s own `parseNoData`
 * convention for the same response shape).
 *
 * @throws {AssistantApiError} on a non-2xx response.
 */
export async function deleteChatSession(
  graphId: string,
  chatId: string
): Promise<void> {
  const endpoint = sessionPath(graphId, chatId);
  const response = await authFetch(endpoint, { method: 'DELETE' });

  if (!response.ok) {
    throw new AssistantApiError(endpoint, response.status);
  }

  await response.text();
}

/**
 * Builds the OP-5 PUT (append) request body: one `question` entry followed by one `answer`
 * entry — `GraphChatQuestionAnswer`'s own `oneOf` shape (`twill-test/contracts/openapi.yaml`), mirroring
 * `tests/live/assistant.live.test.ts`'s own `buildQaAppendInput`. `displayedText` reuses
 * `question` verbatim: this feature has no separate "what the member typed" vs. "what was sent
 * to the model" distinction to carry (the streamed answer already mirrors the member's own
 * wording, FR-024a) — the WRITE side's `answer` is a plain string (unlike the READ side's
 * `{text, createdAt}` — see {@link readQaPairs}'s own doc comment for that asymmetry).
 */
function buildQaAppendBody(question: string, answer: string): unknown[] {
  return [
    { question: { text: question, displayedText: question } },
    { answer }
  ];
}

/**
 * `PUT /api/graphs/{graphId}/chat/{chatId}/qa` (OP-5) — appends one completed question-answer
 * pair to a stored session (data-model.md §5/§6: "the question-answer pair is appended to the
 * stored session only after the streamed response has completed"; FR-017a, D-015 —
 * `context.svelte.ts`'s own `#endTurn` is the ONLY intended caller, on the normal-completion
 * edge, never for an `ended-early` turn).
 *
 * @throws {AssistantApiError} on a non-2xx response.
 */
export async function appendQaPair(
  graphId: string,
  chatId: string,
  qa: ChatQaPair
): Promise<void> {
  const endpoint = qaPath(graphId, chatId);

  const response = await authFetch(endpoint, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(buildQaAppendBody(qa.question, qa.answer))
  });

  if (!response.ok) {
    throw new AssistantApiError(endpoint, response.status);
  }
}

/** A `question`-typed OP-5 GET entry's text — `displayedText` preferred ("Text of the question
 *  shown to the user in the UI", `twill-test/contracts/openapi.yaml` `GraphChatQuestionAnswerOutput`)
 *  falling back to `text` when malformed or absent (this module's "malformed reads like
 *  absent" posture). `undefined` when `value` is not a `question`-shaped entry at all — the
 *  signal {@link parseQaPairs} uses to also skip `context`/`attachment` entries. */
function readQuestionText(value: unknown): string | undefined {
  if (!isPlainObject(value)) {
    return undefined;
  }

  if (typeof value.displayedText === 'string') {
    return value.displayedText;
  }

  return typeof value.text === 'string' ? value.text : undefined;
}

/** An `answer`-typed OP-5 GET entry's text. The READ side wraps it as `{text, createdAt}`
 *  (`GraphChatQuestionAnswerOutput`, confirmed live — decisions-log.md "T060–T063": "genuinely
 *  different shapes for the same logical field on the two sides of one round trip"); a bare
 *  string is also tolerated defensively (the WRITE side's own shape, {@link buildQaAppendBody}
 *  — never observed on this READ path live, but a cheap, evidence-consistent tolerance). */
function readAnswerText(value: unknown): string | undefined {
  if (typeof value === 'string') {
    return value;
  }

  return isPlainObject(value) && typeof value.text === 'string'
    ? value.text
    : undefined;
}

/**
 * Reduces an OP-5 GET response (`GraphChatOutput[]`, `twill-test/contracts/openapi.yaml`) to this
 * feature's own flat {@link ChatQaPair}`[]`. The wire interleaves `context`/`attachment`
 * entries ahead of alternating `question`/`answer` pairs (that operation's own description);
 * this function walks the array in order, remembering the most recent `question` text and
 * emitting a pair the moment a matching `answer` follows it — silently skipping `context`/
 * `attachment` entries (this feature's internal model has no representation for `context`, and
 * see below for why `attachment` stays unrepresented too) and a dangling `answer` with no
 * preceding `question` (never fabricates one, mirrors the "malformed reads like absent" posture
 * the rest of this module uses).
 *
 * **`attachment` entries are DELIBERATELY never correlated onto any {@link ChatQaPair}
 * (T085, live-confirmed 2026-07-22)**: a live probe (disposable graph/session, framework write
 * policy sec 4.8) uploaded two attachments and interleaved their OP-6 writes around TWO OP-5 QA
 * appends — one attachment persisted BEFORE any question/answer existed, the second persisted
 * strictly AFTER the first pair's question/answer but BEFORE the second pair's — and every OP-5
 * GET read back afterward showed BOTH `attachment` entries grouped together at the very FRONT of
 * the array, ahead of EVERY `question`/`answer` entry, regardless of the chronological order
 * they were actually written in. This is exactly `twill-test/contracts/openapi.yaml`'s own prose read
 * literally ("`context`, `attachment`, followed by alternating `question`/`answer` pairs" — one
 * leading GROUP for the whole session), not a per-message interleave: the wire carries no signal
 * at all connecting a given `attachment` entry to the specific message that used it.
 * Guessing anyway — e.g. attaching every `attachment` entry to the first pair, since that is
 * where they happen to sit — would silently misrepresent which message actually carried a file
 * (a Principle II failure, strictly worse than showing none: decisions-log.md/this task's own
 * framing). This function therefore performs NO correlation and {@link ChatQaPair.attachments}
 * is never set here; `context.svelte.ts`'s `#messagesFromQaPair` falls back to `[]` for every
 * pair as a result. See contracts/backend-usage.md's OP-5/OP-6 entries and decisions-log.md
 * "T085" for the full evidence trail.
 */
function parseQaPairs(raw: unknown): ChatQaPair[] {
  const entries = Array.isArray(raw) ? raw : [];
  const pairs: ChatQaPair[] = [];
  let pendingQuestion: string | undefined;

  for (const entry of entries) {
    if (!isPlainObject(entry)) {
      continue;
    }

    const question = readQuestionText(entry.question);

    if (question !== undefined) {
      pendingQuestion = question;
      continue;
    }

    const answer = readAnswerText(entry.answer);

    if (answer !== undefined && pendingQuestion !== undefined) {
      pairs.push({ question: pendingQuestion, answer });
      pendingQuestion = undefined;
    }
  }

  return pairs;
}

/**
 * `GET /api/graphs/{graphId}/chat/{chatId}/qa` (OP-5) — reads a stored session's full
 * conversation back as this feature's own flat {@link ChatQaPair}`[]` (see {@link parseQaPairs}
 * for the wire reduction). `context.svelte.ts`'s `openSession()` (T066) is this function's
 * intended caller, rebuilding the message thread from the result.
 *
 * @throws {AssistantApiError} on a non-2xx response.
 */
export async function readQaPairs(
  graphId: string,
  chatId: string
): Promise<ChatQaPair[]> {
  const endpoint = qaPath(graphId, chatId);
  const response = await authFetch(endpoint);

  if (!response.ok) {
    throw new AssistantApiError(endpoint, response.status);
  }

  const raw: unknown = await response.json();

  return parseQaPairs(raw);
}

// ---------------------------------------------------------------------------
// Attachment references on a stored session (OP-6/OP-7) — US4, T065
// ---------------------------------------------------------------------------

/** `/api/graphs/{graphId}/chat/{chatId}/attachment[/{fileName}]` (OP-6/OP-7). */
function attachmentsPath(graphId: string, chatId: string): string {
  return `${sessionPath(graphId, chatId)}/attachment`;
}

/**
 * `PUT /api/graphs/{graphId}/chat/{chatId}/attachment` (OP-6) — persists attachment references
 * onto an already-created stored session, after the streamed turn that used them completes
 * (implementation-details.md "Attachment flow": "persisted attachment references are recorded
 * on the stored session ... after the streamed response completes"; FR-019). Each
 * `SentAttachment` maps field-for-field onto the wire's `GraphChatAttachment`
 * (`twill-test/contracts/openapi.yaml`: `{realName, name}`, both required) — `remoteFileName` becomes
 * `realName` (openapi's own description: "Actual name of the attachment stored with the graph,
 * including a unique identifier", the same backend-assigned concept {@link uploadAttachment}'s
 * own doc comment discusses), `name` passes through unchanged.
 *
 * **Live-confirmed (T077, 2026-07-21, staging graph `q4gwn`)**: a live probe first sent a
 * SYNTHETIC, never-uploaded `realName`, which confirmed this function's request SHAPE is correct
 * (the bare, unwrapped array-item form — wrapping it instead fails on a missing key) but failed a
 * SECOND, value-level backend validation (`400 "Invalid input format for graph chat streaming
 * attachment item."`). A follow-up probe using a REAL upload's `realName` — the BARE
 * `remoteNameFor(fileName)` value {@link uploadAttachment} now returns as `remoteFileName`, not
 * the `graphId`-prefixed form it used to construct — was ACCEPTED with a `200`, and the session's
 * attachment list updated. decisions-log.md "T060–T063" records the earlier, now-resolved
 * finding; "T077" records this one.
 *
 * @throws {AssistantApiError} on a non-2xx response.
 */
export async function persistAttachmentReference(
  graphId: string,
  chatId: string,
  attachments: readonly SentAttachment[]
): Promise<void> {
  const endpoint = attachmentsPath(graphId, chatId);

  const response = await authFetch(endpoint, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(
      attachments.map((attachment) => ({
        realName: attachment.remoteFileName,
        name: attachment.name
      }))
    )
  });

  if (!response.ok) {
    throw new AssistantApiError(endpoint, response.status);
  }
}

/**
 * `DELETE /api/graphs/{graphId}/chat/{chatId}/attachment/{fileName}` (OP-7) — removes one
 * previously persisted attachment reference from a stored session (implementation-details.md
 * "Attachment flow": "removing one uses the corresponding DELETE"; FR-019). The path's
 * `{fileName}` segment is documented as "the realName (the actual file name)"
 * (`twill-test/contracts/openapi.yaml` `removeGraphChatAttachment`) — i.e. a
 * {@link SentAttachment.remoteFileName}, NOT its display `name`; this parameter is named to
 * match, for consistency with {@link persistAttachmentReference}'s own vocabulary.
 * Percent-encoded the same way every other path segment in this module is.
 *
 * Same live-confirmed status as {@link persistAttachmentReference} — see that function's own doc
 * comment; this operation removes what that one adds, so it shares its live-verified value-level
 * grammar (the BARE `remoteNameFor`-derived name, never `graphId`-prefixed).
 *
 * @throws {AssistantApiError} on a non-2xx response.
 */
export async function removeAttachmentReference(
  graphId: string,
  chatId: string,
  remoteFileName: string
): Promise<void> {
  const endpoint = `${attachmentsPath(graphId, chatId)}/${encodeURIComponent(remoteFileName)}`;
  const response = await authFetch(endpoint, { method: 'DELETE' });

  if (!response.ok) {
    throw new AssistantApiError(endpoint, response.status);
  }
}
