<script lang="ts">
  /**
   * GraphViewPage — the document graph view's content root (openspec change
   * `document-graph-visualizer`, design.md D1/D8/D11/D12). Pinned by
   * `GraphViewPage.svelte.test.ts`. Composes the header, toolbar, canvas, legend, every state
   * screen, the node menu, the raw-data popover, the download, and the frozen item-detail seam.
   * Its ONLY props — `{ workspaceId, graphId }` — are exactly what Task 16's route passes.
   *
   * CONTENT ROOT, not just a wrapper: `.graph-page` sets `position: relative` because
   * `ItemDetailPanel` positions itself absolutely over the trailing edge and REQUIRES its host
   * to establish a positioned containing block (that component's own header, "LAYOUT
   * PRECONDITION"). This is the same arrangement `Dashboard.svelte` uses, including the
   * `{#key context.selectionEpoch}` remount so re-clicking the node the panel is already open on
   * resets its drill-down, and the same `context.selectedUri ?? ''` defensive coalescing
   * `Dashboard.svelte` uses for the seam's `itemUri` prop (a placeholder never actually rendered,
   * since the panel only mounts once `selectedUri !== null` — kept because repeated property
   * access through a class getter (`context.selectedUri`) inside an `{#if}` guard is not
   * something this codebase's own precedent trusts TypeScript to narrow through the template).
   *
   * THE SEAM IS FROZEN: `ItemDetailPanel` gets exactly `{ workspaceId, itemUri, onClose }` —
   * never widened, never renamed. This page supplies a positioned host and nothing else; it
   * performs no fetch or parse for the panel's content, and selecting a node never re-reads the
   * graph (FR-014) — `GraphViewContext` has no refetch path at all (its own header).
   *
   * THE FEATURE SWITCH is read HERE, from the resolved configuration, and handed to
   * `context.load()` as a plain boolean — so the store stays config-free and the off state is a
   * page rather than a redirect, which is what lets a stale shared link explain itself (D12,
   * FR-024). `GraphViewContext.load` returns BEFORE calling either backend fetcher when
   * `enabled` is false — the off state structurally never reads the graph.
   *
   * STATE NARROWING: `context.state` is a discriminated union read through a class getter, not
   * a plain local. Repeating `context.state.status === 'x'` across an `{#if}/{:else if}` chain
   * narrows the BOOLEAN check fine, but reading a variant-only field (`.httpStatus`, `.model`)
   * afterward needs a snapshot — this file follows `AdminPage.svelte`'s/`Dashboard.svelte`'s own
   * established idiom (`{@const state = context.state}` as the first child of the branch whose
   * condition already established the variant) rather than inventing a different pattern.
   *
   * GRAPHCANVAS RE-PROPS ON VISIBLE-SET CHANGE; IT NO LONGER REMOUNTS FOR IT (design.md D10 —
   * supersedes an earlier carried-forward review requirement of the same name). `GraphCanvas`
   * now tracks its own `nodes`/`edges` props IN PLACE: an effect inside it keyed on a uri/
   * edge-key SIGNATURE calls `LayoutHandle.setGraph` whenever the drawn set actually changes,
   * and a second effect re-attaches `attachNodeDrag` per node CURRENTLY drawn, so a revealed
   * node is draggable and pulls on its links immediately — see `GraphCanvas.svelte`'s own header
   * for both. This closes the gap the previous arrangement worked around: `LayoutHandle` used to
   * have no "add a node to the running simulation" operation, so `context.showHidden` flipping
   * to `true` (at the time, the only thing that changed which nodes/edges belong to
   * `context.visibleNodes`/`visibleEdges` while `context.state.status` stayed `'ready'` — member
   * hiding/unhiding, added later in this same change, now does too) would have rendered the
   * newly-revealed node but left it undraggable and physics-frozen, its edges exerting no link
   * force. The canvas below used to be wrapped in `{#key context.showHidden}` to force a fresh
   * instance for exactly that boolean; `LayoutHandle.setGraph` (Task 3) closed the gap, so that
   * key is gone — a reveal now carries every dragged position and pin across, and (`GraphCanvas`'s
   * `viewport.fit` call being mount-only, never repeated on a re-settle) no longer re-fits the
   * camera out from under the member on every toggle. `legendTypeId` and `selectedUri` were never
   * keyed on either, and still are not (they only ever DIM or ring a node that is already drawn —
   * see `GraphCanvas.svelte`'s own "DIMMING" header note). Any OTHER transition away from
   * `'ready'` (a reload, a retry, a `graphId` change) still destroys and recreates the whole
   * toolbar+canvas+legend block via the surrounding `{#if}/{:else if}` chain itself, so nothing
   * further is keyed on `graphId`/`context.state` here.
   *
   * FOCUS RETURN ON EVERY DISMISSAL (carried-forward review requirement, FR-025): both
   * `NodeContextMenu` and `RawDataPopover` fire `onDismiss` with no origin information — this
   * page owns the actual `GraphCanvasApi.focusNode` call. The subtlety: `NodeContextMenu` fires
   * `onDismiss` AFTER calling the chosen item's `onSelect` (its own "DISMISSAL" header), and
   * `context.showRawData()` clears the store's OWN `context.menu` as part of its own transition
   * to the popover. Reading `context.menu?.uri` from `dismissMenu` would therefore already read
   * `undefined` by the time `onDismiss` runs for the "show raw data" route, stranding focus on
   * exactly the case that matters most. `menuAnchor` is a plain (non-`$state`) bookkeeping
   * variable set only when a menu opens and read only by `dismissMenu`/`downloadRawData`,
   * entirely independent of `context.menu`'s own lifecycle, so it survives being cleared out
   * from under it. `popoverPosition` exists for the identical reason one level further down —
   * see its own header below.
   *
   * THE DOWNLOAD obeys the popup-blocker contract: `window.open('about:blank')` runs
   * SYNCHRONOUSLY inside the click handler (menu item click -> `handleSelect` ->
   * `item.onSelect` -> here, all one synchronous call stack), and the shared `fillTab` helper
   * ($lib/shell/api's barrel — not its `./new-tab` leaf, per this feature's barrel-only import
   * rule) fills it after the `await`. A `null` tab is reported truthfully (FR-019) rather than
   * failing silently.
   *
   * THE RETRY BUTTON in the error state (`m.graph_state_error_retry`) is wired to a real
   * handler — `() => context.load(graphId, featureEnabled)`, the exact same call the mount
   * effect makes — rather than left as inert catalog copy: FR-021 does not mandate a retry
   * action, but the key exists because it matches this app's established failed-state pattern
   * (`dashboard_error_retry`, `item_detail_error_retry`), and an unused catalog key is YAGNI
   * debt a review would flag.
   */
  import { flushSync } from 'svelte';

  import { config, itemTypePresentation, resolveText } from '$lib/config';
  import { GraphViewContext } from '$lib/graph-view';
  import { fillTab } from '$lib/shell/api';
  import { ArrowLeft } from '$lib/components/icons';
  import ItemDetailPanel from '$lib/components/item-detail/ItemDetailPanel.svelte';
  import { m } from '$lib/paraglide/messages';
  import { getLocale } from '$lib/paraglide/runtime';

  import GraphCanvas, { type GraphCanvasApi } from './GraphCanvas.svelte';
  import GraphLegend, { type LegendEntry } from './GraphLegend.svelte';
  import NodeContextMenu from './NodeContextMenu.svelte';
  import RawDataPopover from './RawDataPopover.svelte';

  let { workspaceId, graphId }: { workspaceId: string; graphId: string } =
    $props();

  const context = new GraphViewContext();

  let canvasApi: GraphCanvasApi | undefined = $state();
  /** The reveal switch, so focus has somewhere to land when hiding destroys the node the menu
   *  was opened on (FR-032, design.md D11). */
  let hiddenSwitchEl: HTMLButtonElement | undefined = $state();
  let downloadError = $state<string | null>(null);

  /** The currently open menu's node and anchor point — see the file header "FOCUS RETURN ON
   *  EVERY DISMISSAL". Read by `dismissMenu` (focus target) and `downloadRawData` (which node's
   *  data). Deliberately NOT `context.menu`: both menu actions clear that themselves as part of
   *  their own effect (`context.showRawData()`'s own body; `downloadRawData` doesn't need to,
   *  since `dismissMenu` — called right after either action via `onDismiss` — already does), so
   *  reading it back afterward would already see `null`. */
  let menuAnchor: { uri: string; x: number; y: number } | null = null;
  /**
   * The raw-data popover's anchor, captured from `menuAnchor` at the instant "show raw data" is
   * chosen (below) — NOT read from `context.menu` at render time, which by then is already
   * `null` for the same reason `menuAnchor` exists (`context.showRawData()` clears it as part
   * of its own transition to the popover). Without this capture, the popover would silently
   * anchor at the hardcoded `?? 120` fallback on every single normal open, never at the node it
   * belongs to. `$state`, unlike `menuAnchor`: this one IS read directly in the template
   * (the popover's `x`/`y` props below), so the compiler needs to track it to re-render.
   */
  let popoverPosition = $state<{ x: number; y: number } | null>(null);

  const configState = $derived(config.state);
  const cfg = $derived(
    configState.status === 'active' ? configState.resolved : null
  );
  /** Absent section or key resolves to on; a non-active config offers nothing (FR-024). */
  const featureEnabled = $derived(
    configState.status === 'active'
      ? configState.resolved.features.documentGraphView
      : false
  );

  // Loads on mount and again whenever the route's graph or the resolved switch changes. Both
  // are read synchronously inside the effect so Svelte tracks them.
  $effect(() => {
    const id = graphId;
    const enabled = featureEnabled;
    context.load(id, enabled).catch(() => {
      // SessionExpiredError: authFetch already redirected to sign-in. Every other failure is
      // already surfaced through context.state, so this catch only prevents an unhandled
      // rejection.
    });
  });

  const documentsHref = $derived(`/w/${workspaceId}/documents`);

  /** The frozen seam's `itemUri` — see the file header on why this is a coalesced `$derived`
   *  rather than a template-narrowed `context.selectedUri` read directly. */
  const detailPanelItemUri = $derived(context.selectedUri ?? '');

  const neighbourhood = $derived(
    context.selectedUri === null
      ? null
      : context.neighbourhood(context.selectedUri)
  );

  /**
   * One entry per item type PRESENT in the graph, counted over the currently visible nodes,
   * named from configuration (never the catalog) and colored by `itemTypePresentation` — so an
   * undeclared token gets the generic fallback and no token is special-cased (FR-004, FR-010,
   * FR-026).
   */
  const legendEntries = $derived.by<LegendEntry[]>(() => {
    if (cfg === null) return [];
    const locale = getLocale();
    // A one-shot local tally built and consumed entirely within this call, never stored or
    // read reactively — mirrors `GraphViewContext.visibleEdges`'s identical `new Set(...)`
    // precedent (`src/lib/graph-view/context.svelte.ts`).
    // eslint-disable-next-line svelte/prefer-svelte-reactivity
    const counts = new Map<string | null, number>();
    for (const node of context.visibleNodes) {
      counts.set(node.itemTypeId, (counts.get(node.itemTypeId) ?? 0) + 1);
    }

    return [...counts.entries()].map(([itemTypeId, count]) => {
      const presentation = itemTypePresentation(cfg, itemTypeId ?? '');
      const declared =
        itemTypeId === null ? undefined : cfg.itemTypesById.get(itemTypeId);
      return {
        itemTypeId,
        label: declared
          ? resolveText(
              declared.displayNamePlural,
              locale,
              cfg.defaultInterfaceLocale
            )
          : (itemTypeId ?? m.graph_node_untyped()),
        color: presentation.color,
        icon: presentation.icon,
        count
      };
    });
  });

  /**
   * The open node's menu. The two raw-data actions are the same for every node; the ones after
   * them — FR-020's planned slot, cashed in — depend on the node it was opened on (design.md D3,
   * D13): "Hide node" when it is drawn normally, "Unhide node" when the member hid it, and
   * NOTHING when the graph content itself marks it hidden, because the reveal switch already
   * governs that node and hiding it again would do nothing observable (FR-030); then "Unfix node"
   * when the member is currently holding this node in place (FR-034). The two conditions are
   * independent — a revealed, content-hidden node that has been dragged gets the release entry
   * and no visibility entry.
   *
   * "Show raw data" captures the popover's anchor here, before `context.showRawData()` clears
   * `context.menu` (see `popoverPosition`'s own header).
   *
   * READS `context.menu` DIRECTLY, as its very first statement — NOT through an intervening
   * derived that looks the node up by uri, which is what an earlier version of this file did
   * (a `menuNode = $derived.by(...)` computed here first, then read by this derived). That
   * indirection is what broke `isPinned`'s re-ask, and it is worth spelling out exactly why,
   * since it is easy to reintroduce by "tidying" this derived the same way again:
   * `context.openMenu` always assigns a FRESH `{uri, x, y}` object, so `context.menu`'s write
   * version advances on EVERY open, including a re-open of the SAME node — that is the one
   * signal in this whole page guaranteed to change exactly when "the menu just appeared" is
   * true. A derived that looked the node up first (`context.visibleNodes.find(...)`) recomputed
   * on every such open too, but `visibleNodes` deliberately preserves a node's object identity
   * across reads when its effective `hidden` flag is unchanged (design.md D5's "the common case
   * allocates nothing") — so reopening the SAME node's menu, with its hidden flag unchanged,
   * made that intervening derived recompute to the IDENTICAL reference it returned last time it
   * was actually read. Svelte's derived skips notifying dependents when a recompute returns an
   * unchanged value, so a derived reading ONLY that intervening one (never `context.menu`
   * itself) never re-ran on such a reopen — `isPinned` below answered with whatever it returned
   * the FIRST time that node's menu was opened, silently, for as long as the node's hidden flag
   * stayed put (whole-branch review Finding 1; regression tests: the
   * "menuItems re-asks the canvas on every reopen" describe block in this file's test suite).
   */
  const menuItems = $derived.by(() => {
    const open = context.menu;

    const items = [
      {
        id: 'show',
        label: m.graph_menu_show_raw(),
        onSelect: () => {
          popoverPosition = menuAnchor;
          context.showRawData();
        }
      },
      {
        id: 'download',
        label: m.graph_menu_download_raw(),
        onSelect: downloadRawData
      }
    ];

    if (open === null) return items;
    // As-currently-DRAWN, so `node.hidden` is the effective flag the store projects (D5).
    const node =
      context.visibleNodes.find((candidate) => candidate.uri === open.uri) ??
      null;
    if (node === null) return items;

    const userHidden = context.isUserHidden(node.uri);
    // `node.hidden` is the EFFECTIVE flag; content-hidden is what is left once the member's own
    // mark is discounted. This gate covers the VISIBILITY entry only — a content-hidden node the
    // member has revealed and then dragged still gets its release entry below.
    if (!(node.hidden && !userHidden)) {
      items.push(
        userHidden
          ? {
              id: 'unhide',
              label: m.graph_menu_unhide_node(),
              onSelect: () => context.unhideNode(node.uri)
            }
          : {
              id: 'hide',
              label: m.graph_menu_hide_node(),
              onSelect: () => context.hideNode(node.uri)
            }
      );
    }

    // The release entry, offered ONLY while the member is holding this node (FR-034). The
    // pinned truth is `fx`/`fy` inside the simulation, asked through the canvas seam rather than
    // mirrored into the store, so the two can never disagree (design.md D13).
    //
    // `isPinned` is a plain call, not reactive state. What makes this `$derived` re-ask on every
    // open is `open` above, read directly from `context.menu` with nothing interposed — see this
    // derived's own header for the full mechanism and the regression it fixes.
    if (canvasApi?.isPinned(node.uri)) {
      items.push({
        id: 'unfix',
        label: m.graph_menu_unfix_node(),
        onSelect: () => canvasApi?.unpin(node.uri)
      });
    }

    return items;
  });

  function openNodeMenu(uri: string, x: number, y: number): void {
    menuAnchor = { uri, x, y };
    context.openMenu(uri, x, y);
  }

  function dismissMenu(): void {
    const anchor = menuAnchor;
    menuAnchor = null;
    context.closeMenu();
    if (anchor === null) return;

    // Hiding is the first menu action that can destroy the node focus is meant to return to.
    // `GraphCanvasApi.focusNode` is `nodeEls[uri]?.focus()` — a silent no-op for an element that
    // has left the DOM, which would drop focus to <body>. The reveal switch is where the node
    // went, and its label states the count that just changed (FR-032, design.md D11).
    if (context.visibleNodes.some((node) => node.uri === anchor.uri)) {
      canvasApi?.focusNode(anchor.uri);
      return;
    }
    // The switch is `disabled` while nothing is hidden; focusing it before Svelte has applied the
    // state change that just enabled it would silently do nothing.
    flushSync();
    hiddenSwitchEl?.focus();
  }

  function dismissPopover(): void {
    const uri = context.popoverUri;
    popoverPosition = null;
    context.closePopover();
    if (uri !== null) canvasApi?.focusNode(uri);
  }

  /**
   * ESCAPE PRECEDENCE (design.md D8: "Escape closes the menu or popover first, deselects
   * second"), owned HERE because it cannot be owned anywhere else.
   *
   * `NodeContextMenu`, `RawDataPopover` and `ItemDetailPanel` each register their own
   * unconditional `keydown` listener on `document`, and `preventDefault()` does not stop a
   * SIBLING listener on the same target. With a node selected (panel open) and its raw-data
   * popover open, one Escape therefore dismissed the popover AND closed the panel AND
   * deselected — losing the neighbourhood emphasis in the same keystroke (measured; the
   * regression test's RED run showed `data-selected` flipping to `false` on the first press).
   * `ItemDetailPanel` is a frozen seam and must not be modified, so this page pre-empts the
   * keystroke instead.
   *
   * CAPTURE PHASE ON `document`, and this handler performs the dismissal itself. A capture
   * listener on `document` runs before the event reaches any descendant, and
   * `stopPropagation()` there halts the dispatch before the bubble pass ever returns to
   * `document` — which is precisely what keeps the panel's listener from firing, but it also
   * means the overlay's OWN listener never runs either. Hence `dismissMenu`/`dismissPopover`
   * are called from here. The overlays keep their listeners for every other host (and their own
   * component tests); this page simply decides the order for the one screen that stacks them.
   *
   * When no overlay is open the handler does nothing at all, so Escape reaches the panel on the
   * first press exactly as before.
   */
  $effect(() => {
    function handleEscapeCapture(event: KeyboardEvent): void {
      if (event.key !== 'Escape') return;

      if (context.popoverUri !== null) {
        event.preventDefault();
        event.stopPropagation();
        dismissPopover();
        return;
      }
      if (context.menu !== null) {
        event.preventDefault();
        event.stopPropagation();
        dismissMenu();
      }
    }

    document.addEventListener('keydown', handleEscapeCapture, true);
    return () =>
      document.removeEventListener('keydown', handleEscapeCapture, true);
  });

  /**
   * FR-019. `window.open` MUST run synchronously here, inside the click handler — a call made
   * after an `await` is popup-blocked (`$lib/shell/api/new-tab`'s own header). A `null` tab
   * means the browser refused, and that is reported rather than silently swallowed. Reads
   * `menuAnchor`, not `context.menu`, since `NodeContextMenu` calls `onDismiss` (-> `dismissMenu`)
   * right after this returns — see the file header.
   */
  function downloadRawData(): void {
    const uri = menuAnchor?.uri;
    if (uri === undefined) return;

    const tab = window.open('about:blank');

    if (tab === null) {
      downloadError = m.graph_download_popup_blocked();
      return;
    }

    downloadError = null;
    void fillTab(
      tab,
      async () =>
        new Blob([context.rawDataFor(uri)], { type: 'application/ld+json' })
    ).catch(() => {
      downloadError = m.graph_download_popup_blocked();
    });
  }
</script>

<div class="graph-page" data-testid="graph-page">
  <header class="graph-header">
    <!-- eslint-disable-next-line svelte/no-navigation-without-resolve -- href is a runtime pathname built from the given workspaceId (the existing documents route); resolve() can't type-check a fully dynamic path, and the app has no paths.base to prefix (svelte.config.js) — same precedent as DashboardState.svelte / ShellNav.svelte / UserIdentity.svelte. -->
    <a class="back-link" href={documentsHref}>
      <ArrowLeft size={14} />
      {m.graph_back_to_documents()}
    </a>
    {#if context.documentName}
      <h2 class="document-name">{context.documentName}</h2>
    {/if}
  </header>

  {#if context.state.status === 'off'}
    <div class="graph-state" data-testid="graph-state-off">
      <h3>{m.graph_state_off_title()}</h3>
      <p>{m.graph_state_off_body()}</p>
    </div>
  {:else if context.state.status === 'loading' || context.state.status === 'idle'}
    <div class="graph-state" data-testid="graph-state-loading">
      <p role="status">{m.graph_state_loading()}</p>
    </div>
  {:else if context.state.status === 'empty'}
    <div class="graph-state" data-testid="graph-state-empty">
      <h3>{m.graph_state_empty_title()}</h3>
      <p>{m.graph_state_empty_body()}</p>
    </div>
  {:else if context.state.status === 'forbidden'}
    <div class="graph-state" data-testid="graph-state-forbidden">
      <h3>{m.graph_state_forbidden_title()}</h3>
      <p>{m.graph_state_forbidden_body()}</p>
    </div>
  {:else if context.state.status === 'notFound'}
    <div class="graph-state" data-testid="graph-state-not-found">
      <h3>{m.graph_state_not_found_title()}</h3>
      <p>{m.graph_state_not_found_body()}</p>
    </div>
  {:else if context.state.status === 'error'}
    {@const state = context.state}
    <div class="graph-state" data-testid="graph-state-error" role="alert">
      <h3>{m.graph_state_error_title()}</h3>
      <p>
        {state.httpStatus === null
          ? m.graph_state_error_body_unknown()
          : m.graph_state_error_body({ status: state.httpStatus })}
      </p>
      <button
        type="button"
        class="state-retry"
        onclick={() => context.load(graphId, featureEnabled)}
      >
        {m.graph_state_error_retry()}
      </button>
    </div>
  {:else if context.state.status === 'ready' && cfg !== null}
    {@const state = context.state}
    {@const activeCfg = cfg}
    {#if context.isLargeGraph}
      <p class="large-notice" data-testid="graph-large-notice">
        {m.graph_state_large_notice({ count: state.model.nodes.length })}
      </p>
    {/if}

    <div class="graph-toolbar">
      <button type="button" onclick={() => canvasApi?.fit()}>
        {m.graph_toolbar_fit()}
      </button>
      <button type="button" onclick={() => canvasApi?.zoomIn()}>
        {m.graph_toolbar_zoom_in()}
      </button>
      <button type="button" onclick={() => canvasApi?.zoomOut()}>
        {m.graph_toolbar_zoom_out()}
      </button>
      <button
        bind:this={hiddenSwitchEl}
        type="button"
        class="hidden-switch"
        role="switch"
        aria-checked={context.showHidden}
        disabled={context.hiddenCount === 0}
        onclick={() => context.toggleHidden()}
      >
        {m.graph_toolbar_show_hidden({ count: context.hiddenCount })}
      </button>
    </div>

    {#if downloadError}
      <p class="download-error" role="alert" data-testid="graph-download-error">
        {downloadError}
      </p>
    {/if}

    <div class="graph-body">
      <!-- NO `{#key}` here: `GraphCanvas` tracks its own drawn set now (design.md D10). It was
           keyed on `context.showHidden` only because `LayoutHandle` had no way to change a
           running simulation, so a revealed node would have rendered undraggable and
           physics-frozen. `LayoutHandle.setGraph` closed that gap; keying here again would
           discard the member's dragged positions and re-fit the camera on every reveal. -->
      <GraphCanvas
        nodes={context.visibleNodes}
        edges={context.visibleEdges}
        positions={state.positions}
        cfg={activeCfg}
        locale={getLocale()}
        selectedUri={context.selectedUri}
        {neighbourhood}
        legendTypeId={context.legendTypeId}
        onSelect={(uri) => context.select(uri)}
        onMenu={openNodeMenu}
        onReady={(api) => (canvasApi = api)}
      />

      <div class="legend-slot">
        <GraphLegend
          entries={legendEntries}
          activeTypeId={context.legendTypeId}
          hiddenCount={context.hiddenCount}
          danglingCount={context.danglingCount}
          onSelectType={(id) => context.setLegendType(id)}
        />
      </div>
    </div>

    {#if context.menu}
      <NodeContextMenu
        x={context.menu.x}
        y={context.menu.y}
        items={menuItems}
        onDismiss={dismissMenu}
      />
    {/if}

    {#if context.popoverUri}
      {@const popoverUri = context.popoverUri}
      <RawDataPopover
        json={context.rawDataFor(popoverUri)}
        x={popoverPosition?.x ?? 120}
        y={popoverPosition?.y ?? 120}
        onCopy={(text) => void navigator.clipboard?.writeText?.(text)}
        onDismiss={dismissPopover}
      />
    {/if}

    {#if context.selectedUri !== null}
      <!-- Same-node reselect reset (see GraphViewContext.selectionEpoch) — the frozen
           three-prop seam, never widened. -->
      {#key context.selectionEpoch}
        <ItemDetailPanel
          {workspaceId}
          itemUri={detailPanelItemUri}
          onClose={() => context.clearSelection()}
        />
      {/key}
    {/if}
  {/if}
</div>

<style>
  .graph-page {
    display: flex;
    height: 100%;
    min-height: 0;
    flex-direction: column;
    /* Establishes the positioned containing block ItemDetailPanel's absolutely-positioned
       root requires (that component's own header, "CONTAINER"), hosted on the WHOLE content
       root so the panel spans header, toolbar and canvas together — exactly as
       Dashboard.svelte does. An absolutely positioned child is out of flow, so this never
       reflows the canvas beside it. */
    position: relative;
  }

  .graph-header {
    display: flex;
    align-items: baseline;
    gap: 0.75rem;
    padding-block-end: 0.625rem;
  }

  .back-link {
    display: inline-flex;
    align-items: center;
    gap: 0.3125rem;
    color: var(--color-text-muted);
    font-size: 0.8125rem;
    text-decoration: none;
  }

  .back-link:hover {
    color: var(--color-text);
  }

  .document-name {
    margin: 0;
    color: var(--color-text);
    font-size: 0.9375rem;
    font-weight: 600;
  }

  .graph-toolbar {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 0.375rem;
    padding-block-end: 0.5rem;
  }

  .graph-toolbar button {
    padding: 0.25rem 0.5rem;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-control);
    background: var(--color-surface);
    color: var(--color-text);
    font: inherit;
    font-size: 0.75rem;
    cursor: pointer;
  }

  .graph-toolbar button:hover:not(:disabled) {
    background: var(--color-hover);
  }

  .graph-toolbar button:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  /* The hidden-items switch follows FilterControl.svelte's `role="switch"` idiom: an iOS-style
     track/knob rendered as CSS-generated content on a border-less, background-less button, so
     the accessible name stays exactly the interpolated label (that component's own header). It
     additionally supports `:disabled` (FilterControl's own switches never need to), for the
     present-but-inert-at-zero posture FR-013 requires. */
  .hidden-switch {
    position: relative;
  }

  /* QUALIFIED WITH `.graph-toolbar button` ON PURPOSE. `.graph-toolbar button` above sets
     `padding: 0.25rem 0.5rem` at specificity (0,1,1); a bare `.hidden-switch` rule is (0,1,0)
     and LOSES, so the room reserved here for the track was silently discarded and the
     absolutely-positioned `::before` painted straight over the first ~30px of the label
     ("Show hidden items (2)" read as "hidden items (2)"). The DOM text was complete the whole
     time, which is why every gate passed — only the paint was wrong.

     44px, NOT FilterControl.svelte's 36px. That component's track sits at `left: 0` on a
     button with no horizontal padding and no border, so 30px of track + 6px of gap is exactly
     36px. This track is inset to `left: 0.5rem` to line up with the toolbar button's own 8px
     padding, so the same 6px gap needs 8 + 30 + 6. At 36px the label's first glyph would still
     sit 2px under the track's right edge (measured). */
  .graph-toolbar button.hidden-switch {
    padding-inline-start: 2.75rem; /* 44px = 8px inset + 30px track + 6px gap to the label */
  }

  .hidden-switch::before {
    content: '';
    position: absolute;
    top: 50%;
    left: 0.5rem;
    width: 1.875rem; /* 30px */
    height: 1.0625rem; /* 17px */
    border-radius: 999px;
    background: var(--color-border);
    transform: translateY(-50%);
    transition: background-color 0.15s ease;
  }

  .hidden-switch::after {
    content: '';
    position: absolute;
    top: 50%;
    left: 0.625rem;
    width: 0.8125rem; /* 13px */
    height: 0.8125rem;
    border-radius: 50%;
    background: var(--color-surface);
    /* FilterControl.svelte's own knob shadow — literal, not a token (that component's own
       identical comment). */
    box-shadow: 0 1px 2px rgba(0, 0, 0, 0.2);
    transform: translateY(-50%);
    transition:
      transform 0.15s ease,
      background-color 0.15s ease;
  }

  .hidden-switch[aria-checked='true']::before {
    background: var(--color-accent);
  }

  .hidden-switch[aria-checked='true']::after {
    background: var(--color-accent-contrast);
    transform: translate(0.8125rem, -50%);
  }

  .hidden-switch:disabled {
    color: var(--color-text-faint);
    cursor: not-allowed;
  }

  .hidden-switch:disabled::before {
    opacity: 0.5;
  }

  .graph-body {
    position: relative;
    flex: 1;
    min-height: 0;
  }

  .legend-slot {
    position: absolute;
    inset-block-start: 0.625rem;
    inset-inline-start: 0.625rem;
    /* The legend visually sits OVER the canvas. Without this, a node whose simulated force
       layout happens to place it underneath the legend's box becomes permanently unclickable
       (measured: a real click against such a node reports the legend's own root "intercepts
       pointer events", even though nothing there is actually being clicked). The wrapper and
       every non-interactive part of the legend (background, footer counts, the deliberately
       non-interactive untyped entry — GraphLegend.svelte's own "NEVER A FILTER" header) pass
       pointer events straight through to the canvas beneath; only the legend's own real
       controls opt back in below. */
    pointer-events: none;
  }

  /* Reaches into GraphLegend's own scoped markup — its clickable entries are real `<button>`s
     (class `legend-entry`), while the non-interactive untyped entry is a `<div>` sharing that
     same class (GraphLegend.svelte's own header note) — the tag qualifier is what keeps that
     one correctly pass-through rather than reintroducing the exact click-blocking problem this
     rule exists to fix. */
  .legend-slot :global(button.legend-entry) {
    pointer-events: auto;
  }

  .graph-state {
    display: flex;
    flex: 1;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 0.375rem;
    color: var(--color-text-muted);
    text-align: center;
  }

  .graph-state h3 {
    margin: 0;
    color: var(--color-text);
    font-size: 0.9375rem;
  }

  .graph-state p {
    margin: 0;
    max-width: 28rem;
    font-size: 0.8125rem;
  }

  .state-retry {
    padding: 0.5rem 1rem;
    border: 1px solid var(--color-accent-line);
    border-radius: var(--radius-control);
    background: var(--color-accent-soft);
    color: var(--color-accent);
    font: inherit;
    font-weight: 600;
    cursor: pointer;
  }

  .state-retry:hover {
    background: var(--color-accent-line);
  }

  .state-retry:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .large-notice,
  .download-error {
    margin: 0 0 0.5rem;
    padding: 0.4375rem 0.625rem;
    border-radius: var(--radius-control);
    font-size: 0.8125rem;
  }

  .large-notice {
    border: 1px solid var(--color-warning-line);
    background: var(--color-warning-soft);
    color: var(--color-warning);
  }

  .download-error {
    border: 1px solid var(--color-danger-line);
    background: var(--color-danger-soft);
    color: var(--color-danger);
  }
</style>
