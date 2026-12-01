/**
 * Eligible-folder picker projection for the upload folder `<select>` (US3; research.md D-007;
 * contracts/backend-usage.md §4; data-model.md "Eligible folder option").
 *
 * 010 owns NO folder entity and NO eligibility logic of its own: it reuses feature 009's
 * shipped `[ParsedFolder, PermissionLevel[]]` tuples (`getFolders`, `$lib/library`) and its two
 * pure predicates (`deriveFolderCapabilities`, `canAddToFolder`) unmodified. This leaf only
 * filters the tuples to the eligible subset and flattens each to `{ id, name }`.
 *
 * Import note (deliberate): `deriveFolderCapabilities`/`canAddToFolder` are imported directly
 * from the pure leaf `$lib/library/permissions` rather than the `$lib/library` barrel. The
 * barrel's `getFolders` re-export pulls in `authFetch`/`$app/navigation`, which this leaf (and
 * its hermetic node test, `./folders.test.ts`) must stay free of — going straight to the leaf
 * keeps this projection importable with zero `$app` dependency. `ParsedFolder`/`PermissionLevel`
 * are imported as types only (erased at runtime), so they carry no such risk via the barrel.
 */

import {
  canAddToFolder,
  deriveFolderCapabilities
} from '$lib/library/permissions';
import type { ParsedFolder, PermissionLevel } from '$lib/library';

import type { FolderOption } from './types';

/**
 * Projects 009's folder tuples to the flat, eligible-only picker options (research.md D-007).
 *
 * A tuple is eligible when `canAddToFolder(deriveFolderCapabilities(levels), role)` is true —
 * the folder's implication-closed permissions include `canAdd` (so `canRemove` alone is also
 * eligible, since `canRemove ⇒ canAdd`), or `role` is a workspace manager (owner/admin), which
 * widens every folder regardless of its own levels. Ineligible tuples are dropped; the
 * remaining options are flattened to `{ id, name }` (dropping `workspaceId`/`parentId`) and
 * sorted alphabetically by `name` (locale-aware `localeCompare`). Empty/no-eligible input
 * returns `[]`.
 */
export function toEligibleFolderOptions(
  tuples: [ParsedFolder, PermissionLevel[]][],
  role: string
): FolderOption[] {
  return tuples
    .filter(([, levels]) =>
      canAddToFolder(deriveFolderCapabilities(levels), role)
    )
    .map(([folder]) => ({ id: folder.id, name: folder.name }))
    .sort((a, b) => a.name.localeCompare(b.name));
}
