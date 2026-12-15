<script lang="ts">
  /**
   * CheckEmailPanel — shared "check your email" body for the registration-verify and
   * password-reset flows (design-notes.md §3, research.md D10). Copy-agnostic: every
   * string is a resolved prop, never a message key, so the two call sites (register /
   * forgot-password check-email pages) supply their own catalog copy.
   *
   * Two shapes driven by `degraded`: the normal shape shows the address, an expiry note,
   * and a resend affordance whose outcome is reflected by `resendState`; the degraded
   * shape (flow-state absent — refresh, direct visit, cross-device open) drops resend
   * entirely and shows a "start again" link instead, so there is no dead end.
   *
   * `resendState === 'failed'` (tasks.md T066, Constitution II) and `resendErrorMessage`
   * together render an error banner in place of the "link resent" info banner — a failed
   * resend must never be reported as sent. The caller resolves the message text (via
   * `mapAuthError`/`mapAuthTransportError` + `resolveErrorMessage`); this component only
   * decides whether to show it.
   */
  import type { Pathname } from '$app/types';
  import type { Snippet } from 'svelte';
  import { EnvelopeSimple } from '$lib/components/icons';

  import FormBanner from './FormBanner.svelte';
  import FormHeading from './FormHeading.svelte';
  import GhostButton from './GhostButton.svelte';
  import InlineLink from './InlineLink.svelte';

  type ResendState = 'idle' | 'sending' | 'sent' | 'failed';

  type Props = {
    heading: string;
    body: string;
    expiryNote?: string;
    resendLabel?: string;
    resendState?: ResendState;
    resentMessage?: string;
    /** Resolved error text shown when `resendState === 'failed'` (tasks.md T066). */
    resendErrorMessage?: string;
    onResend?: () => void;
    resendControl?: Snippet;
    degraded?: boolean;
    startAgainHref?: Pathname;
    startAgainLabel?: string;
  };

  let {
    heading,
    body,
    expiryNote,
    resendLabel,
    resendState = 'idle',
    resentMessage,
    resendErrorMessage,
    onResend,
    resendControl,
    degraded = false,
    startAgainHref,
    startAgainLabel
  }: Props = $props();
</script>

<div class="icon-tile" aria-hidden="true">
  <EnvelopeSimple size={24} />
</div>

<FormHeading {heading} />

<p class="body">{body}</p>

{#if !degraded && resendState === 'sent' && resentMessage}
  <FormBanner variant="info" message={resentMessage} />
{/if}

{#if !degraded && resendState === 'failed' && resendErrorMessage}
  <FormBanner variant="error" message={resendErrorMessage} />
{/if}

{#if !degraded}
  {#if expiryNote}
    <div class="expiry-note">{expiryNote}</div>
  {/if}
  {#if resendControl}
    {@render resendControl()}
  {:else if resendLabel}
    <GhostButton
      label={resendLabel}
      disabled={resendState === 'sending'}
      onclick={onResend}
    />
  {/if}
{:else if startAgainHref && startAgainLabel}
  <p class="start-again">
    <InlineLink href={startAgainHref} label={startAgainLabel} />
  </p>
{/if}

<style>
  .icon-tile {
    display: inline-grid;
    place-items: center;
    width: 3.25rem;
    height: 3.25rem;
    margin-block-end: 1.25rem;
    border-radius: var(--radius-tile);
    background: var(--color-accent-soft);
    border: 1px solid var(--color-accent-line);
    color: var(--color-accent);
  }

  .body {
    margin: 0 0 1.25rem;
    font-size: 0.84375rem;
    line-height: 1.7;
    color: var(--color-text-faint);
  }

  .expiry-note {
    margin-block-end: 0.875rem;
    padding: 0.6875rem 0.875rem;
    background: var(--color-surface-alt);
    border: 1px solid var(--color-border-soft);
    border-radius: var(--radius-control);
    font-size: 0.8125rem;
    line-height: 1.6;
    color: var(--color-text-faint);
  }

  .start-again {
    margin: 0.5rem 0 0;
    font-size: 0.8125rem;
  }
</style>
