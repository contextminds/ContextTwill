/**
 * Cross-reference integrity validation — Layer 2 of the runtime configuration validator
 * (`specs/004-domain-ui-configuration/contracts/validation-rules.md`, rules X1-X8). Checks
 * that every id is unique within its declared scope, that every reference between sections
 * of the document resolves to an actual declaration (with the 2026-07-13 inherent-id
 * exemptions — X2), and that no declaration uses a reserved id (X8, also 2026-07-13). Layer
 * 1 structural shape is `parse.ts`'s job and is assumed to already hold here — `validate()`
 * never re-verifies shape, and may read any field `data-model.md` §1 marks required without
 * an existence guard.
 *
 * LEAF MODULE — zero `$lib`/`$app` imports (research.md D-001, AGENTS.md "Leaf-module
 * rule"): relative imports only, so this stays importable from the standalone
 * `tests/live/vitest.config.ts` pipeline alongside `parse.ts`/`resolve.ts`.
 */

import type { ConfigFinding, LocalizedText, RawCustomization } from './types';
import { INHERENT_PROPERTY_IDS } from './types';

/**
 * Cross-reference integrity check (`contracts/validation-rules.md` Layer 2, rules X1-X8)
 * over an already structurally-valid document. Every rule is checked independently and ALL
 * findings across the whole document are collected in one pass — never first-failure-only
 * (validation-rules.md "Failure semantics") — so an operator can fix a broken configuration
 * in a single round-trip. Each finding's `path` names the offending location or id.
 *
 * @param document A `RawCustomization` that has already passed `parse()` (Layer 1
 *   structure); cross-reference-only violations leave a document structurally valid, so this
 *   function does not re-verify shape.
 * @returns Every finding across rules X1-X8, in the order the rules are listed in the
 *   contract; empty when the document's cross-references are all internally consistent.
 */
export function validate(document: RawCustomization): ConfigFinding[] {
  const findings: ConfigFinding[] = [];

  checkAllDuplicateIds(document, findings);
  checkUnresolvedReferences(document, findings);
  checkReservedIds(document, findings);
  checkMissingDefaultLanguage(document, findings);
  checkLanguageDefaults(document, findings);
  checkRoleCardinality(document, findings);
  checkKindRestriction(document, findings);
  checkGrouping(document, findings);

  return findings;
}

// ---------------------------------------------------------------------------------------
// X1 — duplicate-id: unique ids within every declared scope.
// ---------------------------------------------------------------------------------------

/**
 * Every `duplicate-id` uniqueness scope the contract lists: item types, node properties,
 * values within one property, views, aiTasks, grouping options within one view, and nodeNote
 * uris (2026-07-07 clarification — a duplicate fails the same way an unresolved reference
 * does, naming the duplicate).
 */
function checkAllDuplicateIds(
  document: RawCustomization,
  findings: ConfigFinding[]
): void {
  checkDuplicateIds(
    document.model.itemTypes,
    (itemType) => itemType.id,
    (i) => `model.itemTypes[${i}].id`,
    'item type',
    findings
  );

  checkDuplicateIds(
    document.model.nodeProperties,
    (property) => property.id,
    (i) => `model.nodeProperties[${i}].id`,
    'node property',
    findings
  );

  document.model.nodeProperties.forEach((property, propertyIdx) => {
    checkDuplicateIds(
      property.values ?? [],
      (value) => value.id,
      (i) => `model.nodeProperties[${propertyIdx}].values[${i}].id`,
      'value',
      findings
    );
  });

  checkDuplicateIds(
    document.views,
    (view) => view.id,
    (i) => `views[${i}].id`,
    'view',
    findings
  );

  checkDuplicateIds(
    document.aiTasks,
    (task) => task.id,
    (i) => `aiTasks[${i}].id`,
    'aiTask',
    findings
  );

  document.views.forEach((view, viewIdx) => {
    if (!view.columnGrouping) return;

    checkDuplicateIds(
      view.columnGrouping.options,
      (option) => option.id,
      (i) => `views[${viewIdx}].columnGrouping.options[${i}].id`,
      'grouping option',
      findings
    );
  });

  checkDuplicateIds(
    document.model.nodeNotes ?? [],
    (note) => note.uri,
    (i) => `model.nodeNotes[${i}].uri`,
    'nodeNote',
    findings
  );
}

/**
 * Reports every occurrence of an id beyond its first appearance within one uniqueness scope.
 * The offending occurrence's own position names it in `path`; the message also cites where
 * the id was first declared.
 */
function checkDuplicateIds<T>(
  items: readonly T[],
  idOf: (item: T) => string,
  pathAt: (index: number) => string,
  scopeLabel: string,
  findings: ConfigFinding[]
): void {
  const firstIndexById = new Map<string, number>();

  items.forEach((item, index) => {
    const id = idOf(item);
    const firstIndex = firstIndexById.get(id);

    if (firstIndex === undefined) {
      firstIndexById.set(id, index);
      return;
    }

    findings.push({
      rule: 'duplicate-id',
      path: pathAt(index),
      message: `Duplicate ${scopeLabel} id "${id}" — first declared at ${pathAt(firstIndex)}.`
    });
  });
}

// ---------------------------------------------------------------------------------------
// X2 — unresolved-reference: every reference site must resolve to a declaration.
//
// Inherent-id exemptions (2026-07-13, FR-005b): `createdAt`/`lastModified`
// ({@link INHERENT_PROPERTY_IDS}) resolve by definition — never a finding — in EXACTLY
// three positions: `views[].orderBy.propertyId`, `views[].cardLayout.datePropertyId`, and
// `presentation.itemDetail[*].propertyOrder[*]` (`checkPropertyRefAllowingInherent` below).
// Everywhere else a property id is checked (filters, chip, table columns, grouping
// propertyId, itemDetail primaryStatusPropertyId, itemTypes[].properties) they stay
// ordinary references via the ordinary `checkPropertyRef`, unchanged. The `itemDetail` key
// `"default"` is the reserved catch-all entry, not an item-type reference — its own key is
// never checked, though its `propertyOrder`/`primaryStatusPropertyId` still are (like any
// other entry's). `itemDetail[*].defaultRelatedItemTypes[*]` (2026-08 addition, spec
// FR-021/FR-024) is an ITEM TYPE reference — checked via `checkItemTypeRef` against declared
// item types, same as any other item-type reference — but semantically distinct from every
// other itemDetail check above: its entries name NEIGHBOUR item types, not this entry's own
// item type or properties, so they carry no assignment relationship to check and are never
// inherent-exempt either.
// ---------------------------------------------------------------------------------------

/** Every reference site the contract lists — see `contracts/validation-rules.md` X2. */
function checkUnresolvedReferences(
  document: RawCustomization,
  findings: ConfigFinding[]
): void {
  const itemTypeIds = new Set(
    document.model.itemTypes.map((itemType) => itemType.id)
  );
  const propertyIds = new Set(
    document.model.nodeProperties.map((property) => property.id)
  );

  const checkItemTypeRef = (value: string, path: string) =>
    checkReference(value, itemTypeIds, 'item type', path, findings);
  const checkPropertyRef = (value: string, path: string) =>
    checkReference(value, propertyIds, 'node property', path, findings);
  /** X2 inherent-id exemption — the three sites named above only. */
  const checkPropertyRefAllowingInherent = (value: string, path: string) => {
    if ((INHERENT_PROPERTY_IDS as readonly string[]).includes(value)) return;
    checkPropertyRef(value, path);
  };

  document.model.itemTypes.forEach((itemType, itemTypeIdx) => {
    itemType.properties.forEach((propertyId, propertyIdx) => {
      checkPropertyRef(
        propertyId,
        `model.itemTypes[${itemTypeIdx}].properties[${propertyIdx}]`
      );
    });
  });

  document.views.forEach((view, viewIdx) => {
    view.itemTypes.forEach((itemTypeId, itemTypeIdx) => {
      checkItemTypeRef(
        itemTypeId,
        `views[${viewIdx}].itemTypes[${itemTypeIdx}]`
      );
    });

    checkPropertyRefAllowingInherent(
      view.orderBy.propertyId,
      `views[${viewIdx}].orderBy.propertyId`
    );

    (view.filters ?? []).forEach((filter, filterIdx) => {
      checkPropertyRef(
        filter.propertyId,
        `views[${viewIdx}].filters[${filterIdx}].propertyId`
      );
    });

    if (view.columnGrouping) {
      view.columnGrouping.options.forEach((option, optionIdx) => {
        if (option.propertyId !== undefined) {
          checkPropertyRef(
            option.propertyId,
            `views[${viewIdx}].columnGrouping.options[${optionIdx}].propertyId`
          );
        }
        if (option.relatedItemTypeId !== undefined) {
          checkItemTypeRef(
            option.relatedItemTypeId,
            `views[${viewIdx}].columnGrouping.options[${optionIdx}].relatedItemTypeId`
          );
        }
      });
    }

    if (view.cardLayout) {
      checkPropertyRef(
        view.cardLayout.chipPropertyId,
        `views[${viewIdx}].cardLayout.chipPropertyId`
      );
      checkPropertyRefAllowingInherent(
        view.cardLayout.datePropertyId,
        `views[${viewIdx}].cardLayout.datePropertyId`
      );
    }

    (view.columns ?? []).forEach((columnPropertyId, columnIdx) => {
      checkPropertyRef(
        columnPropertyId,
        `views[${viewIdx}].columns[${columnIdx}]`
      );
    });
  });

  const itemDetail = document.presentation.itemDetail ?? {};
  Object.entries(itemDetail).forEach(([itemTypeId, detail]) => {
    // The reserved key "default" is the itemDetail catch-all entry, not an item-type
    // reference (2026-07-13, FR-005b) — never checked here, unlike every other key.
    if (itemTypeId !== 'default') {
      checkItemTypeRef(itemTypeId, `presentation.itemDetail.${itemTypeId}`);
    }

    detail.propertyOrder.forEach((propertyId, propertyIdx) => {
      checkPropertyRefAllowingInherent(
        propertyId,
        `presentation.itemDetail.${itemTypeId}.propertyOrder[${propertyIdx}]`
      );
    });

    if (detail.primaryStatusPropertyId !== undefined) {
      checkPropertyRef(
        detail.primaryStatusPropertyId,
        `presentation.itemDetail.${itemTypeId}.primaryStatusPropertyId`
      );
    }

    (detail.defaultRelatedItemTypes ?? []).forEach(
      (relatedTypeId, relatedIdx) => {
        // An ITEM TYPE reference, checked against declared item types — never a property
        // reference, and never inherent-exempt (spec FR-021/FR-024).
        checkItemTypeRef(
          relatedTypeId,
          `presentation.itemDetail.${itemTypeId}.defaultRelatedItemTypes[${relatedIdx}]`
        );
      }
    );
  });

  (document.model.relationshipTypes ?? []).forEach(
    (relationshipType, relationshipTypeIdx) => {
      checkItemTypeRef(
        relationshipType.sourceType,
        `model.relationshipTypes[${relationshipTypeIdx}].sourceType`
      );
      checkItemTypeRef(
        relationshipType.targetType,
        `model.relationshipTypes[${relationshipTypeIdx}].targetType`
      );
    }
  );
}

/** Reports `value` as unresolved when it is not a member of `declaredIds`. */
function checkReference(
  value: string,
  declaredIds: ReadonlySet<string>,
  targetLabel: string,
  path: string,
  findings: ConfigFinding[]
): void {
  if (declaredIds.has(value)) return;

  findings.push({
    rule: 'unresolved-reference',
    path,
    message: `"${value}" at ${path} does not resolve to a declared ${targetLabel}.`
  });
}

// ---------------------------------------------------------------------------------------
// X8 — reserved-id: no nodeProperty may declare an inherent id; no itemType may be "default"
// (2026-07-13 schema addition, FR-005b/FR-011; bm-docs handover 2026-07-13 schema clauses
// (f)/(g)). Placed right after X2 (both concern the inherent-id/reserved-key vocabulary
// introduced together) even though the contract lists it last.
// ---------------------------------------------------------------------------------------

/**
 * `model.nodeProperties[].id` MUST NOT be an inherent id (`createdAt`/`lastModified` —
 * {@link INHERENT_PROPERTY_IDS}); `model.itemTypes[].id` MUST NOT be `"default"` (reserved
 * for the `presentation.itemDetail` catch-all entry).
 */
function checkReservedIds(
  document: RawCustomization,
  findings: ConfigFinding[]
): void {
  document.model.nodeProperties.forEach((property, index) => {
    if (!(INHERENT_PROPERTY_IDS as readonly string[]).includes(property.id)) {
      return;
    }

    findings.push({
      rule: 'reserved-id',
      path: `model.nodeProperties[${index}].id`,
      message: `"${property.id}" at model.nodeProperties[${index}].id is a reserved inherent property id and must not be declared as a nodeProperty.`
    });
  });

  document.model.itemTypes.forEach((itemType, index) => {
    if (itemType.id !== 'default') return;

    findings.push({
      rule: 'reserved-id',
      path: `model.itemTypes[${index}].id`,
      message: `"default" at model.itemTypes[${index}].id is reserved for the presentation.itemDetail catch-all entry and must not be declared as an itemType id.`
    });
  });
}

// ---------------------------------------------------------------------------------------
// X3 — missing-default-language: every LocalizedText object needs the default-locale entry.
// ---------------------------------------------------------------------------------------

/** Every `LocalizedText` site in the document (FR-016a) — see `contracts/validation-rules.md` X3. */
function checkMissingDefaultLanguage(
  document: RawCustomization,
  findings: ConfigFinding[]
): void {
  const defaultLocale = document.interfaceLanguage.default;
  const check = (text: LocalizedText | undefined, path: string) =>
    checkDefaultLanguageEntry(text, defaultLocale, path, findings);

  document.model.itemTypes.forEach((itemType, itemTypeIdx) => {
    check(
      itemType.displayName.singular,
      `model.itemTypes[${itemTypeIdx}].displayName.singular`
    );
    check(
      itemType.displayName.plural,
      `model.itemTypes[${itemTypeIdx}].displayName.plural`
    );
  });

  document.model.nodeProperties.forEach((property, propertyIdx) => {
    check(property.label, `model.nodeProperties[${propertyIdx}].label`);

    (property.values ?? []).forEach((value, valueIdx) => {
      check(
        value.label,
        `model.nodeProperties[${propertyIdx}].values[${valueIdx}].label`
      );
    });
  });

  (document.model.nodeNotes ?? []).forEach((note, noteIdx) => {
    check(note.label, `model.nodeNotes[${noteIdx}].label`);
  });

  (document.model.relationshipTypes ?? []).forEach(
    (relationshipType, relationshipTypeIdx) => {
      check(
        relationshipType.label,
        `model.relationshipTypes[${relationshipTypeIdx}].label`
      );
    }
  );

  document.views.forEach((view, viewIdx) => {
    check(view.name, `views[${viewIdx}].name`);
    check(view.description, `views[${viewIdx}].description`);

    (view.filters ?? []).forEach((filter, filterIdx) => {
      check(filter.label, `views[${viewIdx}].filters[${filterIdx}].label`);
    });

    if (view.columnGrouping) {
      view.columnGrouping.options.forEach((option, optionIdx) => {
        check(
          option.label,
          `views[${viewIdx}].columnGrouping.options[${optionIdx}].label`
        );
      });
    }
  });

  document.aiTasks.forEach((task, taskIdx) => {
    check(task.label, `aiTasks[${taskIdx}].label`);
    check(task.prompt, `aiTasks[${taskIdx}].prompt`);
  });
}

/**
 * A plain string IS the default-language entry by definition and always passes; an absent
 * (`undefined`) optional field has nothing to check. Only an object form missing the
 * `interfaceLanguage.default` key is a finding.
 */
function checkDefaultLanguageEntry(
  text: LocalizedText | undefined,
  defaultLocale: string,
  path: string,
  findings: ConfigFinding[]
): void {
  if (text === undefined || typeof text === 'string') return;
  if (defaultLocale in text) return;

  findings.push({
    rule: 'missing-default-language',
    path,
    message: `Localized text at ${path} has no "${defaultLocale}" (interfaceLanguage.default) entry.`
  });
}

// ---------------------------------------------------------------------------------------
// X4 — language-defaults: each language set's default must be one of its own available.
// ---------------------------------------------------------------------------------------

function checkLanguageDefaults(
  document: RawCustomization,
  findings: ConfigFinding[]
): void {
  if (
    !document.interfaceLanguage.available.includes(
      document.interfaceLanguage.default
    )
  ) {
    findings.push({
      rule: 'language-defaults',
      path: 'interfaceLanguage.default',
      message: `interfaceLanguage.default "${document.interfaceLanguage.default}" is not a member of interfaceLanguage.available [${document.interfaceLanguage.available.join(', ')}].`
    });
  }

  if (!document.kbLanguage.available.includes(document.kbLanguage.default)) {
    findings.push({
      rule: 'language-defaults',
      path: 'kbLanguage.default',
      message: `kbLanguage.default "${document.kbLanguage.default}" is not a member of kbLanguage.available [${document.kbLanguage.available.join(', ')}].`
    });
  }
}

// ---------------------------------------------------------------------------------------
// X5 — role-cardinality: lifecycle/summary are unique per domain; lifecycle must be enum.
// ---------------------------------------------------------------------------------------

/** `importance`/`dateTime` are deliberately excluded — they may repeat (data-model §1). */
const SINGULAR_ROLES = ['lifecycle', 'summary'] as const;

function checkRoleCardinality(
  document: RawCustomization,
  findings: ConfigFinding[]
): void {
  for (const role of SINGULAR_ROLES) {
    const declarations = document.model.nodeProperties
      .map((property, index) => ({ property, index }))
      .filter(({ property }) => property.role === role);

    declarations.slice(1).forEach(({ property, index }) => {
      findings.push({
        rule: 'role-cardinality',
        path: `model.nodeProperties[${index}].role`,
        message: `Role "${role}" is declared on more than one property (also "${property.id}"); at most one property may declare role "${role}".`
      });
    });
  }

  document.model.nodeProperties.forEach((property, index) => {
    if (property.role !== 'lifecycle' || property.datatype === 'enum') return;

    findings.push({
      rule: 'role-cardinality',
      path: `model.nodeProperties[${index}].datatype`,
      message: `Property "${property.id}" declares role "lifecycle" but datatype "${property.datatype}"; a lifecycle property must have datatype "enum".`
    });
  });
}

// ---------------------------------------------------------------------------------------
// X6 — kind-restriction: a kind-scoped property may only be assigned within its kinds.
// ---------------------------------------------------------------------------------------

function checkKindRestriction(
  document: RawCustomization,
  findings: ConfigFinding[]
): void {
  const propertiesById = new Map(
    document.model.nodeProperties.map((property) => [property.id, property])
  );

  document.model.itemTypes.forEach((itemType, itemTypeIdx) => {
    itemType.properties.forEach((propertyId, propertyIdx) => {
      const property = propertiesById.get(propertyId);
      if (property === undefined || property.appliesToKinds === undefined) {
        return;
      }
      if (property.appliesToKinds.includes(itemType.kind)) return;

      findings.push({
        rule: 'kind-restriction',
        path: `model.itemTypes[${itemTypeIdx}].properties[${propertyIdx}]`,
        message: `Property "${propertyId}" only applies to kinds [${property.appliesToKinds.join(', ')}], but item type "${itemType.id}" has kind "${itemType.kind}".`
      });
    });
  });
}

// ---------------------------------------------------------------------------------------
// X7 — grouping: default must name a declared option; userControl needs >= 2 options.
// ---------------------------------------------------------------------------------------

function checkGrouping(
  document: RawCustomization,
  findings: ConfigFinding[]
): void {
  document.views.forEach((view, viewIdx) => {
    const grouping = view.columnGrouping;
    if (!grouping) return;

    const optionIds = new Set(grouping.options.map((option) => option.id));
    if (!optionIds.has(grouping.default)) {
      findings.push({
        rule: 'grouping',
        path: `views[${viewIdx}].columnGrouping.default`,
        message: `columnGrouping.default "${grouping.default}" in view "${view.id}" does not name a declared option [${Array.from(optionIds).join(', ')}].`
      });
    }

    if (grouping.userControl === true && grouping.options.length < 2) {
      findings.push({
        rule: 'grouping',
        path: `views[${viewIdx}].columnGrouping.userControl`,
        message: `View "${view.id}" declares columnGrouping.userControl: true but only ${grouping.options.length} option(s) — at least 2 are required.`
      });
    }
  });
}
