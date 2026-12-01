<script lang="ts">
  /**
   * ItemCard — one knowledge-base item rendered as a kanban card (feature
   * 005-knowledge-base-dashboard, T020; design-notes.md "Kanban body" > "Card";
   * contracts/dashboard-page.md "Kanban" > "Cards", FR-008). A real `<button>` so it is
   * independently focusable/activatable (a11y). Clicking anywhere inside the button invokes
   * `onSelect(item.uri)` (US3/T043) when supplied; the selected card carries `aria-current="true"`
   * plus a real accent border + `inset 2px 0 0 var(--color-accent)` left rail (design-notes.md
   * "Card" selected, tokens.md "selected-card rail").
   *
   * Content, top to bottom: an icon+name row (the item's PRIMARY type — `item.itemTypeIds[0]`,
   * the simplest deterministic choice, independent of which grouping the card is rendered
   * under — resolved via `itemTypePresentation`/`resolveIcon`, tinted in the type's color; the
   * name itself is clamped to three wrapped lines, T048 — CSS-only, `item.name` stays verbatim
   * in the DOM); an optional 2-line-clamped summary (`cfg.roles.summary`'s value on this item,
   * when present); when `cardLayout` is non-null, a meta row with a `ValueChip` for
   * `cardLayout.chipPropertyId` (rendered UNCONDITIONALLY — ValueChip itself suppresses when the
   * item has no value, research D-009) and a date for `cardLayout.datePropertyId` (an inherent
   * `createdAt`/`lastModified` id reads the item's OWN timestamp as a locale date, bypassing
   * `values` entirely — research D-016; a DATE-VALUED declared property renders per FR-016-11 /
   * entity-dates.md §8, every other declared property renders its raw value verbatim). A
   * `null` `cardLayout` renders icon+name+summary only (research D-004). Every value lookup here
   * is total: an absent value renders nothing, never a placeholder or an error (Constitution II).
   *
   * Props:
   * - `cfg`: the active `ResolvedConfig`.
   * - `item`: the `DashboardItem` to render.
   * - `cardLayout`: the active view's resolved card layout, or `null`.
   * - `selected`: is THIS card the open item (US3/T043)? Default `false` — optional and
   *   backward-compatible, so every US1 call site that omits it keeps working unmodified.
   * - `onSelect`: called with `item.uri` on click (US3/T043); optional — an omitted `onSelect`
   *   still renders a normal, clickable-looking card, just inert on click.
   *
   * a11y: the button's accessible name is `item.name` alone (contracts "Accessibility & i18n" —
   * cards are named by the item) — the icon, summary, and meta row are supplementary visual
   * content marked `aria-hidden`, kept OUT of the "name from content" computation rather than
   * overridden with a separate `aria-label`. `aria-current` (US3) is a STATE attribute, not a
   * naming one, so it never joins that computation — the accessible name stays `item.name` ALONE
   * even when selected (decisions-log.md T019-T024).
   */
  import {
    isDateValuedProperty,
    itemTypePresentation,
    valueDisplay
  } from '$lib/config';
  import type { ResolvedCardLayout, ResolvedConfig } from '$lib/config';
  import type { DashboardItem } from '$lib/dashboard';
  import { ValueChip } from '$lib/components/config';
  import { resolveIcon } from '$lib/components/icons';
  import { formatDatePropertyValue, formatDateValue } from '$lib/item-detail';
  import { getLocale } from '$lib/paraglide/runtime';

  let {
    cfg,
    item,
    cardLayout,
    selected = false,
    onSelect
  }: {
    cfg: ResolvedConfig;
    item: DashboardItem;
    cardLayout: ResolvedCardLayout | null;
    selected?: boolean;
    onSelect?: (uri: string) => void;
  } = $props();

  const presentation = $derived(itemTypePresentation(cfg, item.itemTypeIds[0]));
  const Icon = $derived(resolveIcon(presentation.icon));

  const summaryText = $derived.by((): string | null => {
    const summaryId = cfg.roles.summary?.id;
    if (!summaryId) {
      return null;
    }
    return item.values.get(summaryId) ?? null;
  });

  /**
   * The card's date node text, or `null` when no date should render (research D-011/D-016;
   * FR-016-11). Three branches:
   *
   * 1. An inherent `createdAt`/`lastModified` id bypasses `values` and formats the item's OWN
   *    timestamp field — a NUMBER of ms, the one date on a card that is still numeric — through
   *    `formatDateValue` (`$lib/item-detail`), which is the house
   *    `Intl.DateTimeFormat(locale, { dateStyle: 'medium' })` idiom. `null` on the item -> no
   *    date node.
   * 2. A DATE-VALUED declared property (`isDateValuedProperty`) renders through
   *    `formatDatePropertyValue` (`entity-dates.md` §8): one of the four normalized shapes
   *    formats (`YYYY-MM-DD`) or renders verbatim (`YYYY-MM`/`YYYY-Qn`/`YYYY`); a numeric value
   *    on a declared `timestamp` property keeps its legacy epoch-ms rendering; ANYTHING ELSE
   *    renders verbatim. The shape check runs BEFORE the numeric one, which is what stops the
   *    pre-FR-016-11 `Number(raw)` trap from turning the bare year `'2024'` into a 1970 instant.
   *    Nothing is ever suppressed for being unrecognized — the vague free-form values
   *    `refersToTime`/`dueDate`/… deliberately carry stay visible.
   * 3. Any other declared property renders its raw stored value verbatim (unchanged).
   *
   * A `null` `cardLayout`, or no stored value at all, both -> `null`.
   */
  const dateText = $derived.by((): string | null => {
    if (!cardLayout) {
      return null;
    }

    const { datePropertyId } = cardLayout;

    if (datePropertyId === 'createdAt' || datePropertyId === 'lastModified') {
      const ms = item[datePropertyId];
      return ms === null ? null : formatDateValue(ms, getLocale());
    }

    const raw = item.values.get(datePropertyId);
    if (raw === undefined) {
      return null;
    }

    if (isDateValuedProperty(cfg, datePropertyId)) {
      return formatDatePropertyValue(
        raw,
        getLocale(),
        valueDisplay(cfg, datePropertyId, raw).kind === 'date'
      );
    }

    return raw;
  });
</script>

<button
  type="button"
  class="item-card"
  class:selected
  data-testid="item-card"
  aria-current={selected ? 'true' : undefined}
  onclick={() => onSelect?.(item.uri)}
>
  <span class="card-header">
    <span
      class="card-icon"
      data-testid="item-card-icon"
      aria-hidden="true"
      style:--item-card-type-color={presentation.color}
    >
      <Icon size={15} />
    </span>
    <span class="card-name" data-testid="item-card-name">{item.name}</span>
  </span>

  {#if summaryText}
    <span
      class="card-summary"
      data-testid="item-card-summary"
      aria-hidden="true"
    >
      {summaryText}
    </span>
  {/if}

  {#if cardLayout}
    <span class="card-meta" aria-hidden="true">
      <ValueChip
        {cfg}
        propertyId={cardLayout.chipPropertyId}
        value={item.values.get(cardLayout.chipPropertyId)}
      />
      {#if dateText}
        <span class="card-date" data-testid="item-card-date">{dateText}</span>
      {/if}
    </span>
  {/if}
</button>

<style>
  .item-card {
    display: flex;
    flex-direction: column;
    gap: 0.4375rem; /* 7px — design-notes "Card" content column gap */
    width: 100%;
    padding: 0.6875rem 0.75rem; /* 11px 12px */
    border: 1px solid var(--color-border);
    border-radius: var(--radius-surface); /* 7px */
    background: var(--color-surface);
    font: inherit;
    text-align: start;
    cursor: pointer;
  }

  .item-card:hover {
    background: var(--color-hover);
  }

  .item-card.selected {
    border-color: var(--color-accent);
    box-shadow: inset 2px 0 0 0 var(--color-accent); /* design-notes "Card" selected left rail */
  }

  .item-card:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .card-header {
    display: flex;
    align-items: flex-start; /* T048: keep the type icon top-aligned against a 2-/3-line name */
    gap: 0.5rem;
  }

  .card-icon {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    color: var(--item-card-type-color);
  }

  .card-name {
    /* T048 (convergence): 3-line clamp — FR-008/design-notes qualify only the summary as
       single-line/truncated; the name itself wraps up to three lines instead. */
    display: -webkit-box;
    overflow: hidden;
    -webkit-box-orient: vertical;
    -webkit-line-clamp: 3;
    line-clamp: 3;
    flex: 1;
    min-width: 0;
    color: var(--color-text);
    font-size: 0.8125rem; /* 13px */
    font-weight: 500;
    line-height: 1.35;
    overflow-wrap: anywhere;
  }

  .card-summary {
    display: -webkit-box;
    overflow: hidden;
    -webkit-box-orient: vertical;
    -webkit-line-clamp: 2;
    line-clamp: 2;
    color: var(--color-text-muted);
    font-size: 0.71875rem; /* 11.5px */
    line-height: 1.5;
  }

  .card-meta {
    display: flex;
    align-items: center;
    gap: 0.5rem;
  }

  .card-date {
    flex-shrink: 0;
    margin-inline-start: auto;
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.65625rem; /* 10.5px */
  }
</style>
