/**
 * Shared vocabulary for the document graph view (openspec change
 * `document-graph-visualizer`, design.md D4/D13): the `GraphModel` the mapper produces, its
 * node and edge shapes, the one typed failure class, and the ontology IRIs every sibling leaf
 * matches against.
 *
 * LEAF MODULE — zero `$lib`/`$app` imports (AGENTS.md "Leaf-module rule"): this file has no
 * imports at all, so every sibling leaf that imports only from `./types` stays importable from
 * the standalone `tests/live/vitest.config.ts` (no SvelteKit runtime, no `$lib`/`$app`
 * resolution).
 */

/** One resource from the backend's `@graph` array, kept VERBATIM — never rewritten or reordered. */
export type JsonLdResource = Record<string, unknown>;

/**
 * The ontology terms this feature matches against, as full IRIs (`../bm-docs/datamodels/
 * graph-schema.ttl`; `cm:` is `http://rknown.com/`). The wire form is expanded and carries no
 * `@context`, so these are compared literally.
 */
export const IRI = {
  /** `cm:type` — the TECHNICAL type predicate (never the domain item type). */
  technicalType: 'http://rknown.com/type',
  /** `cm:RKnownObject` — the technical type of a drawable item node. */
  objectNode: 'http://rknown.com/RKnownObject',
  /** `cm:RKnownRelation` — the technical type of a reified relationship record. */
  relationNode: 'http://rknown.com/RKnownRelation',
  /** `cm:RKnownLink` — object to relation, and relation to target. */
  link: 'http://rknown.com/RKnownLink',
  /** `cm:predicate` — a relation record's relationship type. */
  predicate: 'http://rknown.com/predicate',
  /** `cm:relatedTo` — the unnamed relationship shortcut. */
  relatedTo: 'http://rknown.com/relatedTo',
  /** `cm:hiddenBySystem` — "typically not shown to the end user". */
  hiddenBySystem: 'http://rknown.com/hiddenBySystem',
  /** `rdfs:label`. */
  label: 'http://www.w3.org/2000/01/rdf-schema#label',
  /** Namespace prefix of a domain item type carried on `@type`. */
  semanticTypePrefix: 'http://rknown.com/data/SemanticType/',
  /** Namespace prefix of a named relationship predicate. */
  objectPropertyPrefix: 'http://rknown.com/data/ObjectProperty/'
} as const;

/** One drawable item node. `itemTypeId` is `null` when the resource declares no domain type. */
export interface GraphNode {
  readonly uri: string;
  /** `rdfs:label`, else the decoded last URI segment — never empty. */
  readonly label: string;
  /** The `SemanticType` token, prefix stripped and URL-decoded; `null` when undeclared. */
  readonly itemTypeId: string | null;
  readonly hidden: boolean;
}

/**
 * One drawn relationship. `key` is the identity triple — the only stable key the data offers,
 * since every named relationship is encoded BOTH reified and direct (design.md D4). `label` is
 * `null` for an unnamed relationship (`cm:relatedTo`).
 */
export interface GraphEdge {
  readonly key: string;
  readonly source: string;
  readonly target: string;
  readonly predicate: string;
  readonly label: string | null;
  readonly hidden: boolean;
}

/**
 * The whole mapped graph. `resourcesById` holds EVERY well-formed resource verbatim (notes,
 * relation records, predicate and tag definitions, the graph resource included) — the drawn
 * nodes and edges are a projection of it, and `closure.ts` reads the rest.
 */
export interface GraphModel {
  readonly nodes: readonly GraphNode[];
  readonly edges: readonly GraphEdge[];
  readonly resourcesById: ReadonlyMap<string, JsonLdResource>;
  /** Relationship records whose source or target is not an item node of this graph (FR-006). */
  readonly danglingCount: number;
  /** Entries too malformed to read at all — counted, never silently dropped. */
  readonly skippedCount: number;
}

/**
 * The ONE typed failure the mapper raises: a top level that is neither an array nor an object
 * carrying `@graph`. Everything else degrades (unknown predicates ignored, malformed entries
 * counted and skipped), because a debugging surface must show what it can.
 */
export class GraphParseError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'GraphParseError';
  }
}

/** Builds an edge's identity key from its triple (design.md D4 "one dedupe key"). */
export function edgeKey(
  source: string,
  predicate: string,
  target: string
): string {
  return [source, predicate, target].join(' | ');
}
