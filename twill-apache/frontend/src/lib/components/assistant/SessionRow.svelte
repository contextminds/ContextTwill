<script lang="ts">
  /**
   * SessionRow — one past chat session inside the assistant's history list (011-ai-assistant,
   * US4, T067). Authoritative contract: `SessionRow.svelte.test.ts` (T061) — this component
   * matches its pinned prop/DOM contract EXACTLY. Mounted once per {@link SessionSummary} by
   * `HistoryColumn.svelte` (same task), each instance wrapped in that caller's own
   * `history-session-<id>` testid host — this component itself carries no id-based testid of its
   * own (mirrors `DraftAttachment.svelte`'s identical "the caller closes over identity" shape).
   *
   * PRESENTATIONAL ONLY (decisions-log.md "T017" seam #2, extended to US4): props + callbacks,
   * no store import.
   *
   * STRUCTURE (design-notes.md "Component anatomy" → "Session row"): a 3-line stack — title
   * (12.5px/500), snippet (10.5px), date (10px mono) — all single-line ellipsized, living inside
   * ONE clickable control (`onOpen`, no arguments — this component owns exactly one session, so
   * there is nothing to identify, mirroring `DraftAttachment.svelte`'s `onRemove()` shape).
   * `active` drives `--color-active-bg` + a 2px accent `border-inline-start` (always RESERVED,
   * transparent when inactive, so toggling `active` never shifts the row's own content) + an
   * accent-colored title.
   *
   * DELETE (FR-023) — inline, non-modal, two-step: `session-row-delete` (a `Trash` icon button)
   * is ALWAYS mounted, visible (an opacity-driven hover/focus-visible reveal — NEVER
   * `display:none`/conditionally rendered, the pinned a11y requirement so a keyboard/AT user can
   * reach it without ever hovering) and never `disabled`. Clicking it does NOT delete — it flips
   * a LOCAL `confirming` flag that swaps the row's title/snippet/date stack for an inline confirm
   * strip (`session-row-confirm`), mirroring the PATTERN `admin/ConfirmStrip.svelte` /
   * `library/ConfirmStrip.svelte` establish (inline swap, Confirm + Cancel, no dialog/focus-trap
   * semantics) WITHOUT importing either (both are declared per-feature-owned "intentional
   * duplication" by their own headers) and without a fifth prop. `onDelete()` fires only from the
   * confirm step's own confirm control, also with no arguments.
   *
   * FOCUS MANAGEMENT (T071 accessibility pass; US4 review 🟡, decisions-log.md "Phase 6 close":
   * this component's confirm strip previously dropped focus to `<body>` instead of matching its
   * own cited `library/ConfirmStrip.svelte` precedent): the SAME `$effect`-on-`confirming` shape
   * that component uses is mirrored here rather than imported (component header "DELETE" already
   * establishes duplication-over-import for this pattern) — focus moves to
   * `session-row-confirm-delete` the instant the confirm step mounts, `Escape` cancels for as
   * long as it stays open (a `document`-level listener, so it cancels regardless of which of the
   * step's two buttons currently has focus, without implying full dialog/focus-trap semantics
   * this still-inline, non-modal swap does not have), and focus RESTORES to the always-mounted
   * `session-row-delete` trigger once the step closes — on cancel, on confirm (before
   * `onDelete()`'s own, possibly-async, effect on this row plays out), and on this component's
   * own unmount, since an `$effect` cleanup fires in all three cases.
   *
   * DATE FORMAT: `updatedAt` is epoch milliseconds (mirrors every other epoch field in this
   * codebase), formatted via the repeated house idiom
   * `new Intl.DateTimeFormat(getLocale(), { dateStyle: 'medium' })` — no shared helper exists
   * anywhere in `$lib` for this (`dashboard/ItemCard.svelte`, `library/DocumentRow.svelte`, …
   * each keep their own copy); this component follows suit. Deliberately NOT the prototype's
   * relative "Today"/"Yesterday" labels (`SessionRow.svelte.test.ts`'s own header: a "now"-
   * relative format would make every dated assertion non-deterministic).
   *
   * EMPTY SNIPPET: `session.snippet` may legitimately be `''` (a session whose summary has not
   * yet produced one). The snippet line still renders — an explicit `min-height` on its own rule
   * reserves the line's height regardless of content — rather than collapsing to a 2-line stack,
   * so every row in the list keeps a consistent height.
   *
   * A11Y-FLOOR INTERACTION: `src/app.css`'s global `button { min-height: var(--touch-target) }`
   * (44px) would, left alone, make the absolutely positioned `session-row-delete` taller than a
   * tight row and spill into a neighbour. Fixed by giving `.session-row` itself the SAME 44px
   * floor (already close to what the 3-line stack needs anyway) and stretching the delete
   * button's own box to match via `top/bottom: 0` — the two floors then coincide instead of
   * fighting (mirrors `Composer.svelte`'s own documented reasoning for the identical global rule,
   * a different fix shape because this button never needs to be smaller than 44px here).
   *
   * DOM CONTRACT: root `[data-testid="session-row"]`, `role="listitem"`,
   * `data-active="true"|"false"`; `session-row-title`/`-snippet`/`-date` (all inside the one
   * clickable stack); `session-row-delete`; confirming state `session-row-confirm` /
   * `-confirm-delete` / `-confirm-cancel`.
   *
   * SYNCHRONOUS CONFIRM-STEP TOGGLE: every `confirming` write is followed by `flushSync()` —
   * `SessionRow.svelte.test.ts`/`HistoryColumn.svelte.test.ts` query the DOM synchronously
   * immediately after a raw `.click()`, with no intervening `await tick()` (mirrors
   * `admin/TeamMembers.svelte`'s identical documented idiom for its own remove-confirm toggle,
   * the same `{#if removeConfirmEmail === member.email}` PATTERN this component's own "DELETE"
   * paragraph above already cites).
   */
  import { flushSync } from 'svelte';
  import { Trash } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';
  import { getLocale } from '$lib/paraglide/runtime';
  import type { SessionSummary } from '$lib/assistant';

  type Props = {
    session: SessionSummary;
    active: boolean;
    onOpen: () => void;
    onDelete: () => void;
  };

  let { session, active, onOpen, onDelete }: Props = $props();

  /** Local, non-modal confirm-step toggle (component header "DELETE") — never propagated to the
   *  caller until the confirm step's own confirm control fires. */
  let confirming = $state(false);

  /** Bound targets for the FOCUS MANAGEMENT effect below (component header): the confirm step's
   *  own destructive confirm control (focused on open) and the always-mounted delete trigger
   *  (focus-restore target once the step closes — present and stable across both the confirming
   *  and normal branches, unlike anything inside the `{#if confirming}` swap). */
  let confirmButtonEl: HTMLButtonElement | undefined = $state();
  let deleteButtonEl: HTMLButtonElement | undefined = $state();

  /** House date-formatting idiom (component header "DATE FORMAT") — reactive to both a fresh
   *  `session.updatedAt` and the active locale. */
  const dateLabel = $derived(
    new Intl.DateTimeFormat(getLocale(), { dateStyle: 'medium' }).format(
      new Date(session.updatedAt)
    )
  );

  function requestDelete(): void {
    confirming = true;
    flushSync();
  }

  function confirmDelete(): void {
    confirming = false;
    flushSync();
    onDelete();
  }

  function cancelDelete(): void {
    confirming = false;
    flushSync();
  }

  // FOCUS MANAGEMENT (component header) — mirrors `library/ConfirmStrip.svelte`'s own `$effect`
  // shape exactly (focus the confirm control on mount, document-level Escape for the strip's
  // lifetime), extended with a focus-RESTORE this row's confirm step did not previously have:
  // the cleanup below runs whenever `confirming` flips back to `false` (cancel OR confirm) and
  // on this component's own unmount, in every case handing focus back to the always-mounted
  // `session-row-delete` trigger rather than letting it drop to `<body>`.
  $effect(() => {
    if (!confirming) return;

    confirmButtonEl?.focus();

    function handleKeydown(event: KeyboardEvent): void {
      if (event.key === 'Escape') {
        event.preventDefault();
        cancelDelete();
      }
    }

    document.addEventListener('keydown', handleKeydown);
    return () => {
      document.removeEventListener('keydown', handleKeydown);
      deleteButtonEl?.focus();
    };
  });
</script>

<div
  class="session-row"
  data-testid="session-row"
  data-active={active ? 'true' : 'false'}
  role="listitem"
>
  {#if confirming}
    <div class="session-row-confirm" data-testid="session-row-confirm">
      <button
        type="button"
        class="session-row-confirm-cancel"
        data-testid="session-row-confirm-cancel"
        aria-label={m.assistant_cancel()}
        onclick={cancelDelete}
      >
        {m.assistant_cancel()}
      </button>
      <button
        type="button"
        class="session-row-confirm-delete"
        data-testid="session-row-confirm-delete"
        aria-label={m.assistant_delete_session_confirm()}
        bind:this={confirmButtonEl}
        onclick={confirmDelete}
      >
        {m.assistant_delete_session_confirm()}
      </button>
    </div>
  {:else}
    <button type="button" class="session-row-main" onclick={() => onOpen()}>
      <span class="session-row-title" data-testid="session-row-title">
        {session.title}
      </span>
      <!--      <span class="session-row-snippet" data-testid="session-row-snippet">-->
      <!--        {session.snippet}-->
      <!--      </span>-->
      <span class="session-row-date" data-testid="session-row-date">
        {dateLabel}
      </span>
    </button>
  {/if}

  <button
    type="button"
    class="session-row-delete"
    data-testid="session-row-delete"
    aria-label={m.assistant_delete_session()}
    bind:this={deleteButtonEl}
    onclick={requestDelete}
  >
    <Trash size="0.75rem" aria-hidden="true" />
  </button>
</div>

<style>
  .session-row {
    position: relative;
    min-height: 2.75rem; /* --touch-target floor, matched here (not just on session-row-delete)
      so that button's own inherited floor never exceeds this row's own height and spills into a
      neighbour (component header "A11Y-FLOOR INTERACTION") */
    /* 28px right reserved for the delete button (design-notes.md "Session row": "row reserves
       paddingRight: 28"); left/vertical unpinned, matching the column's own dense rhythm */
    padding: 0.375rem 1.75rem 0.375rem 0.5rem;
    border-inline-start: 2px solid transparent; /* always reserved so `active` never shifts
      content, design-notes.md "active state is --color-active-bg + a 2px accent left border" */
    border-radius: var(--radius-control);
    transition: background 0.1s;
  }

  .session-row[data-active='true'] {
    border-inline-start-color: var(--color-accent);
    background: var(--color-active-bg);
  }

  .session-row[data-active='false']:hover {
    background: var(--color-hover);
  }

  .session-row-main {
    display: flex;
    width: 100%;
    flex-direction: column;
    gap: 0.125rem;
    border: none;
    background: transparent;
    padding: 0;
    color: inherit;
    font: inherit;
    text-align: left;
    cursor: pointer;
  }

  .session-row-main:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
    border-radius: var(--radius-control);
  }

  .session-row-title {
    min-width: 0;
    overflow: hidden;
    color: var(--color-text);
    font-size: 0.78125rem; /* 12.5px, design-notes.md "Session row" */
    font-weight: 500;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .session-row[data-active='true'] .session-row-title {
    color: var(--color-accent);
  }

  /*.session-row-snippet {*/
  /*  min-width: 0;*/
  /*  min-height: 1.3em; !* reserves the line's own height even when session.snippet is '' —*/
  /*    component header "EMPTY SNIPPET" *!*/
  /*  overflow: hidden;*/
  /*  color: var(--color-text-muted);*/
  /*  font-size: 0.65625rem; !* 10.5px, design-notes.md "Session row" *!*/
  /*  line-height: 1.3;*/
  /*  text-overflow: ellipsis;*/
  /*  white-space: nowrap;*/
  /*}*/

  .session-row-date {
    min-width: 0;
    overflow: hidden;
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.625rem; /* 10px mono, design-notes.md "Session row" */
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  /* Hover/focus-visible reveal via opacity ONLY — never display/visibility, which would remove
     it from `toBeVisible()` and from keyboard reach (component header "DELETE"). Stretched to the
     row's own top/bottom so its inherited a11y-floor height can never exceed this row's. */
  .session-row-delete {
    position: absolute;
    top: 0;
    right: 0.1875rem;
    bottom: 0;
    display: inline-flex;
    width: 1.5rem;
    align-items: center;
    justify-content: center;
    padding: 0;
    border: none;
    border-radius: var(--radius-control);
    background: transparent;
    color: var(--color-text-faint);
    cursor: pointer;
    opacity: 0;
    transition: opacity 0.1s ease;
  }

  .session-row:hover .session-row-delete,
  .session-row-delete:focus-visible {
    opacity: 1;
  }

  .session-row-delete:hover {
    color: var(--color-danger);
  }

  .session-row-delete:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-danger);
  }

  .session-row-confirm {
    display: flex;
    height: 100%;
    align-items: center;
    gap: 0.5rem;
  }

  .session-row-confirm-cancel,
  .session-row-confirm-delete {
    border-radius: var(--radius-control);
    padding: 0.25rem 0.625rem;
    font-size: 0.6875rem;
    font-weight: 600;
    cursor: pointer;
  }

  .session-row-confirm-cancel {
    border: 1px solid var(--color-border);
    background: var(--color-surface);
    color: var(--color-text-muted);
  }

  .session-row-confirm-cancel:hover {
    background: var(--color-hover);
  }

  .session-row-confirm-cancel:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .session-row-confirm-delete {
    border: 1px solid transparent;
    background: var(--color-danger);
    color: var(--color-accent-contrast);
  }

  .session-row-confirm-delete:hover {
    filter: brightness(1.08);
  }

  .session-row-confirm-delete:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-danger);
  }
</style>
