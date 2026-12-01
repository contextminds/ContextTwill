<script lang="ts">
  /**
   * ItemDetailSummary — the item-detail panel's summary prose block (feature
   * 006-item-detail-sidebar, T021/D-IMPL-4; design-notes.md "Panel anatomy" #3 "Summary";
   * contracts/item-detail-panel.md "Summary (FR-004)" and its RESOLVED clarification). Renders
   * the `roles.summary` property's value on the item as prose, ABOVE the property list — this is
   * the one property that is NEVER a `PropertyList` row, even on every live layout that lists it
   * first (D-004a): `PropertyList.svelte` skips it unconditionally, and this component renders it
   * unconditionally of `propertyOrder` — the two are a deliberate split of one requirement across
   * two small, focused components (mirrors this codebase's one-component-per-anatomy-piece
   * granularity: `ValueChip`, `ItemDetailHeader`, `PropertyList`, …).
   *
   * BEHAVIOR (total — never throws, Constitution II):
   * - No `roles.summary` configured for this domain at all -> renders nothing.
   * - A summary role is configured but the item carries no value for it -> renders nothing (FR-004:
   *   "Missing -> the block is absent, never a placeholder").
   * - Otherwise -> renders the value verbatim as prose, UNCONDITIONALLY of whether the applicable
   *   `detail.propertyOrder` entry names `summary` at all (FR-004 is exempt from FR-005's
   *   list-membership/omission rule) — this component deliberately never reads
   *   `cfg.itemTypesById.get(item.itemTypeId)?.detail.propertyOrder`.
   *
   * The summary VALUE is backend data (an item's own generated prose), rendered verbatim — unlike
   * a configured LABEL, it is never re-resolved per active locale via `resolveText`.
   *
   * Props:
   * - `cfg`: the active `ResolvedConfig` (narrowed to `status: 'active'`).
   * - `item`: the currently-displayed `Item`.
   *
   * `ItemDetailPanel.svelte` (T022) mounts this directly in its `ready` markup, above
   * `PropertyList`.
   */
  import type { ResolvedConfig } from '$lib/config';
  import type { Item } from '$lib/item-detail';

  let { cfg, item }: { cfg: ResolvedConfig; item: Item } = $props();

  const summaryText = $derived.by((): string | null => {
    const summaryId = cfg.roles.summary?.id;
    if (!summaryId) {
      return null;
    }
    return item.values.get(summaryId) ?? null;
  });
</script>

{#if summaryText !== null}
  <p class="item-detail-summary" data-testid="item-detail-summary">
    {summaryText}
  </p>
{/if}

<style>
  .item-detail-summary {
    margin: 0 0 1.125rem; /* 18px — design-notes "Summary" marginBottom */
    color: var(--color-text-muted);
    font-size: 0.8125rem; /* 13px */
    font-weight: 400;
    line-height: 1.65;
  }
</style>
