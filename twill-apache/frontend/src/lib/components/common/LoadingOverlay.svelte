<script lang="ts">
  import type { Snippet } from 'svelte';
  import { CircleNotch } from '$lib/components/icons';

  let {
    active = false,
    label,
    testId,
    children
  }: {
    active?: boolean;
    label: string;
    testId?: string;
    children: Snippet;
  } = $props();
</script>

<div
  class="loading-overlay-host"
  class:active
  aria-busy={active}
  data-testid={testId}
>
  <div class="loading-overlay-content" inert={active}>{@render children()}</div>

  {#if active}
    <div class="loading-overlay-surface" role="status" aria-label={label}>
      <span class="loading-overlay-spinner" aria-hidden="true">
        <CircleNotch size="2rem" />
      </span>
      <span>{label}</span>
    </div>
  {/if}
</div>

<style>
  .loading-overlay-host {
    position: relative;
    display: flex;
    flex: 1;
    min-width: 0;
    min-height: 0;
  }

  .loading-overlay-content {
    display: flex;
    flex: 1;
    min-width: 0;
    min-height: 0;
  }

  .loading-overlay-host.active .loading-overlay-content {
    filter: grayscale(0.35);
  }

  .loading-overlay-surface {
    position: absolute;
    z-index: 20;
    inset: 0;
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 0.625rem;
    background: color-mix(in srgb, var(--color-surface) 72%, transparent);
    color: var(--color-text-muted);
    font-size: 0.8125rem;
    font-weight: 500;
    text-align: center;
    cursor: wait;
  }

  .loading-overlay-spinner {
    display: flex;
    color: var(--color-accent);
    animation: loading-overlay-spin 800ms linear infinite;
  }

  @keyframes loading-overlay-spin {
    to {
      transform: rotate(360deg);
    }
  }

  @media (prefers-reduced-motion: reduce) {
    .loading-overlay-spinner {
      animation-duration: 1600ms;
    }
  }
</style>
