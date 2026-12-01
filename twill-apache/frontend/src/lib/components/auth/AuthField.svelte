<script lang="ts">
  import type { Snippet } from 'svelte';

  import { m } from '$lib/paraglide/messages';

  type Props = {
    label: string;
    value?: string;
    type?: string;
    optional?: boolean;
    hint?: string;
    error?: string;
    invalid?: boolean;
    suffix?: Snippet;
    id?: string;
    [key: string]: unknown;
  };

  let {
    label,
    value = $bindable(''),
    type = 'text',
    optional = false,
    hint,
    error,
    invalid = false,
    suffix,
    id,
    ...rest
  }: Props = $props();

  const autoId = $props.id();
  const fieldId = $derived(id ?? autoId);
  const hintId = $derived(`${fieldId}-hint`);
  const hasHintOrError = $derived(Boolean(error || hint));
  const isInvalid = $derived(Boolean(error) || invalid);
</script>

<div class="field" class:has-error={isInvalid}>
  <div class="label-row">
    <label for={fieldId}>{label}</label>
    {#if optional}
      <span class="optional-chip">{m.auth_common_optional()}</span>
    {/if}
  </div>

  <div class="input-wrap" class:has-suffix={Boolean(suffix)}>
    <input
      id={fieldId}
      {type}
      bind:value
      aria-describedby={hasHintOrError ? hintId : undefined}
      aria-invalid={isInvalid ? 'true' : undefined}
      {...rest}
    />
    {#if suffix}
      <span class="suffix">{@render suffix()}</span>
    {/if}
  </div>

  {#if error}
    <p class="hint" id={hintId}>{error}</p>
  {:else if hint}
    <p class="hint" id={hintId}>{hint}</p>
  {/if}
</div>

<style>
  .field {
    margin-block-end: 1rem;
  }

  .label-row {
    display: flex;
    align-items: baseline;
    justify-content: space-between;
    margin-block-end: 0.375rem;
  }

  label {
    font-size: 0.78125rem;
    font-weight: 500;
    color: var(--color-text-muted);
  }

  .optional-chip {
    font-family: var(--font-mono);
    font-size: 0.6875rem;
    color: var(--color-text-faint);
  }

  .input-wrap {
    position: relative;
  }

  input {
    width: 100%;
    padding: 0.625rem 0.8125rem;
    font-size: 0.84375rem;
    background: var(--color-surface);
    color: var(--color-text);
    border: 1px solid var(--color-border);
    border-radius: var(--radius-control);
  }

  .input-wrap.has-suffix input {
    padding-inline-end: 2.5rem;
  }

  input:focus-visible {
    outline: none;
    border-color: var(--color-accent);
    box-shadow: var(--focus-ring-accent);
  }

  .has-error input {
    border-color: var(--color-danger);
  }

  .has-error input:focus-visible {
    border-color: var(--color-danger);
    box-shadow: var(--focus-ring-danger);
  }

  .suffix {
    position: absolute;
    inset-block-start: 50%;
    inset-inline-end: 0.5rem;
    transform: translateY(-50%);
    display: inline-flex;
  }

  .hint {
    margin: 0.3125rem 0 0;
    font-size: 0.75rem;
    color: var(--color-text-faint);
  }

  .has-error .hint {
    color: var(--color-danger);
  }
</style>
