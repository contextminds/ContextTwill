<script lang="ts">
  import type { Snippet } from 'svelte';
  import type { HTMLButtonAttributes } from 'svelte/elements';

  type MenuButtonTone = 'neutral' | 'danger';

  type Props = Omit<HTMLButtonAttributes, 'children' | 'class'> & {
    tone?: MenuButtonTone;
    class?: string;
    element?: HTMLButtonElement;
    icon?: Snippet;
    children: Snippet;
  };

  let {
    tone = 'neutral',
    class: className = '',
    element = $bindable(),
    icon,
    children,
    type = 'button',
    role = 'menuitem',
    ...rest
  }: Props = $props();
</script>

<button
  bind:this={element}
  {type}
  {role}
  class="menu-button {className}"
  class:danger={tone === 'danger'}
  {...rest}
>
  {#if icon}
    <span class="menu-button-icon" aria-hidden="true">
      {@render icon()}
    </span>
  {/if}
  <span class="menu-button-label">{@render children()}</span>
</button>

<style>
  .menu-button {
    display: flex;
    align-items: center;
    gap: 0.5rem;
    width: 100%;
    padding: 0.4375rem 0.75rem;
    border: 0;
    border-radius: 0;
    background: transparent;
    color: var(--color-text-muted);
    font: inherit;
    font-size: 0.78125rem;
    line-height: 1.5;
    text-align: start;
    cursor: pointer;
    transition: background 100ms ease;
  }

  .menu-button:hover:not(:disabled) {
    background: var(--color-hover);
  }

  .menu-button:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .menu-button.danger {
    color: var(--color-danger);
  }

  .menu-button.danger:hover:not(:disabled) {
    background: var(--color-danger-soft);
  }

  .menu-button.danger:focus-visible {
    box-shadow: var(--focus-ring-danger);
  }

  .menu-button:disabled {
    opacity: 0.55;
    cursor: not-allowed;
  }

  .menu-button-icon {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    width: 0.8125rem;
    height: 0.8125rem;
  }

  .menu-button-icon :global(svg) {
    width: 100%;
    height: 100%;
  }

  .menu-button-label {
    min-width: 0;
  }

  @media (prefers-reduced-motion: reduce) {
    .menu-button {
      transition: none;
    }
  }
</style>
