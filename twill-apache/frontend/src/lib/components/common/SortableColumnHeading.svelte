<script lang="ts">
  type SortDirection = 'ascending' | 'descending';

  let {
    label,
    active,
    direction,
    accessibleLabel,
    onActivate,
    class: className = ''
  }: {
    label: string;
    active: boolean;
    direction: SortDirection;
    accessibleLabel: string;
    onActivate: () => void;
    class?: string;
  } = $props();

  const indicatorDirection = $derived(active ? direction : 'ascending');
</script>

<button
  type="button"
  class="sortable-column-heading {className}"
  class:active
  aria-label={accessibleLabel}
  aria-pressed={active}
  onclick={onActivate}
>
  <span>{label}</span>
  <svg
    class:inactive={!active}
    width="8"
    height="8"
    viewBox="0 0 8 8"
    fill="currentColor"
    aria-hidden="true"
  >
    {#if indicatorDirection === 'ascending'}
      <path d="M4 1L7 6H1L4 1Z" />
    {:else}
      <path d="M4 7L1 2H7L4 7Z" />
    {/if}
  </svg>
</button>

<style>
  .sortable-column-heading {
    position: relative;
    display: flex;
    width: 100%;
    min-width: 0;
    align-items: center;
    gap: 0.25rem;
    padding: 0;
    border: 0;
    border-radius: 0.125rem;
    background: transparent;
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.65625rem;
    font-weight: 600;
    line-height: 1.5;
    text-align: start;
    text-transform: uppercase;
    letter-spacing: 0.06em;
    cursor: pointer;
    transition: color 0.1s ease;
  }

  .sortable-column-heading::before {
    position: absolute;
    inset: -0.375rem -0.25rem;
    content: '';
  }

  .sortable-column-heading:hover,
  .sortable-column-heading.active {
    color: var(--color-accent);
  }

  .sortable-column-heading:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  svg {
    flex-shrink: 0;
  }

  svg.inactive {
    opacity: 0.3;
  }

  @media (prefers-reduced-motion: reduce) {
    .sortable-column-heading {
      transition: none;
    }
  }
</style>
