<script lang="ts">
  import { onMount } from 'svelte';
  import { m } from '$lib/paraglide/messages';
  import {
    fetchSourceFileBlob,
    getGraphFiles,
    resolveSourceFile
  } from '$lib/library';
  import { CircleNotch } from '$lib/components/icons';

  import type { PageData } from './$types';

  let { data }: { data: Pick<PageData, 'documentId'> } = $props();
  let error = $state<string | null>(null);

  onMount(() => {
    let active = true;

    void (async () => {
      try {
        const files = await getGraphFiles(data.documentId);
        const sourceFile = resolveSourceFile(files);
        if (!active) {
          return;
        }
        if (sourceFile === null) {
          error = m.library_detail_no_source_file();
          return;
        }

        const blob = await fetchSourceFileBlob(
          data.documentId,
          sourceFile.path
        );
        if (!active) {
          return;
        }

        const objectUrl = URL.createObjectURL(blob);
        window.location.replace(objectUrl);
      } catch (cause) {
        if (active) {
          error = cause instanceof Error ? cause.message : String(cause);
        }
      }
    })();

    return () => {
      active = false;
    };
  });
</script>

<main class="source-document-page">
  {#if error}
    <div class="source-document-error" role="alert">
      <strong>{m.library_error_title()}</strong>
      <span>{error}</span>
    </div>
  {:else}
    <div class="source-document-loading" role="status">
      <CircleNotch size="2rem" aria-hidden="true" />
      <span>{m.library_loading()}</span>
    </div>
  {/if}
</main>

<style>
  .source-document-page {
    display: grid;
    min-height: 100%;
    place-items: center;
    padding: var(--space-page);
  }

  .source-document-loading,
  .source-document-error {
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 0.75rem;
    color: var(--color-text-muted);
    text-align: center;
  }

  .source-document-loading :global(svg) {
    color: var(--color-accent);
    animation: source-document-spin 800ms linear infinite;
  }

  .source-document-error strong {
    color: var(--color-danger);
  }

  @keyframes source-document-spin {
    to {
      transform: rotate(360deg);
    }
  }

  @media (prefers-reduced-motion: reduce) {
    .source-document-loading :global(svg) {
      animation-duration: 1600ms;
    }
  }
</style>
