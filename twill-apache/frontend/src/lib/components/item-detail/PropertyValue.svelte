<script lang="ts">
  /**
   * PropertyValue — renders ONE property value by its rendering kind (feature
   * 006-item-detail-sidebar, T020; contracts/item-detail-panel.md "Property values" table,
   * FR-006, D-011/D-012). `PropertyList` (T021) reuses this for every row's value cell — the
   * leaf primitive both the property list and the primary status chip render through.
   *
   * DISPATCH — `value`'s dual shape (pinned by `PropertyValue.svelte.test.ts`, T014, the
   * contract-setting test this component satisfies EXACTLY):
   * - `number` -> an already-ms inherent timestamp (the `Item.createdAt`/`.lastModified` shape,
   *   D-002) -> ALWAYS `formatDateValue(value, locale)`, bypassing `valueDisplay`/
   *   `cfg.propertiesById` entirely — a numeric instant carries no configured datatype and is
   *   always precise, so `PropertyList` never needs `propertyId` to resolve for this branch.
   * - `string` -> a declared property's raw wire value (data-model.md §1.1: every value is a
   *   string on the wire, whatever its configured datatype). Routing:
   *   - The property's OWN declared datatype is `enum` -> ALWAYS `ValueChip`, including an
   *     UNDECLARED enum value: `valueDisplay` alone can't distinguish "undeclared value on a
   *     declared enum property" from "undeclared property entirely" — both collapse to the
   *     same `{ kind: 'text', neutral: true }` — so this one branch checks
   *     `cfg.propertiesById.get(propertyId)?.datatype` directly instead. `ValueChip` already
   *     owns the declared-vs-undeclared distinction internally (its own colored-vs-neutral-chip
   *     contract, `ValueChip.svelte.test.ts`) — reusing it here, rather than inventing a second
   *     "plain text" treatment for the same edge case, keeps exactly one presentation for
   *     "undeclared value" across the app (Constitution I; pinned by T014's "renders a neutral
   *     chip verbatim for an UNDECLARED enum value").
   *   - The property is DATE-VALUED (`isDateValuedProperty` — declared `datatype: 'timestamp'`
   *     OR `role: 'dateTime'`) -> `formatDatePropertyValue` (FR-016-11; entity-dates.md §8), the
   *     same renderer the dashboard card and table cell use, so all three agree on any given
   *     value. A `YYYY-MM-DD` string formats through the locale formatter; `YYYY-MM`/`YYYY-Qn`/
   *     `YYYY` render verbatim; a numeric value on a `timestamp`-datatype property keeps its
   *     legacy epoch-ms rendering; anything else (the vague free-form values `refersToTime` and
   *     friends deliberately carry) renders VERBATIM, byte for byte — inventing precision the
   *     source never carried is forbidden (Constitution II), and so is hiding a value (§8).
   *     Supersedes the former `valueDisplay` `case 'date'` branch, which this subsumes.
   *   - Else, `valueDisplay(cfg, propertyId, value).kind` decides: `yesNo` ->
   *     `parseBooleanValue` (case-insensitive, D-012) -> the generic `dashboard_value_yes`/
   *     `_no` catalog words (005) — an unrecognized spelling (`parseBooleanValue` returns
   *     `null`) falls through to `value` verbatim, never a placeholder; `number`/`text`/`list`,
   *     or the neutral undeclared-property fallback -> `value` verbatim.
   * - `null`/`undefined` -> renders NOTHING, not even an empty node (Constitution I/II "never
   *   fabricate, never a placeholder") — callers (`PropertyList`) may pass every value
   *   unconditionally, mirroring `ValueChip`'s own identical rule.
   *
   * Total: never throws for any input.
   *
   * Props:
   * - `cfg`: the active `ResolvedConfig` (narrowed to `status: 'active'`).
   * - `propertyId`: the node-property id `value` belongs to (unused by the numeric branch).
   * - `value`: the item's raw value — a wire string, an already-ms inherent-timestamp number,
   *   or absent.
   * - `locale`: the active interface locale, injected explicitly — never read from Paraglide
   *   inside this component, mirroring `format.ts`'s own leaf convention so callers control it.
   */
  import { isDateValuedProperty, valueDisplay } from '$lib/config';
  import type { ResolvedConfig } from '$lib/config';
  import { ValueChip } from '$lib/components/config';
  import {
    formatDatePropertyValue,
    formatDateValue,
    parseBooleanValue
  } from '$lib/item-detail';
  import { m } from '$lib/paraglide/messages';

  let {
    cfg,
    propertyId,
    value,
    locale
  }: {
    cfg: ResolvedConfig;
    propertyId: string;
    value: string | number | null | undefined;
    locale: string;
  } = $props();

  type Rendering =
    | { kind: 'absent' }
    | { kind: 'chip'; value: string }
    | { kind: 'text'; text: string; mono: boolean };

  const rendering = $derived.by((): Rendering => {
    if (value === null || value === undefined) {
      return { kind: 'absent' };
    }

    if (typeof value === 'number') {
      return {
        kind: 'text',
        text: formatDateValue(value, locale),
        mono: true
      };
    }

    if (cfg.propertiesById.get(propertyId)?.datatype === 'enum') {
      return { kind: 'chip', value };
    }

    const display = valueDisplay(cfg, propertyId, value);

    // FR-016-11 / entity-dates.md §8 — the SHARED date rule, checked ahead of the kind switch.
    // Subsumes the former `case 'date'` branch (a declared `timestamp` property is date-valued)
    // and additionally catches a `role: 'dateTime'` property whose datatype is legitimately
    // `string` — `itemDate`/`itemEnteredKB` and the domain date properties — which used to fall
    // to the verbatim `default` branch here while the dashboard card formatted the very same
    // value, so a card read `11. 6. 2024` and this panel read `2024-06-11`. One call site, one
    // renderer, no disagreement. `mono` matches what the `'date'` branch always used.
    if (isDateValuedProperty(cfg, propertyId)) {
      return {
        kind: 'text',
        text: formatDatePropertyValue(value, locale, display.kind === 'date'),
        mono: true
      };
    }

    switch (display.kind) {
      case 'yesNo': {
        const parsed = parseBooleanValue(value);
        return {
          kind: 'text',
          text:
            parsed === null
              ? value
              : parsed
                ? m.dashboard_value_yes()
                : m.dashboard_value_no(),
          mono: false
        };
      }
      default:
        return { kind: 'text', text: value, mono: false };
    }
  });
</script>

{#if rendering.kind === 'chip'}
  <span data-testid="property-value" class="property-value">
    <ValueChip {cfg} {propertyId} value={rendering.value} />
  </span>
{:else if rendering.kind === 'text'}
  <span
    data-testid="property-value"
    class="property-value"
    class:mono={rendering.mono}>{rendering.text}</span
  >
{/if}

<style>
  .property-value {
    color: var(--color-text);
    font-size: 0.78125rem; /* 12.5px — design-notes "Type scale": property value */
    font-weight: 500;
  }

  .property-value.mono {
    font-family: var(--font-mono);
  }
</style>
