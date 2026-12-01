/**
 * App-owned upload store: `UploadContext`, a module-scope runes singleton
 * (feature 010-document-upload-ingestion, T007 skeleton + T022 US1 + T040 US2 + T053 US3 +
 * T061 US4 extensions).
 *
 * Normative sources:
 * - `specs/010-document-upload-ingestion/contracts/upload-flow.md` §1 (the store surface
 *   table — `stage`/`remove`/`confirm`/`retry`, `attach(workspaceId)`/`detach()`
 *   page-lifecycle hooks, `reset()` "Clears everything (all workspaces)") and §2 ("Transfer
 *   ownership & exit guard": module-scope state that survives in-app navigation for the
 *   whole SPA session, FR-011; the single `beforeunload` handler while ≥1 transfer is
 *   `pending` or `uploading` anywhere).
 * - `specs/010-document-upload-ingestion/research.md` D-002 ("A module-scoped runes store
 *   ... owns staged files, in-flight transfers, and this session's finished uploads, keyed
 *   by workspace id ... The store resets when the shell context resets on sign-out").
 * - `specs/010-document-upload-ingestion/data-model.md` §1 (`StagedFile`, `ActiveUpload`,
 *   `HistoryWindow` — the per-workspace collections this file owns the shape of).
 *
 * SINGLETON RATIONALE: exactly ONE instance for the whole running app
 * (`export const upload = new UploadContext()`), mirroring `$lib/shell`'s `shell` and
 * `$lib/config`'s `config` — deliberately NOT a per-page-instantiated class like
 * `LibraryContext` (009). An in-flight upload must keep running (and be visible again) when
 * the member navigates away from and back to the upload page, for the whole SPA session
 * (FR-011) — a per-mount instance would lose that state on every unmount.
 *
 * OWNED STATE: per-workspace slices (`{ staged, activeUploads, history }`), keyed
 * internally by workspace id and retained in module scope for the lifetime of the app
 * session. The reactive top-level `staged`/`activeUploads`/`history` fields always mirror
 * the CURRENTLY attached workspace's own slice — the upload page only ever renders one
 * workspace at a time. `attach`/`detach` are synchronous, fire-and-forget page-lifecycle
 * hooks; `reset()` is the sign-out seam, discarding every workspace's slice at once.
 *
 * SKELETON SCOPE (T007): workspace-keyed slice storage, the `attach`/`detach` lifecycle
 * hooks, and `reset()`.
 *
 * US1 SCOPE (T022, this extension): `stage`/`remove`/`confirm`/`retry`, writing into the
 * CURRENT slice's `staged`/`activeUploads` (never a snapshot — the underlying arrays stay
 * the exact instances stored in `#slices`, mutated in place, so in-flight state keeps
 * updating correctly even after the member has navigated to a different workspace — see
 * `confirm`/`#submitUpload`), plus the `beforeunload` in-flight exit guard (contract §2).
 * `setDate` and the real per-file date prefill are NOT part of this extension — see "T053
 * SCOPE" below.
 *
 * Later tasks EXTEND this SAME class further (never duplicate its state machine elsewhere)
 * — see "T040 SCOPE", "T053 SCOPE", and "T061 SCOPE" below, each documenting the extension
 * made in that task.
 *
 * T040 SCOPE (US2, this extension) — the 5 s `mapping-tasks.php` polling protocol
 * (contracts/upload-flow.md §3; research.md D-003): `attach()` now ALSO fires an immediate
 * "initial" listing fetch (and `detach()`/`reset()` now ALSO stop the poll timer —
 * {@link stopPolling}); `confirm()`/`retry()` (re)start polling the instant they create a new
 * `'pending'` row, independent of whether that row's own ingest request ever settles;
 * `#submitUpload`'s completion triggers an immediate out-of-band refresh when its row's
 * workspace is still the one attached. New members: {@link historyError} (true only after
 * the FETCH `attach()`/{@link retryHistory} itself fires fails — a later poll-tick failure
 * never sets it, per D-003's "poll failure keeps last data" rule),
 * {@link retryHistory} (re-issues that same fetch), {@link showMore} (this task wired only
 * its minimal out-of-band-refresh seam at the current window size; window GROWTH + the
 * `exhausted` OR-rule are T061 — see "T061 SCOPE" below), {@link failureReason} (lazy,
 * per-taskId-cached `mapping-result.php` lookup, research.md D-006), and
 * {@link trackedTaskFor} (the `ActiveUpload` ↔ `TrackedTask` join by `taskId` the page/
 * components use to compute a session upload's live display state).
 *
 * T053 SCOPE (US3, this extension) — the folder picker + real per-file date wiring
 * (contracts/upload-flow.md §1; research.md D-004/D-007; data-model.md §1): `stage()` now
 * resolves each file's prefill via `detectPrefillDate` (`../dates`, filename → `lastModified`
 * → today) instead of T022's plain today-fallback; {@link setDate} edits exactly one staged
 * row's `date`, independent of every other row (FR-008/SC-007); `attach()` now ALSO fires a
 * best-effort `getFolders` fetch ({@link refreshFolders}) projected through
 * `toEligibleFolderOptions` (`../folders`, reusing 009's `$lib/library` client + pure
 * predicates unmodified) into the new {@link folderOptions} member — this fetch is fully
 * independent of the listing/polling path: it never blocks {@link attach}, and ANY failure
 * (including a truthful `403` — see `../folders.ts`'s own doc comment on the reused
 * `SESSION_EXPIRY_STATUSES` posture) degrades to `[]` rather than surfacing an error, so the
 * picker simply offers "no folder" (FR-002/Edge Cases). `#submitUpload` now also serializes
 * the row's confirmed `date` to UTC-midnight epoch seconds (`isoDateToEpochSeconds`, `../dates`)
 * and sends it as `ingestDocument`'s `docCreatedDate`.
 *
 * FR-012-3a EXTENSION (the asynchronous `llm` prefill tier + date provenance at ingest;
 * `../bm-docs/frontend-specification.md` FR-012-3a, `../bm-docs/contracts/entity-dates.md` §6) —
 * three connected additions, each documented at its own declaration: {@link stage} fires a
 * not-awaited {@link inferStagedDate} per accepted row, which upgrades that row's prefill in
 * place if `infer_doc_date.php` returns a date and the member has not edited the field
 * meanwhile (every failure path is SILENT — the heuristic value stands and no error is shown);
 * {@link setDate} latches `StagedFile.dateEdited`, which both blocks that upgrade and changes
 * what provenance is reported; and `#submitUpload` sends `docCreatedDateSource` alongside
 * `docCreatedDate`, omitting BOTH when the confirmed date does not serialize to an integer
 * (the endpoint now 400s on a non-integer value).
 *
 * T061 SCOPE (US4, this extension) — {@link showMore}'s window GROWTH and
 * `HistoryWindow.exhausted`'s OR-rule (contracts/upload-flow.md §1/§3; research.md D-005;
 * data-model.md §1 "HistoryWindow"): {@link showMore} now passes `size: 1000` straight
 * through to {@link refreshListing} (a one-way, one-step growth — D-005 rejects multi-step
 * growth) so THAT fetch is issued at the new `limit=1000` (never the pre-growth `50`), while
 * `slice.history.size`/`.entries`/`.exhausted` are only written TOGETHER, atomically, once
 * this fetch actually SETTLES — never optimistically ahead of the response landing. Every
 * OTHER caller of {@link refreshListing} (poll ticks, {@link attach}/{@link retryHistory},
 * `#submitUpload`'s refresh) omits `opts.size`, which defaults to `slice.history.size` as
 * before — so once a `showMore()` fetch has landed and grown that size to `1000`, every
 * LATER poll tick or out-of-band refresh for this workspace naturally keeps re-fetching at
 * `1000` for the rest of the session, with no separate "remember the grown size" mechanism.
 * {@link refreshListing} now also applies `exhausted`'s full OR-rule on every successful
 * fetch (the initial 50-window one AND the grown 1000-window one), evaluated against the
 * size THAT fetch actually requested: `true` when the fetch returns fewer records than that
 * size, OR unconditionally once that size is `1000` (the backend maximum — there is nowhere
 * further to grow to, so "Show more" hides even when the 1000-record page fills completely).
 *
 * T061 FOLLOW-UP (US4 review finding, CRITICAL regression fix, post-T061) — a poll tick issued
 * AFTER {@link showMore} (still at the stale pre-growth size) but that SETTLES after
 * `showMore()`'s own `limit=1000` growth response could previously drop that growth response
 * outright via `#refreshListing`'s old "last-issued-wins" out-of-order guard — clicking "Show
 * more" would then silently do nothing. Fixed by TWO changes, both documented at their own
 * declaration: {@link showMore} now restarts the poll cadence ({@link stopPolling} +
 * {@link scheduleNextPollIfNeeded}) before firing its growth fetch (best-effort race
 * mitigation), and {@link refreshListing}'s success branch now gates on
 * {@link listingAppliedSequence} (the latest APPLIED, not merely ISSUED, sequence) plus an
 * explicit monotonic-window size guard (the window only ever grows, `50` → `1000`, within a
 * session — a smaller `requestedSize` may never shrink an already-grown `slice.history.size`,
 * see {@link refreshListing}'s "OUT-OF-ORDER GUARDS" doc section for the full mechanics).
 */

import { SvelteMap } from 'svelte/reactivity';

import { SessionExpiredError } from '$lib/auth';
import { getFolders } from '$lib/library';
import { shell } from '$lib/shell';

import {
  getMappingResult,
  inferDocumentDate,
  ingestDocument,
  listMappingTasks
} from '../api';
import {
  detectPrefillDate,
  isPrefillUpgrade,
  isoDateToEpochSeconds
} from '../dates';
import { toEligibleFolderOptions } from '../folders';
import {
  activeUploadDisplayState,
  trackedTaskDisplayState
} from '../presentation';
import type {
  ActiveUpload,
  FolderOption,
  HistoryWindow,
  IsoDate,
  LocalFailureKind,
  ProcessingState,
  StagedFile,
  StagedRejection,
  TrackedTask
} from '../types';
import { PlainTextError } from '../types';
import { validateFile } from '../validate';

/**
 * The fixed listing-poll cadence (contracts/upload-flow.md §3; research.md D-003;
 * implementation-details.md "Fixed Constants") — `mapping-tasks.php` is re-fetched at this
 * interval while {@link UploadContext.attach}'s workspace has at least one visible
 * non-terminal entry ({@link UploadContext.hasNonTerminalVisibleEntry}). Not user-configurable,
 * never derived from `customization.json` (Constitution I — an operational polling cadence,
 * not workspace-facing presentation config).
 */
const POLL_INTERVAL_MS = 5000;

/**
 * The two {@link ProcessingState} values a poll never needs to keep chasing
 * (contracts/upload-flow.md §3: "at least one visible entry is non-terminal" — everything
 * NOT in this set) — backs {@link UploadContext.hasNonTerminalVisibleEntry}, reusing
 * `./presentation.ts`'s state derivation rather than re-deriving "terminal" from raw
 * `TrackedTask.state`/`ActiveUpload.phase` values a second time.
 */
const TERMINAL_PROCESSING_STATES: ReadonlySet<ProcessingState> = new Set([
  'processed',
  'failed'
]);

/**
 * Monotonic per-session counter backing every `StagedFile.localId` (research.md D-010:
 * never `Date.now()`/`Math.random()` — a plain incrementing counter is enough since
 * uniqueness only needs to hold within one running app session, not across reloads).
 * Module scope, not a class field: shared across every `UploadContext` instance that will
 * ever exist (there is only ever one, the exported singleton), and deliberately never
 * reset by `reset()` — ids only ever need to be unique, never to restart at a fixed value.
 */
let localIdCounter = 0;

/** Returns the next unique, stable, non-empty `StagedFile.localId` — see `localIdCounter`. */
function nextLocalId(): string {
  localIdCounter += 1;
  return String(localIdCounter);
}

/**
 * Formats a raw byte count as a human-readable megabyte string (`"19 MB"`, `"24.7 MB"`) —
 * at most one decimal place, dropped entirely when the rounded value is a whole number.
 * Used only to make `validateFile`'s size-rejection `params` (raw bytes) readable through
 * the `upload_rejected_size` Paraglide message (`messages/en.json`/`messages/cs.json`);
 * `validateFile` itself stays byte-based so `./validate.test.ts`'s boundary assertions
 * don't have to reason about rounding.
 */
function formatBytes(bytes: number): string {
  const megabytes = bytes / (1024 * 1024);
  const rounded = Math.round(megabytes * 10) / 10;
  const formatted = Number.isInteger(rounded)
    ? String(rounded)
    : rounded.toFixed(1);
  return `${formatted} MB`;
}

/**
 * Reformats a `validateFile()` size-rejection's raw-byte `params` (`{ limit, size }`) into
 * human-readable MB strings via `formatBytes` — every other rejection (`null`, or a format
 * rejection's `{ extension, accepted }`) passes through unchanged. Keeps `validate.ts` a
 * pure byte-based leaf while giving `stage()`'s stored `StagedRejection` display-ready
 * params (see the module doc comment).
 */
function formatSizeRejectionParams(
  rejection: StagedRejection | null
): StagedRejection | null {
  if (rejection === null || rejection.reasonKey !== 'upload_rejected_size') {
    return rejection;
  }

  const params = rejection.params ?? {};
  return {
    ...rejection,
    params: {
      ...params,
      limit: formatBytes(Number(params.limit)),
      size: formatBytes(Number(params.size))
    }
  };
}

/**
 * Classifies an `ingestDocument()` rejection into a `LocalFailureKind` (data-model.md §1):
 * `'session'` for an auth session-expiry (`SessionExpiredError`, `$lib/auth`), `'server'`
 * for a non-2xx `ingest_doc.php` response (`PlainTextError`, `../types` — the request
 * reached the server and got an error body back), and `'network'` for everything else (a
 * transport-level failure — the request never got a response at all).
 */
function classifyLocalFailure(err: unknown): LocalFailureKind {
  if (err instanceof SessionExpiredError) {
    return 'session';
  }
  if (err instanceof PlainTextError) {
    return 'server';
  }
  return 'network';
}

/** The default (empty) `HistoryWindow` every new workspace slice — and `reset()` — starts
 *  from (data-model.md §1: the 50-entry window is the initial size before `showMore()`,
 *  T061, ever grows it to 1000). A fresh object every call — never a shared constant — so
 *  distinct slices (and the module fields after `reset()`) never alias the same instance. */
/**
 * `Array#sort` comparator for the serial upload order ({@link UploadContext.confirm}): oldest
 * confirmed `date` first. `IsoDate`s (`YYYY-MM-DD`) order correctly as plain strings; a date
 * that doesn't serialize (a cleared date input — `isoDateToEpochSeconds` yields `NaN`, and
 * the document is then ingested with no `docCreatedDate`, i.e. dated "now") sorts last. Equal
 * keys compare `0`, so the stable sort keeps their staging order.
 */
function compareByUploadOrder(a: StagedFile, b: StagedFile): number {
  const aDated = Number.isInteger(isoDateToEpochSeconds(a.date));
  const bDated = Number.isInteger(isoDateToEpochSeconds(b.date));

  if (aDated !== bDated) {
    return aDated ? -1 : 1;
  }
  if (!aDated || a.date === b.date) {
    return 0;
  }
  return a.date < b.date ? -1 : 1;
}

function createEmptyHistory(): HistoryWindow {
  return { size: 50, entries: [], exhausted: false };
}

/**
 * One workspace's independent collection (data-model.md §1) — never shared by reference
 * across two different workspace ids; see {@link UploadContext.attach}.
 *
 * `staged`/`activeUploads`/`history` are always captured directly FROM `UploadContext`'s own
 * reactive fields right after those fields were (re)published for this workspace (never
 * freshly-literal values written straight into this interface) — see the "reference-identity
 * mechanics" note on {@link UploadContext.attach} for why that matters. `historyError` (T040)
 * is a plain `boolean` — it has no reference identity to preserve, so {@link UploadContext.attach}
 * copies its VALUE (not a shared reference) into/out of the top-level {@link UploadContext.historyError}
 * mirror instead.
 */
interface WorkspaceSlice {
  staged: StagedFile[];
  activeUploads: ActiveUpload[];
  history: HistoryWindow;
  /** T040 — mirrors {@link UploadContext.historyError} for this workspace: true only when
   *  this workspace's own most recent INITIAL listing fetch (the one {@link UploadContext.attach}
   *  or {@link UploadContext.retryHistory} fired) failed. */
  historyError: boolean;
}

/**
 * The document upload & ingestion feature's app-owned store — see the module header above
 * for the full singleton rationale, owned state, and the seams later tasks extend.
 */
class UploadContext {
  /** The currently-attached workspace's staged (not-yet-submitted) files. Mirrors that
   *  workspace's `WorkspaceSlice.staged` — see {@link attach}. Populated by `stage()` (T022). */
  staged = $state<StagedFile[]>([]);

  /** The currently-attached workspace's session uploads (from confirm until the session
   *  ends). Mirrors that workspace's `WorkspaceSlice.activeUploads` — see {@link attach}.
   *  Populated by `confirm()` (T022). */
  activeUploads = $state<ActiveUpload[]>([]);

  /** The currently-attached workspace's upload-history listing window. Mirrors that
   *  workspace's `WorkspaceSlice.history` — see {@link attach}. Fetched by {@link refreshListing}
   *  (T040); grown 50→1000 by `showMore()` (T061). */
  history = $state<HistoryWindow>(createEmptyHistory());

  /**
   * T040 (contracts/upload-flow.md §1/§3; research.md D-003) — true only when the
   * currently-attached workspace's own most recent INITIAL listing fetch (the one
   * {@link attach} or {@link retryHistory} fired) failed; a later POLL-tick failure never
   * sets this (the poll silently keeps the last good {@link history} instead — "no flash").
   * Mirrors that workspace's `WorkspaceSlice.historyError` — see {@link attach}. Drives the
   * upload page's "load error + retry" state (contracts/upload-flow.md §4); `false` = no
   * active error (the default, and the state after any successful fetch).
   */
  historyError = $state(false);

  /**
   * T053 (US3; contracts/upload-flow.md §1 "Folder picker"; research.md D-007) — the
   * eligible-folder options for the CURRENTLY-attached workspace's folder `<select>`, sorted
   * alphabetically by name (`toEligibleFolderOptions`, `../folders` — 009's reused
   * `$lib/library` client + pure predicates, no 010-owned eligibility logic). Defaults to `[]`
   * (before any {@link attach}, or while a workspace has none/the fetch is still pending) —
   * an empty array renders the picker with only the "no folder" default, never an error
   * (FR-002/Edge Cases). Refetched by {@link attach} (via {@link refreshFolders}) on every
   * attach/workspace-switch; NOT persisted per workspace like `staged`/`activeUploads`/`history`
   * — folder membership can change between visits, so this is always fetched fresh rather than
   * retained across navigation.
   */
  folderOptions = $state<FolderOption[]>([]);

  /** Every workspace this store has ever seen this app session, keyed by workspace id —
   *  the module-scope persistence mechanism behind FR-011 (a workspace's collections
   *  survive navigating away and back, or switching to another workspace and back). Never
   *  exposed directly; only the currently-attached slice's contents are, via the top-level
   *  `staged`/`activeUploads`/`history` fields. Plain field, not reactive state: consumers
   *  never read this map itself, only the published top-level fields it backs. */
  #slices = new Map<string, WorkspaceSlice>();

  /** The currently-attached workspace's id (T022), or `null` before any {@link attach}.
   *  Set by {@link attach}; read by {@link confirm} to stamp new `ActiveUpload`s and to
   *  build the `ingestDocument` request — never by {@link retry}, which reads the
   *  workspace id already stored on the `ActiveUpload` being retried instead. Plain field,
   *  not reactive state: never rendered directly. */
  #currentWorkspaceId: string | null = null;

  /** Count of `ActiveUpload`s in `'pending'` or `'uploading'` phase **across every
   *  workspace slice**, not just the currently-attached one (contracts/upload-flow.md §2:
   *  "anywhere") — backs the single shared `beforeunload` guard
   *  ({@link syncBeforeUnloadGuard}); a row still waiting its turn in the serial queue would
   *  be lost on unload just like one in flight. Incremented the moment a row is confirmed or
   *  retried ({@link confirm}/{@link retry}, synchronously, before the request is even sent)
   *  and decremented exactly once when that same row settles to a terminal phase
   *  ({@link submitUpload}'s `finally`). Plain field, not reactive state: only ever read by
   *  this class itself. */
  #inFlightUploads = 0;

  /** The serial upload queue, **shared across every workspace slice**: rows confirmed or
   *  retried but not yet sent (`phase: 'pending'`), in send order. Each entry carries the
   *  OWNING slice's `activeUploads` array (see {@link submitUpload}). Drained one request at
   *  a time by {@link drainUploadQueue} — the next file is sent only after the previous
   *  request has settled (success or failure), never in parallel. Plain field, not reactive
   *  state: never rendered directly (each row's own `phase` is what the page shows). */
  #uploadQueue: Array<{ activeUploads: ActiveUpload[]; localId: string }> = [];

  /** Whether {@link drainUploadQueue} is currently running — guards against a second
   *  concurrent drain loop (which would put two requests in flight at once). */
  #uploadQueueDraining = false;

  /** Bumped by {@link reset}: lets a request that was already in flight when the member
   *  signed out settle without touching the (already-zeroed) {@link inFlightUploads}
   *  counter of the NEXT session. */
  #sessionGeneration = 0;

  /** One `AbortController` per row whose ingest request is currently in flight, keyed by
   *  `localId` (unique across workspaces — the counter is module-scope). Created by
   *  {@link submitUpload} just before the request, aborted by {@link cancel}, deleted in
   *  `finally`. Its `signal.aborted` is what classifies a failure as `'cancelled'`. Plain
   *  field, not reactive state. */
  #uploadAbortControllers = new Map<string, AbortController>();

  /** The single registered `beforeunload` listener (contracts/upload-flow.md §2), or `null`
   *  when none is registered — see {@link syncBeforeUnloadGuard}. */
  #beforeUnloadHandler: ((event: BeforeUnloadEvent) => void) | null = null;

  /**
   * T040 — the pending `setTimeout` handle for the NEXT scheduled `mapping-tasks.php` poll
   * tick, or `null` when nothing is scheduled (either because polling never started, the
   * currently-attached workspace has nothing non-terminal left to watch, or
   * {@link detach}/{@link reset} just cancelled it). At most one timer ever exists at a
   * time — this store only ever polls whichever ONE workspace is currently attached (research.md
   * D-003: "No polling while the page is closed"). Plain field, not reactive state: never
   * rendered directly, only used to guard against scheduling a second concurrent timer and
   * to let {@link stopPolling} cancel a still-pending tick. **Load-bearing for test isolation**:
   * this store is a module-scope singleton reused across every test in this feature's test
   * file, so a timer left dangling past one test's own `detach()`/`reset()` would eventually
   * fire against a LATER, unrelated test — {@link detach} and {@link reset} both clear this
   * unconditionally (never conditionally on whether a poll "made sense" to have been running).
   */
  #pollTimer: ReturnType<typeof setTimeout> | null = null;

  /**
   * T040 (research.md D-006; data-model.md §1 "Failure-reason cache") — the lazily-filled,
   * per-`taskId` cache backing {@link failureReason}: `undefined` (key absent) = never looked
   * up; `null` = looked up, no reason available; a `string` = the resolved reason.
   * `SvelteMap` (not a plain `Map`) so a `.get()` read from a component's render body is
   * tracked reactively — the component re-renders once a pending lookup's `.then()` callback
   * fills in the entry (mirrors `FolderTreeRow.svelte`'s `SvelteSet` precedent for the same
   * reason: a plain `Map`/`Set`, even inside a `$state`-holding class, is NOT itself made deeply
   * reactive by `$state()` — `svelte/reactivity`'s wrappers are the sanctioned way to get that).
   * Keyed globally (not per-workspace): `taskId`s are backend-assigned and unique across the
   * whole app session, so nothing is gained by scoping this cache per workspace slice.
   */
  #failureReasonCache = new SvelteMap<string, string | null>();

  /** T040 — `taskId`s with an in-flight `getMappingResult` lookup, guarding
   *  {@link failureReason} against firing a second concurrent request for the same `taskId`
   *  while the first is still pending (research.md D-006: "at most once per visible failed
   *  task"). Plain `Set`, not reactive: purely an internal dedup guard, never rendered. */
  #failureReasonPending = new Set<string>();

  /**
   * CRITICAL regression fix — per-workspace monotonic listing-request sequence counter,
   * backing {@link #refreshListing}'s out-of-order guards: `#refreshListing` can be triggered
   * concurrently from several independent sources for the SAME workspace (the initial
   * {@link attach}/{@link retryHistory} fetch, a scheduled poll tick, `#submitUpload`'s
   * per-response refresh, {@link showMore}), and nothing guarantees those requests SETTLE in
   * the same order they were ISSUED in — a slow earlier request can resolve after a faster
   * later one. Each `#refreshListing` call increments and captures this workspace's counter
   * the moment its fetch is ISSUED, purely to give every in-flight request a stable identity
   * to compare against {@link listingAppliedSequence} (see that field's own doc comment for
   * how a SUCCESS is actually gated — this counter alone is NOT sufficient, see the T061
   * follow-up note below) and, on a FAILURE, against the latest ISSUED value directly (a
   * failed request is dropped once a STRICTLY NEWER one has since been issued, whether or not
   * that newer one has settled yet — no point flashing an error for a request a fresher one is
   * already superseding). Plain field, not reactive: purely an internal ordering guard, never
   * rendered. Cleared per-workspace-key by {@link reset} for tidiness (harmless either way —
   * `reset()` also clears `#slices`, so `#refreshListing`'s own "workspace never attached"
   * guard would already short-circuit a stale post-reset settlement).
   *
   * T061 FOLLOW-UP (US4 review finding, CRITICAL) — a plain "drop unless I'm the
   * MOST-RECENTLY-ISSUED request" rule (comparing directly against this counter's live value)
   * turned out to be too aggressive for the SUCCESS branch once {@link showMore} entered the
   * picture: a poll tick ISSUED after `showMore()` (still at the stale pre-growth size, since
   * the window hasn't grown yet) but that has not yet SETTLED would already make `showMore()`'s
   * own, more valuable, limit=1000 response look "stale" the instant it later settles — even
   * though nothing has actually been APPLIED yet that it needs to defer to. `#refreshListing`'s
   * success branch therefore no longer compares against this live "latest ISSUED" counter;
   * see {@link listingAppliedSequence} for the corrected guard, which compares against the
   * latest response that has actually LANDED instead.
   */
  #listingRequestSequence = new Map<string, number>();

  /**
   * T061 FOLLOW-UP (US4 review finding, CRITICAL regression fix) — per-workspace "highest
   * `#listingRequestSequence` value actually APPLIED to `history` so far", backing
   * {@link #refreshListing}'s SUCCESS-branch out-of-order guard. Distinct from
   * {@link listingRequestSequence} (which tracks the latest ISSUED request, used for the
   * failure branch and to hand out sequence numbers in the first place): a settling SUCCESS is
   * only dropped as stale when a response with a STRICTLY HIGHER sequence number has already
   * been APPLIED — never merely because a strictly-newer request has been ISSUED but not yet
   * settled. This is what lets an EARLIER-issued but still-pending {@link showMore} growth
   * response apply normally even after a LATER-issued (but conceptually stale, still
   * pre-growth-size) poll tick has already been issued racing it — the poll tick's own,
   * separate {@link listingRequestSequence}-based check would have wrongly called the growth
   * response "stale" the moment the poll tick was issued, even though the poll tick's response
   * hadn't landed (and might never carry anything more valuable) yet.
   *
   * Applying this guard ALONE is not enough to protect a grown window, though: a
   * later-APPLIED-sequence response can still legitimately carry a SMALLER `requestedSize`
   * than what is already applied (exactly the racing poll tick above, once its own turn to
   * settle comes) — see {@link refreshListing}'s own doc comment for the companion
   * monotonic-window size guard this field's check is always paired with. Only ever advanced
   * forward (never rewound) — see {@link refreshListing}. Plain field, not reactive: purely an
   * internal ordering guard, never rendered. Cleared per-workspace-key by {@link reset},
   * alongside {@link listingRequestSequence}, for the same reasons.
   */
  #listingAppliedSequence = new Map<string, number>();

  /**
   * Page-lifecycle hook (`onMount`-shaped): selects `workspaceId`'s slice — creating a
   * fresh empty one the first time this store sees that id — and publishes it onto the
   * reactive top-level `staged`/`activeUploads`/`history` fields. A workspace attached
   * before RETAINS its existing collections verbatim (same references, not content
   * copies) — module-scope persistence across in-app navigation (FR-011,
   * contracts/upload-flow.md §2). Synchronous and fire-and-forget; never throws.
   *
   * REFERENCE-IDENTITY MECHANICS (load-bearing, do not "simplify" away): Svelte 5's `$state`
   * wraps every object/array VALUE assigned to a state field in a fresh reactive `Proxy` —
   * UNLESS that value is already such a proxy (carries `$state`'s internal brand), in which
   * case the assignment reuses it unchanged instead of double-wrapping. This method exploits
   * exactly that: on a first-time attach it assigns brand-new plain arrays/object literals to
   * `staged`/`activeUploads`/`history` (each becoming a newly-minted proxy) and THEN reads
   * those now-proxied field values back into the slice it stores — never the pre-assignment
   * raw literals. On every later re-attach it assigns the SLICE's already-proxied values back
   * onto the fields, which Svelte recognizes as already-wrapped and passes through as-is —
   * so `upload.staged` (etc.) after a re-attach is the exact same object a caller may have
   * captured from an earlier attach. Assigning a slice's raw literal directly (or rebuilding
   * one from scratch on every attach) would instead mint a NEW proxy each time and silently
   * break that identity — the "two different workspace ids keep independent collections" /
   * "re-attaching retains existing collections" tests in this file's `.test.ts` pin exactly
   * this distinction down.
   *
   * T040 EXTENSION: also (re)starts the polling protocol for `workspaceId` — cancels any
   * timer left over from whichever workspace was attached before ({@link stopPolling}, so a
   * workspace switch never lets the OLD workspace's tick fire against the newly-attached
   * one) and fires an immediate "initial" listing fetch ({@link refreshListing},
   * `isInitial: true` — contracts/upload-flow.md §3's "page attach" / "workspace switch"
   * immediate-refresh triggers are the same event, this ONE call). A FAILED initial fetch
   * sets {@link historyError} true (see {@link refreshListing}'s own doc comment for the
   * initial-vs-poll distinction); a successful one populates {@link history} and (via
   * {@link refreshListing}'s own tail) schedules the next poll tick if anything visible is
   * still non-terminal.
   *
   * T053 EXTENSION (US3): also resets {@link folderOptions} to `[]` and fires a SEPARATE,
   * best-effort `getFolders` fetch for `workspaceId` ({@link refreshFolders}) — deliberately
   * independent of the listing/polling fetch above: it is never awaited here, so it can never
   * delay or fail this method, and {@link refreshFolders} itself swallows every error (see its
   * own doc comment) rather than ever rejecting/throwing back into `attach`.
   */
  attach(workspaceId: string): void {
    this.#currentWorkspaceId = workspaceId;

    const existing = this.#slices.get(workspaceId);

    if (existing) {
      this.staged = existing.staged;
      this.activeUploads = existing.activeUploads;
      this.history = existing.history;
      this.historyError = existing.historyError;
    } else {
      this.staged = [];
      this.activeUploads = [];
      this.history = createEmptyHistory();
      this.historyError = false;

      this.#slices.set(workspaceId, {
        staged: this.staged,
        activeUploads: this.activeUploads,
        history: this.history,
        historyError: this.historyError
      });
    }

    this.#stopPolling();
    void this.#refreshListing(workspaceId, { isInitial: true });

    this.folderOptions = [];
    void this.#refreshFolders(workspaceId);
  }

  /**
   * Page-lifecycle hook (`onDestroy`-shaped): stops page-scoped activity — T040: cancels the
   * pending poll timer, if any ({@link stopPolling}), AND clears {@link #currentWorkspaceId}
   * (CRITICAL regression fix, mirroring what {@link reset} already did). This second part is
   * load-bearing, not cosmetic: {@link stopPolling} only cancels a timer that has already been
   * SCHEDULED — it does nothing for a poll fetch that is already IN FLIGHT the moment `detach()`
   * runs. That fetch's own `#refreshListing` tail unconditionally calls
   * {@link scheduleNextPollIfNeeded} on settling, and that method's very first guard is
   * `workspaceId === this.#currentWorkspaceId` — clearing the pointer here is what makes that
   * guard fail for the just-detached workspace, so a settling in-flight fetch can never
   * reschedule a new timer (without this, an unmounted page would keep polling in the
   * background indefinitely). Deliberately does NOT clear the top-level fields or any slice:
   * transfers keep running/visible in module scope regardless of which page is mounted
   * (contracts/upload-flow.md §2, FR-011); the LISTING itself is re-fetched fresh the next time
   * this (or any) workspace is {@link attach}ed rather than kept warm while nobody is watching
   * (research.md D-003: "No polling while the page is closed") — and {@link attach} re-sets
   * {@link #currentWorkspaceId} as its very first action, so a later re-attach (including of
   * the SAME workspace id) still works exactly as before. Synchronous, fire-and-forget; safe
   * to call with no prior {@link attach} and safe to call repeatedly.
   *
   * T053 EXTENSION (US3): also clears {@link folderOptions} back to `[]` — unlike
   * `staged`/`activeUploads`/`history`, folder options are page-scoped presentation data with
   * no in-flight transfer riding on them, so there is nothing lost by not retaining them while
   * unmounted; {@link attach} always refetches them fresh on the next (re-)attach anyway.
   */
  detach(): void {
    this.#currentWorkspaceId = null;
    this.#stopPolling();
    this.folderOptions = [];
  }

  /**
   * Validates and appends one `StagedFile` per `File` (contracts/upload-flow.md §1;
   * data-model.md §1 "StagedFile") into the CURRENTLY-attached workspace's `staged`
   * (mutates it in place — same array instance the slice map holds, preserving reference
   * identity across attach/detach cycles). Never throws; never uploads (SC-002 — staging is
   * purely local until {@link confirm}).
   *
   * Each file is run through `validateFile` (`../validate`); both valid (`rejection: null`)
   * and rejected rows are appended (rejected rows stay individually removable via
   * {@link remove}, exactly like valid ones — they are simply excluded from
   * {@link confirm}'s submission). A size rejection's raw-byte `params` are reformatted to
   * human-readable MB strings ({@link formatSizeRejectionParams}) so the
   * `upload_rejected_size` message renders readably; a format rejection's `params` pass
   * through unchanged.
   *
   * Every row gets a fresh, unique `localId` ({@link nextLocalId}) and its real per-file
   * `date`/`prefill` (T053, US3): {@link detectPrefillDate} (`../dates`) resolves the
   * filename-pattern → `File.lastModified` → today detection order (research.md D-004) —
   * `date` is initialized to the resolved `prefill.date` and stays independently editable per
   * row afterward ({@link setDate}, FR-008/SC-007).
   *
   * FR-012-3a EXTENSION — the asynchronous `llm` prefill tier: every ACCEPTED row (a rejected
   * row is never submitted, so spending a model call on it would be waste) additionally kicks
   * off a not-awaited {@link inferStagedDate}. The synchronous prefill above is what the member
   * sees immediately; the row is marked `datePending` until inference settles and is upgraded in
   * place only if it wins (see {@link inferStagedDate}). Staging itself stays synchronous and
   * never throws — the inference is fire-and-forget in every sense.
   */
  stage(files: File[]): void {
    for (const file of files) {
      const rejection = formatSizeRejectionParams(validateFile(file));
      const prefill = detectPrefillDate(file);

      const stagedFile: StagedFile = {
        localId: nextLocalId(),
        file,
        name: file.name,
        sizeBytes: file.size,
        date: prefill.date,
        prefill,
        datePending: rejection === null,
        dateEdited: false,
        rejection
      };

      this.staged.push(stagedFile);

      if (rejection === null) {
        void this.#inferStagedDate(this.staged, stagedFile.localId);
      }
    }
  }

  /**
   * FR-012-3a — resolves the asynchronous `llm` prefill tier for one staged row and applies it
   * IN PLACE if it is still wanted. Never awaited by {@link stage}, never throws, and never
   * surfaces an error: `inferDocumentDate` (`../api`) is total and answers `null` for a failure,
   * a timeout, a 404 on an environment where `infer_doc_date.php` is not deployed, and the
   * documented `{"date": null}` no-result alike — in every one of those cases the heuristic
   * prefill simply stands, silently.
   *
   * The upgrade is guarded three ways, all re-checked AFTER the await since the row may have
   * moved on while the request was in flight:
   * - the row must still exist in `staged` (not removed, not already confirmed),
   * - `dateEdited` must still be false — a member edit outranks every tier (FR-012-3a: "A user
   *   edit overrides every tier"), so a late inference must never overwrite it,
   * - the new tier must actually outrank the current one ({@link isPrefillUpgrade}), which for
   *   `'llm'` is always true against the three synchronous tiers but is expressed through the
   *   shared ordering rather than assumed here.
   *
   * `datePending` is cleared in a `finally` so the pending affordance disappears on every path,
   * including the ones where nothing is applied.
   *
   * `staged` is the array reference captured by the caller (the same posture
   * {@link submitUpload} takes with `activeUploads`): a workspace switch reassigns
   * `this.staged` to a different slice's array, and this row's result must still land on ITS
   * own row, never on whichever workspace happens to be attached when the response arrives.
   */
  async #inferStagedDate(staged: StagedFile[], localId: string): Promise<void> {
    const row = staged.find((candidate) => candidate.localId === localId);
    if (!row) {
      return;
    }

    try {
      const inferred = await inferDocumentDate(row.file);
      if (inferred === null) {
        return;
      }

      const current = staged.find((candidate) => candidate.localId === localId);
      if (!current || current.dateEdited) {
        return;
      }

      const upgraded = detectPrefillDate(current.file, new Date(), inferred);
      if (!isPrefillUpgrade(current.prefill.source, upgraded.source)) {
        return;
      }

      current.prefill = upgraded;
      current.date = upgraded.date;
    } finally {
      const settled = staged.find((candidate) => candidate.localId === localId);
      if (settled) {
        settled.datePending = false;
      }
    }
  }

  /**
   * T053 (US3; contracts/upload-flow.md §1 "setDate(localId, date)"; FR-008/SC-007) — edits
   * exactly the staged row whose `localId` matches, leaving every other row's `date`
   * untouched (per-file date isolation). Mutates the matched row IN PLACE, through the
   * CURRENT slice's own `staged` array (never a copy) — the same reference-identity posture
   * `remove`/`stage` already rely on. `prefill` (the original detection result) is left
   * unchanged — only `date`, the member's current edit, moves. A no-op (never throws) when
   * `localId` doesn't match any current row.
   *
   * FR-012-3a EXTENSION: also latches `dateEdited`, which has two effects — an inference result
   * still in flight can no longer overwrite this row ({@link inferStagedDate}), and the ingest
   * request reports `docCreatedDateSource: 'userEdited'` rather than the winning prefill tier.
   * The flag is one-way: it is never cleared, because a member who has touched the field owns it
   * for the rest of that row's life.
   */
  setDate(localId: string, date: IsoDate): void {
    const target = this.staged.find((row) => row.localId === localId);

    if (target) {
      target.date = date;
      target.dateEdited = true;
    }
  }

  /**
   * Removes exactly the staged row whose `localId` matches, leaving every other row in
   * place (contracts/upload-flow.md §1 "remove(localId)"; FR-008/SC-007) — identical
   * whether that row is valid or rejected. A no-op (never throws) when `localId` doesn't
   * match any current row.
   */
  remove(localId: string): void {
    const index = this.staged.findIndex((row) => row.localId === localId);

    if (index !== -1) {
      this.staged.splice(index, 1);
    }
  }

  /**
   * Submits every currently-staged **valid** row (`rejection === null`) as a fresh
   * `ActiveUpload` and clears the staged list — rejected rows are dropped along with it,
   * never submitted (contracts/upload-flow.md §1 "confirm(folderId)"; SC-002).
   *
   * For each valid row: builds an `ActiveUpload` (`phase: 'pending'`, carrying over
   * `localId`/the staged `file` (retained verbatim for {@link retry}) /`date`, the
   * currently-attached workspace's id, and `folderId` as given — `null` for "no folder",
   * FR-007), pushes it onto the CURRENT workspace's `activeUploads` (captured once up
   * front, so a later in-app navigation away from this workspace can never redirect this
   * upload's eventual response to the wrong slice — see {@link submitUpload}), then
   * appends it to the shared serial upload queue ({@link enqueueUpload}).
   *
   * UPLOAD ORDER: the rows are sent ONE AT A TIME, oldest confirmed `date` first — the next
   * file's `ingestDocument` (`../api`) request starts only after the previous one has settled
   * (success or failure; a failure never stops the queue). A row whose date is not
   * serializable (a cleared date input — ingested with no `docCreatedDate`, i.e. dated "now")
   * goes last; rows with the same date keep their staging order (`Array#sort` is stable).
   * `activeUploads` receives the rows in that same order. A batch confirmed while an earlier
   * one is still uploading is appended behind it, never interleaved or run in parallel.
   *
   * T053 (US3): each row's confirmed `date` is carried onto its `ActiveUpload` unchanged here;
   * `#submitUpload` (below) is what actually serializes it to UTC-midnight epoch seconds
   * (`isoDateToEpochSeconds`, `../dates`) and sends it as `ingestDocument`'s `docCreatedDate` —
   * this method itself does no date conversion.
   *
   * FR-012-3a: the row's date PROVENANCE is frozen onto the `ActiveUpload` here, at confirm
   * time — `'userEdited'` when the member had touched the field, else the prefill tier that
   * actually won — so a later {@link retry} reports the same value the original submission did,
   * and a `llm` answer that settles after confirm can no longer change what was reported.
   *
   * T040: each new `'pending'` row makes this workspace non-terminal, so every row also
   * (re)starts the poll ({@link scheduleNextPollIfNeeded}) — independent of whether its own
   * `ingestDocument` request ever settles (research.md D-003 "a new upload restarts polling
   * even after it had gone quiet"). `#submitUpload`'s own completion separately fires an
   * immediate out-of-band refresh once the response actually lands.
   *
   * A no-op (never throws) when called before any {@link attach}.
   */
  confirm(folderId: string | null): void {
    const workspaceId = this.#currentWorkspaceId;

    if (workspaceId === null) {
      return;
    }

    const activeUploads = this.activeUploads;
    const validRows = this.staged
      .filter((row) => row.rejection === null)
      .sort(compareByUploadOrder);

    for (const row of validRows) {
      const activeUpload: ActiveUpload = {
        localId: row.localId,
        workspaceId,
        documentName: row.name,
        date: row.date,
        // FR-012-3a / entity-dates.md §6: a member edit outranks every prefill tier and is
        // reported as its own source; otherwise the tier that actually won is reported.
        dateSource: row.dateEdited ? 'userEdited' : row.prefill.source,
        folderId,
        file: row.file,
        phase: 'pending',
        taskId: null,
        graphId: null,
        localFailure: null
      };

      activeUploads.push(activeUpload);
      this.#beginUpload();
      this.#scheduleNextPollIfNeeded(workspaceId);
      this.#enqueueUpload(activeUploads, activeUpload.localId);
    }

    this.staged.splice(0, this.staged.length);
  }

  /**
   * Re-submits a `'local-failed'` `ActiveUpload`'s retained `File` as a fresh
   * `ingestDocument` request — no resume, a brand-new request built from the same `File`
   * handle (contracts/upload-flow.md §1 "retry(localId)"; FR-017). Sets the row back to
   * `phase: 'pending'` (clearing `localFailure`) synchronously and appends it to the END of
   * the shared serial upload queue, so it is sent only once every upload already queued or
   * in flight has settled (it starts immediately — `'uploading'` — when the queue is idle);
   * the beforeunload guard engages immediately either way.
   *
   * A no-op (never throws) when `localId` doesn't match a currently-attached
   * `ActiveUpload`, or matches one that isn't `'local-failed'` (nothing retryable).
   *
   * T040: like {@link confirm}, moving a row back to `'pending'` (re)starts polling for
   * its workspace ({@link scheduleNextPollIfNeeded}) immediately, independent of whether the
   * retried request ever settles.
   */
  retry(localId: string): void {
    const activeUploads = this.activeUploads;
    const target = activeUploads.find((row) => row.localId === localId);

    if (!target || target.phase !== 'local-failed') {
      return;
    }

    target.phase = 'pending';
    target.localFailure = null;
    this.#beginUpload();
    this.#scheduleNextPollIfNeeded(target.workspaceId);

    this.#enqueueUpload(activeUploads, localId);
  }

  /**
   * Cancels a `'pending'` or `'uploading'` row (contracts/upload-flow.md §1) — the row becomes
   * `'local-failed'` with `localFailure: { kind: 'cancelled' }`, so the existing Failed chip,
   * reason and {@link retry} apply unchanged.
   *
   * - `'pending'`: removed from the serial queue ({@link uploadQueue}) before its request is
   *   ever issued; flipped to `'local-failed'` synchronously. The row never reaches
   *   {@link submitUpload}, so the in-flight counter is decremented HERE, once.
   * - `'uploading'`: aborts the row's own request controller; {@link submitUpload}'s `catch`
   *   then records the `'cancelled'` failure and its `finally` decrements the counter, after
   *   which the drain loop moves on to the next queued row.
   *
   * A no-op (never throws) for any other phase (`'queued'`, `'local-failed'`) or an unknown
   * `localId` (looked up in the currently-attached workspace's `activeUploads`).
   */
  cancel(localId: string): void {
    const activeUploads = this.activeUploads;
    const target = activeUploads.find((row) => row.localId === localId);

    if (!target) {
      return;
    }

    if (target.phase === 'pending') {
      const remaining = this.#uploadQueue.filter(
        (entry) =>
          !(entry.activeUploads === activeUploads && entry.localId === localId)
      );
      // Only an entry actually taken off the queue carries a count to release here.
      const removed = remaining.length !== this.#uploadQueue.length;
      this.#uploadQueue = remaining;
      target.localFailure = { kind: 'cancelled' };
      target.phase = 'local-failed';
      if (removed) {
        this.#inFlightUploads -= 1;
        this.#syncBeforeUnloadGuard();
      }
      return;
    }

    if (target.phase === 'uploading') {
      this.#uploadAbortControllers.get(localId)?.abort();
    }
  }

  /**
   * The sign-out seam (research.md D-002: "The store resets when the shell context resets
   * on sign-out"): discards every workspace's slice and resets the top-level
   * `staged`/`activeUploads`/`history` fields to empty, synchronously — so a later
   * `attach()` (including for a previously-seen workspace id) starts genuinely fresh
   * rather than replaying a previous member's session state on a shared device. Also drops
   * the current-workspace pointer, the cross-workspace in-flight counter, and (idempotently)
   * removes the `beforeunload` guard — every `ActiveUpload` that counter tracked has just
   * been discarded, so there is nothing left to warn about losing.
   *
   * Wired (T007 follow-up): `resetShellContext()`
   * (`src/lib/shell/context/index.svelte.ts`) calls this via the `$lib/upload` barrel, the
   * same way that function already calls `src/lib/user-settings`'s
   * `resetPreferenceSync()` — so this method now also runs on every sign-out, not only
   * from this file's own tests.
   *
   * T040: ALSO cancels any pending poll timer ({@link stopPolling}) and clears
   * {@link historyError} + the {@link failureReason} cache/pending-lookup set — a stray poll
   * tick or a stale cached reason must never survive into whatever workspace is attached
   * next (privacy on a shared device, and — since this store is a module-scope singleton —
   * test isolation across this file's many cases, see {@link pollTimer}'s own doc comment).
   *
   * T053: ALSO resets {@link folderOptions} to `[]` — same privacy/isolation rationale as the
   * T040 members above.
   *
   * ALSO empties the serial upload queue — a `'pending'` row confirmed before sign-out is
   * never sent afterwards — and bumps {@link sessionGeneration}. A request already in flight
   * cannot be aborted; it settles harmlessly into its (now discarded) slice and its drain
   * loop then stops, so the NEXT session's queue starts fresh rather than waiting on the
   * previous member's request. The per-row abort-controller map is cleared too (nothing is
   * aborted — the in-flight request still settles into its discarded slice).
   */
  reset(): void {
    this.#slices.clear();
    this.staged = [];
    this.activeUploads = [];
    this.history = createEmptyHistory();
    this.historyError = false;
    this.folderOptions = [];
    this.#currentWorkspaceId = null;
    this.#inFlightUploads = 0;
    this.#uploadQueue = [];
    this.#uploadQueueDraining = false;
    this.#uploadAbortControllers.clear();
    this.#sessionGeneration += 1;
    this.#stopPolling();
    this.#failureReasonCache.clear();
    this.#failureReasonPending.clear();
    this.#listingRequestSequence.clear();
    this.#listingAppliedSequence.clear();
    this.#syncBeforeUnloadGuard();
  }

  /** Increments the cross-workspace in-flight counter and syncs the `beforeunload` guard —
   *  called synchronously the moment a row becomes `'pending'` ({@link confirm}/
   *  {@link retry}), before its request is even sent. */
  #beginUpload(): void {
    this.#inFlightUploads += 1;
    this.#syncBeforeUnloadGuard();
  }

  /** Appends one `'pending'` row to the serial upload queue and starts the drain loop when
   *  it is idle — synchronously, so the first row of an idle queue flips to `'uploading'`
   *  within the caller's own call. */
  #enqueueUpload(activeUploads: ActiveUpload[], localId: string): void {
    this.#uploadQueue.push({ activeUploads, localId });

    if (!this.#uploadQueueDraining) {
      void this.#drainUploadQueue();
    }
  }

  /** Sends the queued rows strictly one after another: each `#submitUpload` is awaited to
   *  settlement (it never rejects) before the next row is taken off the queue. Re-reads
   *  {@link uploadQueue} on every iteration, so rows enqueued meanwhile are honored. A loop
   *  outlived by a {@link reset} (sign-out) exits as soon as its in-flight request settles,
   *  leaving the flag and queue to the next session's own loop. */
  async #drainUploadQueue(): Promise<void> {
    const generation = this.#sessionGeneration;
    this.#uploadQueueDraining = true;

    try {
      let next = this.#uploadQueue.shift();
      while (next) {
        await this.#submitUpload(next.activeUploads, next.localId);

        if (generation !== this.#sessionGeneration) {
          // Outlived by a reset(): the flag now belongs to the NEW session's loop.
          return;
        }
        next = this.#uploadQueue.shift();
      }
    } finally {
      // Never leave the flag stuck true (an unexpected throw would otherwise wedge every
      // later enqueue) — but only for OUR session; an outlived loop must not clear the new
      // session's flag.
      if (generation === this.#sessionGeneration) {
        this.#uploadQueueDraining = false;
      }
    }
  }

  /** Session expiry mid-batch (`SessionExpiredError` -> kind `'session'`): the token is gone,
   *  so every row still waiting in the shared queue — in ANY workspace slice — is failed
   *  immediately as `'session'` instead of being sent tokenless (each would 401 again, and a
   *  later sign-in, possibly by another member, would otherwise let them go out under the new
   *  token). Releases one counter unit per dropped entry. {@link retry} works on these rows
   *  as on any `'local-failed'` row. */
  #failQueuedUploadsAsSessionExpired(): void {
    const dropped = this.#uploadQueue;
    this.#uploadQueue = [];

    for (const entry of dropped) {
      const row = entry.activeUploads.find((r) => r.localId === entry.localId);
      if (row) {
        row.localFailure = { kind: 'session' };
        row.phase = 'local-failed';
      }
      this.#inFlightUploads -= 1;
    }
    this.#syncBeforeUnloadGuard();
  }

  /**
   * Fires one `ingestDocument` request for the `ActiveUpload` matching `localId` inside
   * `activeUploads` — a reference to the OWNING workspace slice's own array, captured by
   * the caller ({@link confirm}/{@link retry}) up front and carried through the serial
   * queue ({@link drainUploadQueue} is the only caller), never read back off
   * `this.activeUploads` — so a response that arrives after the member has navigated to a
   * different workspace (module-scope persistence, FR-011, contracts/upload-flow.md §2)
   * still updates the right row, even though `this.activeUploads` itself has since been
   * reassigned to mirror whichever workspace is attached NOW. Re-looks up the row by
   * `localId` both before sending (to read the request's `file`/`workspaceId`/`folderId`/
   * `date`) and after settling (in case the array was mutated meanwhile), rather than
   * closing over the row object itself. Flips the row from `'pending'` to `'uploading'`
   * synchronously, just before the request is sent.
   *
   * T053 (US3; data-model.md §3 "docCreatedDate asymmetry"): the row's confirmed `date`
   * (`IsoDate`) is serialized to UTC-midnight epoch seconds (`isoDateToEpochSeconds`,
   * `../dates`) and sent as `ingestDocument`'s `docCreatedDate` — this applies identically to
   * a fresh `confirm()` submission and a {@link retry}, since both share this one method.
   *
   * On a 2xx response: sets `taskId` (+`graphId` when the union member has one, i.e. the
   * attachment path, PDF and Office — `null` for the text/markdown path) and
   * `phase: 'queued'`. On any rejection: sets `phase: 'local-failed'` and `localFailure`
   * (`{@link classifyLocalFailure}`), or `'cancelled'` when {@link cancel} aborted this row's
   * own request controller (regardless of the error type the abort surfaced as).
   * Either way, decrements the in-flight counter and re-syncs the `beforeunload` guard
   * exactly once (`finally`) — the counter only ever reflects rows that are STILL
   * `'pending'` or `'uploading'` right now, anywhere.
   *
   * T040: also (in that same `finally`) fires an immediate out-of-band listing refresh
   * (contracts/upload-flow.md §3 "each ingest_doc.php response immediately refreshes the
   * listing") — but ONLY when `before.workspaceId` is still the CURRENTLY-attached
   * workspace; a response settling for a workspace the member has since navigated away from
   * would otherwise fetch a listing nobody is looking at. That workspace's own listing is
   * instead refreshed the next time it is re-{@link attach}ed (contracts/upload-flow.md §2:
   * "the upload page shows the current truth whenever (re)visited").
   */
  async #submitUpload(
    activeUploads: ActiveUpload[],
    localId: string
  ): Promise<void> {
    const findRow = () => activeUploads.find((row) => row.localId === localId);
    const generation = this.#sessionGeneration;

    const before = findRow();
    if (!before || before.phase !== 'pending') {
      // Defensive: only a still-'pending' row is ever sent. An entry reaching here was
      // dequeued by the drain loop, and every dequeued entry holds exactly one counted unit
      // (cancel() and the session-expiry drop remove their entries from the queue AND release
      // the unit themselves, so such entries never get here) — so skip the send but release
      // that unit, or the beforeunload guard would stay registered forever.
      this.#inFlightUploads -= 1;
      this.#syncBeforeUnloadGuard();
      return;
    }

    before.phase = 'uploading';

    // entity-dates.md §6 / php-endpoints.yaml: `docCreatedDate` must be an INTEGER number of
    // epoch seconds and is now rejected with a 400 otherwise. A cleared `<input type="date">`
    // yields `''`, which `isoDateToEpochSeconds` turns into `NaN` — omit the field (and its
    // source) entirely in that case rather than putting `"NaN"` on the wire and failing the
    // whole ingest; an absent `docCreatedDate` is valid and simply makes ingestion time the
    // claim date.
    const docCreatedDate = isoDateToEpochSeconds(before.date);
    const hasDate = Number.isInteger(docCreatedDate);

    const controller = new AbortController();
    this.#uploadAbortControllers.set(localId, controller);

    try {
      const response = await ingestDocument({
        file: before.file,
        workspaceId: before.workspaceId,
        folderId: before.folderId,
        docCreatedDate: hasDate ? docCreatedDate : undefined,
        docCreatedDateSource: hasDate ? before.dateSource : undefined,
        signal: controller.signal
      });

      const row = findRow();
      if (row) {
        row.taskId = response.taskId;
        row.graphId = 'graphId' in response ? response.graphId : null;
        row.phase = 'queued';
      }
    } catch (err) {
      // 'cancelled' iff THIS row's own controller fired (cancel()), whatever error type the
      // aborted request surfaced as.
      const kind = controller.signal.aborted
        ? 'cancelled'
        : classifyLocalFailure(err);
      const row = findRow();
      if (row) {
        row.localFailure = { kind };
        row.phase = 'local-failed';
      }

      // The session is gone: nothing still waiting may be sent (see the helper). Skipped when
      // a reset() outlived this request — the queue then belongs to the NEW session.
      if (kind === 'session' && generation === this.#sessionGeneration) {
        this.#failQueuedUploadsAsSessionExpired();
      }
    } finally {
      this.#uploadAbortControllers.delete(localId);

      // A reset() (sign-out) while this request was in flight already zeroed the counter.
      if (generation === this.#sessionGeneration) {
        this.#inFlightUploads -= 1;
        this.#syncBeforeUnloadGuard();
      }

      if (before.workspaceId === this.#currentWorkspaceId) {
        void this.#refreshListing(before.workspaceId, { isInitial: false });
      }
    }
  }

  /**
   * Registers or removes the single shared `window` `beforeunload` listener so that exactly
   * one is registered whenever `#inFlightUploads > 0` and none is registered otherwise
   * (contracts/upload-flow.md §2 — the browser-native leave confirmation, no custom
   * dialog). Idempotent both ways: called after every `#inFlightUploads` change
   * ({@link beginUpload}, {@link submitUpload}, {@link reset}), it only ever adds when
   * currently unregistered and only ever removes when currently registered, so repeated
   * calls with the counter unchanged never double-register or double-remove.
   */
  #syncBeforeUnloadGuard(): void {
    if (this.#inFlightUploads > 0) {
      if (this.#beforeUnloadHandler === null) {
        this.#beforeUnloadHandler = (event: BeforeUnloadEvent) => {
          event.preventDefault();
          event.returnValue = '';
        };
        window.addEventListener('beforeunload', this.#beforeUnloadHandler);
      }
      return;
    }

    if (this.#beforeUnloadHandler !== null) {
      window.removeEventListener('beforeunload', this.#beforeUnloadHandler);
      this.#beforeUnloadHandler = null;
    }
  }

  // ---------------------------------------------------------------------------
  // T040 (US2) — polling, listing restoration, the history error/retry seam, and the
  // lazy failure-reason lookup (contracts/upload-flow.md §1/§3; research.md D-003/D-006).
  // ---------------------------------------------------------------------------

  /**
   * Grows the currently-attached workspace's history window one step, `50` → `1000` (the
   * backend's maximum — contracts/upload-flow.md §1 "showMore()"; research.md D-005: "one
   * step to the backend maximum", multi-step growth rejected as no user value), by
   * immediately re-fetching the listing (out-of-band, not waiting for the next poll tick)
   * with `size: 1000` passed straight through to {@link refreshListing} — so THIS fetch is
   * issued at the new `limit=1000` (never the pre-growth `50`) even though `history.size`
   * itself does not change yet. `history.size`/`.entries`/`.exhausted` are only written
   * TOGETHER, atomically, once this fetch actually SETTLES ({@link refreshListing}'s success
   * branch) — never optimistically ahead of the response landing, so a caller observing
   * `history.size` become `1000` can rely on `history.entries` already reflecting that same
   * fetch's result too. A failed fetch leaves `history` at its prior (still `50`) window
   * entirely untouched (the same "keep last good data" posture every other non-initial
   * refresh already has), so a retry is simply calling {@link showMore} again.
   *
   * One-way and idempotent: calling this again once already grown to `1000` simply re-fetches
   * at the same size — harmless, since {@link refreshListing}'s `exhausted` OR-rule (see its
   * own doc comment) has already forced `history.exhausted` true by then, hiding the "Show
   * more" control that would trigger a further call.
   *
   * T061 FOLLOW-UP (US4 review finding, CRITICAL) — RESTARTS the poll cadence
   * ({@link stopPolling} immediately followed by {@link scheduleNextPollIfNeeded}) before
   * firing the growth fetch: a poll tick that happened to already be scheduled (mid-countdown)
   * the moment this is called would otherwise still be free to fire at the STALE pre-growth
   * size sometime before the growth response lands, needlessly widening the window in which a
   * racing stale-size response can arrive; restarting the cadence here resets that countdown to
   * a full interval from THIS moment, giving the growth fetch the most possible headroom to
   * land first. This is a best-effort mitigation only, not the correctness guarantee — a poll
   * tick can still legitimately race the growth fetch and settle after it (e.g. one already
   * in flight the instant this method runs, which {@link stopPolling} cannot recall), so
   * {@link refreshListing}'s own success-branch guards ({@link listingAppliedSequence} +
   * the monotonic-window size check, see that method's doc comment) are what actually make
   * such a race harmless regardless of timing.
   *
   * A no-op (never throws) when called before any {@link attach}.
   */
  showMore(): void {
    const workspaceId = this.#currentWorkspaceId;

    if (workspaceId === null) {
      return;
    }

    this.#stopPolling();
    this.#scheduleNextPollIfNeeded(workspaceId);
    void this.#refreshListing(workspaceId, { isInitial: false, size: 1000 });
  }

  /**
   * Re-issues the CURRENTLY-attached workspace's initial listing fetch — the exact same
   * request {@link attach} itself fires (contracts/upload-flow.md §1 "history, showMore()";
   * research.md D-003 "manual retry action"). Clears {@link historyError} on success; sets
   * it again on a further failure (`isInitial: true`, mirroring {@link attach}'s own
   * classification — see {@link refreshListing}'s doc comment). A no-op (never throws) when
   * called before any {@link attach}.
   */
  retryHistory(): void {
    const workspaceId = this.#currentWorkspaceId;

    if (workspaceId === null) {
      return;
    }

    void this.#refreshListing(workspaceId, { isInitial: true });
  }

  /**
   * Lazily resolves and caches `taskId`'s failure reason (contracts/upload-flow.md §1
   * "failureReason(taskId)"; research.md D-006) — safe to call from a component's render
   * body every time it needs the value (e.g. once per re-render of a failed row), since:
   * - An already-cached result (including a cached `null` — "looked up, none available") is
   *   returned synchronously, with NO new request.
   * - An UNCACHED `taskId` with no lookup already in flight kicks one off
   *   ({@link getMappingResult}, `../api` — which itself never throws/rejects) and returns
   *   `null` for this and every call made before it settles; the result (string or `null`)
   *   is cached the moment it resolves.
   * - An UNCACHED `taskId` with a lookup ALREADY in flight (this method was called again
   *   before the first one settled) returns `null` without starting a second request
   *   ({@link failureReasonPending}).
   *
   * @returns The cached reason, or `null` while unresolved/unavailable — never throws.
   */
  failureReason(taskId: string): string | null {
    if (this.#failureReasonCache.has(taskId)) {
      return this.#failureReasonCache.get(taskId) ?? null;
    }

    if (!this.#failureReasonPending.has(taskId)) {
      this.#failureReasonPending.add(taskId);

      void getMappingResult(taskId).then((reason) => {
        this.#failureReasonCache.set(taskId, reason);
        this.#failureReasonPending.delete(taskId);
      });
    }

    return null;
  }

  /**
   * The join accessor the upload page/components use to compute a session `ActiveUpload`'s
   * live display state (data-model.md §2; `./presentation.ts`'s `activeUploadDisplayState`
   * takes this as its `joined` argument): looks up `taskId` in the CURRENTLY-attached
   * workspace's own {@link history}`.entries` (never a different/stale workspace's). Returns
   * `undefined` when no listed task with that id has appeared yet (e.g. `ingest_doc.php` has
   * responded but `mapping-tasks.php` hasn't listed it on this poll cycle yet) — callers pass
   * that straight through to `activeUploadDisplayState`, whose `joined` parameter already
   * treats absence as "not yet appeared" (renders `'waiting'`).
   */
  trackedTaskFor(taskId: string): TrackedTask | undefined {
    return this.history.entries.find((task) => task.taskId === taskId);
  }

  /**
   * Fetches `workspaceId`'s listing at `opts.size` when given (T061 — {@link showMore}'s
   * `1000` growth override) or else its slice's CURRENT `history.size` window
   * (contracts/upload-flow.md §3) and applies the result, or handles the failure — the one
   * function every listing fetch in this store (the {@link attach}/{@link retryHistory}
   * "initial" fetch, a scheduled poll tick, and every other out-of-band trigger:
   * {@link confirm}/{@link retry}'s workspace-switch-safe refresh via `#submitUpload`,
   * {@link showMore}) ultimately calls, tagged by `opts.isInitial` so the two only differ in
   * how a FAILURE is handled (contracts/upload-flow.md §3):
   *
   * - **Success** (either kind), WHEN IT PASSES BOTH apply-gate guards (see "OUT-OF-ORDER
   *   GUARDS" below — a settled success that fails either guard is silently dropped, see that
   *   section): replaces `slice.history.entries`/`.exhausted` in place (the SAME
   *   `HistoryWindow` object the slice has always held — see {@link attach}'s
   *   "reference-identity mechanics" note — so when `workspaceId` is still the
   *   currently-attached one, `this.history` reflects the update automatically, no separate
   *   assignment needed) and clears `historyError` (`slice`'s own flag, and — since a
   *   `boolean` has no shared reference to piggy-back on — the top-level mirror too, but
   *   ONLY when `workspaceId` is still current, exactly as {@link failureReason}-adjacent
   *   workspace-safety throughout this store requires). `.size` is ALSO (re)written here, to
   *   whatever `requestedSize` this fetch was actually issued at (`opts.size` when given —
   *   {@link showMore}'s `1000` override — else `slice.history.size` as before, unchanged),
   *   so `size`/`.entries`/`.exhausted` always land TOGETHER on one successful response,
   *   never with `.size` visibly ahead of the `.entries` it describes. `.exhausted` (T061;
   *   research.md D-005; data-model.md §1) is the OR of two conditions against that same
   *   `requestedSize`: `tasks.length < requestedSize` (a short fetch — nothing more to reveal
   *   at this size), OR `requestedSize === 1000` unconditionally (the backend maximum — even
   *   a full 1000-record page has nowhere further to grow to). Applies identically to the
   *   initial 50-window fetch and a post-{@link showMore} 1000-window one.
   * - **Failure**, `isInitial: true` (an {@link attach}/{@link retryHistory} fetch): sets
   *   `historyError` true (slice + top-level mirror, same current-workspace guard) —
   *   `history.entries` is left UNTOUCHED (contracts/upload-flow.md §3's "leaves history at
   *   its empty default" is simply what falls out when this is a workspace's very first
   *   fetch, since entries start empty; a revisit's own initial fetch failing this way keeps
   *   whatever was already displayed instead of wiping it, matching the poll-failure "no
   *   flash" spirit).
   * - **Failure**, `isInitial: false` (a poll tick, or an out-of-band refresh other than
   *   {@link retryHistory}): `historyError` is left UNCHANGED and `history.entries` untouched
   *   — "keep last good data and retry next tick", contracts/upload-flow.md §3.
   * - **`SessionExpiredError`**: the auth redirect has already fired (`../api`'s
   *   `scriptsFetch`) — returns immediately without touching `historyError`/`history` and
   *   WITHOUT rescheduling the next poll tick (there is nowhere left to poll for; the upload
   *   page is being left).
   *
   * Always ends (success or a non-session-expiry failure) by attempting to (re)schedule the
   * next poll tick ({@link scheduleNextPollIfNeeded}) — a no-op unless `workspaceId` is still
   * attached AND something visible is still non-terminal, so a quiet workspace naturally
   * stays quiet without any special-casing here.
   *
   * OUT-OF-ORDER GUARDS (CRITICAL regression fixes; see {@link listingRequestSequence} and
   * {@link listingAppliedSequence}'s own doc comments for the full rationale behind each): this
   * method can be invoked concurrently more than once for the SAME `workspaceId` (an initial
   * fetch racing a poll tick racing an out-of-band refresh racing {@link showMore}), with no
   * guarantee those requests settle in issue order. The moment a fetch is ISSUED, this
   * workspace's `#listingRequestSequence` counter is incremented and the resulting value
   * captured; the FAILURE branch (below) drops a settling failure outright once a strictly
   * newer request has since been ISSUED (whether or not that newer one has itself settled yet —
   * a `SessionExpiredError` short-circuits first and is never classified either way).
   *
   * The SUCCESS branch (T061 follow-up, US4 review finding, CRITICAL) deliberately does NOT
   * reuse that same "latest ISSUED" comparison — a plain "last-issued-wins" rule silently
   * dropped {@link showMore}'s own growth response whenever a poll tick merely happened to be
   * ISSUED afterward (still at the stale pre-growth size, since the window hadn't grown yet),
   * even though that poll tick's response hadn't landed (or ever would land) with anything more
   * valuable. Instead, a settling success is applied only when BOTH:
   * 1. its sequence number is strictly greater than {@link listingAppliedSequence}'s current
   *    value for this workspace (the highest sequence actually APPLIED so far, not merely
   *    issued) — protects against an out-of-order response with genuinely OLDER data
   *    overwriting one with newer data, once something has actually landed to compare against;
   * 2. its own `requestedSize` is not smaller than `slice.history.size` right now (the
   *    monotonic-window guard — the window only ever grows within a session) — protects
   *    against a LATER-issued but SMALLER-sized response (a stale, pre-growth poll tick that
   *    raced a `showMore()` growth fetch and lost) shrinking an already-grown window back down,
   *    a case guard 1 alone would not catch (that poll tick's sequence number IS genuinely
   *    newer than what's applied — it was simply issued at the wrong, smaller size).
   *
   * Either guard failing drops the response outright (no mutation, but this call still falls
   * through to attempt rescheduling the next poll tick below).
   */
  async #refreshListing(
    workspaceId: string,
    opts: { isInitial: boolean; size?: 50 | 1000 }
  ): Promise<void> {
    const slice = this.#slices.get(workspaceId);

    if (!slice) {
      return; // workspace was reset/never attached — nothing left to update
    }

    const requestedSize = opts.size ?? slice.history.size;

    const sequence = (this.#listingRequestSequence.get(workspaceId) ?? 0) + 1;
    this.#listingRequestSequence.set(workspaceId, sequence);

    const isStale = () =>
      this.#listingRequestSequence.get(workspaceId) !== sequence;

    try {
      const tasks = await listMappingTasks(workspaceId, requestedSize);

      // SUCCESS-BRANCH APPLY GATE (T061 follow-up, US4 review finding, CRITICAL regression
      // fix) — TWO independent guards, both must pass, see {@link listingAppliedSequence}'s own
      // doc comment for the full rationale:
      // 1. APPLIED-SEQUENCE guard: only a response whose sequence number is STRICTLY GREATER
      //    than the highest one already APPLIED for this workspace may apply — deliberately NOT
      //    `isStale()` (which compares against the latest ISSUED sequence instead): an
      //    earlier-issued response that is still the most-recently-APPLIED-worthy one must not
      //    be dropped merely because a later request has since been ISSUED but hasn't settled
      //    (yet, or ever) — that is exactly what silently swallowed `showMore()`'s own growth
      //    response before this fix.
      // 2. MONOTONIC-WINDOW guard: the history window only ever GROWS within a session
      //    (50 -> 1000, `showMore()`) — never shrinks. A response whose own `requestedSize` is
      //    SMALLER than the slice's CURRENT `history.size` is necessarily a pre-growth request
      //    that simply settled late — applying it would visibly regress an already-grown window
      //    back down, even though guard 1 alone would let it through (it may well have a
      //    strictly newer sequence number than what's applied — it was simply issued at the OLD,
      //    smaller size).
      const appliedSequence =
        this.#listingAppliedSequence.get(workspaceId) ?? 0;

      if (sequence > appliedSequence && requestedSize >= slice.history.size) {
        slice.history.size = requestedSize;
        slice.history.entries = tasks;
        slice.history.exhausted =
          tasks.length < requestedSize || requestedSize === 1000;
        slice.historyError = false;
        this.#listingAppliedSequence.set(workspaceId, sequence);

        if (workspaceId === this.#currentWorkspaceId) {
          this.historyError = false;
        }
      }
      // else: dropped by one of the two guards above — no mutation, but this call still falls
      // through to reschedule the next poll tick below (naturally at whatever `history.size`
      // is now, whether or not THIS response was the one that grew it).
    } catch (err) {
      if (err instanceof SessionExpiredError) {
        return; // page is being left — nothing left to poll for
      }

      if (isStale()) {
        return; // superseded by a later-issued request — drop this stale failure too
      }

      if (opts.isInitial) {
        slice.historyError = true;

        if (workspaceId === this.#currentWorkspaceId) {
          this.historyError = true;
        }
      }
      // Poll-tick (non-initial) failure: keep last good data + current historyError as-is.
    }

    this.#scheduleNextPollIfNeeded(workspaceId);
  }

  /**
   * Whether `workspaceId`'s slice currently has at least one VISIBLE non-terminal entry
   * (contracts/upload-flow.md §3) — backs {@link scheduleNextPollIfNeeded}. Reuses
   * `./presentation.ts`'s state derivation (`trackedTaskDisplayState`/
   * `activeUploadDisplayState`) rather than re-deriving "terminal" from raw
   * `TrackedTask.state`/`ActiveUpload.phase` values a second time — a value is non-terminal
   * when its derived `ProcessingState` is NOT in {@link TERMINAL_PROCESSING_STATES}
   * (`'processed'`/`'failed'`):
   *
   * - Any `slice.history.entries` row that isn't `processed`/`failed` (i.e. `pending`/
   *   `in_progress`), OR
   * - Any `slice.activeUploads` row whose derived state isn't `processed`/`failed` either —
   *   `'uploading'` always qualifies (`activeUploadDisplayState` special-cases it before
   *   ever consulting a joined task); a `'queued'` row whose `taskId` hasn't appeared in
   *   `slice.history.entries` YET also qualifies (`activeUploadDisplayState`'s `joined ??
   *   null` reads as `'waiting'`, non-terminal) — `'local-failed'` never qualifies (reads as
   *   `'failed'`, terminal).
   */
  #hasNonTerminalVisibleEntry(workspaceId: string): boolean {
    const slice = this.#slices.get(workspaceId);

    if (!slice) {
      return false;
    }

    const hasNonTerminalTask = slice.history.entries.some(
      (task) => !TERMINAL_PROCESSING_STATES.has(trackedTaskDisplayState(task))
    );

    if (hasNonTerminalTask) {
      return true;
    }

    const taskById = new Map(
      slice.history.entries.map((task) => [task.taskId, task])
    );

    return slice.activeUploads.some((upload) => {
      const joined =
        upload.taskId !== null ? (taskById.get(upload.taskId) ?? null) : null;

      return !TERMINAL_PROCESSING_STATES.has(
        activeUploadDisplayState(upload, joined)
      );
    });
  }

  /**
   * Schedules the NEXT `mapping-tasks.php` poll tick for `workspaceId`, `POLL_INTERVAL_MS`
   * from now — contracts/upload-flow.md §3's recurring-poll half (the immediate-refresh
   * triggers are handled by each call site invoking {@link refreshListing} directly). A
   * no-op in every case that must NOT schedule:
   * - `workspaceId` is no longer the currently-attached one (nothing is watching it).
   * - A tick is ALREADY scheduled ({@link pollTimer} non-`null`) — at most one timer ever
   *   exists at a time; the already-scheduled tick's own completion calls this again anyway.
   * - Nothing visible is non-terminal ({@link hasNonTerminalVisibleEntry}) — the quiet
   *   workspace stays quiet until {@link confirm}/{@link retry} creates a fresh `'pending'`
   *   row and calls this directly (research.md D-003 "restarts when a new upload begins").
   *
   * Otherwise sets {@link pollTimer} to a `setTimeout` that clears itself, re-fetches via
   * {@link refreshListing} (`isInitial: false` — this is always a poll tick, never the
   * initial fetch), and — through that call's own tail — re-invokes this method again,
   * naturally continuing the cadence for as long as something stays non-terminal and
   * stopping the moment nothing does, without a separate "am I still needed" check anywhere
   * else.
   */
  #scheduleNextPollIfNeeded(workspaceId: string): void {
    if (workspaceId !== this.#currentWorkspaceId) {
      return;
    }

    if (this.#pollTimer !== null) {
      return; // a tick is already scheduled; its own completion will re-invoke this method
    }

    if (!this.#hasNonTerminalVisibleEntry(workspaceId)) {
      return;
    }

    this.#pollTimer = setTimeout(() => {
      this.#pollTimer = null;
      void this.#refreshListing(workspaceId, { isInitial: false });
    }, POLL_INTERVAL_MS);
  }

  /** Cancels the pending poll timer, if any ({@link pollTimer}) — called by {@link detach}
   *  and {@link reset}, and internally by {@link attach} before starting a fresh cycle for
   *  the newly-attached workspace. Idempotent: safe to call with nothing scheduled. */
  #stopPolling(): void {
    if (this.#pollTimer !== null) {
      clearTimeout(this.#pollTimer);
      this.#pollTimer = null;
    }
  }

  // ---------------------------------------------------------------------------
  // T053 (US3) — the eligible-folder picker projection (contracts/upload-flow.md §1
  // "Folder picker"; research.md D-007).
  // ---------------------------------------------------------------------------

  /**
   * Fetches `workspaceId`'s folder tree (`getFolders`, `$lib/library` — feature 009's
   * reused client) and projects it to {@link folderOptions} via `toEligibleFolderOptions`
   * (`../folders`), using the CURRENT workspace role from `shell.current?.role` (`$lib/shell`)
   * — `''` when `shell.current` is `null` (defensive only: the upload page is only ever
   * reachable with an active workspace, so this should not occur in practice; an empty role
   * simply never satisfies the owner/admin widening, which is the safe default).
   *
   * RESILIENCE (FR-002/Edge Cases, research.md D-007): this fetch is entirely independent of
   * {@link attach}'s listing/polling path — {@link attach} never awaits it, so it can neither
   * delay nor block that path — and it NEVER throws or rejects back to its caller: ANY error
   * (a network failure, `getFolders`' own `MalformedIdError`, or a truthful authorization
   * `403` — `../folders.ts`'s doc comment on 009's `SESSION_EXPIRY_STATUSES` reuse) degrades
   * {@link folderOptions} to `[]`, so the picker simply falls back to offering only the
   * default "no folder" option rather than surfacing an error.
   *
   * WORKSPACE-SWITCH GUARD: applies its result (success or the error fallback) only when
   * `workspaceId` is STILL the currently-attached workspace when the fetch settles — a
   * response for a workspace the member has since switched away from must never overwrite
   * the newly-attached workspace's own {@link folderOptions} (mirrors the workspace-safety
   * guard `#submitUpload`/`#refreshListing` already apply elsewhere in this store).
   */
  async #refreshFolders(workspaceId: string): Promise<void> {
    try {
      const tuples = await getFolders(workspaceId);

      if (workspaceId !== this.#currentWorkspaceId) {
        return; // superseded by a later workspace switch — drop this stale result
      }

      this.folderOptions = toEligibleFolderOptions(
        tuples,
        shell.current?.role ?? ''
      );
    } catch {
      if (workspaceId === this.#currentWorkspaceId) {
        this.folderOptions = [];
      }
    }
  }
}

/**
 * The upload store's read/write surface (contracts/upload-flow.md §1) — a runes singleton,
 * one instance for the running app, mirroring `$lib/shell`'s `shell` / `$lib/config`'s
 * `config`.
 */
export const upload = new UploadContext();
