<script lang="ts" generics="TValue extends string">
  import type { Snippet } from 'svelte';

  import FormBanner from '$lib/components/auth/FormBanner.svelte';
  import { m } from '$lib/paraglide/messages';

  /**
   * PreferenceSection — generic h2-level wrapper for a single
   * account-synced preference control (the Appearance / Language rows on
   * the personal-settings page; T022; contracts/settings-page.md § Page
   * composition "Appearance"/"Language" rows, § Accessibility;
   * contracts/preferences-sync.md § Failure UX FR-012).
   *
   * Renders `title()` as an `h2` heading and `hint()` as hint text, then the
   * caller-supplied `children` snippet (the actual switch, e.g.
   * `ThemeSwitch`/`LanguageSwitch`), handing it a `wrappedCommit` that
   * delegates to the `commit` prop (`changeAppearance`/`changeLanguage`)
   * and additionally tracks failure state: a `{ok:false}` result shows a
   * dismissible `role="alert"` save-failure notice under the control;
   * `{ok:true}` (or dismissing the notice) hides it again. Generic over the
   * committed value's string-literal type (`TValue`) so this single
   * component type-safely serves both the `AppearanceMode` and
   * `AppLanguage` pipelines without widening either to a bare `string` at
   * the call site.
   *
   * The wrapping element is a plain, non-landmark `<div>` — only
   * `aria-labelledby`-associated with its own `h2` for structural clarity;
   * it deliberately does not become a nested ARIA region, since the whole
   * page body is already a single labelled region (contracts/settings-page.md
   * § Accessibility "no per-section nested regions").
   */

  let {
    title,
    hint,
    commit,
    children
  }: {
    title: () => string;
    hint: () => string;
    commit: (value: TValue) => Promise<{ ok: boolean }>;
    children: Snippet<[(value: TValue) => Promise<{ ok: boolean }>]>;
  } = $props();

  let noticeVisible = $state(false);

  const headingId = $props.id();

  async function wrappedCommit(value: TValue) {
    const result = await commit(value);
    noticeVisible = !result.ok;
    return result;
  }
</script>

<div class="preference-section" aria-labelledby={headingId}>
  <h2 id={headingId}>{title()}</h2>
  <p class="hint">{hint()}</p>

  {@render children(wrappedCommit)}

  {#if noticeVisible}
    <FormBanner
      variant="error"
      dismissible
      message={m.settings_save_failed_notice()}
      onDismiss={() => (noticeVisible = false)}
    />
  {/if}
</div>

<style>
  .preference-section {
    display: flex;
    flex-direction: column;
    gap: 0.75rem;
  }

  h2 {
    margin: 0;
    color: var(--color-text);
    font-size: 0.8125rem;
    font-weight: 600;
  }

  .hint {
    margin: 0;
    color: var(--color-text-faint);
    font-size: 0.8125rem;
    line-height: 1.5;
  }
</style>
