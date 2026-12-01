import type { LibraryOpenFolderSelection } from './context.svelte';
import type { LibraryFolder } from './types';

export const CREATE_FOLDER_MAX_NAME_LENGTH = 50;
export const WORKSPACE_ROOT_PARENT_VALUE = '';

export function canStartCreateFolder(canManageFoldersHere: boolean): boolean {
  return canManageFoldersHere;
}

export function defaultCreateFolderParent(
  selection: LibraryOpenFolderSelection,
  visibleFolders: LibraryFolder[]
): string {
  if (
    selection.kind === 'folder' &&
    visibleFolders.some((folder) => folder.id === selection.id)
  ) {
    return selection.id;
  }

  return WORKSPACE_ROOT_PARENT_VALUE;
}

export function resolveCreateFolderParent(
  parentValue: string,
  visibleFolders: LibraryFolder[]
): string | null {
  return visibleFolders.some((folder) => folder.id === parentValue)
    ? parentValue
    : null;
}

export function isValidCreateFolderName(name: string): boolean {
  const trimmedName = name.trim();
  return (
    trimmedName.length > 0 &&
    trimmedName.length <= CREATE_FOLDER_MAX_NAME_LENGTH
  );
}
