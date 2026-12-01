<script lang="ts">
  /**
   * FilterControl — one generic filter-row control for a single `view.filters[]` entry
   * (feature 005-knowledge-base-dashboard, T035; design-notes.md "Controls row" > "Filter
   * switches" + delta 4 "Generic filter controls the prototype lacks"; contracts/dashboard-
   * page.md "Controls row"; research.md D-008). Renders exactly one of five control shapes,
   * chosen by `filter.control` plus the D-008 lifecycle-role special case:
   * - `toggle` -> an iOS-style switch.
   * - `multiSelect` (non-lifecycle) -> a checkbox popover of the property's declared values,
   *   with a count badge once the checked set differs from its default.
   * - `select` -> a value dropdown with an "all" sentinel option.
   * - `dateRange` -> two labeled date inputs (`from`/`to`).
   * - `multiSelect` whose `propertyId` IS `cfg.roles.lifecycle`'s id renders as a SINGLE
   *   "history" switch instead of the popover — OFF = the filter's configured default
   *   selection, ON = every declared value. Keyed on the property BEING the lifecycle ROLE
   *   (`cfg.roles.lifecycle?.id === filter.propertyId`), never a hardcoded property or value
   *   id (Constitution I).
   *
   * A pure controlled leaf: `value` is caller-owned (this component neither reads nor
   * initializes it from `filter.default` — that is `context.svelte.ts`'s job) and every edit
   * fires `onChange` with a brand-new value — multiSelect/dateRange edits never mutate the
   * given `value` in place. Defensive only: an absent/`undefined` `value` (a caller bug in
   * practice, since the store always seeds one per `view.filters[]` entry) still renders a
   * safe per-control default rather than throwing — toggle off, every declared value checked,
   * the "all" sentinel, or an unbounded date range.
   *
   * Props:
   * - `cfg`: the active `ResolvedConfig` — source of the filter's declared property/values
   *   (`cfg.propertiesById`) and the D-008 role key (`cfg.roles.lifecycle`).
   * - `filter`: the view's `ResolvedFilter` entry (`propertyId`, `control`, optional
   *   `label`/`default`).
   * - `value`: the filter's current value (data-model.md §3.2 `FilterValue`); see "Defensive
   *   only" above for the `undefined` case (widened past the data-model's own `FilterValue`
   *   for exactly that reason).
   * - `onChange`: fired with the new value on every user edit.
   *
   * a11y: toggle/history are real `<button role="switch" aria-checked>`s named (from content)
   * by the resolved filter label; the multiSelect trigger is an `aria-haspopup`/
   * `aria-expanded` button whose popover is `role="group"` with one `<label>`-wrapped
   * checkbox per declared value (closes on outside click / Escape, restoring focus to the
   * trigger — not pinned by contract, added for usability parity with this codebase's other
   * disclosure popovers, e.g. `ShellSidebar`'s `WorkspaceSwitcher`); `select`/`dateRange` use
   * native controls with a distinct `aria-label` each. Every control kind is independently
   * reachable via `getByRole` (contracts "Accessibility & i18n").
   */
  import { flushSync } from 'svelte';
  import { resolveText } from '$lib/config';
  import type { ResolvedConfig, ResolvedFilter } from '$lib/config';
  import type { FilterValue } from '$lib/dashboard';
  import { currentLanguage } from '$lib/platform';
  import { m } from '$lib/paraglide/messages';

  let {
    cfg,
    filter,
    value,
    onChange
  }: {
    cfg: ResolvedConfig;
    filter: ResolvedFilter;
    value: FilterValue | undefined;
    onChange: (value: FilterValue) => void;
  } = $props();

  let open = $state(false);
  let triggerEl: HTMLButtonElement | undefined = $state();
  let popoverEl: HTMLDivElement | undefined = $state();

  const property = $derived(cfg.propertiesById.get(filter.propertyId));
  const declaredValues = $derived(property?.values ?? []);
  const declaredValueIds = $derived(declaredValues.map((v) => v.id));

  /** D-008: keyed on the property BEING the lifecycle role, never a hardcoded id. */
  const isLifecycleRole = $derived(
    cfg.roles.lifecycle?.id === filter.propertyId
  );
  const effectiveControl = $derived(
    filter.control === 'multiSelect' && isLifecycleRole
      ? 'history'
      : filter.control
  );
  const isSwitchControl = $derived(
    effectiveControl === 'toggle' || effectiveControl === 'history'
  );

  /** `filter.label` wins, falling back to the property's own label (contracts "Filter
   *  controls"), falling back defensively to the raw propertyId if even the property lookup
   *  fails (never expected of a validated document). */
  const label = $derived(
    resolveText(
      filter.label ?? property?.label ?? filter.propertyId,
      currentLanguage(),
      cfg.defaultInterfaceLocale
    )
  );

  function isFilterSet(v: FilterValue | undefined): v is ReadonlySet<string> {
    return v instanceof Set;
  }

  function isDateRangeValue(
    v: FilterValue | undefined
  ): v is { readonly from: string | null; readonly to: string | null } {
    return (
      v !== null &&
      v !== undefined &&
      typeof v === 'object' &&
      !(v instanceof Set) &&
      'from' in v
    );
  }

  function setsEqual(a: ReadonlySet<string>, b: ReadonlySet<string>): boolean {
    if (a.size !== b.size) {
      return false;
    }
    for (const id of a) {
      if (!b.has(id)) {
        return false;
      }
    }
    return true;
  }

  const toggleOn = $derived(typeof value === 'boolean' ? value : false);
  const selectedSet = $derived(
    isFilterSet(value) ? value : new Set(declaredValueIds)
  );
  const selectedValue = $derived(typeof value === 'string' ? value : null);
  const dateValue = $derived(
    isDateRangeValue(value) ? value : { from: null, to: null }
  );

  /** D-008 "default set": `filter.default` as a Set when declared, else every declared value
   *  id. Doubles as the multiSelect badge's comparison target AND the history switch's OFF
   *  value. */
  const defaultSet = $derived(
    Array.isArray(filter.default)
      ? new Set(filter.default as string[])
      : new Set(declaredValueIds)
  );
  const allValuesSet = $derived(new Set(declaredValueIds));

  const historyOn = $derived(setsEqual(selectedSet, allValuesSet));
  /** `null` suppresses the badge (selection at default); otherwise the CHECKED count. */
  const badgeCount = $derived(
    setsEqual(selectedSet, defaultSet) ? null : selectedSet.size
  );

  const switchChecked = $derived(
    effectiveControl === 'history' ? historyOn : toggleOn
  );
  const switchTestId = $derived(
    effectiveControl === 'history'
      ? 'filter-control-history-switch'
      : 'filter-control-switch'
  );

  function handleSwitchClick(): void {
    if (effectiveControl === 'history') {
      onChange(historyOn ? defaultSet : allValuesSet);
    } else {
      onChange(!toggleOn);
    }
  }

  function toggleOption(id: string): void {
    // `next` is a throwaway builder handed straight to onChange and discarded; it is never
    // read back reactively by this component, so a SvelteSet would add reactivity this local
    // variable never needs.
    // eslint-disable-next-line svelte/prefer-svelte-reactivity
    const next = new Set(selectedSet);
    if (next.has(id)) {
      next.delete(id);
    } else {
      next.add(id);
    }
    onChange(next);
  }

  /**
   * Toggles the multiSelect popover. Wrapped in `flushSync` (imported from `svelte`) — a
   * state write from a plain DOM event handler otherwise batches its effect to the next
   * microtask, so a caller that synchronously inspects the DOM immediately after dispatching
   * the click (no `await`/tick) would still see the PRE-click render; `flushSync` forces the
   * resulting `{#if open}` block to commit before this handler returns.
   */
  function toggleTrigger(): void {
    flushSync(() => {
      open = !open;
    });
  }

  function closePopover(refocus: boolean): void {
    flushSync(() => {
      open = false;
    });
    if (refocus) {
      triggerEl?.focus();
    }
  }

  function handleDocumentPointerDown(event: PointerEvent): void {
    if (!open) {
      return;
    }
    const target = event.target as Node | null;
    if (
      target &&
      (triggerEl?.contains(target) || popoverEl?.contains(target))
    ) {
      return;
    }
    closePopover(false);
  }

  function handleDocumentKeydown(event: KeyboardEvent): void {
    if (open && event.key === 'Escape') {
      event.preventDefault();
      closePopover(true);
    }
  }
</script>

<svelte:document
  onpointerdown={handleDocumentPointerDown}
  onkeydown={handleDocumentKeydown}
/>

<div
  class="filter-control"
  data-testid={`filter-control-${filter.propertyId}`}
  data-control={effectiveControl}
  data-property-id={filter.propertyId}
>
  {#if isSwitchControl}
    <button
      type="button"
      class="filter-switch"
      data-testid={switchTestId}
      role="switch"
      aria-checked={switchChecked}
      onclick={handleSwitchClick}
    >
      {label}
    </button>
  {:else if effectiveControl === 'multiSelect'}
    <button
      type="button"
      class="filter-trigger"
      data-testid="filter-control-trigger"
      aria-haspopup="true"
      aria-expanded={open}
      bind:this={triggerEl}
      onclick={toggleTrigger}
      >{label}{#if badgeCount !== null}<span
          class="filter-badge"
          data-testid="filter-control-badge"
          aria-hidden="true">{badgeCount}</span
        >{/if}</button
    >
    {#if open}
      <div
        class="filter-popover"
        data-testid="filter-control-popover"
        role="group"
        aria-label={label}
        bind:this={popoverEl}
      >
        {#each declaredValues as v (v.id)}
          <label class="filter-option"
            ><input
              type="checkbox"
              data-testid={`filter-control-option-${v.id}`}
              data-value-id={v.id}
              checked={selectedSet.has(v.id)}
              onchange={() => toggleOption(v.id)}
            /><span
              >{resolveText(
                v.label,
                currentLanguage(),
                cfg.defaultInterfaceLocale
              )}</span
            ></label
          >
        {/each}
      </div>
    {/if}
  {:else if effectiveControl === 'select'}
    <select
      class="filter-select"
      data-testid="filter-control-select"
      aria-label={label}
      value={selectedValue ?? ''}
      onchange={(event) => {
        const next = event.currentTarget.value;
        onChange(next === '' ? null : next);
      }}
    >
      <option value="">{m.dashboard_filters_all()}</option>
      {#each declaredValues as v (v.id)}
        <option value={v.id}
          >{resolveText(
            v.label,
            currentLanguage(),
            cfg.defaultInterfaceLocale
          )}</option
        >
      {/each}
    </select>
  {:else if effectiveControl === 'dateRange'}
    <div class="filter-date-range">
      <input
        type="date"
        class="filter-date"
        data-testid="filter-control-date-from"
        aria-label={m.dashboard_filters_date_from()}
        value={dateValue.from ?? ''}
        onchange={(event) => {
          const raw = event.currentTarget.value;
          onChange({ from: raw === '' ? null : raw, to: dateValue.to });
        }}
      />
      <span class="date-range-sep" aria-hidden="true">–</span>
      <input
        type="date"
        class="filter-date"
        data-testid="filter-control-date-to"
        aria-label={m.dashboard_filters_date_to()}
        value={dateValue.to ?? ''}
        onchange={(event) => {
          const raw = event.currentTarget.value;
          onChange({ from: dateValue.from, to: raw === '' ? null : raw });
        }}
      />
    </div>
  {/if}
</div>

<style>
  .filter-control {
    position: relative;
    display: inline-flex;
    align-items: center;
  }

  /* toggle + history: an iOS-style switch. The track/knob are CSS-generated content
     (::before/::after), never real sibling DOM nodes, so the button's accessible name /
     textContent stays exactly the filter label — mirrors WorkspaceSwitcher.svelte's
     `.switcher-option::before` monogram technique.

     The button does NOT get the 17px track height: `src/app.css`'s global
     `button { min-height: var(--touch-target) }` (44px) wins over any `height` declared here,
     so the box is always the full touch target and the flex-centered label sits at ITS middle.
     The track/knob are therefore centered on that middle too (`top: 50%` + a translate that
     composes with the knob's checked-state slide) rather than pinned to the button's top edge —
     pinning them assumed the 17px box that min-height never lets happen, which visually split
     the switch from its label. Track height lives on `::before` alone, where it is real. */
  .filter-switch {
    position: relative;
    display: inline-flex;
    align-items: center;
    padding: 0 0 0 2.25rem; /* 36px = 30px track + 6px gap to the label */
    border: none;
    background: transparent;
    color: var(--color-text-muted);
    font: inherit;
    font-size: 0.75rem; /* 12px — design-notes "Filter switches" label size */
    white-space: nowrap;
    cursor: pointer;
  }

  .filter-switch::before {
    content: '';
    position: absolute;
    top: 50%;
    left: 0;
    width: 1.875rem; /* 30px */
    height: 1.0625rem; /* 17px — track height */
    border-radius: 999px; /* pill — local, tokens.md "toggle track fully rounded" */
    background: var(--color-border);
    transform: translateY(-50%);
    transition: background-color 0.15s ease;
  }

  .filter-switch::after {
    content: '';
    position: absolute;
    top: 50%;
    left: 0.125rem; /* 2px inset from the track's left edge */
    width: 0.8125rem; /* 13px */
    height: 0.8125rem;
    border-radius: 50%;
    background: var(--color-surface);
    /* design-notes "Filter switches" knob shadow — literal, not a token */
    box-shadow: 0 1px 2px rgba(0, 0, 0, 0.2);
    /* Centering translate; the checked state extends it with the horizontal slide, so both
       axes stay in ONE transform (a second declaration would replace, not compose). */
    transform: translateY(-50%);
    transition:
      transform 0.15s ease,
      background-color 0.15s ease;
  }

  .filter-switch[aria-checked='true'] {
    color: var(--color-text);
    font-weight: 600;
  }

  .filter-switch[aria-checked='true']::before {
    background: var(--color-accent);
  }

  .filter-switch[aria-checked='true']::after {
    background: var(--color-accent-contrast);
    /* 13px slide: 30 - 13 - 2*2 insets, carrying the centering translate along. */
    transform: translate(0.8125rem, -50%);
  }

  .filter-switch:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
    border-radius: var(--radius-control);
  }

  /* multiSelect trigger + popover */
  .filter-trigger {
    display: inline-flex;
    align-items: center;
    gap: 0.375rem; /* 6px */
    padding: 0.25rem 0.625rem; /* echoes the segmented option padding, ViewControls.svelte */
    border: 1px solid var(--color-border);
    border-radius: 0.375rem; /* 6px — local step down from --radius-control, tokens.md */
    background: var(--color-surface);
    color: var(--color-text-muted);
    font: inherit;
    font-size: 0.75rem; /* 12px */
    cursor: pointer;
  }

  .filter-trigger:hover {
    background: var(--color-hover);
  }

  .filter-trigger:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .filter-trigger[aria-expanded='true'] {
    border-color: var(--color-accent-line);
    color: var(--color-text);
  }

  .filter-badge {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    min-width: 1rem;
    padding: 0 0.25rem;
    border-radius: 999px;
    background: var(--color-accent-soft);
    color: var(--color-accent);
    font-size: 0.625rem; /* 10px */
    font-weight: 700;
    line-height: 1.4;
  }

  .filter-popover {
    position: absolute;
    z-index: 20;
    top: calc(100% + 0.25rem);
    left: 0;
    display: flex;
    min-width: 10rem;
    flex-direction: column;
    gap: 0.0625rem;
    padding: 0.375rem;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-surface);
    background: var(--color-surface);
    box-shadow: var(--shadow-soft);
  }

  .filter-option {
    display: flex;
    align-items: center;
    gap: 0.5rem;
    padding: 0.3125rem 0.5rem;
    border-radius: var(--radius-control);
    color: var(--color-text);
    font-size: 0.75rem; /* 12px */
    cursor: pointer;
  }

  .filter-option:hover {
    background: var(--color-hover);
  }

  .filter-option input[type='checkbox'] {
    accent-color: var(--color-accent);
  }

  /* select */
  .filter-select {
    padding: 0.25rem 0.5rem;
    border: 1px solid var(--color-border);
    border-radius: 0.375rem;
    background: var(--color-surface);
    color: var(--color-text);
    font: inherit;
    font-size: 0.75rem; /* 12px */
  }

  .filter-select:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  /* dateRange */
  .filter-date-range {
    display: inline-flex;
    align-items: center;
    gap: 0.375rem; /* 6px */
  }

  .filter-date {
    padding: 0.1875rem 0.4375rem;
    border: 1px solid var(--color-border);
    border-radius: 0.3125rem;
    background: var(--color-surface);
    color: var(--color-text);
    font-family: var(--font-mono);
    font-size: 0.71875rem; /* 11.5px */
  }

  .filter-date:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .date-range-sep {
    color: var(--color-text-faint);
  }
</style>
