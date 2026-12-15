## Why

The related items of an item mix its direct neighbours with items that are two connections away, in one list, with nothing to tell them apart. A member who looks at the related items of a decision expects the risks and tasks tied to it, and not whatever is next to those. The assistant already returns only direct neighbours ([assistant-tool-results](../../specs/assistant-tool-results/spec.md)), because indirect ones make the list long and noisy. In the item detail, "related" should mean the same.

## What Changes

- The item detail lists and counts only items that are directly connected to the displayed item.
- Loading more, the limit of 100 items, the filter by item type and the order by last edit stay as they are. They apply to direct neighbours only.
- The API contract says which values the option of `related-resources` accepts. The backend supports them already.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `item-detail-sidebar`: a related item is an item directly connected to the displayed one.

## Impact

- **Frontend:** `twill-apache/frontend/src/lib/item-detail/api.ts` sends one more form field. Comments there and in `types.ts` in the same folder change.
- **API contract:** the description of `options` in `twill-test/contracts/openapi.yaml`.
- **Acceptance tests:** the scenario `resources.lookup` in `twill-test` checks the option.
- **Glossary:** the entry "Related Item" says what the item detail shows.
- **Backend, database, assistant:** no change.
- **Users:** items with many indirect neighbours show shorter lists than before. The release notes should mention it.
