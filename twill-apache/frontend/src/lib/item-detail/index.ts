/**
 * Public surface of the item detail sidebar (feature 006-item-detail-sidebar, T011).
 *
 * Normative consumer contracts: specs/006-item-detail-sidebar/contracts/item-detail-panel.md
 * (UI/behavior — module & mounting, container & motion, panel anatomy, navigation, states,
 * a11y/i18n) and contracts/backend-usage.md (the backend operations this feature performs, their
 * request/response shapes, and the wire quirks callers must tolerate). This barrel is importable
 * ONLY via `$lib/item-detail` — the internal module paths it re-exports from (`./types`,
 * `./parse`, `./source`, `./format`, …) are not themselves a contract, mirroring `$lib/config` /
 * `$lib/dashboard` / `$lib/admin`.
 *
 * The one sanctioned exception is the leaf-module tests: neither the hermetic node suites
 * (`src/lib/item-detail/{parse,source,format}.test.ts`) nor the live tier
 * (`tests/live/item-detail.live.test.ts`) may import `$lib` (tasks.md "Leaf-module rule" — the
 * live tier's standalone `tests/live/vitest.config.ts` has no `$lib` alias, no SvelteKit runtime,
 * at all), so both import `./types` / `./parse` / `./source` / `./format` by RELATIVE path
 * instead — never through this barrel. This barrel is the APP's import path; it is not, and is
 * never meant to be, the live tier's.
 *
 * At T011 this barrel fronts only the Foundational leaf substrate (`./types` + `./parse` +
 * `./source` + `./format`). It is EXTENDED, never replaced, by later phases:
 *
 * - `./api` (US1, T018 — the first member importing `$lib/auth`): the backend fetchers
 *   (`describeResource`/`describeResources` per contracts/backend-usage.md OP-1) and
 *   `ItemDetailApiError`, later extended by US2's file download (T032, OP-3) and US3's
 *   related-resources call (T041, OP-2).
 * - `./context.svelte` (US1, T019 — importing `$lib/auth`, `$lib/config` narrowed to
 *   `status: 'active'`, and `$lib/paraglide/runtime`'s `getLocale`, together with this feature's
 *   own leaves above and `./api`; deliberately NOT `$lib/shell` — decisions-log.md D-IMPL-3, the
 *   describe scope's `workspaceId` is the frozen seam value the store is CONSTRUCTED with,
 *   `new ItemDetailContext({ workspaceId })`, never `$lib/shell`'s current workspace): the
 *   panel's runes-class store — the fetch-and-navigation state machine (`PanelState`,
 *   data-model.md §4), the per-session `Map<uri, Item>` describe cache, and (from US3, T042) the
 *   drill-down/back stack and the secondary related-items slot (`RelatedItemsState`).
 * - `./notes` (US2, T031, LEAF): `visibleNotes(notes, cfg)`, the `nodeNotes[].visible` allowlist
 *   (D-003/FR-008a) applied downstream of `parseDescribed`'s unfiltered `Item.notes`.
 */

export type {
  // Wire model — shapes the backend returns for this feature's two read operations
  // (data-model.md §1; contracts/backend-usage.md OP-1/OP-2; source of truth
  // `twill-test/contracts/openapi.yaml`).
  TripleTextWire,
  StatusWire,
  Tag,
  ScopedTagWire,
  NoteMetadataEntry,
  NoteWire,
  ScopedNoteWire,
  DescribedResourceWire,
  RelatedResourceData,
  RelatedResourceWire,
  // Internal model — the domain-blind, presentation-ready shapes the panel renders from once
  // wire responses are parsed (`./parse`) and, for related items, joined against a second
  // describe batch (data-model.md §2).
  Item,
  ItemNote,
  SourceDocument,
  // Date provenance (../bm-docs/contracts/entity-dates.md §5.2) — parsed tolerantly off status
  // note metadata, and normally ABSENT (§5.1: the backend does not emit it yet).
  ValueProvenance,
  RelatedItem,
  // Panel state machine (data-model.md §4) — constructed and mutated only by `./context.svelte`
  // (US1/US3), declared in the leaf `./types` module per this feature's task breakdown.
  PanelState,
  RelatedItemsState
} from './types';

// Wire-to-internal parser (data-model.md §1 -> §2; wire-quirk source contracts/backend-usage.md
// "Wire quirks"): turns one `POST /api/resources` describe result into a presentation-ready
// `Item`. The `RelatedResourceWire` -> `RelatedItem` parser ships in US3 (T040) and extends this
// same export, not a new one.
export { parseDescribed, parseRelated } from './parse';

// Source-document URL guard (contracts/backend-usage.md OP-3, research.md D-008): validates a
// note's `srcDocument.url` and rebuilds the same-origin `/api/graphs/{graphId}/files/{fileName}`
// path the app actually requests — never the absolute wire URL.
export { parseSourceUrl } from './source';

// Property-value display formatting (contracts/item-detail-panel.md "Property values",
// research.md D-011/D-012): the precise-vs-imprecise date rule and the case-insensitive boolean
// parse consumed by `$lib/config`'s `valueDisplay()` call sites.
//
// `formatDatePropertyValue`/`normalizedDatePrecision` implement the display rule of
// `../bm-docs/contracts/entity-dates.md` §8 over the four normalized shapes of §2 (FR-016-11).
// They are NOT item-detail-only: the dashboard's `ItemCard`/`TableView` date sites import them
// from this barrel too, the same way both features already share
// `$lib/components/config/ValueChip.svelte` — ONE date idiom for the whole app, never a
// per-feature copy (AGENTS.md, "not owned by any one feature's directory"), which is what keeps
// a card and the item detail from disagreeing about the same value.
export {
  formatDatePropertyValue,
  formatDateValue,
  normalizedDatePrecision,
  parseBooleanValue
} from './format';
export type { DatePrecision } from './format';

// Backend fetchers (contracts/backend-usage.md OP-1; research.md D-016 — authFetch's DEFAULT
// session behavior, deliberately not narrowed to {401}) + their shared transport-error class.
// `describeResource` resolves the panel's own displayed item; `describeResources` is the
// batched form US3's related-item join (T041) reuses. Extended by US2's file download (T032,
// OP-3) and US3's related-resources call (T041, OP-2). `relatedResources` takes a caller-supplied
// `{limit, itemTypeIds}` as of Task 5 (openspec change `related-items-filter-and-lazy-load`) —
// `RELATED_LIMIT` is RETIRED (the fixed limit it named is now that caller-supplied parameter, not
// a module constant); `./api` re-exports `RELATED_PAGE_SIZE`/`RELATED_MAX_LIMIT` too, but they
// are NOT re-exported a second time here — the `related-window` block below already carries them,
// and a name cannot be exported twice from one barrel.
export {
  describeResource,
  describeResources,
  downloadSourceFile,
  relatedResources,
  ItemDetailApiError
} from './api';

// Note allowlist (US2, T031, LEAF): keeps only notes whose kind the active config declares
// `visible: true` (D-003/FR-008a) — filters a PRESENTATION CHANNEL, never an item (the documented
// Configuration-robustness exception). Applied downstream of `parseDescribed`'s unfiltered
// `Item.notes`; the newest-first display sort lives in `NotesSection.svelte`, not here.
export { visibleNotes } from './notes';

// Related-items window & filter arithmetic (openspec change
// `related-items-filter-and-lazy-load`, Task 4, LEAF — zero `$lib`/`$app` imports, so the
// standalone live tier can import it directly): the pure functions behind lazy-loading past the
// first page (FR-018-022) and the item-type filter (FR-023-029). `RELATED_PAGE_SIZE`/
// `RELATED_MAX_LIMIT` are Task 1's live-measured window step/ceiling (task-1-report.md);
// `nextLimit`/`canGrow` are the growth arithmetic; `resolveInitialSelection` resolves Task 3's
// `defaultRelatedItemTypeIds` against an item's declared related types, normalizing an
// "everything selected" result to `null` so the unfiltered request stays byte-identical to
// today's; `stagFor` derives the server-side `stag` allowlist from that selection;
// `typeCounts`/`typeOptions`/`countsAreExact` derive the filter dropdown's per-type counts and
// option list from an unfiltered baseline window, distinguishing an exact total from a
// window-scoped lower bound (design.md D6). Consumed by `./api` (Task 5), `./context.svelte`
// (Task 6/7), and the filter component (Task 9) — never re-implemented at those call sites.
export {
  RELATED_PAGE_SIZE,
  RELATED_MAX_LIMIT,
  nextLimit,
  canGrow,
  resolveInitialSelection,
  stagFor,
  typeCounts,
  typeOptions,
  countsAreExact
} from './related-window';

// Panel store (US1, T019): `ItemDetailContext`, the fetch-and-navigation state machine
// (`PanelState`, data-model.md §4) plus the per-session `Map<uri, Item>` describe cache
// (D-014). Extended by US3 (T042) with the drill-down/back stack, origin reset, and the
// secondary related-items slot (`RelatedItemsState`).
export { ItemDetailContext } from './context.svelte';
