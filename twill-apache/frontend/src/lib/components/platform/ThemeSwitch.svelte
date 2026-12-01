<script lang="ts">
  // Segmented light/dark control. Local-only by default (mutates the
  // device-scoped `preferences` store directly via `setTheme`); pass
  // `commit` to delegate the change to an account-synced pipeline instead
  // (see the `Props` doc below and contracts/007 preferences-sync.md §
  // Extended platform switches). `aria-pressed`/`class:active` always read
  // the live `preferences.theme` store, never a local copy, so a pipeline
  // revert on save failure is reflected automatically.
  import { m } from '$lib/paraglide/messages';
  import {
    preferences,
    setTheme,
    type AppearanceMode
  } from '$lib/platform/preferences/index.svelte';

  const modes: Array<{ value: AppearanceMode; label: () => string }> = [
    { value: 'light', label: m.platform_theme_light },
    { value: 'dark', label: m.platform_theme_dark }
  ];

  interface Props {
    /**
     * Optional delegate for the account-synced change pipeline
     * (`changeAppearance` from `$lib/user-settings`, contracts/007
     * preferences-sync.md § Extended platform switches). When provided, a
     * click calls `commit(value)` instead of the local `setTheme` — the
     * pipeline owns apply/persist/revert and the switch only reflects the
     * live `preferences.theme` store. When omitted (default), behavior is
     * unchanged from before this prop existed: clicking calls `setTheme`
     * directly (used by the signed-out `(auth)` layout, which is
     * device-scoped by design).
     */
    commit?: (value: AppearanceMode) => Promise<{ ok: boolean }>;
  }

  const { commit }: Props = $props();
</script>

<div
  class="segmented-control"
  role="group"
  aria-label={m.platform_theme_switch_label()}
>
  {#each modes as mode (mode.value)}
    <button
      type="button"
      class:active={preferences.theme === mode.value}
      aria-pressed={preferences.theme === mode.value}
      onclick={() => {
        if (commit) {
          commit(mode.value);
        } else {
          setTheme(mode.value);
        }
      }}
    >
      {mode.label()}
    </button>
  {/each}
</div>

<style>
  .segmented-control {
    display: inline-grid;
    grid-template-columns: repeat(2, minmax(4.5rem, 1fr));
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
