<script lang="ts">
  /**
   * GraphCanvas — the SVG rendering of one document's extracted graph (openspec change
   * `document-graph-visualizer`, design.md D6/D7/D8/D9). Pinned verbatim by
   * `GraphCanvas.svelte.test.ts` — do not diverge from its DOM/prop contract.
   *
   * EVERYTHING VISIBLE IS A DOM ELEMENT (design.md D2): a node is a `<g role="button"
   * tabindex="0">` carrying a type-colored disc, the registry icon nested as an inner `<svg>`,
   * and a truncated label. That is what lets the design system style it, the reader focus it,
   * a context menu attach to it, and every test query it by role and name — none of which a
   * canvas or WebGL renderer gives without a parallel accessible layer.
   *
   * COLOR: the item-type hex is applied exactly as `ItemCard` applies it
   * (`style:--graph-node-type-color`), so any contrast problem is pre-existing and shared
   * rather than newly invented here. Every other color is a `data-theme` token.
   *
   * DIMMING combines two independent rules (design.md D8): an element dims if the selection's
   * neighbourhood excludes it OR the emphasised legend type excludes it. Focus alone never
   * dims anything (FR-016).
   *
   * ZOOM AND DRAG come from `$lib/graph-view`'s layout module, the only d3 importer; this
   * component applies the reported transform to ONE `<g>` and re-reads positions on tick.
   *
   * A LIVE DRAWN SET, NOT A REMOUNT (design.md D10; carried-forward review requirement,
   * superseded here). This component now tracks `nodes`/`edges` PROP CHANGES IN PLACE instead
   * of building its simulation once at mount: an effect keyed on a uri/edge-key SIGNATURE (never
   * array identity — `nodes`/`edges` compile to plain `$$props` reads with no intervening
   * `$derived`, so this effect's real dependencies are exactly the signals the page store's
   * `visibleNodes`/`visibleEdges` touch (`state`, `showHidden`, the member-hidden set); selecting
   * a node, emphasising a legend type, and opening the node menu touch none of those and never
   * reach this effect at all — contrary to an earlier version of this note (whole-branch review
   * Finding 3), which is disproved by compiling this component. Identity would still be the
   * wrong comparison WITHIN that narrower band, though: those projections `.map()` a fresh outer
   * array on EVERY call regardless of membership (`drawnSignature`'s own note below has the
   * detail), so it would re-settle the picture even when hiding or unhiding a node that STAYS
   * revealed (D4) leaves the drawn set exactly as it was) calls
   * `LayoutHandle.setGraph` whenever the drawn set actually changes, and a second effect
   * re-attaches `attachNodeDrag` per CURRENTLY DRAWN node whenever `nodes` changes, so a node
   * added to a live instance is draggable immediately rather than only after a remount. This
   * closes the gap the previous arrangement worked around: `LayoutHandle` used to have no
   * "change a running simulation's node set" operation, so `GraphViewPage` remounted this whole
   * component via `{#key context.showHidden}` to get a fresh one — discarding every dragged
   * position and re-fitting the camera on every reveal. `viewport.fit(bounds())` still runs
   * exactly once, in `onMount` — re-fitting on every drawn-set change would move the camera out
   * from under a member who has the picture positioned exactly where they want it (FR-033).
   *
   * `bind:this` INTO A KEYED COLLECTION: the plan flagged `bind:this={nodeEls.get/set(...)}`-
   * style binding into a real `Map` as an open risk. A `Map` instance offers no index
   * signature, and even with one, `someMap[key] = el` would set a stray own-property on the
   * Map object rather than call `.set()` — `.get()` reads would silently miss it. The
   * documented fallback is used instead: a plain `Record<string, SVGGElement>`, populated via
   * `bind:this={nodeEls[node.uri]}` and read via ordinary index access.
   */
  import { onMount, untrack } from 'svelte';
  import { SvelteMap } from 'svelte/reactivity';

  import {
    LAYOUT,
    attachNodeDrag,
    attachViewport,
    createLayout,
    type GraphEdge,
    type GraphNode,
    type LayoutHandle,
    type Position,
    type ViewportHandle
  } from '$lib/graph-view';
  import {
    itemTypePresentation,
    resolveText,
    type ResolvedConfig
  } from '$lib/config';
  import { resolveIcon } from '$lib/components/icons';
  import { m } from '$lib/paraglide/messages';

  export interface GraphCanvasApi {
    fit(): void;
    zoomIn(): void;
    zoomOut(): void;
    focusNode(uri: string): void;
    /** Whether the member is currently holding this node in place — the simulation's `fx`/`fy`,
     *  asked rather than mirrored, so the two can never disagree. */
    isPinned(uri: string): boolean;
    /** Hands a node the member placed back to the automatic layout (FR-034). */
    unpin(uri: string): void;
  }

  let {
    nodes,
    edges,
    positions,
    cfg,
    locale,
    selectedUri,
    neighbourhood,
    legendTypeId,
    onSelect,
    onMenu,
    onReady
  }: {
    nodes: readonly GraphNode[];
    edges: readonly GraphEdge[];
    positions: ReadonlyMap<string, Position>;
    cfg: ResolvedConfig;
    locale: string;
    selectedUri: string | null;
    /** `null` when nothing is selected — then nothing dims on selection's account. */
    neighbourhood: ReadonlySet<string> | null;
    legendTypeId: string | null;
    onSelect: (uri: string) => void;
    onMenu: (uri: string, x: number, y: number) => void;
    onReady?: (api: GraphCanvasApi) => void;
  } = $props();

  /** Long-press duration for the touch route to the node menu — iOS Safari fires no
   *  `contextmenu` on long press, so a pointer timer is the only way there (design.md D9). */
  const LONG_PRESS_MS = 550;

  let svgEl: SVGSVGElement | undefined = $state();
  let transform = $state({ x: 0, y: 0, k: 1 });
  /**
   * Live positions: seeded from the settled layout, updated on every drag move and on every
   * simulation tick (reheat). A `SvelteMap`, not a plain `Map`: Svelte 5's generic `$state`
   * deep-proxy only wraps plain objects/arrays (`Object.prototype`/`Array.prototype`) — a
   * native `Map`'s `.set()` bypasses it entirely and silently updates nothing on screen
   * (confirmed empirically while wiring the drag handler below: `.set()` on a plain `$state`
   * map changed the map's own data but never triggered a re-render). `SvelteMap` (`svelte/
   * reactivity`, already this codebase's convention for in-place-mutated collections — see
   * `src/lib/dashboard/context.svelte.ts`, `StructuredQuestion.svelte`) tracks `.get()`/`.set()`
   * per key, so every entry is populated via `.set()` below and never by reassigning `live`
   * itself — reading `positions` (a prop) to seed it happens inside `onMount`'s closure, not in
   * this top-level initializer, which is ALSO what avoids the compiler's `state_referenced_
   * locally` warning for a one-time prop snapshot.
   */
  let live = new SvelteMap<string, Position>();

  let viewport: ViewportHandle | undefined;
  // `$state`, unlike `viewport`: the two effects below must re-run once `onMount` has built the
  // handle. Depending on `onMount`-before-`$effect` source ordering instead would leave an effect
  // that read an undefined `layout` and never ran again — attaching nothing at all.
  let layout = $state<LayoutHandle | undefined>();
  let pressTimer: ReturnType<typeof setTimeout> | undefined;

  // See the file-header note on the `bind:this`-into-a-`Map` risk: a plain record is the
  // documented fallback, populated by `bind:this={nodeEls[node.uri]}` in the markup below.
  const nodeEls: Record<string, SVGGElement> = {};

  const showEdgeLabels = $derived(transform.k >= LAYOUT.edgeLabelZoomThreshold);

  function presentationFor(node: GraphNode) {
    return itemTypePresentation(cfg, node.itemTypeId ?? '');
  }

  /** The item type's own configured name — from configuration, never the catalog (FR-026). */
  function typeNameFor(node: GraphNode): string {
    if (node.itemTypeId === null) return m.graph_node_untyped();
    const declared = cfg.itemTypesById.get(node.itemTypeId);
    return declared
      ? resolveText(
          declared.displayNameSingular,
          locale,
          cfg.defaultInterfaceLocale
        )
      : node.itemTypeId;
  }

  function accessibleName(node: GraphNode): string {
    return m.graph_node_accessible_name({
      label: node.label,
      type: typeNameFor(node)
    });
  }

  /** Dims if EITHER rule dims (design.md D8). */
  function isDimmed(node: GraphNode): boolean {
    const outsideNeighbourhood =
      neighbourhood !== null && !neighbourhood.has(node.uri);
    const outsideLegend =
      legendTypeId !== null && node.itemTypeId !== legendTypeId;
    return outsideNeighbourhood || outsideLegend;
  }

  function edgeDimmed(edge: GraphEdge): boolean {
    if (neighbourhood !== null) {
      if (!neighbourhood.has(edge.source) || !neighbourhood.has(edge.target)) {
        return true;
      }
    }
    if (legendTypeId !== null) {
      const byUri = new Map(nodes.map((n) => [n.uri, n]));
      return (
        byUri.get(edge.source)?.itemTypeId !== legendTypeId &&
        byUri.get(edge.target)?.itemTypeId !== legendTypeId
      );
    }
    return false;
  }

  function pointOf(uri: string): Position {
    return live.get(uri) ?? { x: 0, y: 0 };
  }

  function bounds() {
    const xs = [...live.values()].map((p) => p.x);
    const ys = [...live.values()].map((p) => p.y);
    if (xs.length === 0) return { minX: -1, minY: -1, maxX: 1, maxY: 1 };
    return {
      minX: Math.min(...xs),
      minY: Math.min(...ys),
      maxX: Math.max(...xs),
      maxY: Math.max(...ys)
    };
  }

  function handleKeydown(event: KeyboardEvent, node: GraphNode): void {
    if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      onSelect(node.uri);
      return;
    }
    // Some browsers fire no `contextmenu` for these; the keydown fallback is the keyboard
    // route to the node menu (FR-017, design.md D9).
    if (
      (event.key === 'F10' && event.shiftKey) ||
      event.key === 'ContextMenu'
    ) {
      event.preventDefault();
      const rect = nodeEls[node.uri]?.getBoundingClientRect();
      onMenu(node.uri, rect?.left ?? 0, rect?.bottom ?? 0);
    }
  }

  function handleContextMenu(event: MouseEvent, node: GraphNode): void {
    event.preventDefault();
    onMenu(node.uri, event.clientX, event.clientY);
  }

  /**
   * TOUCH ONLY — a mouse press must never arm this timer. A mouse fires `pointerdown` BEFORE
   * `mousedown`, so `d3-drag` (which binds `mousedown`) gets no chance to disarm it, and once a
   * drag is under way the node tracks the pointer, so `pointerleave` does not reliably fire
   * either. Armed for the mouse, a press-and-hold or a slow drag past `LONG_PRESS_MS` opens the
   * node menu mid-gesture on the primary desktop surface — and the release still fires `click`,
   * so the node is ALSO selected and the item-detail panel opens: one long click, a menu and a
   * panel. The mouse already has its own route to the menu (`contextmenu`) and the keyboard has
   * `handleKeydown`, so restricting the timer to touch loses nothing (FR-017, design.md D9).
   */
  function handlePointerDown(event: PointerEvent, node: GraphNode): void {
    if (event.pointerType === 'mouse') return;
    clearTimeout(pressTimer);
    const { clientX, clientY } = event;
    pressTimer = setTimeout(
      () => onMenu(node.uri, clientX, clientY),
      LONG_PRESS_MS
    );
  }

  function cancelPress(): void {
    clearTimeout(pressTimer);
  }

  onMount(() => {
    if (!svgEl) return;

    for (const [uri, point] of positions) {
      live.set(uri, point);
    }

    viewport = attachViewport(svgEl, (next) => {
      transform = next;
    });
    layout = createLayout({ nodes, edges }, live);
    layout.onTick(() => {
      for (const [uri, point] of layout!.positions()) {
        live.set(uri, point);
      }
    });

    viewport.fit(bounds());
    // Seeded here, once, so the tracking effect below does not reheat a simulation that was
    // just built with exactly this set on its very first run.
    lastDrawn = drawnSignature();
    onReady?.({
      fit: () => viewport?.fit(bounds()),
      zoomIn: () => viewport?.zoomIn(),
      zoomOut: () => viewport?.zoomOut(),
      focusNode: (uri) => nodeEls[uri]?.focus(),
      isPinned: (uri) => layout?.isPinned(uri) ?? false,
      unpin: (uri) => layout?.unpin(uri)
    });

    return () => {
      clearTimeout(pressTimer);
      layout?.stop();
      viewport?.detach();
    };
  });

  // `event.x`/`event.y` here are `d3-drag`'s own `pointer()` reading, taken against the
  // dragged node's PARENT — the pan/zoom `<g>` below, per d3-drag's `defaultContainer`
  // (`this.parentNode`). That parent already carries the live `translate(...) scale(...)`
  // transform, and `pointer()` inverts the element's real screen CTM (which composes every
  // ancestor transform, this one included) — so the reported x/y land ALREADY in graph
  // space, correct at any pan/zoom/page-scroll position with no further arithmetic. Manually
  // re-subtracting `transform.x`/dividing by `transform.k` here, as an earlier draft did,
  // double-applies the same correction the CTM inversion already performed and was verified
  // (empirically, by dragging under a non-identity transform) to throw dragged nodes to the
  // wrong place — confirming that for THIS markup (nodes nested inside the transformed
  // group), passing the coordinates straight through is the correct conversion.
  //
  // `attachNodeDrag` calls this on every 'drag' event and feeds its return straight into
  // `handle.pin(uri, ...)` — which mutates the SIMULATION's own node in place and notifies
  // no one (only `reheat()`, once, on release, does). Without the `live.set(...)` side effect
  // here the dragged node would show no movement at all until the pointer is released.
  /**
   * Drag handlers follow the DRAWN SET. They used to be attached once in `onMount`, which is why
   * the page had to REMOUNT this component whenever the set changed — a newly drawn node would
   * otherwise render undraggable. `nodeEls` is a plain, non-reactive record (see the file
   * header), so this effect depends on `nodes` and reads the record afterwards: `$effect` runs
   * after Svelte has updated the DOM, so a new node's element is already in it.
   */
  $effect(() => {
    const drawn = nodes;
    const handle = layout;
    if (!handle) return;

    const detachers = drawn.flatMap((node) => {
      const element = nodeEls[node.uri];
      if (!element) return [];
      return attachNodeDrag(element, node.uri, handle, (event) => {
        const point = { x: event.x, y: event.y };
        live.set(node.uri, point);
        return point;
      });
    });

    return () => {
      for (const detach of detachers) detach();
    };
  });

  /**
   * The drawn set's CONTENT — which uris/edge-keys are present — never the prop array's own
   * identity (whole-branch review Finding 3, correcting this file's earlier header note, which
   * blamed "every unrelated re-render": compiling this component shows `nodes`/`edges` are
   * plain `$$props` reads with no intervening `$derived`, so the effect below only re-runs when
   * `visibleNodes`/`visibleEdges`' own signals change — `state`, `showHidden`, the member-hidden
   * set — and selecting a node, emphasising a legend type, or opening the menu never reach it at
   * all). Identity is still the wrong comparison, though, WITHIN that narrower band: `visibleNodes`/
   * `visibleEdges` (design.md D5) `.map()` a fresh outer array on every call no matter what —
   * their own "identity is preserved when nothing changed" note there is about reusing each
   * NODE's object, not the outer array — so an identity check would read every legitimate
   * re-run of this effect as a drawn-set change, including hiding or unhiding a node that STAYS
   * revealed (D4): the node's `hidden` flag flips but it is drawn throughout, so the signature
   * (unlike identity) correctly sees no change and skips the reheat.
   */
  function drawnSignature(): string {
    return `${nodes.map((n) => n.uri).join(',')}|${edges.map((e) => e.key).join(',')}`;
  }

  let lastDrawn: string | undefined;

  /**
   * A node that is no longer drawn stops pulling on the ones that are, and the rest settle
   * without it (FR-033). `untrack` is load-bearing: `setGraph` READS `live` (as its seed) and
   * the tick listener registered in `onMount` WRITES it, so tracking that read would make this
   * effect re-run itself forever. The signature read above is what this effect depends on.
   */
  $effect(() => {
    const signature = drawnSignature();
    const handle = layout;
    if (!handle || lastDrawn === undefined || signature === lastDrawn) return;
    lastDrawn = signature;

    // No explicit position copy: `setGraph` reheats, which notifies the `onMount` tick listener,
    // which is what writes the new positions into `live`.
    untrack(() => handle.setGraph({ nodes, edges }, live));
  });
</script>

<!-- role="group", NEVER role="img": ARIA lists `img` among the roles with Presentational
     Children, so every descendant of an `img` is pruned from the accessibility tree — which
     would make the accessible name FR-025 requires on each `role="button"` node undefined
     behaviour, while every test still passed (`getByRole` computes each element's role
     independently and does not model children-presentational pruning). `group` exposes its
     children and still carries this label. -->
<svg
  bind:this={svgEl}
  class="graph-canvas"
  role="group"
  aria-label={m.graph_canvas_label()}
  data-testid="graph-canvas"
>
  <defs>
    <marker
      id="graph-arrow"
      viewBox="0 0 10 10"
      refX="18"
      refY="5"
      markerWidth="6"
      markerHeight="6"
      orient="auto-start-reverse"
    >
      <path d="M0 0 L10 5 L0 10 z" fill="var(--color-border)" />
    </marker>
  </defs>

  <g transform="translate({transform.x} {transform.y}) scale({transform.k})">
    {#each edges as edge (edge.key)}
      {@const from = pointOf(edge.source)}
      {@const to = pointOf(edge.target)}
      <g
        class="graph-edge"
        data-testid={`graph-edge-${edge.key}`}
        data-dimmed={String(edgeDimmed(edge))}
        data-hidden-item={String(edge.hidden)}
      >
        <line
          x1={from.x}
          y1={from.y}
          x2={to.x}
          y2={to.y}
          marker-end="url(#graph-arrow)"
        />
        {#if showEdgeLabels && edge.label !== null}
          <text
            class="graph-edge-label"
            data-testid={`graph-edge-label-${edge.label}`}
            x={(from.x + to.x) / 2}
            y={(from.y + to.y) / 2}
            text-anchor="middle">{edge.label}</text
          >
        {/if}
      </g>
    {/each}

    {#each nodes as node (node.uri)}
      {@const point = pointOf(node.uri)}
      {@const presentation = presentationFor(node)}
      {@const Icon = resolveIcon(presentation.icon, cfg.fallback.icon)}
      <!-- nodeEls is deliberately a plain, non-reactive Record (the documented
           Map-index-binding fallback, see file header); the element is still assigned
           correctly on every mount, so the dev-mode advisory below is expected noise. Verified
           empirically (142 real console.warn calls across this file's own test suite with the
           ignore below removed) that binding_property_non_reactive DOES fire for this exact
           binding — eslint's own static heuristic for "would this warn" does not flag a
           computed-key index (record[key]) into a plain outer-scope object the way the real
           compiler's runtime check does, hence the disable line just below. -->
      <!-- eslint-disable-next-line svelte/no-unused-svelte-ignore -->
      <!-- svelte-ignore binding_property_non_reactive -->
      <g
        bind:this={nodeEls[node.uri]}
        class="graph-node"
        role="button"
        tabindex="0"
        aria-label={accessibleName(node)}
        aria-pressed={selectedUri === node.uri}
        data-testid={`graph-node-${node.uri}`}
        data-selected={String(selectedUri === node.uri)}
        data-dimmed={String(isDimmed(node))}
        data-hidden-item={String(node.hidden)}
        transform="translate({point.x} {point.y})"
        style:--graph-node-type-color={presentation.color}
        onclick={() => onSelect(node.uri)}
        onkeydown={(event) => handleKeydown(event, node)}
        oncontextmenu={(event) => handleContextMenu(event, node)}
        onpointerdown={(event) => handlePointerDown(event, node)}
        onpointerup={cancelPress}
        onpointerleave={cancelPress}
      >
        <!-- The WHOLE name, on the group rather than on the label `<text>`, so the browser's own
             tooltip answers over the disc, the icon AND the label alike (FR-031's "anywhere on
             it, not only over the drawn label") — while the label element's text content stays
             the truncated form alone (design.md D9). First child by SVG convention. `aria-label`
             on the group outranks this in the accessible-name computation, so the node's
             announced name is unchanged. "The label alike" needs `.graph-node-label` below to
             carry NO `pointer-events: none` — it used to, which blocked the label's own hover
             from ever reaching this `<title>`, so only the disc/icon answered even though the
             label is the very part of the node a member points at to read what got cut off
             (whole-branch review Finding 2; see that rule's own comment). -->
        <title>{node.label}</title>
        <circle class="graph-node-disc" r="18" />
        <svg class="graph-node-icon" x="-8" y="-8" width="16" height="16">
          <Icon size={16} />
        </svg>
        <text class="graph-node-label" y="34" text-anchor="middle">
          {node.label.length > 24 ? `${node.label.slice(0, 23)}…` : node.label}
        </text>
      </g>
    {/each}
  </g>
</svg>

<style>
  .graph-canvas {
    display: block;
    width: 100%;
    height: 100%;
    background: var(--color-bg);
    touch-action: none;
  }

  .graph-edge line {
    stroke: var(--color-border);
    stroke-width: 1.5;
  }

  .graph-edge-label {
    fill: var(--color-text-faint);
    font-family: var(--font-sans);
    font-size: 10px;
  }

  .graph-node {
    cursor: pointer;
  }

  .graph-node-disc {
    fill: var(--color-surface);
    stroke: var(--graph-node-type-color);
    stroke-width: 2;
  }

  .graph-node-icon {
    color: var(--graph-node-type-color);
    pointer-events: none;
  }

  /* Deliberately NO `pointer-events: none` here (whole-branch review Finding 2): this text sits
     well below the disc (`y="34"` against the disc's own r="18"), so an earlier `none` here left
     the label answering no hover at all — nothing else is drawn underneath it to fall through
     to — which meant the group's `<title>` (FR-031) never fired over the very element a member
     points at to read the part that got truncated. The default `pointer-events: visiblePainted`
     hits only the glyphs' own painted pixels, not this element's full bounding box, so this does
     not reopen a hit-testing conflict with a neighbouring node the removed rule was guarding
     against. */
  .graph-node-label {
    fill: var(--color-text);
    font-family: var(--font-sans);
    font-size: 11px;
  }

  .graph-node:focus-visible .graph-node-disc {
    outline: none;
    stroke: var(--color-accent);
    filter: drop-shadow(var(--focus-ring-accent));
  }

  /* Selection ring — accent, and never dimmed (design.md D6/D8). */
  .graph-node[data-selected='true'] .graph-node-disc {
    stroke: var(--color-accent);
    stroke-width: 3;
  }

  /* Dimming is the ONE emphasis mechanism; the two rules that trigger it are computed in
     script and collapse into this single attribute. */
  .graph-node[data-dimmed='true'],
  .graph-edge[data-dimmed='true'] {
    opacity: 0.22;
  }

  /* A revealed hidden item stays visibly distinct from an ordinary one (FR-013). */
  .graph-node[data-hidden-item='true'] .graph-node-disc,
  .graph-edge[data-hidden-item='true'] line {
    stroke-dasharray: 4 3;
    opacity: 0.65;
  }
</style>
