<script lang="ts">
  /**
   * RelatedItemRow — one related item's summary row, rendered by `RelatedItems.svelte` (feature
   * 006-item-detail-sidebar, T043; design-notes.md "Panel anatomy" #7 "Related items section",
   * `RelatedRow`; contracts/item-detail-panel.md "Related items (FR-012, FR-013, D-009, D-010,
   * D-018, D-019, D-020)"). The WHOLE row is a `<button>` — design-notes "the whole row is the
   * drill-down target" — activating it (click, or native Enter/Space) calls
   * `onSelect?.(item.uri)` (FR-013); the caller (`RelatedItems.svelte`, then
   * `ItemDetailPanel.svelte`) wires that to `context.select(uri)`.
   *
   * DERIVATION (domain-agnostic — Constitution I; every value reads only from `cfg`/`item`, no
   * hardcoded item-type id or color):
   * - Type icon/color: `itemTypePresentation(cfg, item.itemTypeId ?? '')` -> `resolveIcon`
   *   (mirrors `ItemDetailHeader`/`ItemCard`'s identical technique), applied as a per-instance CSS
   *   custom property (`--related-row-type-color`), never a token (this is workspace DATA). An
   *   UNDECLARED type id, or no stag at all (`itemTypeId: null`), both fall back to the configured
   *   fallback icon/color (D-019) — the row still renders, never an error; this is a load-bearing
   *   fallback in normal operation, not merely a defensive corner case (research.md D-019).
   * - Name: `item.name` verbatim.
   * - Snippet: `item.snippet` verbatim when non-null; `null` -> the snippet node is genuinely
   *   ABSENT (Constitution II, never a placeholder), row still renders.
   * - Chip: `item.chipValue` (D-010: "the `roles.lifecycle` value") fed to `ValueChip` against the
   *   active config's `roles.lifecycle` property id, when non-null; `ValueChip` itself owns the
   *   declared/undeclared-value presentation (colored vs. neutral chip) — never re-implemented
   *   here. `null` -> no chip node.
   * - Date: `item.date` (already ms, converted at the `parse.ts` boundary) via
   *   `formatDateValue(item.date, locale)` — the single house date idiom (design-notes delta 10:
   *   no bespoke no-year formatter) — when non-null; `null` -> the date node is absent.
   *
   * ACCESSIBLE NAME (mirrors `ItemCard.svelte`'s identical convention exactly): the type icon, the
   * `CaretRight` drill-down affordance, the snippet, and the chip+date meta row are all marked
   * `aria-hidden="true"`, kept OUT of the "name from content" computation — so the button's
   * accessible name is `item.name` ALONE, even when the snippet/chip/date carry additional text.
   *
   * Props:
   * - `item`: the related item to render (`RelatedItem`, `$lib/item-detail`).
   * - `cfg`: the active `ResolvedConfig` (narrowed to `status: 'active'`).
   * - `locale`: the active interface locale, injected — drives `formatDateValue` (mirrors
   *   `PropertyValue`'s/`NoteRow`'s identical injected-locale convention; never read from
   *   Paraglide internally).
   * - `onSelect`: invoked with `item.uri` on activation (FR-013); optional — a caller that omits
   *   it still gets a normal, clickable-looking row, just inert on click.
   */
  import { itemTypePresentation } from '$lib/config';
  import type { ResolvedConfig } from '$lib/config';
  import { ValueChip } from '$lib/components/config';
  import { CaretRight, resolveIcon } from '$lib/components/icons';
  import { formatDateValue } from '$lib/item-detail';
  import type { RelatedItem } from '$lib/item-detail';

  let {
    item,
    cfg,
    locale,
    onSelect
  }: {
    item: RelatedItem;
    cfg: ResolvedConfig;
    locale: string;
    onSelect?: (uri: string) => void;
  } = $props();

  const presentation = $derived(
    itemTypePresentation(cfg, item.itemTypeId ?? '')
  );
  const Icon = $derived(resolveIcon(presentation.icon));

  /** The active config's `roles.lifecycle` property id, or `''` when none is configured — a
   *  defensive fallback only (`valueDisplay`/`ValueChip` tolerate any string totally, never
   *  throwing): in practice `item.chipValue` is non-null only when this id IS configured, since
   *  that is the very property the store's `parse.ts` join reads it from (D-010). */
  const lifecyclePropertyId = $derived(cfg.roles.lifecycle?.id ?? '');

  const formattedDate = $derived(
    item.date === null ? null : formatDateValue(item.date, locale)
  );
</script>

<button
  type="button"
  class="related-row"
  data-testid="related-row"
  onclick={() => onSelect?.(item.uri)}
>
  <span class="related-row-name-row">
    <span
      class="related-row-icon"
      data-testid="related-row-icon"
      aria-hidden="true"
      style:--related-row-type-color={presentation.color}
    >
      <Icon size={14} />
    </span>
    <span class="related-row-name" data-testid="related-row-name"
      >{item.name}</span
    >
    <span class="related-row-caret" aria-hidden="true">
      <CaretRight size={13} />
    </span>
  </span>

  {#if item.snippet !== null}
    <span
      class="related-row-snippet"
      data-testid="related-row-snippet"
      aria-hidden="true">{item.snippet}</span
    >
  {/if}

  {#if item.chipValue !== null || formattedDate !== null}
    <span class="related-row-meta" aria-hidden="true">
      {#if item.chipValue !== null}
        <span class="related-row-chip" data-testid="related-row-chip">
          <ValueChip
            {cfg}
            propertyId={lifecyclePropertyId}
            value={item.chipValue}
          />
        </span>
      {/if}
      {#if formattedDate !== null}
        <span class="related-row-date" data-testid="related-row-date"
          >{formattedDate}</span
        >
      {/if}
    </span>
  {/if}
</button>

<style>
  .related-row {
    display: flex;
    flex-direction: column;
    gap: 0.375rem; /* 6px — design-notes "RelatedRow" internals gap */
    width: 100%;
    padding: 0.625rem 0.75rem; /* 10px 12px */
    border: 1px solid var(--color-border-soft);
    border-radius: var(--radius-surface); /* 7px */
    background: var(--color-bg);
    font: inherit;
    text-align: start;
    cursor: pointer;
    transition:
      background 0.1s,
      border-color 0.1s;
  }

  .related-row:hover {
    background: var(--color-hover);
    border-color: var(--color-border);
  }

  .related-row:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .related-row-name-row {
    display: flex;
    align-items: center;
    gap: 0.5rem; /* 8px */
  }

  .related-row-icon {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    color: var(--related-row-type-color);
  }

  .related-row-name {
    flex: 1;
    overflow-wrap: break-word;
    min-width: 0;
    color: var(--color-text);
    font-size: 0.8125rem; /* 13px */
    font-weight: 500;
    line-height: 1.3;
  }

  .related-row-caret {
    display: inline-flex;
    flex-shrink: 0;
    color: var(--color-text-faint);
  }

  .related-row-snippet {
    display: -webkit-box;
    overflow: hidden;
    padding-inline-start: 1.375rem; /* 22px — indented past the icon, design-notes "Snippet" */
    color: var(--color-text-muted);
    font-size: 0.71875rem; /* 11.5px */
    line-height: 1.5;
    -webkit-box-orient: vertical;
    -webkit-line-clamp: 2; /* design-notes "2-line clamp" — display-only, never changes textContent */
    line-clamp: 2;
  }

  .related-row-meta {
    display: flex;
    align-items: center;
    gap: 0.5rem; /* 8px */
    padding-inline-start: 1.375rem; /* 22px — aligns under the name, past the icon */
  }

  .related-row-chip {
    display: inline-flex;
    min-width: 0;
  }

  .related-row-date {
    flex-shrink: 0;
    margin-inline-start: auto;
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.65625rem; /* 10.5px */
  }
</style>
