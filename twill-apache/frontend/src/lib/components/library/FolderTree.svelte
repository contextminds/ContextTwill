<script lang="ts">
  /**
   * FolderTree — renders the document library's folder-tree pane content (feature
   * 009-document-library-folders, T020/T051; contracts/library-page.md "Folder tree",
   * design-notes.md "Folder tree"). Purely presentational: renders `nodes` (the page store's
   * `tree` derived — the pinned "All" node, then "Unassigned", then the real folder forest, in
   * that DOM order) via `FolderTreeRow`, one row (recursively) per node. Does not derive or
   * cache the tree itself, and does not own any expand/collapse state — that is internal to
   * each `FolderTreeRow`, keyed by row identity, defaulting to collapsed.
   *
   * Mounted twice by `DocumentLibrary.svelte`: once in the desktop tree pane, once inside the
   * <=900px tree drawer overlay — identical props both times, the shell owns which one is
   * visible.
   *
   * New-folder affordance (owner/admin only): optional `canManage`/`onNewFolder` props. When
   * `canManage` is true, the primary `folder-tree-new-button` sits next to the "Folders"
   * header label. The document-library shell owns the shared create-folder dialog and receives the
   * invoking button so focus can return to the correct desktop or drawer affordance.
   *
   * Props:
   * - `nodes`: the tree to render, already in DOM order (special views first).
   * - `selection`: the currently open folder selection — passed through to `FolderTreeRow` so
   *   the matching row gets the accent "open" styling and `aria-current`.
   * - `onSelect`: called with the resulting `LibraryOpenFolderSelection` when a row's select
   *   button is clicked.
   * - `canManage` (optional, default `false`): owner/admin gating for the New-folder affordance,
   *   computed by the caller — this component performs no gating logic of its own.
   * - `onNewFolder` (optional): opens the shell-owned dialog and receives this instance's button.
   */
  import { m } from '$lib/paraglide/messages';
  import type { FolderNode, LibraryOpenFolderSelection } from '$lib/library';
  import ActionButton from '$lib/components/common/ActionButton.svelte';
  import { Plus } from '$lib/components/icons';
  import FolderTreeRow from './FolderTreeRow.svelte';

  let {
    nodes,
    selection,
    onSelect,
    canManage = false,
    onNewFolder
  }: {
    nodes: FolderNode[];
    selection: LibraryOpenFolderSelection;
    onSelect: (selection: LibraryOpenFolderSelection) => void;
    canManage?: boolean;
    onNewFolder?: (trigger: HTMLButtonElement) => void;
  } = $props();
</script>

<div class="folder-tree">
  <div class="tree-header">
    <span class="tree-header-label">{m.library_tree_region_label()}</span>
    {#if canManage}
      <ActionButton
        tone="friendly"
        appearance="solid"
        data-testid="folder-tree-new-button"
        aria-haspopup="dialog"
        onclick={(event) => onNewFolder?.(event.currentTarget)}
      >
        <Plus size="0.75rem" aria-hidden="true" />
        {m.library_folder_new()}
      </ActionButton>
    {/if}
  </div>

  <div class="tree-rows">
    {#each nodes as node, index (node.id ?? node.kind)}
      {#if index === 2}
        <div class="tree-divider" role="none"></div>
      {/if}
      <FolderTreeRow {node} depth={0} {selection} {onSelect} />
    {/each}
  </div>
</div>

<style>
  .folder-tree {
    display: flex;
    height: 100%;
    min-height: 0;
    flex-direction: column;
    overflow: hidden;
  }

  .tree-header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    flex-shrink: 0;
    gap: 0.5rem;
    padding: 0.75rem 0.625rem 0.5rem;
  }

  .tree-header-label {
    color: var(--color-text-muted);
    font-family: var(--font-mono);
    font-size: 0.65625rem;
    font-weight: 600;
    text-transform: uppercase;
    letter-spacing: 0.1em;
  }

  .tree-rows {
    display: flex;
    flex: 1;
    min-height: 0;
    flex-direction: column;
    padding: 0 0.375rem 0.75rem;
    overflow-y: auto;
  }

  .tree-divider {
    height: 1px;
    margin: 0.25rem 0.25rem 0.5rem;
    background: var(--color-border-soft);
  }
</style>
