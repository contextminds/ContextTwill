/**
 * Public surface of the document graph view (openspec change `document-graph-visualizer`,
 * design.md D13). This barrel is the ONLY sanctioned import path: `src/lib/components/
 * graph-view/*` and the route import from `$lib/graph-view`, never from a leaf directly.
 *
 * `parse`, `closure`, `layout` and `types` are re-exported because the components need the
 * model types and the layout constants; `tests/live/graph-view.live.test.ts` deliberately
 * imports the LEAVES by relative path instead, because the standalone live vitest config
 * cannot resolve `$lib`.
 */

export type { GraphViewState } from './context.svelte';
export { GraphViewContext } from './context.svelte';

export type { GraphEdge, GraphModel, GraphNode, JsonLdResource } from './types';
export { GraphParseError, IRI, edgeKey } from './types';

export { parseGraph } from './parse';
export { nodeClosure } from './closure';

export type {
  LayoutHandle,
  LayoutInput,
  Position,
  ViewportHandle
} from './layout';
export {
  LAYOUT,
  attachNodeDrag,
  attachViewport,
  computeLayout,
  createLayout
} from './layout';

export { GraphDataError, getGraphData } from './api';
