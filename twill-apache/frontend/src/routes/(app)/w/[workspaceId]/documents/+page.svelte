<script lang="ts">
  import { goto } from '$app/navigation';
  import { resolve } from '$app/paths';
  import ActionButton from '$lib/components/common/ActionButton.svelte';
  import { ArrowLeft, FolderOpen } from '$lib/components/icons';
  import DocumentLibrary from '$lib/components/library/DocumentLibrary.svelte';
  import { m } from '$lib/paraglide/messages';

  import type { PageData } from './$types';

  /**
   * Document library page (009-document-library-folders, T010,
   * contracts/library-page.md "Route & entry point"). Mounts the
   * `DocumentLibrary` shell — the TopBar (`w/[workspaceId]/+layout.svelte`)
   * already renders the page title as the sole `<h1>` from this route's
   * `+page.ts` title-seam key, so this body must not duplicate it.
   *
   * `data` is typed narrowly to `current` (the ancestor workspace layout's
   * load data) rather than the full `PageData` — this page only needs the
   * workspace id, not `title`/`user`/`workspaces` — and reads
   * `data.current.workspace.id` rather than the loosely-typed `$app/state`
   * `page.params.workspaceId`, same convention as
   * `w/[workspaceId]/+layout.svelte`. No role guard: the library is open to
   * every workspace member (D-014); the backend scopes folders/documents to
   * what the member may see. When entered from Upload, the route renders the
   * temporary mockup-matched return panel above the library. Returning remounts
   * Upload, whose store attachment refreshes its eligible folder options.
   */
  let { data }: { data: Pick<PageData, 'current' | 'returnToUpload'> } =
    $props();

  const workspaceId = $derived(data.current.workspace.id);

  function backToUpload(): void {
    void goto(resolve('/(app)/w/[workspaceId]/upload', { workspaceId }));
  }
</script>

<div class="documents-page">
  {#if data.returnToUpload}
    <aside
      class="upload-management"
      aria-label={m.library_upload_management_title()}
    >
      <FolderOpen size="1.125rem" aria-hidden="true" />
      <div class="upload-management-copy">
        <p class="upload-management-title">
          {m.library_upload_management_title()}
        </p>
        <p class="upload-management-description">
          {m.library_upload_management_description()}
        </p>
      </div>
      <ActionButton tone="friendly" onclick={backToUpload}>
        <ArrowLeft size="0.8125rem" aria-hidden="true" />
        {m.library_back_to_upload()}
      </ActionButton>
    </aside>
  {/if}
  <div class="library-surface">
    <DocumentLibrary {workspaceId} />
  </div>
</div>

<style>
  .documents-page {
    display: flex;
    flex-direction: column;
    height: 100%;
    min-height: 0;
  }

  .upload-management {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    gap: 0.75rem;
    margin: 0.75rem 1rem 0;
    padding: 0.625rem 1.125rem;
    border: 1px solid var(--color-accent-line);
    border-radius: 0.5625rem;
    background: var(--color-accent-soft);
    color: var(--color-accent);
  }

  .upload-management-copy {
    flex: 1;
    min-width: 0;
  }

  .upload-management-title,
  .upload-management-description {
    margin: 0;
  }

  .upload-management-title {
    font-size: 0.8125rem;
    font-weight: 600;
  }

  .upload-management-description {
    margin-top: 0.0625rem;
    color: color-mix(in srgb, var(--color-accent) 75%, transparent);
    font-size: 0.75rem;
  }

  .library-surface {
    flex: 1;
    min-height: 0;
  }

  @media (max-width: 40rem) {
    .upload-management {
      align-items: flex-start;
      flex-wrap: wrap;
    }

    .upload-management-copy {
      flex-basis: calc(100% - 1.875rem);
    }

    .upload-management :global(.action-button) {
      margin-inline-start: 1.875rem;
    }
  }
</style>
