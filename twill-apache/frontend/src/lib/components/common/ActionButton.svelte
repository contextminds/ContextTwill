<script lang="ts">
  import type { Snippet } from 'svelte';
  import type { HTMLButtonAttributes } from 'svelte/elements';

  type ActionButtonTone = 'friendly' | 'neutral' | 'danger';
  type ActionButtonAppearance = 'outline' | 'solid';

  type Props = Omit<HTMLButtonAttributes, 'children' | 'class'> & {
    tone?: ActionButtonTone;
    appearance?: ActionButtonAppearance;
    class?: string;
    element?: HTMLButtonElement;
    children: Snippet;
  };

  let {
    tone = 'neutral',
    appearance = 'outline',
    class: className = '',
    element = $bindable(),
    type = 'button',
    children,
    ...rest
  }: Props = $props();
</script>

<button
  bind:this={element}
  {type}
  class="action-button {className}"
  class:friendly={tone === 'friendly'}
  class:neutral={tone === 'neutral'}
  class:danger={tone === 'danger'}
  class:outline={appearance === 'outline'}
  class:solid={appearance === 'solid'}
  {...rest}
>
  {@render children()}
</button>

<style>
  .action-button {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    gap: 0.3125rem;
    padding: 0.3125rem 0.625rem;
    border: 1px solid transparent;
    border-radius: 0.375rem;
    font: inherit;
    font-size: 0.75rem;
    font-weight: 500;
    cursor: pointer;
    transition:
      background-color 0.15s ease,
      border-color 0.15s ease,
      color 0.15s ease,
      opacity 0.15s ease;
  }

  .outline {
    border-color: var(--color-border);
    background: var(--color-surface);
    color: var(--color-text-muted);
  }

  .solid {
    font-weight: 600;
  }

  .solid.friendly {
    background: var(--color-accent);
    color: var(--color-accent-contrast);
  }

  .solid.neutral {
    background: var(--color-surface-alt);
    color: var(--color-text);
  }

  .solid.danger {
    background: var(--color-danger);
    color: var(--color-accent-contrast);
  }

  .outline.friendly:not(:disabled):hover {
    border-color: var(--color-accent);
    color: var(--color-accent);
  }

  .outline.neutral:not(:disabled):hover {
    border-color: var(--color-text-faint);
    color: var(--color-text);
  }

  .outline.danger:not(:disabled):hover {
    border-color: var(--color-danger);
    background: var(--color-danger-soft);
    color: var(--color-danger);
  }

  .solid:not(:disabled):hover {
    opacity: 0.88;
  }

  .action-button:focus-visible {
    outline: none;
  }

  .friendly:focus-visible,
  .neutral:focus-visible {
    box-shadow: var(--focus-ring-accent);
  }

  .danger:focus-visible {
    box-shadow: var(--focus-ring-danger);
  }

  .action-button:disabled {
    opacity: 0.55;
    cursor: not-allowed;
  }

  @media (prefers-reduced-motion: reduce) {
    .action-button {
      transition: none;
    }
  }
</style>
