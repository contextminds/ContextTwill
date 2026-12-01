/**
 * Wire envelope -> typed event: the assistant NDJSON stream's SEMANTICS layer (feature
 * 011-ai-assistant, T014). Takes one already-`JSON.parse`d NDJSON line (`unknown`, straight off
 * `ndjson.ts`'s line reader) and turns it into a single typed {@link AssistantStreamEvent}, or
 * `null` when the line carries none of the six recognized envelope kinds. Line/chunk framing
 * and the "a line that fails `JSON.parse` is discarded" half of D-001 belong to `ndjson.ts`
 * (`readNdjsonLines`); this file owns everything AFTER that boundary — the "parsed object with
 * an unrecognized key is ignored" half of D-001, plus every per-envelope default
 * (D-002/D-003/D-004/D-005). Split per plan.md's Structure Decision so the two failure modes
 * stay independently unit-testable — exactly the pair that drifted between the two bm-docs
 * documents this feature corrects (T036).
 *
 * Design choices, recorded so a reader never has to reverse-engineer them from the shapes alone:
 *  - `data`/`status`/`reasoning`/`toolData` are FLATTENED onto the event (the wire's own field
 *    names plus only a `kind` tag) — the event itself IS the activity update, and none of these
 *    four needs to match a separately-named internal type (data-model.md §3's `Activity` is a
 *    DIFFERENT, further-derived `{state, detail?}` shape that `context.svelte.ts` builds from a
 *    SEQUENCE of `status`/`toolData` events, not a 1:1 mapping of one event).
 *  - `interaction` instead nests the fully-defaulted internal {@link StructuredQuestion}
 *    (data-model.md §3, from `./types`) under `.question`, because that IS an existing named
 *    internal-model type — `context.svelte.ts` can assign
 *    `assistantMessage.question = event.question` directly, with zero further transformation.
 *  - `kind` (not `status`, not `type`) is the discriminant field name: `status` would collide
 *    with the wire's own `status` envelope key/value (`{kind: 'status', ...}` reads fine; a
 *    `status`-named discriminant would force `{status: 'status', ...}`, which does not); `type`
 *    is reserved by the sibling `src/lib/markdown/types.ts` `Block`/`Inline` discriminant in this
 *    SAME feature, so a different name keeps "stream event" and "markdown node" visually distinct
 *    wherever both are in scope (`context.svelte.ts`, `AssistantMessage.svelte`).
 *  - D-002: every `ToolDataWire` field except `name` is optional here — `context` stays a plain
 *    STRING, never `{resultSummary}`; `../bm-docs/contracts/llm-chat-streaming-protocol.md` and
 *    `php-endpoints.yaml` disagree with live reality AND with each other, so neither is trusted
 *    alone.
 *  - D-003/D-005: `status.state` and `reasoning.text` are genuinely optional and unordered on the
 *    live wire (two of three live probes never emitted `thinking` at all; `reasoning` was never
 *    observed live at all) — a missing sub-field parses without error, never treated as required.
 *  - D-004: `interaction` models a general N-option question (a live probe returned six options
 *    with `allowFreeText` present), defaulted per data-model.md §3: `selection` -> `'single'`, an
 *    option's `label` -> its own `value`, `allowFreeText` -> `false`, absent `options` -> `[]`,
 *    absent `prompt` -> `''` (never observed live — the real interaction line always carries
 *    `prompt` — so this is a defensive-only path, not load-bearing).
 *    `StructuredQuestion.id` carries NO default (stays `undefined` when the wire omits it) —
 *    data-model.md §3 names a default only for `selection`/`label`/`allowFreeText`.
 *  - D-001: {@link parseEnvelope} returns `null`, NEVER throws, for an object with no recognized
 *    top-level key, and — defensively, since `obj` is `unknown` — for any non-object JSON value
 *    (`null`, a bare string/number/array) that could in principle survive `ndjson.ts`'s
 *    `JSON.parse` (which only rejects syntactically INVALID JSON, not syntactically valid JSON of
 *    the wrong shape). Once a recognized key IS present, this parser always produces an event of
 *    that kind: a malformed inner field is treated the same as an absent one (its own default
 *    applies) rather than failing the whole line.
 *  - T089 (FR-017/FR-017a/FR-017b; decisions-log.md "T089"): the sixth kind, `error`, closes a gap
 *    that is NOT yet on the live wire — absence is the normal case, never a defect, and every
 *    existing fixture/live probe keeps passing untouched. Detected by the SAME key-presence idiom
 *    (`'error' in obj`) as the other five, so `{error: null}` still resolves to a recognized
 *    `error` event (`message: undefined`), never a fall-through to `null` — mirrors how
 *    `{status: null}` would still be a recognized `status` event. `message` reads straight off
 *    `obj.error` through the existing `asOptionalString` helper — no nested payload object to
 *    unwrap, unlike `status`/`reasoning`/`toolData`/`interaction`. THIS IS NOT A D-006/FR-017b
 *    VIOLATION: those forbid classifying failure by INSPECTING THE ASSISTANT'S ANSWER TEXT
 *    (sniffing `data` CONTENT for, e.g., the substring "Error:") — an explicit `error` ENVELOPE is
 *    a distinct, structured top-level wire KEY, the SAME category of signal as a non-2xx HTTP
 *    status or a stalled stream (D-006's own "Escalation" note names a typed `error` envelope as
 *    "the right fix"), never message-content sniffing. `context.svelte.ts`'s own `#runTurn` read
 *    loop — never its per-event `#applyEvent` — is what ends the turn on this kind; that class's
 *    module header and decisions-log.md's "T089" entry carry the full design record, including the
 *    double-turn-finalization hazard routing this through the read loop (not the per-event
 *    applier) avoids.
 *
 * LEAF MODULE — zero `$lib`/`$app` imports, zero external imports, relative imports only
 * (AGENTS.md "Leaf-module rule"): keeps this parser importable from the standalone
 * `tests/live/vitest.config.ts` (no SvelteKit runtime, no `$lib`/`$app` resolution), so
 * `tests/live/assistant.live.test.ts` can run it directly against real stream responses.
 */

import type { StructuredQuestion } from './types';

/**
 * One interpreted NDJSON stream line (data-model.md §1 -> semantics), produced by
 * {@link parseEnvelope} from a single already-`JSON.parse`d wire envelope. `kind` is the
 * discriminant (chosen over `status`/`type` — see the module header for why).
 *
 * - `data` / `status` / `reasoning` / `toolData` are FLATTENED: the event carries the wire
 *   envelope's own fields directly, with only `kind` added — there is no further-named internal
 *   type these four need to match.
 * - `interaction` instead nests the fully-defaulted internal {@link StructuredQuestion} under
 *   `.question` (data-model.md §3) — the shape `context.svelte.ts` assigns straight onto an
 *   `AssistantMessage.question`, with no further transformation.
 * - `error` (T089, FR-017/FR-017a/FR-017b) carries the wire's own optional description verbatim
 *   as `message` — a distinct, structured top-level wire KEY, never `data` content sniffing
 *   (D-006/FR-017b; see the module header). Not yet emitted by the live backend — absence is the
 *   normal case, never a defect. Ends the turn at `context.svelte.ts`'s `#runTurn` read-loop
 *   boundary, never inside `#applyEvent`.
 */
export type AssistantStreamEvent =
  | { kind: 'data'; text: string }
  | { kind: 'status'; state?: 'thinking' | 'tool' | 'responding' }
  | { kind: 'reasoning'; text?: string }
  | {
      kind: 'toolData';
      id?: string;
      name: string;
      phase?: 'started' | 'executing' | 'completed';
      context?: string;
    }
  | { kind: 'interaction'; question: StructuredQuestion }
  | { kind: 'error'; message?: string };

/**
 * Interprets one already-`JSON.parse`d NDJSON stream line into a typed
 * {@link AssistantStreamEvent}, applying every per-field default named in data-model.md §1/§3
 * (D-002/D-003/D-004/D-005). Total and pure — never throws, regardless of how malformed `obj` is.
 *
 * @param obj - a value straight off `JSON.parse` (via `ndjson.ts`'s line reader), typed
 *   `unknown` because a syntactically valid JSON line need not carry the wire's expected shape.
 * @returns the typed event for whichever of the six envelope keys (`data`, `status`, `reasoning`,
 *   `toolData`, `interaction`, `error` — T089) is present on `obj`, or `null` when `obj` is not a
 *   JSON object, or is an object with none of those six keys (D-001 forward-compatibility: an
 *   unrecognized key is ignored, never an error).
 */
export function parseEnvelope(obj: unknown): AssistantStreamEvent | null {
  if (!isRecord(obj)) {
    return null;
  }

  if ('data' in obj) {
    return { kind: 'data', text: asString(obj.data) };
  }

  if ('status' in obj) {
    const status = asRecord(obj.status);
    return { kind: 'status', state: asState(status.state) };
  }

  if ('reasoning' in obj) {
    const reasoning = asRecord(obj.reasoning);
    return { kind: 'reasoning', text: asOptionalString(reasoning.text) };
  }

  if ('toolData' in obj) {
    const toolData = asRecord(obj.toolData);
    return {
      kind: 'toolData',
      id: asOptionalString(toolData.id),
      name: asString(toolData.name),
      phase: asPhase(toolData.phase),
      context: asOptionalString(toolData.context)
    };
  }

  if ('interaction' in obj) {
    return {
      kind: 'interaction',
      question: toStructuredQuestion(obj.interaction)
    };
  }

  if ('error' in obj) {
    // T089 (FR-017/FR-017a/FR-017b): a distinct, structured top-level wire KEY — the same
    // category of transport-level signal as a non-2xx HTTP status or a stalled stream (D-006's
    // own "Escalation" note), never `data` CONTENT sniffing (module header has the full
    // D-006/FR-017b non-violation argument). Detected by key PRESENCE, exactly like the five
    // kinds above, so `{error: null}` still resolves to a recognized `error` event rather than
    // falling through to `null` below.
    return { kind: 'error', message: asOptionalString(obj.error) };
  }

  return null;
}

// -----------------------------------------------------------------------------------------
// Internal helpers — small, total field readers so every optional-field default above is
// applied uniformly whether the wire field is ABSENT or present with the wrong runtime type
// (both are "not usable", never a thrown error).
// -----------------------------------------------------------------------------------------

/** Narrows to a plain JSON object — excludes `null` and arrays, mirrors `config/parse.ts`'s
 *  `isRecord`. */
function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/** A nested envelope payload (`status`/`reasoning`/`toolData`/`interaction`) read as a record,
 *  falling back to `{}` so every field below it resolves through the same absent-field default
 *  instead of a separate malformed-payload code path. */
function asRecord(value: unknown): Record<string, unknown> {
  return isRecord(value) ? value : {};
}

/** A required wire string field, defaulting to `''` when absent or not a string (the same
 *  fallback data-model.md §3 names for `StructuredQuestion.prompt`; never load-bearing for
 *  `toolData.name`, which the live wire always sends). */
function asString(value: unknown): string {
  return typeof value === 'string' ? value : '';
}

/** An optional wire string field, staying `undefined` when absent or not a string. */
function asOptionalString(value: unknown): string | undefined {
  return typeof value === 'string' ? value : undefined;
}

/** `status.state` (D-003): passes a recognized literal through verbatim, `undefined` otherwise —
 *  two of three live probes never emitted this field at all. */
function asState(
  value: unknown
): 'thinking' | 'tool' | 'responding' | undefined {
  return value === 'thinking' || value === 'tool' || value === 'responding'
    ? value
    : undefined;
}

/** `toolData.phase`: passes a recognized literal through verbatim, `undefined` otherwise — the
 *  `started`/`executing` phases carry no `context` live, but `phase` itself is still optional at
 *  this boundary (D-002). */
function asPhase(
  value: unknown
): 'started' | 'executing' | 'completed' | undefined {
  return value === 'started' || value === 'executing' || value === 'completed'
    ? value
    : undefined;
}

/** Resolves an `InteractionWire` payload into the fully-defaulted internal
 *  {@link StructuredQuestion} (data-model.md §3): `selection` -> `'single'`, `prompt` -> `''`,
 *  `options` -> `[]`, `allowFreeText` -> `false`. `id` carries no default — it stays `undefined`
 *  when the wire omits it. */
function toStructuredQuestion(value: unknown): StructuredQuestion {
  const interaction = asRecord(value);
  return {
    id: asOptionalString(interaction.id),
    selection: interaction.selection === 'multiple' ? 'multiple' : 'single',
    prompt: asString(interaction.prompt),
    options: toOptions(interaction.options),
    allowFreeText: interaction.allowFreeText === true
  };
}

/** Resolves `InteractionWire.options` into the internal `{label, value}[]`: an absent or
 *  non-array value becomes `[]`; each option's `label` falls back to its own `value` when the
 *  wire omits it (data-model.md §3). */
function toOptions(value: unknown): Array<{ label: string; value: string }> {
  if (!Array.isArray(value)) {
    return [];
  }
  return value.map((option) => {
    const record = asRecord(option);
    const optionValue = asString(record.value);
    return {
      label: asOptionalString(record.label) ?? optionValue,
      value: optionValue
    };
  });
}
