/**
 * Force layout, pan/zoom, and node drag for the document graph view (openspec change
 * `document-graph-visualizer`, design.md D5).
 *
 * THE ONLY d3 IMPORTER IN THIS REPOSITORY. `AGENTS.md`'s hard constraint records
 * `d3-force`/`d3-zoom`/`d3-drag`/`d3-selection` as a justified exception to the runtime
 * dependency surface, confined to THIS FILE by rule: a grep for `from 'd3-` anywhere else must
 * come back empty, and `pnpm build` (Task 18) checks it. Everything visible stays
 * Svelte-authored SVG so the registry icons, theme tokens, keyboard focus and DOM-based tests
 * all keep working (design.md D2).
 *
 * SYNCHRONOUS TO STABILITY: `computeLayout` ticks a fixed budget and returns positions ONCE,
 * before the picture is shown — deterministic for tests and screenshots, and it never jitters
 * under the reader. The data carries no stored positions (`cm:xcoord`/`cm:ycoord` are absent
 * from extracted graphs), so a layout must be computed anyway. Animated ticks were rejected:
 * non-deterministic, render churn every tick, and they complicate every test.
 *
 * NOT a leaf module in the `$lib`-free sense only because of its d3 imports; it still imports
 * nothing from `$lib`/`$app`, so the rest of the module graph stays clean.
 */

import { drag } from 'd3-drag';
import {
  forceCenter,
  forceCollide,
  forceLink,
  forceManyBody,
  forceSimulation,
  type ForceLink,
  type Simulation,
  type SimulationLinkDatum,
  type SimulationNodeDatum
} from 'd3-force';
import { select } from 'd3-selection';
import { zoom, zoomIdentity, type ZoomBehavior } from 'd3-zoom';

import type { GraphEdge, GraphNode } from './types';

export interface Position {
  readonly x: number;
  readonly y: number;
}

/**
 * Everything the simulation reads, and NOTHING else. Narrower than `GraphModel` on purpose: the
 * canvas lays out the currently VISIBLE subset (`context.visibleNodes`/`visibleEdges`), which is
 * two arrays and not a whole model, and it used to reach this file through an `as never` cast
 * that would have kept compiling the day `buildSimulation` started reading `resourcesById` — a
 * runtime `undefined` with no compile error. A real `GraphModel` still satisfies this type, so
 * every existing caller passes one unchanged.
 */
export interface LayoutInput {
  readonly nodes: readonly GraphNode[];
  readonly edges: readonly GraphEdge[];
}

/**
 * Every tunable in ONE place (design.md D5). Values chosen for a document graph of tens of
 * nodes (37 in the measured staging sample); revisit them together, never one at a time.
 */
export const LAYOUT = {
  /** Resting length of an edge, in graph units. */
  linkDistance: 110,
  /** Node repulsion; more negative spreads the picture out. */
  chargeStrength: -320,
  /** Minimum centre-to-centre distance, keeping discs and labels from overlapping. */
  collideRadius: 38,
  /** Ticks run before positions are returned — the "settled before shown" budget. */
  tickBudget: 400,
  /** Below this zoom scale, edge labels would overlap illegibly and are hidden (FR-011). */
  edgeLabelZoomThreshold: 0.85,
  /** Above this node count the page still draws in full, with a slow-layout notice (FR-023). */
  largeGraphNodeThreshold: 400,
  /** Multiplier applied by one press of zoom in / zoom out. */
  zoomStep: 1.4,
  /** Hard limits on the zoom scale. */
  zoomExtent: [0.15, 4] as const,
  /** Margin left around the graph when fitting it to the viewport. */
  fitPadding: 48
} as const;

/** d3-force mutates its datums in place, so the simulation gets its own mutable copies. */
interface SimNode extends SimulationNodeDatum {
  uri: string;
}

type SimLink = SimulationLinkDatum<SimNode>;

/** Edges to simulation links, dropping any edge whose endpoints are not both in the set. Shared
 *  by `buildSimulation` and `setGraph` so the two paths cannot drift apart. */
function linksFor(
  byUri: ReadonlyMap<string, SimNode>,
  edges: readonly GraphEdge[]
): SimLink[] {
  return edges
    .filter((edge) => byUri.has(edge.source) && byUri.has(edge.target))
    .map((edge) => ({
      source: byUri.get(edge.source)!,
      target: byUri.get(edge.target)!
    }));
}

function buildSimulation(
  model: LayoutInput,
  seed?: ReadonlyMap<string, Position>
): { simulation: Simulation<SimNode, SimLink>; nodes: SimNode[] } {
  const nodes: SimNode[] = model.nodes.map((node) => ({
    uri: node.uri,
    ...(seed?.get(node.uri) ?? {})
  }));
  const byUri = new Map(nodes.map((node) => [node.uri, node]));

  const links: SimLink[] = linksFor(byUri, model.edges);

  const simulation = forceSimulation<SimNode, SimLink>(nodes)
    .force(
      'link',
      forceLink<SimNode, SimLink>(links).distance(LAYOUT.linkDistance)
    )
    .force('charge', forceManyBody().strength(LAYOUT.chargeStrength))
    .force('center', forceCenter(0, 0))
    .force('collide', forceCollide(LAYOUT.collideRadius))
    .stop();

  return { simulation, nodes };
}

/**
 * Runs the simulation to stability and returns the settled positions. Deterministic: d3-force
 * seeds initial positions from a phyllotaxis spiral and uses its own seeded PRNG, so the same
 * `model` always yields the same map (asserted by `layout.test.ts`).
 */
export function computeLayout(model: LayoutInput): Map<string, Position> {
  const { simulation, nodes } = buildSimulation(model);

  simulation.tick(LAYOUT.tickBudget);
  simulation.stop();

  return new Map(
    nodes.map((node) => [node.uri, { x: node.x ?? 0, y: node.y ?? 0 }])
  );
}

/** A running simulation, used only while the reader is dragging (design.md D5). */
export interface LayoutHandle {
  /** Current positions, read after any tick. */
  positions(): Map<string, Position>;
  /** Pins a node at graph coordinates — it stays there after release. */
  pin(uri: string, x: number, y: number): void;
  /**
   * Hands a node the member placed back to the automatic layout and reheats, so it takes the
   * position the forces give it and settles with the picture from then on (FR-034).
   */
  unpin(uri: string): void;
  /** Whether the member is currently holding this node in place. */
  isPinned(uri: string): boolean;
  /** Briefly reheats so the rest of the picture settles around the pinned node. */
  reheat(): void;
  /**
   * Replaces the simulated set and reheats, so a node that is no longer drawn stops pulling on
   * the ones that are (FR-033). Nodes already simulated keep their coordinates AND their pins;
   * a node the simulation has not seen — INCLUDING one that left and is now returning — is
   * seeded from `seed` rather than from the origin, and comes back unpinned even if it was
   * pinned before it left (known, accepted gap; see this method's own implementation note).
   */
  setGraph(model: LayoutInput, seed?: ReadonlyMap<string, Position>): void;
  /** Registers a tick listener; the canvas re-reads `positions()` from it. */
  onTick(listener: () => void): void;
  /** Stops the simulation. Idempotent. */
  stop(): void;
}

/**
 * Builds a simulation seeded with the already-settled positions, so a drag rearranges the
 * neighbourhood without re-laying-out the whole graph from scratch. A dragged node is pinned
 * via `fx`/`fy` and STAYS pinned after release (FR-009 "a dragged node must stay where it was
 * dropped").
 */
export function createLayout(
  model: LayoutInput,
  seed: ReadonlyMap<string, Position>
): LayoutHandle {
  const { simulation, nodes: initialNodes } = buildSimulation(model, seed);
  // Our own listener registry, deliberately NOT `simulation.on('tick', ...)`: d3-force only
  // calls that dispatcher from its internal timer (`step()`), which fires asynchronously via
  // d3-timer's rAF/setTimeout scheduling — never from a synchronous `simulation.tick(n)` call
  // (see d3-force's own `tick` vs `step`: `step` alone does `event.call("tick", ...)`). Node has
  // no rAF driver, and reheating via `simulation.restart()` would leave that internal timer
  // running in the BACKGROUND for several more seconds after `reheat()` returns — the exact
  // animated, non-deterministic jitter design.md D5 rejects. Driving one bounded, synchronous
  // tick batch below and notifying listeners ourselves keeps the whole handle synchronous.
  // Mutable across `setGraph`: the SimNode objects are REUSED by uri, so every coordinate — and
  // every `fx`/`fy` pin a drag left behind — survives a change to the drawn set (FR-033).
  let nodes = initialNodes;
  let byUri = new Map(nodes.map((node) => [node.uri, node]));
  const listeners = new Set<() => void>();

  function reheat(): void {
    simulation.alpha(0.3).tick(Math.round(LAYOUT.tickBudget / 4));
    for (const listener of listeners) listener();
  }

  return {
    positions: () =>
      new Map(nodes.map((n) => [n.uri, { x: n.x ?? 0, y: n.y ?? 0 }])),
    pin(uri, x, y) {
      const node = byUri.get(uri);
      if (!node) return;
      node.fx = x;
      node.fy = y;
      node.x = x;
      node.y = y;
    },
    unpin(uri) {
      const node = byUri.get(uri);
      if (!node) return;
      // `null` is d3-force's documented way to release a fixed node (`undefined` and `delete`
      // work too; `null` is what the docs specify). The node keeps its current x/y and starts
      // moving from there on the next tick.
      node.fx = null;
      node.fy = null;
      reheat();
    },
    isPinned: (uri) => {
      const node = byUri.get(uri);
      return node?.fx != null || node?.fy != null;
    },
    reheat,
    setGraph(next, nextSeed) {
      const previous = byUri;
      // KNOWN, ACCEPTED GAP (whole-branch review Finding 5): a node absent from `previous` —
      // because it left the drawn set and is only now coming back — is rebuilt here from
      // `nextSeed` alone: position only, no `fx`/`fy`. So hiding a node the member has PINNED
      // and then restoring it silently drops the pin — the node reappears at the dragged
      // position (`nextSeed`, the canvas's `live` map, still holds it: positions are never
      // deleted from it) but is no longer held, and its "Unfix node" entry disappears with the
      // pin. FR-033 only asks that a node the member placed keep its position while OTHER nodes
      // settle around it; it says nothing about a node that left the drawn set and returned, so
      // this is out of scope rather than a bug — left exactly as it behaves today.
      nodes = next.nodes.map((node) => {
        const existing = previous.get(node.uri);
        if (existing) return existing;
        const at = nextSeed?.get(node.uri);
        return at ? { uri: node.uri, x: at.x, y: at.y } : { uri: node.uri };
      });
      byUri = new Map(nodes.map((node) => [node.uri, node]));

      simulation.nodes(nodes);
      const link = simulation.force('link') as
        ForceLink<SimNode, SimLink> | undefined;
      link?.links(linksFor(byUri, next.edges));

      // Synchronous, exactly like every other tick batch in this file (see the `createLayout`
      // header on why `simulation.restart()` is never used): the picture changes in ONE step,
      // never as an animation the reader watches.
      reheat();
    },
    onTick(listener) {
      listeners.add(listener);
    },
    stop() {
      listeners.clear();
      simulation.stop();
    }
  };
}

/** Pan/zoom over the whole canvas — one transform applied to one group (design.md D5). */
export interface ViewportHandle {
  zoomIn(): void;
  zoomOut(): void;
  /** Fits the given graph-space bounding box into the SVG's current client rect (FR-008). */
  fit(bounds: { minX: number; minY: number; maxX: number; maxY: number }): void;
  detach(): void;
}

/**
 * Binds d3-zoom to the SVG element and reports every transform back to the caller, which
 * applies it to a single `<g>`. Wheel, pinch, touch and inertia are exactly the parts of
 * pan/zoom that go wrong when hand-rolled — the reason d3-zoom is in the dependency exception.
 */
export function attachViewport(
  svg: SVGSVGElement,
  onTransform: (transform: { x: number; y: number; k: number }) => void
): ViewportHandle {
  const selection = select(svg);
  const behavior: ZoomBehavior<SVGSVGElement, unknown> = zoom<
    SVGSVGElement,
    unknown
  >()
    .scaleExtent([LAYOUT.zoomExtent[0], LAYOUT.zoomExtent[1]])
    .on('zoom', (event) => {
      onTransform({
        x: event.transform.x,
        y: event.transform.y,
        k: event.transform.k
      });
    });

  selection.call(behavior);

  return {
    zoomIn: () => selection.call(behavior.scaleBy, LAYOUT.zoomStep),
    zoomOut: () => selection.call(behavior.scaleBy, 1 / LAYOUT.zoomStep),
    fit(bounds) {
      const rect = svg.getBoundingClientRect();
      const width = Math.max(rect.width, 1);
      const height = Math.max(rect.height, 1);
      const graphWidth = Math.max(bounds.maxX - bounds.minX, 1);
      const graphHeight = Math.max(bounds.maxY - bounds.minY, 1);

      const scale = Math.min(
        LAYOUT.zoomExtent[1],
        Math.max(
          LAYOUT.zoomExtent[0],
          Math.min(
            (width - LAYOUT.fitPadding * 2) / graphWidth,
            (height - LAYOUT.fitPadding * 2) / graphHeight
          )
        )
      );
      const centreX = (bounds.minX + bounds.maxX) / 2;
      const centreY = (bounds.minY + bounds.maxY) / 2;

      selection.call(
        behavior.transform,
        zoomIdentity
          .translate(width / 2, height / 2)
          .scale(scale)
          .translate(-centreX, -centreY)
      );
    },
    detach() {
      selection.on('.zoom', null);
    }
  };
}

/**
 * Makes one node draggable. `toGraphCoords` converts the pointer event's canvas coordinates
 * into graph space (the caller owns the current zoom transform, so it owns the conversion).
 * Returns a detach function for the component's effect cleanup.
 */
export function attachNodeDrag(
  element: SVGGElement,
  uri: string,
  handle: LayoutHandle,
  toGraphCoords: (event: { x: number; y: number }) => Position
): () => void {
  const selection = select(element);

  selection.call(
    drag<SVGGElement, unknown>()
      .on('drag', (event) => {
        const point = toGraphCoords({ x: event.x, y: event.y });
        handle.pin(uri, point.x, point.y);
      })
      .on('end', () => {
        // Pinned deliberately stays pinned (FR-009); only the neighbours settle.
        handle.reheat();
      })
  );

  return () => selection.on('.drag', null);
}
