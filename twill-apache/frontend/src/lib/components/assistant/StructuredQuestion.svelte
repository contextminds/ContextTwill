<script lang="ts">
  /**
   * StructuredQuestion — the assistant's N-option question block (011-ai-assistant, US2, T042).
   * Authoritative contract: `StructuredQuestion.svelte.test.ts` (T038) — this component matches
   * its pinned prop/DOM contract EXACTLY.
   *
   * Renders `interaction.{selection,prompt,options,allowFreeText}` (data-model.md §3) as
   * activatable controls (FR-012a) — never the prototype's hardcoded two-button Confirm/Decline
   * pair (design-notes.md delta 1: the live `interaction` envelope returns an arbitrary N
   * options, six in the observed probe, D-004). `question.prompt` is NEVER rendered as visible
   * text here: the model already streamed it as ordinary `data` immediately before the
   * `interaction` line, so re-printing it would duplicate the transcript (D-004). It becomes the
   * options container's plain `aria-label` instead — the accessible group name — mirroring
   * `ViewControls.svelte`'s `role="radiogroup" aria-label={...}` precedent rather than
   * `aria-labelledby` plus a hidden legend node (both are accessible-name-algorithm equivalent;
   * this repo already has the simpler technique in hand).
   *
   * Two independent selection modes (FR-012a), each mirroring an existing same-shape precedent
   * rather than inventing a third:
   * - `selection: 'single'` → options container `role="radiogroup"`; each option a
   *   `<button role="radio">` (mirrors `ViewControls.svelte`). Activating ANY option calls
   *   `onAnswer([value])` immediately — no pending/confirm step. REVIEW FIX-LOOP (🟡 finding 1):
   *   the activated option's raw `value` is additionally tracked in `sentValue`, a `$state` set
   *   SYNCHRONOUSLY in the same handler, BEFORE `onAnswer` fires — each option's `aria-checked`
   *   reflects it (`sentValue === option.value`) so a screen-reader user learns WHICH option was
   *   picked, on the SAME render as the click, independent of and ahead of the caller's own later
   *   re-render once `answered` turns true (mirrors `ViewControls.svelte`'s
   *   `aria-checked={option.id === groupingId}`, adapted to an internally-tracked pick since this
   *   component's prop surface carries no external "current selection" for this mode).
   * - `selection: 'multiple'` → options container `role="group"` (mirrors
   *   `FilterControl.svelte`'s checkbox-popover wrapper); each option a plain
   *   `<button aria-pressed>` toggle (mirrors `DocumentList.svelte`'s tag-pill filters /
   *   `FolderAccessPanel.svelte`'s segmented control — NOT `role="checkbox"`, which has zero
   *   precedent in this codebase). Toggling mutates only this component's own internal reactive
   *   set (uncontrolled) and never calls `onAnswer` itself; a separate confirm control
   *   (`m.assistant_confirm_selection()`) sends the selection once clicked, disabled at zero
   *   selected. Values are sent in DECLARED `question.options` order, never click order.
   *
   * `allowFreeText` is a deliberate no-op here: this component renders no free-text input of its
   * own. "The composer stays usable for a typed answer" (FR-012a) is a property of the sibling
   * Composer staying enabled while `phase === 'awaiting-answer'` — `context.svelte.ts`'s contract
   * (T039/T043), not this presentational leaf's.
   *
   * ANSWERED STATE (FR-012b): `answered: true` puts the native `disabled` attribute on every
   * option AND the confirm control — never a purely visual affectation, so neither a real click
   * nor a raw `dispatchEvent` reaches a handler (defense in depth, mirrors `Composer.svelte`'s
   * disabled-textarea posture). The header status band additionally swaps its text from
   * `m.assistant_answer_waiting()` to `m.assistant_answered()`. REVIEW FIX-LOOP (🟡 finding 2):
   * that swap was silent to assistive tech — the status band now carries `role="status"`
   * (implicit `aria-live="polite"` per the ARIA spec) in BOTH states, mirroring this exact
   * directory's own `ActivityIndicator.svelte` precedent, so waiting → answered is announced
   * without focus ever moving.
   *
   * STYLE (design-notes.md delta 1 "What we keep" + tokens.md): the prototype's `ProposalCard`
   * visual vocabulary — bordered card, accent-soft header band with a mono uppercase eyebrow — is
   * kept; its hardcoded two-button structure is rejected. The eyebrow IS the status band text
   * (there is no separate "WRITE PROPOSAL"-style label, which would misname a non-write
   * question, and the "DECISION …"/"LINKS TO …" body under the prototype's card is the model's
   * own streamed prose — `AssistantMessage`'s `MarkdownView`, not this component). Mapping for N
   * equal options (documented per the task's request): options use the BORDERED-SECONDARY
   * treatment (mirrors the prototype's "Decline" button and this codebase's tag-pill/segmented-
   * control idiom) — equal peers, never a primary/secondary pair; ACCENT-PRIMARY is reserved for
   * the one multi-select confirm action (mirrors the prototype's "Confirm & record" button and
   * this codebase's `.primary-button` idiom). A selected (pressed) toggle shows an
   * accent-soft/accent-line state; disabled controls mute via the house `opacity: 0.6` +
   * `cursor: not-allowed` convention (`ConfirmStrip.svelte`, `FolderManageBar.svelte`,
   * `TeamMembers.svelte`, …).
   *
   * Props (frozen seam, presentational only — decisions-log.md "T017" seam #2, no store import):
   * `{ question: StructuredQuestion; answered: boolean; onAnswer: (values: string[]) => void }`.
   * `onAnswer` always receives an array of raw option `value`s — one for `'single'`, N (declared
   * order) for `'multiple'` — and never joins them; that is `context.svelte.ts`'s (T043) job.
   */
  import { SvelteSet } from 'svelte/reactivity';
  import type { StructuredQuestion } from '$lib/assistant';
  import { m } from '$lib/paraglide/messages';

  type Props = {
    question: StructuredQuestion;
    answered: boolean;
    onAnswer: (values: string[]) => void;
  };

  let { question, answered, onAnswer }: Props = $props();

  const isSingle = $derived(question.selection === 'single');

  /** Uncontrolled multi-select picks — mutated only by `toggleOption`, read by `confirmSelection`
   *  and each option's `aria-pressed`. `SvelteSet` (not a plain `Set`) so in-place `.add`/
   *  `.delete` mutation is itself reactive (mirrors `FolderTreeRow.svelte`'s identical
   *  precedent) — this component never reassigns `selected`, only mutates it. */
  const selected = new SvelteSet<string>();

  /** The `value` of the single-select option THIS component has itself sent via `onAnswer`, or
   *  `undefined` before any option has been activated — review fix-loop (🟡 finding 1): backs
   *  each option's `aria-checked` (`sentValue === option.value`) so a screen-reader user learns
   *  WHICH option was picked, since (unlike `selected` above) `selection: 'single'`'s prop
   *  surface carries no external "current selection" to reflect otherwise. Set SYNCHRONOUSLY by
   *  `selectSingle`, BEFORE `onAnswer` fires, so `aria-checked` flips on the SAME render as the
   *  click — never waiting on the caller's own later re-render once `answered` turns true. Reset
   *  to `undefined` by the SAME question-identity effect that clears `selected` below (shared
   *  `trackedQuestion` guard), never by an `answered` flip alone: `AssistantMessage.svelte`
   *  passes the identical `question` object reference across that re-render (only
   *  `message.answeredAt` changes), so the recorded pick must survive it. Unused while
   *  `question.selection === 'multiple'`, mirroring how `selected` above stays unused for
   *  `'single'`. */
  let sentValue = $state<string | undefined>(undefined);

  /** Plain (non-reactive) snapshot of the `question` `selected`/`sentValue` belong to, so the
   *  effect below can tell a genuinely NEW question (a different object) apart from an unrelated
   *  re-render — an `answered` prop flip alone, the exact re-render `AssistantMessage.svelte`
   *  drives once a question is answered (the SAME `question` object crosses it) — and clear both
   *  stale picks exactly once per identity change. `undefined` until the effect's first run so
   *  `question` is only ever read inside its closure, never in a top-level initializer (Svelte
   *  flags the latter as capturing just a one-time snapshot, `state_referenced_locally`) — the
   *  resulting first-run clear is a no-op in practice, since both fields already start
   *  empty/`undefined`. */
  let trackedQuestion: StructuredQuestion | undefined;

  $effect(() => {
    if (trackedQuestion !== question) {
      trackedQuestion = question;
      selected.clear();
      sentValue = undefined;
    }
  });

  /** `selection: 'single'` — sends immediately, no pending step (component header). Records
   *  `value` into `sentValue` SYNCHRONOUSLY, BEFORE `onAnswer` fires (review fix-loop 🟡 finding
   *  1) — so the clicked option's `aria-checked` flips to `"true"` on this exact render, never a
   *  later one. */
  function selectSingle(value: string): void {
    if (answered) return;
    sentValue = value;
    onAnswer([value]);
  }

  /** `selection: 'multiple'` — toggles this component's own uncontrolled selection; never calls
   *  `onAnswer` by itself (component header). */
  function toggleOption(value: string): void {
    if (answered) return;
    if (selected.has(value)) {
      selected.delete(value);
    } else {
      selected.add(value);
    }
  }

  /** Sends the current picks in DECLARED `question.options` order, never click order (component
   *  header "CONFIRM ORDERING"). No-ops while answered or with nothing selected — the confirm
   *  control's own `disabled` attribute already covers a real click; this guard additionally
   *  covers a raw `dispatchEvent` bypassing that (defense in depth, mirrors the option handlers
   *  above and `Composer.svelte`'s disabled-textarea posture). */
  function confirmSelection(): void {
    if (answered || selected.size === 0) return;
    onAnswer(
      question.options
        .filter((option) => selected.has(option.value))
        .map((option) => option.value)
    );
  }
</script>

<div class="structured-question" data-testid="structured-question">
  <div
    class="structured-question-status"
    data-testid="structured-question-status"
    role="status"
  >
    {answered ? m.assistant_answered() : m.assistant_answer_waiting()}
  </div>

  <div class="structured-question-body">
    <div
      class="structured-question-options"
      data-testid="structured-question-options"
      role={isSingle ? 'radiogroup' : 'group'}
      aria-label={question.prompt}
    >
      {#each question.options as option (option.value)}
        {#if isSingle}
          <button
            type="button"
            class="structured-question-option"
            data-testid="structured-question-option"
            data-value={option.value}
            role="radio"
            aria-checked={sentValue === option.value}
            disabled={answered}
            onclick={() => selectSingle(option.value)}
          >
            {option.label}
          </button>
        {:else}
          <button
            type="button"
            class="structured-question-option"
            data-testid="structured-question-option"
            data-value={option.value}
            aria-pressed={selected.has(option.value)}
            disabled={answered}
            onclick={() => toggleOption(option.value)}
          >
            {option.label}
          </button>
        {/if}
      {/each}
    </div>

    {#if !isSingle}
      <button
        type="button"
        class="structured-question-confirm"
        data-testid="structured-question-confirm"
        disabled={answered || selected.size === 0}
        onclick={confirmSelection}
      >
        {m.assistant_confirm_selection()}
      </button>
    {/if}
  </div>
</div>

<style>
  .structured-question {
    display: flex;
    flex-direction: column;
    overflow: hidden; /* clips the header band's square corners to the card's own radius */
    border: 1px solid var(--color-border);
    border-radius: var(--radius-surface);
    background: var(--color-surface);
  }

  .structured-question-status {
    padding: 0.5rem 0.875rem; /* 8px 14px */
    border-bottom: 1px solid var(--color-accent-line);
    background: var(--color-accent-soft);
    color: var(--color-accent);
    font-family: var(--font-mono);
    font-size: 0.6875rem; /* 11px — tokens.md dense ramp */
    font-weight: 600;
    text-transform: uppercase;
    letter-spacing: 0.08em; /* tokens.md "0.06-0.1em on uppercase mono eyebrows" */
  }

  .structured-question-body {
    display: flex;
    flex-direction: column;
    align-items: flex-start; /* options row + confirm size to content, never stretch full-width */
    gap: 0.75rem; /* 12px */
    padding: 0.875rem; /* 14px */
  }

  .structured-question-options {
    display: flex;
    flex-wrap: wrap; /* design-notes.md delta 1: "options wrap for N options" */
    gap: 0.5rem; /* 8px */
  }

  .structured-question-option {
    border: 1px solid var(--color-border);
    border-radius: var(--radius-control);
    padding: 0.5rem 0.875rem; /* 8px 14px */
    background: var(--color-surface);
    color: var(--color-text);
    font: inherit;
    font-size: 0.8125rem; /* 13px */
    font-weight: 500;
    cursor: pointer;
  }

  .structured-question-option:not(:disabled):hover {
    background: var(--color-hover);
  }

  .structured-question-option:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  /* Selected multi-select toggle — single-select options never carry `aria-pressed` (component
     header: no externally-supplied "current pick" to reflect for that mode). */
  .structured-question-option[aria-pressed='true'] {
    border-color: var(--color-accent-line);
    background: var(--color-accent-soft);
    color: var(--color-accent);
    font-weight: 600;
  }

  .structured-question-option:disabled {
    cursor: not-allowed;
    opacity: 0.6;
  }

  /* Accent-primary — reserved for the ONE multi-select confirm action; the equal-peer options
     above stay bordered-secondary (component header "STYLE"). */
  .structured-question-confirm {
    border: 1px solid transparent;
    border-radius: var(--radius-control);
    padding: 0.5rem 1rem; /* 8px 16px */
    background: var(--color-accent);
    color: var(--color-accent-contrast);
    font: inherit;
    font-size: 0.8125rem; /* 13px */
    font-weight: 600;
    cursor: pointer;
  }

  .structured-question-confirm:not(:disabled):hover {
    filter: brightness(1.05);
  }

  .structured-question-confirm:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .structured-question-confirm:disabled {
    cursor: not-allowed;
    opacity: 0.6;
  }
</style>
