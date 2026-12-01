<script lang="ts">
  /**
   * Dropzone — the whole-area click + drag target for staging documents before upload
   * (feature 010-document-upload-ingestion, T024; US1 "Upload and stage documents for
   * ingestion"). Purely an input-collection surface: it never validates or stages files itself
   * (that's `$lib/upload`'s store `stage()`, T022) — it only reports the raw `File[]` chosen via
   * the native picker or dropped, in browser-provided order.
   *
   * Normative sources: design-notes.md §2 "Dropzone" (whole area clickable + drag target,
   * upload icon, "Drag files here or browse" line, accepted-formats/max-size hint); research.md
   * D-011 (a11y: a REAL `<button>` so Enter/Space open the picker for free via native button
   * semantics, plus a visually-hidden but label-associated file input); implementation-details
   * "Fixed Constants" + design-notes.md Conflict C1 (the REAL cap is 19 MB — the prototype's own
   * "Maximum size: 10 MB" hint sample is never copied literally).
   *
   * Props:
   * - `onfiles`: called once per user action (native-picker selection, or a drop) with every
   *   selected/dropped `File`, in order.
   *
   * A11y notes: the dropzone is a genuine `<button type="button">` — never a styled `<div>` —
   * so focus + Enter/Space already open the picker via native button semantics, no keyboard
   * handler of our own required. The real `<input type="file">` lives outside the button
   * (nesting interactive content inside a `<button>` is invalid HTML) but stays reachable for
   * assistive tech via a wrapping, visually-hidden `<label>`; `tabindex="-1"` keeps it out of the
   * tab sequence since the button is the one functional stop. Drag styling (`data-dragging`) is
   * decorative only — it never gates keyboard/click access to the picker. Every drag handler
   * calls `flushSync()` after its `$state` write (mirroring `FolderManageBar.svelte`/
   * `DocumentDetail.svelte`), since the browser tests query `data-dragging` synchronously right
   * after a raw `dispatchEvent`.
   */
  import { flushSync } from 'svelte';
  import { m } from '$lib/paraglide/messages';
  import { UploadSimple } from '$lib/components/icons';
  import { ACCEPTED_EXTENSIONS, MAX_FILE_SIZE_BYTES } from '$lib/upload';

  let { onfiles }: { onfiles: (files: File[]) => void } = $props();

  // Single source of truth: the hint's cap is derived from the same constant the store's
  // validation enforces (`MAX_FILE_SIZE_BYTES`, re-exported by the `$lib/upload` barrel), so
  // the displayed limit can never drift from the enforced one. The picker's `accept` filter is
  // also derived from `ACCEPTED_EXTENSIONS` for the same reason.
  const MAX_UPLOAD_MB = MAX_FILE_SIZE_BYTES / (1024 * 1024);

  let dragging = $state(false);
  let fileInputEl: HTMLInputElement | undefined = $state();

  // Single derived computation groups every Paraglide read together so a locale switch while
  // this component is mounted re-splits the localized sentence correctly (`{browse}` is
  // interpolated by `upload_dropzone_line`, then re-located in the resulting string to wrap it
  // in an accent-styled trigger — this repo has no message-with-embedded-markup convention, so
  // splitting the rendered sentence around the known substring is the least surprising option).
  const dropzoneLine = $derived.by(() => {
    const browse = m.upload_dropzone_browse();
    const full = m.upload_dropzone_line({ browse });
    const browseIndex = full.indexOf(browse);
    return browseIndex === -1
      ? { before: full, browse: '', after: '' }
      : {
          before: full.slice(0, browseIndex),
          browse,
          after: full.slice(browseIndex + browse.length)
        };
  });

  function openPicker(): void {
    fileInputEl?.click();
  }

  function handleChange(event: Event): void {
    const input = event.currentTarget as HTMLInputElement;
    const files = input.files ? Array.from(input.files) : [];
    // Reset so re-selecting the exact same file(s) still fires a future `change` event.
    input.value = '';
    if (files.length > 0) onfiles(files);
  }

  function handleDragEnter(event: DragEvent): void {
    event.preventDefault();
    dragging = true;
    flushSync();
  }

  function handleDragOver(event: DragEvent): void {
    event.preventDefault();
    dragging = true;
    flushSync();
  }

  function handleDragLeave(event: DragEvent): void {
    event.preventDefault();
    dragging = false;
    flushSync();
  }

  function handleDrop(event: DragEvent): void {
    event.preventDefault();
    dragging = false;
    flushSync();
    const files = event.dataTransfer?.files
      ? Array.from(event.dataTransfer.files)
      : [];
    if (files.length > 0) onfiles(files);
  }
</script>

<button
  type="button"
  class="dropzone"
  data-testid="dropzone"
  data-dragging={dragging ? 'true' : 'false'}
  onclick={openPicker}
  ondragenter={handleDragEnter}
  ondragover={handleDragOver}
  ondragleave={handleDragLeave}
  ondrop={handleDrop}
>
  <span class="dropzone-icon" aria-hidden="true">
    <UploadSimple size={40} />
  </span>
  <p class="dropzone-line">
    {dropzoneLine.before}<span class="dropzone-browse"
      >{dropzoneLine.browse}</span
    >{dropzoneLine.after}
  </p>
  <p class="dropzone-hint" data-testid="dropzone-hint">
    {m.upload_dropzone_hint({ maxMb: MAX_UPLOAD_MB })}
  </p>
</button>

<label class="visually-hidden">
  {m.upload_dropzone_input_label()}
  <input
    bind:this={fileInputEl}
    type="file"
    multiple
    accept={ACCEPTED_EXTENSIONS.join(',')}
    data-testid="dropzone-file-input"
    tabindex="-1"
    onchange={handleChange}
  />
</label>

<style>
  .dropzone {
    display: flex;
    width: 100%;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 0.5rem;
    padding: 2.5rem 1.5rem;
    border: 2px dashed var(--color-border);
    border-radius: 0.5rem;
    background: var(--color-surface);
    color: var(--color-text);
    font: inherit;
    text-align: center;
    cursor: pointer;
    flex-shrink: 0;
    transition:
      border-color 0.2s,
      background-color 0.2s;
  }

  .dropzone:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .dropzone[data-dragging='true'] {
    border-color: var(--color-accent);
    background: var(--color-accent-soft);
  }

  .dropzone-icon {
    display: inline-flex;
    color: var(--color-text-faint);
  }

  .dropzone-line {
    margin: 0;
    font-size: 0.875rem;
    font-weight: 500;
    color: var(--color-text);
  }

  .dropzone-browse {
    color: var(--color-accent);
    font-weight: 500;
    text-decoration: underline;
    text-decoration-color: var(--color-accent-line);
    text-underline-offset: 3px;
  }

  .dropzone-hint {
    margin: 0;
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.71875rem;
  }

  .visually-hidden {
    position: absolute;
    width: 1px;
    height: 1px;
    overflow: hidden;
    white-space: nowrap;
    clip-path: inset(50%);
  }
</style>
