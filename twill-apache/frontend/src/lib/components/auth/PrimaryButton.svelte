<script lang="ts">
  /**
   * Primary call-to-action button shared by the (auth) flows and the
   * personal-settings sections (007).
   *
   * `fullWidth` defaults to `true` so every existing (auth) caller (sign-in,
   * register, forgot-password, reset-password) that omits the prop keeps
   * rendering the full-width button the auth screens require. Settings
   * sections (DisplayNameSection, PasswordSection) pass `fullWidth={false}`
   * so the button instead sizes to its content and stays left-aligned, per
   * design-notes.md § Page structure ("buttons size-to-content, not
   * full-width").
   */
  type Props = {
    label: string;
    loadingLabel?: string;
    loading?: boolean;
    disabled?: boolean;
    type?: 'submit' | 'button';
    fullWidth?: boolean;
    onclick?: () => void;
    [key: string]: unknown;
  };

  let {
    label,
    loadingLabel,
    loading = false,
    disabled = false,
    type = 'submit',
    fullWidth = true,
    onclick,
    ...rest
  }: Props = $props();
</script>

<button
  {type}
  class="primary-button"
  class:full-width={fullWidth}
  disabled={disabled || loading}
  {onclick}
  {...rest}
>
  {loading && loadingLabel ? loadingLabel : label}
</button>

<style>
  .primary-button {
    width: auto;
    width: fit-content;
    margin-block-start: 0.25rem;
    padding: 0.6875rem 1rem;
    border: 0;
    border-radius: var(--radius-control);
    background: var(--color-accent);
    color: var(--color-accent-contrast);
    font-size: 0.84375rem;
    font-weight: 600;
    letter-spacing: 0.01em;
    cursor: pointer;
  }

  .primary-button.full-width {
    width: 100%;
  }

  .primary-button:disabled {
    background: var(--color-border);
    color: var(--color-text-faint);
    cursor: not-allowed;
  }

  .primary-button:not(:disabled):hover {
    opacity: 0.88;
  }
</style>
