/**
 * Wire and internal type vocabulary for the AI assistant chat feature (011-ai-assistant): the
 * NDJSON stream envelopes exactly as the backend emits them (data-model.md §1) and the
 * domain-blind internal model `context.svelte.ts` (T025) holds once `envelopes.ts` (T014) turns
 * a wire line into a typed event (data-model.md §3). Only types live here — no parsing,
 * defaulting or streaming logic (that is `envelopes.ts` / `ndjson.ts` / `context.svelte.ts`).
 *
 * LEAF MODULE — zero `$lib`/`$app` imports (tasks.md "Leaf-module rule"): this file keeps
 * `envelopes.ts`, `ndjson.ts` and `attachments.ts` importable from the standalone
 * `tests/live/vitest.config.ts` (no SvelteKit runtime, no `$lib`/`$app` resolution). The one
 * exception is `AssistantMessage.sealed: Block[]` below — `Block` belongs to the SIBLING leaf
 * `src/lib/markdown/types.ts` (feature-owned by T008, a parallel Foundational task), reached via
 * a RELATIVE, type-only import (`../markdown/types`, never `$lib/markdown`) so both leaves keep
 * their zero-`$lib` property.
 *
 * Shaping decisions carried over from data-model.md / research.md — see each export below for
 * the specific citation:
 *  - D-002: `ToolDataWire.context` is a plain STRING at the wire boundary, not
 *    `{resultSummary}` — the two bm-docs documents disagree with live reality AND with each
 *    other, so every `ToolDataWire` field except `name` is optional here; none of them is
 *    trusted alone.
 *  - D-004: `StructuredQuestion`/`InteractionWire` model a GENERAL N-option question (a live
 *    probe returned six, with `allowFreeText` present) — never the prototype's hardcoded
 *    two-button confirm/decline.
 *  - D-015: an assistant turn's transient per-turn state is never persisted — only a
 *    normally-completed question/answer pair reaches the stored session (FR-017a).
 *  - FR-012b: `AssistantMessage.answeredAt` records that a `question` was answered, so its
 *    controls stop being activatable and the same request cannot be answered twice.
 *  - FR-017a: `AssistantMessage.incomplete` renders the incomplete marker for an answer that
 *    ended by stop or transport failure; that message's already-rendered text stays visible but
 *    is excluded from persistence (D-015).
 *  - T089 (FR-017/FR-017a/FR-017b): `StreamEnvelope` gained a sixth `{ error: string }` member —
 *    a distinct, structured wire KEY, never `data` content (D-006/FR-017b) — that `envelopes.ts`
 *    turns into `AssistantStreamEvent`'s `error` kind and `context.svelte.ts`'s `#runTurn` read
 *    loop ends the turn on, reusing `AssistantMessage.incomplete: 'failed'` unchanged
 *    (decisions-log.md "T089"). Not yet emitted by the live backend.
 */

import type { Block } from '../markdown/types';

// ---------------------------------------------------------------------------------------
// Wire — the NDJSON stream (data-model.md §1). One JSON object per line; not every line IS
// JSON (D-001) — discarding an unparseable line is `ndjson.ts`'s job, and ignoring a parsed
// object with none of these six keys is `envelopes.ts`'s; this file only names the shapes
// both sides agree on once a line has cleared `JSON.parse`.
// ---------------------------------------------------------------------------------------

/**
 * A single successfully-`JSON.parse`d NDJSON stream line, exactly one key present
 * (data-model.md §1). A line that fails `JSON.parse` entirely, or parses to an object with none
 * of these six keys, is outside this type by construction — both are tolerated elsewhere
 * (`ndjson.ts` / `envelopes.ts`) as forward compatibility, never as errors (D-001). `error`
 * (T089, FR-017/FR-017a/FR-017b) is not yet emitted by the live backend — absence is the normal
 * case, never a defect; every existing fixture/live probe keeps passing untouched.
 */
export type StreamEnvelope =
  | { data: string }
  | { status: { state?: 'thinking' | 'tool' | 'responding' } }
  | { reasoning: { text?: string } }
  | { toolData: ToolDataWire }
  | { interaction: InteractionWire }
  | { error: string };

/**
 * The `toolData` envelope's payload (data-model.md §1). ⚡ D-002 — `context` is a plain STRING
 * on a `completed` phase (e.g. `"6 items found."`), never `{resultSummary}`: the contract file
 * and `php-endpoints.yaml` disagree with live reality AND with each other, so every field except
 * `name` is optional at this parse boundary.
 */
export interface ToolDataWire {
  id?: string;
  name: string;
  phase?: 'started' | 'executing' | 'completed';
  context?: string;
}

/**
 * The `interaction` envelope's payload (data-model.md §1) — a structured question that ENDS the
 * turn, not an error (data-model.md §4). D-004, live-verified: a real probe returned six options
 * with `allowFreeText` present. Every field is optional on the wire; `envelopes.ts` resolves
 * each into the fully-defaulted internal {@link StructuredQuestion} — this leaf only names the
 * raw shape, it applies no defaults itself.
 */
export interface InteractionWire {
  id?: string;
  selection?: 'single' | 'multiple';
  prompt?: string;
  options?: Array<{ label?: string; value: string }>;
  allowFreeText?: boolean;
}

// ---------------------------------------------------------------------------------------
// Internal model — the domain-blind shapes `context.svelte.ts` (T025) holds and
// `src/lib/components/assistant/**` renders from (data-model.md §3). Produced by
// `envelopes.ts` (T014) parsing/defaulting a `StreamEnvelope`; never constructed directly from
// a wire line anywhere else.
// ---------------------------------------------------------------------------------------

/**
 * A client-generated id, stable across a message's lifetime for keyed `{#each}` rendering
 * (data-model.md §3) — never echoed to, or trusted from, the wire.
 */
export type MessageId = string;

/** One member-authored turn in the conversation thread (data-model.md §3). */
export interface UserMessage {
  kind: 'user';
  id: MessageId;
  text: string;
  /** Files this message carried, already uploaded ({@link SentAttachment}, not the pre-send
   *  {@link DraftAttachment}) — populated by US3's attach-before-send flow (FR-019/FR-020). */
  attachments: SentAttachment[];
}

/**
 * One assistant turn: accumulated live while its stream is open, and left in its final shape
 * once the turn ends (data-model.md §3, §4).
 */
export interface AssistantMessage {
  kind: 'assistant';
  id: MessageId;
  /** Raw accumulated markdown — the single source of truth this message renders from; `sealed`
   *  derives from it, never the reverse. */
  raw: string;
  /** D-010: blocks that have sealed — no further input can change their shape, so they render
   *  as-is and are never re-parsed. The still-open tail beyond `sealedUpTo` is the part
   *  `src/lib/markdown/stream.ts` reparses on each chunk; it is not stored on this message. */
  sealed: Block[];
  /** The `raw` character offset `sealed` has been parsed through (D-010) — where the next
   *  chunk's reparse of the open tail begins. */
  sealedUpTo: number;
  /** Set only when the turn ended before completing normally: `'stopped'` (the member pressed
   *  stop — an `AbortController`, nothing sent to the server, D-007) or `'failed'` (a transport
   *  or structured-control signal only — a non-2xx response, the body ending mid-turn, or an
   *  explicit `{error}` envelope (T089, a distinct wire KEY, never `data` content) — never
   *  inferred from message content, D-006/FR-017b). Renders the incomplete marker (FR-017a) and
   *  blocks this message from ever reaching persistence (D-015): a reopened session must never
   *  present a truncated answer as finished. */
  incomplete?: 'stopped' | 'failed';
  /** Present iff the turn ended with an `interaction` line (D-004) — rendered BELOW this
   *  message's already-streamed text, never as a re-print of `question.prompt` as body copy
   *  (the two are byte-identical on the live wire). Absent for every ordinarily-completed or
   *  incomplete message. */
  question?: StructuredQuestion;
  /** Set once the member has answered `question` (FR-012b): its controls stop being
   *  activatable and the same request cannot be answered a second time. `undefined` while
   *  unanswered, or when there is no `question` at all. */
  answeredAt?: number;
  /** `true` while this turn is still open, `false` once it has ended (T080) — the sole
   *  AUTHORITATIVE turn-lifecycle signal, and deliberately a field of its own rather than
   *  derived from `raw`/`sealed`/`sealedUpTo`: those three exist to serve markdown rendering
   *  and cannot safely answer a lifecycle question. In particular, `sealedUpTo >= raw.length`
   *  looks like "nothing left to render" but is NOT "the turn ended" —
   *  `src/lib/markdown/stream.ts`'s `trySealParagraph` seals a paragraph the instant a
   *  following blank line arrives, so a chunk landing on a paragraph boundary drives
   *  `sealedUpTo` to `raw.length` (and the open tail back to `[]`) while the turn is still wide
   *  open — observed to persist for SECONDS during a tool-call/"thinking" pause between
   *  paragraphs (a review-caught regression in a first fix that used exactly that shortcut; do
   *  not re-derive it). Set `true` the instant `context.svelte.ts`'s `#runTurn` pushes the
   *  assistant placeholder, and `false` only by a real turn-ending route
   *  (`#finalizeStreamState`, covering both `stop()` and `#endTurn` for `'completed'` and
   *  `'failed'` alike) — never touched by the periodic coalescing tick-writer
   *  (`#writeStreamStateToMessage`), which only mirrors `raw`/`sealed`/`sealedUpTo`. */
  streaming: boolean;
}

/**
 * A member-facing confirmation/choice request (data-model.md §3). D-004 — general BY
 * CONSTRUCTION: an arbitrary N options, single- or multiple-select, never the prototype's
 * hardcoded two-button confirm/decline. Produced by `envelopes.ts` from an {@link
 * InteractionWire} with every default below already applied — nothing downstream re-defaults
 * these fields.
 */
export interface StructuredQuestion {
  id?: string;
  selection: 'single' | 'multiple'; // defaults to 'single' when the wire omits it
  /** The accessible group label for the rendered controls — NEVER also printed as message body
   *  text (the streamed `data` text is byte-identical to this on the live wire, D-004). */
  prompt: string;
  options: Array<{ label: string; value: string }>; // an option's label defaults to its own value when the wire omits it
  allowFreeText: boolean; // defaults to false when the wire omits it
}

/**
 * The transient state of the turn currently streaming (data-model.md §3, §6) — held only while
 * that turn is in flight; NEVER persisted and gone on reload (D-015), so a reopened session
 * shows finished answers with no activity trace, by design.
 */
export interface Activity {
  state: 'thinking' | 'tool' | 'responding';
  /** From the most recent `toolData.context` (e.g. `"6 items found."`) when present, falling
   *  back to `toolData.name` (D-002/FR-005). `undefined` before any `status`/`toolData` line has
   *  arrived for this turn — the generic "Thinking…" shown in that gap is the component layer's
   *  own default (D-003), not a value modeled here. */
  detail?: string;
}

/**
 * One local file attached to the composer before it has been sent (data-model.md §3).
 * Format/size are validated client-side BEFORE upload (D-019, `attachments.ts`), so a rejected
 * file costs no round trip.
 */
export interface DraftAttachment {
  file: File;
  name: string;
  size: number;
  /** Present iff this draft failed validation and is excluded from send; the member can still
   *  remove it. `'format'` = unsupported extension, `'size'` = exceeds the fixed byte limit
   *  (implementation-details.md). */
  rejected?: { reason: 'format' | 'size' };
}

/**
 * One attachment reference after upload (data-model.md §3) — the shape a {@link UserMessage}
 * carries and the turn request sends; raw bytes never reach the assistant endpoint directly
 * (D-019).
 */
export interface SentAttachment {
  /** The uploaded object's derived, grammar-safe remote name (`remoteNameFor`, T076) — the BARE
   *  form, carried verbatim onto OP-6/OP-7's wire (`realName` / the delete path segment, T077).
   *  OP-1's `TurnRequest.attachments[]` (data-model.md §2) needs this prefixed as
   *  `maps/{graphId}/{name}` (T086); that prefix is built at the OP-1 boundary
   *  (`remoteAttachmentKey`, `./attachments`) and this field itself is never rewritten to carry it. */
  remoteFileName: string;
  /** The original display filename; its extension is how the backend infers the Bedrock
   *  document format (D-019), so this must carry a real extension. */
  name: string;
}

/**
 * One row of the session history list (data-model.md §3, §5) — a past chat's summary, never
 * its full transcript (fetched separately when the session is opened).
 */
export interface SessionSummary {
  id: string;
  title: string;
  snippet: string;
  updatedAt: number;
}
