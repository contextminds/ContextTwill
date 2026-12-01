/**
 * The item-detail panel's runes-class store (feature 006-item-detail-sidebar): `ItemDetailContext`
 * — a per-panel-mount instance (`new ItemDetailContext({ workspaceId })`, from
 * `ItemDetailPanel.svelte`, T022), NOT a module-scope singleton (mirrors
 * `src/lib/dashboard/context.svelte.ts`'s `DashboardContext` / `src/lib/admin/context.svelte.ts`'s
 * `AdminContext`, unlike `$lib/shell`'s `shell` or `$lib/config`'s `config`).
 *
 * Normative sources: data-model.md §4 (the full panel state machine — mount/ready/unavailable/error
 * PLUS the drill-down stack, back navigation, origin reset, and the secondary related-items slot);
 * decisions-log.md D-IMPL-1 (the origin item's `itemTypeId` resolution — this store supplies the leaf
 * parser's injected `knownItemTypeIds` from the active `$lib/config` snapshot's
 * `resolved.itemTypesById` keys) and the T006 row ("`Item.summary` left `null` by the leaf parser;
 * the store populates it from `values.get(cfg.roles.summary?.id)`" — this file is that config-aware
 * caller); contracts/item-detail-panel.md "States" (`unavailable` = an explanatory, non-retryable
 * terminal state, distinct from `error`'s retryable transport failure), "Navigation" (drill-down,
 * back, origin reset) and "Related items"; contracts/backend-usage.md OP-1 ("supplying no uri returns
 * [] per contract" — the empty-result signal this store maps to `unavailable`, FR-015).
 *
 * **D-IMPL-3 (coordinator follow-up, T019): the describe scope's `workspaceId` is the frozen seam
 * value this store is CONSTRUCTED with, never `$lib/shell`'s current workspace** — "the frozen seam
 * {workspaceId, itemUri, onClose} explicitly carries it and this keeps the panel reusable by feature
 * 011 with an explicit workspace" (coordinator, verbatim). This file deliberately does NOT import
 * `$lib/shell` at all: nothing it does needs the shell's current-workspace beyond the
 * constructor-injected value.
 *
 * NOT a leaf module (tasks.md "Leaf-module rule"): imports `$lib/auth` (`SessionExpiredError`),
 * `$lib/config` (the `config` store, narrowed to `status: 'active'`, read fresh every time a describe
 * result settles — never cached across a `mount()`/`select()` call) and `$lib/paraglide/runtime`'s
 * `getLocale`, together with this feature's own leaves (`./parse`, `./types`) and `./api`
 * (`describeResource`, `relatedResources`) — mirrors `DashboardContext`'s / `AdminContext`'s identical
 * non-leaf status; `context.svelte.ts` is, together with `./api`, the only part of
 * `src/lib/item-detail/` allowed to import `$lib`/`$app` (`./api`'s own module docblock).
 *
 * PER-SESSION CACHES (D-014): two private `Map`s, both populated on every successful settle and kept
 * for the lifetime of ONE `ItemDetailContext` instance (discarded only when the whole instance is —
 * `ItemDetailPanel.svelte`'s/T022's concern, not this file's):
 * - `#cache: Map<uri, Item>` — every successful `ready` settle.
 * - `#relatedCache: Map<uri, RelatedRecord>` — every settled **success** (`ready`/`empty`)
 *   related-items resolution, keyed by the ITEM's uri it was resolved for. RESHAPED from
 *   `Map<uri, RelatedItemsState>` by the `related-items-filter-and-lazy-load` change (design.md
 *   D10, Task 6): a `RelatedRecord` (declared just above {@link #relatedCache} itself) holds only
 *   the durable substance of a resolution — `selection`, `limit`, the `displayed` window, and the
 *   `baseline` window — never the transient `growth` sub-state, which is why a growth failure has
 *   nothing to accidentally persist in the first place. {@link #relatedStateFromRecord} rebuilds
 *   the full `RelatedItemsState` a component reads from a stored record, always with `growth:
 *   {status:'idle'}` (a cache hit can never itself be "a grow step in flight"). **A failed
 *   resolution (`error`) is deliberately NEVER written here (tasks.md T054, FR-012/Constitution
 *   II) — extended by Task 6 to a failed GROWTH step (FR-022)** — see {@link #loadRelated}/
 *   {@link growRelated} and `./types`'s `RelatedItemsState`/`RelatedGrowth` docstrings for why
 *   (caching a failure would silently, permanently blank the section for the rest of the
 *   session).
 *
 * `mount`/`select` for an already-cached uri resolve straight to `ready`/the cached related state,
 * WITHOUT calling `describeResource`/`relatedResources` again. `back()` is even stricter for the
 * ITEM half: it is "instant and cannot fail" (contracts/item-detail-panel.md "Navigation") and reads
 * {@link #cache} synchronously, with ZERO requests, unconditionally — a target reached once via
 * `mount`/`select` is always fully settled in {@link #cache} by the time it could ever be pushed onto
 * the back stack, since `select()` only pushes the item CURRENTLY shown, which can only be "current"
 * after its own `mount`/`select` pipeline already awaited the describe to completion. The RELATED
 * half of `back()` is NOT unconditional in the same way (T054): {@link #relatedCache} can legitimately
 * MISS for a target whose related fetch previously failed (since failures are never cached), in which
 * case `back()` fires a fresh {@link #loadRelated} call for that uri rather than leaving the slot
 * stuck on stale data from whatever was displayed before — see {@link back}'s own docstring.
 *
 * NAVIGATION (FR-013/FR-014, D-007/D-014): `select(uri)` pushes the current item's uri onto a private
 * back stack and re-runs the SAME resolve pipeline `mount()` uses for the target; `back()` pops the
 * stack and restores the popped uri's cached item + related state synchronously; `canGoBack` is a
 * plain reactive getter, true iff the stack is non-empty. Every `mount()` call — including a cache
 * hit — RESETS the stack to empty first (D-007: the container's `$effect` funnels an `itemUri` prop
 * change through `mount()` again, and this store has no separate "origin" concept beyond "whatever
 * `mount()` was last called with").
 *
 * RELATED ITEMS (data-model.md §4, "No idle variant"): `related: RelatedItemsState` starts
 * `{status:'loading'}` at construction. Whenever the main item settles to `ready` (via `mount()` or
 * `select()`, item-cache hit or not), the store resolves the related slot for that same uri — a cache
 * hit there serves instantly (rebuilt from the stored {@link RelatedRecord} by
 * {@link #relatedStateFromRecord}); a miss calls `relatedResources(uri, workspaceId, options)`
 * (`./api`, Task 5's `options`) at the first-page `RELATED_PAGE_SIZE` limit, with `selection`
 * RESOLVED from the displayed item's own CONFIGURED default (`related-items-filter-and-lazy-
 * load`, Task 7, FR-021/FR-027; `related-window.ts`'s `resolveInitialSelection` — see
 * {@link #loadRelated}'s own docstring) and classifies the result (`items.length
 * === 0` -> `empty{selection}`; else `ready{items,limit,truncated,selection,growth,baseline}`; a
 * rejection -> `error{message,retry}`, mirroring `PanelState`'s own error shape, T054). This NEVER
 * touches `state` (the main item) — a related-slot failure degrades only that section, per
 * data-model.md §4 ("the item itself stays readable"). Unlike `ready`/`empty`, an `error` outcome
 * is deliberately NOT written to `#relatedCache` (T054, FR-012/Constitution II) — see
 * {@link #loadRelated}. Both `mount()`/`select()` AWAIT this resolution before their own returned
 * promise settles (so a caller that awaits sees both `state` and `related` final), but `state` is
 * written to `ready` strictly BEFORE the related fetch even starts — so a component reading these
 * as separate `$state` fields still renders the item immediately and the related section a tick
 * later, honoring "resolves after the item and never blocks it" (contracts/item-detail-panel.md
 * "Related items") as a UI-visible sequencing property, not merely a Promise-ordering one.
 *
 * GROWTH (`related-items-filter-and-lazy-load`, Task 6; design.md D3/D4): once `related` is
 * `ready`, {@link growRelated} requests the next window step (`related-window.ts`'s `nextLimit`,
 * gated by `canGrow`) and REPLACES the displayed `items`/`limit`/`truncated` on success — it never
 * leaves `ready` for a sibling `RelatedItemsState` status; only the nested `growth` field moves
 * (`loading` while in flight, back to `idle` on success), so the rows already on screen stay
 * rendered and untouched throughout (FR-020). A failed grow step is reported through `growth:
 * {status:'error', message, retry}` and is deliberately never cached, mirroring the whole-section
 * `error` rule immediately above — retrying always re-requests (FR-022). Guarded by
 * {@link #relatedSelectionSeq} (Task 7 split this off {@link #seq} — see that field's own
 * docblock), captured (not bumped) at the start of {@link growRelated} — see that method's own
 * docstring for why growing is not itself a new navigation generation, and for why that alone
 * does not guard against a RE-ENTRANT call (`growth.status === 'loading'` is checked explicitly
 * for that, review finding — matters once a later task's scroll sentinel, design.md D5,
 * activates this same method in bursts).
 *
 * FILTERING AND THE LAZY BASELINE (`related-items-filter-and-lazy-load`, Task 7; design.md
 * D1/D2/D6/D9/D11): {@link setRelatedTypes} re-resolves `related` for whichever uri
 * {@link #currentUri} is CURRENTLY showing at a RESET `RELATED_PAGE_SIZE` limit (FR-025 — a
 * filter change starts a new window, it does not narrow the grown one) and the new `selection`.
 * UNLIKE {@link growRelated}, a failed filter change is NOT reported through a nested sub-state:
 * it replaces `related` with the WHOLE-SECTION `{status:'error', message, retry}` (design.md
 * D11 — there is no valid list for the NEW selection to fall back to, unlike growth's "the
 * previous page is still a good answer"). Mirrors {@link #resolveItem}/{@link back} rather than
 * {@link growRelated} in one more respect: it BUMPS {@link #relatedSelectionSeq} (not merely
 * reads it) — a filter change is treated as a fresh resolution for the current uri, which
 * correctly supersedes both a stale {@link growRelated} left in flight from the PRE-change
 * selection and a stale, superseded PRIOR `setRelatedTypes` call, without needing a bespoke
 * re-entrancy check the way {@link growRelated} does (see that method's own docstring for why it
 * cannot just bump `#relatedSelectionSeq`).
 *
 * **A DEDICATED pair of related-slot counters** (`#relatedItemSeq`/`#relatedSelectionSeq`, both
 * declared alongside {@link #seq} — see their own docblocks), **separate from `#seq`** (Task 7
 * review finding 1) — an earlier revision of {@link setRelatedTypes} bumped the SAME `#seq`
 * `#resolveItem`/`back` guard `state` with, which could permanently strand `state` at
 * `{status:'loading'}`: `#resolveItem` bumps `#seq` before its OWN first `await`, but
 * {@link #currentUri} does not advance to the new uri until {@link #loadRelated} runs strictly
 * AFTER that `await` resolves, so a `setRelatedTypes()` call issued into that window reads the
 * STALE (outgoing) `#currentUri`, and used to be able to invalidate the in-flight navigation's
 * OWN `state`-writing continuation by bumping the counter it depends on. Splitting the counters
 * makes that impossible BY CONSTRUCTION: the related slot's own supersession can never reach
 * into `state`'s lifecycle.
 *
 * **The split itself opened a NARROWER gap (Task 7 review finding 4), since fixed:**
 * {@link #loadRelated}'s own settle continuation used to be (accidentally) protected against a
 * `setRelatedTypes()` call landing mid-flight, back when `setRelatedTypes` still bumped the SAME
 * `#seq` `#loadRelated` already checked. Once `setRelatedTypes` moved to
 * `#relatedSelectionSeq`, `#loadRelated`'s unchanged `#seq`-only check stopped noticing — a
 * `setRelatedTypes()` call that committed a new selection WHILE `#loadRelated`'s own FIRST
 * resolution for that same uri was still in flight would then be silently reverted once that
 * stale initial load settled late. {@link #loadRelated} now ALSO checks
 * `#relatedSelectionSeq` (captured right after its own bump of it) — see that method's own
 * docblock for the full incident and why {@link #relatedItemSeq} does NOT need the same
 * additional check there.
 *
 * {@link loadRelatedBaseline} lazily resolves `related.baseline` — `idle` until asked for,
 * exactly as Task 6 left it. Design D2's whole point: while `selection` is `null` (unfiltered),
 * the DISPLAYED request already IS the request an unfiltered baseline would make, so this method
 * reuses `items`/`truncated` already in hand and issues NOTHING — mount costs exactly one related
 * fetch whether or not a default is configured. Only once `selection` is non-null does a baseline
 * become a real second fetch (at the DISPLAYED window's own `limit`, but the FULL configured
 * allowlist — `stagFor(null, allConfigured)` — never the narrowed `selection`, since the
 * dropdown's counts/options need every type, not just the selected ones), and even then only
 * ONCE per item: a second call is a no-op once `baseline.status` has left `idle`. Guarded by
 * {@link #relatedItemSeq} — deliberately NOT {@link #relatedSelectionSeq} (Task 7 review finding
 * 2), since the fetch itself is selection-INDEPENDENT (always the full allowlist) and must
 * SURVIVE a `setRelatedTypes()` filter change landing while it is still in flight, only being
 * invalidated once the displayed ITEM itself changes. Both this method and
 * {@link setRelatedTypes} carry an already-resolved baseline forward across a filter change
 * rather than resetting it to `idle` — "cached" (design.md D2) means cached per ITEM, not per
 * selection.
 */

import { SessionExpiredError } from '$lib/auth';
import { config } from '$lib/config';
import { getLocale } from '$lib/paraglide/runtime';

import { describeResource, RELATED_PAGE_SIZE, relatedResources } from './api';
import { parseDescribed } from './parse';
import {
  canGrow,
  nextLimit,
  resolveInitialSelection,
  stagFor
} from './related-window';
import type {
  DescribedResourceWire,
  Item,
  PanelState,
  ReadyRelated,
  RelatedItem,
  RelatedItemsState
} from './types';

/** Truthful failure message for any thrown value (mirrors `DashboardContext`'s/`AdminContext`'s
 *  identically-named private helper) — the `Error`/`ItemDetailApiError` message when there is
 *  one, else the value's string form. Never a generic placeholder. */
function toErrorMessage(err: unknown): string {
  return err instanceof Error ? err.message : String(err);
}

/**
 * Whether `/api/resources` returned the backend's inaccessible/deleted-item placeholder instead
 * of a usable description. The endpoint preserves the requested id and label in that case, so an
 * empty response array alone is not a sufficient availability signal. A legitimate item may have
 * any one or two of these collections empty; only all three empty together identify the
 * placeholder contract.
 */
function isUnavailablePlaceholder(resource: DescribedResourceWire): boolean {
  return (
    Array.isArray(resource.notes) &&
    resource.notes.length === 0 &&
    Array.isArray(resource.statuses) &&
    resource.statuses.length === 0 &&
    Array.isArray(resource.tags) &&
    resource.tags.length === 0
  );
}

/**
 * The DURABLE substance of one uri's related-items resolution — what {@link
 * ItemDetailContext.#relatedCache} actually stores (`related-items-filter-and-lazy-load`, design.md
 * D10, Task 6; replaces the pre-Task-6 cache's bare `RelatedItemsState` value). Deliberately
 * narrower than {@link RelatedItemsState}'s `ready` variant: it carries no `growth` — a grow step
 * is always transient (in flight or freshly failed), never something a cache hit should ever
 * reproduce, so there is nothing to accidentally persist a stale "loading"/"error" grow state
 * into. {@link ItemDetailContext.#relatedStateFromRecord} is the one place a record is expanded
 * back into a full `RelatedItemsState` for {@link ItemDetailContext.related} to hold — always
 * with a fresh `growth: {status:'idle'}`.
 *
 * `selection`/`limit` are the request shape the `displayed` window was fetched with (`null`
 * selection = unfiltered). `baseline` is the separate unfiltered window the filter dropdown reads
 * counts/options from (design.md D2/D6), `null` until it has been fetched — Task 6's own code
 * never populated it (always wrote `null`); {@link ItemDetailContext.loadRelatedBaseline} (Task
 * 7) is what fills it in, at most once per item since baseline data is selection-independent —
 * {@link ItemDetailContext.setRelatedTypes} (also Task 7) carries whatever `baseline` a record
 * already has forward into the NEW record it writes on a filter change, rather than resetting it
 * to `null`, for exactly that reason (see the module docblock's "FILTERING AND THE LAZY
 * BASELINE" paragraph).
 */
interface RelatedRecord {
  selection: ReadonlySet<string> | null;
  limit: number;
  displayed: { items: RelatedItem[]; truncated: boolean };
  baseline: { items: RelatedItem[]; truncated: boolean } | null;
}

/**
 * The item-detail panel's own displayed-item store. See the module header for the full state
 * machine, the D-IMPL-3 describe-scope decision, the D-014 per-session caches, and the
 * navigation/related-items behavior.
 */
export class ItemDetailContext {
  /** {@link PanelState} (data-model.md §4, declared in `./types` — this class only constructs
   *  and mutates it, per that module's own docstring). Starts `{status:'idle'}` before
   *  {@link mount} is ever called. */
  state = $state<PanelState>({ status: 'idle' });

  /** {@link RelatedItemsState} (data-model.md §4, `./types`) — the SECONDARY, independent slot for
   *  the currently-displayed item's related items. Starts `{status:'loading'}` at construction
   *  (data-model.md "No idle variant") and is re-resolved for whichever uri {@link state} currently
   *  shows, every time that changes via {@link mount}/{@link select}/{@link back}. A failure here
   *  (`{status:'error', message, retry}`, T054) never touches {@link state} and is deliberately
   *  never cached — see the module header and {@link #loadRelated}. Once `ready`,
   *  {@link growRelated} (`related-items-filter-and-lazy-load`, Task 6) can grow the window
   *  further WITHOUT this field ever leaving `ready` for a sibling status — only the nested
   *  `growth` sub-state moves; a failed grow step is equally never cached (see
   *  {@link growRelated}'s own docblock). */
  related = $state<RelatedItemsState>({ status: 'loading' });

  /** The frozen seam's `workspaceId` (D-IMPL-3) — captured once at construction and used for
   *  EVERY `describeResource`/`relatedResources` call this instance issues. Deliberately never
   *  re-read from `$lib/shell`'s current workspace (see the module header). */
  readonly #workspaceId: string;

  /** Per-session describe cache (D-014): every successful `ready` settle populates this by
   *  `Item.uri`, for the lifetime of this instance. A plain `Map`, not a `SvelteMap` — it is
   *  never itself read reactively (only {@link state} is; this cache is consulted procedurally,
   *  inside {@link #resolveItem}/{@link back}), mirrors `src/lib/upload/context/index.svelte.ts`'s
   *  identical plain-`Map`-private-field precedent. */
  // eslint-disable-next-line svelte/prefer-svelte-reactivity -- per-session describe cache (D-014), consulted procedurally inside #resolveItem()/back(); never read reactively, so a plain Map is correct (mirrors upload/context's #slices).
  #cache = new Map<string, Item>();

  /** Per-session related-items cache (D-014, extended to the related slot): every settled
   *  **success** {@link RelatedRecord} this instance resolves, keyed by the item uri it was
   *  resolved for. RESHAPED from `Map<uri, RelatedItemsState>` by the
   *  `related-items-filter-and-lazy-load` change (design.md D10, Task 6) — see {@link
   *  RelatedRecord}'s own docstring for what it carries and why, and {@link
   *  #relatedStateFromRecord} for how a stored record is expanded back into the full
   *  `RelatedItemsState` {@link related} holds. **A failed resolution is deliberately never
   *  stored here (T054, FR-012/Constitution II; extended by Task 6 to a failed GROWTH step,
   *  FR-022)** — see {@link #loadRelated}/{@link growRelated} and `./types`'s
   *  `RelatedItemsState`/`RelatedGrowth` docstrings: caching a failure would silently,
   *  permanently blank the related section for the rest of the panel session, with no recovery
   *  short of unmounting the whole panel. Consulted procedurally inside {@link #loadRelated}/
   *  {@link growRelated}/{@link back} — never read reactively itself (only {@link related} is),
   *  same rationale as {@link #cache}. */
  // eslint-disable-next-line svelte/prefer-svelte-reactivity -- per-session record cache (D-014), consulted procedurally inside #loadRelated()/growRelated()/back(); never read reactively, so a plain Map is correct (mirrors #cache).
  #relatedCache = new Map<string, RelatedRecord>();

  /** The uri {@link related} is CURRENTLY resolved for, or about to resolve for — kept in sync
   *  with {@link related} itself (never with {@link state}, which can move to a target uri
   *  slightly ahead of `related` while its own describe is still in flight): set at the top of
   *  {@link #loadRelated} (covering both `mount()`/`select()`'s calls into it and {@link back}'s
   *  fire-and-forget cache-miss retry) and in {@link back}'s own related-cache-hit branch, the one
   *  path that assigns {@link related} without going through {@link #loadRelated}. Read by
   *  {@link growRelated} (`related-items-filter-and-lazy-load`, Task 6), which otherwise has no
   *  parameter to learn which uri the currently-displayed window belongs to — `growRelated()`
   *  takes none, mirroring how it grows whatever `related` is CURRENTLY showing, not a caller-
   *  named target. `null` only before the first related resolution of this instance's lifetime;
   *  {@link growRelated} never runs then, since it requires {@link related} to already be
   *  `ready`, which cannot happen before this is first set. {@link #relatedItemSeq}/
   *  {@link #relatedSelectionSeq} (Task 7) are bumped alongside this field at BOTH the sites that
   *  reassign it — see those fields' own docblocks for why the related slot needs its OWN
   *  supersession counters, separate from {@link #seq}. */
  #currentUri: string | null = null;

  /** The drill-down back stack (FR-013/FR-014, D-007): the uris of items displayed before the
   *  CURRENT one, in visiting order (the last entry is the most recently left item — the next
   *  {@link back} target). `$state` so {@link canGoBack} is reactive when read from a component.
   *  Reset to empty by every {@link mount} call (a fresh origin); pushed to by {@link select};
   *  popped by {@link back}. Empty at construction and whenever the currently-displayed item is
   *  the origin. */
  #backStack = $state<string[]>([]);

  /**
   * Monotonic NAVIGATION sequence guarding {@link #resolveItem}'s/{@link #loadRelated}'s async
   * continuations against a stale/superseded call's late settle clobbering a newer one — mirrors
   * `DashboardContext`'s/`AdminContext`'s identical `#seq` idiom. Also bumped by {@link back}, so
   * a fetch left in flight by an interrupted `mount()`/`select()` can never overwrite what
   * `back()` already restored once it later settles. Plain field, not reactive state: never read
   * by a consumer, only compared internally.
   *
   * **Scope, sharpened by `related-items-filter-and-lazy-load` Task 7's review (finding 1):**
   * this counter guards whether a resolution attempt is still the one CURRENTLY DETERMINING
   * `state` — bumped ONLY by {@link #resolveItem} and {@link back} (the two places that either
   * write `state` themselves or are working toward writing it), and read by {@link #loadRelated}
   * via its `seq` parameter (never bumped there — every caller hands it the navigation `seq`
   * that was active when THAT navigation started). Deliberately **NOT** touched by
   * {@link setRelatedTypes}/{@link growRelated}/{@link loadRelatedBaseline} — those guard a
   * DIFFERENT question ("is this still the active related-slot operation for the CURRENTLY
   * DISPLAYED uri", answered by {@link #relatedItemSeq}/{@link #relatedSelectionSeq} below), and
   * an EARLIER revision of {@link setRelatedTypes} bumped this same field, which could strand
   * `state` at `{status:'loading'}` permanently: `#resolveItem` bumps THIS field before its
   * first `await` (`describeResource`), but does not advance {@link #currentUri} until
   * {@link #loadRelated} runs AFTER that fetch resolves — so a `setRelatedTypes()` call issued
   * while a drill-down's describe is still in flight reads the STALE {@link #currentUri} (the
   * item being navigated AWAY from) and, if it bumped this shared counter, would make
   * `#resolveItem`'s own `seq !== this.#seq` check see itself as superseded once the describe
   * finally settles — returning WITHOUT ever writing `state`, with nothing else left to write it
   * (regression test: "select() vs setRelatedTypes()" in this file's `#seq guard regression`
   * `describe` block). Keeping the two concerns on separate counters makes that impossible: a
   * filter change can affect only the related slot's OWN counters, never `state`'s.
   */
  #seq = 0;

  /**
   * Monotonic sequence guarding the related slot's operations that are tied to a SPECIFIC ITEM
   * but INDEPENDENT of whatever type-filter `selection` is currently active on it
   * (`related-items-filter-and-lazy-load`, Task 7 review finding 2) — bumped whenever the
   * related slot begins describing a NEW uri (the two places {@link #currentUri} itself is
   * (re)assigned: the top of {@link #loadRelated}, and {@link back}'s cache-hit branch), never by
   * {@link setRelatedTypes} on its own. The ONE current reader is {@link loadRelatedBaseline}:
   * design.md D2/D6 makes a baseline fetch selection-independent BY CONSTRUCTION (it always
   * requests the FULL configured allowlist, `stagFor(null, allConfigured)`, regardless of
   * `related.selection`), so a mere filter change must NOT discard an in-flight baseline fetch —
   * only the DISPLAYED ITEM changing invalidates it. Using {@link #relatedSelectionSeq} here
   * instead (which a filter change DOES bump) would force an unnecessary re-fetch on every
   * filter change, in direct tension with design.md D2's "fetched at most once per item, then
   * cached." Plain field, not reactive state, mirrors {@link #seq}.
   */
  #relatedItemSeq = 0;

  /**
   * Monotonic sequence guarding the related slot's operations that are tied to a SPECIFIC
   * SELECTION's window (`related-items-filter-and-lazy-load`, Task 7 review finding 1) — bumped
   * by {@link setRelatedTypes} itself (a filter change starts a NEW selection's window) AND
   * wherever {@link #relatedItemSeq} bumps (the displayed item changing implicitly starts a
   * fresh, freshly-resolved selection too, FR-027 — never the previous item's), so every site
   * that bumps {@link #relatedItemSeq} bumps this alongside it. Read by {@link growRelated} (a
   * "load more" step for the OLD selection must never land in the NEW one's window), by
   * {@link setRelatedTypes} itself (so a stale, superseded PRIOR filter-change attempt — or a
   * fresh item having since taken over the related slot — never clobbers what settled more
   * recently), and — added by review finding 4, closing a gap the split itself introduced — by
   * {@link #loadRelated}'s OWN settle continuation, so a `setRelatedTypes()` call that lands
   * WHILE `#loadRelated`'s very FIRST resolution for an uri is still in flight correctly
   * supersedes that stale initial load instead of being silently overwritten by it once it
   * settles late (see {@link #loadRelated}'s own docblock for the full incident).
   * {@link loadRelatedBaseline} deliberately does NOT read this one — see
   * {@link #relatedItemSeq}'s own docblock for why a baseline fetch must survive exactly the
   * event this counter exists to detect. Plain field, not reactive state, mirrors {@link #seq}.
   */
  #relatedSelectionSeq = 0;

  /**
   * @param workspaceId - the frozen seam's workspace id (D-IMPL-3), captured for the lifetime of
   *   this instance. Every describe/related call this store issues carries this exact value, never
   *   `$lib/shell`'s current workspace — see the module header.
   */
  constructor({ workspaceId }: { workspaceId: string }) {
    this.#workspaceId = workspaceId;
  }

  /** True iff the back stack ({@link #backStack}) is non-empty — the origin has nothing to go back
   *  to (edge case "Drilling back to the origin"). Drives the header's back control
   *  (`ItemDetailHeader.svelte`'s own `canGoBack` prop, wired by `ItemDetailPanel.svelte`, T043).
   *  `false` at construction, after every {@link mount} call (a fresh origin), and once
   *  {@link back} has walked all the way to the origin. */
  get canGoBack(): boolean {
    return this.#backStack.length > 0;
  }

  /**
   * Resolves `itemUri` as the panel's new ORIGIN (data-model.md §4) — RESETS the back stack to
   * empty first (D-007/FR-014: this is what the container's `itemUri`-prop-change `$effect` funnels
   * through when a different item is selected in the underlying view), even on a cache hit, then
   * runs the same resolve pipeline {@link select} uses ({@link #resolveItem}). See that method for
   * the ready/unavailable/error/cache-hit behavior and the {@link related} slot's resolution.
   *
   * A `SessionExpiredError` (`$lib/auth`) propagates UNCHANGED — the sign-in redirect has already
   * fired, mirrors every other api-consuming store in this codebase.
   */
  async mount(itemUri: string): Promise<void> {
    this.#backStack = [];
    await this.#resolveItem(itemUri);
  }

  /**
   * Drill-down (FR-013): pushes the CURRENTLY-DISPLAYED item's uri onto the back stack (only when
   * {@link state} is currently `ready` — there is nothing meaningful to remember otherwise), then
   * resolves `uri` via the same {@link #resolveItem} pipeline {@link mount} uses (cache hit -> zero
   * requests; cache miss -> `loading` then `ready`/`unavailable`/`error`). Unlike {@link mount},
   * never resets the stack — drill-down history accumulates (data-model.md §4).
   */
  async select(uri: string): Promise<void> {
    const current = this.state;
    if (current.status === 'ready') {
      this.#backStack = [...this.#backStack, current.item.uri];
    }
    await this.#resolveItem(uri);
  }

  /**
   * Back navigation (FR-014, D-014): pops the last-pushed uri off the back stack and restores its
   * ITEM from {@link #cache} SYNCHRONOUSLY — ZERO `describeResource` calls, "instant and cannot
   * fail" (contracts/item-detail-panel.md "Navigation"): a step backward must never be able to
   * produce an error for a page the user already read. A safe no-op (no throw, no state change, no
   * fetch) when the stack is already empty (at the origin). Bumps {@link #seq} so a
   * `mount()`/`select()` fetch left in flight by an interrupted call can never clobber what this
   * restores once it later settles.
   *
   * The {@link #cache} lookup below is expected to always hit — a uri only ever reaches the stack
   * via {@link select}, which only runs once its own {@link #resolveItem} pipeline has fully
   * settled (populating {@link #cache}). The `if` guard is defensive-only, unreachable in practice,
   * mirroring {@link #parseAndCache}'s identical posture toward its own "always active by the time
   * this matters" config assumption.
   *
   * The {@link #relatedCache} lookup is NOT equally guaranteed to hit (T054): because a FAILED
   * related resolution is deliberately never cached (see {@link #loadRelated}), a target whose
   * related fetch previously errored has no cache entry to restore. On a hit, the related slot is
   * restored synchronously alongside the item — reshaped by {@link #relatedStateFromRecord} from
   * the stored {@link RelatedRecord} (`related-items-filter-and-lazy-load`, design.md D10, Task
   * 6), which keeps this a ZERO-request path exactly as before the reshape: no new call, only a
   * synchronous rebuild of the shape a component reads. On a miss, this fires a FRESH,
   * fire-and-forget {@link #loadRelated} call for `targetUri` rather than leaving the slot on
   * stale data from whatever was displayed before `back()` — this is the ONLY way `back()` can
   * still issue a network request, and it is scoped to the related slot alone: the ITEM half above
   * stays unconditionally synchronous and request-free (D-014 unaffected). `#loadRelated`'s own
   * `#seq` guard protects this in-flight retry from clobbering, or being clobbered by, a newer
   * navigation.
   */
  back(): string | undefined {
    if (this.#backStack.length === 0) {
      return;
    }

    const seq = ++this.#seq;

    const stack = [...this.#backStack];
    const targetUri = stack.pop();
    this.#backStack = stack;

    if (targetUri === undefined) {
      return; // unreachable — the length check above guarantees a value
    }

    const cachedItem = this.#cache.get(targetUri);
    if (cachedItem) {
      this.state = { status: 'ready', item: cachedItem };
    }

    const cachedRelated = this.#relatedCache.get(targetUri);
    if (cachedRelated) {
      // Keep #currentUri in lockstep with `related` itself — this is the ONE path that assigns
      // `related` without going through #loadRelated, which otherwise owns this sync (see
      // #currentUri's own docblock). The related slot now tracks a NEW uri here too (Task 7
      // review finding 1/2), so bump BOTH related-slot counters alongside it — mirrors
      // #loadRelated's own identical pairing, for the same reason.
      this.#currentUri = targetUri;
      this.#relatedItemSeq++;
      this.#relatedSelectionSeq++;
      this.related = this.#relatedStateFromRecord(cachedRelated);
    } else {
      // T054: a previously-failed related resolution for targetUri is never cached, so this is
      // reachable whenever the item being returned to had its related fetch fail last time it was
      // shown — re-attempt rather than leaving the slot stuck on stale data (FR-012/Constitution
      // II). Fire-and-forget: back() itself stays synchronous for the item half above.
      // (#loadRelated sets #currentUri itself, synchronously, before its own first await.)
      void this.#loadRelated(targetUri, seq);
    }

    return targetUri;
  }

  /**
   * Grows the related-items window past its current page (`related-items-filter-and-lazy-load`,
   * design.md D3/D4, Task 6) — requests the next step (`related-window.ts`'s `nextLimit`) and, on
   * success, REPLACES the displayed `items`/`limit`/`truncated` with the response. A no-op
   * (returns immediately, no state change) unless {@link related} is currently `ready`, no grow
   * step is ALREADY in flight (see the re-entrancy guard below), `related-window.ts`'s `canGrow`
   * reports there is a further step to take (the window is both `truncated` and below
   * `RELATED_MAX_LIMIT`), and `nextLimit` actually returns one — mirrors `related-window.ts`'s
   * own contract rather than re-deriving it.
   *
   * **Re-entrancy guard (review finding):** `canGrow`/`nextLimit` alone cannot detect a grow step
   * already in flight — both only read `current.truncated`/`current.limit`, which do not change
   * until the in-flight request SETTLES, so a second call issued before that would compute the
   * IDENTICAL `nextLimit` and fire a duplicate request. {@link #relatedSelectionSeq} cannot help
   * either: this method deliberately never bumps it (see below), so both calls would share the
   * same `seq` token and whichever settled LAST would win regardless of which was issued first —
   * a duplicate that fails could overwrite a success that had already landed.
   * `current.growth.status === 'loading'`
   * is therefore checked explicitly, right after the `status !== 'ready'` guard. This is not
   * hypothetical: a later task's `IntersectionObserver` scroll sentinel (design.md D5) activates
   * this exact method as its accelerant, and observer callbacks fire in bursts.
   *
   * Takes no parameter: it grows whichever uri {@link related} is CURRENTLY showing, read from
   * {@link #currentUri} (kept in sync with {@link related} itself — see that field's own
   * docblock) rather than from {@link state}, since a caller has no other way to name "the
   * currently-displayed window" — unlike {@link select}/{@link #resolveItem}, which act on a
   * caller-supplied target uri.
   *
   * FR-020 ("already displayed MUST remain visible... MUST NOT be replaced by a loading
   * placeholder"): the current `items`/`limit`/`truncated`/`selection`/`baseline` are copied
   * UNTOUCHED into the next `related` value before the request even starts — only the nested
   * `growth` field moves, first to `{status:'loading'}`, synchronously, before the first `await`
   * (mirrors {@link #resolveItem}'s/{@link #loadRelated}'s identical "observable even without
   * awaiting" convention, and doubles as the flag the re-entrancy guard above reads).
   * `RelatedItemsState.status` itself never leaves `ready` for this whole method — a grow step,
   * successful or not, is never reported through the whole-section `error` variant (design.md
   * D11; see `./types`'s `RelatedItemsState` docstring).
   *
   * On success, the response is classified EXACTLY as {@link #loadRelated}'s own settle-success
   * branch classifies a fresh resolution — review finding: route through the SAME classification
   * rather than assuming the result is always non-empty — a zero-item result becomes
   * `{status:'empty', selection}`, never a `ready` with an empty list (defensive: nothing observed
   * makes a grow step returning zero items reachable in practice, but the invariant this file and
   * `./types` assert everywhere else is cheap to preserve here too rather than special-case away).
   * The result is written to {@link #relatedCache} as a fresh {@link RelatedRecord} — `selection`
   * carried over UNCHANGED from the pre-growth state, since growing touches it not at all — and
   * expanded back into {@link related} by the same {@link #relatedStateFromRecord} the cache-hit
   * paths already use (a later {@link back}/`mount()`/`select()` for this uri restores the GROWN
   * window, not the pre-growth one).
   *
   * **`baseline` (final-review findings 2 and 3) is NOT simply carried over unchanged — see the
   * inline comment at this method's own success continuation for the full reasoning.** In short:
   * while UNFILTERED, this grow step's own response IS a valid unfiltered baseline at the NEW
   * limit for free (no extra request), so it is adopted as the new baseline — keeping the footer's
   * "{shown} of {loaded}" (`RelatedItems.svelte`) from going stale the instant the window grows,
   * and sharpening the dropdown's own counts/options with the larger window as a side effect.
   * While FILTERED, growth has no such free source (it only ever fetches the filtered SUBSET), so
   * whatever baseline is LIVE right now is carried forward — read from {@link related} at settle
   * time, never from the `current` snapshot captured before this method's own `await`, since a
   * CONCURRENT {@link loadRelatedBaseline} call can resolve — or start resolving — while this
   * request is still in flight, and reading the stale snapshot would silently discard an
   * already-resolved (correct, already paid-for) baseline, reverting it back to `idle` for no
   * reason — recoverable only by whatever ELSE happens to re-invoke {@link loadRelatedBaseline}
   * for this item afterward (e.g. reopening the filter dropdown), never by this method itself.
   *
   * On a rejection (other than `SessionExpiredError`, which propagates unchanged, mirroring every
   * other api-consuming path in this class), `growth` becomes `{status:'error', message, retry}`
   * — `message` the rejection's own truthful text ({@link toErrorMessage}), `retry` a zero-arg
   * closure that re-invokes this exact same method. **Deliberately NOT written to
   * {@link #relatedCache}** (FR-022: "MUST NOT be remembered — a later attempt MUST re-request
   * rather than replay the failure") — the same rule {@link #loadRelated} follows for a
   * whole-section failure, extended here to the nested `growth` sub-state.
   *
   * Guarded by {@link #relatedSelectionSeq} — **NOT** {@link #seq} (Task 7 review finding 1
   * split the two; see {@link #seq}'s own docblock for the incident that forced the split) —
   * mirroring the SAME "captured, not bumped" posture {@link #resolveItem}'s/{@link #loadRelated}'s
   * own async continuations take toward {@link #seq}, just against the related-slot counter
   * instead: `const seq = this.#relatedSelectionSeq`, not `++this.#relatedSelectionSeq`. Growing
   * the window is an action WITHIN the current navigation and the current SELECTION, not a new
   * one of either kind — bumping here would give a "load more" click the same
   * supersede-everything-prior power `mount()`/`select()`/`back()` intentionally have over
   * `state`, which is not warranted for an action that never changes which item is displayed or
   * which selection is active. What still matters, and what this guard still catches, is whether
   * the related slot moved on to a DIFFERENT uri, or {@link setRelatedTypes} started a NEW
   * selection's window, WHILE this request was in flight ({@link #loadRelated}/{@link back}/
   * {@link setRelatedTypes} all bump {@link #relatedSelectionSeq} when either happens) — either
   * way, this method's own settle correctly no-ops; it can never clobber a newer commit, and it
   * can never reach into `state`'s own lifecycle to strand it, since {@link #seq} is untouched
   * throughout. This is exactly why a RE-ENTRANT call needs its own separate guard above: two
   * overlapping calls for the same uri/selection share the same `seq` token, which
   * `seq !== this.#relatedSelectionSeq` therefore cannot use to distinguish them.
   */
  async growRelated(): Promise<void> {
    const current = this.related;
    if (current.status !== 'ready') {
      return;
    }
    if (current.growth.status === 'loading') {
      // Re-entrant call — a grow step is already in flight; see this method's own docblock
      // ("Re-entrancy guard") for why neither canGrow() nor #relatedSelectionSeq can substitute
      // for this check.
      return;
    }
    if (!canGrow(current)) {
      return;
    }
    const limit = nextLimit(current.limit);
    if (limit === null) {
      return; // unreachable — canGrow() above already requires limit < RELATED_MAX_LIMIT
    }

    // #relatedSelectionSeq (Task 7 review finding 1), not #seq — growing is scoped to the
    // CURRENT uri's CURRENT selection, never to `state`'s own navigation lifecycle. See that
    // field's own docblock for the split.
    const seq = this.#relatedSelectionSeq;
    const uri = this.#currentUri;
    if (uri === null) {
      return; // unreachable — `related` only ever reaches 'ready' once #loadRelated has set this
    }

    // FR-020: the current items stay in `this.related` untouched — only `growth` moves.
    this.related = { ...current, growth: { status: 'loading' } };

    let result: { items: RelatedItem[]; truncated: boolean };
    try {
      result = await relatedResources(uri, this.#workspaceId, {
        limit,
        itemTypeIds: stagFor(current.selection, this.#configuredItemTypeIds())
      });
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      if (seq !== this.#relatedSelectionSeq) {
        return; // superseded by a newer resolve while the fetch was in flight
      }

      // Deliberately NOT cached — a later attempt must re-request, never replay (FR-022).
      this.related = {
        ...(this.related as ReadyRelated),
        growth: {
          status: 'error',
          message: toErrorMessage(err),
          retry: () => this.growRelated()
        }
      };
      return;
    }

    if (seq !== this.#relatedSelectionSeq) {
      return; // superseded by a newer resolve while the fetch was in flight
    }

    // Final-review findings 2 and 3 (this method's own docblock, "baseline" paragraph, has the
    // full reasoning) — the baseline this record should carry:
    //
    // UNFILTERED: this grow step's OWN response already IS a valid unfiltered baseline at the NEW
    // limit — `stagFor(null, allConfigured)` and `stagFor(current.selection, allConfigured)` send
    // the IDENTICAL allowlist whenever `current.selection` is `null` (`stagFor`'s own contract,
    // `related-window.ts`) — so adopting `result` costs nothing extra and keeps the footer's
    // "{shown} of {loaded}" from going stale the instant the window grows (finding 2).
    //
    // FILTERED: no such free source exists, so whatever baseline is LIVE right now is carried
    // forward — read from `this.related`, NOT from `current` (captured before this method's own
    // `await` above): a CONCURRENT `loadRelatedBaseline()` call can resolve, or start resolving,
    // WHILE this request is in flight (reachable: a filtered item, dropdown opened, then the
    // sentinel scrolls into view) — `loadRelatedBaseline()` deliberately never bumps
    // `#relatedSelectionSeq` (it must survive a mere filter change, see `#relatedItemSeq`'s own
    // docblock), so the `seq` check above cannot detect that, and `current.baseline` would be a
    // stale pre-await snapshot. Reading `this.related` live instead — the same capture-then-narrow
    // pattern `loadRelatedBaseline()` itself already uses at its own two settle points — picks up
    // whatever the baseline actually is right now (finding 3).
    const liveRelated = this.related;
    const baseline =
      current.selection === null
        ? { items: result.items, truncated: result.truncated }
        : liveRelated.status === 'ready' &&
            liveRelated.baseline.status === 'ready'
          ? {
              items: liveRelated.baseline.items,
              truncated: liveRelated.baseline.truncated
            }
          : null;

    // Classified via #relatedStateFromRecord, exactly like #loadRelated's own settle-success
    // branch — see this method's own docblock ("On success...") for why, rather than assuming
    // `result.items` is always non-empty.
    const record: RelatedRecord = {
      selection: current.selection,
      limit,
      displayed: { items: result.items, truncated: result.truncated },
      baseline
    };
    this.#relatedCache.set(uri, record);
    this.related = this.#relatedStateFromRecord(record);
  }

  /**
   * Re-resolves {@link related} for whichever uri {@link #currentUri} is CURRENTLY showing under
   * a NEW type-filter `selection` (`related-items-filter-and-lazy-load`, Task 7; design.md
   * D1/D9/D11; FR-025/FR-028/FR-029) — the filter-change counterpart to {@link growRelated}'s
   * "load more". `selection` is taken exactly as given, verbatim — unlike {@link #loadRelated}'s
   * OWN selection derivation (`related-window.ts`'s `resolveInitialSelection`, which normalizes a
   * selection covering every declared type to `null`), this method does not re-normalize a
   * caller-supplied selection: a caller (the filter dropdown, a later task) already reads its
   * options from {@link RelatedBaseline}'s own resolved item types, so there is nothing left for
   * this method to narrow.
   *
   * Always re-requests at a RESET {@link RELATED_PAGE_SIZE} — never the possibly-grown current
   * `limit` (FR-025: a filter change starts a fresh window, it does not preserve however far
   * {@link growRelated} had grown the PREVIOUS selection's window).
   * While that request is in flight, a ready state remains ready with `refreshing: true` and the
   * optimistic selection. This keeps the section controls mounted and limits loading feedback to
   * the related-items list.
   *
   * **UNLIKE {@link growRelated}, a failed request here does NOT preserve the previously-rendered
   * list** (design.md D11): it replaces the WHOLE `related` field with `{status:'error', message,
   * retry}` — the same whole-section shape {@link #loadRelated} itself uses — because a filter
   * CHANGE has no valid list of its own to fall back on the way a failed "load more" still does
   * (growth's OLD, pre-grow page is still a perfectly good answer; a filter change's OLD page
   * answers a selection the user just asked to leave). `retry` re-invokes this exact same method
   * with the exact same `selection`.
   *
   * A zero-item success classifies to `{status:'empty', selection}` (FR-028) — never `ready` with
   * an empty list — via the SAME {@link #relatedStateFromRecord} helper every other settle path in
   * this class uses, never a fourth hand-rolled variant of that classification.
   *
   * **Invalidates the cached record for `uri` FIRST**, before the fetch even starts, so the NEW
   * selection is what ends up cached, never the stale pre-change one: on success this method
   * writes a fresh record right back (so a normal round trip is observably cache-neutral), but on
   * FAILURE nothing replaces the deleted entry — a later {@link back}/`mount()`/`select()` for
   * this uri then MISSES {@link #relatedCache} and fires a brand-new {@link #loadRelated}, which
   * re-derives the CONFIGURED default from scratch, rather than resurrecting either the failed
   * selection or the one that came before it (mirrors the established "a failure is never cached"
   * rule this whole file follows — see {@link #loadRelated}'s own docblock — extended here to
   * "an attempted change FROM a good state to a bad one leaves no cached record behind at all").
   * `baseline` is the one exception carried forward unconditionally: it is selection-independent
   * (design.md D2/D6 — always the unfiltered window), so whatever was already resolved for this
   * item — read from the OLD record, captured before it is deleted, which stays correct even when
   * `related` is currently `empty` (a shape with no `baseline` field of its own to read) — survives
   * into the new record rather than resetting to "not yet fetched" on every filter change (see the
   * module docblock's "FILTERING AND THE LAZY BASELINE" paragraph).
   *
   * BUMPS {@link #relatedSelectionSeq} (unlike {@link growRelated}, which deliberately only
   * reads it) — a filter change starts a fresh window for the CURRENT uri, not an action within
   * an existing one: this correctly supersedes a stale {@link growRelated} call left in flight
   * from the PRE-change selection (it would otherwise land after this settles and clobber the
   * new filtered list with a grown page of the OLD one) and a stale, superseded PRIOR
   * `setRelatedTypes` call, with no need for {@link growRelated}'s own bespoke re-entrancy check
   * (see that method's docblock for why it cannot just bump this counter the way this method
   * does).
   *
   * **Deliberately does NOT touch {@link #seq}** (Task 7 review finding 1 — see that field's own
   * docblock for the full incident): {@link #seq} guards `state`, not the related slot, and an
   * EARLIER revision of this method bumped it, which could permanently strand `state` at
   * `{status:'loading'}` if a filter change landed while an UNRELATED drill-down's `describe`
   * was still in flight (a stale {@link #currentUri} read during that window means this method
   * can run against the OUTGOING item even though a NEWER navigation is already underway).
   * {@link #relatedSelectionSeq} exists precisely so this method can supersede stale related-slot
   * work without being able to reach into `state`'s own lifecycle at all.
   *
   * A `SessionExpiredError` (`$lib/auth`) propagates UNCHANGED, mirroring every other
   * api-consuming path in this class.
   *
   * **A REAL, non-null, EMPTY `selection` ("Clear", unchecking the last offered option, or
   * removing the last active chip — `related-window.ts`'s `stagFor` docblock; final-review
   * finding 1) is decided ENTIRELY CLIENT-SIDE, before any request is built at all.** `stagFor`
   * returns `[]` for an empty `Set`, exactly as it does when NO configuration is available —
   * `relatedResourcesForm` (`./api`) appends one `stag` field per entry and therefore appends
   * NONE for either input, so the two meanings ("match nothing" vs. "nothing to filter by, so
   * stay unfiltered") collapse to the IDENTICAL wire shape once they reach that function, and an
   * ABSENT `stag` field is what `relatedResourcesForm`'s own docblock documents as UNFILTERED —
   * the opposite of "match nothing". This method is the ONE place that still has both pieces of
   * information (`selection` itself, not yet narrowed) to tell the two apart, so it must decide
   * before calling `stagFor`/`relatedResources` at all, never after. See the classification below.
   */
  async setRelatedTypes(selection: ReadonlySet<string> | null): Promise<void> {
    const uri = this.#currentUri;
    if (uri === null) {
      return; // unreachable — nothing to filter before any item has ever resolved
    }

    const seq = ++this.#relatedSelectionSeq;

    // Baseline data is selection-independent (design.md D2/D6) — captured from the OLD record
    // before it is invalidated below, so it survives even when `related` is CURRENTLY `empty`
    // (a shape with no `baseline` field of its own for {@link growRelated}'s "read from `current`"
    // convention to fall back on).
    const priorBaseline = this.#relatedCache.get(uri)?.baseline ?? null;

    // Invalidate FIRST: the new selection is what gets cached, never the stale pre-change record
    // — see this method's own docblock for why this matters specifically on the FAILURE path.
    this.#relatedCache.delete(uri);

    // Final-review finding 1: a REAL empty selection matches nothing, by construction — no
    // network round trip can ever answer anything else, so none is issued. Classified through the
    // SAME {@link #relatedStateFromRecord} every other settle path in this class uses (a record
    // with zero `displayed.items` always reconstructs to `{status:'empty', selection}`), so this
    // stays cache-neutral and restorable by {@link back}/`mount()`/`select()` exactly like a
    // server-confirmed empty result would be — nothing downstream needs to know this one never hit
    // the network. `baseline` still carries forward unconditionally, same as every other branch of
    // this method (design.md D2/D6 — selection-independent). No `seq` re-check is needed below:
    // nothing here ever awaits, so nothing could have superseded this synchronous assignment
    // between the bump above and this point.
    if (selection !== null && selection.size === 0) {
      const record: RelatedRecord = {
        selection,
        limit: RELATED_PAGE_SIZE,
        displayed: { items: [], truncated: false },
        baseline: priorBaseline
      };
      this.#relatedCache.set(uri, record);
      this.related = this.#relatedStateFromRecord(record);
      return;
    }

    const current = this.related;
    this.related =
      current.status === 'ready'
        ? {
            ...current,
            selection,
            growth: { status: 'idle' },
            refreshing: true
          }
        : { status: 'loading' };

    const limit = RELATED_PAGE_SIZE;

    let result: { items: RelatedItem[]; truncated: boolean };
    try {
      result = await relatedResources(uri, this.#workspaceId, {
        limit,
        itemTypeIds: stagFor(selection, this.#configuredItemTypeIds())
      });
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      if (seq !== this.#relatedSelectionSeq) {
        return; // superseded by a newer resolve while the fetch was in flight
      }

      // Deliberately NOT cached (design.md D11) — see this method's own docblock.
      this.related = {
        status: 'error',
        message: toErrorMessage(err),
        retry: () => this.setRelatedTypes(selection)
      };
      return;
    }

    if (seq !== this.#relatedSelectionSeq) {
      return; // superseded by a newer resolve while the fetch was in flight
    }

    const record: RelatedRecord = {
      selection,
      limit,
      displayed: { items: result.items, truncated: result.truncated },
      baseline: priorBaseline
    };
    this.#relatedCache.set(uri, record);
    this.related = this.#relatedStateFromRecord(record);
  }

  /**
   * Lazily resolves {@link related}'s nested `baseline` sub-state (`related-items-filter-and-
   * lazy-load`, Task 7; design.md D2/D6) — the SEPARATE unfiltered window
   * `related-window.ts`'s `typeCounts`/`typeOptions`/`countsAreExact` read the filter dropdown's
   * per-type counts and option list from. A no-op unless {@link related} is currently `ready`
   * AND `baseline.status === 'idle'` — already `loading`/`ready`/`error` means either a fetch is
   * already in flight (this SAME idle-check is what blocks a re-entrant second call: `baseline`
   * moves to `{status:'loading'}` SYNCHRONOUSLY below, before the first `await`, mirroring
   * {@link growRelated}'s identical "observable even without awaiting" convention — a second call
   * issued before the first settles sees the update already and returns immediately here) or a
   * baseline already exists and this method's job for this item is done.
   *
   * **Design.md D2 — free when unfiltered, lazy when filtered:** when `related.selection` is
   * `null`, the DISPLAYED request already IS the unfiltered request, so this reuses `items`/
   * `truncated` already in hand as the baseline and returns SYNCHRONOUSLY, issuing NOTHING —
   * mount costs exactly one related fetch whether or not a default is configured, and opening the
   * filter dropdown on an unfiltered item costs zero more. Otherwise, issues ONE
   * `relatedResources` call at the DISPLAYED window's own CURRENT `limit` (however far
   * {@link growRelated} may have already grown it) but the FULL configured allowlist —
   * `stagFor(null, allConfigured)`, deliberately NOT `related.selection` — since the dropdown's
   * counts/options need every configured type, not just the ones currently selected.
   *
   * On success (either branch), the resolved `{items, truncated}` is ALSO written back onto
   * {@link #relatedCache}'s stored record for this uri (when one exists) — keeping the cache in
   * sync with what {@link related} now holds, so a later {@link back}/`mount()`/`select()` for
   * this uri restores WITH the baseline already resolved, rather than resetting it to `idle` and
   * forcing this method to be called again (even though, per D2, a repeat call for an unfiltered
   * item is itself free).
   *
   * A rejection (other than `SessionExpiredError`, which propagates unchanged) classifies to a
   * retryable `baseline: {status:'error', message, retry}` — `retry` re-invokes this exact same
   * method. This NEVER touches the displayed `items`/`limit`/`truncated`, nor does it replace
   * `RelatedItemsState.status` with the whole-section `error` variant (design.md D11): a baseline
   * failure degrades only the filter dropdown's counts, never the list itself. Deliberately NOT
   * written to {@link #relatedCache} on failure, mirroring every other failure path in this file
   * — a retry always re-requests rather than replaying.
   *
   * Guarded by {@link #relatedItemSeq}, read (not bumped) — resolving the baseline is scoped to
   * the CURRENT ITEM, not the current selection or navigation. Deliberately NOT
   * {@link #relatedSelectionSeq} (Task 7 review finding 2): the fetch below always requests
   * `stagFor(null, allConfigured)`, the FULL configured allowlist, regardless of
   * `related.selection`, so its result stays valid across a `setRelatedTypes()` filter change —
   * discarding it there would force a wasted re-fetch on every filter change, directly against
   * design.md D2's "fetched at most once per item, then cached." It neither supersedes nor is
   * superseded by a concurrent {@link growRelated} call for the same uri either (the two touch
   * disjoint fields, `items`/`limit`/`truncated`/`growth` vs. `baseline`) — only the DISPLAYED
   * ITEM changing (a newer {@link #resolveItem}/{@link back} settling to a different uri, which
   * bumps {@link #relatedItemSeq} alongside {@link #currentUri} itself) supersedes this.
   *
   * **Because this fetch can outlive an intervening {@link setRelatedTypes} call, `this.related`
   * may no longer be `ready` by the time it settles** (that other call moves it to `loading`
   * synchronously, then to `ready`/`empty`/`error` on its own settle) — both the success and
   * failure branches below write into {@link related} ONLY when it is STILL `ready` for this uri;
   * otherwise the resolved (or failed) baseline has no live field to land in, and the write is
   * skipped there. The {@link #relatedCache} record is the durable home for the RESOLVED value
   * either way (skipped only on failure, per this file's universal "never cache a failure" rule,
   * and only when a record for this uri still exists — read FRESH at settle time, so a record
   * `setRelatedTypes` rewrote in the meantime keeps ITS OWN newer `selection`/`limit`/`items` and
   * only gains `baseline`): a later {@link back}/`mount()`/`select()`/rebuild of {@link related}
   * from that record picks the baseline up even when the live write above was skipped. The one
   * residual gap (documented, not fixed — see the fix report): if `setRelatedTypes` has already
   * DELETED the cache record (its own in-flight window, before its own settle re-populates it)
   * at the exact moment this settles, there is momentarily no record to write into either, and
   * the resolved baseline is silently dropped rather than corrupting anything — the next
   * `loadRelatedBaseline()` call simply re-fetches.
   *
   * **RETRIES from a previous `error`, not only from `idle` (final-review finding 4).** Without
   * this, a transient baseline failure was a PERMANENT dead end: `RelatedTypeFilter.svelte`'s own
   * `onOpen` used to fire only the FIRST time its dropdown opened per mount, so nothing would ever
   * call this method again for that item, and this method's own guard (below) rejected every one
   * of those never-arriving calls anyway, since only `idle` was ever eligible to (re)fetch — the
   * `error` variant `./types`'s `RelatedBaseline` promises, and its embedded `retry` closure, were
   * consequently unreachable from any component. Both halves of that are fixed together: the
   * dropdown's `onOpen` now fires on EVERY open (its own component/test), and this guard now
   * treats `error` the SAME as `idle` — a fresh attempt, not a replay. `loading`/`ready` are still
   * rejected exactly as before (the re-entrancy guard, and D2's "fetched at most once... unless it
   * failed", are both unaffected).
   */
  async loadRelatedBaseline(): Promise<void> {
    const current = this.related;
    if (current.status !== 'ready') {
      return;
    }
    if (
      current.baseline.status !== 'idle' &&
      current.baseline.status !== 'error'
    ) {
      return;
    }

    const uri = this.#currentUri;
    if (uri === null) {
      return; // unreachable — related only reaches 'ready' once #loadRelated has set this
    }

    if (current.selection === null) {
      // D2: the displayed request already IS the unfiltered one — reuse it rather than issuing
      // an identical second request.
      const baseline = { items: current.items, truncated: current.truncated };
      this.related = { ...current, baseline: { status: 'ready', ...baseline } };
      const record = this.#relatedCache.get(uri);
      if (record) {
        this.#relatedCache.set(uri, { ...record, baseline });
      }
      return;
    }

    // #relatedItemSeq (Task 7 review finding 2), not #relatedSelectionSeq/#seq — this fetch is
    // item-scoped, not selection-scoped, and must SURVIVE an intervening setRelatedTypes() call
    // rather than being discarded by it. See this method's own docblock for the full rationale.
    const seq = this.#relatedItemSeq;

    // Observable even without awaiting (mirrors growRelated's own "loading" transition) — and,
    // together with the idle-check above, is what blocks a re-entrant second call.
    this.related = { ...current, baseline: { status: 'loading' } };

    let result: { items: RelatedItem[]; truncated: boolean };
    try {
      result = await relatedResources(uri, this.#workspaceId, {
        limit: current.limit,
        itemTypeIds: stagFor(null, this.#configuredItemTypeIds())
      });
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      if (seq !== this.#relatedItemSeq) {
        return; // superseded — a DIFFERENT item is now current, this uri's baseline is moot
      }

      // A concurrent setRelatedTypes() may still be in flight for this SAME item (a mere
      // selection change does not supersede this fetch — see this method's own docblock), so
      // `this.related` can be `loading`/`empty`/`error` here, not only `ready`. Captured into a
      // local first (mirrors this method's/growRelated's own `const current = this.related`
      // convention at the top of each) so the narrowing below actually holds — TypeScript does
      // not narrow a mutable `this.`-prefixed property across statements the way it narrows a
      // local `const`. Only write into the LIVE state when it is still `ready` for this uri —
      // there is nothing to spread a `baseline` field onto otherwise, and this failure is (like
      // every other failure in this file) never cached, so there is no OTHER home for it to land
      // in.
      const liveRelated = this.related;
      if (liveRelated.status === 'ready') {
        this.related = {
          ...liveRelated,
          baseline: {
            status: 'error',
            message: toErrorMessage(err),
            retry: () => this.loadRelatedBaseline()
          }
        };
      }
      return;
    }

    if (seq !== this.#relatedItemSeq) {
      return; // superseded — a DIFFERENT item is now current, this uri's baseline is moot
    }

    const baseline = { items: result.items, truncated: result.truncated };

    // Same "may no longer be `ready`, so capture-then-narrow a local first" caveat as the catch
    // branch above.
    const liveRelated = this.related;
    if (liveRelated.status === 'ready') {
      this.related = {
        ...liveRelated,
        baseline: { status: 'ready', ...baseline }
      };
    }

    // The record is the durable home regardless of whether the live write above ran — read
    // FRESH here (never a value captured before the `await`), so a record setRelatedTypes wrote
    // WHILE this fetch was in flight keeps its own newer selection/limit/items and only gains
    // `baseline`. No record at all (setRelatedTypes's own in-flight window deletes it before
    // re-populating on ITS settle) means this resolved baseline has nowhere to land and is
    // dropped — documented in this method's own docblock as a known, narrow, non-corrupting gap.
    const record = this.#relatedCache.get(uri);
    if (record) {
      this.#relatedCache.set(uri, { ...record, baseline });
    }
  }

  /**
   * The shared resolve pipeline behind {@link mount}/{@link select}/an `error` state's `retry`
   * closure — resolves `itemUri` into {@link state} (data-model.md §4). A cache hit ({@link #cache})
   * resolves straight to `ready` with ZERO requests, without ever visiting `loading` (D-014).
   * Otherwise sets `loading` SYNCHRONOUSLY (before the first `await` — so a caller that doesn't
   * await the returned promise still observes it), then calls
   * `describeResource(itemUri, workspaceId)` (`./api`) using the constructor-injected seam
   * `workspaceId` (D-IMPL-3, never `$lib/shell`'s current workspace):
   *
   * - an EMPTY result, or the backend's id-and-label-only placeholder whose `notes`, `statuses`,
   *   and `tags` are all empty -> `{status:'unavailable', reason}` — the item is unresolvable, or
   *   the caller lacks access to it (indistinguishable on the wire) — a distinct, non-retryable
   *   terminal state, never the transport `error` state (FR-015). `reason` is an internal
   *   description, never rendered verbatim (see `./types`'s `PanelState` docstring). {@link
   *   related} is left untouched — there is no item to show related items for.
   * - a NON-EMPTY result -> parsed via {@link parseDescribed} (the active locale + the active
   *   config's known item-type ids, decisions-log.md D-IMPL-1) by {@link #parseAndCache}, which
   *   also fills `summary` (T006's leaf/store split) and populates {@link #cache} -> the parsed
   *   {@link Item} lands in `{status:'ready', item}`.
   * - a REJECTION -> `{status:'error', message, retry}`, `message` the thrown error's own truthful
   *   message ({@link toErrorMessage}), `retry` a closure that re-invokes this exact same resolve
   *   for `itemUri` — deliberately calls {@link #resolveItem} directly, NOT {@link mount} (which
   *   would additionally reset the back stack — wrong when retrying a failed {@link select}
   *   drill-down mid-history). {@link related} is left untouched on this path too.
   *
   * On EITHER `ready` outcome (cache hit or fresh parse), also resolves {@link related} for the
   * same `itemUri` via {@link #loadRelated} — awaited here so `mount()`/`select()` settle only once
   * BOTH are final, but {@link state} is written first (see the module header's "RELATED ITEMS"
   * note on why this still reads as "never blocks" to a component).
   *
   * A `SessionExpiredError` (`$lib/auth`) propagates UNCHANGED — the sign-in redirect has already
   * fired, mirrors every other api-consuming store in this codebase.
   */
  async #resolveItem(itemUri: string): Promise<void> {
    const seq = ++this.#seq;

    const cached = this.#cache.get(itemUri);
    if (cached) {
      this.state = { status: 'ready', item: cached };
      await this.#loadRelated(itemUri, seq);
      return;
    }

    this.state = { status: 'loading' };

    let results: DescribedResourceWire[];
    try {
      results = await describeResource(itemUri, this.#workspaceId);
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      if (seq !== this.#seq) {
        return; // superseded by a newer resolve while the fetch was in flight
      }

      this.state = {
        status: 'error',
        message: toErrorMessage(err),
        retry: () => this.#resolveItem(itemUri)
      };
      return;
    }

    if (seq !== this.#seq) {
      return; // superseded by a newer resolve while the fetch was in flight
    }

    const described = results[0];
    if (described === undefined || isUnavailablePlaceholder(described)) {
      this.state = {
        status: 'unavailable',
        reason: `describeResource returned no usable result for "${itemUri}" (empty or inaccessible/deleted placeholder)`
      };
      return;
    }

    this.state = { status: 'ready', item: this.#parseAndCache(described) };
    await this.#loadRelated(itemUri, seq);
  }

  /**
   * Resolves {@link related} for `itemUri` (data-model.md §4 "Related items"). Called once
   * {@link state} has settled `ready` for the same uri, from {@link #resolveItem}; ALSO called
   * (T054) fire-and-forget from {@link back} on a {@link #relatedCache} miss, and from the `retry`
   * closure this method itself embeds in an `error` outcome (below) — every caller passes the
   * {@link #seq} value active at the time of the call, this method never reads/bumps it itself.
   * Sets {@link #currentUri} to `itemUri` FIRST, synchronously, before even the cache check — see
   * that field's own docblock for why every assignment to {@link related} keeps it in sync.
   *
   * A cache hit ({@link #relatedCache}) serves instantly, with no request, expanded from the
   * stored {@link RelatedRecord} by {@link #relatedStateFromRecord}. Otherwise sets
   * `{status:'loading'}` and calls `relatedResources(itemUri, workspaceId, options)` (`./api`,
   * T041; `options` per Task 5), classifying the result exactly as {@link #relatedStateFromRecord}
   * would classify a record built from it: an empty `items` array -> `{status:'empty',
   * selection}` (never `ready` with an empty list — edge case "Item with no related items");
   * otherwise -> `{status:'ready', items, limit, truncated, selection, growth:{status:'idle'},
   * baseline:{status:'idle'}}`. Both outcomes are written to {@link #relatedCache} — a later
   * {@link back}/`mount()`/`select()` for this uri is a zero-request cache hit.
   *
   * **Replaces Task 5's interim shim** (`related-items-filter-and-lazy-load`) at the first-page
   * {@link RELATED_PAGE_SIZE} limit. The `selection` itself is RESOLVED, not hardcoded (Task 7,
   * design.md D1/D9, FR-021/FR-027): read {@link state} — guaranteed `ready` for `itemUri` by the
   * time this method is ever reached (every one of its three call sites — both branches of
   * {@link #resolveItem}, and {@link back}'s cache-miss retry — writes `state` to `ready` for the
   * SAME uri strictly before calling this) — for the displayed item's own `itemTypeId`, look up
   * that item type's `defaultRelatedItemTypeIds` on the ACTIVE `$lib/config` snapshot (`null`
   * `itemTypeId`, or no active config, short-circuits straight to "no configured default"), and
   * resolve it via `related-window.ts`'s `resolveInitialSelection` against every DECLARED item
   * type. `stagFor(selection, allConfigured)` (`related-window.ts`) then sends the selection's
   * own members when one was resolved, or the full configured allowlist when it was not —
   * unfiltered stays byte-identical to Task 6's own hardcoded-`null` behavior (and to this
   * store's pre-Task-5 behavior) whenever no default is configured, or the displayed item's type
   * carries none. FR-027 ("a selection never carries across items"): this whole derivation runs
   * FRESH every time this method is reached for a NEW uri — there is no stale prior-item
   * `selection` anywhere in scope it could accidentally reuse, since a cache HIT (immediately
   * above) already returned before this point, and each of the three call sites reaches this
   * fresh method body with nothing preserved from whatever uri was displayed before.
   *
   * A rejection classifies to `{status:'error', message, retry}` (T054, FR-012/Constitution II) —
   * `message` is the rejection's own truthful text ({@link toErrorMessage}); `retry` is a zero-arg
   * closure that re-invokes this exact same method for `itemUri`, reading {@link #seq} fresh at
   * call time (never a value captured once at failure time) so a retry issued after some OTHER
   * navigation has already moved on is correctly treated as current, not stale. The error outcome
   * is caught and classified rather than thrown, so it NEVER touches {@link state}: a related-slot
   * failure degrades only this section (data-model.md §4). **Deliberately NOT written to
   * {@link #relatedCache}** — unlike the `ready`/`empty` branch above, so that ANY later resolve
   * for this same uri (`mount()`, `select()`, `back()`, or this very `retry` closure called again)
   * finds a cache miss and re-attempts, rather than silently, permanently replaying the failure —
   * see `./types`'s `RelatedItemsState` docstring for the full rationale. This is the one
   * documented case where {@link back}'s otherwise-unconditional "0 requests" (D-014) does not
   * hold for the related slot (see {@link back}'s own docstring).
   *
   * `seq` guards this continuation the same way {@link #resolveItem}'s own describe fetch is
   * guarded, so a superseded call (a newer `mount()`/`select()`, or an intervening `back()`) never
   * clobbers a more recent {@link related} value once this settles late.
   *
   * **ALSO guarded by {@link #relatedSelectionSeq}, captured (as `relatedSelectionSeqAtStart`)
   * immediately after this method's OWN bump of it (Task 7 review finding 4 — a gap the
   * `#relatedSelectionSeq`/`#relatedItemSeq` split itself introduced):** before that split,
   * {@link setRelatedTypes} bumped the SAME `#seq` this method already checked, so a filter
   * change landing while THIS method's own INITIAL resolution for `itemUri` was still in flight
   * was accidentally caught. Once `setRelatedTypes` moved to bumping only
   * `#relatedSelectionSeq`, that protection silently disappeared: `seq !== this.#seq` alone
   * would stay FALSE (untouched — no NEW navigation happened), so this method's stale settle
   * would overwrite the selection the user had already committed via `setRelatedTypes`, in both
   * {@link #relatedCache} and {@link related}, with no error surfaced. Checking
   * `relatedSelectionSeqAtStart !== this.#relatedSelectionSeq` closes that gap: a
   * `setRelatedTypes()` call landing mid-flight (or a newer item claiming the related slot before
   * this settles) is now correctly treated as superseding this method's own initial resolution.
   *
   * **Deliberately does NOT also check {@link #relatedItemSeq}**, even though this method bumps
   * it too: every site that bumps {@link #relatedItemSeq} (this method's own top, and
   * {@link back}'s cache-hit branch) is reached ONLY as a downstream consequence of a call that
   * ALSO bumps `#seq` in the very same synchronous step ({@link #resolveItem}'s or {@link back}'s
   * own top) — so anything `#relatedItemSeq` could ever catch here, the EXISTING `seq !== this.#seq`
   * check already catches. Checking it too would be inert, never independently true when the
   * other two checks are both false. Its bump here remains load-bearing regardless — it is what
   * {@link loadRelatedBaseline} reads to survive a mere filter change while still being
   * invalidated by an item change (see that field's own docblock) — this method just is not
   * itself among that counter's readers.
   */
  async #loadRelated(itemUri: string, seq: number): Promise<void> {
    this.#currentUri = itemUri;
    // The related slot now tracks a NEW uri (Task 7 review finding 1/2) — bump BOTH related-slot
    // counters here, alongside #currentUri itself, so a growRelated()/setRelatedTypes()/
    // loadRelatedBaseline() call left in flight for whatever uri was displayed before is
    // correctly superseded, never landing in what this uri's related slot now shows.
    this.#relatedItemSeq++;
    this.#relatedSelectionSeq++;
    // Captured for this method's OWN settle guard below (Task 7 review finding 4) — see this
    // method's own docblock ("`seq` guards this continuation...") for why `#relatedItemSeq` is
    // deliberately NOT captured/checked the same way.
    const relatedSelectionSeqAtStart = this.#relatedSelectionSeq;

    const cached = this.#relatedCache.get(itemUri);
    if (cached) {
      this.related = this.#relatedStateFromRecord(cached);
      return;
    }

    this.related = { status: 'loading' };

    // Resolves the CONFIGURED default selection for the item currently in `state` (Task 7,
    // design.md D1/D9, FR-021/FR-027) — see this method's own docblock for why `state` is
    // guaranteed `ready` for `itemUri` at this point, and why this always re-derives fresh
    // rather than inheriting anything from a previously-displayed item.
    const currentState = this.state;
    const itemTypeId =
      currentState.status === 'ready' ? currentState.item.itemTypeId : null;

    const resolved =
      config.state.status === 'active' ? config.state.resolved : null;
    const declared = resolved ? [...resolved.itemTypesById.keys()] : [];
    const configured =
      itemTypeId !== null
        ? (resolved?.itemTypesById.get(itemTypeId)?.detail
            .defaultRelatedItemTypeIds ?? null)
        : null;
    const selection = resolveInitialSelection(configured, declared);
    const limit = RELATED_PAGE_SIZE;

    let result: { items: RelatedItem[]; truncated: boolean };
    try {
      result = await relatedResources(itemUri, this.#workspaceId, {
        limit,
        itemTypeIds: stagFor(selection, this.#configuredItemTypeIds())
      });
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        throw err;
      }

      if (
        seq !== this.#seq ||
        relatedSelectionSeqAtStart !== this.#relatedSelectionSeq
      ) {
        // Superseded either by a newer NAVIGATION (`#seq`) or by an intervening
        // `setRelatedTypes()`/newer item having already claimed the related slot for this uri
        // (`#relatedSelectionSeq`, Task 7 review finding 4) while this INITIAL resolution was
        // still in flight — either way, there is nothing safe left for this settle to commit.
        return;
      }

      // T054: deliberately NOT written to #relatedCache — see this method's own docstring and
      // `./types`'s RelatedItemsState docstring for why a failure must never be cached here.
      this.related = {
        status: 'error',
        message: toErrorMessage(err),
        retry: () => this.#loadRelated(itemUri, this.#seq)
      };
      return;
    }

    if (
      seq !== this.#seq ||
      relatedSelectionSeqAtStart !== this.#relatedSelectionSeq
    ) {
      // See the catch branch above for why BOTH counters are checked here.
      return;
    }

    const record: RelatedRecord = {
      selection,
      limit,
      displayed: { items: result.items, truncated: result.truncated },
      baseline: null
    };
    this.#relatedCache.set(itemUri, record);
    this.related = this.#relatedStateFromRecord(record);
  }

  /**
   * Expands a stored {@link RelatedRecord} back into the full {@link RelatedItemsState}
   * {@link related} holds (`related-items-filter-and-lazy-load`, design.md D10, Task 6) — the
   * inverse of the settle-success branches of BOTH {@link #loadRelated} and {@link growRelated}
   * (each builds a fresh `RelatedRecord`, writes it to {@link #relatedCache}, then calls straight
   * back into this to derive what it assigns to {@link related} — review finding: `growRelated`
   * used to build its own separate `ready`-shaped object here instead of sharing this
   * classification, which meant a zero-item grow result would never have been reclassified to
   * `empty` — the same reasoning is why {@link setRelatedTypes} (Task 7) also routes its own
   * settle-success branch through here rather than a fifth hand-rolled variant). The ONE place a
   * cache hit — or a freshly written record — is turned into what a component reads; used by
   * {@link #loadRelated}'s cache-hit AND settle-success branches, {@link back}'s cache-hit
   * branch, {@link growRelated}'s settle-success branch, and {@link setRelatedTypes}'s
   * settle-success branch. {@link loadRelatedBaseline} is the one settle path that deliberately
   * does NOT go through here — it only ever touches the nested `baseline` field of an ALREADY-
   * `ready` state, never `displayed.items`, so there is no ready/empty reclassification for it to
   * need.
   *
   * A record whose `displayed.items` is empty reconstructs to `{status:'empty', selection}` —
   * never `ready` with an empty list, mirroring the settle-success classification in
   * {@link #loadRelated} (edge case "Item with no related items" / FR-028's filtered variant of
   * it). Otherwise reconstructs `ready` with `growth` ALWAYS reset to `{status:'idle'}` — a cache
   * hit can never itself be "a grow step in flight or failed" (there is nothing transient stored
   * in a record to restore, see {@link RelatedRecord}'s own docblock) — and `baseline` rebuilt
   * from the record's own `baseline` window when one was cached, else `{status:'idle'}`.
   */
  #relatedStateFromRecord(record: RelatedRecord): RelatedItemsState {
    if (record.displayed.items.length === 0) {
      return { status: 'empty', selection: record.selection };
    }
    return {
      status: 'ready',
      items: record.displayed.items,
      limit: record.limit,
      truncated: record.displayed.truncated,
      selection: record.selection,
      growth: { status: 'idle' },
      baseline: record.baseline
        ? {
            status: 'ready',
            items: record.baseline.items,
            truncated: record.baseline.truncated
          }
        : { status: 'idle' }
    };
  }

  /**
   * The active `$lib/config` snapshot's full declared item-type id allowlist — the SAME
   * derivation {@link #parseAndCache} uses for `knownItemTypeIds` (decisions-log.md D-IMPL-1),
   * read fresh on every call rather than cached, mirroring that method's own posture. `[]` when
   * config is not currently `active` (defensive, unreachable in practice — see
   * {@link #parseAndCache}'s identical fallback).
   *
   * Read by both {@link #loadRelated} and {@link growRelated} as `related-window.ts`'s `stagFor`
   * second argument (`allConfigured`) — the list `stagFor` falls back to when `selection` is
   * unfiltered (`null`). Replaces what used to be an inline derivation duplicated ad hoc at the
   * one call site that needed it (Task 5's interim shim in {@link #loadRelated}); factored out
   * here because Task 6 adds a SECOND call site ({@link growRelated}) that needs the identical
   * allowlist.
   */
  #configuredItemTypeIds(): string[] {
    const configSnapshot = config.state;
    const resolvedConfig =
      configSnapshot.status === 'active' ? configSnapshot.resolved : null;
    return resolvedConfig ? [...resolvedConfig.itemTypesById.keys()] : [];
  }

  /**
   * Parses one describe result into an {@link Item} ({@link parseDescribed}, `./parse`) using the
   * currently-active `$lib/config` snapshot for `activeLocale`/`knownItemTypeIds`
   * (decisions-log.md D-IMPL-1), fills `summary` from the active config's `roles.summary`
   * property's value (T006 — the leaf parser deliberately leaves it `null`), and stores the
   * result in the per-session cache (D-014) before returning it. Falls back to an empty
   * `knownItemTypeIds` / no summary — never throws — if `$lib/config` is not currently `active`;
   * defensive, unreachable in practice, since the ancestor 004 config gate guarantees an active
   * snapshot by the time this panel can ever mount (mirrors `DashboardContext.load`'s identical
   * narrowing).
   */
  #parseAndCache(wire: DescribedResourceWire): Item {
    const configSnapshot = config.state;
    const resolved =
      configSnapshot.status === 'active' ? configSnapshot.resolved : null;

    const parsed = parseDescribed(
      wire,
      getLocale(),
      resolved ? [...resolved.itemTypesById.keys()] : []
    );

    const summaryPropertyId = resolved?.roles.summary?.id ?? null;
    const item: Item = {
      ...parsed,
      summary:
        summaryPropertyId !== null
          ? (parsed.values.get(summaryPropertyId) ?? null)
          : null
    };

    this.#cache.set(item.uri, item);
    return item;
  }
}
