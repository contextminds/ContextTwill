<script lang="ts">
  // Segmented en/cs control. Local-only by default (mutates the
  // device-scoped `preferences` store directly via `setLanguage`); pass
  // `commit` to delegate the change to an account-synced pipeline instead
  // (see the `Props` doc below and contracts/007 preferences-sync.md §
  // Extended platform switches). `aria-pressed`/`class:active` always read
  // the live `preferences.language` store, never a local copy, so a
  // pipeline revert on save failure is reflected automatically.
  import { m } from '$lib/paraglide/messages';
  import {
    preferences,
    setLanguage
  } from '$lib/platform/preferences/index.svelte';
  import type { AppLanguage } from '$lib/platform/i18n/index.svelte';

  const languages: Array<{ value: AppLanguage; label: () => string }> = [
    { value: 'en', label: m.platform_language_english },
    { value: 'cs', label: m.platform_language_czech }
  ];

  interface Props {
    /**
     * Optional delegate for the account-synced change pipeline
     * (`changeLanguage` from `$lib/user-settings`, contracts/007
     * preferences-sync.md § Extended platform switches). When provided, a
     * click calls `commit(value)` instead of the local `setLanguage` — the
     * pipeline owns apply/persist/revert and the switch only reflects the
     * live `preferences.language` store. When omitted (default), behavior
     * is unchanged from before this prop existed: clicking calls
     * `setLanguage` directly (used by the signed-out `(auth)` layout, which
     * is device-scoped by design).
     */
    commit?: (value: AppLanguage) => Promise<{ ok: boolean }>;
  }

  const { commit }: Props = $props();
</script>

<div
  class="segmented-control"
  role="group"
  aria-label={m.platform_language_switch_label()}
>
  {#each languages as language (language.value)}
    <button
      type="button"
      class:active={preferences.language === language.value}
      aria-pressed={preferences.language === language.value}
      onclick={() => {
        if (commit) {
          commit(language.value);
        } else {
          setLanguage(language.value);
        }
      }}
    >
      {language.label()}
    </button>
  {/each}
</div>

<style>
  .segmented-control {
    display: inline-grid;
    grid-template-columns: repeat(2, minmax(4.75rem, 1fr));
    overflow: hidden;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-control);
    background: var(--color-bg);
  }

  button {
    border: 0;
    background: transparent;
    color: var(--color-text-muted);
    cursor: pointer;
    padding: 0.55rem 0.75rem;
    font-weight: 700;
  }

  button.active {
    background: var(--color-accent);
    color: var(--color-accent-contrast);
  }
</style>
