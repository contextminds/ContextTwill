import type { LibraryDocument } from './types';

export type DocumentSortKey = 'name' | 'created';
export type DocumentSortDirection = 'ascending' | 'descending';

/** Returns a deterministically ordered copy of the supplied documents. */
export function sortDocuments(
  documents: readonly LibraryDocument[],
  key: DocumentSortKey,
  direction: DocumentSortDirection,
  locale: string
): LibraryDocument[] {
  const collator = new Intl.Collator(locale);
  const primaryDirection = direction === 'ascending' ? 1 : -1;

  return [...documents].sort((left, right) => {
    if (key === 'name') {
      const nameResult = collator.compare(left.name, right.name);
      return nameResult === 0
        ? compareDocumentIds(left, right)
        : nameResult * primaryDirection;
    }

    const leftCreated = usableCreated(left.created);
    const rightCreated = usableCreated(right.created);

    if (leftCreated === null || rightCreated === null) {
      if (leftCreated === null && rightCreated !== null) return 1;
      if (leftCreated !== null && rightCreated === null) return -1;
      return compareNamesThenIds(left, right, collator);
    }

    if (leftCreated !== rightCreated) {
      return (leftCreated < rightCreated ? -1 : 1) * primaryDirection;
    }

    return compareNamesThenIds(left, right, collator);
  });
}

function usableCreated(value: number | null): number | null {
  return typeof value === 'number' && Number.isFinite(value) ? value : null;
}

function compareNamesThenIds(
  left: LibraryDocument,
  right: LibraryDocument,
  collator: Intl.Collator
): number {
  return (
    collator.compare(left.name, right.name) || compareDocumentIds(left, right)
  );
}

function compareDocumentIds(
  left: LibraryDocument,
  right: LibraryDocument
): number {
  if (left.id === right.id) return 0;
  return left.id < right.id ? -1 : 1;
}
