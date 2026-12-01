/**
 * Maps the backend's JSON-LD graph payload onto the drawable `GraphModel` (openspec change
 * `document-graph-visualizer`, design.md D3/D4). Domain-blind: no item-type token, predicate,
 * or label is ever special-cased.
 *
 * WHY NO JSON-LD PROCESSOR (D3): the backend emits ONE fixed form — expanded and flattened,
 * no `@context`, full-IRI keys, `{"@id"}` objects for IRIs, `{"@value","@type"}` for typed
 * literals, a single-valued predicate as an object and a multi-valued one as an array. A
 * processor exists to normalize arbitrary contexts and framings that never occur here, costs
 * about 2 MB unpacked, and would still leave the ontology mapping to us.
 *
 * DEGRADATION POSTURE: only a top level that is neither an array nor an object carrying
 * `@graph` is a typed failure (`GraphParseError`). Unknown predicates are ignored, entries too
 * malformed to read are counted in `skippedCount`, and relationship records pointing outside
 * this graph are counted in `danglingCount` — a debugging surface must be able to SHOW that the
 * data has them (FR-006).
 *
 * LEAF MODULE — zero `$lib`/`$app` imports: imports only from `./types`, so
 * `tests/live/graph-view.live.test.ts` can run it against a real staging payload with no
 * SvelteKit runtime.
 */

import {
  GraphParseError,
  IRI,
  edgeKey,
  type GraphEdge,
  type GraphModel,
  type GraphNode,
  type JsonLdResource
} from './types';

/** A single-valued predicate is an object, a multi-valued one an array (design.md Context). */
function asArray(value: unknown): unknown[] {
  if (value === undefined || value === null) return [];
  return Array.isArray(value) ? value : [value];
}

/** `{"@id": "..."}` -> the IRI; anything else -> `null`. */
function iri(value: unknown): string | null {
  if (typeof value === 'string') return value;
  if (isRecord(value) && typeof value['@id'] === 'string') {
    return value['@id'];
  }
  return null;
}

/** A bare string, or `{"@value": ...}` -> the lexical form; anything else -> `null`. */
function literal(value: unknown): string | null {
  if (typeof value === 'string') return value;
  if (isRecord(value) && value['@value'] !== undefined) {
    return String(value['@value']);
  }
  return null;
}

function isRecord(value: unknown): value is JsonLdResource {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/** `.../data/ObjectProperty/refers%20to` -> `refers to`; a bare token stays itself. */
function decodeSuffix(value: string): string {
  const suffix = value.slice(value.lastIndexOf('/') + 1);
  try {
    return decodeURIComponent(suffix);
  } catch {
    return suffix;
  }
}

/** `hiddenBySystem` is written as a typed boolean literal; only an explicit true hides. */
function isHidden(resource: JsonLdResource): boolean {
  const raw = asArray(resource[IRI.hiddenBySystem])[0];
  const value = literal(raw);
  return value === 'true' || raw === true;
}

/** First `rdfs:label` as text, or `null`. */
function labelOf(resource: JsonLdResource): string | null {
  return literal(asArray(resource[IRI.label])[0]);
}

/**
 * Reads a JSON-LD graph payload into a `GraphModel`. Accepts either a bare array or an object
 * carrying `@graph` (both observed); every other top level is a `GraphParseError`.
 */
export function parseGraph(input: unknown): GraphModel {
  const entries = topLevelArray(input);

  const resourcesById = new Map<string, JsonLdResource>();
  let skippedCount = 0;

  for (const entry of entries) {
    if (!isRecord(entry) || typeof entry['@id'] !== 'string') {
      skippedCount += 1;
      continue;
    }
    resourcesById.set(entry['@id'], entry);
  }

  const nodes = extractNodes(entries);
  const nodeUris = new Set(nodes.map((node) => node.uri));
  const { edges, danglingCount } = extractEdges(
    entries,
    resourcesById,
    nodeUris
  );

  return { nodes, edges, resourcesById, danglingCount, skippedCount };
}

function topLevelArray(input: unknown): unknown[] {
  if (Array.isArray(input)) return input;
  if (isRecord(input)) {
    const graph = input['@graph'];
    if (Array.isArray(graph)) return graph;
    // `{}` is one of the observed empty-payload spellings (design.md Open Question 4).
    if (Object.keys(input).length === 0) return [];
  }
  throw new GraphParseError(
    'graph payload must be an array or an object carrying "@graph"'
  );
}

/**
 * Every resource whose TECHNICAL type is `RKnownObject` becomes a node, in document order.
 * Notes, relation records, predicate and tag definitions, attachments and the graph resource
 * all fail this test and are never drawn (FR-007) — they stay in `resourcesById` for the raw
 * closure.
 */
function extractNodes(entries: readonly unknown[]): GraphNode[] {
  const nodes: GraphNode[] = [];

  for (const entry of entries) {
    if (!isRecord(entry) || typeof entry['@id'] !== 'string') continue;
    if (!hasTechnicalType(entry, IRI.objectNode)) continue;

    const uri = entry['@id'];
    nodes.push({
      uri,
      label: labelOf(entry) ?? decodeSuffix(uri),
      itemTypeId: itemTypeOf(entry),
      hidden: isHidden(entry)
    });
  }

  return nodes;
}

function hasTechnicalType(resource: JsonLdResource, type: string): boolean {
  return asArray(resource[IRI.technicalType]).some(
    (value) => iri(value) === type
  );
}

/**
 * The item type is the `@type` IRI under the `SemanticType` namespace — prefix stripped and
 * URL-decoded, the FIRST when several are declared. Returned verbatim, never mapped or
 * validated: an undeclared token gets the generic presentation later, via
 * `itemTypePresentation` (FR-004, design.md D4).
 */
function itemTypeOf(resource: JsonLdResource): string | null {
  for (const value of asArray(resource['@type'])) {
    const type = iri(value);
    if (type?.startsWith(IRI.semanticTypePrefix)) {
      return decodeSuffix(type);
    }
  }
  return null;
}

/**
 * Three encodings, ONE identity `(source, predicate, target)` (design.md D4):
 *
 *  1. reified — an `RKnownRelation` R reached from an object via `RKnownLink`; target is R's
 *     own outgoing `RKnownLink`; label is R's `rdfs:label`, else the predicate definition's,
 *     else the decoded predicate suffix; `hidden` is R's own flag.
 *  2. direct — an object node's `.../data/ObjectProperty/*` predicate pointing at a target.
 *  3. `relatedTo` — the unnamed shortcut, drawn unlabeled.
 *
 * Where 1 and 2 both exist (the measured norm — all 82 of 82 in the staging sample), ONE edge
 * survives and the REIFIED form supplies label and hidden flag, because it is the authored
 * resource and the one that can carry notes. An endpoint that is not an item node of this
 * graph is dropped and counted (FR-006).
 *
 * THE DANGLING COUNT IS OVER IDENTITIES, NOT SIGHTINGS. Because the measured norm is BOTH
 * encodings, a dangling relationship is normally seen twice — once per pass — and adding up
 * sightings would report every such record as two, on the ordinary data shape rather than in
 * some corner case. The passes therefore collect dangling records in one `Set` keyed exactly as
 * `edgeKey` keys a drawn edge, and the count is that set's size: the same
 * `(source, predicate, target)` triple seen in both encodings counts once, two different
 * triples count twice, and a relationship dangling in only one encoding still counts.
 */
function extractEdges(
  entries: readonly unknown[],
  resourcesById: ReadonlyMap<string, JsonLdResource>,
  nodeUris: ReadonlySet<string>
): { edges: GraphEdge[]; danglingCount: number } {
  const byKey = new Map<string, GraphEdge>();
  /** Keys whose label/hidden came from the authoritative reified form. */
  const reifiedKeys = new Set<string>();
  /** Dangling relationship IDENTITIES — see this function's header on why a set, not a tally. */
  const danglingKeys = new Set<string>();

  // Pass 1 — reified. Walk the objects so the relation's SOURCE is known.
  for (const entry of entries) {
    if (!isRecord(entry) || typeof entry['@id'] !== 'string') continue;
    if (!hasTechnicalType(entry, IRI.objectNode)) continue;

    for (const linked of asArray(entry[IRI.link])) {
      const relationUri = iri(linked);
      if (relationUri === null) continue;

      const relation = resourcesById.get(relationUri);
      if (!relation || !hasTechnicalType(relation, IRI.relationNode)) continue;

      const target = iri(asArray(relation[IRI.link])[0]);
      const predicate = iri(asArray(relation[IRI.predicate])[0]);
      if (target === null || predicate === null) {
        // The record names no triple, so the RECORD is its own identity — counted once however
        // many times it is reached. `relation | <uri>` can never collide with an `edgeKey`,
        // whose first field is always a source node's IRI and so never the bare word.
        danglingKeys.add(`relation | ${relationUri}`);
        continue;
      }
      if (!nodeUris.has(target)) {
        danglingKeys.add(edgeKey(entry['@id'], predicate, target));
        continue;
      }

      const key = edgeKey(entry['@id'], predicate, target);
      byKey.set(key, {
        key,
        source: entry['@id'],
        target,
        predicate,
        label:
          labelOf(relation) ??
          labelOf(resourcesById.get(predicate) ?? {}) ??
          decodeSuffix(predicate),
        hidden: isHidden(relation)
      });
      reifiedKeys.add(key);
    }
  }

  // Pass 2 — direct triples and the relatedTo shortcut. Never overwrites a reified edge.
  for (const entry of entries) {
    if (!isRecord(entry) || typeof entry['@id'] !== 'string') continue;
    if (!hasTechnicalType(entry, IRI.objectNode)) continue;

    for (const [predicate, value] of Object.entries(entry)) {
      const named = predicate.startsWith(IRI.objectPropertyPrefix);
      const related = predicate === IRI.relatedTo;
      if (!named && !related) continue;

      for (const raw of asArray(value)) {
        const target = iri(raw);
        if (target === null) continue;
        if (!nodeUris.has(target)) {
          // The SAME key pass 1 would have added for this relationship's reified half, so the
          // normal both-encodings shape contributes one identity, not two.
          danglingKeys.add(edgeKey(entry['@id'], predicate, target));
          continue;
        }

        const key = edgeKey(entry['@id'], predicate, target);
        if (reifiedKeys.has(key)) continue;

        byKey.set(key, {
          key,
          source: entry['@id'],
          target,
          predicate,
          label: related
            ? null
            : (labelOf(resourcesById.get(predicate) ?? {}) ??
              decodeSuffix(predicate)),
          hidden: false
        });
      }
    }
  }

  return { edges: [...byKey.values()], danglingCount: danglingKeys.size };
}
