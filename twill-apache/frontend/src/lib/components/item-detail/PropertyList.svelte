<script lang="ts">
  /**
   * PropertyList — the item-detail panel's configured property rows plus the independently-
   * resolved primary status chip (feature 006-item-detail-sidebar, T021; design-notes.md "Panel
   * anatomy" #4 "Properties list" + #5 "The primary status chip"; contracts/item-detail-panel.md
   * "Property list (FR-005, FR-005a, D-004)" + "Primary status chip (FR-007, D-005)").
   *
   * ROW DERIVATION (domain-agnostic — Constitution I; `detail.propertyOrder` rendered VERBATIM,
   * D-004 — never re-filtered against `propertyIds`, never extended with assigned-but-unlisted
   * properties: 004 already applied entry-resolution + skip-unassigned at resolve time):
   * - `order = cfg.itemTypesById.get(item.itemTypeId ?? '')?.detail.propertyOrder ?? []`.
   * - For each id in `order`, IN ORDER:
   *   - `id === cfg.roles.summary?.id` -> SKIP (D-004a: the summary is `ItemDetailSummary`'s own
   *     block, never a row here, regardless of position or value presence).
   *   - an INHERENT id ({@link INHERENT_PROPERTY_IDS}, `$lib/config`) -> read `item.createdAt` /
   *     `item.lastModified` DIRECTLY (never via `cfg.propertiesById`, which knows nothing about
   *     these platform ids) — `null` -> absent (no row, no gap); a number -> a row under the
   *     product's OWN localized label (`m.item_detail_created()` / `m.item_detail_last_modified()`,
   *     FR-005a — these did not exist before this task).
   *   - a DECLARED property id -> `item.values.get(id)`; `undefined` -> absent (FR-005, "no row, no
   *     gap, no placeholder"); present -> a row under `resolveText(property.label, …)` (an
   *     undeclared property id — defensive only, should not occur on a validated config — falls
   *     back to the raw id verbatim, mirroring `TableView.svelte`'s `headerLabel` convention).
   * - Every row's VALUE is rendered via the pre-existing `PropertyValue` (T020) — this component
   *   never duplicates its datatype-dispatch logic.
   *
   * PRIMARY CHIP (D-005) — resolved INDEPENDENTLY of the row loop above, a separate derivation:
   * `chipPropertyId = itemType?.detail.primaryStatusPropertyId ?? cfg.roles.lifecycle?.id ?? null`.
   * `null` -> no chip at all. Otherwise the chip is ALWAYS attempted via `ValueChip` (which owns
   * its own missing-value totality guard) — regardless of whether `chipPropertyId` also appears in
   * `order` (naming a property as the chip neither adds it to nor removes it from the row list).
   *
   * DOM: a dedicated `[data-testid="property-list-chip"]` wrapper carries the chip, distinct from
   * any row's OWN nested `ValueChip` (a property can legitimately be both a row, via
   * `PropertyValue`'s enum-datatype delegation, and the designated chip simultaneously) — a
   * deliberate addition beyond `ItemCard`/`DetailSidebar`'s unwrapped precedent, justified by this
   * component's own composition (`PropertyList.svelte.test.ts` "Primary chip" section).
   *
   * RESOLVED TEST-CONTRACT CONFLICT (history, kept for context): `PropertyList.svelte.test.ts`'s
   * `allRows`/`rowPropertyIds` helpers select `[data-testid^="property-row-"]` from the WHOLE
   * rendered container — a PREFIX scan. An earlier revision of that file additionally asked each
   * row to wrap a FIXED, unparameterized `[data-testid="property-row-label"]` sub-element, which —
   * because that exact string itself starts with the literal prefix `"property-row-"` — collided
   * with the prefix scan (every row contributed a spurious second match, corrupting the D-004
   * order/omission assertions). The test file now names the label sub-element
   * `[data-testid="property-label"]` instead (collision-free with the `"property-row-"` family),
   * so this component renders it with THAT testid, alongside its pre-existing styling class.
   *
   * Every rendered row therefore wraps two independently-queryable children:
   * `[data-testid="property-label"]` (the resolved label text) and `PropertyValue`'s own
   * `[data-testid="property-value"]` (the value) — neither collides with the row-level
   * `[data-testid="property-row-<propertyId>"]` scan.
   *
   * Props:
   * - `cfg`: the active `ResolvedConfig` (narrowed to `status: 'active'`).
   * - `item`: the currently-displayed `Item`.
   */
  import { INHERENT_PROPERTY_IDS, resolveText } from '$lib/config';
  import type { InherentPropertyId, ResolvedConfig } from '$lib/config';
  import type { Item } from '$lib/item-detail';
  import { ValueChip } from '$lib/components/config';
  import { currentLanguage } from '$lib/platform';
  import { m } from '$lib/paraglide/messages';

  import PropertyValue from './PropertyValue.svelte';

  let { cfg, item }: { cfg: ResolvedConfig; item: Item } = $props();

  type Row =
    | {
        kind: 'inherent';
        propertyId: InherentPropertyId;
        label: string;
        value: number;
      }
    | { kind: 'declared'; propertyId: string; label: string; value: string };

  const locale = $derived(currentLanguage());
  const itemType = $derived(cfg.itemTypesById.get(item.itemTypeId ?? ''));
  const order = $derived(itemType?.detail.propertyOrder ?? []);
  const summaryPropertyId = $derived(cfg.roles.summary?.id ?? null);

  function isInherentPropertyId(id: string): id is InherentPropertyId {
    return (INHERENT_PROPERTY_IDS as readonly string[]).includes(id);
  }

  const rows = $derived.by((): Row[] => {
    const result: Row[] = [];

    for (const propertyId of order) {
      if (propertyId === summaryPropertyId) {
        continue;
      }

      if (isInherentPropertyId(propertyId)) {
        const value =
          propertyId === 'createdAt' ? item.createdAt : item.lastModified;
        if (value === null) {
          continue;
        }
        result.push({
          kind: 'inherent',
          propertyId,
          label:
            propertyId === 'createdAt'
              ? m.item_detail_created()
              : m.item_detail_last_modified(),
          value
        });
        continue;
      }

      const value = item.values.get(propertyId);
      if (value === undefined) {
        continue;
      }
      const property = cfg.propertiesById.get(propertyId);
      const label = property
        ? resolveText(property.label, locale, cfg.defaultInterfaceLocale)
        : propertyId;
      result.push({ kind: 'declared', propertyId, label, value });
    }

    return result;
  });

  const chipPropertyId = $derived(
    itemType?.detail.primaryStatusPropertyId ?? cfg.roles.lifecycle?.id ?? null
  );
</script>

<div class="property-list" data-testid="property-list">
  {#if rows.length > 0}
    <div class="rows-box">
      {#each rows as row (row.propertyId)}
        <div
          class="property-row"
          data-testid={`property-row-${row.propertyId}`}
        >
          <span class="property-row-label" data-testid="property-label"
            >{row.label}</span
          >
          <PropertyValue
            {cfg}
            propertyId={row.propertyId}
            value={row.value}
            {locale}
          />
        </div>
      {/each}
    </div>
  {/if}

  {#if chipPropertyId !== null}
    {@const chipId = chipPropertyId}
    <div class="property-list-chip" data-testid="property-list-chip">
      <ValueChip {cfg} propertyId={chipId} value={item.values.get(chipId)} />
    </div>
  {/if}
</div>

<style>
  .property-list {
    display: flex;
    flex-direction: column;
  }

  .rows-box {
    border: 1px solid var(--color-border);
    border-radius: var(--radius-surface); /* 7px */
    overflow: hidden;
    margin-bottom: 1.25rem; /* 20px — design-notes "Properties list" box marginBottom */
  }

  .property-row {
    display: flex;
    align-items: center;
    gap: 0.5rem;
    padding: 0.5625rem 0.75rem; /* 9px 12px */
  }

  .property-row:not(:last-child) {
    border-bottom: 1px solid var(--color-border-soft);
  }

  .property-row-label {
    flex-shrink: 0;
    width: 6.75rem; /* 108px — design-notes "PropertyRow" fixed label column */
    overflow-wrap: break-word;
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.65625rem; /* 10.5px */
    letter-spacing: 0.055em;
    text-transform: uppercase;
  }

  .property-list-chip {
    display: inline-flex;
  }
</style>
