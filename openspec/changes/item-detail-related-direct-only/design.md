## Context

See [proposal.md](proposal.md) for the reason. How it works now:

- `relatedResources()` in `item-detail/api.ts` sends `POST /api/related-resources` with the item, the workspace, the item types of the filter (`stag`), the order `-modified` and a limit. Then it loads the details of the returned items.
- "Load more" sends the same request with a higher limit: 25, 50, 75, 100. The list counts as complete when the response has fewer rows than the limit.
- The backend returns direct neighbours and those through one other item. With the form field `options=-d`, it returns only direct ones ([backend-graph-data](../../specs/backend-graph-data/spec.md), "Related resources"). It applies the option before the filters, the order and the limit.
- The assistant's tools send `options=-d` already (`twill-apache/scripts/cm_backend_client.php`).

## Goals / Non-Goals

**Goals:**

- Only direct neighbours are in the list, in the counts and in the decision whether there is more to load.

**Non-Goals:**

- Showing the kind of a connection, or a switch that brings indirect items back.
- A change of the steps or of the limit of 100 items.
- A change of the backend.

## Decisions

### The backend filters

The request gets the field `options=-d`. Because the backend applies it before the limit, everything that depends on the number of rows stays correct without further changes: loading more, the note at the limit, and the exact or lower-bound counts of the filter.

Alternative: filter in the frontend by `data.relationType`. Rejected, because indirect items would use up the limit. A step could then add nothing, and direct items behind the first 100 rows couldn't be reached, unless the frontend loaded all neighbours first.

### Every request for related items has the field

The request is built in one place, `relatedResourcesForm()`, for the first page, further steps, the filter and the counts. The field is added there, so the list and the counts can't differ.

### No second check in the frontend

The frontend doesn't check `relationType` of the returned rows again. The acceptance test checks that the backend keeps its promise.

## Risks / Trade-offs

- [Members see fewer related items than before] → This is the purpose. The release notes mention it. An indirect item can still be reached by opening the item between them.
- [The field has a short name that says little] → The contract explains it, and the code has a named constant.
