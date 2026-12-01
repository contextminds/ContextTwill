/**
 * Display-state derivation for the document upload & ingestion feature
 * (010-document-upload-ingestion) — normative behavior in
 * `specs/010-document-upload-ingestion/data-model.md` §2 ("Display-state mapping (spec ⇄
 * wire)") and `specs/010-document-upload-ingestion/contracts/upload-flow.md` §5 ("Test
 * obligations" — presentation.ts: state mapping table).
 *
 * LEAF MODULE — imports ONLY `./types` (type-only), mirroring `./validate.ts`/`./parse.ts`:
 * no `$lib`/`$app` imports, so this file stays importable from the standalone
 * `tests/live/vitest.config.ts` and from every other `src/lib/upload/*` leaf.
 *
 * SCOPE (US1+US2): `activeUploadDisplayState` covers the full "From an `ActiveUpload`
 * (session)" column of data-model.md §2 (`uploading`, `queued` joined to an absent/
 * `pending`/`in_progress`/`completed`/`failed` task, and `local-failed`);
 * `trackedTaskDisplayState` covers the standalone "From a `TrackedTask` (listing)" column.
 * The processing-duration derivation (FR-015, history-row auxiliary) remains a US4 leaf —
 * add it here as an additional named export, never replacing these two.
 */

import type { ActiveUpload, ProcessingState, TrackedTask } from './types';

/**
 * Derives the member-visible `ProcessingState` for a standalone `TrackedTask` (a listing
 * row), per data-model.md §2's "From a `TrackedTask` (listing)" column: `pending` →
 * `'waiting'`, `in_progress` → `'processing'`, `completed` → `'processed'`, `failed` →
 * `'failed'`.
 */
export function trackedTaskDisplayState(task: TrackedTask): ProcessingState {
  switch (task.state) {
    case 'in_progress':
      return 'processing';
    case 'completed':
      return 'processed';
    case 'failed':
      return 'failed';
    case 'pending':
    default:
      return 'waiting';
  }
}

/**
 * Derives the member-visible `ProcessingState` for one session `ActiveUpload`, per
 * data-model.md §2's "From an `ActiveUpload` (session)" column.
 *
 * `phase = 'uploading'` always wins, even if a `joined` task is somehow already present
 * (the local transfer is still in flight from the member's point of view).
 * `phase = 'pending'` (confirmed, not yet sent — waiting its turn in the serial upload queue)
 * reads as `'waiting'`.
 * `phase = 'local-failed'` always reads as `'failed'`, regardless of `joined`. Otherwise
 * (`phase = 'queued'`), a `joined` task absent, `null`, or `state = 'pending'` reads as
 * `'waiting'`; a present, non-pending `joined` task delegates to `trackedTaskDisplayState`
 * (`in_progress` → `'processing'`, `completed` → `'processed'`, `failed` → `'failed'`).
 */
export function activeUploadDisplayState(
  upload: ActiveUpload,
  joined?: TrackedTask | null
): ProcessingState {
  if (upload.phase === 'uploading') {
    return 'uploading';
  }

  if (upload.phase === 'pending') {
    return 'waiting';
  }

  if (upload.phase === 'local-failed') {
    return 'failed';
  }

  // upload.phase === 'queued'
  if (joined == null || joined.state === 'pending') {
    return 'waiting';
  }

  return trackedTaskDisplayState(joined);
}

/**
 * Derives the history-row processing duration for a `TrackedTask`, per
 * data-model.md §2 "History-row auxiliary derivation" (FR-015): a duration is
 * produced ONLY for a finished entry — `state === 'completed'` AND both `startedAt`
 * and `finishedAt` present, with `finishedAt` not preceding `startedAt` — as
 * `minutes = Math.round((finishedAt − startedAt) / 60000)`. Every other case
 * (pending/in_progress, failed even with both timestamps, completed missing a
 * timestamp, or completed with `finishedAt` before `startedAt` — corrupt backend
 * data, Constitution II: never fabricate a negative duration) returns `null`; the
 * row renders its state chip instead (via `trackedTaskDisplayState`), a mapping
 * this leaf does not perform. The caller (history-row component) is responsible
 * for the `< 1 min` label when `minutes < 1`.
 */
export function historyRowDuration(
  task: TrackedTask
): { minutes: number } | null {
  if (
    task.state !== 'completed' ||
    task.startedAt == null ||
    task.finishedAt == null ||
    task.finishedAt.getTime() < task.startedAt.getTime()
  ) {
    return null;
  }

  const minutes = Math.round(
    (task.finishedAt.getTime() - task.startedAt.getTime()) / 60000
  );

  return { minutes };
}
