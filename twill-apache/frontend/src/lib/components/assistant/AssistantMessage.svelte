<script lang="ts">
  /**
   * AssistantMessage — one assistant turn's bare, avatar-less rendering (011-ai-assistant, US1,
   * T030; design-notes.md "Component anatomy" — "Assistant message"). The prototype's dead
   * `AssistantAvatar` is deliberately NOT ported (design-notes.md "Prototype scaffolding NOT to
   * port"). Rendered by `MessageThread.svelte` for every `messages` entry with
   * `kind === 'assistant'`; PRESENTATIONAL (props + callbacks only, no store import —
   * decisions-log.md "T017" seam #2).
   *
   * Content: `MarkdownView` over `[...message.sealed, ...openBlocks]` (decisions-log.md "T017"
   * point 3, "T025" open-tail seam) — `openBlocks` defaults to `[]`, so a fully-sealed message
   * (every fixture this component's own contract test uses) needs no caller-supplied value.
   *
   * Structured question (US2, T044; D-004): when `message.question` is set, `StructuredQuestion`
   * (T042) mounts immediately BELOW the already-streamed content — never above it, and never as a
   * re-print of `question.prompt` as body text (the model already streamed that prose as ordinary
   * `data` right before the `interaction` line ended the turn; `StructuredQuestion` itself uses
   * `prompt` only as the controls' accessible group label). PLACEMENT (task judgment, no pinned
   * test governs the exact position — documented per the task's own request): the design capture
   * (`design/screenshots/desktop-assistant-conversation-light.png`) shows the proposal card
   * directly under the streamed paragraph, ahead of any per-message action row, so this block
   * renders after `.assistant-message-content` and before the incomplete/failure/copy chrome
   * below. `answered` is derived as `message.answeredAt !== undefined` (FR-012b) — this component
   * holds no state of its own for it. Absent for every message without a `question` (ordinary
   * answers and incomplete ones alike) — nothing renders in that case, per D-004.
   *
   * Chrome below the content (and the structured question, when present), each independently
   * gated:
   * - Incomplete marker (FR-017a): shown whenever `message.incomplete` is set, identical text
   *   for both `'stopped'` and `'failed'`.
   * - Failure line + retry (FR-017 — LATER ADDITION to `MessageThread.svelte.test.ts`;
   *   orchestrator ruling: the retry affordance renders ON THE FAILED MESSAGE ITSELF, beside its
   *   incomplete marker): shown only for `'failed'`, never `'stopped'` (a deliberate stop is not
   *   an error). The retry BUTTON additionally requires `onRetry` — PINNED CHOICE: an absent
   *   `onRetry` means no button at all, never a rendered-but-inert control, since retry is the
   *   member's only recovery path.
   * - Copy action (FR-018; T080 SECOND revision): ABSENT while this message's own turn is still
   *   open, PRESENT once it has ended — whether normally or early (`incomplete: 'stopped'`/
   *   `'failed'` alike; FR-018 is conditioned only on the turn having ended, never on
   *   completeness). "Still open" is derived from `message.streaming` — the model's own
   *   authoritative turn-lifecycle field (`$lib/assistant`'s `AssistantMessage.streaming`),
   *   never from a caller-supplied prop. FIRST FIX WAS UNSOUND (review-caught regression,
   *   corrected here): an earlier version derived this from `message.sealedUpTo >=
   *   message.raw.length`, but `src/lib/markdown/stream.ts`'s `trySealParagraph` seals a
   *   paragraph the instant a following blank line arrives, so a chunk landing on a paragraph
   *   boundary drives `sealedUpTo` to `raw.length` (and `openBlocksFor` back to `[]`) while the
   *   turn is still wide open — observed to persist for SECONDS during a tool-call/"thinking"
   *   pause between paragraphs. `sealed`/`sealedUpTo` exist to serve markdown rendering and
   *   cannot answer a lifecycle question; `message.streaming` is the model field built for
   *   exactly that. When present, calls `onCopy?.(message.raw)` with
   *   the raw markdown source. The `navigator.clipboard` write itself is the CALLER's business
   *   (this component only reports the member's intent — no test pins who performs the write). A
   *   transient "Copied" label swap acknowledges the click, using the canonical `assistant_copied`
   *   key (decisions-log.md "T017"); its exact duration is this component's own choice —
   *   `MessageThread.svelte.test.ts`'s header states the swap itself is not pinned. The control
   *   sits in a right-aligned action row (reading-rail edge) and carries a `Copy` icon
   *   (`src/lib/components/icons/`, `aria-hidden`) beside its label — chrome, not a primary
   *   action, so it stays visually quiet at rest.
   *
   * Props (frozen seam — `MessageThread.svelte.test.ts`, T019/T030, extended by that file's own
   * "LATER ADDITION" section for `onRetry`; `onAnswer` is US2/T044's own additive-optional
   * extension, mirroring the same pattern — a caller that omits it simply gets a `StructuredQuestion`
   * whose activation is inert, never a missing/broken render): `{ message: AssistantMessage;
   * onItemRef: (uri: string) => void; onCopy?: (text: string) => void; onRetry?: () => void;
   * onAnswer?: (values: string[]) => void; openBlocks?: Block[] }`.
   */
  import type { AssistantMessage } from '$lib/assistant';
  import type { Block } from '$lib/markdown';
  import { m } from '$lib/paraglide/messages';

  import MarkdownView from '$lib/components/markdown/MarkdownView.svelte';
  import { Copy } from '$lib/components/icons';
  import StructuredQuestion from './StructuredQuestion.svelte';

  type Props = {
    message: AssistantMessage;
    onItemRef: (uri: string) => void;
    onCopy?: (text: string) => void;
    onRetry?: () => void;
    onAnswer?: (values: string[]) => void;
    openBlocks?: Block[];
  };

  let {
    message,
    onItemRef,
    onCopy,
    onRetry,
    onAnswer,
    openBlocks = []
  }: Props = $props();

  const blocks = $derived([...message.sealed, ...openBlocks]);

  /** T080 (second pass): the copy action is chrome for an ENDED turn only — read directly from
   *  `message.streaming`, the model's authoritative turn-lifecycle field (never a
   *  caller-supplied prop, never re-derived from `sealedUpTo`/`raw` — see this component's own
   *  header "Copy action" for why that shortcut is unsound). */
  const turnEnded = $derived(!message.streaming);

  /** Not pinned by any test (see this component's own header) — a plain, common copy-button
   *  convention: acknowledge the click for a couple of seconds, then revert. */
  const COPIED_FEEDBACK_MS = 2000;

  let copied = $state(false);
  let copiedTimer: ReturnType<typeof setTimeout> | undefined;

  function handleCopyClick(): void {
    onCopy?.(message.raw);
    copied = true;
    clearTimeout(copiedTimer);
    copiedTimer = setTimeout(() => {
      copied = false;
    }, COPIED_FEEDBACK_MS);
  }

  $effect(() => {
    return () => clearTimeout(copiedTimer);
  });
</script>

<div
  class="assistant-message"
  data-testid="assistant-message"
  data-message-id={message.id}
>
  <div
    class="assistant-message-content"
    data-testid="assistant-message-content"
  >
    <MarkdownView {blocks} {onItemRef} />
  </div>

  {#if message.question}
    <div
      class="assistant-message-question"
      data-testid="assistant-message-question"
    >
      <StructuredQuestion
        question={message.question}
        answered={message.answeredAt !== undefined}
        onAnswer={(values) => onAnswer?.(values)}
      />
    </div>
  {/if}

  {#if message.incomplete}
    <p
      class="assistant-message-incomplete"
      data-testid="assistant-message-incomplete"
    >
      {m.assistant_incomplete()}
    </p>
  {/if}

  {#if message.incomplete === 'failed'}
    <div class="assistant-message-failure">
      <p class="assistant-message-error" data-testid="assistant-message-error">
        {m.assistant_error()}
      </p>
      {#if onRetry}
        <button
          type="button"
          class="assistant-message-retry"
          data-testid="assistant-message-retry"
          onclick={() => onRetry?.()}
        >
          {m.assistant_retry()}
        </button>
      {/if}
    </div>
  {/if}

  {#if turnEnded}
    <div class="assistant-message-actions">
      <button
        type="button"
        class="assistant-message-copy"
        data-testid="assistant-message-copy"
        onclick={handleCopyClick}
      >
        <Copy size="0.875rem" aria-hidden="true" />
        {copied ? m.assistant_copied() : m.assistant_copy()}
      </button>
    </div>
  {/if}
</div>

<style>
  .assistant-message {
    width: 100%;
    padding: 1rem 0 0.25rem; /* 16px 0 4px, design-notes.md "Component anatomy" */
  }

  .assistant-message-question {
    /* Gap between the streamed prose and the card, judgment call — design/screenshots/
       desktop-assistant-conversation-light.png shows a generous break here; not pinned by any
       test (component header "Structured question"). */
    margin-top: 1rem;
  }

  .assistant-message-incomplete {
    margin: 0.5rem 0 0;
    color: var(--color-text-faint);
    font-size: 0.75rem;
    font-style: italic;
  }

  .assistant-message-failure {
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    gap: 0.5rem;
    margin-top: 0.5rem;
  }

  .assistant-message-error {
    margin: 0;
    color: var(--color-danger);
    font-weight: 600;
    font-size: 0.8125rem;
  }

  .assistant-message-retry {
    min-height: 0;
    padding: 0.375rem 0.75rem;
    border-radius: var(--radius-control);
    border: 1px solid var(--color-border);
    background: var(--color-surface);
    color: var(--color-text);
    font-size: 0.75rem;
    font-weight: 500;
    cursor: pointer;
  }

  .assistant-message-retry:hover {
    background: var(--color-hover);
  }

  .assistant-message-actions {
    /* Right-aligned to the reading rail's own edge (T080) — chrome, not a primary action. */
    display: flex;
    justify-content: flex-end;
    margin-top: 0.5rem;
  }

  .assistant-message-copy {
    display: inline-flex;
    align-items: center;
    gap: 0.25rem;
    min-height: 0;
    padding: 0;
    border: 0;
    background: none;
    color: var(--color-text-faint);
    font-size: 0.75rem;
    cursor: pointer;
  }

  .assistant-message-copy:hover {
    color: var(--color-text-muted);
  }
</style>
