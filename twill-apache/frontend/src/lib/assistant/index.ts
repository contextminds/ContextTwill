/**
 * Public surface of the AI assistant chat feature (011-ai-assistant, T016).
 *
 * Normative artifacts: data-model.md (§1 wire, §2 turn request, §3 internal model, §4 turn state
 * machine, §5 session bootstrap), contracts/backend-usage.md (OP-1..OP-8) and
 * contracts/assistant-page.md (UI/behavior). This barrel is importable ONLY via `$lib/assistant`
 * — the internal module paths it re-exports from (`./types`, `./ndjson`, `./envelopes`, …) are
 * not themselves a contract, mirroring `$lib/config` / `$lib/item-detail` / `$lib/admin`.
 *
 * The one sanctioned exception is the leaf-module tests: per tasks.md's "Leaf-module rule",
 * `./types`, `./ndjson` and `./envelopes` (joined from US3 by `./attachments`) carry zero
 * `$lib`/`$app` imports so `tests/live/assistant.live.test.ts` — no SvelteKit runtime, no
 * `$lib`/`$app` resolution at all — can import them directly by relative path instead. `./api`
 * and `./context.svelte` are NOT leaves (both import `$lib/auth`; `./context.svelte` also
 * `$lib/config`/`$lib/shell`) and carry no such exception. This barrel is the APP's import path;
 * it is not, and is never meant to be, the live tier's.
 *
 * At T016 this barrel fronted only the Foundational leaf substrate built so far: the wire and
 * internal model vocabulary (`./types`), the NDJSON transport-framing reader (`./ndjson`), and
 * the envelope-to-event semantics layer (`./envelopes`). It is EXTENDED, never replaced, by later
 * tasks. T035 (US1, DONE) added the first two:
 *
 * - `./context.svelte` (US1, T025 — importing `$lib/auth`, `$lib/config`, `$lib/shell` and this
 *   feature's own leaves): `AssistantContext`, the runes-class turn state machine, and its
 *   `TurnPhase` phase-value type. Extended IN PLACE — new members on the same class, this
 *   barrel's export of it unchanged in shape — by US2's answer-send path (T043), US3's
 *   attachment wiring (T055) and US4's session lifecycle (T066, DONE: `sessions`,
 *   `activeSessionId`, `newChat()`, `loadSessions()`, `openSession()`, `deleteSession()`).
 * - `./api` (US1, T024 — the first member importing `$lib/auth`): `streamTurn()` over
 *   `authFetch`, plus its request/init parameter shapes and shared error class. Extended IN
 *   PLACE by US3's `uploadAttachment()` (T052, barrel-exported at T055) and US4's session
 *   operations OP-3..OP-7 (T065): `listChatSessions`/`createChatSession` (OP-3),
 *   `readChatSession`/`deleteChatSession` (OP-4), `appendQaPair`/`readQaPairs` (OP-5) and
 *   `persistAttachmentReference`/`removeAttachmentReference` (OP-6/OP-7), plus the `ChatQaPair`
 *   shape and re-exported error class. T065's own report deferred their barrel export to T066,
 *   below, alongside the store members that actually consume the OP-3..OP-5 subset
 *   (`context.svelte.ts`'s own header records why OP-6/OP-7 are exported here for completeness —
 *   matching this barrel's own established "export the whole of `./api.ts`'s surface" convention
 *   — without yet being wired into the store: no US4 pin requires it, and OP-6/OP-7 are still
 *   live-blocked by E-4).
 *
 * `./attachments` (US3, T051, LEAF) and `./chat-graph` (US4, T064 — pulled forward into the US3
 * wave per decisions-log.md "US3 scheduling ruling": attachment upload operationally needs a
 * resolved chat-graph id) joined this barrel at T055, which also wired both into
 * `AssistantContext.send` (US3, module `./context.svelte`'s own header): draft-attachment
 * format/size validation (`validateAttachment`, `ACCEPTED_EXTENSIONS`, `MAX_ATTACHMENT_BYTES`)
 * and lazy per-user/per-workspace chat-graph resolution/persistence (`resolveChatGraphId`,
 * `ChatGraphError`), respectively.
 *
 * `./draft-storage` (Phase 7 — Polish, T070, LEAF): `draftStorageKey`/`loadDraft`/`saveDraft`/
 * `clearDraft`, the FR-025 cross-expiry persistence for the composer's draft TEXT only —
 * consumed exclusively by `AssistantPane.svelte` (its own "DRAFT PERSISTENCE" header paragraph
 * documents the single-effect wiring); no store member consumes it, so `./context.svelte` is
 * unchanged by this addition.
 *
 * `./context.svelte` (Phase 8 Convergence, T079, this barrel EXTENDED — the user-reported bug: a
 * member who clicks away from the assistant page mid-turn must not silently lose the running
 * answer): `getAssistantContext(workspaceId)`/`resetAssistantStore()` join this barrel alongside
 * `AssistantContext` itself — see their own re-export doc comment below for the module-level
 * per-workspace registry and shared `beforeunload` exit guard they front.
 */

export type {
  // Wire — the NDJSON stream, exactly one key present per line (data-model.md §1)
  StreamEnvelope,
  ToolDataWire,
  InteractionWire,
  // Internal model — the domain-blind shapes `context.svelte.ts` holds and
  // `src/lib/components/assistant/**` renders from (data-model.md §3)
  MessageId,
  UserMessage,
  AssistantMessage,
  StructuredQuestion,
  Activity,
  DraftAttachment,
  SentAttachment,
  SessionSummary
} from './types';

// NDJSON transport framing (data-model.md §1, wire lines): raw `JSON.parse` results off a
// `ReadableStream`, in wire order, with no envelope interpretation — see `./ndjson`'s own header.
export type { NdjsonReader, NdjsonDiagnostics } from './ndjson';
export { readNdjsonLines } from './ndjson';

// Envelope semantics (data-model.md §1 -> §3): one already-parsed wire line resolved into a
// typed `AssistantStreamEvent`, or `null` for an unrecognized shape (D-001) — see `./envelopes`'s
// own header.
export type { AssistantStreamEvent } from './envelopes';
export { parseEnvelope } from './envelopes';

// Turn state machine (data-model.md §4; US1, T025): `AssistantContext`, the runes-class store
// backing one turn thread, plus its `TurnPhase` phase-value union. See `./context.svelte`'s own
// header for the coalescing tick and open-tail-rendering mechanics this class implements.
//
// PAGE-SURVIVING LIFETIME (T079, Phase 8 Convergence): `getAssistantContext(workspaceId)` — a
// module-level per-workspace registry/factory, mirroring `$lib/upload`'s own module-scope-survives-
// the-whole-SPA-session shape — is the ONLY way `AssistantPane.svelte` obtains its store as of this
// task, so a turn still streaming when the member navigates away (to another route, or to a
// different workspace) keeps running and is exactly where they left it on return; the FIRST call
// for a workspace id constructs and retains a fresh instance, every LATER call for the SAME id
// returns that SAME live instance. `resetAssistantStore()` tears down and forgets every registered
// instance (this feature's sign-out/test-isolation seam, mirroring `upload.reset()` — wired into
// `resetShellContext()` the same way) and also removes the shared cross-workspace `beforeunload`
// exit guard those instances drive while any one of them is `'streaming'` — see `./context.svelte`'s
// own header ("PAGE-SURVIVING LIFETIME & SHARED EXIT GUARD") for the full design record. The class
// itself stays directly constructible (`new AssistantContext({ workspaceId })`) for callers that
// genuinely want a standalone instance, e.g. this feature's own tests.
export type { TurnPhase } from './context.svelte';
export {
  AssistantContext,
  getAssistantContext,
  resetAssistantStore
} from './context.svelte';

// Backend transport (contracts/backend-usage.md OP-1; US1, T024): `streamTurn()` over
// `authFetch` — the only generator this feature calls — plus its request/init parameter shapes
// and the shared non-2xx error class (mirrors `ItemDetailApiError`/`AdminApiError`). See
// `./api`'s own header for the silent-scope-trap warning on `StreamTurnParams.workspace` and the
// deliberate default `sessionExpiryStatuses` (D-018).
export type {
  TurnMessage,
  StreamTurnParams,
  StreamTurnInit,
  UploadAttachmentParams,
  UploadAttachmentInit
} from './api';
export { AssistantApiError, streamTurn, uploadAttachment } from './api';

// Stored-session lifecycle (contracts/backend-usage.md OP-3..OP-7; US4, T065, barrel-exported at
// T066): `./context.svelte`'s `AssistantContext` (above) is the sanctioned consumer of the OP-3
// GET/PUT, OP-4 GET/DELETE and OP-5 GET/PUT subset (`loadSessions()`, lazy creation inside
// `#persistCompletedTurn`, `openSession()`, `deleteSession()`) — see that class's own header for
// the DEFER-UNTIL-COMPLETION lazy-creation strategy. `ChatQaPair` is the flattened
// question/answer shape `appendQaPair`/`readQaPairs` exchange; `persistAttachmentReference`/
// `removeAttachmentReference` (OP-6/OP-7) are exported for barrel completeness — matching every
// other function `./api.ts` defines — but are NOT yet wired into the store (no US4 pin requires
// it, and `./api.ts`'s own header records both as live-blocked by E-4).
export type { ChatQaPair } from './api';
export {
  appendQaPair,
  createChatSession,
  deleteChatSession,
  listChatSessions,
  persistAttachmentReference,
  readChatSession,
  readQaPairs,
  removeAttachmentReference
} from './api';

// Attachment validation (US3, T051, LEAF; barrel-exported at T055): format/size acceptance
// ahead of upload, run before a file is ever staged as a draft — see `./attachments`'s own
// header for the D-019 rationale. `remoteNameFor` (T076, Phase 8) joined this leaf to derive an
// OP-2-safe upload path segment from an arbitrary display filename — `./api.ts`'s
// `uploadAttachment` is the sanctioned consumer (see that function's own header), exported here
// too for barrel completeness and any future direct caller.
export {
  ACCEPTED_EXTENSIONS,
  MAX_ATTACHMENT_BYTES,
  remoteNameFor,
  validateAttachment
} from './attachments';

// Chat-graph resolution (US4, T064, pulled forward into the US3 wave; barrel-exported at T055):
// lazy per-user, per-workspace chat-graph bootstrap that US3's attachment upload depends on —
// see `./chat-graph`'s own header for the D-013 flow and the legacy-settings-pair
// reconciliation.
export type { ResolveChatGraphIdParams } from './chat-graph';
export { ChatGraphError, resolveChatGraphId } from './chat-graph';

// Draft persistence across session expiry (Phase 7 — Polish, T070; spec.md FR-025;
// data-model.md §6 "Local, across expiry"): the composer draft is the ONLY thing this feature
// carries across a real navigation away and back — see `./draft-storage`'s own header for the
// total/never-throws contract and `AssistantPane.svelte`'s "DRAFT PERSISTENCE" header paragraph
// for the single-effect wiring that consumes it.
export {
  clearDraft,
  draftStorageKey,
  loadDraft,
  saveDraft
} from './draft-storage';

// Tool-id → member-facing activity label (spec.md FR-005; research.md D-002): what the activity
// indicator shows while a `toolData` line's phase carries no backend `context` string — see
// `./tool-ids`/`./tool-labels`'s own headers for the bm-php `tool-defs.template.json` id set they
// mirror, the by-hand coupling that keeps them in sync, and the mechanical fallback for an id
// added there ahead of a label here. Consumed by `./context.svelte`'s `#applyEvent`; exported
// for reuse by any later surface that has a raw tool id to render.
export type { AssistantToolId } from './tool-ids';
export { ASSISTANT_TOOL_IDS, isAssistantToolId } from './tool-ids';
export { toolLabel } from './tool-labels';
