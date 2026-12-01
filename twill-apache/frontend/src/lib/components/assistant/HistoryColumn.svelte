<script lang="ts">
  /**
   * HistoryColumn — the assistant page's history-column content (011-ai-assistant; T056 shipped
   * the SUGGESTED TASKS shell, US4/T067 completes it). Authoritative contract:
   * `HistoryColumn.svelte.test.ts` + `SessionRow.svelte.test.ts` (T061) — this component matches
   * their pinned prop/DOM contract EXACTLY. `AssistantPane.svelte` owns the fixed 220px/border/
   * padding geometry on its OWN `.history-column` div (unchanged) — this component renders only
   * what goes INSIDE that already-positioned region at >=900px, plus its OWN self-contained
   * mobile bar + drawer below that breakpoint (see "THE <900PX BAR + DRAWER").
   *
   * SECTIONS, TOP TO BOTTOM (contracts/assistant-page.md "Anatomy": "New chat / Predefined
   * prompts / Sessions"): New chat button, SUGGESTED TASKS (T056, unchanged), RECENT (eyebrow +
   * the session list or an explanatory empty state). All three live inside ONE reused block,
   * `[data-testid="history-content"]` — see "THE <900PX BAR + DRAWER" for why a single reused
   * block matters. (T078, Constitution II: the Figma capture's history column also showed a
   * session-retention-period footer as a fourth, bottom-most element; no FR, no contract, and
   * nothing in ../bm-docs/ ever backed an actual retention policy, so that element, its message
   * key, and its CSS rule were deleted rather than reworded — decisions-log.md records the
   * divergence from the design capture.)
   *
   * PROP SURFACE — ADDITIVE over T056's `{ tasks, defaultLocale, onPromptSelect }` (unchanged:
   * still the caller-resolved `ResolvedConfig.assistantTasks` / `.defaultInterfaceLocale` slice,
   * research.md D-016, read-only, shared byte-identical with `EmptyChat.svelte`) plus, new here:
   * `sessions` (array/caller order, NEVER re-sorted by this component), `activeSessionId`,
   * `onNewChat`, `onOpenSession(id)`, `onDeleteSession(id)`.
   *
   * ACTIVATION SENDS, ONE ACTION (decisions-log.md "US3 pre-ruling"; FR-011, unchanged from
   * T056): a SUGGESTED TASKS prompt resolves its TEXT (never the label) and calls
   * `onPromptSelect` — the caller (`AssistantPane`) decides what "send" means.
   *
   * EMPTY/ABSENT TASKS vs EMPTY HISTORY — two DIFFERENT design calls, deliberately not the same
   * treatment: an empty `tasks[]` hides the WHOLE SUGGESTED TASKS section (D-016, T056, unchanged
   * — no heading/subtitle of its own worth keeping visible over nothing). An empty `sessions[]`
   * does NOT hide RECENT the same way: contracts/assistant-page.md "Empty and edge states" calls
   * for "an explanatory empty state" specifically, so `history-recent-heading` always renders and
   * `[data-testid="history-empty"]` (`m.assistant_history_empty()`) replaces just the list
   * (FR-021: "New chat still works" regardless).
   *
   * DELETE (FR-023): each session mounts one `SessionRow` (own contract:
   * `SessionRow.svelte.test.ts`) inside a `[data-testid="history-session-<id>"]` host this
   * component provides — `SessionRow` itself carries no id (it owns exactly one session); this
   * component closes over `session.id` for both `onOpen`/`onDelete` callbacks.
   *
   * THE <900PX BAR + DRAWER (design-notes.md "Layout": "a 44px bar (History hamburger left, New
   * chat right) that opens a 260px left drawer over a scrim") — DESIGN CALL: lives INSIDE this
   * component, not a separate `AssistantPane`-level host (tasks.md's T067 line names only this
   * file and `SessionRow.svelte`). Structure, both always in the DOM (pure-CSS responsive — no
   * `window.matchMedia` JS branching anywhere in this codebase):
   *   - `[data-testid="history-mobile-bar"]` — a persistent 44px bar, hidden at >=900px, visible
   *     below it. Hosts `[data-testid="history-mobile-history-toggle"]` (icon-only, `aria-label`
   *     from `m.assistant_history()`, opens the drawer) and
   *     `[data-testid="history-mobile-new-chat"]` (visible text incl. `m.assistant_new_chat()`,
   *     calls `onNewChat()` DIRECTLY — a shortcut independent of the drawer).
   *   - `[data-testid="history-content"]` — the ONE New-chat/SUGGESTED-TASKS/RECENT block, reused
   *     UNCHANGED for both the static >=900px column and the <900px drawer body (screenshots/
   *     README.md's capture also shows a retention footer in this stack; T078 deliberately does
   *     NOT reproduce it — see this file's own T078 note above). At >=900px always visible (normal
   *     flow, filling the pane's own `.history-column`). At <900px: hidden by default; opening the
   *     drawer switches it to a `position: fixed`, 260px-wide sliding panel (mirrors
   *     `MobileNavDrawer.svelte`'s identical fixed-panel shape) — escaping `.history-column`'s own
   *     collapsed box entirely (see the companion `AssistantPane.svelte` edit below), so it renders
   *     correctly regardless of that ancestor's own width. A drawer-only title
   *     (`m.assistant_history()` — the SAME key as the toggle's `aria-label`, decisions-log.md
   *     "T061": "reuses the identical key rather than minting a second one for near-duplicate
   *     copy") heads the reused content only while open.
   *   - `[data-testid="history-drawer-scrim"]` — conditionally MOUNTED (not just CSS-hidden,
   *     mirrors `ItemDetailPanel`'s own conditional-mount overlays elsewhere in this codebase)
   *     only while the drawer is open; clicking it closes the drawer. An additional `min-width`
   *     query (see the stylesheet) keeps it inert if `drawerOpen` ever survives a resize past the
   *     breakpoint — pure CSS, no viewport JS.
   *   Escape closes the drawer for as long as it is open (mirrors `admin/ConfirmStrip.svelte` /
   *   `library/ConfirmStrip.svelte`'s identical document-level listener) — a lightweight nicety,
   *   not a full dialog/focus-trap: this task's own scope note asks for "minimal pinned
   *   observables" only (bar exists, toggle opens a drawer hosting the content + scrim, scrim
   *   click closes), and no test requires more.
   *
   * FOCUS (T071 accessibility pass; US4 review 🟡, decisions-log.md "Phase 6 close"): the SAME
   * `$effect` additionally moves focus to `history-drawer-title` the instant the drawer mounts
   * and restores it to `history-mobile-history-toggle` once the drawer closes (Escape, scrim
   * click, or this component's own unmount — an `$effect` cleanup fires in all three) — mirrors
   * `MobileNavDrawer.svelte`'s own "G6 dialog semantics" open/restore transfer WITHOUT that
   * component's `role="dialog"`/`aria-modal`/Tab-focus-trap, staying consistent with the
   * "lightweight nicety" posture the paragraph above already declares for this drawer.
   *
   * COMPANION EDIT (flagged by `HistoryColumn.svelte.test.ts`'s own header, executed in this same
   * change): `AssistantPane.svelte`'s previous `@media (max-width: 56.25rem) { .history-column {
   * display: none; } }` rule hid its OWN wrapper outright — since a `display:none` ancestor hides
   * every descendant regardless of that descendant's own CSS, this component's mobile bar could
   * never actually become visible through it. That rule now collapses the wrapper's fixed
   * width/padding/border/background instead of hiding it, and lets `.assistant-pane` stack its
   * two regions in a column below the breakpoint — see that file's own updated comment.
   *
   * GROUP LABEL (T071 accessibility pass; US3 review 🟢): the SUGGESTED TASKS prompt row
   * (`.history-prompts`) is `role="group"` `aria-labelledby`-associated with its own
   * `history-suggested-tasks-heading` eyebrow (an `$props.id()`-minted id, mirrors
   * `settings/AccountSection.svelte`'s identical sibling label/`role="group"` pairing) — a
   * screen-reader user landing on one of its buttons via any navigation other than reading
   * linearly now still learns it is one of the "Suggested tasks", not an unlabelled button list.
   * RECENT's own eyebrow/list pairing is unchanged (out of this audit's named scope).
   *
   * i18n: SEVEN `assistant_*` keys total across this file and `SessionRow.svelte`
   * (decisions-log.md "T061"; T078 dropped the retention-footer key from the original eight — see
   * this file's own T078 note above): `assistant_new_chat`, `assistant_recent`,
   * `assistant_history_empty`, `assistant_history` (this file); `assistant_delete_session`,
   * `assistant_delete_session_confirm`, `assistant_cancel` (`SessionRow.svelte`). Called
   * directly, same convention as every other Red suite in this directory (T068 lands them in the
   * same wave).
   *
   * SYNCHRONOUS DRAWER TOGGLE: every `drawerOpen` write is followed by `flushSync()` —
   * `HistoryColumn.svelte.test.ts` queries the DOM synchronously immediately after a raw
   * `.click()`, with no intervening `await tick()` (mirrors `admin/TeamMembers.svelte`'s
   * identical documented idiom, and `SessionRow.svelte`'s own identical fix for its
   * `confirming` toggle).
   */
  import { flushSync, type Component } from 'svelte';
  import { resolveText } from '$lib/config';
  import type { ResolvedAssistantTask } from '$lib/config';
  import {
    ArrowsLeftRight,
    CaretRight,
    List,
    ListBullets,
    MagnifyingGlass,
    NotePencil,
    Plus,
    Sparkle,
    Target
  } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';
  import { currentLanguage } from '$lib/platform';
  import type { SessionSummary } from '$lib/assistant';

  import SessionRow from './SessionRow.svelte';

  type Props = {
    tasks: readonly ResolvedAssistantTask[];
    defaultLocale: string;
    onPromptSelect: (prompt: string) => void;
    sessions: readonly SessionSummary[];
    activeSessionId: string | null;
    onNewChat: () => void;
    onOpenSession: (id: string) => void;
    onDeleteSession: (id: string) => void;
  };

  let {
    tasks,
    defaultLocale,
    onPromptSelect,
    sessions,
    activeSessionId,
    onNewChat,
    onOpenSession,
    onDeleteSession
  }: Props = $props();

  /** Group-labels the SUGGESTED TASKS prompt row off its own eyebrow (component header "GROUP
   *  LABEL") — mirrors `settings/PreferenceSection.svelte`/`settings/AccountSection.svelte`'s
   *  identical `$props.id()` pattern. */
  const suggestedTasksHeadingId = $props.id();

  type TaskIconDefinition = {
    component: Component;
    name: string;
  };

  const taskIcons: Readonly<Record<string, TaskIconDefinition>> = {
    agenda: { component: ListBullets, name: 'list-bullets' },
    agendaBrief: { component: NotePencil, name: 'note-pencil' },
    agendaOverview: { component: MagnifyingGlass, name: 'magnifying-glass' },
    strategyAlignment: {
      component: ArrowsLeftRight,
      name: 'arrows-left-right'
    },
    strategyCompleteness: { component: Target, name: 'target' }
  };
  const fallbackTaskIcon: TaskIconDefinition = {
    component: Sparkle,
    name: 'sparkle'
  };

  /** Sends the RESOLVED prompt text (never the label) — the one activation this component
   *  performs on the caller's behalf (component header "ACTIVATION SENDS, ONE ACTION"). */
  function selectPrompt(task: ResolvedAssistantTask): void {
    onPromptSelect(resolveText(task.prompt, currentLanguage(), defaultLocale));
  }

  /** <900px drawer open/closed (component header "THE <900PX BAR + DRAWER") — never reset by a
   *  viewport change of its own accord; the stylesheet's media queries alone decide whether this
   *  state has any visible effect at the current width. */
  let drawerOpen = $state(false);

  /** Bound targets for the FOCUS paragraph's open/restore transfer (component header "FOCUS"):
   *  the drawer's own visible heading (focused on open) and the mobile bar's History toggle
   *  (focus-restore target once the drawer closes — mounted for the drawer's entire lifetime,
   *  unlike anything inside the `{#if drawerOpen}` content itself). */
  let historyToggleEl: HTMLButtonElement | undefined = $state();
  let drawerTitleEl: HTMLParagraphElement | undefined = $state();

  function openDrawer(): void {
    drawerOpen = true;
    flushSync();
  }

  function closeDrawer(): void {
    drawerOpen = false;
    flushSync();
  }

  $effect(() => {
    if (!drawerOpen) {
      return;
    }

    // FOCUS (component header) — moves focus into the drawer on open; the cleanup below runs on
    // every close path (Escape, scrim click, or this component's own unmount) and restores focus
    // to the toggle that opened it.
    drawerTitleEl?.focus();

    function handleKeydown(event: KeyboardEvent): void {
      if (event.key === 'Escape') {
        event.preventDefault();
        closeDrawer();
      }
    }

    document.addEventListener('keydown', handleKeydown);
    return () => {
      document.removeEventListener('keydown', handleKeydown);
      historyToggleEl?.focus();
    };
  });
</script>

<div class="history-mobile-bar" data-testid="history-mobile-bar">
  <button
    type="button"
    class="history-mobile-toggle"
    data-testid="history-mobile-history-toggle"
    aria-label={m.assistant_history()}
    bind:this={historyToggleEl}
    onclick={openDrawer}
  >
    <List size="1.125rem" aria-hidden="true" />
  </button>
  <button
    type="button"
    class="history-mobile-new-chat"
    data-testid="history-mobile-new-chat"
    onclick={() => onNewChat()}
  >
    <Plus size="0.875rem" aria-hidden="true" />
    {m.assistant_new_chat()}
  </button>
</div>

{#if drawerOpen}
  <button
    type="button"
    class="history-drawer-scrim"
    data-testid="history-drawer-scrim"
    aria-hidden="true"
    tabindex="-1"
    onclick={closeDrawer}
  ></button>
{/if}

<div
  class="history-content"
  class:drawer-open={drawerOpen}
  data-testid="history-content"
>
  {#if drawerOpen}
    <p class="history-drawer-title" tabindex="-1" bind:this={drawerTitleEl}>
      {m.assistant_history()}
    </p>
  {/if}

  <button
    type="button"
    class="history-new-chat"
    data-testid="history-new-chat"
    onclick={() => onNewChat()}
  >
    <Plus size="1rem" aria-hidden="true" />
    {m.assistant_new_chat()}
  </button>

  {#if tasks.length > 0}
    <div class="history-suggested-tasks" data-testid="history-suggested-tasks">
      <p
        class="history-eyebrow"
        data-testid="history-suggested-tasks-heading"
        id={suggestedTasksHeadingId}
      >
        {m.assistant_suggested_tasks()}
      </p>
      <div
        class="history-prompts"
        role="group"
        aria-labelledby={suggestedTasksHeadingId}
      >
        {#each tasks as task (task.id)}
          {@const taskIcon = taskIcons[task.id] ?? fallbackTaskIcon}
          {@const TaskIcon = taskIcon.component}
          <button
            type="button"
            class="history-prompt"
            data-testid={`history-prompt-${task.id}`}
            onclick={() => selectPrompt(task)}
          >
            <span
              class="history-prompt-icon"
              data-task-icon={taskIcon.name}
              aria-hidden="true"
            >
              <TaskIcon size="0.8125rem" />
            </span>
            <span class="history-prompt-label">
              {resolveText(task.label, currentLanguage(), defaultLocale)}
            </span>
            <CaretRight
              class="history-prompt-chevron"
              size="0.6875rem"
              aria-hidden="true"
            />
          </button>
        {/each}
      </div>
    </div>
  {/if}

  <div class="history-recent" data-testid="history-recent">
    <p class="history-eyebrow" data-testid="history-recent-heading">
      {m.assistant_recent()}
    </p>
    {#if sessions.length > 0}
      <div class="history-session-list" role="list">
        {#each sessions as session (session.id)}
          <div
            class="history-session-wrapper"
            data-testid={`history-session-${session.id}`}
          >
            <SessionRow
              {session}
              active={session.id === activeSessionId}
              onOpen={() => onOpenSession(session.id)}
              onDelete={() => onDeleteSession(session.id)}
            />
          </div>
        {/each}
      </div>
    {:else}
      <p class="history-empty" data-testid="history-empty">
        {m.assistant_history_empty()}
      </p>
    {/if}
  </div>
</div>

<style>
  .history-mobile-bar {
    display: none; /* shown <900px only, see the media query below */
    align-items: center;
    gap: 0.5rem;
    height: 2.75rem; /* 44px, tokens.md "mobile bar 44" */
    padding: 0 0.75rem;
    border-bottom: 1px solid var(--color-border);
    background: var(--color-sidebar);
  }

  .history-mobile-toggle {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    width: 2.25rem;
    height: 2.25rem;
    min-height: 0; /* overrides the app-wide 44px button floor: this is a small icon control
      inside an already-44px bar, not a standalone tap target needing its own extra floor */
    padding: 0;
    border: none;
    border-radius: var(--radius-control);
    background: transparent;
    color: var(--color-text-muted);
    cursor: pointer;
  }

  .history-mobile-toggle:hover {
    background: var(--color-hover);
  }

  .history-mobile-toggle:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .history-mobile-new-chat {
    display: inline-flex;
    align-items: center;
    gap: 0.375rem;
    margin-inline-start: auto; /* "History hamburger left, New chat right" */
    min-height: 0;
    border: none;
    border-radius: var(--radius-control);
    background: transparent;
    padding: 0.375rem 0.625rem;
    color: var(--color-accent);
    font: inherit;
    font-size: 0.8125rem;
    font-weight: 600;
    cursor: pointer;
  }

  .history-mobile-new-chat:hover {
    background: var(--color-hover);
  }

  .history-mobile-new-chat:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .history-drawer-scrim {
    position: fixed;
    inset: 0;
    z-index: 40; /* house convention for a scrim beneath its drawer, mirrors
      MobileNavDrawer.svelte/DocumentLibrary.svelte/ItemDetailPanel.svelte */
    border: none;
    padding: 0;
    background: var(--color-overlay);
    cursor: pointer;
  }

  /* Keeps the scrim inert above the breakpoint even if `drawerOpen` survives a live resize (no
     viewport JS — component header "THE <900PX BAR + DRAWER"); deliberately non-overlapping with
     the max-width:56.25rem query below (901px vs <=900px). */
  @media (min-width: 56.3125rem) {
    .history-drawer-scrim {
      display: none;
    }
  }

  .history-content {
    display: flex;
    height: 100%;
    min-height: 0;
    flex-direction: column;
    gap: 0.75rem;
  }

  .history-drawer-title {
    flex-shrink: 0;
    margin: 0;
    color: var(--color-text);
    font-size: 0.875rem;
    font-weight: 600;
  }

  .history-new-chat {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: flex-start;
    gap: 0.375rem;
    width: 100%;
    border: 1px solid var(--color-border);
    border-radius: var(
      --radius-control
    ); /* tokens.md "Radii and spacing": "New chat" -> 6/7 */
    background: var(--color-surface);
    padding: 0.5rem 0.75rem;
    color: var(--color-accent);
    font: inherit;
    font-size: 0.8125rem;
    font-weight: 600;
    cursor: pointer;
  }

  .history-new-chat:hover {
    background: var(--color-hover);
  }

  .history-new-chat:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .history-suggested-tasks {
    display: flex;
    flex-direction: column;
    flex-shrink: 0;
    gap: 0.375rem; /* 6px — unpinned; matches this column's own dense internal rhythm */
    padding-bottom: 0.875rem;
    border-bottom: 1px solid var(--color-border-soft);
  }

  .history-eyebrow {
    margin: 0;
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.6875rem; /* 11px — tokens.md dense ramp, mirrors StructuredQuestion.svelte's
      own mono-uppercase eyebrow sizing (tokens.md "Mono uppercase... is the label register") */
    font-weight: 600;
    letter-spacing: 0.08em; /* tokens.md "0.06-0.1em on uppercase mono eyebrows" */
    text-transform: uppercase;
  }

  .history-prompts {
    display: flex;
    flex-direction: column;
    gap: 0.3125rem;
  }

  .history-prompt {
    display: flex;
    align-items: center;
    gap: 0.5625rem;
    width: 100%;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-control);
    padding: 0.5rem 0.625rem;
    background: var(--color-surface);
    color: var(--color-text-muted);
    font: inherit;
    font-size: 0.75rem; /* 12px, design-notes.md "Predefined prompts" */
    font-weight: 500;
    line-height: 1.3;
    text-align: left;
    cursor: pointer;
    transition:
      border-color 0.15s,
      background 0.15s;
  }

  .history-prompt:hover {
    border-color: var(--color-accent-line);
    background: var(--color-accent-soft);
  }

  .history-prompt:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .history-prompt-icon {
    display: flex;
    flex-shrink: 0;
    color: var(--color-accent);
    opacity: 0.75;
  }

  .history-prompt-label {
    flex: 1;
  }

  .history-prompt :global(.history-prompt-chevron) {
    flex-shrink: 0;
    color: var(--color-text-faint);
  }

  .history-prompt:hover .history-prompt-label,
  .history-prompt:hover :global(.history-prompt-chevron) {
    color: var(--color-accent);
  }

  .history-recent {
    display: flex;
    min-height: 0;
    flex: 1; /* absorbs the column's own remaining height so the session list terminates cleanly
      at the column's bottom — design-notes.md "Layout": "only the session list scrolls" */
    flex-direction: column;
    gap: 0.375rem;
  }

  .history-session-list {
    display: flex;
    min-height: 0;
    flex: 1;
    flex-direction: column;
    gap: 0.125rem;
    overflow-y: auto; /* the ONE scrolling region — everything else in history-content stays put */
  }

  .history-empty {
    margin: 0;
    color: var(--color-text-faint);
    font-size: 0.75rem;
    line-height: 1.5;
  }

  /* --breakpoint-sidebar (56.25rem / 900px, literal per src/app.css's own note that media
     queries cannot read custom properties) — matches AssistantPane.svelte's/
     ItemDetailPanel.svelte's identical literal. */
  @media (max-width: 56.25rem) {
    .history-mobile-bar {
      display: flex;
    }

    .history-content {
      display: none;
    }

    .history-content.drawer-open {
      display: flex;
      position: fixed;
      inset-block: 0;
      inset-inline-start: 0;
      z-index: 41; /* above history-drawer-scrim's 40, mirrors the same house pairing.
        COINCIDENCE (T071 audit, US4 review 🟢, not fixed here — documented only):
        `ItemDetailPanel.svelte`'s own <=900px full-screen overlay (its `.item-detail-panel`
        rule under the identical 56.25rem breakpoint) is ALSO z-index 41, unpaired with any
        scrim of its own (D-IMPL-2: it is opaque and covers the whole viewport). Nothing in
        either file closes one when the other opens, so both CAN be mounted at once; as
        same-context `position: fixed` peers at equal z-index, later DOM order wins ties, and
        ItemDetailPanel is the later sibling in AssistantPane.svelte's markup (inside
        `.conversation`, after this drawer's own `.history-column` host) — so it would render
        on top of, and visually hide, an open drawer in that combined state. No pinned test or
        design capture governs the combination; forcing one closed when the other opens would
        be a behavior change beyond this audit's scope. */
      width: 16.25rem; /* 260px, tokens.md "drawer 260" */
      height: auto;
      padding: 0.75rem 0.625rem; /* mirrors the >=900px column's own internal padding, which the
        wrapper (AssistantPane's .history-column) no longer supplies at this width */
      border-inline-end: 1px solid var(--color-border);
      background: var(--color-bg);
      overflow-y: auto;
    }
  }
</style>
