<script lang="ts">
  import AssistantPane from '$lib/components/assistant/AssistantPane.svelte';

  import type { PageData } from './$types';

  /**
   * AI assistant page (011-ai-assistant, US1, T033; contracts/assistant-page.md "Anatomy").
   * Mounts `AssistantPane` — the entire two-pane conversation body (220px history column,
   * conversation region with `MessageThread` + docked `Composer`, and 006's `ItemDetailPanel`
   * hosted inside it as a positioned overlay) — as this route's sole content. The pane's own
   * root already sizes itself to `height: 100%; min-height: 0` (its "GEOMETRY" doc comment),
   * the same self-sized-root convention `DocumentLibrary.svelte`/`Dashboard.svelte` use, so
   * this file needs no wrapper element or sizing CSS of its own for the pane to own the full
   * content-region height (`AppShell.svelte`'s `.content-region`) and let its internal thread/
   * history regions scroll independently. This page renders no `<h1>`: the `w/[workspaceId]`
   * layout's TopBar already renders the page title from this route's `+page.ts` title-key seam
   * (`shell_page_title_assistant`) — the same convention the placeholder this file replaces
   * already followed, and that `dashboard`/`documents`/`upload` routes also follow.
   *
   * `workspaceId`: read from `data.current.workspace.id` (the ancestor
   * `w/[workspaceId]/+layout.ts` load data) rather than the loosely-typed `$app/state`
   * `page.params.workspaceId` — the same convention `documents/+page.svelte` and
   * `upload/+page.svelte` use.
   *
   * Guard: none of this file's own. The ancestor `w/[workspaceId]/+layout.svelte` already
   * mounts a domain route's children ONLY while `config.state.status === 'active'` (the
   * assistant is not one of that layout's `isSettingsRoute` exemptions), so `AssistantPane`
   * here is never reachable except under an active workspace config — confirming, per this
   * task's own dispatch, the reachability argument `context.svelte.ts`'s "Silent no-op on
   * unresolvable turn identity" doc site flags for reviewer attention
   * (`specs/011-ai-assistant/decisions-log.md` "T025"): `send()`/`retry()`'s no-op branch for
   * an unresolvable workspace/companyName is unreachable in practice because this route can't
   * render without that gate already having passed. This page therefore adds no redundant
   * `config.state` re-check of its own (contrast `w/[workspaceId]/+page.svelte`'s Dashboard
   * page, whose OWN contract requires that extra narrowing); `assistant-page.md` names no such
   * requirement, and `documents`/`upload`/`settings/workspace` mount their feature component
   * bare the same way.
   *
   * Mounting: bare `<AssistantPane {workspaceId} />` — deliberately no `{#key workspaceId}`
   * wrapper. `AssistantPane` recreates its own `AssistantContext` internally via a `$derived`
   * keyed on `workspaceId` (its own "STORE" doc comment), with a companion `$effect` that
   * destroys the previous instance on both an in-place workspace switch (this route is not
   * remounted by the router across a `[workspaceId]` param change — `AdminPage.svelte`'s own
   * "WORKSPACE-SWITCH RESEED" precedent) and this component's unmount. Two redundant
   * reseeding mechanisms were deliberately not kept
   * (`specs/011-ai-assistant/decisions-log.md` "US1 backbone review" ruling 1, final form).
   */
  let { data }: { data: Pick<PageData, 'current'> } = $props();

  const workspaceId = $derived(data.current.workspace.id);
</script>

<AssistantPane {workspaceId} />
