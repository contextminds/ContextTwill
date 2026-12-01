<script lang="ts">
  /**
   * ItemDetailHeader — the item-detail panel's header row (feature 006-item-detail-sidebar, T021;
   * design-notes.md "Panel anatomy" #1 "Header"; contracts/item-detail-panel.md "Header (FR-003,
   * FR-014)"). Shared, unchanged anatomy across every panel state `ItemDetailPanel.svelte` (T022)
   * mounts this in — the item's type icon (in the configured type color) and label, the item's
   * name as the panel's primary heading (distinct from the panel region's own `aria-label`), an
   * optional back control for drill-down (US3, T043 wires `onBack`), and the close control.
   *
   * DERIVATION (domain-agnostic — Constitution I; every value below reads only from `cfg`/`item`):
   * - Type icon/color: `itemTypePresentation(cfg, item.itemTypeId ?? '')` resolved to an SVG via
   *   `resolveIcon` (the shared 005 registry, never re-implemented); an unconfigured/absent item
   *   type falls back to `cfg.fallback`'s icon/color, never an error (FR-016). The color is applied
   *   as a per-instance CSS custom property (`--item-detail-header-type-color`), mirroring
   *   `ItemCard`/`TableView`/`DetailSidebar`'s identical technique — never a token, since this is
   *   workspace DATA, not a design constant.
   * - Type label: the declared item type's `displayNameSingular` via `resolveText` for the active
   *   interface locale (`currentLanguage()`, resolved internally — no `locale` prop, unlike
   *   `PropertyValue`); an item type id absent from `cfg.itemTypesById` renders VERBATIM, never
   *   fabricated (Constitution I/II, mirrors `TableView.svelte`'s `headerLabel` convention).
   * - Name: `item.name` verbatim, as a real heading (`<h2>`), independently queryable via
   *   `getByRole('heading', …)`.
   * - Back control: rendered ONLY when `canGoBack` is true — genuinely absent from the DOM
   *   otherwise (edge case "Drilling back to the origin"), never merely hidden.
   *
   * Props:
   * - `cfg`: the active `ResolvedConfig` when an item is available.
   * - `item`: the displayed item, omitted while showing navigation controls alone.
   * - `canGoBack`: is the panel's drill-down stack non-empty? Default `false`.
   * - `onBack`: invoked when the back control is activated; only meaningful when `canGoBack`.
   * - `onClose`: enables the close control for an overlay host.
   *
   * This component owns no fetch/navigation state of its own — `ItemDetailPanel`'s store
   * (`context.svelte.ts`) decides `canGoBack` and supplies `onBack`/`onClose`.
   */
  import { itemTypePresentation, resolveText } from '$lib/config';
  import type { ResolvedConfig } from '$lib/config';
  import type { Item } from '$lib/item-detail';
  import { ArrowLeft, resolveIcon, X } from '$lib/components/icons';
  import { currentLanguage } from '$lib/platform';
  import { m } from '$lib/paraglide/messages';

  let {
    cfg,
    item,
    canGoBack = false,
    onBack,
    onClose
  }: {
    cfg?: ResolvedConfig;
    item?: Item;
    canGoBack?: boolean;
    onBack?: () => void;
    onClose?: () => void;
  } = $props();

  const typeId = $derived(item?.itemTypeId ?? '');
  const presentation = $derived(cfg ? itemTypePresentation(cfg, typeId) : null);
  const Icon = $derived(presentation ? resolveIcon(presentation.icon) : null);

  /** The declared item type's resolved singular name, or the raw id verbatim when the item's
   *  type is not declared in the active config (defensive; Constitution I/II "never fabricate",
   *  mirrors `TableView.svelte`'s/`DetailSidebar.svelte`'s identical `headerLabel`/`typeLabel`
   *  convention). */
  const typeLabel = $derived.by((): string => {
    const declared = cfg?.itemTypesById.get(typeId);
    return declared && cfg
      ? resolveText(
          declared.displayNameSingular,
          currentLanguage(),
          cfg.defaultInterfaceLocale
        )
      : typeId;
  });
</script>

<div
  class:item-detail-header={item}
  class:panel-chrome={!item}
  data-testid={item ? 'item-detail-header' : 'item-detail-chrome'}
>
  <div class="action-row">
    {#if canGoBack}
      <button
        type="button"
        class="action-btn"
        data-testid="item-detail-header-back"
        aria-label={m.item_detail_back()}
        onclick={() => onBack?.()}
      >
        <ArrowLeft size={15} aria-hidden="true" />
      </button>
    {/if}
    {#if item && presentation && Icon}
      <span class="type-group">
        <span
          class="type-icon"
          data-testid="item-detail-header-icon"
          aria-hidden="true"
          style:--item-detail-header-type-color={presentation.color}
        >
          <Icon size={15} />
        </span>
        <span class="type-label" data-testid="item-detail-header-type-label"
          >{typeLabel}</span
        >
      </span>
    {/if}
    {#if onClose}
      <span class="right-actions">
        <button
          type="button"
          class="action-btn"
          data-testid={item ? 'item-detail-header-close' : 'item-detail-close'}
          aria-label={m.item_detail_close()}
          onclick={onClose}
        >
          <X size={15} aria-hidden="true" />
        </button>
      </span>
    {/if}
  </div>

  {#if item}
    <h2 class="item-name" data-testid="item-detail-header-name">{item.name}</h2>
  {/if}
</div>

<style>
  .item-detail-header {
    display: flex;
    flex-direction: column;
    flex-shrink: 0;
    gap: 0.375rem; /* 6px — design-notes "Header" row gap */
    padding: 0.75rem 0.875rem; /* 12px 14px */
    border-bottom: 1px solid var(--color-border);
  }

  .panel-chrome {
    flex-shrink: 0;
    padding: 0.75rem 0.875rem;
  }

  .action-row {
    display: flex;
    align-items: center;
    gap: 0.375rem; /* 6px */
  }

  .type-group {
    display: flex;
    flex: 1;
    min-width: 0;
    align-items: center;
    gap: 0.375rem; /* 6px */
  }

  .type-icon {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    color: var(--item-detail-header-type-color);
  }

  .type-label {
    flex-shrink: 0;
    color: var(--color-text-muted);
    font-family: var(--font-mono);
    font-size: 0.6875rem; /* 11px — tokens.md "type label 11 mono" */
  }

  .right-actions {
    display: flex;
    margin-inline-start: auto;
    flex-shrink: 0;
    align-items: center;
    gap: 0.125rem; /* 2px */
  }

  .action-btn {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    padding: 0.375rem; /* 6px */
    border: 0;
    border-radius: 0.3125rem; /* 5px */
    background: none;
    color: var(--color-text-faint);
    cursor: pointer;
    transition:
      background 0.1s,
      color 0.1s;
  }

  .action-btn:hover {
    background: var(--color-hover);
    color: var(--color-text);
  }

  .action-btn:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .item-name {
    margin: 0;
    overflow-wrap: break-word;
    color: var(--color-text);
    font-size: 0.9375rem; /* 15px */
    font-weight: 600;
    line-height: 1.35;
    letter-spacing: -0.01em;
  }
</style>
