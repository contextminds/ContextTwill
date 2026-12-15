<script lang="ts">
  type Props = {
    label: string;
    type?: 'button' | 'submit' | 'reset';
    disabled?: boolean;
    onclick?: () => void;
    [key: string]: unknown;
  };

  let {
    label,
    type = 'button',
    disabled = false,
    onclick,
    ...rest
  }: Props = $props();
</script>

<button {type} class="ghost-button" {disabled} {onclick} {...rest}>
  {label}
</button>

<style>
  .ghost-button {
    width: 100%;
    margin-block-start: 0.5rem;
    padding: 0.625rem 1rem;
    background: transparent;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-control);
    color: var(--color-text-muted);
    font-size: 0.8125rem;
    font-weight: 500;
    cursor: pointer;
  }

  .ghost-button:not(:disabled):hover {
    background: var(--color-hover);
    border-color: var(--color-text-faint);
  }

  .ghost-button:disabled {
    color: var(--color-text-faint);
    cursor: not-allowed;
  }
</style>
