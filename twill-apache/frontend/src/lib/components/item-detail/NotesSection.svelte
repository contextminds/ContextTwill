<script lang="ts">
  /**
   * NotesSection — the item-detail panel's collapsible notes disclosure (feature
   * 006-item-detail-sidebar, T033; design-notes.md "Notes section (collapsible)";
   * contracts/item-detail-panel.md "Notes section (FR-008, FR-008a, FR-009)"). Mounted by
   * `ItemDetailPanel.svelte`, fed the ALREADY-FILTERED `visibleNotes(item.notes, cfg)` result
   * (`$lib/item-detail`, D-003/FR-008a) — this component is config-blind: it never sees the
   * unfiltered wire notes and has no visibility into how many were dropped by the allowlist.
   *
   * SORT OWNERSHIP (decisions-log.md D-IMPL-9, pinned by `NotesSection.svelte.test.ts`'s own
   * "ORDERING" note): `notes.ts`'s `visibleNotes()` only FILTERS, preserving wire order — THIS
   * component performs the newest-first display sort (spec Assumptions: "most recent
   * first... a stable, repeatable order so the list does not reshuffle between openings"), over a
   * COPY of its `notes` prop (`[...notes].sort(...)`, the prop itself is never mutated).
   * `Array.prototype.sort` is spec-stable, so two notes sharing the exact same `date` keep their
   * relative INPUT order across repeated renders of identical input. A note with an
   * unparseable/missing date (`date: null`, defensive — `ItemNote.date` is `number | null`) sinks
   * to the end rather than crashing.
   *
   * COLLAPSED BY DEFAULT (FR-009): the toggle's accessible name carries the count
   * (`notes.length` at this component's own, already-filtered granularity — "the filtered count"
   * of FR-008a, since the caller already filtered) via `m.item_detail_notes_toggle({ count })`,
   * identical whether collapsed or expanded ("the count is always visible, collapsed or not",
   * design-notes). Rows and the "no notes yet" empty state (`notes.length === 0`, shown ONLY once
   * expanded — design-notes "Empty states") are genuinely ABSENT from the DOM while collapsed,
   * never merely hidden. `toggle()` wraps its `$state` write in `flushSync()` (from `'svelte'`) so
   * a synchronous DOM query immediately after a raw `.click()` sees the post-toggle render
   * (mirrors `FolderManageBar.svelte`/`FilterControl.svelte`'s identical convention; this file's
   * own test's "SYNCHRONOUS-DOM-AFTER-CLICK CONVENTION").
   *
   * Props:
   * - `notes`: the caller's already-`visibleNotes`-filtered list (`ItemNote[]`,
   *   `$lib/item-detail`).
   * - `locale`: the active interface locale, injected — threaded to every `NoteRow`'s own
   *   `locale` prop, never read from Paraglide internally (mirrors `PropertyValue`'s identical
   *   convention).
   */
  import { flushSync } from 'svelte';
  import { CaretDown, CaretRight } from '$lib/components/icons';
  import type { ItemNote } from '$lib/item-detail';
  import { m } from '$lib/paraglide/messages';

  import NoteRow from './NoteRow.svelte';

  let { notes, locale }: { notes: ItemNote[]; locale: string } = $props();

  let expanded = $state(false);

  function toggle(): void {
    flushSync(() => {
      expanded = !expanded;
    });
  }

  /** Newest-first, with a stable tie-break — see the module header "SORT OWNERSHIP". A `null`
   *  date sorts as "oldest" (sinks to the end) without throwing. */
  const sortedNotes = $derived(
    [...notes].sort((a, b) => {
      if (a.date === null || b.date === null) {
        return a.date === b.date ? 0 : a.date === null ? 1 : -1;
      }
      return b.date - a.date;
    })
  );
</script>

<div class="notes-section" data-testid="notes-section">
  <button
    type="button"
    class="notes-toggle"
    data-testid="notes-toggle"
    aria-expanded={expanded}
    onclick={toggle}
  >
    {#if expanded}
      <CaretDown size={11} aria-hidden="true" />
    {:else}
      <CaretRight size={11} aria-hidden="true" />
    {/if}
    <span class="notes-toggle-label"
      >{m.item_detail_notes_toggle({ count: notes.length })}</span
    >
  </button>

  {#if expanded}
    {#if sortedNotes.length > 0}
      <div class="notes-list">
        {#each sortedNotes as note (note)}
          <NoteRow {note} {locale} />
        {/each}
      </div>
    {:else}
      <p class="notes-empty" data-testid="notes-empty">
        {m.item_detail_notes_empty()}
      </p>
    {/if}
  {/if}
</div>

<style>
  .notes-section {
    margin-bottom: 1.25rem; /* 20px — design-notes "Notes section" marginBottom */
  }

  .notes-toggle {
    display: flex;
    align-items: center;
    gap: 0.4375rem; /* 7px */
    width: 100%;
    padding: 0.375rem 0; /* 6px 0 */
    border: 0;
    background: none;
    color: var(--color-text-faint);
    font-family: inherit;
    font-size: 0.625rem; /* 10px */
    font-weight: 500;
    letter-spacing: 0.08em;
    text-transform: uppercase;
    cursor: pointer;
  }

  .notes-toggle :global(svg) {
    flex-shrink: 0;
  }

  .notes-toggle:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .notes-toggle-label {
    font-family: var(--font-mono);
  }

  .notes-list {
    display: flex;
    flex-direction: column;
    gap: 0.625rem; /* 10px — design-notes "Expanded list" gap */
    margin-top: 0.5rem; /* 8px */
  }

  .notes-empty {
    margin: 0;
    padding: 0.5rem 0.125rem; /* 8px 2px */
    color: var(--color-text-faint);
    font-size: 0.78125rem; /* 12.5px */
  }
</style>
