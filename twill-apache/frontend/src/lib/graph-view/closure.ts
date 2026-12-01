/**
 * A node's RAW sub-document: its own resource plus everything that belongs to it in this graph
 * — its notes (blank nodes) and its relationship records — exactly as the backend delivered
 * them (openspec change `document-graph-visualizer`, design.md D10; spec FR-018).
 *
 * WHY A CLOSURE AND NOT THE WHOLE PAYLOAD: the item-detail sidebar already shows the knowledge
 * base's aggregate across every document. This answers the different question "what does THIS
 * document hold for this node" — so it must not drag the neighbours' data along. Object nodes
 * are therefore never followed; the walk stops at them.
 *
 * VERBATIM: every emitted resource is the SAME object reference the parser indexed, never a
 * copy, a rename, or a reordering. Callers must treat the result as read-only.
 *
 * LEAF MODULE — zero `$lib`/`$app` imports.
 */

import { IRI, type GraphModel, type JsonLdResource } from './types';

/**
 * Returns `{"@graph": [...]}` holding `uri`'s own resource followed by every resource
 * reachable from it that is a blank node or an `RKnownRelation` record, and the blank nodes
 * reachable from those. Breadth-first from the node, so the node itself is always first;
 * a `seen` set makes cycles terminate. An unknown `uri` yields an empty graph.
 */
export function nodeClosure(
  model: GraphModel,
  uri: string
): { '@graph': JsonLdResource[] } {
  const own = model.resourcesById.get(uri);
  if (!own) return { '@graph': [] };

  const seen = new Set<string>([uri]);
  const collected: JsonLdResource[] = [own];
  const queue: JsonLdResource[] = [own];

  while (queue.length > 0) {
    const current = queue.shift()!;

    for (const referenced of referencedIds(current)) {
      if (seen.has(referenced)) continue;

      const resource = model.resourcesById.get(referenced);
      if (!resource || !belongsToNode(referenced, resource)) continue;

      seen.add(referenced);
      collected.push(resource);
      queue.push(resource);
    }
  }

  return { '@graph': collected };
}

/** Every `{"@id"}` reference this resource carries, single- or multi-valued, in key order. */
function referencedIds(resource: JsonLdResource): string[] {
  const ids: string[] = [];

  for (const [key, value] of Object.entries(resource)) {
    if (key === '@id' || key === '@type') continue;
    for (const item of Array.isArray(value) ? value : [value]) {
      if (
        typeof item === 'object' &&
        item !== null &&
        typeof (item as JsonLdResource)['@id'] === 'string'
      ) {
        ids.push((item as JsonLdResource)['@id'] as string);
      }
    }
  }

  return ids;
}

/**
 * What the walk may follow: a blank node (a note, a status) or a relationship record. An
 * object node, a predicate definition, and a tag resource all fail this test — the closure is
 * this node's own data, not its neighbourhood.
 */
function belongsToNode(id: string, resource: JsonLdResource): boolean {
  if (id.startsWith('_:')) return true;

  const types = resource[IRI.technicalType];
  const list = Array.isArray(types) ? types : [types];
  return list.some((value) => {
    if (typeof value === 'string') return value === IRI.relationNode;
    return (
      typeof value === 'object' &&
      value !== null &&
      (value as JsonLdResource)['@id'] === IRI.relationNode
    );
  });
}
