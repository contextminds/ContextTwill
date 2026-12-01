<script lang="ts">
  /**
   * RelatedTypeFilter — the related-items section's item-type filter: a pill button (mounted in
   * the section header by a later task's `RelatedItems.svelte`) plus the checkbox dropdown it
   * opens (openspec change `related-items-filter-and-lazy-load`, Task 9;
   * `.superpowers/sdd/plan/task-9-brief.md`; tasks.md 7.2/7.7).
   *
   * A pure controlled leaf, mirroring `FilterControl.svelte`'s established shape for the
   * IDENTICAL kind of problem (a trigger + checkbox popover): `selection`/`options`/`counts`/
   * `exact` are all caller-owned (`$lib/item-detail`'s `typeOptions`/`typeCounts`/
   * `countsAreExact`, called by the CALLER, never by this component — this component only
   * consumes their already-derived output) and every edit fires `onChange` with a brand-new
   * value, never a mutation of the given `selection`.
   *
   * LAYOUT/APPEARANCE: translated from the prototype's `RelatedSection` type-filter block
   * (`design-examples/figma-make-prototype-source/src/app/components/DetailPanel.tsx`,
   * `pillBtn`/`dropdownCard`/`ghostSm` + the type-filter JSX) — read and translated, never
   * ported. Two DELIBERATE departures from the prototype, both required by this task's own
   * brief/tasks.md 7.7, not a fidelity gap:
   *   1. The prototype's checkbox rows are `onClick`-handled `<div>`s with a hand-drawn SVG
   *      checkmark; this component uses a real `<label>`-wrapped `<input type="checkbox">` per
   *      row (FR-027).
   *   2. The prototype hardcodes `Type: ` as a JSX string literal prefix for every branch of the
   *      pill label, INCLUDING the single-selected-type branch (`Type: Decisions`). This
   *      component's single-selected-type branch renders the resolved plural name BARE, with NO
   *      "Type: " framing — the brief is explicit ("NOT a catalog string... intentionally no
   *      catalog key for it"): the `filter_all`/`filter_count` catalog strings already carry
   *      their own "Type: " framing, but concatenating that same English fragment onto a
   *      workspace's own configured vocabulary would be exactly the hardcoded-English case the
   *      project's message-catalog rule forbids. Also unported: `weight={isFiltered ? "fill" :
   *      "regular"}` on the funnel glyph — this icon directory vendors ONLY Phosphor's "regular"
   *      weight (`ATTRIBUTION.md`), so the active/inactive contrast is carried by the pill's own
   *      color change instead (`.filter-pill-active`), which the icon inherits via
   *      `currentColor`.
   *
   * Token translation (prototype `--tw-*` -> house `--color-*`, per this task's brief and the
   * feature's own `specs/006-item-detail-sidebar/design/tokens.md`): `--tw-panel` ->
   * `--color-surface`, `--tw-border`/`--tw-border-soft` -> `--color-border`/`--color-border-soft`,
   * `--tw-text` -> `--color-text`, `--tw-text-dim` -> `--color-text-muted` (tokens.md row 23),
   * `--tw-text-faint` -> `--color-text-faint`, `--tw-hover` -> `--color-hover`, `--tw-accent*` ->
   * `--color-accent*`.
   *
   * Props:
   * - `options`: `typeOptions()` output — every type id to render a row for, in order.
   * - `counts`: `typeCounts()` output — per-id counts from the (possibly partial) baseline.
   * - `exact`: `countsAreExact()` output — when false, every count is a lower bound (`{n}+`,
   *   FR-026).
   * - `selection`: the active filter; `null` means unfiltered ("all"). The template's "effective
   *   checked set" is `selection ?? new Set(options)` — mirrors the prototype's own `activeTypes
   *   = selectedTypes ?? new Set(allTypeIds)`.
   * - `cfg`: the active `ResolvedConfig` — source of each option's icon/color/plural name.
   * - `locale`: the active interface locale, injected (mirrors every sibling item-detail
   *   component's identical convention) — drives `resolveText(...displayNamePlural, locale, ...)`.
   * - `onChange`: fired with the new selection on every edit (checkbox toggle, "Select all",
   *   "Clear"). NORMALIZED: when every entry in `options` ends up selected, this emits `null`
   *   rather than a full Set ("all is not a filter" — the brief: keeps the unfiltered request
   *   byte-identical to today's so the baseline response can be reused instead of re-fetched).
   * - `onOpen`: fires EVERY time the dropdown opens (final-review finding 4 — WAS "the first time
   *   only" through feature `related-items-filter-and-lazy-load`'s Task 9; a one-shot `onOpen`
   *   left a transient baseline failure permanently stuck, since nothing else ever re-asked
   *   `context.loadRelatedBaseline()` — the seam this threads down to as `onFilterOpen` — to
   *   retry). Staying cheap once a baseline has actually resolved is `loadRelatedBaseline()`'s OWN
   *   job (it no-ops once its `baseline` has left `idle`/`error`), never this component's.
   *
   * "Select all" vs. "Clear" (read carefully — easy to misread from the names alone): "Select
   * all" calls `onChange(null)` (mirrors the prototype's own `clearFilters` wiring on its
   * "Select all" button, DetailPanel.tsx — removing the filter entirely has the same effect as
   * checking every box, and normalizing to `null` is what keeps the request byte-identical to
   * unfiltered). "Clear" calls `onChange(new Set())` — a real, distinct "filtered to nothing"
   * state (prototype: `setSelectedTypes(new Set())`), never `null`.
   *
   * The reusable `Popup` owns viewport-aware placement, outside-click handling, programmatic
   * control, and capture-phase Escape handling. The pill remains a real expanded-state trigger,
   * and every option remains a label-wrapped native checkbox.
   */
  import { itemTypePresentation, resolveText } from '$lib/config';
  import type { ResolvedConfig } from '$lib/config';
  import Popup from '$lib/components/common/Popup.svelte';
  import { CaretDown, Check, Funnel, resolveIcon } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';

  let {
    options,
    counts,
    exact,
    selection,
    cfg,
    locale,
    onChange,
    onOpen
  }: {
    options: readonly string[];
    counts: ReadonlyMap<string, number>;
    exact: boolean;
    selection: ReadonlySet<string> | null;
    cfg: ResolvedConfig;
    locale: string;
    onChange: (next: ReadonlySet<string> | null) => void;
    onOpen: () => void;
  } = $props();

  let open = $state(false);
  let triggerEl: HTMLButtonElement | undefined = $state();

  const isFiltered = $derived(selection !== null);
  /** Every option counts as "checked" when unfiltered — mirrors the prototype's own `activeTypes
   *  = selectedTypes ?? new Set(allTypeIds)`. Re-derived (not mutated) so a toggle never touches
   *  the caller's own `selection` in place. */
  const activeSet = $derived(selection ?? new Set(options));

  /** The single selected id when exactly one is selected, else `null` — split out of `pillLabel`
   *  so the `[...selection]` spread happens at most once. */
  const singleSelectedId = $derived(
    selection !== null && selection.size === 1 ? [...selection][0] : null
  );

  /** Pill label: unfiltered -> the catalog's
   *  whole "Type: All" string; exactly one selected -> the BARE resolved plural name, no catalog
   *  wrapper (see the docblock above — deliberate, not an omission); an empty selection ->
   *  "Type: None"; every other case -> the catalog's whole "Type: {count}" string. An undeclared
   *  single id (never expected from real `typeOptions()` output) falls back to the raw id itself
   *  via `resolveText`'s own plain-string passthrough. */
  const pillLabel = $derived(
    selection === null
      ? m.item_detail_related_filter_all()
      : selection.size === 0
        ? m.item_detail_related_filter_none()
        : singleSelectedId !== null
          ? resolveText(
              cfg.itemTypesById.get(singleSelectedId)?.displayNamePlural ??
                singleSelectedId,
              locale,
              cfg.defaultInterfaceLocale
            )
          : m.item_detail_related_filter_count({ count: selection.size })
  );

  /** Emits the new selection, normalizing "every OFFERED option checked" to `null` ("all is not
   *  a filter" — the brief). Checked via `.every()`, not a size comparison, mirroring
   *  `resolveInitialSelection` (`related-window.ts`) exactly: a bare-length check is only sound
   *  when `options` carries no duplicate id — true in practice (`typeOptions()`'s own
   *  de-duplication) but not a contract worth re-assuming here. */
  function emit(next: ReadonlySet<string>): void {
    const isEveryOptionSelected = options.every((id) => next.has(id));
    onChange(isEveryOptionSelected ? null : next);
  }

  function toggleOption(id: string): void {
    // A throwaway builder handed straight to `emit`/`onChange` and discarded — never read back
    // reactively by this component, so a SvelteSet would add reactivity this local variable
    // never needs (mirrors FilterControl.svelte's identical `toggleOption`).
    // eslint-disable-next-line svelte/prefer-svelte-reactivity
    const next = new Set(activeSet);
    if (next.has(id)) {
      next.delete(id);
    } else {
      next.add(id);
    }
    emit(next);
  }

  /** "Select all" — mirrors the prototype's own `clearFilters` wiring on this exact button (read
   *  the docblock above before "fixing" this to build a full Set instead). */
  function selectAll(): void {
    onChange(null);
  }

  /** "Clear" — a real, distinct "filtered to nothing" state; never `null`. */
  function clearAll(): void {
    onChange(new Set());
  }
</script>

<div class="related-type-filter" data-testid="related-type-filter">
  <button
    type="button"
    class="filter-pill"
    class:filter-pill-active={isFiltered}
    data-testid="related-filter-pill"
    aria-haspopup="true"
    aria-expanded={open}
    bind:this={triggerEl}
  >
    <Funnel size={11} aria-hidden="true" />
    <span class="filter-pill-label">{pillLabel}</span>
    <CaretDown size={10} aria-hidden="true" />
  </button>

  <Popup
    anchor={triggerEl}
    bind:open
    width="13.125rem"
    role="group"
    ariaLabel={m.item_detail_related_filter_title()}
    testId="related-filter-dropdown"
    {onOpen}
  >
    <div class="filter-dropdown">
      <div class="filter-dropdown-header">
        <span class="filter-dropdown-title"
          >{m.item_detail_related_filter_title()}</span
        >
        <div class="filter-dropdown-actions">
          <button
            type="button"
            class="filter-dropdown-action"
            data-testid="related-filter-select-all"
            onclick={selectAll}
            >{m.item_detail_related_filter_select_all()}</button
          >
          <button
            type="button"
            class="filter-dropdown-action"
            data-testid="related-filter-clear"
            onclick={clearAll}>{m.item_detail_related_filter_clear()}</button
          >
        </div>
      </div>

      <div class="filter-dropdown-options">
        {#each options as id (id)}
          {@const presentation = itemTypePresentation(cfg, id)}
          {@const Icon = resolveIcon(presentation.icon, cfg.fallback.icon)}
          {@const itemType = cfg.itemTypesById.get(id)}
          {@const optionLabel = itemType
            ? resolveText(
                itemType.displayNamePlural,
                locale,
                cfg.defaultInterfaceLocale
              )
            : id}
          {@const n = counts.get(id) ?? 0}
          {@const displayCount = exact ? String(n) : `${n}+`}
          <label
            class="filter-option"
            data-testid={`related-filter-option-${id}`}
          >
            <input
              type="checkbox"
              class="filter-option-checkbox"
              checked={activeSet.has(id)}
              onchange={() => toggleOption(id)}
            />
            <span
              class="filter-option-checkmark"
              class:checked={activeSet.has(id)}
              aria-hidden="true"
            >
              {#if activeSet.has(id)}
                <Check size={9} />
              {/if}
            </span>
            <span
              class="filter-option-icon"
              data-testid="related-filter-option-icon"
              aria-hidden="true"
              style:--filter-option-color={presentation.color}
            >
              <Icon size={13} />
            </span>
            <span class="filter-option-label">{optionLabel}</span>
            <span class="filter-option-count">{displayCount}</span>
          </label>
        {/each}
      </div>
    </div>
  </Popup>
</div>

<style>
  .related-type-filter {
    position: relative;
    display: inline-flex;
    align-items: center;
  }

  /* Pill — translated from the prototype's `pillBtn(active)` helper. */
  .filter-pill {
    display: inline-flex;
    align-items: center;
    gap: 0.3125rem; /* 5px */
    padding: 0.1875rem 0.5rem; /* 3px 8px */
    min-height: 1.4375rem;
    border: 1px solid var(--color-border);
    border-radius: 999px; /* pill — local, matches FilterControl.svelte's badge idiom */
    background: var(--color-surface);
    color: var(--color-text-muted); /* --tw-text-dim, tokens.md row 23 */
    font: inherit;
    font-size: 0.6875rem; /* 11px */
    font-weight: 500;
    white-space: nowrap;
    cursor: pointer;
    transition:
      background 0.1s,
      border-color 0.1s,
      color 0.1s;
  }

  .filter-pill:hover {
    background: var(--color-hover);
  }

  .filter-pill:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .filter-pill-active {
    border-color: var(--color-accent-line);
    background: var(--color-accent-soft);
    color: var(--color-accent);
  }

  .filter-pill-active:hover {
    background: var(--color-accent-soft);
  }

  .filter-dropdown {
    overflow: hidden;
  }

  .filter-dropdown-header {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 0.5rem;
    padding: 0.625rem 0.75rem 0.5rem; /* 10px 12px 8px */
    border-bottom: 1px solid var(--color-border-soft);
  }

  .filter-dropdown-title {
    flex: 1;
    min-width: 4.5rem; /* 72px */
    overflow-wrap: break-word;
    color: var(--color-text);
    font-size: 0.71875rem; /* 11.5px */
    font-weight: 600;
  }

  /* Groups "Select all" + "Clear" into one flex child of `.filter-dropdown-header` — see the
     block comment above for why this, not two loose siblings, is what keeps them together when
     the header wraps. */
  .filter-dropdown-actions {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    gap: 0.5rem;
  }

  .filter-dropdown-action {
    flex-shrink: 0;
    min-height: 0;
    padding: 0;
    border: none;
    background: none;
    color: var(--color-accent);
    font: inherit;
    font-size: 0.6875rem; /* 11px */
    font-weight: 500;
    cursor: pointer;
  }

  .filter-dropdown-action:hover {
    text-decoration: underline;
  }

  .filter-dropdown-action:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
    border-radius: var(--radius-control);
  }

  .filter-dropdown-options {
    max-height: 16rem;
    overflow-y: auto;
    padding: 0.375rem 0; /* 6px 0 */
  }

  .filter-option {
    position: relative;
    display: flex;
    align-items: center;
    gap: 0.5625rem; /* 9px */
    padding: 0.4375rem 0.75rem; /* 7px 12px */
    cursor: pointer;
  }

  .filter-option:hover {
    background: var(--color-hover);
  }

  .filter-option-checkbox {
    position: absolute;
    z-index: 1;
    top: 50%;
    left: 0.75rem;
    width: 0.9375rem;
    height: 0.9375rem;
    margin: 0;
    opacity: 0;
    cursor: pointer;
    transform: translateY(-50%);
  }

  .filter-option-checkmark {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    width: 0.9375rem;
    height: 0.9375rem;
    border: 1.5px solid var(--color-border);
    border-radius: 0.25rem;
    color: var(--color-accent-contrast);
    transition:
      background 0.1s,
      border-color 0.1s;
  }

  .filter-option-checkmark.checked {
    border-color: var(--color-accent);
    background: var(--color-accent);
  }

  .filter-option-checkbox:focus-visible + .filter-option-checkmark {
    box-shadow: var(--focus-ring-accent);
  }

  .filter-option-icon {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    color: var(--filter-option-color);
  }

  .filter-option-label {
    flex: 1;
    overflow-wrap: break-word;
    min-width: 0;
    color: var(--color-text);
    font-size: 0.78125rem; /* 12.5px */
    font-weight: 500;
  }

  .filter-option-count {
    flex-shrink: 0;
    color: var(--color-text-faint);
    font-family: var(--font-mono);
    font-size: 0.6875rem; /* 11px */
  }
</style>
