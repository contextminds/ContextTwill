<script lang="ts">
  /**
   * GraphLegend — the item types present in this graph, with counts and a one-type emphasis
   * (openspec change `document-graph-visualizer`, design.md D6; spec FR-006, FR-010, FR-013,
   * FR-026). Pinned verbatim by `GraphLegend.svelte.test.ts`.
   *
   * PRESENTATIONAL ONLY, like `DashboardState`: the caller (`GraphViewPage`, Task 15) computes
   * `entries` from the model and the resolved configuration (label/color/icon already
   * resolved), and this component performs no config lookup (`$lib/config` is never imported
   * here) and holds no emphasis state of its own — `activeTypeId` is entirely caller-supplied.
   * Chip styling follows `TagChip`/`ValueChip`.
   *
   * THE FOOTER COUNTS ARE ALWAYS SHOWN, including at zero (FR-006, FR-013): a debugger must be
   * able to tell "no hidden items" from "this page does not report hidden items", and the same
   * for relationship records pointing outside the document.
   *
   * THE UNTYPED ENTRY IS NEVER A FILTER — RENDERED NON-INTERACTIVE ON PURPOSE (controller
   * ruling, follow-up fix to this task). DO NOT "FIX" THIS BACK INTO A BUTTON without reading
   * the rest of this note first:
   *
   * `LegendEntry.itemTypeId` is `null` for the "untyped items" bucket (an item node whose
   * resource declares no domain type — see `$lib/graph-view`'s `GraphNode.itemTypeId`). But
   * `activeTypeId`/`onSelectType`'s argument is a SEPARATE `string | null`, where `null` means
   * "nothing emphasised, full strength everywhere" (`GraphViewContext.legendTypeId`, already
   * built in `src/lib/graph-view/context.svelte.ts`, and read the same way by `GraphCanvas
   * .svelte`'s own `legendTypeId !== null && node.itemTypeId !== legendTypeId` dimming guard).
   * Both concepts share the exact same wire value, `null` — and that interface is FROZEN (Task
   * 15 consumes it verbatim), so this component can never widen it to tell the two apart.
   *
   * A clickable untyped entry could therefore never mean anything honest: activating it could
   * only ever report `null`, which the rest of the already-built pipeline reads as "clear the
   * filter" — never as "emphasise untyped nodes exclusively". An affordance that silently does
   * the wrong thing is worse than no affordance at all, so the untyped entry is not a button: no
   * `onclick`, no tabindex, never `aria-pressed`, not reachable by keyboard, not announced by
   * assistive technology as a control. It still keeps its icon, colour, label, and — critically,
   * so a debugger can tell typeless items exist and how many — its COUNT, exactly like every
   * other entry; only the interactivity is removed.
   *
   * This is enforced STRUCTURALLY, not by a runtime comparison: the markup below branches on
   * `entry.itemTypeId === null`, and only the non-null branch renders a `<button>` wired to
   * `onSelectType`. That is what makes the old "does `null` mean untyped, or does it mean no
   * filter" ambiguity moot rather than papered over — the button branch is never reached for the
   * untyped entry, so `isActive`/`handleSelect`'s plain `activeTypeId === entry.itemTypeId`
   * comparison (below) can no longer collide with it. Re-merging the two branches back into one
   * shared `<button>` would reopen exactly that ambiguity and requires solving it first — most
   * likely by widening the frozen `activeTypeId`/`onSelectType` contract (e.g. a sentinel
   * distinct from `null` for "emphasise untyped only"), which is out of this component's scope:
   * it would ripple across every already-completed task that consumes that contract, for a case
   * the measured backend sample never exhibits.
   */
  import { resolveIcon } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';

  export interface LegendEntry {
    itemTypeId: string | null;
    label: string;
    color: string;
    icon: string;
    count: number;
  }

  let {
    entries,
    activeTypeId,
    hiddenCount,
    danglingCount,
    onSelectType
  }: {
    entries: readonly LegendEntry[];
    activeTypeId: string | null;
    hiddenCount: number;
    danglingCount: number;
    onSelectType: (itemTypeId: string | null) => void;
  } = $props();

  /** Only ever evaluated for a typed (non-null) entry — the untyped entry renders the
   *  non-interactive branch below and never reaches this function, so there is no `null` vs.
   *  `null` collision left to guard against here. See the file header. */
  function isActive(entry: LegendEntry): boolean {
    return activeTypeId === entry.itemTypeId;
  }

  /** Reports this entry's own identity, unless it is already active (then: restore, FR-010). */
  function handleSelect(entry: LegendEntry): void {
    onSelectType(isActive(entry) ? null : entry.itemTypeId);
  }
</script>

<aside
  class="graph-legend"
  aria-label={m.graph_legend_label()}
  data-testid="graph-legend"
>
  <ul class="legend-entries">
    {#each entries as entry (entry.itemTypeId ?? '__untyped')}
      {@const Icon = resolveIcon(entry.icon, 'circle')}
      <li>
        {#if entry.itemTypeId === null}
          <div
            class="legend-entry legend-static"
            data-testid="graph-legend-entry-untyped"
            style:--legend-type-color={entry.color}
          >
            <span class="legend-icon" aria-hidden="true"
              ><Icon size={13} /></span
            >
            <span class="legend-label">{entry.label}</span>
            <span class="legend-count">{entry.count}</span>
          </div>
        {:else}
          <button
            type="button"
            class="legend-entry"
            data-testid={`graph-legend-entry-${entry.itemTypeId}`}
            aria-pressed={isActive(entry)}
            style:--legend-type-color={entry.color}
            onclick={() => handleSelect(entry)}
          >
            <span class="legend-icon" aria-hidden="true"
              ><Icon size={13} /></span
            >
            <span class="legend-label">{entry.label}</span>
            <span class="legend-count">{entry.count}</span>
          </button>
        {/if}
      </li>
    {/each}
  </ul>

  <footer class="legend-footer">
    <p data-testid="graph-legend-hidden">
      {m.graph_legend_hidden_count({ count: hiddenCount })}
    </p>
    <p data-testid="graph-legend-dangling">
      {m.graph_legend_dangling_count({ count: danglingCount })}
    </p>
  </footer>
</aside>

<style>
  .graph-legend {
    display: flex;
    max-width: 15rem;
    flex-direction: column;
    gap: 0.5rem;
    padding: 0.625rem;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-surface);
    background: var(--color-surface);
  }

  .legend-entries {
    display: flex;
    margin: 0;
    padding: 0;
    flex-direction: column;
    gap: 0.25rem;
    list-style: none;
  }

  .legend-entry {
    display: flex;
    width: 100%;
    align-items: center;
    gap: 0.4375rem;
    padding: 0.25rem 0.4375rem;
    border: 1px solid transparent;
    border-radius: var(--radius-control);
    background: transparent;
    color: var(--color-text);
    font: inherit;
    font-size: 0.8125rem;
    cursor: pointer;
  }

  /* The untyped entry: same layout/colours as every other entry — it is informational, not
     broken — but no pointer cursor and a muted label, since it is never a control. See the file
     header ("THE UNTYPED ENTRY IS NEVER A FILTER"). */
  .legend-static {
    cursor: default;
  }

  .legend-static .legend-label {
    color: var(--color-text-faint);
  }

  button.legend-entry:hover {
    background: var(--color-hover);
  }

  button.legend-entry:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  button.legend-entry[aria-pressed='true'] {
    border-color: var(--color-accent-line);
    background: var(--color-accent-soft);
  }

  .legend-icon {
    display: inline-flex;
    color: var(--legend-type-color);
  }

  .legend-label {
    flex: 1;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .legend-count {
    color: var(--color-text-faint);
    font-variant-numeric: tabular-nums;
  }

  .legend-footer {
    padding-block-start: 0.4375rem;
    border-block-start: 1px solid var(--color-border-soft);
    color: var(--color-text-faint);
    font-size: 0.6875rem;
  }

  .legend-footer p {
    margin: 0;
  }
</style>
