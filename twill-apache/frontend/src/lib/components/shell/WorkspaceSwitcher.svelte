<script lang="ts">
  import { goto } from '$app/navigation';
  import { resolve } from '$app/paths';

  import ActionButton from '$lib/components/common/ActionButton.svelte';
  import { CaretDown, CaretUpDown, Check, Plus } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';
  import { runtimeConfiguration } from '$lib/runtime-config';
  import { shell } from '$lib/shell';
  import type { Workspace } from '$lib/shell';

  /**
   * Current-workspace card in the sidebar switcher slot (design-notes.md §2
   * item 2, C3) AND the workspace-switcher flyout (G1, US3, T045).
   *
   * The CARD/TRIGGER stays props-driven (T038 pin, mirrors UserIdentity's
   * isolation approach): monogram + name come from the `workspace` prop, not
   * the store — the caller (ShellSidebar / the `w/[workspaceId]` layout)
   * passes the active `Workspace`. No subtitle line is rendered (C3): the
   * `Workspace` schema has only `id`/`owner`/`name` — the prototype's
   * "northbridge" slug line has no data source and must not be invented.
   *
   * The FLYOUT (opened from the card, listbox pattern per WAI-ARIA APG) reads
   * the `shell` store directly: `shell.workspaces` lists every accessible
   * workspace in verbatim backend order (contracts/workspace-context.md —
   * never sorted/filtered/re-ranked) and `shell.current.workspace.id` marks
   * the active row. Selecting a different workspace navigates to
   * `/w/{id}`; the `w/[workspaceId]` layout load (T030) re-runs on that
   * navigation and owns role refetch, the config-activation hook, and
   * `lastOpenedWorkspaceId` persistence — none of that is re-implemented
   * here. The single-workspace case uses a disclosure caret. The flyout
   * offers workspace creation when the deployment leaves it unprotected.
   */
  type Props = {
    workspace: Workspace;
  };

  let { workspace }: Props = $props();

  let open = $state(false);
  /** Id of the option the listbox pattern treats as "active" (aria-activedescendant target). */
  let activeId = $state<string | null>(null);
  let triggerEl: HTMLButtonElement | undefined = $state();
  let listboxEl: HTMLDivElement | undefined = $state();
  let panelEl: HTMLDivElement | undefined = $state();
  /** Fixed-position coordinates so the panel escapes any scrolling ancestor (the mobile drawer body) instead of being clipped. */
  let panelPosition = $state({ top: 0, left: 0, width: 0 });

  const hasMultipleWorkspaces = $derived(shell.workspaces.length > 1);

  function optionId(id: string): string {
    return `workspace-switcher-option-${id}`;
  }

  function positionPanel(): void {
    if (!triggerEl) return;
    const rect = triggerEl.getBoundingClientRect();
    panelPosition = {
      top: rect.bottom + 4,
      left: rect.left,
      width: rect.width
    };
  }

  function openSwitcher(): void {
    runtimeConfiguration.load();
    positionPanel();
    const currentId = shell.current?.workspace.id;
    activeId =
      currentId && shell.workspaces.some((entry) => entry.id === currentId)
        ? currentId
        : (shell.workspaces[0]?.id ?? null);
    open = true;
  }

  function closeSwitcher(): void {
    open = false;
    triggerEl?.focus();
  }

  function selectWorkspace(id: string): void {
    const currentId = shell.current?.workspace.id;
    if (id === currentId) {
      closeSwitcher();
      return;
    }
    open = false;
    void goto(resolve('/(app)/w/[workspaceId]', { workspaceId: id }));
  }

  function createWorkspace(): void {
    closeSwitcher();
    void goto(resolve('/(app)/workspaces/new'));
  }

  function handleEscape(event: KeyboardEvent): void {
    if (event.key !== 'Escape' || !open) return;
    event.preventDefault();
    event.stopPropagation();
    closeSwitcher();
  }

  function moveActive(step: 1 | -1): void {
    const { workspaces } = shell;
    if (workspaces.length === 0) return;

    const index = workspaces.findIndex((entry) => entry.id === activeId);
    const nextIndex =
      index === -1 ? 0 : (index + step + workspaces.length) % workspaces.length;
    activeId = workspaces[nextIndex].id;
  }

  function handleListboxKeydown(event: KeyboardEvent): void {
    switch (event.key) {
      case 'ArrowDown':
        event.preventDefault();
        moveActive(1);
        break;
      case 'ArrowUp':
        event.preventDefault();
        moveActive(-1);
        break;
      case 'Enter':
        event.preventDefault();
        if (activeId) selectWorkspace(activeId);
        break;
      case 'Escape':
        handleEscape(event);
        break;
      default:
        break;
    }
  }

  function handleDocumentPointerDown(event: PointerEvent): void {
    if (!open) return;

    const target = event.target as Node | null;
    if (target && (triggerEl?.contains(target) || panelEl?.contains(target))) {
      return;
    }
    open = false;
  }

  // Focus enters the listbox as soon as it mounts (G1/T042: "focus enters on
  // open"); restoring to the trigger on close is handled explicitly by
  // closeSwitcher/selectWorkspace/the outside-click and Escape paths above,
  // since only an intentional close (not every reactive re-run of this
  // effect) should move focus back.
  $effect(() => {
    if (open) {
      listboxEl?.focus();
    }
  });

  /**
   * Switcher-avatar monogram for a workspace name (data-model.md "Derived":
   * `monogram`; design-notes.md §2 item 2 — "AR" for "Audit & Risk").
   *
   * Rule: uppercase initials of the first two words when the name has 2+
   * words (`"Audit & Risk"` → `"AR"`, `"Workspace A"` → `"WA"`, ignoring
   * punctuation-only "words" like the bare `&`); a single-word name falls
   * back to its first two characters uppercased (`"Dashboard"` → `"DA"`).
   * An empty/blank name renders a safe two-character placeholder rather than
   * crashing or showing nothing.
   */
  function monogram(name: string): string {
    const words = name.split(/\s+/).filter((word) => /\p{L}|\p{N}/u.test(word));

    if (words.length >= 2) {
      return (words[0].charAt(0) + words[1].charAt(0)).toUpperCase();
    }

    if (words.length === 1) {
      return words[0]
        .slice(0, 2)
        .toUpperCase()
        .padEnd(2, words[0].charAt(0).toUpperCase());
    }

    return '--';
  }

  const initials = $derived(monogram(workspace.name));
</script>

<svelte:document onpointerdown={handleDocumentPointerDown} />

<div class="switcher">
  <button
    type="button"
    class="switcher-card"
    aria-label={m.shell_switcher_current_workspace({ name: workspace.name })}
    aria-haspopup="listbox"
    aria-expanded={open}
    bind:this={triggerEl}
    onclick={() => (open ? closeSwitcher() : openSwitcher())}
    onkeydown={handleEscape}
  >
    <span class="monogram" aria-hidden="true">{initials}</span>
    <span class="name">{workspace.name}</span>
    <span class="caret" aria-hidden="true">
      {#if hasMultipleWorkspaces}
        <CaretUpDown size="0.8125rem" />
      {:else}
        <CaretDown size="0.8125rem" />
      {/if}
    </span>
  </button>

  {#if open}
    <div
      class="switcher-panel"
      bind:this={panelEl}
      style:top="{panelPosition.top}px"
      style:left="{panelPosition.left}px"
      style:width="{panelPosition.width}px"
    >
      <div
        class="switcher-listbox"
        role="listbox"
        aria-label={m.shell_switcher_list_label()}
        aria-activedescendant={activeId ? optionId(activeId) : undefined}
        tabindex="-1"
        bind:this={listboxEl}
        onkeydown={handleListboxKeydown}
      >
        {#each shell.workspaces as entry (entry.id)}
          {@const isCurrent = entry.id === shell.current?.workspace.id}
          <div class="switcher-row">
            <!-- eslint-disable-next-line svelte/a11y-click-events-have-key-events -- WAI-ARIA APG aria-activedescendant listbox pattern: keyboard interaction is handled once on the listbox container's onkeydown above (Arrow/Enter/Escape), not per option; the click here is a mouse-only shortcut equivalent to arrow-to-highlight + Enter. tabindex="-1" keeps the option out of the tab order (roving focus stays on the listbox) while satisfying the interactive-role-needs-tabindex check. -->
            <!-- svelte-ignore a11y_click_events_have_key_events -->
            <div
              id={optionId(entry.id)}
              class="switcher-option"
              class:active={entry.id === activeId}
              class:current={isCurrent}
              role="option"
              aria-selected={isCurrent}
              tabindex="-1"
              data-initials={monogram(entry.name)}
              onclick={() => selectWorkspace(entry.id)}
            >
              <span class="option-name">{entry.name}</span>
              {#if isCurrent}
                <span class="option-check" aria-hidden="true"
                  ><Check size="0.875rem" /></span
                >
              {/if}
            </div>
            {#if isCurrent}
              <!-- Visually-hidden supplementary label, deliberately a SIBLING
                   of (not nested inside) the role="option" element above: it
                   reuses the same shell_switcher_current_workspace wording
                   the closed trigger card exposes as its accessible name, so
                   the "current" concept reads identically whether the
                   switcher is open or closed (G1), without adding a second
                   text node to the option's own accessible name/textContent
                   (workspace-context.md verbatim-list contract — each option
                   embeds only its workspace name). -->
              <span class="sr-only"
                >{m.shell_switcher_current_workspace({
                  name: entry.name
                })}</span
              >
            {/if}
          </div>
        {/each}
      </div>
      {#if runtimeConfiguration.value?.protectedOperations.workspaceCreation === false}
        <div class="switcher-actions">
          <ActionButton
            tone="friendly"
            onclick={createWorkspace}
            onkeydown={handleEscape}
          >
            <Plus size="0.875rem" aria-hidden="true" />
            {m.workspace_create_action()}
          </ActionButton>
        </div>
      {/if}
    </div>
  {/if}
</div>

<style>
  .switcher {
    position: relative;
    width: 100%;
  }

  .switcher-card {
    display: flex;
    width: 100%;
    align-items: center;
    gap: 0.625rem;
    padding: 0.5rem 0.625rem;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-surface);
    background: var(--color-surface);
    cursor: pointer;
    transition: background-color 0.1s ease;
  }

  .switcher-card:hover {
    background: var(--color-hover);
  }

  .monogram {
    display: flex;
    flex: none;
    align-items: center;
    justify-content: center;
    width: 1.625rem;
    height: 1.625rem;
    border-radius: 0.375rem;
    background: var(--color-accent);
    color: var(--color-accent-contrast);
    font-size: 0.6875rem;
    font-weight: 700;
  }

  .name {
    overflow: hidden;
    min-width: 0;
    flex: 1;
    font-size: 0.78rem;
    font-weight: 600;
    line-height: 1.2;
    color: var(--color-text);
    text-align: start;
    white-space: nowrap;
    text-overflow: ellipsis;
  }

  .caret {
    display: flex;
    flex: none;
    align-items: center;
    justify-content: center;
    color: var(--color-text-faint);
  }

  /* Flyout panel (G1/T042): anchored below the trigger card via fixed
     coordinates measured from its bounding rect, so the panel escapes any
     scrolling ancestor (the mobile drawer's `.drawer-body`) instead of being
     clipped, and never shifts sidebar layout. */
  .switcher-panel {
    position: fixed;
    z-index: 45;
    padding: 0.25rem;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-surface);
    background: var(--color-surface);
    box-shadow: var(--shadow-soft);
  }

  /* Wraps each option + its sr-only "current" sibling label without
     participating in the listbox's own flex layout (the option itself
     stays the visible flex item). */
  .switcher-row {
    display: contents;
  }

  .switcher-listbox {
    display: flex;
    flex-direction: column;
    gap: 0.0625rem;
    max-height: 16rem;
    overflow-y: auto;
  }

  .switcher-actions {
    display: grid;
    margin-block-start: 0.25rem;
    padding: 0.375rem 0.25rem 0.25rem;
    border-block-start: 1px solid var(--color-border);
  }

  .switcher-option {
    display: flex;
    align-items: center;
    gap: 0.625rem;
    padding: 0.5rem 0.625rem;
    border-radius: var(--radius-control);
    color: var(--color-text);
    cursor: pointer;
    transition: background-color 0.1s ease;
  }

  /* Monogram rendered as generated content (not a real text node) so the
     option's DOM textContent / accessible-name-from-content stays exactly
     the workspace name — the option row visually mirrors the card's
     monogram + name geometry without adding a second text node. */
  .switcher-option::before {
    content: attr(data-initials);
    display: flex;
    flex: none;
    align-items: center;
    justify-content: center;
    width: 1.625rem;
    height: 1.625rem;
    border-radius: 0.375rem;
    background: var(--color-accent);
    color: var(--color-accent-contrast);
    font-size: 0.6875rem;
    font-weight: 700;
  }

  .switcher-option:hover {
    background: var(--color-hover);
  }

  .switcher-option.active {
    background: var(--color-hover);
  }

  .switcher-option.current {
    background: var(--color-active-bg);
  }

  .option-name {
    overflow: hidden;
    min-width: 0;
    flex: 1;
    font-size: 0.78rem;
    font-weight: 600;
    line-height: 1.2;
    white-space: nowrap;
    text-overflow: ellipsis;
  }

  .option-check {
    display: flex;
    flex: none;
    align-items: center;
    justify-content: center;
    color: var(--color-accent);
  }
</style>
