<script lang="ts">
  import LanguageSwitch from '$lib/components/platform/LanguageSwitch.svelte';
  import ThemeSwitch from '$lib/components/platform/ThemeSwitch.svelte';
  import AccountSection from '$lib/components/settings/AccountSection.svelte';
  import DisplayNameSection from '$lib/components/settings/DisplayNameSection.svelte';
  import PasswordSection from '$lib/components/settings/PasswordSection.svelte';
  import PreferenceSection from '$lib/components/settings/PreferenceSection.svelte';
  import { m } from '$lib/paraglide/messages';
  import { changeAppearance, changeLanguage } from '$lib/user-settings';

  import type { PageData } from './$types';

  /**
   * Personal settings page (T008 scaffold; contracts/settings-page.md §
   * Route / § Page composition; design/design-notes.md § Page structure).
   *
   * The shell TopBar (`w/[workspaceId]/+layout.svelte`) already renders the
   * page's sole `<h1>` from the title key this route's `+page.ts` returns —
   * this body must not duplicate it. The whole body is a SINGLE labelled
   * landmark (accessible name = the page title) starting with the subtitle
   * line, followed by an independently-saving section stack: Account
   * (T011), Display name (T035), Appearance, Language, and Password
   * (T030, mounted last), each separated by a soft divider with generous
   * vertical padding — there is no page-level save/cancel. Sections are
   * laid out in one ~600px max-width column (a page-local literal per
   * design/tokens.md, not a token).
   *
   * `data` is typed as `Pick<PageData, 'title'>` — narrower than the full
   * `./$types` `PageData` (which merges the ancestor workspace layout's
   * `user`/`workspaces`/`current`) — because this page reads shell state
   * directly off the `$lib/shell` store (same convention as
   * AccountSection/UserIdentity), not off `data`; shell state is not
   * needed for the scaffold itself. `data.title` still drives the
   * region's accessible name (indexed into the `m` namespace) rather than
   * a second hardcoded message call, keeping the title key defined once
   * (`+page.ts`) as the single source of truth. This narrower shape also
   * matches how the component test renders this page standalone (`data:
   * { title: ... }` only, shell context seeded separately via
   * `activateWorkspace`).
   */
  let { data }: { data: Pick<PageData, 'title'> } = $props();

  const regionLabel = $derived(m[data.title]());
</script>

<!-- `<section>` with an accessible name already carries the implicit ARIA
     "region" role (contracts/settings-page.md § Accessibility "single
     labelled region") — an explicit `role="region"` here would be redundant
     per the a11y linter (svelte/a11y_no_redundant_roles). -->
<section class="personal-settings" aria-label={regionLabel}>
  <div class="column">
    <p class="subtitle">{m.settings_subtitle()}</p>

    <div class="sections">
      <AccountSection />
      <DisplayNameSection />
      <PreferenceSection
        title={m.settings_section_appearance}
        hint={m.settings_appearance_hint}
        commit={changeAppearance}
      >
        {#snippet children(commit)}
          <ThemeSwitch {commit} />
        {/snippet}
      </PreferenceSection>
      <PreferenceSection
        title={m.settings_section_language}
        hint={m.settings_language_hint}
        commit={changeLanguage}
      >
        {#snippet children(commit)}
          <LanguageSwitch {commit} />
        {/snippet}
      </PreferenceSection>
      <PasswordSection />
    </div>
  </div>
</section>

<style>
  .personal-settings {
    padding: var(--space-page);
  }

  .column {
    max-width: 37.5rem;
  }

  .subtitle {
    margin: 0 0 0.5rem;
    color: var(--color-text-faint);
    font-size: 0.875rem;
  }

  .sections {
    display: flex;
    flex-direction: column;
  }

  /* Layout rhythm owned by the page, not each section component
     (design-notes.md § Page structure "Layout rhythm"): every mounted
     section gets the same generous vertical padding, and a soft divider
     appears between consecutive sections only. :global() is required here
     because the section components mount as separate Svelte component
     instances (same cross-component styling pattern as
     MobileNavDrawer.svelte's `.drawer-body :global(.nav-item)`). */
  .sections > :global(*) {
    padding-block: 1.75rem;
  }

  .sections > :global(* + *) {
    border-top: 1px solid var(--color-border-soft);
  }
</style>
