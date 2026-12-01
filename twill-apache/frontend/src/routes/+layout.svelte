<script lang="ts">
  import '../app.css';
  import { m } from '$lib/paraglide/messages';
  import { authFetch } from '$lib/auth';
  import OfflineBanner from '$lib/components/platform/OfflineBanner.svelte';
  import { initSession } from '$lib/auth/session/session.svelte';
  import {
    connectivity,
    initConnectivity
  } from '$lib/platform/offline/index.svelte';
  import { initPreferences } from '$lib/platform/preferences/index.svelte';
  import {
    initUpdateOnNavigation,
    updateDeliveryMode
  } from '$lib/platform/update/index.svelte';

  let { children } = $props();

  initPreferences();
  initConnectivity();
  initUpdateOnNavigation();
  initSession();

  if (typeof window !== 'undefined') {
    // Test-support only: no 002 screen yet makes an authenticated call after sign-in
    // (D4 — protected loads trust the stored token optimistically), so
    // e2e/auth-session-expiry.e2e.ts drives the FR-020 contract through this hook.
    (
      window as unknown as { __twillAuthFetch?: typeof authFetch }
    ).__twillAuthFetch = authFetch;
  }
</script>

<a class="skip-link" href="#content">{m.platform_skip_to_content()}</a>

<div data-update-delivery={updateDeliveryMode}>
  <OfflineBanner online={connectivity.online} />

  {@render children()}
</div>

<style>
  .skip-link {
    position: absolute;
    inset-block-start: 0.75rem;
    inset-inline-start: 0.75rem;
    z-index: 10;
    transform: translateY(-150%);
    border-radius: var(--radius-control);
    background: var(--color-accent);
    color: var(--color-accent-contrast);
    padding: 0.7rem 1rem;
    font-weight: 700;
    text-decoration: none;
  }

  .skip-link:focus {
    transform: translateY(0);
  }
</style>
