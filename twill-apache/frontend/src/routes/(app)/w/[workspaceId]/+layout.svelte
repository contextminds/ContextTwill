<script lang="ts">
  import { page } from '$app/state';

  import { ConfigErrorScreen } from '$lib/components/config';
  import { StalenessNotice } from '$lib/components/platform';
  import AppShell from '$lib/components/shell/AppShell.svelte';
  import MobileNavDrawer from '$lib/components/shell/MobileNavDrawer.svelte';
  import ShellSidebar from '$lib/components/shell/ShellSidebar.svelte';
  import TopBar from '$lib/components/shell/TopBar.svelte';
  import { config } from '$lib/config';
  import { workspaceDeletion } from '$lib/admin';
  import LoadingOverlay from '$lib/components/common/LoadingOverlay.svelte';
  import { m } from '$lib/paraglide/messages';
  import { shell, SHELL_MENU } from '$lib/shell';

  let { data, children } = $props();

  /**
   * Frame for every `w/[workspaceId]` route (T031, contracts/shell-routes.md
   * + design-notes.md §1/§3/§4): mounts the persistent chrome (ShellSidebar
   * desktop / MobileNavDrawer ≤900px, TopBar) around the active page.
   *
   * The workspace-switcher and identity slots on ShellSidebar/MobileNavDrawer
   * are intentionally left unfilled here — US2 (T038/T040) mounts
   * WorkspaceSwitcher and UserIdentity into them; passing nothing does not
   * break the layout (both are optional Snippet props).
   *
   * Config gating (004-domain-ui-configuration T018/T028, contracts/config-context.md
   * "Error rendering"): once past the shell's own `resolving` gate, the content
   * area is wrapped in an element exposing `data-config-status` (the config
   * store's status) and, only while `active`, `data-config-model-version` — the
   * e2e observability surface tasks.md's "Read before executing" documents
   * (concept-level rendering lands with feature 005). Workspace children render
   * ONLY under `active`; an `active` snapshot with `provenance === 'cache'`
   * additionally shows the platform `StalenessNotice` (FR-002a). The other two
   * terminal states render the operator-facing `ConfigErrorScreen` instead:
   * `invalid` with its `findings` (FR-013), `unavailable` with none. The
   * transient `idle`/`loading` states (only reachable briefly before the first
   * activation settles, once past the shell's own `resolving` gate) render
   * nothing. The chrome above (sidebar/topbar/switcher) stays mounted in every
   * state: fail-fast affects only the broken workspace's content, never the
   * whole app — the switcher stays usable to leave it.
   */

  /** Reactive local alias for the config-store singleton's current snapshot
   *  (`$lib/config`) — a plain `$derived` binding so TypeScript narrows
   *  `configState.status === 'active'` reliably wherever it's read below
   *  (mirrors `pageTitle`'s derivation style in this same file). */
  const configState = $derived(config.state);

  // `data.current.workspace.id` (this layout's own typed load data) rather
  // than `page.params.workspaceId`: the generic `$app/state` `page.params` is
  // typed loosely (`string | undefined`) across the whole route tree, while
  // this layout's load already guarantees a workspace id string.
  const workspaceId = $derived(data.current.workspace.id);
  const currentPath = $derived(page.url.pathname);

  /**
   * Whether the current route is an administrative `…/settings/**` page (decision
   * 2026-07-12, decisions-log.md "Un-gate account settings"). These are NOT
   * config-driven domain content: Personal settings (appearance/language/password)
   * never read the workspace configuration, so they must stay reachable even when
   * the active workspace's `customization.json` is invalid/unavailable — a broken
   * config must never lock a member out of their own account settings (nor, once
   * feature 008 lands, out of the means to inspect/repair the workspace). The config
   * gate below therefore protects only the real domain surfaces (dashboard/documents/
   * upload/assistant/item-detail). Matched by route id — encoding-safe, unlike a
   * pathname compare against the raw (possibly percent-encoded) workspace id.
   */
  const isSettingsRoute = $derived(
    page.route.id?.startsWith('/(app)/w/[workspaceId]/settings') ?? false
  );

  /**
   * Title mechanism: each placeholder `+page.ts` returns the message KEY
   * (never a resolved string, which would freeze the locale at load time).
   * Read reactively from `page.data` (the merged, leaf-page data `$app/state`
   * exposes) rather than this layout's own typed `data` prop — SvelteKit's
   * generated `LayoutData` only reflects this layout's OWN load, never a
   * descendant page's — so `page.data.title` is the only typed-and-reactive
   * way to see it here. This literal lookup maps the key to a Paraglide
   * message FUNCTION, called reactively in the TopBar `title` snippet below
   * so a locale switch re-resolves the label without a navigation.
   */
  const titleMessages = {
    shell_page_title_dashboard: m.shell_page_title_dashboard,
    shell_page_title_assistant: m.shell_page_title_assistant,
    shell_page_title_documents: m.shell_page_title_documents,
    shell_page_title_document_graph: m.shell_page_title_document_graph,
    shell_page_title_resource: m.shell_page_title_resource,
    shell_page_title_upload: m.shell_page_title_upload,
    shell_page_title_settings: m.shell_page_title_settings,
    shell_page_title_workspace_settings: m.shell_page_title_workspace_settings,
    shell_page_title_personal_settings: m.shell_page_title_personal_settings
  } as const;

  const titleMenuItemIds = {
    shell_page_title_dashboard: 'dashboard',
    shell_page_title_assistant: 'assistant',
    shell_page_title_documents: 'documents',
    shell_page_title_upload: 'upload',
    shell_page_title_settings: 'settings',
    shell_page_title_workspace_settings: 'settings',
    shell_page_title_personal_settings: 'settings'
  } as const;

  const pageTitle = $derived.by(() => {
    const key = (page.data as { title?: string }).title;
    if (key && key in titleMessages) {
      return titleMessages[key as keyof typeof titleMessages]();
    }
    return '';
  });

  const pageIcon = $derived.by(() => {
    const key = (page.data as { title?: string }).title;
    if (key && key in titleMenuItemIds) {
      const menuItemId = titleMenuItemIds[key as keyof typeof titleMenuItemIds];
      return SHELL_MENU.find((item) => item.id === menuItemId)?.icon;
    }
    return undefined;
  });
</script>

<LoadingOverlay
  active={workspaceDeletion.pendingId === workspaceId}
  label={m.wsadmin_delete_pending()}
>
  <AppShell>
    {#snippet sidebar()}
      <ShellSidebar {workspaceId} {currentPath} />
    {/snippet}

    {#snippet mobileNav()}
      <MobileNavDrawer {workspaceId} {currentPath} />
    {/snippet}

    {#snippet topBar()}
      <TopBar icon={pageIcon}>
        {#snippet title()}
          {pageTitle}
        {/snippet}
      </TopBar>
    {/snippet}

    {#if shell.status === 'resolving'}
      <p class="loading">{m.shell_workspace_loading()}</p>
    {:else}
      <!--
      Observability + gating wrapper (T018). `display: contents` below keeps it
      visually inert (no new box in the AppShell content-region layout) while
      still being a real element Playwright/`document.querySelector` can find
      via `[data-config-status]` (e2e/config-engine.e2e.ts US1/US2/US3/US4
      blocks). `data-config-model-version` is present only in the `active`
      case — Svelte omits an attribute whose expression is `undefined`.
    -->
      <div
        class="config-content"
        data-config-status={configState.status}
        data-config-model-version={configState.status === 'active'
          ? configState.resolved.modelVersion
          : undefined}
      >
        {#if configState.status === 'active' || isSettingsRoute}
          {#if configState.status === 'active' && configState.provenance === 'cache'}
            <StalenessNotice fetchedAt={configState.fetchedAt} />
          {/if}
          {@render children()}
        {:else if configState.status === 'invalid'}
          <ConfigErrorScreen
            variant="invalid"
            findings={configState.findings}
          />
        {:else if configState.status === 'unavailable'}
          <ConfigErrorScreen variant="unavailable" />
        {:else}
          <!--
          configState.status here is 'idle' | 'loading' — only reachable
          transiently, before the first activation (driven from
          `+layout.ts`'s `load`) has settled, and only for the brief window
          between the shell's own `resolving` gate lifting and that first
          commit (contracts/config-context.md "Activation protocol"). Renders
          nothing, same as T018: the wrapper (and its `data-config-status`)
          stays present regardless, giving e2e/config-engine.e2e.ts's US2
          block a `loading` snapshot to assert mid-switch.
        -->
        {/if}
      </div>
    {/if}
  </AppShell>
</LoadingOverlay>

<style>
  .loading {
    margin: 0;
    color: var(--color-text-muted);
  }

  .config-content {
    /* Pure observability/gating hook (data-config-* attributes) — no visual
       footprint of its own: children paint exactly as if they were direct
       children of AppShell's `.content-region` (see AppShell.svelte). */
    display: contents;
  }
</style>
