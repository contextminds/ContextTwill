<script lang="ts">
  /**
   * TableView — the dashboard's table body (feature 005-knowledge-base-dashboard, T021;
   * design-notes.md "Table body"; contracts/dashboard-page.md "Table", FR-016). Renders a real
   * `<table>`: a sticky, mono-uppercase header (name column first, then one column per
   * `columns[]` entry, in the CALLER-supplied order), and one row per `rows[]` entry, also in
   * CALLER order verbatim — grouping is irrelevant to table views, and `rows` already arrives
   * URI-deduplicated from the derivation layer (data-model.md §3.4, D-011); this component
   * neither sorts nor dedupes.
   *
   * Cell rendering is driven by `valueDisplay(cfg, propertyId, rawValue)`, with one branch taken
   * ahead of the kind switch: an absent value renders the literal em dash `—` regardless of
   * datatype; a DATE-VALUED property (`isDateValuedProperty`, FR-016-11) renders via
   * `formatDatePropertyValue` (`../bm-docs/contracts/entity-dates.md` §8) — a `YYYY-MM-DD` string
   * through the locale formatter, `YYYY-MM`/`YYYY-Qn`/`YYYY` verbatim, a numeric value on a
   * declared `timestamp` property as the legacy epoch-ms timestamp it always was, and ANYTHING
   * ELSE verbatim; `kind: 'chip'` composes `ValueChip`; `kind: 'yesNo'` renders the generic
   * `dashboard_value_yes`/`_no` catalog words for the raw wire booleans `'true'`/`'false'`;
   * every other kind renders the raw value verbatim. What the date branch changes versus the old
   * unconditional `Number(rawValue)` parse (research.md D-006) is ORDER: the shape check runs
   * first, so the bare year `'2024'` is no longer coerced into a 1970 instant. The `—` stays
   * reserved for a genuinely missing value — an unrecognized date string is displayed, never
   * suppressed. No item-type id, property id, or value id is ever special-cased (Constitution I)
   * — every mapping reads exclusively from `cfg`/`columns`/`rows`.
   *
   * Props:
   * - `cfg`: the active `ResolvedConfig`.
   * - `columns`: the view's configured column property ids, in config order (may be empty —
   *   renders the name column only).
   * - `rows`: the items to render, one `<tr>` each, CALLER order preserved verbatim.
   * - `selectedItemUri`: the store's current single selection (US3/T043), or `null`/omitted —
   *   optional and backward-compatible with every US1 call site.
   * - `onSelect`: called with a row's `item.uri` on click (US3/T043); optional, same
   *   backward-compatibility rule as `selectedItemUri`.
   *
   * Row click -> selection (US3/T043): clicking anywhere in a row invokes `onSelect(item.uri)` —
   * the WHOLE row is clickable (design-notes "Table body"), so the handler lives on the `<tr>`
   * itself, never on a nested control. Every row also carries an explicit `aria-label={item.name}`
   * (native `row` role supports "name from author" — contracts "Accessibility & i18n": "rows ...
   * with the item name as accessible name" — deliberately NOT left to the row's own broader
   * content-derived name, which would also fold in cell text). The row matching `selectedItemUri`
   * carries `aria-current="true"` (a STATE attribute, same convention as `ItemCard`'s selected
   * treatment and `library/FolderTreeRow.svelte`'s "open" row) plus the `--color-active-bg`
   * background + the same inset accent rail as `ItemCard` (design-notes "Table body" selected,
   * tokens.md).
   *
   * Keyboard equivalent (review fix, WCAG 2.1.1 Level A — a `<tr>` has no native keyboard
   * interaction, unlike `ItemCard`'s real `<button>`): when `onSelect` is given, the row also
   * carries `tabindex="0"` and Enter/Space (`handleRowKeydown`) invoke the exact same
   * `onSelect(item.uri)` the click handler does — Space additionally `preventDefault()`s (stops
   * the page from scrolling, its native behavior); Enter needs no such guard. A table mounted
   * with no `onSelect` (not selectable) gets no `tabindex` at all, so its rows stay out of the tab
   * order — backward-compatible with every US1 call site, mirroring `selectedItemUri`'s own
   * optional-prop convention above. Deliberately KEEPS the native `role="row"` rather than adding
   * `role="button"`: the existing `aria-label`/`aria-current` already supply name+state, and the
   * row stays, structurally, a table row.
   */
  import {
    isDateValuedProperty,
    itemTypePresentation,
    resolveText,
    valueDisplay
  } from '$lib/config';
  import type { ResolvedConfig } from '$lib/config';
  import type { DashboardItem } from '$lib/dashboard';
  import { ValueChip } from '$lib/components/config';
  import { resolveIcon } from '$lib/components/icons';
  import { formatDatePropertyValue } from '$lib/item-detail';
  import { currentLanguage } from '$lib/platform';
  import { getLocale } from '$lib/paraglide/runtime';
  import { m } from '$lib/paraglide/messages';

  let {
    cfg,
    columns,
    rows,
    selectedItemUri = null,
    onSelect
  }: {
    cfg: ResolvedConfig;
    columns: readonly string[];
    rows: readonly DashboardItem[];
    selectedItemUri?: string | null;
    onSelect?: (uri: string) => void;
  } = $props();

  type CellContent =
    | { kind: 'missing' }
    | { kind: 'chip'; value: string }
    | { kind: 'text'; text: string };

  /** A column header's label: the declared property's own `label`, resolved for the active
   *  locale; an undeclared propertyId (defensive; never expected of a validated config) echoes
   *  the raw id verbatim (Constitution I/II "never fabricate"). */
  function headerLabel(propertyId: string): string {
    const property = cfg.propertiesById.get(propertyId);
    return property
      ? resolveText(
          property.label,
          currentLanguage(),
          cfg.defaultInterfaceLocale
        )
      : propertyId;
  }

  /** One cell's render instruction, per `valueDisplay`'s kind (see header doc comment). Total:
   *  every `ValueDisplay.kind` maps to a branch, so this never throws for any configured
   *  datatype. */
  function cellContent(item: DashboardItem, propertyId: string): CellContent {
    const raw = item.values.get(propertyId);
    if (raw === undefined) {
      return { kind: 'missing' };
    }

    const display = valueDisplay(cfg, propertyId, raw);

    // FR-016-11 / entity-dates.md §8 — checked ahead of the kind switch, because a normalized
    // date string's declared datatype is legitimately `string` (§2) and would otherwise fall
    // through to the verbatim `'text'` branch and never be locale-formatted. `kind === 'date'`
    // (declared `datatype: 'timestamp'`) is passed through as "a numeric value here is legacy
    // epoch ms", preserving that path exactly where it already was. The em dash below stays
    // reserved for a genuinely ABSENT value — an unrecognized date string renders verbatim,
    // never as `—` (§8: rendering must never suppress a value it does not recognize).
    if (isDateValuedProperty(cfg, propertyId)) {
      return {
        kind: 'text',
        text: formatDatePropertyValue(raw, getLocale(), display.kind === 'date')
      };
    }

    switch (display.kind) {
      case 'chip':
        return { kind: 'chip', value: raw };
      case 'yesNo':
        return {
          kind: 'text',
          // Case-insensitive: the backend stores booleans capitalized ("True"/"False").
          text:
            raw.toLowerCase() === 'true'
              ? m.dashboard_value_yes()
              : m.dashboard_value_no()
        };
      default:
        return { kind: 'text', text: raw };
    }
  }

  /** The row's keyboard equivalent to its own click handler (review fix, WCAG 2.1.1) — Enter or
   *  Space invokes the identical `onSelect?.(uri)` call the `onclick` handler makes; Space also
   *  `preventDefault()`s so the browser doesn't scroll the page (its native behavior on a
   *  focusable element), matching real-`<button>` Space semantics. Any other key is a no-op. */
  function handleRowKeydown(event: KeyboardEvent, uri: string): void {
    if (event.key === 'Enter') {
      onSelect?.(uri);
    } else if (event.key === ' ') {
      event.preventDefault();
      onSelect?.(uri);
    }
  }
</script>

<div class="table-scroll">
  <table class="table-view" data-testid="table-view">
    <thead data-testid="table-view-head">
      <tr>
        <th
          class="head-cell head-cell-name"
          data-testid="table-view-header-name"
          >{m.dashboard_table_name_column()}</th
        >
        {#each columns as propertyId (propertyId)}
          <th class="head-cell" data-testid={`table-view-header-${propertyId}`}
            >{headerLabel(propertyId)}</th
          >
        {/each}
      </tr>
    </thead>
    <tbody data-testid="table-view-body">
      {#each rows as item (item.uri)}
        {@const presentation = itemTypePresentation(cfg, item.itemTypeIds[0])}
        {@const Icon = resolveIcon(presentation.icon)}
        {@const isSelected = item.uri === selectedItemUri}
        <tr
          class="row"
          class:selected={isSelected}
          data-testid="table-view-row"
          aria-current={isSelected ? 'true' : undefined}
          aria-label={item.name}
          tabindex={onSelect ? 0 : undefined}
          onclick={() => onSelect?.(item.uri)}
          onkeydown={(event) => handleRowKeydown(event, item.uri)}
        >
          <td class="cell cell-name" data-testid="table-view-cell-name">
            <span class="name-inner">
              <span
                class="row-icon"
                data-testid="table-view-row-icon"
                aria-hidden="true"
                style:--table-row-type-color={presentation.color}
              >
                <Icon size={15} />
              </span>
              <span class="row-name" data-testid="table-view-row-name"
                >{item.name}</span
              >
            </span>
          </td>
          {#each columns as propertyId (propertyId)}
            {@const content = cellContent(item, propertyId)}
            <td class="cell" data-testid={`table-view-cell-${propertyId}`}
              >{#if content.kind === 'chip'}<ValueChip
                  {cfg}
                  {propertyId}
                  value={content.value}
                />{:else if content.kind === 'text'}{content.text}{:else}—{/if}</td
            >
          {/each}
        </tr>
      {/each}
    </tbody>
  </table>
</div>

<style>
  .table-scroll {
    flex: 1;
    min-height: 0;
    overflow: auto;
  }

  .table-view {
    width: 100%;
    border-collapse: collapse;
  }

  .head-cell {
    position: sticky;
    top: 0;
    z-index: 1;
    padding: 0.5625rem 1.125rem; /* 9px 18px */
    background: var(--color-bg);
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.625rem; /* 10px */
    letter-spacing: 0.08em;
    text-align: start;
    text-transform: uppercase;
    white-space: nowrap;
  }

  .head-cell-name {
    min-width: 15rem; /* 240px */
  }

  .cell {
    min-width: 7.5rem; /* 120px */
    padding: 0.6875rem 1.125rem; /* 11px 18px */
    border-bottom: 1px solid var(--color-border-soft);
    color: var(--color-text-muted);
    font-size: 0.78125rem; /* 12.5px */
    text-align: start;
  }

  .cell-name {
    min-width: 15rem; /* 240px */
  }

  .row:hover {
    background: var(--color-hover);
    cursor: pointer;
  }

  .row.selected {
    background: var(--color-active-bg);
    box-shadow: inset 2px 0 0 0 var(--color-accent); /* design-notes "Table body" selected rail */
  }

  .name-inner {
    display: flex;
    align-items: center;
    gap: 0.5rem;
    min-width: 0;
  }

  .row-icon {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    color: var(--table-row-type-color);
  }

  .row-name {
    overflow: hidden;
    color: var(--color-text);
    font-size: 0.84375rem; /* 13.5px */
    font-weight: 500;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
</style>
