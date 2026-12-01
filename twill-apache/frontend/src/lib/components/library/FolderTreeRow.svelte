<script lang="ts">
  /**
   * FolderTreeRow — renders one folder-tree row and (recursively, via an internal snippet) its
   * descendants (feature 009-document-library-folders, T020). Used only by `FolderTree.svelte`;
   * not part of the feature's public surface.
   *
   * Recursion is implemented with a self-referencing `{#snippet}` rather than a component
   * self-import, so one `FolderTreeRow` instance (mounted once per top-level node by
   * `FolderTree`) owns the expand/collapse state for its ENTIRE subtree in a single `Set`
   * (below), keyed by node identity (`slugOf`) — simpler than threading per-node state through
   * a chain of nested component instances.
   *
   * `toggleExpanded` calls `flushSync()` after updating that state: Svelte 5 batches `$state`
   * writes into a microtask flush by default, so without it a (un)revealed subtree's first DOM
   * update would land one tick after the click handler returns. The pinned test contract
   * (`FolderTree.svelte.test.ts`) queries the DOM synchronously right after dispatching a raw
   * `.click()` (no intervening `await tick()`), so the flush must happen inside the handler
   * itself.
   *
   * Expand/collapse is INTERNAL state, owned by this component instance and defaulting to
   * EXPANDED for every node (design screenshot `desktop-documents-light.png` + e2e US1-1) —
   * tracked as a set of COLLAPSED node identities (`slugOf`) rather than expanded ones, so a
   * node with no entry in the set starts pre-expanded and only opts out once toggled shut. This
   * state is never lifted to `FolderTree` or the page store (design-notes.md "Folder tree"
   * describes only the *appearance* of expand/collapse, not who owns the state — a deliberate
   * seam decision).
   *
   * DOM/testid contract (pinned verbatim by `FolderTree.svelte.test.ts` and the folder-tree
   * assertions in `e2e/document-library.e2e.ts`): each row wrapper is
   * `data-testid="folder-row-<slug>"` (`<slug>` = `'all'` | `'unassigned'` | the real folder's
   * `id`, no extra prefix). Inside it: `folder-toggle-<slug>` (a real `<button>`, only when
   * `node.children.length > 0`, toggles that node's local expanded flag and never calls
   * `onSelect`), `folder-select-<slug>` (always exactly one `<button>`, the selection action,
   * gets `aria-current="true"` when that row matches `selection`), and `folder-count-<slug>`
   * (always exactly one, text = `String(node.documentCount)`). No other interactive control is
   * ever rendered here — folder management (rename/delete/team-assignment) lives in
   * `FolderManageBar`, mounted by `DocumentList`, never in the tree.
   *
   * Props:
   * - `node`: the `FolderNode` this row (and its subtree) renders.
   * - `depth`: nesting depth for `node` (0 = top-level) — drives indentation (`10 + depth*14`px,
   *   design-notes.md "Folder tree").
   * - `selection`: the page's currently open folder selection — determines which row gets the
   *   "open" (accent-selected) styling and `aria-current`.
   * - `onSelect`: called with the resulting `LibraryOpenFolderSelection` when a row's select
   *   button is clicked.
   */
  import { flushSync } from 'svelte';
  import { SvelteSet } from 'svelte/reactivity';
  import type { FolderNode, LibraryOpenFolderSelection } from '$lib/library';
  import { m } from '$lib/paraglide/messages';
  import { CaretRight, Files, Folder, FolderOpen } from '$lib/components/icons';

  let {
    node,
    depth,
    selection,
    onSelect
  }: {
    node: FolderNode;
    depth: number;
    selection: LibraryOpenFolderSelection;
    onSelect: (selection: LibraryOpenFolderSelection) => void;
  } = $props();

  // `SvelteSet` (not a plain `Set`) so in-place `.add`/`.delete` mutation is itself reactive.
  // Tracks COLLAPSED node identities (inverted from an "expanded" set) so every node starts
  // expanded by default — a node is expanded unless its key has been explicitly collapsed.
  const collapsedKeys = new SvelteSet<string>();

  // Real-folder nodes always carry a non-null `id` (data-model.md "Internal model" — `id` is
  // only `null` for the two special views); the special kinds double as their own slug/key.
  function slugOf(n: FolderNode): string {
    return n.kind === 'folder' ? (n.id as string) : n.kind;
  }

  function isExpanded(n: FolderNode): boolean {
    return !collapsedKeys.has(slugOf(n));
  }

  function toggleExpanded(n: FolderNode): void {
    const key = slugOf(n);
    if (collapsedKeys.has(key)) {
      collapsedKeys.delete(key);
    } else {
      collapsedKeys.add(key);
    }
    // Force the DOM patch to land synchronously within this click handler (rather than a
    // deferred microtask) so a caller that queries the DOM immediately after dispatching the
    // click — e.g. `toggle.click(); container.querySelector(...)` — observes the newly
    // (un)revealed subtree without an extra `tick()`/microtask in between.
    flushSync();
  }

  function isOpen(n: FolderNode): boolean {
    return n.kind === 'folder'
      ? selection.kind === 'folder' && selection.id === n.id
      : selection.kind === n.kind;
  }

  function handleSelect(n: FolderNode): void {
    onSelect(
      n.kind === 'folder'
        ? { kind: 'folder', id: n.id as string }
        : { kind: n.kind }
    );
  }
</script>

{#snippet row(n: FolderNode, rowDepth: number)}
  {@const slug = slugOf(n)}
  {@const hasChildren = n.children.length > 0}
  {@const expanded = isExpanded(n)}
  {@const open = isOpen(n)}
  <div class="folder-row" data-testid={`folder-row-${slug}`}>
    <div
      class="row-line"
      class:open
      class:special={n.kind !== 'folder'}
      style={`padding-left: ${10 + (n.kind === 'folder' ? rowDepth * 14 : 0)}px`}
    >
      {#if n.kind === 'folder' && hasChildren}
        <button
          type="button"
          class="toggle"
          data-testid={`folder-toggle-${slug}`}
          aria-expanded={expanded}
          aria-label={expanded
            ? m.library_tree_collapse()
            : m.library_tree_expand()}
          onclick={() => toggleExpanded(n)}
        >
          <CaretRight
            class={`caret${expanded ? ' expanded' : ''}`}
            aria-hidden="true"
          />
        </button>
      {:else if n.kind === 'folder'}
        <span class="toggle-spacer" aria-hidden="true"></span>
      {/if}

      <button
        type="button"
        class="select"
        data-testid={`folder-select-${slug}`}
        aria-current={open ? 'true' : undefined}
        onclick={() => handleSelect(n)}
      >
        <span class="row-icon" aria-hidden="true">
          {#if n.kind === 'all'}
            <Files size="0.875rem" />
          {:else if n.kind === 'unassigned'}
            <Folder class="folder-icon faded" aria-hidden="true" />
          {:else if expanded && hasChildren}
            <FolderOpen class="folder-icon" aria-hidden="true" />
          {:else}
            <Folder class="folder-icon" aria-hidden="true" />
          {/if}
        </span>
        <span class="label">{n.label}</span>
      </button>

      <span class="count" data-testid={`folder-count-${slug}`}
        >{n.documentCount}</span
      >
    </div>

    {#if expanded && hasChildren}
      <div class="children" role="group">
        {#each n.children as child (child.id ?? child.kind)}
          {@render row(child, rowDepth + 1)}
        {/each}
      </div>
    {/if}
  </div>
{/snippet}

{@render row(node, depth)}

<style>
  .folder-row {
    display: flex;
    flex-direction: column;
  }

  .row-line {
    display: flex;
    align-items: center;
    gap: 0.375rem;
    min-height: 2rem;
    margin: 0.03125rem 0.125rem;
    padding-block: 0.4375rem;
    padding-inline-end: 0.5rem;
    border-inline-start: 2px solid transparent;
    border-radius: 0.375rem;
    cursor: default;
  }

  .row-line:hover:not(.open) {
    background: var(--color-hover);
  }

  .row-line.open {
    border-inline-start-color: var(--color-accent);
    background: var(--color-active-bg);
  }

  .toggle,
  .toggle-spacer {
    flex-shrink: 0;
    width: 0.6875rem;
    height: 0.6875rem;
  }

  .toggle {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    min-height: 0;
    padding: 0;
    border: 0;
    background: transparent;
    color: var(--color-text-muted);
    cursor: pointer;
  }

  .toggle:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .toggle :global(.caret) {
    width: 0.6875rem;
    height: 0.6875rem;
    transition: transform 0.1s ease;
  }

  .toggle :global(.caret.expanded) {
    transform: rotate(90deg);
  }

  .select {
    display: flex;
    flex: 1;
    min-width: 0;
    min-height: 0;
    align-items: center;
    gap: 0.375rem;
    padding: 0.125rem 0;
    border: 0;
    background: transparent;
    color: var(--color-text-muted);
    font: inherit;
    font-size: 0.8125rem;
    text-align: start;
    cursor: pointer;
  }

  .row-line.special .select {
    gap: 0.5rem;
  }

  .select:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .row-line.open .label {
    color: var(--color-accent);
    font-weight: 600;
  }

  .row-line.open .row-icon {
    color: var(--color-accent);
  }

  .row-icon {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    width: 0.875rem;
    height: 0.875rem;
    color: var(--color-text-muted);
  }

  .row-icon :global(.folder-icon) {
    width: 0.875rem;
    height: 0.875rem;
  }

  .row-icon :global(.folder-icon.faded) {
    opacity: 0.6;
  }

  .label {
    overflow: hidden;
    white-space: nowrap;
    text-overflow: ellipsis;
  }

  .count {
    flex-shrink: 0;
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.65625rem;
    text-align: end;
  }

  .children {
    display: flex;
    flex-direction: column;
  }
</style>
