<script lang="ts">
  /**
   * RelatedTypeChips — the related-items section's active-type filter chips (openspec change
   * `related-items-filter-and-lazy-load`, Task 10; `.superpowers/sdd/plan/task-10-brief.md` Step
   * 3; design.md "Components": "the dropdown and the active-type chips become their own files
   * rather than growing an already-large component"; tasks.md 7.3; FR-023).
   *
   * A pure, controlled, SELF-GUARDING leaf: renders only for a non-empty selection. One chip per
   * selected type id, each with its own remove control; a trailing "Clear all" resets to
   * unfiltered.
   *
   * "Clear all" deliberately emits `onChange(null)` — the SAME "all is not a filter" outcome
   * `RelatedTypeFilter`'s own "Select all" button produces (task-9-brief.md; prototype
   * `DetailPanel.tsx` line 579 `clearFilters()`, wired to this exact chip-row button at line 717)
   * — NOT the dropdown's separate "Clear" button, which produces a real, distinct empty Set
   * instead. Removing a SINGLE chip, by contrast, always emits a real (possibly non-empty,
   * possibly empty) Set — `selection` minus that one id — never normalized to `null`: unlike
   * `RelatedTypeFilter`, this component is never handed the full `options` list, so it has no way
   * to know whether the remaining selection happens to cover every offered type. That
   * normalization stays `RelatedTypeFilter`'s own job.
   *
   * LAYOUT/APPEARANCE: translated from the prototype's `RelatedSection` "Active filter chips"
   * block (`design-examples/figma-make-prototype-source/src/app/components/DetailPanel.tsx`,
   * lines 703-719) — read and translated, never ported. Chip order is `[...selection]`, the Set's
   * own iteration (insertion) order — not otherwise specified; unlike the dropdown, this
   * component is never handed `options` (the server-order-derived list), so there is nothing more
   * authoritative to sort by.
   *
   * Props:
   * - `selection`: the active filter; `null` or an empty Set renders nothing.
   * - `cfg`: the active `ResolvedConfig` — source of each chip's plural display name (mirrors
   *   `RelatedTypeFilter`'s identical option-label / single-selected-pill-label derivation, so a
   *   chip and the pill/dropdown never disagree about a type's name).
   * - `locale`: the active interface locale, injected (mirrors every sibling item-detail
   *   component's identical convention).
   * - `onChange`: fired with the new selection on every edit — a per-chip remove, or "Clear all".
   *   Never a mutation of the given `selection` (mirrors `RelatedTypeFilter`'s identical
   *   contract).
   */
  import { resolveText } from '$lib/config';
  import type { ResolvedConfig } from '$lib/config';
  import { X } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';

  let {
    selection,
    cfg,
    locale,
    onChange
  }: {
    selection: ReadonlySet<string> | null;
    cfg: ResolvedConfig;
    locale: string;
    onChange: (next: ReadonlySet<string> | null) => void;
  } = $props();

  /** The chip/aria-label text for one type id — an undeclared id (not expected from a real
   *  `selection`, but defended regardless) falls back to the raw id, mirroring
   *  `RelatedTypeFilter`'s identical `optionLabel`/single-selected-pill-label fallback. */
  function labelFor(id: string): string {
    const itemType = cfg.itemTypesById.get(id);
    return itemType
      ? resolveText(
          itemType.displayNamePlural,
          locale,
          cfg.defaultInterfaceLocale
        )
      : id;
  }

  function removeType(id: string): void {
    if (selection === null) {
      return; // unreachable — this component renders no remove buttons while selection is null
    }
    // A throwaway builder handed straight to onChange and discarded — never read back
    // reactively, so a plain Set is correct (mirrors RelatedTypeFilter's identical
    // toggleOption/emit convention).
    // eslint-disable-next-line svelte/prefer-svelte-reactivity
    const next = new Set(selection);
    next.delete(id);
    onChange(next);
  }

  function clearAll(): void {
    onChange(null);
  }
</script>

{#if selection !== null && selection.size > 0}
  <div class="related-type-chips" data-testid="related-type-chips">
    {#each [...selection] as id (id)}
      {@const label = labelFor(id)}
      <span class="related-chip" data-testid={`related-chip-${id}`}>
        {label}
        <button
          type="button"
          class="related-chip-remove"
          data-testid={`related-chip-remove-${id}`}
          aria-label={m.item_detail_related_filter_remove_type({ type: label })}
          onclick={() => removeType(id)}
        >
          <X size={10} aria-hidden="true" />
        </button>
      </span>
    {/each}
    <button
      type="button"
      class="related-chips-clear-all"
      data-testid="related-chips-clear-all"
      onclick={clearAll}
    >
      {m.item_detail_related_filter_clear_all()}
    </button>
  </div>
{/if}

<style>
  /* Translated from the prototype's inline "Active filter chips" row style (DetailPanel.tsx line
     705: display:flex, flexWrap:wrap, gap:5, marginTop:8). */
  .related-type-chips {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 0.3125rem; /* 5px */
    margin-top: 0.5rem; /* 8px */
  }

  /* Translated from the prototype's inline chip style (line 709). */
  .related-chip {
    display: inline-flex;
    align-items: center;
    gap: 0.25rem; /* 4px */
    padding: 0.125rem 0.4375rem 0.125rem 0.5rem; /* 2px 7px 2px 8px */
    border: 1px solid var(--color-accent-line);
    border-radius: 999px;
    background: var(--color-accent-soft);
    color: var(--color-accent);
    font-size: 0.6875rem; /* 11px */
    font-weight: 500;
    line-height: 1.4;
  }

  .related-chip-remove {
    display: flex;
    min-height: 0;
    padding: 0;
    border: none;
    background: none;
    color: var(--color-accent);
    opacity: 0.7;
    cursor: pointer;
  }

  .related-chip-remove:hover {
    opacity: 1;
  }

  .related-chip-remove:focus-visible {
    outline: none;
    opacity: 1;
    box-shadow: var(--focus-ring-accent);
    border-radius: var(--radius-control);
  }

  /* Translated from the prototype's `ghostSm` helper (line 590), same as
     RelatedTypeFilter.svelte's own `.filter-dropdown-action`. */
  .related-chips-clear-all {
    flex-shrink: 0;
    min-height: 0;
    margin-left: 0.125rem; /* 2px */
    padding: 0;
    border: none;
    background: none;
    color: var(--color-accent);
    font: inherit;
    font-size: 0.6875rem; /* 11px */
    font-weight: 500;
    cursor: pointer;
  }

  .related-chips-clear-all:hover {
    text-decoration: underline;
  }

  .related-chips-clear-all:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
    border-radius: var(--radius-control);
  }
</style>
