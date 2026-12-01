<script lang="ts">
  /**
   * ValueChip — the presentation primitive for one item's node-property value (feature
   * 005-knowledge-base-dashboard, T019; `ItemCard`/`TableView`, T020/T021, compose this for
   * every card/row value they show). Renders a declared enum value with a configured color as a
   * soft `color-mix` tint over that hex; a declared value without a color, an undeclared value,
   * or an undeclared property all degrade to the same neutral outlined chip (identical
   * treatment to 009's neutral `TagChip`). Color/label are read exclusively from the active
   * `ResolvedConfig` via `$lib/config`'s `valueDisplay` fallback accessor + `resolveText` — the
   * prototype's hardcoded `STATUS_VARIANT` id->variant map is deliberately NOT ported
   * (Constitution I; research.md D-009; design-notes.md delta 1).
   *
   * RELOCATED in feature 006-item-detail-sidebar (T011a) from
   * `src/lib/components/dashboard/` to this module (`src/lib/components/config/`), exported via
   * that barrel's `index.ts`: 006's item-detail panel needed this same primitive without
   * depending on the 005 dashboard feature module, an item-detail -> dashboard dependency
   * inversion (analyze finding U1). `ValueChip` is a config-driven presentation primitive shared
   * across features — parallel to `resolveIcon` living in `components/icons/` — not owned by
   * 005 alone; the move is a pure relocation, this component's body/contract are unchanged.
   *
   * Props:
   * - `cfg`: the active `ResolvedConfig`.
   * - `propertyId`: the node-property id `value` belongs to.
   * - `value`: the item's raw value for that property, or absent.
   *
   * Renders NOTHING (no root node at all) when `value` is `null`/`undefined` — callers may pass
   * every property value unconditionally and rely on this component to suppress absent ones
   * (Constitution I/II "never fabricate"). Total: never throws for any input.
   */
  import { resolveText, valueDisplay } from '$lib/config';
  import type { ResolvedConfig } from '$lib/config';
  import { currentLanguage } from '$lib/platform';

  let {
    cfg,
    propertyId,
    value
  }: {
    cfg: ResolvedConfig;
    propertyId: string;
    value: string | null | undefined;
  } = $props();

  type ChipPresentation = {
    variant: 'color' | 'neutral';
    label: string;
    color: string | null;
  };

  // `valueDisplay` is locale-blind by design (leaf module, no Paraglide import) and only
  // decides kind/color from config; resolving the label for the active locale is this
  // component's own job (D-005's "consumer's job" convention) — a declared chip value looks up
  // its own `ResolvedValue.label`, every other case (undeclared property/value) has no label to
  // resolve and shows the raw value verbatim.
  const presentation = $derived.by((): ChipPresentation | null => {
    if (value == null) {
      return null;
    }

    const display = valueDisplay(cfg, propertyId, value);

    if (display.kind !== 'chip') {
      return { variant: 'neutral', label: value, color: null };
    }

    const resolvedValue = cfg.propertiesById
      .get(propertyId)
      ?.valuesById.get(value);
    const label = resolvedValue
      ? resolveText(
          resolvedValue.label,
          currentLanguage(),
          cfg.defaultInterfaceLocale
        )
      : value;

    return {
      variant: display.color ? 'color' : 'neutral',
      label,
      color: display.color ?? null
    };
  });
</script>

{#if presentation}
  <span
    data-testid="value-chip"
    data-variant={presentation.variant}
    class="value-chip"
    style:--value-chip-color={presentation.variant === 'color'
      ? presentation.color
      : undefined}>{presentation.label}</span
  >
{/if}

<style>
  .value-chip {
    display: inline-flex;
    align-items: center;
    max-width: 100%;
    padding: 0.125rem 0.5625rem; /* 2px 9px — design-notes "Chip" padding */
    overflow: hidden;
    border: 1px solid var(--color-border);
    border-radius: 0.3125rem; /* 5px — tokens.md "chip 5px local" */
    background: transparent;
    color: var(--color-text-muted);
    font-size: 0.6875rem; /* 11px — tokens.md "chip 11/600" */
    font-weight: 600;
    line-height: 1.4;
    white-space: nowrap;
    text-overflow: ellipsis;
  }

  .value-chip[data-variant='color'] {
    border-color: color-mix(
      in srgb,
      var(--value-chip-color) 30%,
      transparent
    ); /* 30% — tokens.md "Value chips" border tint */
    background: color-mix(
      in srgb,
      var(--value-chip-color) 12%,
      transparent
    ); /* 12% — tokens.md "Value chips" background tint */
    color: var(--value-chip-color);
  }
</style>
