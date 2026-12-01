<script lang="ts">
  import type { Component, Snippet } from 'svelte';

  type Props = {
    /** Page title content — supplied by the active page. */
    title?: Snippet;
    /** Page icon — supplied from the shared shell menu registry. */
    icon?: Component;
    /**
     * Right-side tool cluster. Intentionally left empty by feature 003
     * (design conflict C6) — features 005/011 fill it.
     */
    actions?: Snippet;
  };

  let { title, icon: PageIcon, actions }: Props = $props();
</script>

<header class="top-bar">
  {#if PageIcon}
    <span class="page-icon" aria-hidden="true"
      ><PageIcon size="1.0625rem" /></span
    >
  {/if}

  {#if title}
    <h1 class="page-title">{@render title()}</h1>
  {/if}

  {#if actions}
    <div class="actions">{@render actions()}</div>
  {/if}
</header>

<style>
  .top-bar {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    gap: 0.6em;
    height: 3.5rem;
    padding: 0 1.125rem;
    border-block-end: 1px solid var(--color-border);
  }

  .page-title {
    flex: 1;
    min-width: 0;
    margin: 0;
    overflow: hidden;
    font-size: 0.9375rem;
    font-weight: 600;
    line-height: 1.2;
    color: var(--color-text);
    white-space: nowrap;
    text-overflow: ellipsis;
  }

  .page-icon {
    display: inline-flex;
    flex: none;
    align-items: center;
    justify-content: center;
    color: var(--color-text-muted);
  }

  .actions {
    display: flex;
    align-items: center;
    gap: 0.5rem;
    margin-inline-start: auto;
  }
</style>
