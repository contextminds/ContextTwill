## 1. API contract

- [ ] 1.1 In `twill-test/contracts/openapi.yaml`, describe the values of `options` in `RelatedResourcesForm`: none (direct neighbours and those through one other item), `-d` (direct ones only), `-w` (also items that are only in the same graph). Check: the file is valid YAML, and the text matches "Related resources" in `openspec/specs/backend-graph-data/spec.md`.

## 2. Acceptance test

- [ ] 2.1 In `twill-test/twill_test/scenarios.py`, extend `resources.lookup`: the test graph gets an item that is connected to Cedar only through Alice. Without `options`, `relatedResources` returns it. With `options=-d`, it doesn't, and every returned row has the `relationType` `Direct`. Check: `--test resources.lookup` passes on a running installation.

## 3. Frontend

- [ ] 3.1 Write a unit test `twill-apache/frontend/src/lib/item-detail/api.test.ts` that replaces the HTTP call and checks that `relatedResources()` sends `options=-d`, with and without a filter by item type. Check: it fails before 3.2 with `pnpm exec vitest run --project node`.
- [ ] 3.2 In `item-detail/api.ts`, add the field in `relatedResourcesForm()`, with a named constant and a comment. Check: the test from 3.1 passes.
- [ ] 3.3 In `item-detail/types.ts`, correct the comment at `relationType`: the request asks for direct neighbours only, so the value is always `Direct`. In `item-detail/api.ts`, take `options` out of the fields that the comment at `relatedResourcesForm()` says are never sent. Check: no comment in `item-detail/` says that indirect items are listed.

## 4. Glossary

- [ ] 4.1 In `docs/glossary.md`, "Related Item", add that the item detail and the assistant show only items with the relation `DIRECT`. Check: the entry and FR-012a of `item-detail-sidebar` don't contradict each other.

## 5. Check in the application

- [ ] 5.1 On a local installation, open an item that has direct and indirect neighbours. Check: only the direct ones are listed, and the counts in the filter match the list.
- [ ] 5.2 Open an item with more than 25 direct neighbours and load more. Check: each step adds items, and the offer disappears when all are shown.
- [ ] 5.3 Open an item without direct neighbours. Check: the section says that there are no related items.
