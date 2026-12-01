/**
 * `GraphViewContext` — the document graph view's page store (openspec change
 * `document-graph-visualizer`, design.md D8/D11/D12). ONE INSTANCE PER PAGE MOUNT, constructed
 * by `GraphViewPage.svelte`; never a module singleton, so leaving and re-entering the route
 * starts from a clean state.
 *
 * READ ONCE PER VISIT (spec FR-003): `load()` fetches the graph content and the document
 * metadata in PARALLEL, parses, lays out once, and never fetches again. Selecting a node,
 * revealing hidden items, and changing the legend emphasis are all pure state changes over the
 * already-held model — the store has no refetch path at all, which is what makes FR-003
 * structurally true rather than merely observed.
 *
 * METADATA DEGRADES THE HEADER ONLY (D11): a failed `getGraph` leaves `documentName` null and
 * the canvas untouched. The document's own name is chrome; the graph is the page.
 *
 * NOT a leaf module: imports `./api` (which reaches `$lib/auth`) and `$lib/library`. The
 * sibling leaves `./parse`, `./closure`, `./layout` and `./types` are imported by RELATIVE
 * path, never through this feature's own barrel.
 */

import { SvelteSet } from 'svelte/reactivity';

import { getGraph } from '$lib/library';

import { GraphDataError, getGraphData } from './api';
import { nodeClosure } from './closure';
import { LAYOUT, computeLayout, type Position } from './layout';
import { parseGraph } from './parse';
import type { GraphEdge, GraphModel, GraphNode } from './types';

/**
 * Every situation the page can be in, each with its own explicit screen (FR-021). An empty or
 * partial picture is never shown in place of one of these.
 */
export type GraphViewState =
  | { status: 'idle' }
  | { status: 'loading' }
  | {
      status: 'ready';
      model: GraphModel;
      positions: ReadonlyMap<string, Position>;
    }
  | { status: 'empty' }
  | { status: 'forbidden' }
  | { status: 'notFound' }
  | { status: 'error'; httpStatus: number | null }
  | { status: 'off' };

export class GraphViewContext {
  state = $state<GraphViewState>({ status: 'idle' });
  /** The document's name for the header; `null` while unknown or when metadata failed. */
  documentName = $state<string | null>(null);
  selectedUri = $state<string | null>(null);
  /**
   * Bumped by `select()` when the SAME uri is re-selected. `GraphViewPage` mounts
   * `ItemDetailPanel` under `{#key selectionEpoch}`, exactly as `Dashboard.svelte` does: a
   * same-value reassignment to a `$state` primitive notifies nothing, so without this,
   * re-clicking the node the panel is already open on — while the panel is drilled into a
   * related item — would be a silent no-op instead of resetting the drill-down.
   */
  selectionEpoch = $state(0);
  showHidden = $state(false);
  legendTypeId = $state<string | null>(null);
  menu = $state<{ uri: string; x: number; y: number } | null>(null);
  popoverUri = $state<string | null>(null);

  /**
   * Nodes the MEMBER hid during this visit (FR-027, FR-028). Never stored, never sent, and gone
   * with this instance — the store is constructed per page mount, which is what makes "on
   * reload every node is back" true with no extra code.
   *
   * A `SvelteSet` (`svelte/reactivity`), NOT a plain `Set`: the projections below are plain
   * getters read from templates, and Svelte 5's deep proxy does not wrap a native Set, so
   * `.add()` would update the data and re-render nothing (design.md D6 — the same trap
   * `GraphCanvas.svelte`'s own `live` map header documents).
   */
  #userHidden = new SvelteSet<string>();

  /** True only for a node the MEMBER hid — never for one the graph content marks hidden. The
   *  node menu needs the distinction to decide which entry to offer (FR-030). */
  isUserHidden(uri: string): boolean {
    return this.#userHidden.has(uri);
  }

  /** Hides a node for the rest of the visit. Deselecting it closes the item detail, which would
   *  otherwise be left open over a node that is no longer drawn (FR-029). */
  hideNode(uri: string): void {
    this.#userHidden.add(uri);
    if (this.selectedUri === uri) this.selectedUri = null;
  }

  /** Restores a node the member hid, for the rest of the visit (FR-027) — the way back D2
   *  describes: the reveal switch of FR-013 brings it into view de-emphasized, and this is
   *  what the node's own "Unhide node" menu entry calls to make it normal again. */
  unhideNode(uri: string): void {
    this.#userHidden.delete(uri);
  }

  #model(): GraphModel | null {
    return this.state.status === 'ready' ? this.state.model : null;
  }

  /**
   * The EFFECTIVE hidden flag: the record's own mark OR the member's (design.md D5). Stated once
   * here so the canvas, the legend, the count and the neighbourhood all read the same rule —
   * `GraphCanvas` already renders `data-hidden-item={String(node.hidden)}` and dims on it, so it
   * needs no change at all for member hiding.
   */
  #nodeHidden(node: GraphNode): boolean {
    return node.hidden || this.#userHidden.has(node.uri);
  }

  /** An edge is effectively hidden when its own record is, or when either endpoint is
   *  member-hidden — "including all its relationships" (FR-027). */
  #edgeHidden(edge: GraphEdge): boolean {
    return (
      edge.hidden ||
      this.#userHidden.has(edge.source) ||
      this.#userHidden.has(edge.target)
    );
  }

  /** Hidden nodes plus hidden edges — the number the reveal switch shows (FR-013). Counts MARKS,
   *  not undrawn things, so it stays a truthful count of what revealing brings back (D7). */
  get hiddenCount(): number {
    const model = this.#model();
    if (!model) return 0;
    return (
      model.nodes.filter((node) => this.#nodeHidden(node)).length +
      model.edges.filter((edge) => this.#edgeHidden(edge)).length
    );
  }

  /** Relationship records pointing outside this graph (FR-006). */
  get danglingCount(): number {
    return this.#model()?.danglingCount ?? 0;
  }

  /** Drawn in full regardless, with a notice that layout may take longer (FR-023). */
  get isLargeGraph(): boolean {
    return (this.#model()?.nodes.length ?? 0) > LAYOUT.largeGraphNodeThreshold;
  }

  get visibleNodes(): readonly GraphNode[] {
    const model = this.#model();
    if (!model) return [];
    return model.nodes
      .map((node) => {
        const hidden = this.#nodeHidden(node);
        // Identity is preserved when nothing changed, so the common case allocates nothing.
        return hidden === node.hidden ? node : { ...node, hidden };
      })
      .filter((node) => this.showHidden || !node.hidden);
  }

  /** An edge is drawn only when it is itself visible AND both its endpoints are (FR-012). */
  get visibleEdges(): readonly GraphEdge[] {
    const model = this.#model();
    if (!model) return [];
    // A one-shot local lookup built and consumed entirely within this call, never stored/reactive.
    // eslint-disable-next-line svelte/prefer-svelte-reactivity
    const drawn = new Set(this.visibleNodes.map((n) => n.uri));
    return model.edges
      .map((edge) => {
        const hidden = this.#edgeHidden(edge);
        return hidden === edge.hidden ? edge : { ...edge, hidden };
      })
      .filter(
        (edge) =>
          (this.showHidden || !edge.hidden) &&
          drawn.has(edge.source) &&
          drawn.has(edge.target)
      );
  }

  /**
   * The node itself plus its directly connected nodes, computed over the CURRENTLY VISIBLE
   * edges — so a hidden relationship counts only once it has been revealed (FR-015).
   */
  neighbourhood(uri: string): ReadonlySet<string> {
    // A fresh, one-shot result set built and returned by this call, never stored/reactive.
    // eslint-disable-next-line svelte/prefer-svelte-reactivity
    const set = new Set<string>([uri]);
    for (const edge of this.visibleEdges) {
      if (edge.source === uri) set.add(edge.target);
      if (edge.target === uri) set.add(edge.source);
    }
    return set;
  }

  /**
   * Reads the graph once. `enabled` is the resolved `features.documentGraphView` switch: when
   * it is false the page shows its turned-off state and the graph content is NEVER read
   * (FR-024) — the state is a page, not a redirect, so a stale shared link explains itself.
   */
  async load(graphId: string, enabled: boolean): Promise<void> {
    if (!enabled) {
      this.state = { status: 'off' };
      return;
    }

    this.state = { status: 'loading' };
    this.documentName = null;

    // Metadata is chrome; its failure must never take the canvas down with it (D11).
    const metadata = getGraph(graphId).then(
      (doc) => {
        this.documentName = doc.name;
      },
      () => {
        this.documentName = null;
      }
    );

    try {
      const payload = await getGraphData(graphId);
      const model = parseGraph(payload);

      this.state =
        model.nodes.length === 0
          ? { status: 'empty' }
          : { status: 'ready', model, positions: computeLayout(model) };
    } catch (error) {
      if (error instanceof GraphDataError) {
        this.state =
          error.status === 403
            ? { status: 'forbidden' }
            : error.status === 404
              ? { status: 'notFound' }
              : { status: 'error', httpStatus: error.status };
      } else if (isSessionExpiry(error)) {
        // authFetch already redirected to sign-in; the page is being left.
        throw error;
      } else {
        // A parser failure, or anything else unforeseen (D11).
        this.state = { status: 'error', httpStatus: null };
      }
    } finally {
      await metadata;
    }
  }

  select(uri: string): void {
    if (this.selectedUri === uri) {
      this.selectionEpoch += 1;
      return;
    }
    this.selectedUri = uri;
    this.selectionEpoch += 1;
  }

  clearSelection(): void {
    this.selectedUri = null;
  }

  toggleHidden(): void {
    this.showHidden = !this.showHidden;
  }

  /** Choosing the emphasised type again restores full emphasis everywhere (FR-010). */
  setLegendType(itemTypeId: string | null): void {
    this.legendTypeId = this.legendTypeId === itemTypeId ? null : itemTypeId;
  }

  openMenu(uri: string, x: number, y: number): void {
    this.menu = { uri, x, y };
  }

  closeMenu(): void {
    this.menu = null;
  }

  /** Promotes the open menu into the anchored raw-data popover (FR-018). */
  showRawData(): void {
    if (this.menu === null) return;
    this.popoverUri = this.menu.uri;
    this.menu = null;
  }

  closePopover(): void {
    this.popoverUri = null;
  }

  /**
   * The node's raw sub-document, pretty-printed. Verbatim from the backend (D10) — this is the
   * only place the string form is built, so the popover and the download always show the same
   * bytes.
   */
  rawDataFor(uri: string): string {
    const model = this.#model();
    if (!model) return '';
    return JSON.stringify(nodeClosure(model, uri), null, 2);
  }
}

/** `SessionExpiredError` reaches here as a plain Error by name; never swallow it. */
function isSessionExpiry(error: unknown): boolean {
  return error instanceof Error && error.name === 'SessionExpiredError';
}
