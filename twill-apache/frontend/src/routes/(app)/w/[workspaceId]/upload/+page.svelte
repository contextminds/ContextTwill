<script lang="ts">
  import { goto } from '$app/navigation';
  import { resolve } from '$app/paths';
  import CurrentUploads from '$lib/components/upload/CurrentUploads.svelte';
  import Dropzone from '$lib/components/upload/Dropzone.svelte';
  import HistoryTable from '$lib/components/upload/HistoryTable.svelte';
  import StagedList from '$lib/components/upload/StagedList.svelte';
  import { m } from '$lib/paraglide/messages';
  import { canManageWorkspace } from '$lib/shell';
  import { activeUploadDisplayState, upload } from '$lib/upload';
  import type { LocalFailureKind } from '$lib/upload';

  import type { PageData } from './$types';

  /**
   * Maps a client-observed local failure (FR-017, `LocalFailureKind`) to its static i18n
   * message — the only place this feature turns that union into display text (data-model.md
   * §2, `LocalFailureKind`'s own doc comment).
   */
  function localFailureReason(kind: LocalFailureKind): string {
    switch (kind) {
      case 'network':
        return m.upload_failure_network();
      case 'session':
        return m.upload_failure_session();
      case 'server':
        return m.upload_failure_server();
      case 'cancelled':
        return m.upload_failure_cancelled();
    }
  }

  /**
   * Document upload & ingestion route (010-document-upload-ingestion, T008
   * shell + T027 US1 fill + T041 US2 join + T054 US3 fill + T063 US4 fill):
   * the two-column responsive layout. The MAIN upload column (left) renders
   * the US1/US3 flow — `Dropzone` (stage files) → `StagedList` ("Ready to
   * upload", shown only while ≥1 file is staged; its per-row date input and
   * folder `<select>` are wired straight to `upload.setDate`/
   * `upload.folderOptions`) → `CurrentUploads` (this session's
   * `ActiveUpload`s, shown only once ≥1 exists, each joined to its polled
   * `TrackedTask` + failure reason — see the `cards` derivation below) — each
   * wired straight to the app-owned `upload` store below. The fixed-width
   * RIGHT history column renders the whole WORKSPACE's upload history
   * (user-agnostic, newest-first, US4) via `HistoryTable`, wired to
   * `upload.history`/`upload.historyError` with `upload.showMore`/
   * `upload.retryHistory` forwarded as arrow-wrapped handlers (preserving
   * `this` on the store's methods). Each column scrolls independently — see
   * design/design-notes.md §1. The TopBar (`w/[workspaceId]/+layout.svelte`)
   * already renders the page title from this route's `+page.ts` title-seam
   * key, so this body renders no `<h1>` of its own; both columns instead
   * carry their own accessible names (a labelled `<section>`/`<aside>` is
   * exposed as an ARIA region) so assistive tech can distinguish them — the
   * main column via `aria-label`, the history column via a visible `<h2>`
   * heading (design-notes.md §5) referenced through `aria-labelledby` —
   * completing the T008 follow-up that both regions lacked accessible names.
   *
   * Store mount (contracts/upload-flow.md §1 "attach/detach"): the app-owned
   * `upload` store (`$lib/upload`, a module-scope singleton — see that
   * module's doc comment) is attached to the CURRENT workspace on mount and
   * re-attached whenever `workspaceId` changes (a workspace switch while this
   * route stays mounted, since SvelteKit reuses this component across a
   * `[workspaceId]` param change rather than remounting it); `detach()` runs
   * immediately before every re-attach and on unmount. The store's own
   * collections are module-scoped and outlive this page (FR-011) — `detach()`
   * only stops page-scoped activity (later tasks' polling), it never clears
   * state.
   *
   * Responsive behavior (design/design-notes.md §1, design/tokens.md
   * "Spacing / geometry reference"): desktop shows both columns side by side
   * (main flexible, history fixed ~624px, `border-inline-start`); at and
   * below 1100px the columns stack (history full-width, `border-block-start`
   * instead) while each region keeps its own independent scroll. Media
   * queries cannot read custom properties, so the breakpoint is written as a
   * literal value here (same convention as `AppShell.svelte` /
   * `DocumentLibrary.svelte`).
   */
  let { data }: { data: Pick<PageData, 'current'> } = $props();

  const workspaceId = $derived(data.current.workspace.id);
  const canManageFolders = $derived(canManageWorkspace(data.current.role));

  function manageFolders(): void {
    void goto(
      resolve('/(app)/w/[workspaceId]/documents?from=upload', { workspaceId })
    );
  }

  $effect(() => {
    upload.attach(workspaceId);
    return () => {
      upload.detach();
    };
  });

  /**
   * This session's `ActiveUpload`s joined with their display `ProcessingState` and (once
   * `failed`) a failure `reason` (data-model.md §2; contracts/upload-flow.md §4) —
   * `CurrentUploads.svelte` is purely presentational and expects both pre-joined, never
   * derives them itself.
   *
   * Join: each entry with a `taskId` is looked up against the CURRENTLY-attached workspace's
   * polled listing (`upload.trackedTaskFor`, T040) — absent (not yet listed) or without a
   * `taskId` yet (still `uploading`) both join against `null`/`undefined`, which
   * `activeUploadDisplayState` already treats as "not yet appeared" (`'waiting'`).
   *
   * Reason (only computed once the joined state is `'failed'`, else `null`):
   * - a LOCAL failure (`entry.localFailure`) wins first — it is resolved synchronously, with
   *   no backend round-trip, via the static `LocalFailureKind` → i18n mapping above;
   * - otherwise, a backend-observed failure resolves via `upload.failureReason(taskId)`
   *   (lazy + cached, contracts/upload-flow.md §1) — safe to call every re-render: it never
   *   throws, and returns synchronously from cache after its first (async) lookup settles, so
   *   this derivation never loops;
   * - otherwise (no `taskId` at all) there is nothing to look up — `null` (no reason box,
   *   FR-010).
   */
  const cards = $derived(
    upload.activeUploads.map((entry) => {
      const joined = entry.taskId ? upload.trackedTaskFor(entry.taskId) : null;
      const state = activeUploadDisplayState(entry, joined);

      let reason: string | null = null;
      if (state === 'failed') {
        if (entry.localFailure != null) {
          reason = localFailureReason(entry.localFailure.kind);
        } else if (entry.taskId) {
          reason = upload.failureReason(entry.taskId);
        }
      }

      return { ...entry, state, reason };
    })
  );
</script>

<div class="upload-page">
  <section class="main-column" aria-label={m.upload_main_region_label()}>
    <Dropzone onfiles={(files) => upload.stage(files)} />

    {#if upload.staged.length}
      <StagedList
        staged={upload.staged}
        onremove={(id) => upload.remove(id)}
        onconfirm={(folderId) => upload.confirm(folderId)}
        onsetdate={(id, date) => upload.setDate(id, date)}
        onmanagefolders={canManageFolders ? manageFolders : undefined}
        folderOptions={upload.folderOptions}
      />
    {/if}

    {#if cards.length}
      <CurrentUploads
        uploads={cards}
        onretry={(id) => upload.retry(id)}
        oncancel={(id) => upload.cancel(id)}
      />
    {/if}
  </section>

  <aside class="history-column" aria-labelledby="upload-history-heading">
    <h2 id="upload-history-heading" class="history-heading">
      {m.upload_history_heading()}
    </h2>
    <HistoryTable
      history={upload.history}
      error={upload.historyError}
      onshowmore={() => upload.showMore()}
      onretry={() => upload.retryHistory()}
    />
  </aside>
</div>

<style>
  .upload-page {
    display: flex;
    height: 100%;
    min-height: 0;
  }

  .main-column {
    display: flex;
    flex: 1;
    flex-direction: column;
    gap: 1.75rem; /* 28px section rhythm — design-notes.md §1 */
    min-width: 0;
    min-height: 0;
    padding: 1.25rem 1.5rem; /* 20px 24px */
    overflow-y: auto;
  }

  .history-column {
    display: flex;
    flex-direction: column;
    gap: 0.75rem; /* 12px, design-notes.md §5 "12px below it the table" */
    width: 39rem; /* 624px */
    flex-shrink: 0;
    min-height: 0;
    padding: 1.25rem 1.5rem; /* 20px 24px */
    overflow-y: auto;
    background: var(--color-surface);
    border-inline-start: 1px solid var(--color-border);
  }

  .history-heading {
    flex-shrink: 0;
    margin: 0;
    font-size: 0.875rem; /* 14px */
    font-weight: 600;
    color: var(--color-text);
  }

  /* Stack breakpoint (design-notes.md §1, "Breakpoint <= 1100px"): both
     regions become full-width and split the available height, each keeping
     its own scroll region (see phone-upload-*.png). 1100px = 68.75rem at the
     app's 16px root font size. */
  @media (max-width: 68.75rem) {
    .upload-page {
      flex-direction: column;
    }

    .main-column,
    .history-column {
      width: auto;
      flex: 1;
      flex-shrink: 1;
    }

    .history-column {
      border-inline-start: none;
      border-block-start: 1px solid var(--color-border);
    }
  }
</style>
