/**
 * The AI assistant's runes-class turn store: {@link AssistantContext} (feature 011-ai-assistant,
 * US1, T025). Governing artifact: data-model.md §4 (the turn state machine —
 * `idle → streaming → {idle | awaiting-answer | ended-early}` — and its seven invariants, each
 * cited on the member that honors it below), together with §3 (the internal message model this
 * class holds and mutates) and §6 (the persistence boundary: most of what this class owns is
 * `Client, per turn` or `Client, per page` and never written to the server — the one exception,
 * added by US4/T066, is the session-lifecycle write hooked at the normal-completion edge; see
 * {@link AssistantContext.#persistCompletedTurn}).
 *
 * PINNED PUBLIC SLICE (decisions-log.md "T018–T021", `AssistantPane.svelte.test.ts`, T019): the
 * constructor and `messages` / `activity` / `selectedItemUri` / `select()` / `clearSelection()`
 * are pinned ahead of this task and MUST keep this exact shape — `AssistantPane` (T029)
 * constructs `new AssistantContext({ workspaceId })` and reads only that slice for its own
 * mounting/geometry concerns. Every other member below is this task's own design, built to leave
 * clean extension seams for US2 (T043 — the structured-question ANSWER path, `awaiting-answer` →
 * `answeredAt`), US3 (T055, DONE — {@link draftAttachments}/{@link addFiles}/
 * {@link removeDraft}, plus upload-before-send inside {@link send}: non-rejected drafts upload
 * via `./chat-graph`'s `resolveChatGraphId` + `./api`'s `uploadAttachment` BEFORE the turn is
 * built — see {@link send}'s own "ATTACHMENTS" paragraph for the all-or-nothing contract and the
 * upload-failure design call) and US4 (T066, DONE — {@link sessions}/{@link activeSessionId}/
 * {@link newChat}/{@link loadSessions}/{@link openSession}/{@link deleteSession}). Session
 * persistence is hooked EXCLUSIVELY on the normal-completion edge — `#runTurn` awaits
 * {@link AssistantContext.#persistCompletedTurn} right after a `'completed'`
 * {@link AssistantContext.#endTurn} call returns a finalized message; that method itself stays
 * synchronous. {@link AssistantContext.#persistCompletedTurn}'s own doc records the full design,
 * including the DEFER-UNTIL-COMPLETION strategy this class uses for lazy session creation (a
 * stored session is created on the first NORMAL completion, never eagerly at {@link send} time —
 * decisions-log.md "T060–T063" DESIGN RULING 2 left this choice open; this task's own report
 * records why defer was chosen over eager-create-plus-rollback).
 *
 * NOT a leaf module (tasks.md "Leaf-module rule"): imports `$lib/auth` (`SessionExpiredError`),
 * `$lib/config` (the active `companyName`) and `$lib/shell` (the frozen `workspaceId`'s NAME
 * form) alongside `$lib/markdown` (the streaming render machine) and this feature's own `./api`,
 * `./ndjson`, `./envelopes`, `./types` — mirrors `ItemDetailContext`'s / `AdminContext`'s
 * identical non-leaf status; together with `./api`, this is the only part of
 * `src/lib/assistant/` allowed to import `$lib`/`$app`.
 *
 * RE-RENDER COALESCING (D-010, "~50–100 ms render tick"): incoming `data` text is buffered in
 * {@link AssistantContext.#unflushedText} — a plain field, touched on every chunk — and only
 * merged into the reactive message (via `$lib/markdown`'s `appendChunk`) on a periodic
 * {@link COALESCE_INTERVAL_MS} timer, so a Svelte re-render happens a handful of times per
 * second rather than once per NDJSON line (research.md D-010's own cost rationale: "16 ms is
 * wasted work... the real bottleneck is Svelte re-rendering rather than parsing"). The timer
 * runs only while a turn is in flight (started in {@link AssistantContext.#runTurn}, stopped the
 * instant the turn ends, by whichever route) and every turn-ending path flushes any remaining
 * buffered text before finalizing, so no trailing text is ever lost to an unlucky tick boundary.
 *
 * OPEN-TAIL RENDERING (T011 guidance, decisions-log.md "T017" point 3): data-model.md §3
 * deliberately excludes the still-open (not yet sealed) tail block from
 * `AssistantMessage` itself ("The still-open tail... is not stored on this message") — sealing is
 * a `$lib/markdown/stream.ts` concept, not a wire/persistence one. This class keeps that tail
 * (`MarkdownStreamState.openBlocks`) in a private, message-scoped reactive slice instead, exposed
 * via {@link AssistantContext.openBlocksFor} — a consumer renders one assistant message as
 * `[...message.sealed, ...openBlocksFor(message.id)]`, open-block-wholly-replaced-per-tick, never
 * diffed, exactly as T011 documents. Empty for every id except the one turn currently streaming.
 *
 * INACTIVITY TIMEOUT (T083, FR-017's "or times out" half; SC-009's "never a permanently stuck
 * progress indicator"): a response can be accepted (2xx) and then simply stop producing NDJSON
 * bytes without ever closing or erroring — nothing about `for await`-ing a body that never yields
 * again, nor `streamTurn` itself, would otherwise resolve or reject, so {@link
 * AssistantContext.phase} would stay `'streaming'` forever. {@link AssistantContext.#runTurn}
 * arms a window ({@link AssistantContext.#inactivityTimeoutMs}, constructor-injectable,
 * DEFAULTING to {@link DEFAULT_INACTIVITY_TIMEOUT_MS}) the instant a turn starts and re-arms it on
 * every received NDJSON line ({@link AssistantContext.#armInactivityTimer}) — an INACTIVITY
 * window, never a total-turn-duration budget, so a slow-but-healthy stream with sub-window gaps
 * between lines completes normally no matter how long it runs in total. Firing the timer is a
 * TRANSPORT signal (silence on the stream), never a content heuristic, so it stays inside
 * D-006/FR-017b's bounds; {@link AssistantContext.#onInactivityTimeout} mirrors {@link
 * AssistantContext.stop}'s own synchronous finalize-then-abort shape but routes through {@link
 * AssistantContext.#endTurn} with `'failed'` — never `'stopped'` — so a stall stays
 * distinguishable from a deliberate member stop (`AssistantMessage.svelte` renders the error line
 * + Retry only for `'failed'`). The timer is cleared, alongside {@link
 * AssistantContext.#coalesceTimer}, on every turn-ending route, so it can never fire after a turn
 * has already ended another way.
 *
 * PAGE-SURVIVING LIFETIME & SHARED EXIT GUARD (T079, Phase 8 Convergence — the user-reported bug:
 * a member who asks a question and clicks away to check something must not silently lose the
 * answer, live or on return): this class's own constructor/instance shape is UNCHANGED — `new
 * AssistantContext({ workspaceId })` still works exactly as before (every pre-T079 test in
 * `context.svelte.test.ts` constructs one directly). What changed is who calls it and how long the
 * result lives. {@link getAssistantContext}, a module-level per-workspace registry/factory added by
 * this task, is now the ONLY way `AssistantPane.svelte` obtains its store — mirrors
 * `src/lib/upload/context/index.svelte.ts`'s own proven "module-scope state survives the whole SPA
 * session" shape (the task's own explicit instruction to reuse that shape rather than invent a
 * parallel mechanism), adapted to this feature's per-workspace (not singleton) instances: the FIRST
 * call for a given `workspaceId` constructs and retains a fresh instance; every LATER call for the
 * SAME id returns that SAME live instance. A turn still `'streaming'` when the member navigates away
 * (to another route, or to a different workspace) therefore keeps running — never aborted, never
 * `destroy()`-ed, since `AssistantPane`'s own unmount effect no longer calls it at all (that
 * component's own header records the Green-time change) — and is exactly where they left it,
 * completed if it finished while they were away (FR-017a/D-015's normal persistence path already
 * covers that), the moment {@link getAssistantContext} is called again for the same workspace.
 * WORKSPACE-SWITCH RULING (settled — mirrors `#inFlightUploads`'s own "across every workspace
 * slice, not just the currently-attached one" precedent): switching workspace does NOT abort the
 * OLD workspace's in-flight turn either; each workspace id gets its own fully independent,
 * equally long-lived registry instance. {@link resetAssistantStore} is the seam that now
 * legitimately owns teardown (mirrors `upload.reset()`'s "discards every workspace's slice...
 * removes the beforeunload guard"): it {@link AssistantContext.destroy}s and forgets every
 * registered instance — wired into `resetShellContext()` (`$lib/shell`) as this feature's
 * sign-out/test-isolation seam, the same way `upload.reset()` already is there.
 *
 * The ONLY thing that still warns a member before losing an in-flight turn is a REAL tab/window
 * exit — never an in-app navigation, which the paragraph above establishes must stay completely
 * silent. The shared `beforeunload` guard (module-level `syncBeforeUnloadGuard`, mirroring
 * `#syncBeforeUnloadGuard`/`#inFlightUploads` from the same upload precedent) registers a single
 * `window` listener while >=1 registered instance, across EVERY workspace, is currently
 * `'streaming'`, and removes it the instant that shared count reaches zero — including on the
 * `awaiting-answer` terminal state (D-004: an `interaction` line ends the turn NORMALLY, so a guard
 * left armed there would nag on every later tab close for the rest of the session, not just this
 * one turn's). Every {@link AssistantContext.phase} assignment in this class funnels through the
 * private {@link AssistantContext.#setPhase} helper specifically so this shared count can never
 * drift out of sync with what is actually streaming, anywhere — see that method's own doc.
 *
 * OP-1's ATTACHMENT JOIN KEY IS BUILT HERE, NOT IN `./api.ts` (T086, Phase 9 Convergence;
 * FR-019; contracts/backend-usage.md "OP-1 request grammar"; decisions-log.md "T077"/"T086"):
 * `SentAttachment.remoteFileName` (`./types.ts`) has TWO required wire forms depending which
 * endpoint reads it — OP-6/OP-7 (`persistAttachmentReference`/`removeAttachmentReference`) need
 * it BARE, exactly as `./api.ts`'s `uploadAttachment` returns it and as it sits, unchanged,
 * on every {@link UserMessage.attachments}; OP-1 (`streamTurn`) needs it as the FULL S3 key
 * `` `maps/{graphId}/{bareName}` `` instead — live-confirmed: the bare form does not error there,
 * it simply never resolves, so the model silently never sees the file. {@link
 * AssistantContext.#runTurn}'s own private {@link AssistantContext.#resolveWireAttachments}
 * builds that prefixed value FRESH, at the `streamTurn` call boundary, from the still-bare stored
 * reference — `SentAttachment` itself is never mutated, and the SAME bare reference still reaches
 * {@link AssistantContext.#persistCompletedTurn} (OP-6) once the turn completes. The graph id it
 * needs comes from {@link AssistantContext.#resolveGraphId}, which now CACHES its result on
 * {@link AssistantContext.#chatGraphId} once resolved — see that method's own doc for why a
 * fresh `./chat-graph.ts` round trip on every call would otherwise be needed (that module's own
 * single-flight dedupe covers only concurrent callers, not a later {@link AssistantContext.retry}
 * on an already-settled resolution).
 *
 * {ERROR} STREAM ROW FAILS THE TURN (T089, FR-017/FR-017a/FR-017b; decisions-log.md "T089"): the
 * backend is expected to start emitting an optional structured `{error: "<description>"}` NDJSON
 * row — NOT yet on the wire today, so its absence is the normal case, never a defect; every
 * existing fixture/live probe keeps passing untouched. `./envelopes`'s `parseEnvelope` (T089) turns
 * it into {@link AssistantStreamEvent}'s sixth `error` kind; this class ends the turn on it INSIDE
 * {@link AssistantContext.#runTurn}'s own NDJSON read loop — deliberately NOT inside {@link
 * AssistantContext.#applyEvent}, whose switch has no `'error'` case at all (see that method's own
 * doc) — via the SAME `#endTurn(seq, 'failed')` outcome a transport rejection or {@link
 * AssistantContext.#onInactivityTimeout} already produce: already-rendered text stays visible
 * (invariant 3), the message is marked `incomplete: 'failed'`, and — the consequence this task
 * exists to prevent — {@link AssistantContext.#persistCompletedTurn} never runs for this turn, so a
 * truncated answer can never reach the stored session as a finished exchange (FR-017a). THIS IS NOT
 * A D-006/FR-017b VIOLATION: those forbid classifying failure by INSPECTING THE ASSISTANT'S ANSWER
 * TEXT (`data` CONTENT) — an `error` line is a distinct, structured top-level wire KEY, the same
 * category of signal as a non-2xx status or {@link AssistantContext.#onInactivityTimeout}'s own
 * stalled-stream detection, never content sniffing. THE HAZARD THIS ROUTE IS BUILT AROUND: {@link
 * AssistantContext.#endTurn} gates on `seq` but never bumps it, so ending the turn from inside
 * {@link AssistantContext.#applyEvent} and letting the read loop keep running would let the SAME
 * still-matching `seq` reach `#runTurn`'s own post-loop `#endTurn(seq, 'completed')` call too,
 * silently overwriting `'failed'` with `'completed'` and firing persistence on a truncated answer —
 * so the loop `return`s immediately once it sees `kind: 'error'`, before that post-loop call is
 * ever reached, and any event already buffered behind the error line in the SAME chunk is never
 * even looked at (the loop's own inline comment records why aborting `controller` there is safe
 * without {@link AssistantContext.#onInactivityTimeout}'s own captured-controller/`catch`-observes-
 * `aborted` dance: this route `return`s rather than throwing, so `#runTurn`'s `catch` block is
 * never reached by it at all). T090 (decisions-log.md "T090") decided the event's own optional
 * `message` is a developer DIAGNOSTIC ONLY — logged via `console.warn('[assistant] ...',
 * event.message)` in that same read-loop branch — never persisted or rendered to the member: a
 * server-authored English description cannot be routed through the cs/en catalog, and FR-017's
 * "report the failure in the conversation" is already satisfied by the `assistant_error` line +
 * Retry the `'failed'` outcome above already drives.
 */

import { SessionExpiredError } from '$lib/auth';
import { config } from '$lib/config';
import {
  appendChunk,
  createStreamState,
  finalize,
  parseBlocks
} from '$lib/markdown';
import type { Block, MarkdownStreamState } from '$lib/markdown';
import { registerSignOutTeardown, shell } from '$lib/shell';

import {
  appendQaPair,
  createChatSession,
  deleteChatSession,
  listChatSessions,
  persistAttachmentReference,
  readQaPairs,
  streamTurn,
  uploadAttachment
} from './api';
import type { ChatQaPair, TurnMessage } from './api';
import { remoteAttachmentKey, validateAttachment } from './attachments';
import { resolveChatGraphId } from './chat-graph';
import { parseEnvelope } from './envelopes';
import type { AssistantStreamEvent } from './envelopes';
import { readNdjsonLines } from './ndjson';
import { toolLabel } from './tool-labels';
import type {
  Activity,
  AssistantMessage,
  DraftAttachment,
  MessageId,
  SentAttachment,
  SessionSummary,
  UserMessage
} from './types';

/**
 * The re-render coalescing tick (module header; research.md D-010) — chosen at the midpoint of
 * the documented "~50–100 ms" range, mirroring `$lib/markdown/stream.ts`'s own precedent of
 * picking one clean constant inside a documented gray zone (`HOLD_CAP`). Local to this module;
 * no other file needs it.
 */
const COALESCE_INTERVAL_MS = 75;

/**
 * The production default for {@link AssistantContext.#inactivityTimeoutMs} (T083, FR-017's "or
 * times out" half; SC-009's "never a permanently stuck progress indicator") — the window of
 * NDJSON silence after which an otherwise-accepted (2xx) stream is treated as stalled and the
 * turn is failed (module header "INACTIVITY TIMEOUT"). Chosen as a 2x+ safety margin over any
 * single documented inter-line gap: plan.md's live measurements record a first byte around 2.6s
 * and full turns of 7-11s, with tool-call/"thinking" pauses between paragraphs persisting for
 * single-digit SECONDS on real streams ({@link AssistantMessage.streaming}'s own field doc) — 20s
 * can never mistake one of those genuine pauses for a stall, while still bounding SC-009's
 * "permanently stuck" failure mode to a finite, reasonable wait (under 3x the slowest observed
 * full-turn ceiling) rather than an indefinite hang. Overridable per instance via the constructor
 * (`inactivityTimeoutMs`) — every test in `context.svelte.test.ts`'s own T083 describe block
 * passes a short explicit override so none of them waits out this real-world value; only
 * `e2e/assistant.e2e.ts`'s T083 case has no UI-reachable override and waits out this exact
 * default in real wall-clock time.
 */
const DEFAULT_INACTIVITY_TIMEOUT_MS = 20_000;

/**
 * The turn state machine's five phases (data-model.md §4 diagram). `'idle'` is also the value
 * before {@link AssistantContext.send} is ever called. There is deliberately no separate `'error'`
 * phase: contracts/assistant-page.md's States table glosses `ended-early` as "the error state"
 * when its reason is `'failed'`, but the wire-level machine — and this field — has only these
 * four; a consumer distinguishes the retry-worthy case via the current message's own
 * `incomplete: 'failed' | 'stopped'` (data-model.md §3), never a fifth phase value here.
 */
export type TurnPhase =
  'idle' | 'streaming' | 'awaiting-answer' | 'ended-early';

/**
 * {@link AssistantContext.#resolveTurnIdentity}'s return shape — the two OP-1 request fields
 * this class resolves itself rather than forwarding from a caller (`./api.ts`'s own header: both
 * are "caller-resolved parameters"). Not exported: internal to how {@link AssistantContext.send}
 * and {@link AssistantContext.retry} share one resolution with {@link AssistantContext.#runTurn}.
 */
interface TurnIdentity {
  /** The workspace's NAME form (e.g. `"ALLQA"`) — OP-1's `workspace` field
   *  (contracts/backend-usage.md OP-1 rule 1; research.md D-012's silent-scope trap: the URI
   *  form silently answers from an empty scope instead of erroring — a production-severity
   *  mistake, not a cosmetic one). */
  workspace: string;
  /** The active workspace configuration's `companyName` (research.md D-017) — OP-1's
   *  `clientName` field. Never hardcoded (Constitution I). */
  clientName: string;
}

/**
 * Maps one internal message to OP-1's wire `TurnMessage` shape (data-model.md §2) — a direct,
 * unfiltered field copy; `role` follows straight from `kind` (`'user'`/`'assistant'` only, so a
 * `'system'` role can never be constructed here, matching `./api.ts`'s own type-level guarantee).
 * `content` is the message's own current text: `raw` for an assistant turn, which — for a message
 * still mid-stream — is exactly what has arrived so far (never reached for a message this class
 * itself is actively populating; see {@link isHistoryEligible} for what filters out an
 * already-finished-but-incomplete one).
 */
function toTurnMessage(message: UserMessage | AssistantMessage): TurnMessage {
  return message.kind === 'user'
    ? { role: 'user', content: message.text }
    : { role: 'assistant', content: message.raw };
}

/**
 * Whether `message` belongs in a request's replayed history (backing
 * {@link AssistantContext.#buildHistory}) — every user message, plus every assistant message that
 * finished NORMALLY (`incomplete` unset). An assistant message ended early by a stop or a
 * transport failure is deliberately excluded from every LATER request's history, forever, even
 * though it stays fully visible in {@link AssistantContext.messages} (invariant 3): it was never a
 * genuine, trustworthy turn the model completed, so replaying its truncated/failed text back to
 * the model — including on {@link AssistantContext.retry}, which relies on this filter — would
 * risk confusing it about what it already said, rather than the clean "as if this attempt never
 * happened" resend `retry()`'s own contract (FR-017) calls for. This is a store-level design
 * decision the task's source artifacts leave open, not a data-model.md rule; a reviewer verifying
 * `retry()`'s exact wire behavior should read this function first.
 */
function isHistoryEligible(message: UserMessage | AssistantMessage): boolean {
  return message.kind === 'user' || message.incomplete === undefined;
}

/**
 * The question text a just-completed turn is answering (US4, T066) — `history`'s LAST entry (a
 * {@link TurnMessage}), when it is a `'user'` role entry, which it always is by construction for
 * every real caller: {@link AssistantContext.send} and {@link AssistantContext.answerQuestion}
 * both push a fresh {@link UserMessage} immediately before starting a turn, and
 * {@link AssistantContext.retry}'s own {@link isHistoryEligible} filter excludes the just-failed
 * assistant message that would otherwise sit between them, leaving the ORIGINAL user message as
 * `history`'s last eligible entry instead. `null` only defensively, for a shape none of this
 * class's own call sites ever actually produce — backs
 * {@link AssistantContext.#persistCompletedTurn}: a session/QA pair is never persisted without a
 * real question to pair the answer with.
 */
function lastUserMessageText(history: readonly TurnMessage[]): string | null {
  const last = history.at(-1);
  return last && last.role === 'user' ? last.content : null;
}

/**
 * Resolves `workspaceId`'s OP-1 wire value from the shell's workspace list — the OP-1
 * `workspace` field's required shape (contracts/backend-usage.md OP-1 rule 1; research.md D-012).
 *
 * TERMINOLOGY TRAP (decisions-log.md "T037/live-gate — D-012 FOUND LIVE"): OP-1's "`name` form"
 * names the `name` VARIANT of the wire `Id` pair (`id: [{uri: …}, {name: "ALLQA"}]`) — the value
 * `$lib/shell/api/id`'s `normalizeId` already prefers ("any usable name wins over any uri") and
 * stores as `Workspace.id` (the route slug `/w/ALLQA` IS this value). It is NOT `Workspace.name`,
 * the workspace's unrelated human display TITLE (e.g. `"TestBoard"`) — sending that instead
 * silently scopes OP-1 to an empty knowledge base rather than erroring (D-012's silent-scope
 * trap). This function previously returned `.name`; live verification caught it and the fix is
 * `.id`.
 *
 * Because the found record's `.id` is, by construction, the same string as the `workspaceId`
 * parameter once matched, this function's job reduces to an existence check against `shell`'s
 * current state: checks `shell.current` first (the common case: this store's frozen `workspaceId`
 * is, on every route this feature ships, the workspace the shell is currently active on — the
 * assistant page is never embedded for a workspace other than its own route's), falling back to a
 * scan of the full accessible `shell.workspaces` list. `null` only when `workspaceId` matches
 * neither — defensive; unreachable in practice, since `AssistantContext` is only ever constructed
 * once the ancestor layout's own config/workspace gate has already resolved this exact workspace
 * (mirrors `AdminContext`'s/`ItemDetailContext`'s identical "defensive, unreachable in practice"
 * posture for an analogous precondition).
 */
function resolveWorkspaceWireName(workspaceId: string): string | null {
  if (shell.current?.workspace.id === workspaceId) {
    return shell.current.workspace.id;
  }
  return (
    shell.workspaces.find((workspace) => workspace.id === workspaceId)?.id ??
    null
  );
}

/**
 * The AI assistant's turn store — constructed `new AssistantContext({ workspaceId })` (mirrors
 * `ItemDetailContext`'s / `DashboardContext`'s constructor shape; NOT a module-scope singleton
 * like `$lib/shell`'s `shell`). AS OF T079, the app never constructs one directly: the ONE live
 * instance per workspace is retained across the whole SPA session by the module-level
 * {@link getAssistantContext} registry below, so a turn survives an in-app navigation away and
 * back — see the module header's "PAGE-SURVIVING LIFETIME & SHARED EXIT GUARD" paragraph for the
 * full design and {@link resetAssistantStore} for the sign-out/test-isolation teardown seam. The
 * class itself stays directly constructible (every pre-T079 test in `context.svelte.test.ts` still
 * does) — only WHO calls the constructor and how long the result is retained changed. See the
 * module header for the governing artifact, the coalescing mechanism and the open-tail rendering
 * seam.
 */
export class AssistantContext {
  /** The conversation thread, oldest first — user and assistant turns interleaved
   *  (data-model.md §3). {@link send}/{@link retry} append to it; nothing in this class ever
   *  removes an entry (an `ended-early` message is kept forever, per invariant 3). Pinned slice
   *  (T019). */
  messages = $state<(UserMessage | AssistantMessage)[]>([]);

  /** The turn currently streaming's transient activity (data-model.md §3, §6 "Client, per turn");
   *  `null` whenever no turn is in flight. Set to a bare `{state:'thinking'}` the INSTANT
   *  {@link send}/{@link retry} starts a turn — before any network response — so the indicator
   *  never waits for a `status`/`toolData` line that D-003 confirms may not arrive at all;
   *  updated verbatim from `status`/`toolData` events as they arrive (D-002/D-003/FR-005); reset
   *  to `null` the instant a turn ends by ANY route, honoring invariant 2 ("`awaiting-answer`
   *  shows no running progress indicator") and, equally, that no other terminal state leaves one
   *  running either. Pinned slice (T019).
   */
  activity = $state<Activity | null>(null);

  /** The item-ref uri currently opening `ItemDetailPanel` beside the conversation, or `null`
   *  (D-020's frozen host seam) — set by {@link select}, cleared by {@link clearSelection}.
   *  Wholly independent of the turn machine: opening/closing the panel never touches
   *  {@link phase}/{@link messages}. Pinned slice (T019). */
  selectedItemUri = $state<string | null>(null);

  /** Local files attached to the composer before the message is sent, in selection order
   *  (US3, T055; data-model.md §6 "Client, per page"). Rejected entries stay in this list too
   *  (FR-020: "the member can still remove it") — {@link addFiles}/{@link removeDraft} are the
   *  only mutators; {@link send} clears it once a compose cycle is spent (see that method's own
   *  "ATTACHMENTS" paragraph for exactly when). */
  draftAttachments = $state<DraftAttachment[]>([]);

  /** Past chat sessions for this workspace's chat graph (US4, T066; data-model.md §6 "Client,
   *  per page") — `[]` until {@link loadSessions} populates it, or until this instance's own
   *  {@link #persistCompletedTurn} lazily creates the FIRST one and prepends it here (see that
   *  method's own doc). Whatever order the backend/that prepend produced — this class performs
   *  no sorting of its own; a consumer wanting a specific display order sorts by `updatedAt`
   *  itself. */
  sessions = $state<SessionSummary[]>([]);

  /** The currently open stored session's id, or `null` for a not-yet-persisted (or freshly
   *  {@link newChat}'d) thread (US4, T066; data-model.md §5/§6 "active session id"). Set by
   *  {@link openSession} and by {@link #persistCompletedTurn}'s lazy creation on the FIRST
   *  normal turn completion; cleared by {@link newChat} and by {@link deleteSession} when the
   *  deleted session is this one. Doubles as {@link #persistCompletedTurn}'s own "is there
   *  already a session to append to" signal — `null` there always means "create one first". */
  activeSessionId = $state<string | null>(null);

  /** The turn state machine's current phase (data-model.md §4; see {@link TurnPhase}). Read by
   *  {@link composerDisabled} and by a consumer wanting to render `ended-early`'s retry
   *  affordance from the current message's own `incomplete` reason. */
  phase = $state<TurnPhase>('idle');

  /** The currently-streaming message's open (not-yet-sealed) tail render — module header "OPEN-
   *  TAIL RENDERING". Backing store for {@link openBlocksFor}; never read directly by a consumer
   *  (the id-guarded method is the public surface, so a stale render can never leak onto the
   *  wrong message). Empty whenever nothing is streaming. */
  #openBlocks = $state<Block[]>([]);

  /** The frozen seam's workspace id (mirrors `ItemDetailContext`'s D-IMPL-3 posture) — captured
   *  once at construction, used for every {@link resolveWorkspaceWireName} lookup this instance
   *  makes. Never re-read from `$lib/shell`'s current workspace directly. REACHABLE STALENESS (US1
   *  backbone review): the assistant route stays mounted across an IN-PLACE workspace switch —
   *  same route id, only the `[workspaceId]` dynamic segment changes, so Svelte reuses the
   *  component instance instead of remounting it (`AdminPage.svelte`'s own "WORKSPACE-SWITCH
   *  RESEED" comment documents the identical mechanics for its own workspace-scoped child
   *  state) — so this field silently keeps its construction-time value while the real workspace
   *  moves on. MITIGATION (US1 backbone review, final form — supersedes an earlier "T033 MUST
   *  {#key}" draft of this note): `AssistantPane` itself recreates this context —
   *  `context = $derived(new AssistantContext({ workspaceId }))` — whenever its `workspaceId`
   *  prop changes, so T033's route needs no `{#key}` wrapper. Any OTHER consumer mounting this
   *  store must either do the same (recreate on a `workspaceId` change) or wrap its own mount in
   *  `{#key workspaceId}` — see {@link #resolveTurnIdentity}. */
  readonly #workspaceId: string;

  /** Monotonic per-instance client id counter backing every {@link MessageId} this class mints
   *  (mirrors `$lib/upload`'s `nextLocalId`/research.md D-010 precedent there: a plain counter is
   *  sufficient since uniqueness only needs to hold within one running instance, never
   *  `Date.now()`/`Math.random()`). Per-instance, not module scope — unlike upload's singleton,
   *  a fresh `AssistantContext` naturally starts a fresh sequence. */
  #idSeq = 0;

  /** Monotonic per-instance turn sequence — guards {@link #endTurn} against a stale/superseded
   *  turn's late settle clobbering a newer one, mirrors `ItemDetailContext`'s/`AdminContext`'s
   *  identical `#seq` idiom. Bumped by {@link #runTurn} (a new turn starting), {@link send}'s own
   *  attachment-upload preamble (US3, T055 — guards the SAME way against a {@link stop}/
   *  {@link destroy} landing while an upload no `AbortSignal` can reach is still in flight; see
   *  {@link send}'s "ATTACHMENTS" paragraph), {@link stop} and {@link destroy} (both invalidate
   *  whatever turn or upload was in flight). Plain field, never read reactively — consulted
   *  procedurally only. */
  #seq = 0;

  /** The in-flight turn's abort handle (research.md D-007: stop is client-side only, nothing is
   *  sent to the server), or `null` when idle. */
  #controller: AbortController | null = null;

  /** The in-flight turn's markdown streaming state (`$lib/markdown`'s `MarkdownStreamState`), or
   *  `null` when idle. Advanced by {@link #flushPending} on each coalescing tick and closed out
   *  by {@link #finalizeStreamState} on every turn-ending route. */
  #streamState: MarkdownStreamState | null = null;

  /** The id of the {@link AssistantMessage} the in-flight turn is populating, or `null` when
   *  idle — the guard behind {@link openBlocksFor} and every private mutator below. */
  #streamingMessageId: MessageId | null = null;

  /** Raw `data` text received since the last coalescing tick, not yet merged into
   *  {@link #streamState} (module header "RE-RENDER COALESCING"). Flushed by {@link #flushPending},
   *  called from the tick timer and, unconditionally, from every turn-ending route before
   *  finalizing — so no trailing text is ever lost to an unlucky tick boundary. */
  #unflushedText = '';

  /** The coalescing tick's timer handle (module header; D-010), or `null` when no turn is in
   *  flight — started in {@link #runTurn}, always stopped before the corresponding turn's state
   *  settles (every path calls {@link #stopCoalescing} before touching {@link phase}). */
  #coalesceTimer: ReturnType<typeof setInterval> | null = null;

  /** This instance's inactivity-timeout window (module header "INACTIVITY TIMEOUT"; T083) —
   *  captured once at construction from the caller's `inactivityTimeoutMs`, defaulting to
   *  {@link DEFAULT_INACTIVITY_TIMEOUT_MS}. Never re-read from the constructor options after
   *  this. */
  readonly #inactivityTimeoutMs: number;

  /** The inactivity timer's handle (module header "INACTIVITY TIMEOUT"; T083), or `null` when no
   *  turn is in flight — (re)armed by {@link #armInactivityTimer}, cleared by {@link
   *  #clearInactivityTimer} alongside {@link #coalesceTimer} on every turn-ending route, so it can
   *  never fire after a turn has already ended another way. */
  #inactivityTimer: ReturnType<typeof setTimeout> | null = null;

  /**
   * This instance's resolved chat-graph id, cached after the FIRST successful resolution — `null`
   * until then (T086, module header). A chat-graph id is a property of `(workspaceId, userId)`,
   * both fixed for this instance's whole {@link #workspaceId}-scoped lifetime (module header
   * "PAGE-SURVIVING LIFETIME"), so once resolved it never needs re-fetching: `./chat-graph.ts`'s
   * own `resolveChatGraphId` single-flight-dedupes only CONCURRENT callers and issues a genuinely
   * fresh `GET /api/user/settings` for anything called after the previous resolution already
   * settled (that module's own doc) — this field is what lets {@link #resolveGraphId} avoid that
   * for every LATER call, on any call site, including a {@link retry} long after the {@link send}
   * that originally resolved it. Populated by {@link #resolveGraphId} itself and, redundantly but
   * harmlessly, by {@link #uploadPendingAttachments}'s own direct `resolveChatGraphId` call (so
   * the very first resolution — made there, not through {@link #resolveGraphId} — still primes
   * this cache for {@link #runTurn}'s own attachment-prefixing step moments later). Never cleared:
   * a failed resolution is simply never written here in the first place (mirrors
   * `./chat-graph.ts`'s own "a failed resolution never wedges a later attempt" posture at this
   * layer too), so there is nothing to reset.
   */
  #chatGraphId: string | null = null;

  /**
   * @param workspaceId - the frozen seam's workspace id, captured for the lifetime of this
   *   instance (mirrors `ItemDetailContext`'s constructor). Resolved to OP-1's wire `workspace`
   *   value via {@link resolveWorkspaceWireName} for every request this instance issues — see
   *   {@link #resolveTurnIdentity}.
   * @param inactivityTimeoutMs - overrides {@link #inactivityTimeoutMs} (module header
   *   "INACTIVITY TIMEOUT"; T083) — optional, defaulting to {@link
   *   DEFAULT_INACTIVITY_TIMEOUT_MS}. Exists as a testability seam: every real call site omits
   *   this and gets the production default; `context.svelte.test.ts`'s T083 cases pass a short
   *   explicit override so none of them waits out the real-world value.
   */
  constructor({
    workspaceId,
    inactivityTimeoutMs
  }: {
    workspaceId: string;
    inactivityTimeoutMs?: number;
  }) {
    this.#workspaceId = workspaceId;
    this.#inactivityTimeoutMs =
      inactivityTimeoutMs ?? DEFAULT_INACTIVITY_TIMEOUT_MS;
  }

  /**
   * Invariant 1 ("The composer is disabled for the whole of `streaming`; re-enabled on entering
   * ANY other state", FR-006a): `true` if and only if {@link phase} is `'streaming'`. The one
   * value a consumer needs for BOTH of `Composer`'s `disabled` and `streaming` props (T020's
   * pinned contract) — in this feature the two conditions coincide exactly, since nothing other
   * than an in-flight turn ever disables the composer.
   */
  get composerDisabled(): boolean {
    return this.phase === 'streaming';
  }

  /** Opens `ItemDetailPanel` for `uri` beside the conversation (D-020). Pinned slice (T019). */
  select(uri: string): void {
    this.selectedItemUri = uri;
  }

  /** Closes the item-detail panel. Pinned slice (T019). */
  clearSelection(): void {
    this.selectedItemUri = null;
  }

  /**
   * Validates and stages `files` as new {@link draftAttachments} entries, in the given order
   * (US3, T055; FR-019). Each file is checked once via `./attachments`'s `validateAttachment`
   * (format then size, D-019) and staged regardless of the outcome: a rejected file stays in
   * the list with its {@link DraftAttachment.rejected} reason set, exactly like an accepted one,
   * so the member can still remove it before sending (FR-020) — this method never uploads and
   * never throws. Two files sharing a name are two independent, independently-removable drafts;
   * this method never de-duplicates.
   */
  addFiles(files: File[]): void {
    for (const file of files) {
      this.draftAttachments.push({
        file,
        name: file.name,
        size: file.size,
        rejected: validateAttachment(file) ?? undefined
      });
    }
  }

  /**
   * Removes the {@link draftAttachments} entry at `index` (US3, T055; FR-019/FR-020: removable
   * whether rejected or not). {@link DraftAttachment} carries no id at all (data-model.md §3) —
   * the entry's array position is the only identity a caller (`Composer.svelte`'s own
   * `{#each drafts as draft, index}`) has to offer. A no-op for an out-of-range `index`
   * (defensive — unreachable through the pinned `Composer` contract in practice, a stale closure
   * over a since-shrunk list being the only theoretical route).
   */
  removeDraft(index: number): void {
    if (index < 0 || index >= this.draftAttachments.length) {
      return;
    }
    this.draftAttachments.splice(index, 1);
  }

  /**
   * The still-open (not yet sealed) tail render for message `id` — module header "OPEN-TAIL
   * RENDERING", T011's own guidance. `[]` for every id except the one turn currently streaming,
   * and `[]` whenever nothing is streaming at all — so a consumer can unconditionally render
   * `[...message.sealed, ...openBlocksFor(message.id)]` for EVERY assistant message without a
   * separate "is this the active one" branch of its own.
   */
  openBlocksFor(id: MessageId): Block[] {
    return this.#streamingMessageId === id ? this.#openBlocks : [];
  }

  /**
   * Sends `text` as a new member turn (data-model.md §4 `idle`/`awaiting-answer`/`ended-early` →
   * `streaming`). A no-op while {@link phase} is already `'streaming'` (FR-006a: "MUST NOT be
   * able to queue or interleave a second message into a turn that is still running") and for
   * blank/whitespace-only `text` (defensive — `Composer`'s own single enablement predicate
   * already prevents this in practice, T020). Also a no-op when the workspace/config identity
   * this turn needs cannot be resolved yet — see {@link #resolveTurnIdentity} for the three
   * cases; not all of them are merely defensive (the workspace-mismatch one is reachable on an
   * in-place workspace switch, per that method's own doc).
   *
   * FREE-TEXT SUPERSEDES A PENDING QUESTION (review fix-loop 🟡 finding; FR-012a/FR-013): calling
   * this method while {@link phase} is `'awaiting-answer'` is deliberately NOT blocked by the
   * guard above — only `'streaming'` is — so the member stays free to type past a structured
   * question instead of activating one of its options. When that happens, this method marks the
   * question message still pending ({@link #findUnansweredQuestionMessage}) `answeredAt`
   * (`Date.now()`) BEFORE appending the new message, so its card stops being activatable
   * (`AssistantMessage.svelte` derives its `answered` prop from exactly that field) and a later
   * {@link answerQuestion} call targeting the now-superseded question becomes a no-op — the same
   * "set `answeredAt` before starting the turn" convention {@link answerQuestion} already follows
   * for its own, option-driven answer path. This runs only once identity resolution below has
   * already succeeded, mirroring {@link answerQuestion}'s own "resolved BEFORE any state changes"
   * posture: a `null`-identity no-op send never half-supersedes a question that is, in fact,
   * still answerable.
   *
   * MESSAGE PUSHED SYNCHRONOUSLY (US3 review fix-loop, findings 2-3 — decisions-log.md "US3
   * review fix-loop"): the {@link UserMessage} is appended to {@link messages} BEFORE this
   * method's own first `await`, carrying `text` immediately with an EMPTY `attachments` array —
   * so the thread has something to render for the WHOLE turn, including the attachment-upload
   * preamble below (paired with `AssistantPane`'s own `messages.length === 0 && phase === 'idle'`
   * swap condition, this keeps the thread — and its `ActivityIndicator` — mounted throughout,
   * rather than leaving the empty state on screen with nothing showing the turn is working). This
   * relocation is also what makes a {@link stop} landing during the preamble (before any turn has
   * even started) stop losing the member's text for free: {@link stop}'s own logic, UNCHANGED by
   * this method, already transitions {@link phase} the instant it observes `'streaming'` — which
   * is true from this same synchronous instant once uploads begin, below — and by then the
   * message is already sitting in {@link messages} for that transition to preserve.
   *
   * ATTACHMENTS (US3, T055): every non-rejected {@link draftAttachments} entry uploads via
   * {@link #uploadPendingAttachments} BEFORE the turn is built. {@link phase} flips to
   * `'streaming'` (and {@link activity} to the same `{state:'thinking'}` default {@link #runTurn}
   * itself uses) the INSTANT an upload starts — before any bytes move — so the composer disables
   * immediately rather than leaving a window where a second {@link send} could race in while
   * files are still uploading. A per-attempt `seq` (the same {@link #seq} idiom {@link #endTurn}
   * uses to detect staleness) is captured before the upload starts and re-checked after it
   * settles: exposing `'streaming'` during the upload makes {@link stop}/{@link destroy}
   * reachable then too, even though neither can actually abort an upload already in flight
   * (`./chat-graph.ts`'s `resolveChatGraphId` accepts no signal at all) — the staleness check is
   * what stops this method from resurrecting, after the fact, a turn the member already
   * cancelled. On success, {@link draftAttachments} is cleared and the uploaded
   * `SentAttachment[]` is written onto the SAME {@link UserMessage} object already sitting in
   * {@link messages} (never a second push — see "MESSAGE PUSHED SYNCHRONOUSLY" above), then
   * forwarded, unchanged, as {@link #runTurn}'s own `attachments` parameter. On failure — the
   * chat-graph id, or any single upload — NO turn starts: {@link #recordUploadFailure} reuses the
   * EXISTING `ended-early('failed')` UI (error line + Retry, already wired by
   * `AssistantPane`/`AssistantMessage.svelte`) rather than inventing a new phase (data-model.md
   * §4's `TurnPhase` is a CLOSED union with no room for one) or a transient error slot `Composer`
   * has no prop for — the least-invention reading of the task's own open "DESIGN CALL" (recorded
   * as a decision candidate for decisions-log.md) — and, now that this method always pushes the
   * {@link UserMessage} up front, pushes only the failed {@link AssistantMessage}, never a
   * second, duplicate user turn. The still-staged drafts are left untouched on failure so the
   * member's chosen files are never silently lost; see that method's own doc for the member's
   * recovery path. A rejected-only (or already-empty) {@link draftAttachments} never enters this
   * path — it still clears on a normal send (a lingering rejected chip is "consumed" by this
   * send, FR-020, not carried into the NEXT message's draft state), and the resulting turn is
   * byte-identical to before this story.
   *
   * Runs the shared {@link #runTurn} pipeline last: builds the request history (already carrying
   * the just-pushed message), starts a fresh assistant message, and streams the answer into it.
   */
  async send(text: string): Promise<void> {
    if (this.phase === 'streaming') {
      return;
    }
    const trimmed = text.trim();
    if (trimmed.length === 0) {
      return;
    }
    const identity = this.#resolveTurnIdentity();
    if (identity === null) {
      return;
    }

    if (this.phase === 'awaiting-answer') {
      const supersededMessage = this.#findUnansweredQuestionMessage();
      if (supersededMessage) {
        supersededMessage.answeredAt = Date.now();
      }
    }

    const pendingDrafts = this.draftAttachments.filter(
      (draft) => draft.rejected === undefined
    );

    // Pushed SYNCHRONOUSLY, before this method's own first `await` — see "MESSAGE PUSHED
    // SYNCHRONOUSLY" above. `attachments` starts empty and is updated on this SAME object, below,
    // once any pending uploads settle.
    const userMessage: UserMessage = {
      kind: 'user',
      id: this.#nextId('u'),
      text: trimmed,
      attachments: []
    };
    this.messages.push(userMessage);

    if (pendingDrafts.length > 0) {
      const seq = ++this.#seq;
      this.#setPhase('streaming');
      this.activity = { state: 'thinking' };

      let uploaded: SentAttachment[];
      try {
        uploaded = await this.#uploadPendingAttachments(
          pendingDrafts,
          identity.workspace
        );
      } catch (err) {
        if (err instanceof SessionExpiredError) {
          throw err;
        }
        if (seq === this.#seq) {
          this.#recordUploadFailure();
        }
        return;
      }

      if (seq !== this.#seq) {
        return; // superseded by stop()/destroy() while the upload was in flight
      }

      this.draftAttachments = [];
      userMessage.attachments = uploaded;
    } else if (this.draftAttachments.length > 0) {
      // Only rejected drafts remain — consumed by this send (FR-020), not carried forward.
      this.draftAttachments = [];
    }

    await this.#runTurn(identity, userMessage.attachments);
  }

  /**
   * Re-issues the member's pending message after a turn ended early (FR-017): a no-op unless
   * {@link phase} is `'ended-early'` (which only ever follows a {@link send}/{@link retry} that
   * already appended a user message, so there is always a valid message to replay) —
   * {@link #buildHistory}'s own {@link isHistoryEligible} filter excludes the just-failed
   * assistant message from the resent request, so this class never removes anything from
   * {@link messages} to do so (invariant 3: the ended-early message "keeps its rendered text").
   * Same defensive identity-resolution no-op as {@link send}.
   *
   * The guard checks {@link phase} only — `'ended-early'` is reached identically by both a
   * transport failure and a member {@link stop}, and never distinguishes on the message's own
   * `incomplete` reason, so a STOPPED turn is just as retry-able, at the store layer, as a failed
   * one (no UI affordance currently calls `retry()` on a stopped turn, but nothing here assumes
   * otherwise).
   *
   * ATTACHMENTS (T082, FR-019 partial): the last {@link UserMessage} in {@link messages} — the
   * one this turn is retrying — already carries its already-uploaded {@link SentAttachment}[] on
   * `.attachments` (US3's upload-before-send flow wrote it there once; see {@link send}'s own
   * "ATTACHMENTS" paragraph). This method resolves and forwards that SAME BARE reference into
   * {@link #runTurn}, mirroring {@link send}'s own "forwarded, unchanged, as `#runTurn`'s own
   * `attachments` parameter" contract — it never re-uploads: the files are already sitting on the
   * server from the original attempt. {@link #runTurn} itself prefixes it for OP-1 (T086, see
   * {@link #resolveWireAttachments}'s own doc) via the SAME cached chat-graph id the ORIGINAL
   * {@link send} resolved — this method neither knows nor cares about that translation.
   */
  async retry(): Promise<void> {
    if (this.phase !== 'ended-early') {
      return;
    }
    const identity = this.#resolveTurnIdentity();
    if (identity === null) {
      return;
    }

    const lastUserMessage = this.messages
      .filter((message): message is UserMessage => message.kind === 'user')
      .at(-1);

    await this.#runTurn(identity, lastUserMessage?.attachments);
  }

  /**
   * Sends the member's chosen answer(s) to a pending {@link AssistantMessage.question} back to
   * the assistant as an ordinary follow-up user turn (FR-013; D-004: "The answer is an ordinary
   * user message... there is no correlation field to echo back"). `values` arrive in the
   * declared-option order the caller (`StructuredQuestion.svelte`, T042) collected them in;
   * joining them into ONE plain message — comma-and-space-separated — is this method's own job
   * (decisions-log.md "T038–T041"): the internal model has no concept of several answer messages
   * for one question, only a single {@link AssistantMessage.answeredAt}.
   *
   * A no-op unless {@link phase} is `'awaiting-answer'` AND the last entry in {@link messages}
   * still carries an unanswered question ({@link #findUnansweredQuestionMessage}) — invariant 6's
   * own condition (FR-012b: "options stop being activatable and cannot be re-sent"), checked
   * directly rather than inferred through {@link phase} alone. In practice the phase check on its
   * own already makes a same-tick second call a no-op: this method flips {@link phase} to
   * `'streaming'` before its own first `await`, mirroring {@link send}'s identical
   * phase-flips-before-first-await convention, which is what makes the guard reliable rather than
   * a race (the stricter FR-012b reading pinned in decisions-log.md "T038–T041"); the
   * message-level check is what a consumer verifying answerability (`StructuredQuestion`'s own
   * disabled state) reasons about directly, without going through {@link phase}.
   *
   * Same defensive identity-resolution no-op as {@link send}/{@link retry} (see
   * {@link #resolveTurnIdentity}), resolved BEFORE any state changes, so a failed resolution
   * leaves the question exactly as it was — still answerable, never half-answered. Sets
   * {@link AssistantMessage.answeredAt} to `Date.now()` (app runtime, not a workflow script — no
   * stricter clock is needed here) synchronously, appends the joined answer as a plain
   * {@link UserMessage} (empty `attachments`, mirroring {@link send}), then runs the shared
   * {@link #runTurn} pipeline unchanged (data-model.md §4 `awaiting-answer` -> `streaming`).
   */
  async answerQuestion(values: string[]): Promise<void> {
    if (this.phase !== 'awaiting-answer') {
      return;
    }
    const askedMessage = this.#findUnansweredQuestionMessage();
    if (askedMessage === null) {
      return;
    }
    const identity = this.#resolveTurnIdentity();
    if (identity === null) {
      return;
    }

    askedMessage.answeredAt = Date.now();

    const userMessage: UserMessage = {
      kind: 'user',
      id: this.#nextId('u'),
      text: values.join(', '),
      attachments: []
    };
    this.messages.push(userMessage);

    await this.#runTurn(identity);
  }

  /**
   * The member-initiated stop control (FR-006a; research.md D-007: client-side `AbortController`
   * only — nothing is sent to the server, and the server-side turn may run to completion
   * regardless, we simply stop reading). A no-op unless {@link phase} is `'streaming'`.
   *
   * Synchronously — before the abort even reaches the in-flight fetch — stops the coalescing
   * timer AND the inactivity timer (module header "INACTIVITY TIMEOUT"; T083 — a member's own
   * deliberate stop must never let a later-firing inactivity timer flip this SAME turn to
   * `'failed'` behind their back), flushes any buffered text, finalizes the streaming message's
   * markdown state (invariant 3: the already-rendered text stays visible, nothing is cleared),
   * marks it `incomplete: 'stopped'`, clears {@link activity} and transitions {@link phase} to
   * `'ended-early'`. The in-flight {@link #runTurn}'s own `catch` block observes
   * `controller.signal.aborted` once the abort propagates and returns without re-doing any of
   * this work — see {@link #runTurn}'s own TSDoc.
   */
  stop(): void {
    if (this.phase !== 'streaming') {
      return;
    }
    this.#seq++;

    this.#stopCoalescing();
    this.#clearInactivityTimer();
    this.#flushPending();
    const message = this.#finalizeStreamState();
    if (message) {
      message.incomplete = 'stopped';
    }

    this.activity = null;
    this.#setPhase('ended-early');

    const controller = this.#controller;
    this.#controller = null;
    this.#streamingMessageId = null;
    this.#streamState = null;

    controller?.abort();
  }

  /**
   * Releases this instance's non-garbage-collector-observable resources — the coalescing tick
   * timer and the inactivity timer (module header; T083) — and aborts any turn still in flight,
   * WITHOUT touching {@link phase}/{@link messages} (nothing further will ever read them once this
   * runs). Deliberately does NOT sync the shared `beforeunload` guard itself — see {@link
   * #setPhase}, which this method bypasses on purpose; {@link resetAssistantStore} (the only
   * sanctioned caller as of T079, below) forcibly zeroes the shared streaming count and re-syncs
   * the guard once, after tearing down every registered instance, rather than relying on each
   * instance's own `phase` staying accurate through a teardown that intentionally leaves it stale.
   *
   * AS OF T079: `AssistantPane.svelte`'s own unmount effect no longer calls this (module header
   * "PAGE-SURVIVING LIFETIME" — a mount ending must NOT kill an in-flight turn). The sanctioned
   * caller now is {@link resetAssistantStore}, this feature's sign-out/test-isolation teardown
   * seam — mirrors `$lib/upload`'s `reset()`/`#inFlightUploads` precedent. Still safe to call at
   * any time, including directly against a standalone instance (every pre-T079 test in
   * `context.svelte.test.ts` does exactly that) and when idle (every step is a no-op then).
   */
  destroy(): void {
    this.#seq++;
    this.#stopCoalescing();
    this.#clearInactivityTimer();
    this.#controller?.abort();
    this.#controller = null;
  }

  // -------------------------------------------------------------------------------------------
  // Session lifecycle (US4, T066) — data-model.md §5; contracts/backend-usage.md OP-3..OP-5
  // -------------------------------------------------------------------------------------------

  /**
   * Clears the conversation thread client-side ONLY (FR-021a, D-014; data-model.md §5:
   * `"New chat" ──▶ thread cleared client-side ONLY — no request`) — fires no API call of any
   * kind, not even {@link #resolveGraphId}'s own chat-graph lookup: a stored session is never
   * created just by calling this. The very next {@link send} creates one lazily, exactly as it
   * would for a brand-new instance (see {@link #persistCompletedTurn}) — this method's own job
   * is only to make sure that next turn genuinely IS a first exchange: {@link messages} and
   * {@link draftAttachments} are emptied and {@link activeSessionId} is cleared, so nothing about
   * the conversation just left behind carries forward.
   *
   * Also discards any turn currently in flight ({@link #discardActiveTurn}) — untested by any
   * T060 pin (no pin exercises starting a new chat mid-stream) but included defensively: without
   * it, the discarded turn's own eventual completion would find nothing left in {@link messages}
   * to finalize onto, while {@link phase} stayed `'streaming'` forever, leaving the composer
   * disabled with no way out.
   */
  newChat(): void {
    this.#discardActiveTurn();
    this.messages = [];
    this.draftAttachments = [];
    this.activeSessionId = null;
  }

  /**
   * Populates {@link sessions} from this workspace's chat graph's current stored session list
   * (OP-3 GET, `./api`'s `listChatSessions`) — a no-op (leaves {@link sessions} untouched) when
   * {@link #resolveGraphId} cannot resolve one, mirroring {@link send}'s own silent-no-op-on-
   * unresolvable-identity convention (defensive; unreachable in practice, this route cannot
   * render unauthenticated).
   */
  async loadSessions(): Promise<void> {
    const graphId = await this.#resolveGraphId();
    if (graphId === null) {
      return;
    }
    this.sessions = await listChatSessions(graphId);
  }

  /**
   * Opens a previously stored session (FR-022): reads its full conversation (OP-5 GET,
   * `./api`'s `readQaPairs`) and rebuilds {@link messages} from it — one {@link UserMessage} plus
   * one COMPLETE {@link AssistantMessage} per {@link ChatQaPair}, oldest pair first
   * ({@link #messagesFromQaPair}). Every rebuilt assistant message's `incomplete` is left unset:
   * D-015 guarantees only finished exchanges are ever persisted, so nothing rebuilt from storage
   * can be anything but complete. Neither rebuilt message carries a `question` — a turn's
   * structured question is transient, per-turn state that is never persisted at all (D-015,
   * data-model.md §6) — so a reopened session never resurfaces a stale, unanswerable question
   * row.
   *
   * Sets {@link activeSessionId} to `id` on success, so the NEXT {@link send} continues this
   * session (appends to it) instead of lazily creating a new one (FR-022's "continue it with a
   * new message"). A no-op — {@link messages}/{@link activeSessionId} untouched — when
   * {@link #resolveGraphId} cannot resolve a chat-graph id (same defensive convention as
   * {@link loadSessions}).
   *
   * Also discards any turn currently in flight and clears {@link draftAttachments}, mirroring
   * {@link newChat} exactly (see {@link #discardActiveTurn}'s own doc): this call wholesale-
   * replaces the visible thread just as thoroughly as starting a new chat does.
   */
  async openSession(id: string): Promise<void> {
    const graphId = await this.#resolveGraphId();
    if (graphId === null) {
      return;
    }
    const pairs = await readQaPairs(graphId, id);

    this.#discardActiveTurn();
    this.draftAttachments = [];
    this.messages = pairs.flatMap((pair) => this.#messagesFromQaPair(pair));
    this.activeSessionId = id;
  }

  /**
   * Deletes a stored session (FR-023, OP-4 DELETE, `./api`'s `deleteChatSession`) and removes it
   * from {@link sessions} immediately via a local filter — correct regardless of whether a
   * caller also happens to {@link loadSessions} again afterward, and avoids a round trip just to
   * reflect a delete this call already confirmed succeeded.
   *
   * When `id` is the currently open session, this also clears the visible thread exactly like
   * {@link newChat} (the same {@link #discardActiveTurn} plus reset of {@link messages}/
   * {@link draftAttachments}/{@link activeSessionId}): nothing should keep showing a conversation
   * that no longer exists server-side. Deleting a session that is NOT the active one leaves
   * {@link messages}/{@link activeSessionId} completely untouched. A no-op — nothing deleted,
   * {@link sessions} untouched — when {@link #resolveGraphId} cannot resolve a chat-graph id
   * (same defensive convention as {@link loadSessions}/{@link openSession}).
   */
  async deleteSession(id: string): Promise<void> {
    const graphId = await this.#resolveGraphId();
    if (graphId === null) {
      return;
    }
    await deleteChatSession(graphId, id);

    this.sessions = this.sessions.filter((session) => session.id !== id);

    if (id === this.activeSessionId) {
      this.#discardActiveTurn();
      this.messages = [];
      this.draftAttachments = [];
      this.activeSessionId = null;
    }
  }

  /**
   * Uploads every non-rejected {@link draftAttachments} entry ahead of the turn (US3, T055;
   * D-019; implementation-details.md "Attachment flow"): resolves this workspace's chat-graph
   * id ONCE (`./chat-graph`'s `resolveChatGraphId` — US4/T064, pulled forward per
   * decisions-log.md "US3 scheduling ruling"; single-flight-deduped by that module itself), then
   * uploads each draft's `file` via `./api`'s `uploadAttachment` (OP-2), SEQUENTIALLY — a turn
   * normally carries a small handful of files, D-019 asks for no particular concurrency, and a
   * single failure point is simpler to reason about than a partially-settled `Promise.all`.
   *
   * ALL-OR-NOTHING: the first failure (the graph-id resolution, or any one upload) rejects
   * immediately; this method never returns a partial `SentAttachment[]`. {@link send}'s own
   * `catch` treats that as the whole turn failing before it starts — data-model.md's
   * `UserMessage.attachments` has no shape for "attempted but not uploaded", so partial success
   * has nowhere honest to be represented.
   *
   * `userId` is read from `$lib/shell`'s singleton (`shell.user?.id`) — the one place in this
   * module that reads it, mirroring how {@link resolveWorkspaceWireName} already reads `shell`
   * for the workspace identity (`./chat-graph.ts`'s own header explains why THAT module cannot
   * read `shell` directly: `userId` is a caller-resolved parameter there, exactly like
   * `./api.ts`'s `workspace`/`clientName`). Throws a plain `Error` if no user is signed in —
   * defensive/unreachable in practice, since this route cannot render unauthenticated (mirrors
   * {@link #resolveTurnIdentity}'s own "should never happen" guards).
   *
   * PRIMES {@link #chatGraphId} (T086): the resolved `graphId` is stashed on this instance the
   * instant it settles, so {@link #runTurn}'s own attachment-prefixing step
   * ({@link #resolveWireAttachments}, which calls {@link #resolveGraphId}) finds it already
   * cached moments later and issues no second network round trip for the SAME turn.
   */
  async #uploadPendingAttachments(
    drafts: readonly DraftAttachment[],
    workspaceId: string
  ): Promise<SentAttachment[]> {
    const userId = shell.user?.id;
    if (userId === undefined) {
      throw new Error(
        'AssistantContext#uploadPendingAttachments: no signed-in user id'
      );
    }

    const graphId = await resolveChatGraphId({ workspaceId, userId });
    this.#chatGraphId = graphId;

    const uploaded: SentAttachment[] = [];
    for (const draft of drafts) {
      uploaded.push(
        await uploadAttachment({
          graphId,
          fileName: draft.name,
          body: draft.file
        })
      );
    }
    return uploaded;
  }

  /**
   * Fabricates the SAME `ended-early('failed')` outcome {@link #endTurn} produces for a turn
   * that reached streaming and then failed — but for an attachment upload that failed BEFORE any
   * OP-1 request was ever sent ({@link send}'s own "ATTACHMENTS" paragraph and its "DESIGN CALL"
   * sub-point). {@link send} has already pushed the member's {@link UserMessage}
   * SYNCHRONOUSLY before its upload preamble ever started (that method's own "MESSAGE PUSHED
   * SYNCHRONOUSLY" paragraph), so this method pushes ONLY an EMPTY {@link AssistantMessage}
   * marked `incomplete: 'failed'` and `streaming: false` (T080 — it never streamed at all, so
   * it is born already ended) — never a second, duplicate user message — then transitions
   * {@link phase} to `'ended-early'` and clears {@link activity} — the exact shape a real turn's
   * own `#endTurn(seq, 'failed')` leaves behind, so the EXISTING failure UI
   * (`AssistantMessage.svelte`'s `incomplete === 'failed'` branch: the cause-free error line plus
   * Retry, already wired by `AssistantPane`) lights up with no new component code.
   * {@link draftAttachments} is DELIBERATELY left untouched here: the member's selected files
   * never became anything server-side, so discarding them now would be a silent, unrecoverable
   * loss.
   *
   * `retry()` on the resulting failed message resends the member's already-pushed message and
   * forwards whatever {@link SentAttachment}[] it carries (T082) — here that is always empty,
   * since the upload that would have populated it is exactly what failed, so this path amounts to
   * resending the text alone, without re-attempting the upload. {@link retry}'s own contract has
   * no channel for "retry this upload too" ({@link #buildHistory}'s own filter). The member's own
   * recovery path is to send again: the still-staged drafts remain exactly where
   * {@link addFiles}/{@link removeDraft} left them.
   *
   * Also clears the inactivity timer (module header "INACTIVITY TIMEOUT"; T083) alongside the
   * coalescing-timer clears every other turn-ending path performs — defensive here since
   * {@link #runTurn} (the only place that arms it) is never reached on this path, but this keeps
   * every method that ends a turn uniformly leaving no timer running.
   */
  #recordUploadFailure(): void {
    this.#clearInactivityTimer();

    const assistantMessage: AssistantMessage = {
      kind: 'assistant',
      id: this.#nextId('a'),
      raw: '',
      sealed: [],
      sealedUpTo: 0,
      incomplete: 'failed',
      streaming: false
    };
    this.messages.push(assistantMessage);

    this.activity = null;
    this.#setPhase('ended-early');
  }

  /**
   * Resolves this turn's OP-1 identity fields (research.md D-012/D-017) — `null` when either
   * cannot be safely resolved right now: the active `$lib/config` snapshot is not `'active'`, or
   * belongs to a DIFFERENT workspace than this instance's own frozen `#workspaceId`, or
   * {@link resolveWorkspaceWireName} itself cannot find a match.
   *
   * TERMINOLOGY TRAP (decisions-log.md "T037/live-gate — D-012 FOUND LIVE"): OP-1's "`name` form"
   * names the `name` VARIANT of the wire `Id` pair — the value `$lib/shell/api/id`'s
   * `normalizeId` already normalizes to and stores as `Workspace.id` (e.g. `"ALLQA"`) — NOT the
   * workspace's separate display `.name`/title field (e.g. `"TestBoard"`). A live probe caught
   * this class sending the latter, which OP-1 does not reject: it silently answers from an empty
   * knowledge base instead of erroring (D-012's silent-scope trap). See
   * {@link resolveWorkspaceWireName} for the fix.
   *
   * The config-inactive and no-name-match branches stay defensive/unreachable in practice —
   * never once observed by design, since `AssistantContext` is only ever constructed once the
   * ancestor layout's config gate has already resolved this exact workspace (the same "should
   * never happen" posture `AdminContext`/`DashboardContext` take on their own analogous guards).
   *
   * The workspace-mismatch branch is DIFFERENT (US1 backbone review corrected an earlier
   * "deliberately unreachable" claim here): it IS reachable. It is still a defensive cross-check
   * against D-012's silent-scope trap being production-severity (contracts/backend-usage.md's
   * escalation table) — but it also catches a real, in-product staleness case. The assistant
   * route stays mounted across an IN-PLACE workspace switch (same route id, only the
   * `[workspaceId]` dynamic segment changes, so Svelte reuses the component instance instead of
   * remounting it — `AdminPage.svelte`'s own "WORKSPACE-SWITCH RESEED" comment documents the
   * identical mechanics), so `$lib/config`'s active workspace moves on while this instance's
   * frozen `#workspaceId` (see its own field doc) does not — and this method starts returning
   * `null` on every call thereafter. MITIGATION (US1 backbone review, final form — supersedes an
   * earlier "T033 MUST {#key}" draft of this note): `AssistantPane` recreates this context
   * internally on a `workspaceId` change (that component's own header, "STORE"), so this
   * staleness never surfaces on T033's route. Any OTHER consumer mounting this store must do the
   * same or wrap its mount in `{#key workspaceId}`.
   *
   * Whichever branch produced it, every `null` here is handled identically by {@link send}/
   * {@link retry}: a silent no-op, not a surfaced error state.
   */
  #resolveTurnIdentity(): TurnIdentity | null {
    const cfg = config.state;
    if (cfg.status !== 'active') {
      return null;
    }
    if (cfg.workspaceId !== this.#workspaceId) {
      return null;
    }

    const workspaceWireName = resolveWorkspaceWireName(this.#workspaceId);
    if (workspaceWireName === null) {
      return null;
    }

    return {
      workspace: workspaceWireName,
      clientName: cfg.resolved.companyName
    };
  }

  /**
   * Resolves this instance's chat-graph id for every session-lifecycle call below (US4, T066) and
   * for OP-1's own attachment join-key prefix ({@link #resolveWireAttachments}, T086) — `null`
   * when no member is signed in (`shell.user`) OR the resolution itself comes back malformed,
   * mirroring {@link #resolveTurnIdentity}'s "silent no-op on unresolvable identity" convention
   * rather than {@link #uploadPendingAttachments}'s THROWING sibling (both ultimately call the
   * same `./chat-graph` function). Deliberately DIFFERENT from that method: it is reachable only
   * from inside an already-user-initiated {@link send}, where throwing gives a loud signal an
   * otherwise-impossible precondition broke; this one backs {@link #persistCompletedTurn}, which
   * runs on EVERY normal turn completion in this class's whole test suite — a throw there would
   * need catching right back out again for no behavioral gain, so a clean `null` early-out is the
   * simpler, equally-safe choice. The `typeof` re-check on the resolved value (rather than
   * trusting its declared `Promise<string>` return type) is what keeps this method's own
   * no-signed-in-user branch and, defensively, any malformed resolution indistinguishable to
   * every caller below — both mean exactly the same thing: "nothing to resolve against right
   * now".
   *
   * INSTANCE-CACHED (T086, {@link #chatGraphId}'s own doc): once a resolution SUCCEEDS, its
   * `graphId` is stashed there and every LATER call — from this method itself, or primed directly
   * by {@link #uploadPendingAttachments} — returns it with NO further network round trip. This is
   * safe because a chat-graph id is a property of `(workspaceId, userId)`, both fixed for this
   * instance's whole lifetime: unlike `./chat-graph.ts`'s own `resolveChatGraphId`, whose
   * single-flight map dedupes only CONCURRENT callers and issues a fresh read for anything called
   * after the first one already settled (that module's own header), this instance-level cache is
   * what lets {@link retry} reuse the SAME graph id an earlier, already-settled {@link send}
   * resolved, with no second `GET /api/user/settings`. A FAILED resolution is never cached
   * (mirrors `./chat-graph.ts`'s own "a failed resolution never wedges a later attempt" posture
   * at this layer too) — only a `typeof graphId === 'string'` success is stashed.
   */
  async #resolveGraphId(): Promise<string | null> {
    if (this.#chatGraphId !== null) {
      return this.#chatGraphId;
    }

    const userId = shell.user?.id;
    if (userId === undefined) {
      return null;
    }
    const graphId = await resolveChatGraphId({
      workspaceId: this.#workspaceId,
      userId
    });
    if (typeof graphId !== 'string') {
      return null;
    }

    this.#chatGraphId = graphId;
    return graphId;
  }

  /**
   * Discards any turn currently in flight WITHOUT marking a message incomplete or leaving an
   * `ended-early` trace — the shared first step behind {@link newChat}, {@link openSession} and
   * {@link deleteSession} (when the deleted session is the active one), all of which are about to
   * wholesale-replace {@link messages} anyway. Bumps {@link #seq} (so a `#runTurn`/
   * {@link #persistCompletedTurn} step still in flight for the discarded turn becomes a no-op —
   * see that method's own staleness re-checks), stops the coalescing timer AND the inactivity
   * timer (module header "INACTIVITY TIMEOUT"; T083), aborts {@link #controller} if any (mirrors
   * {@link destroy}), and resets every per-turn field plus {@link activity}/{@link phase} to
   * their idle defaults.
   *
   * Unlike {@link stop}, which marks the CURRENT message `incomplete: 'stopped'` because that
   * message stays on screen, this method's callers are about to discard the whole thread the
   * message belonged to, so there is nothing left worth marking. A no-op beyond the harmless
   * {@link #seq} bump when no turn is in flight — every call site invokes this unconditionally
   * rather than guarding on {@link phase} itself first. Untested by any T060 pin (none exercises
   * this interleaving); included defensively so the composer can never end up stuck `disabled`
   * forever after a member switches conversations mid-turn.
   */
  #discardActiveTurn(): void {
    this.#seq++;
    this.#stopCoalescing();
    this.#clearInactivityTimer();
    this.#controller?.abort();
    this.#controller = null;
    this.#streamState = null;
    this.#streamingMessageId = null;
    this.#unflushedText = '';
    this.#openBlocks = [];
    this.activity = null;
    this.#setPhase('idle');
  }

  /**
   * Rebuilds one stored {@link ChatQaPair} into the two internal messages it represents — the
   * mapping step behind {@link openSession}, factored out for readability. `sealed` is computed
   * via `$lib/markdown`'s `parseBlocks` directly against the already-complete `answer` text
   * (decisions-log.md "T006": `finalize(...).sealedBlocks` deep-equals `parseBlocks(...)` for the
   * same `raw`, so this is byte-identical to what a live-completed turn's own streaming pipeline
   * would have sealed); `sealedUpTo` is the full length and `streaming` is `false` (T080) —
   * nothing is left open, since this text already finished streaming once, before it was ever
   * persisted. Returned as a plain array
   * (never a tuple type) so `Array.prototype.flatMap` at the one call site infers
   * `(UserMessage | AssistantMessage)[]` rather than an array-of-tuples.
   *
   * `userMessage.attachments` (T085) reads `pair.attachments ?? []` — whatever `./api.ts`'s own
   * `parseQaPairs` has already resolved for this pair. As of T085 that is ALWAYS `undefined` for
   * a real session (`parseQaPairs`'s own doc comment: a live probe found no wire-level way to
   * correlate an `attachment` entry to one specific question/answer pair, so it never guesses),
   * so this reopens with `[]` in practice today — the fallback exists so this mapping is already
   * correct if a future, more precise correlation ever becomes available server-side.
   */
  #messagesFromQaPair(pair: ChatQaPair): (UserMessage | AssistantMessage)[] {
    const userMessage: UserMessage = {
      kind: 'user',
      id: this.#nextId('u'),
      text: pair.question,
      attachments: pair.attachments ?? []
    };
    const assistantMessage: AssistantMessage = {
      kind: 'assistant',
      id: this.#nextId('a'),
      raw: pair.answer,
      sealed: parseBlocks(pair.answer),
      sealedUpTo: pair.answer.length,
      streaming: false
    };
    return [userMessage, assistantMessage];
  }

  /** The request history for the NEXT turn (data-model.md §2 `TurnRequest.messages`) — every
   *  current {@link messages} entry that is {@link isHistoryEligible}, oldest first, mapped via
   *  {@link toTurnMessage}. Called BEFORE {@link #runTurn} appends the new assistant placeholder,
   *  so it never includes the turn about to start. */
  #buildHistory(): TurnMessage[] {
    return this.messages.filter(isHistoryEligible).map(toTurnMessage);
  }

  /**
   * The shared turn pipeline behind {@link send}, {@link retry} and {@link answerQuestion}
   * (data-model.md §4: any non-`streaming` phase → `streaming`). Builds the request history from
   * {@link messages} AS IT CURRENTLY STANDS (already carries the member's just-appended message),
   * appends a fresh empty {@link AssistantMessage}, sets the D-003 default activity
   * (`{state:'thinking'}`, before any network response), starts the coalescing timer, arms the
   * inactivity timer (module header "INACTIVITY TIMEOUT"; T083), and calls `streamTurn`
   * (`./api`).
   *
   * @param attachments - already-uploaded, BARE attachment references (`SentAttachment[]`,
   *   data-model.md §2/§3): {@link send}'s own upload-before-send result for a fresh turn, or the
   *   ORIGINAL message's already-uploaded attachments for {@link retry} (T082, FR-019 partial —
   *   see that method's own doc). Omitted by {@link answerQuestion}, whose answer turns never
   *   carry attachments of their own. **T086 — this parameter is NO LONGER forwarded to
   *   `streamTurn` unchanged**: {@link #resolveWireAttachments} (below) builds OP-1's own
   *   `` `maps/{graphId}/{bareName}` ``-prefixed wire value from it first — see that method's own
   *   doc for the two-forms-one-field split and why the prefix belongs here, never inside
   *   `uploadAttachment`'s own return statement. This parameter ITSELF stays untouched throughout,
   *   though: it is what is forwarded, UNCHANGED, into {@link #persistCompletedTurn} (T085) once
   *   the turn completes normally — the SAME bare reference is what OP-6 gets, byte-for-byte.
   *
   * Consumes the response as NDJSON (`readNdjsonLines`) → typed events (`parseEnvelope`) →
   * {@link #applyEvent}, one line at a time — this loop never inspects `data` text to classify
   * failure (invariant 5/D-006/FR-017b): the ways this method's own `catch` block runs are
   * {@link #resolveWireAttachments} throwing when attachments are present but no chat-graph id can
   * be resolved (T086 — a precondition check on the REQUEST this method is about to build, never
   * content sniffing), `streamTurn` rejecting (a non-2xx `AssistantApiError`, or a session expiry
   * — see below), the reader itself rejecting (a dropped connection: `readNdjsonLines`'s
   * underlying `reader.read()` throws a `TypeError` when the socket is destroyed mid-stream,
   * verified live by T021's own e2e harness), and {@link #onInactivityTimeout} aborting
   * `controller` once the inactivity window elapses with no further line (T083; a
   * stalled-but-still-open stream — an inactivity timeout is itself a TRANSPORT signal, staying
   * inside D-006/FR-017b's bounds, never a content heuristic). A FIFTH route ends the turn WITHOUT
   * ever reaching this `catch` at all (T089, module header "{ERROR} STREAM ROW FAILS THE TURN"):
   * the loop itself recognizes a parsed event's `kind === 'error'` and calls
   * `#endTurn(seq, 'failed')` directly, then `return`s — see that branch's own inline comment for
   * why a direct `return` (never a thrown error) is what keeps it from double-finalizing the SAME
   * turn a second time via the `'completed'` call below. When the body ends WITHOUT any of those
   * — including immediately after
   * an `interaction` line, which D-004 confirms always ends the body, and without the loop having
   * already returned early on an `error` line — this method calls {@link #endTurn} with
   * `'completed'`, the ONLY normal-completion edge in this class (module header). When that call
   * in fact finalized a message (i.e. `seq` was not already stale), this
   * method awaits {@link #persistCompletedTurn} (US4, T066; attachment-reference wiring T085) —
   * the lazy session-creation-then-QA-append hook, given `questionText` resolved from `history`
   * below ({@link lastUserMessageText}) BEFORE the new assistant placeholder is pushed, so it
   * reflects the message that started THIS turn regardless of which of {@link send}/{@link retry}/
   * {@link answerQuestion} called this method, and this same call's own `attachments` parameter
   * (see this doc's own `@param` above), so a session-creating turn's attachment references
   * persist alongside its very first QA pair.
   *
   * A `SessionExpiredError` (`$lib/auth`) PROPAGATES UNCHANGED — the sign-in redirect has already
   * fired, mirrors every other api-consuming store in this codebase; this method does not attempt
   * any cleanup of its own in that case (the page is being left). Any other rejection reaches
   * {@link #endTurn} with `'failed'` UNLESS `controller.signal.aborted` is already `true` — that
   * means {@link stop} (or {@link destroy}, or {@link #onInactivityTimeout}) already performed the
   * equivalent finalize/transition synchronously before calling `.abort()`, so this branch simply
   * returns without redoing it.
   */
  async #runTurn(
    identity: TurnIdentity,
    attachments?: readonly SentAttachment[]
  ): Promise<void> {
    const seq = ++this.#seq;
    const history = this.#buildHistory();
    const questionText = lastUserMessageText(history);

    const assistantMessage: AssistantMessage = {
      kind: 'assistant',
      id: this.#nextId('a'),
      raw: '',
      sealed: [],
      sealedUpTo: 0,
      streaming: true
    };
    this.messages.push(assistantMessage);

    this.#streamingMessageId = assistantMessage.id;
    this.#streamState = createStreamState();
    this.#unflushedText = '';
    this.#openBlocks = [];
    this.activity = { state: 'thinking' };
    this.#setPhase('streaming');

    const controller = new AbortController();
    this.#controller = controller;
    this.#coalesceTimer = setInterval(
      () => this.#flushPending(),
      COALESCE_INTERVAL_MS
    );
    this.#armInactivityTimer(seq);

    try {
      const wireAttachments = await this.#resolveWireAttachments(attachments);

      const response = await streamTurn(
        {
          workspace: identity.workspace,
          clientName: identity.clientName,
          messages: history,
          attachments: wireAttachments
        },
        { signal: controller.signal }
      );

      if (!response.body) {
        throw new Error('assistant turn response had no body');
      }

      for await (const raw of readNdjsonLines(response.body)) {
        this.#armInactivityTimer(seq); // module header "INACTIVITY TIMEOUT" — resets on every line
        const event = parseEnvelope(raw);
        if (!event) {
          continue;
        }
        if (event.kind === 'error') {
          // T089 (FR-017/FR-017a/FR-017b; decisions-log.md "T089"; module header "{ERROR} STREAM
          // ROW FAILS THE TURN"): a structured `{error}` row is a TRANSPORT-level failure signal
          // — the SAME category as a non-2xx response or {@link #onInactivityTimeout}'s own
          // stalled-stream detection, never `data` CONTENT sniffing (D-006/FR-017b) — so it ends
          // this turn exactly like those routes do. `return`ing HERE, before this loop can run to
          // completion and reach the post-loop `#endTurn(seq, 'completed')` below, is load-bearing:
          // `#endTurn` gates on `seq` but never bumps it, so letting the loop continue would let
          // that SAME still-matching `seq` reach the 'completed' call too, silently overwriting
          // this 'failed' outcome and firing `#persistCompletedTurn` on a truncated answer (a
          // direct FR-017a violation). Any event already buffered behind this one in the same
          // chunk is deliberately never looked at: `readNdjsonLines`'s own generator releases its
          // reader lock via ITS `finally` once this `return` closes the async iterator.
          // `controller.abort()` mirrors `stop()`'s finalize-then-abort ordering, closing the
          // now-unwanted backend connection; safe here without {@link #onInactivityTimeout}'s own
          // captured-controller/`catch`-observes-`aborted` dance, because this branch `return`s
          // rather than throwing — `#runTurn`'s own `catch` below is never reached by it at all.
          // T090 (FR-017/Constitution's i18n rule; decisions-log.md "T090"): `event.message`
          // (this envelope's own optional description) is server-authored English that cannot be
          // routed through the cs/en catalog, so it is NEVER surfaced to the member — FR-017's
          // "report the failure in the conversation" is already satisfied by `#endTurn(seq,
          // 'failed')` below, which drives T089's localized, cause-free `assistant_error` line +
          // Retry. The description is instead logged as a developer DIAGNOSTIC ONLY, via
          // `console.warn` (the product's chosen form — never `console.error`), mirroring
          // `src/lib/auth/api/errors.ts`'s own bracketed-prefix `[auth]` convention. `event.message`
          // MAY be `undefined` (an `{error: null}` row, or a non-string payload); `console.warn`
          // handles that fine and never throws — no fallback string is substituted, since logging
          // `undefined` is the honest signal that an error row arrived with no description (the
          // fixed prefix already conveys that a backend error row occurred). Logged BEFORE
          // `#endTurn`/`controller.abort()` so the diagnostic still fires even if either of those
          // somehow threw (logging-before-side-effects hygiene); ordering between those two calls
          // themselves is not load-bearing.
          console.warn(
            '[assistant] turn ended on a backend error row:',
            event.message
          );
          this.#endTurn(seq, 'failed');
          controller.abort();
          return;
        }
        this.#applyEvent(event);
      }

      const completedMessage = this.#endTurn(seq, 'completed');
      if (completedMessage && questionText !== null) {
        await this.#persistCompletedTurn(
          seq,
          questionText,
          completedMessage,
          attachments
        );
      }
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }
      if (controller.signal.aborted) {
        return; // stop()/destroy()/#onInactivityTimeout already finalized this turn — nothing
        // further to do
      }
      this.#endTurn(seq, 'failed');
    }
  }

  /**
   * Builds OP-1's `attachments[]` wire value from this turn's already-uploaded {@link
   * SentAttachment}[] (T086, FR-019; contracts/backend-usage.md "OP-1 request grammar";
   * implementation-details.md:191, "full S3 key") — `undefined` when `attachments` is
   * absent/empty, mirroring `./api.ts`'s own "omit entirely for a turn with no attachments"
   * contract; no chat-graph resolution is attempted in that case, so an attachment-free turn
   * never triggers lazy chat-graph creation.
   *
   * ONE FIELD, TWO REQUIRED WIRE FORMS (decisions-log.md "T077"/"T086"): `SentAttachment.
   * remoteFileName` is the BARE name `uploadAttachment` (OP-2) returns, and the same value
   * `persistAttachmentReference`/`removeAttachmentReference` (OP-6/OP-7, {@link
   * #persistCompletedTurn}) require verbatim — see that field's own doc and `./api.ts`'s
   * `uploadAttachment` header for the live evidence. OP-1 alone needs the OPPOSITE convention,
   * the FULL S3 key `` `maps/{graphId}/{bareName}` `` — built HERE, at the OP-1 call boundary, via
   * `./attachments.ts`'s `remoteAttachmentKey`, from that same stored bare value.
   * `attachments`/`SentAttachment` themselves are NEVER mutated or replaced: {@link #runTurn}'s
   * own caller still forwards the untouched bare array to {@link #persistCompletedTurn} once this
   * method returns (see that parameter's own `@param` doc on {@link #runTurn}).
   *
   * Resolves the graph id via {@link #resolveGraphId}, which caches its result on this instance
   * (T086, that method's own doc): {@link send}'s own upload preamble
   * (`#uploadPendingAttachments`) already resolved and cached it moments earlier, so this is a
   * cache hit, not a second round trip; {@link retry} — which never uploads anything itself —
   * relies on exactly that same cache still holding the id from the ORIGINAL attempt.
   *
   * NULL GRAPH ID: sending the bare, unprefixed form instead would silently omit the file from
   * the model's context — this task's whole premise: the backend answers `200` either way, so
   * there is no transport signal that would ever reveal the omission afterward. Rather than
   * guess, this method THROWS a plain `Error`; {@link #runTurn}'s own `catch` block routes any
   * non-`SessionExpiredError` throw here to the exact same `#endTurn(seq, 'failed')` outcome a
   * transport failure or the inactivity timeout already use (or, if a concurrent {@link stop}
   * already aborted `controller` while this method was awaiting, the `controller.signal.aborted`
   * branch instead — this method performs no finalization of its own, by design, so it composes
   * cleanly with whichever of those two the existing `catch` block picks). The member sees the
   * existing error line + Retry instead of a confidently wrong answer that silently ignored their
   * file.
   */
  async #resolveWireAttachments(
    attachments: readonly SentAttachment[] | undefined
  ): Promise<readonly SentAttachment[] | undefined> {
    if (!attachments || attachments.length === 0) {
      return undefined;
    }

    const graphId = await this.#resolveGraphId();
    if (graphId === null) {
      throw new Error(
        'AssistantContext#runTurn: cannot send attachments without a resolved chat-graph id'
      );
    }

    return attachments.map((attachment) => ({
      remoteFileName: remoteAttachmentKey(graphId, attachment.remoteFileName),
      name: attachment.name
    }));
  }

  /**
   * (Re)arms the inactivity-timeout window for the turn identified by `seq` (module header
   * "INACTIVITY TIMEOUT"; T083) — clears any previously-armed timer first (so only one is ever
   * pending per instance) and schedules {@link #onInactivityTimeout} to fire after
   * {@link #inactivityTimeoutMs}. Called once when {@link #runTurn} starts (bounding the wait for
   * the FIRST byte too) and again on every NDJSON line received inside its read loop — an
   * INACTIVITY window, never a total-turn-duration budget: a slow-but-healthy stream that keeps
   * producing lines with sub-window gaps runs for as long as it needs to, however long that is in
   * total.
   */
  #armInactivityTimer(seq: number): void {
    this.#clearInactivityTimer();
    this.#inactivityTimer = setTimeout(
      () => this.#onInactivityTimeout(seq),
      this.#inactivityTimeoutMs
    );
  }

  /**
   * Fires when {@link #armInactivityTimer}'s window elapses with no further NDJSON activity
   * (module header "INACTIVITY TIMEOUT"; T083, FR-017's "or times out" half; SC-009's "never a
   * permanently stuck progress indicator") — a TRANSPORT signal (silence on an otherwise-accepted
   * stream), never a content heuristic, so this stays inside D-006/FR-017b's bounds. A no-op if
   * `seq` is already stale (the turn this timer was armed for already ended another way — the
   * seq/staleness guard {@link #endTurn} itself also re-checks, mirroring every other late-async-
   * callback guard in this class): the classic leak this guards against is a stray timer landing
   * on a turn that has already finished.
   *
   * Mirrors {@link stop}'s own synchronous finalize-then-abort shape, but routes through
   * {@link #endTurn} with `'failed'` — NOT `'stopped'` — so the two stay distinguishable to a
   * member: `AssistantMessage.svelte` renders the error line + Retry only for `'failed'`, never
   * for a deliberate {@link stop}. `controller` is captured before {@link #endTurn} clears
   * {@link #controller} to `null`, then aborted afterward (same ordering {@link stop} itself
   * uses) — this is what makes {@link #runTurn}'s own `catch` block's `controller.signal.aborted`
   * check observe the equivalent-to-a-stop finalize this method just performed and return without
   * redoing it.
   */
  #onInactivityTimeout(seq: number): void {
    if (seq !== this.#seq) {
      return;
    }
    const controller = this.#controller;
    this.#endTurn(seq, 'failed');
    controller?.abort();
  }

  /**
   * Applies one parsed stream event to the in-flight turn (data-model.md §1/§3). `data` is only
   * ever BUFFERED here (invariant 5: its text content is never inspected for anything beyond
   * accumulation) — merging it into the reactive message is {@link #flushPending}'s job, run off
   * the coalescing timer. `status`/`toolData` update {@link activity} verbatim (D-002/D-003/
   * FR-005: `toolData.context` — backend prose, rendered verbatim and never re-localized —
   * falling back for the label to `toolLabel(.name)`, the localized activity phrase for the tool
   * id, since `context` is present ONLY on the `completed` phase and the raw id
   * (`knowledge_base_get_items`) must never reach the member; a `status` line always
   * REPLACES any prior `detail` — a new phase's indicator starts generic again rather than
   * showing a stale detail from the phase before it). `reasoning` is a documented no-op (D-005:
   * optional, never observed live, no modeled UI use). `interaction` attaches the fully-defaulted
   * question to the CURRENT message (D-004) — the `awaiting-answer` transition itself happens in
   * {@link #endTurn} once the body naturally ends, which D-004 confirms happens immediately after.
   * This switch has NO `'error'` case (T089): {@link #runTurn}'s own read loop intercepts that
   * kind directly and `return`s before this method is ever called with one — see that loop's own
   * inline comment for why the interception happens there, not here.
   */
  #applyEvent(event: AssistantStreamEvent): void {
    switch (event.kind) {
      case 'data':
        // Whitespace before the answer's first visible character is dropped: the server emits a
        // `" \n\n "` chunk after every tool round, so most answers open with one, and rendered
        // it is an empty paragraph that pushes the activity indicator down. Once text has
        // started, the same chunk is a real paragraph separator and is kept.
        this.#unflushedText +=
          this.#unflushedText.length === 0 && !this.#streamState?.raw
            ? event.text.trimStart()
            : event.text;
        break;
      case 'status':
        if (event.state) {
          this.activity = { state: event.state };
        }
        break;
      case 'toolData':
        this.activity = {
          state: 'tool',
          detail: event.context ?? toolLabel(event.name)
        };
        break;
      case 'reasoning':
        break;
      case 'interaction': {
        const message = this.#findStreamingMessage();
        if (message) {
          message.question = event.question;
        }
        break;
      }
    }
  }

  /**
   * Closes out the turn `seq` identifies (data-model.md §4's three non-`streaming` destinations).
   * A no-op — returns `null` — if `seq` no longer matches {@link #seq} (superseded —
   * {@link stop}/{@link destroy} already handled the turn this call belonged to via their own
   * synchronous path, module header `#seq`'s own doc).
   *
   * Always, in order: stops the coalescing timer AND the inactivity timer (module header
   * "INACTIVITY TIMEOUT"; T083 — this is the shared exit every `'failed'` route, including
   * {@link #onInactivityTimeout} itself, funnels through, so the timer can never fire again on a
   * turn already ending here), flushes any buffered text, and finalizes the streaming message's
   * markdown state ({@link #finalizeStreamState} — invariant 3's "keeps its rendered text"
   * applies here too, for the `'failed'` reason). Then:
   * - `'failed'` → marks the message `incomplete: 'failed'` and transitions to `'ended-early'`
   *   (invariant 3/5).
   * - `'completed'` with a `question` now attached (an `interaction` line arrived) → transitions
   *   to `'awaiting-answer'` (D-004, invariant 2 — {@link activity} is cleared below regardless).
   * - `'completed'` with no `question` → transitions to `'idle'`.
   *
   * Finally clears {@link activity} and every per-turn private field, unconditionally — so
   * `awaiting-answer` never shows a stale indicator (invariant 2) and a later {@link send}/
   * {@link retry} always starts from a clean slate.
   *
   * Returns the message it finalized (`null` only when `seq` was stale) — `#runTurn`'s own
   * caller (US4, T066) awaits {@link #persistCompletedTurn} with it right after a `'completed'`
   * call returns non-`null`, the ONLY normal-completion edge in this class (invariant 4). Both
   * `'completed'` sub-outcomes above (idle AND awaiting-answer) return their message identically
   * — this method itself no longer distinguishes which one persists: decisions-log.md
   * "T060–T063" DESIGN RULING 1 established that the QA-pair-append hook fires on EVERY normal
   * completion, including one that ends in `awaiting-answer` (D-004 confirms an `interaction`
   * line ends the response body NORMALLY, never as an error), so the caller decides purely from
   * `reason` (never called for `'failed'`) rather than this method filtering further.
   */
  #endTurn(
    seq: number,
    reason: 'completed' | 'failed'
  ): AssistantMessage | null {
    if (seq !== this.#seq) {
      return null;
    }

    this.#stopCoalescing();
    this.#clearInactivityTimer();
    this.#flushPending();
    const message = this.#finalizeStreamState();

    if (reason === 'failed') {
      if (message) {
        message.incomplete = 'failed';
      }
      this.#setPhase('ended-early');
    } else {
      this.#setPhase(message?.question ? 'awaiting-answer' : 'idle');
    }

    this.activity = null;
    this.#controller = null;
    this.#streamingMessageId = null;
    this.#streamState = null;

    return message;
  }

  /**
   * The session-lifecycle persistence hook (US4, T066; attachment-reference wiring T085) —
   * `#runTurn`'s own caller runs this right after a `'completed'` {@link #endTurn} call returns a
   * finalized message, for BOTH of that reason's sub-outcomes (idle and awaiting-answer alike —
   * see {@link #endTurn}'s own doc, DESIGN RULING 1). Never called for `'failed'`, and
   * {@link stop} never calls {@link #endTurn} at all — so an `ended-early` turn of either flavor
   * never reaches this method, which is exactly invariant 4 (D-015: only a normally-completed
   * exchange is ever persisted) — FR-017a/D-015 is unweakened by the OP-6 call this method adds:
   * an attachment reference is persisted ONLY on the same normal-completion edge as the QA pair
   * itself, never for a stopped or failed turn, even one that staged/uploaded attachments.
   *
   * DEFER-UNTIL-COMPLETION (this task's own recorded strategy choice; decisions-log.md
   * "T060–T063" DESIGN RULING 2 left the choice open): a stored session is created here, lazily,
   * on the FIRST call that finds {@link activeSessionId} still `null` — never eagerly at
   * {@link send} time. This is what makes a failed or stopped FIRST exchange leave no session
   * behind with NO rollback/delete call needed anywhere in this class: since a session is never
   * created until an exchange has already succeeded, there is never an orphan to roll back.
   * `question` (see {@link lastUserMessageText}'s own doc for why `history`'s last entry always
   * is the message this answer responds to, whichever of {@link send}/{@link answerQuestion}/
   * {@link retry} started this turn) becomes both the new session's title and, via
   * `createChatSession`'s own return value, its `SessionSummary.snippet` — this method does not
   * derive either itself. The new summary is prepended to {@link sessions} so a freshly-created
   * session appears in a consumer's history list immediately, without requiring an explicit
   * {@link loadSessions} refetch (untested by any T060 pin; a reasoned, low-risk addition — no
   * pin asserts {@link sessions} stays empty after a lazy creation).
   *
   * ATTACHMENT REFERENCE (T085, FR-022/Key Entities "Message" partial): after the QA pair itself
   * appends, `attachments` — the SAME BARE `SentAttachment[]` reference {@link #runTurn} itself
   * received as its own parameter for this exact turn, i.e. the completed turn's
   * `UserMessage.attachments`, UNCHANGED — is persisted via `./api`'s
   * {@link persistAttachmentReference} (OP-6) whenever it is non-empty; a turn with no
   * attachments never calls OP-6 at all. **T086 — deliberately NOT the `` `maps/{graphId}/…` ``
   * -prefixed value {@link #runTurn} builds separately (via {@link #resolveWireAttachments}) for
   * ITS OWN `streamTurn` call**: OP-6 requires the bare form, live-confirmed (T077) to REJECT the
   * prefixed one — this is the other half of the one-field-two-forms split
   * ({@link #resolveWireAttachments}'s own doc). The translation to OP-6's own wire body lives
   * inside that function itself (`./api.ts`, live-confirmed T077) — this method never constructs
   * that shape. This is a WRITE-only wiring: the READ side (`#messagesFromQaPair`) cannot
   * reconstruct which past message a stored attachment belonged to — see `./api.ts`'s
   * `parseQaPairs` doc comment for the live-confirmed reason a reopened session's attachment
   * chips stay empty regardless of this write succeeding.
   *
   * PERSISTENCE IS BEST-EFFORT: a `graphId` that fails to resolve (`null`,
   * {@link #resolveGraphId} — mirrors {@link loadSessions}'s own convention) or any
   * `ChatGraphError`/`AssistantApiError` from `createChatSession`/`appendQaPair`/
   * {@link persistAttachmentReference} is caught and swallowed, deliberately never retroactively
   * touching {@link phase}/the message's `incomplete` flag: the turn itself already completed
   * successfully by the time this method ever runs, and a failed background OP-3/OP-5/OP-6 write
   * must not re-classify a perfectly good, fully-rendered answer as failed. A
   * `SessionExpiredError` is the one exception PROPAGATED UNCHANGED — mirrors {@link #runTurn}'s
   * own posture for the exact same error type.
   *
   * `seq` (the turn identity {@link #endTurn} already validated once) is RE-CHECKED after each
   * `await` before this method mutates any shared field — mirrors {@link send}'s own upload-
   * preamble `#seq` idiom — so a member switching conversations ({@link newChat}/
   * {@link openSession}/{@link deleteSession}, all of which bump `#seq` via
   * {@link #discardActiveTurn}) while this still-in-flight background write settles can never
   * clobber the fresh state with a stale session id. Untested by any T060 pin (every pinned case
   * is single-flight and sequential, so this guard is always a no-op there); included for the
   * same reason {@link #discardActiveTurn} is. The OP-6 call itself needs no further `seq`
   * re-check of its own: it mutates no shared field on this instance (unlike the `chatId` write
   * above), so a late/superseded write is harmless best-effort noise, never a correctness risk.
   */
  async #persistCompletedTurn(
    seq: number,
    question: string,
    message: AssistantMessage,
    attachments?: readonly SentAttachment[]
  ): Promise<void> {
    try {
      const graphId = await this.#resolveGraphId();
      if (graphId === null || seq !== this.#seq) {
        return;
      }

      let chatId = this.activeSessionId;
      if (chatId === null) {
        const summary = await createChatSession(graphId, question);
        if (seq !== this.#seq) {
          return;
        }
        chatId = summary.id;
        this.activeSessionId = chatId;
        this.sessions = [summary, ...this.sessions];
      }

      await appendQaPair(graphId, chatId, { question, answer: message.raw });

      if (attachments && attachments.length > 0) {
        await persistAttachmentReference(graphId, chatId, attachments);
      }
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }
      // Best-effort side effect — see this method's own header doc.
    }
  }

  /** Seals everything still open in {@link #streamState} (`$lib/markdown`'s `finalize`,
   *  reason-agnostic by that module's own design) into the streaming message's `sealed`/
   *  `sealedUpTo`/`raw` fields, and clears {@link #openBlocks}. Also flips
   *  {@link AssistantMessage.streaming} to `false` here — T080: this is the SINGLE site that
   *  ends a turn for both {@link stop} and {@link #endTurn} (`'completed'` and `'failed'`
   *  alike, since {@link #endTurn} calls this method unconditionally before branching on
   *  `reason`), so the `awaiting-answer` sub-outcome is covered for free with no separate code
   *  path. Returns the message it finalized (or `null` if none is currently streaming) so
   *  callers can act on it — set `incomplete`, check `question` — without a second lookup. A
   *  no-op besides the lookup when {@link #streamState} is already `null` (defensive; every
   *  call site already guards its own reachability). */
  #finalizeStreamState(): AssistantMessage | null {
    const message = this.#findStreamingMessage();
    if (!message || !this.#streamState) {
      return message;
    }

    const finalState = finalize(this.#streamState);
    message.raw = finalState.raw;
    message.sealed = finalState.sealedBlocks;
    message.sealedUpTo = finalState.sealedUpTo;
    message.streaming = false;
    this.#openBlocks = [];

    return message;
  }

  /** The coalescing tick (module header) — merges {@link #unflushedText} into
   *  {@link #streamState} via `$lib/markdown`'s `appendChunk` and writes the result onto the
   *  streaming message, then clears the buffer. A no-op when there is nothing buffered, or when
   *  no turn is in flight. Called periodically by the tick timer AND, unconditionally, by every
   *  turn-ending route BEFORE {@link #finalizeStreamState} — so a trailing chunk that arrived
   *  just before the turn ended is never dropped. */
  #flushPending(): void {
    if (this.#unflushedText.length === 0 || !this.#streamState) {
      return;
    }

    this.#streamState = appendChunk(this.#streamState, this.#unflushedText);
    this.#unflushedText = '';
    this.#writeStreamStateToMessage();
  }

  /** Writes the current {@link #streamState} onto the streaming message's `raw`/`sealed`/
   *  `sealedUpTo` fields and {@link #openBlocks} — the one place a coalescing tick's result
   *  becomes visible. A no-op when there is nothing currently streaming. */
  #writeStreamStateToMessage(): void {
    const message = this.#findStreamingMessage();
    if (!message || !this.#streamState) {
      return;
    }

    message.raw = this.#streamState.raw;
    message.sealed = this.#streamState.sealedBlocks;
    message.sealedUpTo = this.#streamState.sealedUpTo;
    this.#openBlocks = this.#streamState.openBlocks;
  }

  /**
   * Sets {@link phase} — every assignment in this class funnels through here rather than touching
   * the field directly (T079, module header "PAGE-SURVIVING LIFETIME & SHARED EXIT GUARD") — and,
   * on a REAL edge into or out of `'streaming'`, notifies the module-level shared `beforeunload`
   * guard ({@link noteStreamingStarted}/{@link noteStreamingEnded}, below) so it stays in exact
   * sync with what is actually streaming across EVERY registered instance, not just this one. A
   * same-state "transition" — e.g. {@link #runTurn} setting `'streaming'` again right after
   * {@link send}'s own attachment-upload preamble already did — is a deliberate no-op for the
   * guard: only a genuine streaming ↔ non-streaming edge increments or decrements the shared count,
   * so two overlapping "still streaming" assignments from the same turn can never double-count it.
   * {@link destroy} is the one exception: it deliberately bypasses this method entirely (its own
   * doc explains why) rather than risk leaving the shared count out of sync with a `phase` that
   * teardown intentionally leaves stale.
   */
  #setPhase(next: TurnPhase): void {
    const wasStreaming = this.phase === 'streaming';
    this.phase = next;
    const isStreaming = next === 'streaming';
    if (isStreaming && !wasStreaming) {
      noteStreamingStarted();
    } else if (!isStreaming && wasStreaming) {
      noteStreamingEnded();
    }
  }

  /** Stops and clears the coalescing timer, if any is running. Idempotent. */
  #stopCoalescing(): void {
    if (this.#coalesceTimer !== null) {
      clearInterval(this.#coalesceTimer);
      this.#coalesceTimer = null;
    }
  }

  /** Clears the inactivity timer (module header "INACTIVITY TIMEOUT"; T083), if any is armed.
   *  Idempotent — mirrors {@link #stopCoalescing}. Called alongside that method on every
   *  turn-ending route, so the inactivity timer can never fire after a turn has already ended
   *  another way (the classic stray-timer leak this task guards against). */
  #clearInactivityTimer(): void {
    if (this.#inactivityTimer !== null) {
      clearTimeout(this.#inactivityTimer);
      this.#inactivityTimer = null;
    }
  }

  /** The {@link AssistantMessage} currently being streamed into, looked up by
   *  {@link #streamingMessageId} through the LIVE {@link messages} array (never a cached
   *  reference held from before the message was pushed — Svelte 5's `$state` deep-reactivity
   *  requires mutating the array's own tracked element, mirrors `$lib/upload`'s
   *  `this.staged.find(...)` precedent) — `null` when no turn is in flight, or (unreachable in
   *  practice) if the id somehow no longer resolves. */
  #findStreamingMessage(): AssistantMessage | null {
    if (this.#streamingMessageId === null) {
      return null;
    }
    const id = this.#streamingMessageId;
    const found = this.messages.find(
      (message): message is AssistantMessage =>
        message.kind === 'assistant' && message.id === id
    );
    return found ?? null;
  }

  /** The {@link AssistantMessage} carrying the currently pending, unanswered question, or `null`
   *  — backs {@link answerQuestion}'s own guard (invariant 6) and {@link send}'s free-text-
   *  supersedes-a-pending-question step (review fix-loop 🟡 finding; FR-012a/FR-013). Reads only
   *  the LAST entry in {@link messages}: the turn state machine (data-model.md §4) enters
   *  `'awaiting-answer'` exclusively from {@link #endTurn}'s normal-completion branch, at the
   *  exact moment the message it just finalized (always the newest entry then) carries a
   *  `question`, and nothing appends to {@link messages} between that transition and a caller's
   *  first {@link answerQuestion} or {@link send} call — so this never needs to search. Still
   *  re-checks `question`/`answeredAt` explicitly rather than trusting {@link phase} alone, so a
   *  caller reads this as a direct verification of invariant 6, not an inference through the
   *  phase side-channel. */
  #findUnansweredQuestionMessage(): AssistantMessage | null {
    const last = this.messages.at(-1);
    if (!last || last.kind !== 'assistant') {
      return null;
    }
    if (!last.question || last.answeredAt !== undefined) {
      return null;
    }
    return last;
  }

  /** The next client-generated {@link MessageId} — see {@link #idSeq}'s own doc for why a plain
   *  counter is sufficient here. */
  #nextId(prefix: 'u' | 'a'): MessageId {
    this.#idSeq += 1;
    return `${prefix}${this.#idSeq}`;
  }
}

// ===================================================================================================
// T079 (Phase 8 Convergence) — module-level per-workspace registry + shared cross-workspace
// `beforeunload` exit guard. See the module header's "PAGE-SURVIVING LIFETIME & SHARED EXIT GUARD"
// paragraph for the full design record; mirrors `src/lib/upload/context/index.svelte.ts`'s own
// `#inFlightUploads`/`#syncBeforeUnloadGuard` idiom, adapted from that file's single singleton to
// this feature's one-instance-per-workspace shape.
// ===================================================================================================

/** Every {@link AssistantContext} this app session has constructed via {@link getAssistantContext},
 *  keyed by workspace id — the module-scope persistence mechanism behind T079 (a workspace's
 *  in-flight/completed turn survives navigating away and back, or switching to another workspace and
 *  back). Cleared wholesale by {@link resetAssistantStore}. DELIBERATELY a plain `Map`, NOT a
 *  `SvelteMap` — a prior revision used `SvelteMap` to satisfy `svelte/prefer-svelte-reactivity`, but
 *  `getAssistantContext` WRITES to this map on a cache miss, and `AssistantPane.svelte` calls
 *  `getAssistantContext` from inside a `$derived` (`const context = $derived(getAssistantContext(workspaceId));`).
 *  Mutating a `SvelteMap` during a `$derived` evaluation is a reactive write during derivation, which
 *  Svelte 5 rejects at runtime with `state_unsafe_mutation` — this crashed the ENTIRE assistant route
 *  at mount (every `e2e/assistant.e2e.ts` test failed) even though it was invisible to unit tests that
 *  mock `getAssistantContext` or call it outside a derived. The registry itself is never read
 *  reactively (a consumer always goes through {@link getAssistantContext}'s return value — the
 *  reactivity that matters lives on each `AssistantContext` instance's own `$state` fields — never
 *  iterates the map itself), so a plain `Map` loses nothing. Do NOT "upgrade" this back to
 *  `SvelteMap`: doing so reintroduces the crash the instant any caller resolves it from a `$derived`. */
// eslint-disable-next-line svelte/prefer-svelte-reactivity -- see doc comment above: written from inside AssistantPane.svelte's `$derived(getAssistantContext(workspaceId))`, so a SvelteMap here throws `state_unsafe_mutation` at mount (mirrors item-detail/context.svelte.ts's #cache/#relatedCache precedent).
const registry = new Map<string, AssistantContext>();

/** Count of registered {@link AssistantContext} instances — across EVERY workspace, not just one —
 *  currently {@link AssistantContext.phase} `'streaming'` (mirrors `$lib/upload`'s
 *  `#inFlightUploads`'s own "anywhere" posture). Backs {@link syncBeforeUnloadGuard}; mutated only by
 *  {@link noteStreamingStarted}/{@link noteStreamingEnded} (each instance's own {@link
 *  AssistantContext.#setPhase} calls one or the other on a real streaming ↔ non-streaming edge) and
 *  force-zeroed by {@link resetAssistantStore}. */
let streamingInstanceCount = 0;

/** The single registered `beforeunload` listener, or `null` when none is registered — see
 *  {@link syncBeforeUnloadGuard}. */
let beforeUnloadHandler: ((event: BeforeUnloadEvent) => void) | null = null;

/**
 * Registers or removes the single shared `window` `beforeunload` listener so that exactly one is
 * registered whenever {@link streamingInstanceCount} `> 0` and none is registered otherwise (the
 * browser-native leave confirmation, no custom dialog — mirrors `$lib/upload`'s
 * `#syncBeforeUnloadGuard` exactly). Idempotent both ways: only ever adds when currently
 * unregistered and only ever removes when currently registered, so repeated calls with the count
 * unchanged never double-register or double-remove. This is the ONLY thing that ever warns a member
 * before losing an in-flight turn — a real tab/window exit, never an in-app navigation, which never
 * calls this function at all (module header).
 */
function syncBeforeUnloadGuard(): void {
  if (streamingInstanceCount > 0) {
    if (beforeUnloadHandler === null) {
      beforeUnloadHandler = (event: BeforeUnloadEvent) => {
        event.preventDefault();
        event.returnValue = '';
      };
      window.addEventListener('beforeunload', beforeUnloadHandler);
    }
    return;
  }

  if (beforeUnloadHandler !== null) {
    window.removeEventListener('beforeunload', beforeUnloadHandler);
    beforeUnloadHandler = null;
  }
}

/** Increments {@link streamingInstanceCount} and re-syncs the shared guard — called by {@link
 *  AssistantContext.#setPhase} the instant SOME instance's {@link AssistantContext.phase} edges
 *  into `'streaming'` from a non-streaming phase. */
function noteStreamingStarted(): void {
  streamingInstanceCount += 1;
  syncBeforeUnloadGuard();
}

/** Decrements {@link streamingInstanceCount} (never below zero — defensive, unreachable in
 *  practice since every increment is paired) and re-syncs the shared guard — called by {@link
 *  AssistantContext.#setPhase} the instant some instance's {@link AssistantContext.phase} edges
 *  OUT of `'streaming'` into any other phase. */
function noteStreamingEnded(): void {
  if (streamingInstanceCount > 0) {
    streamingInstanceCount -= 1;
  }
  syncBeforeUnloadGuard();
}

/**
 * The module-level per-workspace registry/factory (T079) — the ONLY way `AssistantPane.svelte`
 * obtains its store as of this task (module header "PAGE-SURVIVING LIFETIME & SHARED EXIT GUARD").
 * The FIRST call for a given `workspaceId` constructs a fresh {@link AssistantContext} and retains
 * it for the rest of this app session; every LATER call for the SAME `workspaceId` returns that
 * SAME live instance, so a turn still `'streaming'` when the member navigates away — to another
 * route, or to a different workspace (the settled WORKSPACE-SWITCH ruling, module header) — is
 * still there, running or completed, the moment this is called again for that workspace. A
 * DIFFERENT `workspaceId` always gets its own, wholly independent instance.
 */
export function getAssistantContext(workspaceId: string): AssistantContext {
  let context = registry.get(workspaceId);
  if (context === undefined) {
    context = new AssistantContext({ workspaceId });
    registry.set(workspaceId, context);
  }
  return context;
}

/**
 * Tears down and forgets every registered {@link AssistantContext} (T079) — this feature's
 * sign-out/test-isolation seam, mirroring `$lib/upload`'s `reset()` ("discards every workspace's
 * slice... removes the beforeunload guard"). Calls {@link AssistantContext.destroy} on every
 * registered instance (genuinely aborting any turn still in flight — the one legitimate remaining
 * caller of that method, module header), clears the registry so a later {@link
 * getAssistantContext} call for a previously-seen `workspaceId` starts genuinely fresh rather than
 * replaying a previous member's session state on a shared device, and FORCE-ZEROES {@link
 * streamingInstanceCount} before re-syncing the guard exactly once — deliberately not relying on
 * each destroyed instance's own `phase` (left stale by {@link AssistantContext.destroy} on
 * purpose) to decrement it correctly, so a stale count can never leave a permanent unload prompt
 * armed after every turn it belonged to has actually been torn down. Registered below, at this
 * module's own top level, as `$lib/shell`'s sign-out teardown seam — see the call to
 * {@link registerSignOutTeardown} immediately after this function for why (T079 follow-up:
 * `$lib/shell` must never import a feature module, so this feature registers WITH shell instead
 * of `resetShellContext()` reaching in here — `$lib/shell/context/index.svelte.ts`'s own
 * `resetShellContext` doc records the regression a prior dynamic-import version of this wiring
 * caused).
 */
export function resetAssistantStore(): void {
  for (const context of registry.values()) {
    context.destroy();
  }
  registry.clear();
  streamingInstanceCount = 0;
  syncBeforeUnloadGuard();
}

/**
 * Registers {@link resetAssistantStore} as this feature's `$lib/shell` sign-out/test-isolation
 * teardown (T079 follow-up, Phase 8 Convergence bugfix) — mirrors `$lib/config/context/index.svelte.ts`'s
 * identical top-level `registerConfigActivation` call for feature 004's activation seam. Safe:
 * `$lib/assistant` already imports `$lib/shell` statically (`shell.user?.id` /
 * {@link resolveWorkspaceWireName}, this module's top-of-file imports), so this adds no new
 * module-graph edge and closes no cycle — the only cycle risk ran the OTHER direction (`$lib/shell`
 * importing `$lib/assistant`), which this registration seam exists specifically to avoid. If
 * `$lib/assistant` is never imported by the running app, this line never runs, {@link
 * registerSignOutTeardown} is never called, and {@link resetShellContext} simply has nothing to
 * tear down here — correct, since no {@link AssistantContext} can exist either in that case.
 */
registerSignOutTeardown(resetAssistantStore);
