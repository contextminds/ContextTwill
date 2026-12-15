<script lang="ts">
  /**
   * FormBanner — shared auth-kit status/alert banner.
   *
   * Variants:
   * - `error` (default): `role="alert"`, danger-family styling.
   * - `warning`: `role="status"`, warning-family styling.
   * - `info` / `session-expired`: `role="status"`, accent-family styling.
   * - `success`: `role="status"`, accent-family styling (reuses the same
   *   `--color-accent`/`-soft`/`-line` trio as `info` — no dedicated success
   *   token; see design/tokens.md § Notes for 007-user-settings).
   *
   * Optional dismiss affordance (`dismissible` + `onDismiss`): renders an
   * icon button labelled via `settings_dismiss_notice`; clicking it removes
   * the banner from the DOM/accessible tree and invokes `onDismiss`. Omitted
   * entirely when `dismissible` is not set, so existing callers (error/info/
   * session-expired banners with no new props) are unaffected.
   */
  import { Info, Warning, X } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';

  type Variant = 'error' | 'warning' | 'info' | 'session-expired' | 'success';

  let {
    variant = 'error',
    message,
    dismissible = false,
    onDismiss
  }: {
    variant?: Variant;
    message: string;
    dismissible?: boolean;
    onDismiss?: () => void;
  } = $props();

  const isError = $derived(variant === 'error');
  const isWarning = $derived(variant === 'warning');
  const isSuccess = $derived(variant === 'success');

  let visible = $state(true);

  function dismiss() {
    visible = false;
    onDismiss?.();
  }
</script>

{#if visible}
  <div
    class="banner"
    class:error={isError}
    class:warning={isWarning}
    class:success={isSuccess}
    class:info={variant === 'info' || variant === 'session-expired'}
    role={isError ? 'alert' : 'status'}
  >
    {#if isError || isWarning}
      <Warning size={15} />
    {:else}
      <Info size={15} />
    {/if}
    <p>{message}</p>
    {#if dismissible}
      <button
        type="button"
        class="dismiss"
        aria-label={m.settings_dismiss_notice()}
        onclick={dismiss}
      >
        <X size={14} aria-hidden="true" />
      </button>
    {/if}
  </div>
{/if}

<style>
  .banner {
    display: flex;
    align-items: flex-start;
    gap: 0.5625rem;
    margin-block-end: 1.25rem;
    padding: 0.625rem 0.75rem;
    border: 1px solid transparent;
    border-inline-start-width: 3px;
    border-radius: var(--radius-control);
    font-size: 0.8125rem;
    line-height: 1.5;
  }

  .banner p {
    flex: 1;
    margin: 0;
  }

  .banner :global(svg) {
    flex: none;
    margin-block-start: 0.125rem;
  }

  .banner.error {
    background: var(--color-danger-soft);
    border-color: var(--color-danger-line);
    border-inline-start-color: var(--color-danger);
    color: var(--color-danger);
  }

  .banner.info,
  .banner.success {
    background: var(--color-accent-soft);
    border-color: var(--color-accent-line);
    border-inline-start-color: var(--color-accent);
    color: var(--color-accent);
  }

  .banner.warning {
    background: var(--color-warning-soft);
    border-color: var(--color-warning-line);
    border-inline-start-color: var(--color-warning);
    color: var(--color-warning);
  }

  .dismiss {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    flex: none;
    min-height: 0;
    padding: 0;
    border: 0;
    background: transparent;
    color: inherit;
    cursor: pointer;
  }
</style>
