<script lang="ts">
  interface CumulativeToggleOption {
    value: string;
    label: string;
    testId?: string;
  }

  let {
    options,
    value,
    onChange,
    ariaLabel,
    disabled = false
  }: {
    options: CumulativeToggleOption[];
    value: string[];
    onChange: (value: string[]) => void;
    ariaLabel: string;
    disabled?: boolean;
  } = $props();

  function toggle(index: number): void {
    const option = options[index];
    if (!option) return;

    const next = value.includes(option.value)
      ? options.slice(0, index).map(({ value: optionValue }) => optionValue)
      : options
          .slice(0, index + 1)
          .map(({ value: optionValue }) => optionValue);

    onChange(next);
  }
</script>

<div class="cumulative-toggle-group" role="group" aria-label={ariaLabel}>
  {#each options as option, index (option.value)}
    <button
      type="button"
      data-testid={option.testId}
      aria-pressed={value.includes(option.value)}
      class:pressed={value.includes(option.value)}
      {disabled}
      onclick={() => toggle(index)}
    >
      {option.label}
    </button>
  {/each}
</div>

<style>
  .cumulative-toggle-group {
    display: flex;
    overflow: hidden;
    border: 1px solid var(--color-border);
    border-radius: 0.3125rem;
    flex-grow: 1;
  }

  button {
    flex: 1;
    min-height: 0;
    padding: 0.3125rem 0;
    border: 0;
    border-inline-start: 1px solid var(--color-border);
    background: var(--color-surface);
    color: var(--color-text-muted);
    font: inherit;
    font-size: 0.71875rem;
    font-weight: 400;
    cursor: pointer;
    transition:
      background-color 0.1s ease,
      color 0.1s ease;
  }

  button:first-child {
    border-inline-start: 0;
  }

  button.pressed {
    background: var(--color-accent);
    color: var(--color-accent-contrast);
    font-weight: 600;
  }

  button:not(:disabled):not(.pressed):hover {
    background: var(--color-hover);
  }

  button:focus-visible {
    position: relative;
    z-index: 1;
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  button:disabled {
    opacity: 0.55;
    cursor: not-allowed;
  }

  @media (prefers-reduced-motion: reduce) {
    button {
      transition: none;
    }
  }
</style>
