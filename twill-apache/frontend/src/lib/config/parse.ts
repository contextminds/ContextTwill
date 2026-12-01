/**
 * Layer-1 structural validation for `customization.json` documents (feature 004 Domain & UI
 * Configuration Engine): `unknown` JSON in -> typed {@link RawCustomization} out, or a fully
 * collected list of structural {@link ConfigFinding}s. Normative rule source:
 * specs/004-domain-ui-configuration/contracts/validation-rules.md "Layer 1 — structure" (rules
 * S1-S9, including S7's `columnGrouping.options[].minGroupSize` — a non-negative integer,
 * 2026-07-13 schema addition, no cross-references) plus the sole runtime relaxation R1
 * (`views[].type` is an open string set at runtime, not the authoring schema's closed
 * `'kanbanColumns' | 'table'` enum — FR-010). Cross-reference integrity (rules X1-X2, X3-X7,
 * X8: duplicate ids, unresolved references (with the 2026-07-13 inherent-id exemptions),
 * language defaults, role cardinality, kind restriction, grouping, reserved ids) is
 * `validate.ts`'s job (Layer 2) — a document this module accepts may still be
 * cross-reference-broken.
 *
 * LEAF MODULE — zero `$lib`/`$app` imports (research.md D-001, AGENTS.md "Leaf-module rule"):
 * relative imports only (`./types`), so this module stays importable from the standalone
 * `tests/live/vitest.config.ts` (no SvelteKit runtime, no `$lib`/`$app` resolution).
 *
 * `parse()` never rewrites or drops fields — a structurally valid `document` is the original
 * input, narrowed by type, including unknown extra top-level keys (rule S1, forward
 * compatibility within a schema major) and the reserved-for-future-use `instanceId`,
 * `migrations`, `$schema` (accepted, never themselves validated — rule S1/N2).
 */

import type {
  ConfigFinding,
  ConfigRule,
  Datatype,
  Kind,
  LocalizedText,
  Phase,
  RawCustomization,
  Role
} from './types';
import { SUPPORTED_SCHEMA_MAJOR } from './types';

/**
 * The outcome of {@link parse}. `document` is non-null IFF `findings` is empty — a structurally
 * invalid document is always reported as `null` plus one-or-more findings, never a
 * partial/best-effort value.
 */
export interface ParseResult {
  readonly document: RawCustomization | null;
  readonly findings: readonly ConfigFinding[];
}

/**
 * Structurally validates an `unknown` JSON value against the `customization.json` shape
 * (contracts/validation-rules.md rules S1-S9 + relaxation R1) and, when structurally sound,
 * returns it as a typed passthrough — never rewritten, never partial.
 *
 * Every structural problem is collected in one pass (never first-failure-only, per
 * validation-rules.md "Failure semantics") so an operator sees every problem at once.
 * `schemaVersion` problems (absent, unparsable, or an unsupported major — see
 * {@link SUPPORTED_SCHEMA_MAJOR}) are reported under the `unsupported-version` rule (FR-012);
 * every other structural problem under `structure`. An unrecognized `views[].type` is accepted
 * (relaxation R1, FR-010): only the fields common to every view are required for it, never the
 * `kanbanColumns`/`table`-specific sections.
 *
 * Pure and total — never throws, regardless of how malformed `input` is (including `null`, an
 * array, or a primitive).
 */
export function parse(input: unknown): ParseResult {
  const findings: ConfigFinding[] = [];

  if (!isRecord(input)) {
    fail(
      'structure',
      '(root)',
      'the configuration document must be a JSON object',
      findings
    );
    return { document: null, findings };
  }

  validateSchemaVersion(input.schemaVersion, findings);
  requireString(input.modelVersion, 'modelVersion', findings);
  requireString(input.workspaceName, 'workspaceName', findings, {
    nonEmpty: true
  });
  requireString(input.companyName, 'companyName', findings, { nonEmpty: true });
  validateLanguageSet(
    input.interfaceLanguage,
    'interfaceLanguage',
    TWO_LETTER_LANGUAGE_PATTERN,
    findings
  );
  validateLanguageSet(input.kbLanguage, 'kbLanguage', undefined, findings);
  validateModel(input.model, findings);

  const views = requireArray(input.views, 'views', findings);
  views?.forEach((view, index) => validateView(view, index, findings));

  validatePresentation(input.presentation, findings);

  const aiTasks = requireArray(input.aiTasks, 'aiTasks', findings);
  aiTasks?.forEach((task, index) => validateAiTask(task, index, findings));

  validateFeatures(input.features, findings);

  // instanceId / migrations / $schema: deliberately never inspected (rule S1/N2 — reserved,
  // ignored, or informational only). `features` IS inspected (validateFeatures, above): the
  // section is optional, but a switch it DECLARES must be well-typed (spec
  // domain-ui-configuration FR-028).

  if (findings.length > 0) {
    return { document: null, findings };
  }

  return { document: input as unknown as RawCustomization, findings: [] };
}

// -----------------------------------------------------------------------------------------
// Rule S2 — schemaVersion. Every schemaVersion problem funnels through the dedicated
// `unsupported-version` rule, never `structure` ("unparsable -> unsupported-version too").
// -----------------------------------------------------------------------------------------

const SCHEMA_VERSION_PATTERN = /^\d+\.\d+\.\d+$/;

function validateSchemaVersion(
  value: unknown,
  findings: ConfigFinding[]
): void {
  if (typeof value !== 'string' || !SCHEMA_VERSION_PATTERN.test(value)) {
    fail(
      'unsupported-version',
      'schemaVersion',
      `schemaVersion must be a semver string matching ${SCHEMA_VERSION_PATTERN} (got ${JSON.stringify(value)})`,
      findings
    );
    return;
  }

  const major = Number(value.split('.')[0]);
  if (major !== SUPPORTED_SCHEMA_MAJOR) {
    fail(
      'unsupported-version',
      'schemaVersion',
      `schemaVersion major ${major} is not supported by this reader (supported major: ${SUPPORTED_SCHEMA_MAJOR})`,
      findings
    );
  }
}

// -----------------------------------------------------------------------------------------
// Rule S3 — interfaceLanguage / kbLanguage
// -----------------------------------------------------------------------------------------

const TWO_LETTER_LANGUAGE_PATTERN = /^[a-z]{2}$/;

/** `itemPattern` is only ever supplied for `interfaceLanguage` — S3 leaves `kbLanguage`'s codes format-free. */
function validateLanguageSet(
  value: unknown,
  path: string,
  itemPattern: RegExp | undefined,
  findings: ConfigFinding[]
): void {
  const set = requireRecord(value, path, findings);
  if (!set) return;

  const available = requireArray(set.available, `${path}.available`, findings, {
    nonEmpty: true
  });
  if (available) {
    const seen = new Set<string>();
    let hasDuplicate = false;
    available.forEach((item, index) => {
      if (
        typeof item !== 'string' ||
        item.length === 0 ||
        (itemPattern && !itemPattern.test(item))
      ) {
        fail(
          'structure',
          `${path}.available[${index}]`,
          `"${path}.available[${index}]" must be a valid language code`,
          findings
        );
      } else if (seen.has(item)) {
        hasDuplicate = true;
      } else {
        seen.add(item);
      }
    });
    if (hasDuplicate) {
      fail(
        'structure',
        `${path}.available`,
        `"${path}.available" must not contain duplicate entries`,
        findings
      );
    }
  }

  requireString(set.default, `${path}.default`, findings, { nonEmpty: true });
}

// -----------------------------------------------------------------------------------------
// Rules S4/S5/S6/S9 — model.itemTypes / nodeProperties / nodeNotes / relationshipTypes
// -----------------------------------------------------------------------------------------

const KINDS: readonly Kind[] = ['transactional', 'structuralKnowledge'];
const DATATYPES: readonly Datatype[] = [
  'enum',
  'array',
  'timestamp',
  'number',
  'boolean',
  'string'
];
const ROLES: readonly Role[] = [
  'lifecycle',
  'importance',
  'summary',
  'dateTime'
];
const PHASES: readonly Phase[] = ['open', 'closed'];

function validateModel(value: unknown, findings: ConfigFinding[]): void {
  const model = requireRecord(value, 'model', findings);
  if (!model) return;

  requireString(model.typeId, 'model.typeId', findings, { required: false });

  const itemTypes = requireArray(model.itemTypes, 'model.itemTypes', findings, {
    nonEmpty: true
  });
  itemTypes?.forEach((item, index) => validateItemType(item, index, findings));

  const nodeProperties = requireArray(
    model.nodeProperties,
    'model.nodeProperties',
    findings,
    { nonEmpty: true }
  );
  nodeProperties?.forEach((property, index) =>
    validateNodeProperty(property, index, findings)
  );

  const nodeNotes = requireArray(model.nodeNotes, 'model.nodeNotes', findings, {
    required: false
  });
  nodeNotes?.forEach((note, index) => validateNodeNote(note, index, findings));

  const relationshipTypes = requireArray(
    model.relationshipTypes,
    'model.relationshipTypes',
    findings,
    {
      required: false
    }
  );
  relationshipTypes?.forEach((relationship, index) =>
    validateRelationshipType(relationship, index, findings)
  );
}

function validateItemType(
  value: unknown,
  index: number,
  findings: ConfigFinding[]
): void {
  const base = `model.itemTypes[${index}]`;
  const item = requireRecord(value, base, findings);
  if (!item) return;

  requireId(item.id, `${base}.id`, findings);
  requireEnum(item.kind, KINDS, `${base}.kind`, findings);

  const displayName = requireRecord(
    item.displayName,
    `${base}.displayName`,
    findings
  );
  if (displayName) {
    requireLocalizedText(
      displayName.singular,
      `${base}.displayName.singular`,
      findings
    );
    requireLocalizedText(
      displayName.plural,
      `${base}.displayName.plural`,
      findings
    );
  }

  requireString(item.description, `${base}.description`, findings);
  requireColor(item.color, `${base}.color`, findings);
  requireString(item.icon, `${base}.icon`, findings, { nonEmpty: true });
  requireStringArray(item.properties, `${base}.properties`, findings);
}

function validateNodeProperty(
  value: unknown,
  index: number,
  findings: ConfigFinding[]
): void {
  const base = `model.nodeProperties[${index}]`;
  const property = requireRecord(value, base, findings);
  if (!property) return;

  requireString(property.id, `${base}.id`, findings, { nonEmpty: true });
  requireLocalizedText(property.label, `${base}.label`, findings);
  requireString(property.description, `${base}.description`, findings);

  const datatype = requireEnum(
    property.datatype,
    DATATYPES,
    `${base}.datatype`,
    findings
  );
  const role = requireEnum(property.role, ROLES, `${base}.role`, findings, {
    required: false
  });

  const appliesToKinds = requireArray(
    property.appliesToKinds,
    `${base}.appliesToKinds`,
    findings,
    {
      required: false
    }
  );
  appliesToKinds?.forEach((kind, kindIndex) => {
    if (
      typeof kind !== 'string' ||
      !(KINDS as readonly string[]).includes(kind)
    ) {
      fail(
        'structure',
        `${base}.appliesToKinds[${kindIndex}]`,
        `"${base}.appliesToKinds[${kindIndex}]" must be one of: ${KINDS.join(', ')}`,
        findings
      );
    }
  });

  // `values` is required (non-empty) iff datatype is 'enum'/'array'; absent/ignored otherwise
  // (RawNodeProperty.values TSDoc) — a stray `values` on e.g. a 'string' property is not itself
  // structurally validated.
  if (datatype === 'enum' || datatype === 'array') {
    const values = requireArray(property.values, `${base}.values`, findings, {
      nonEmpty: true
    });
    values?.forEach((entry, valueIndex) =>
      validateNodeValue(
        entry,
        `${base}.values[${valueIndex}]`,
        role === 'lifecycle',
        findings
      )
    );
  }
}

function validateNodeValue(
  value: unknown,
  base: string,
  isLifecycle: boolean,
  findings: ConfigFinding[]
): void {
  const nodeValue = requireRecord(value, base, findings);
  if (!nodeValue) return;

  requireString(nodeValue.id, `${base}.id`, findings, { nonEmpty: true });
  requireLocalizedText(nodeValue.label, `${base}.label`, findings);
  requireString(nodeValue.description, `${base}.description`, findings, {
    required: false
  });
  requireColor(nodeValue.color, `${base}.color`, findings, { required: false });
  // `phase` is required (rules S5/X5) iff the owning property's role is 'lifecycle'; meaningless
  // (but still shape-checked when present) otherwise.
  requireEnum(nodeValue.phase, PHASES, `${base}.phase`, findings, {
    required: isLifecycle
  });
}

function validateNodeNote(
  value: unknown,
  index: number,
  findings: ConfigFinding[]
): void {
  const base = `model.nodeNotes[${index}]`;
  const note = requireRecord(value, base, findings);
  if (!note) return;

  requireString(note.uri, `${base}.uri`, findings, { nonEmpty: true });
  requireString(note.description, `${base}.description`, findings);
  const visible = requireBoolean(note.visible, `${base}.visible`, findings);
  requireLocalizedText(note.label, `${base}.label`, findings, {
    required: visible === true
  });
}

function validateRelationshipType(
  value: unknown,
  index: number,
  findings: ConfigFinding[]
): void {
  const base = `model.relationshipTypes[${index}]`;
  const relationship = requireRecord(value, base, findings);
  if (!relationship) return;

  requireString(relationship.id, `${base}.id`, findings, { nonEmpty: true });
  requireLocalizedText(relationship.label, `${base}.label`, findings, {
    required: false
  });
  requireString(relationship.description, `${base}.description`, findings, {
    required: false
  });
  requireString(relationship.sourceType, `${base}.sourceType`, findings, {
    nonEmpty: true
  });
  requireString(relationship.targetType, `${base}.targetType`, findings, {
    nonEmpty: true
  });
}

// -----------------------------------------------------------------------------------------
// Rule S7 — views[], including relaxation R1 (`type` open at runtime) and the
// `columnGrouping.options[].minGroupSize` structural check (2026-07-13 schema addition)
// -----------------------------------------------------------------------------------------

const VIEW_DIRECTIONS = ['asc', 'desc'] as const;
const FILTER_CONTROLS = [
  'toggle',
  'multiSelect',
  'dateRange',
  'select'
] as const;
const GROUPING_MODES = [
  'byItemType',
  'byRelatedItemType',
  'byNodeProperty'
] as const;

function validateView(
  value: unknown,
  index: number,
  findings: ConfigFinding[]
): void {
  const base = `views[${index}]`;
  const view = requireRecord(value, base, findings);
  if (!view) return;

  requireString(view.id, `${base}.id`, findings, { nonEmpty: true });
  requireLocalizedText(view.name, `${base}.name`, findings);
  requireLocalizedText(view.description, `${base}.description`, findings, {
    required: false
  });

  // R1: `type` is an open, non-empty string at runtime — the authoring schema's
  // 'kanbanColumns' | 'table' enum is deliberately NOT enforced here (FR-010).
  const type = requireString(view.type, `${base}.type`, findings, {
    nonEmpty: true
  });

  requireStringArray(view.itemTypes, `${base}.itemTypes`, findings, {
    nonEmpty: true
  });

  const orderBy = requireRecord(view.orderBy, `${base}.orderBy`, findings);
  if (orderBy) {
    requireString(orderBy.propertyId, `${base}.orderBy.propertyId`, findings, {
      nonEmpty: true
    });
    requireEnum(
      orderBy.direction,
      VIEW_DIRECTIONS,
      `${base}.orderBy.direction`,
      findings
    );
  }

  const filters = requireArray(view.filters, `${base}.filters`, findings, {
    required: false
  });
  filters?.forEach((filter, filterIndex) =>
    validateFilter(filter, `${base}.filters[${filterIndex}]`, findings)
  );

  if (type === 'kanbanColumns') {
    // Both sections are OPTIONAL: the schema's `kanbanColumns` conditional only forbids
    // `columns` — it never requires these — and the canonical minimal seed
    // (`../bm-docs/customization/new-workspace.customization.json`) ships a kanban view with
    // no `columnGrouping`. Requiring either would reject that seed, i.e. every freshly
    // created workspace. Absence is a downstream presentation decision, not a config error
    // (feature 005 research.md D-004: no grouping → implicit byItemType; no cardLayout →
    // cards without chip/date). Present-but-malformed is still fully checked below.
    validateColumnGrouping(
      view.columnGrouping,
      `${base}.columnGrouping`,
      findings
    );
    validateCardLayout(view.cardLayout, `${base}.cardLayout`, findings);
  } else if (type === 'table') {
    requireStringArray(view.columns, `${base}.columns`, findings, {
      nonEmpty: true
    });
  }
  // else: relaxation R1 — an unrecognized (or already-invalid) `type` demands nothing beyond
  // the common fields validated above (validation-rules.md S7).
}

function validateFilter(
  value: unknown,
  base: string,
  findings: ConfigFinding[]
): void {
  const filter = requireRecord(value, base, findings);
  if (!filter) return;

  requireString(filter.propertyId, `${base}.propertyId`, findings, {
    nonEmpty: true
  });
  requireEnum(filter.control, FILTER_CONTROLS, `${base}.control`, findings);
  requireLocalizedText(filter.label, `${base}.label`, findings, {
    required: false
  });
  // filter.default is intentionally unconstrained (schema: `"default": true`) — never validated.
}

/** Optional on a kanban view (rule S7) — absent is valid; present is validated in full. */
function validateColumnGrouping(
  value: unknown,
  base: string,
  findings: ConfigFinding[]
): void {
  const grouping = requireRecord(value, base, findings, { required: false });
  if (!grouping) return;

  requireString(grouping.default, `${base}.default`, findings, {
    nonEmpty: true
  });
  const options = requireArray(grouping.options, `${base}.options`, findings, {
    nonEmpty: true
  });
  options?.forEach((option, optionIndex) =>
    validateGroupingOption(option, `${base}.options[${optionIndex}]`, findings)
  );
  requireBoolean(grouping.userControl, `${base}.userControl`, findings, {
    required: false
  });
}

function validateGroupingOption(
  value: unknown,
  base: string,
  findings: ConfigFinding[]
): void {
  const option = requireRecord(value, base, findings);
  if (!option) return;

  requireString(option.id, `${base}.id`, findings, { nonEmpty: true });
  requireLocalizedText(option.label, `${base}.label`, findings, {
    required: false
  });
  const mode = requireEnum(
    option.mode,
    GROUPING_MODES,
    `${base}.mode`,
    findings
  );

  if (mode === 'byRelatedItemType') {
    requireString(
      option.relatedItemTypeId,
      `${base}.relatedItemTypeId`,
      findings,
      { nonEmpty: true }
    );
  }
  if (mode === 'byNodeProperty') {
    requireString(option.propertyId, `${base}.propertyId`, findings, {
      nonEmpty: true
    });
  }

  requireNonNegativeInteger(
    option.minGroupSize,
    `${base}.minGroupSize`,
    findings,
    { required: false }
  );
}

/** Optional on a kanban view (rule S7) — absent is valid; present is validated in full. */
function validateCardLayout(
  value: unknown,
  base: string,
  findings: ConfigFinding[]
): void {
  const layout = requireRecord(value, base, findings, { required: false });
  if (!layout) return;

  requireString(layout.chipPropertyId, `${base}.chipPropertyId`, findings, {
    nonEmpty: true
  });
  requireString(layout.datePropertyId, `${base}.datePropertyId`, findings, {
    nonEmpty: true
  });
}

// -----------------------------------------------------------------------------------------
// Rule S8 — presentation / aiTasks
// -----------------------------------------------------------------------------------------

function validatePresentation(value: unknown, findings: ConfigFinding[]): void {
  const presentation = requireRecord(value, 'presentation', findings);
  if (!presentation) return;

  const itemDetail = requireRecord(
    presentation.itemDetail,
    'presentation.itemDetail',
    findings,
    {
      required: false
    }
  );
  if (itemDetail) {
    for (const [itemTypeId, detail] of Object.entries(itemDetail)) {
      validateItemDetail(
        detail,
        `presentation.itemDetail.${itemTypeId}`,
        findings
      );
    }
  }

  validateFallback(presentation.fallback, 'presentation.fallback', findings);
}

function validateItemDetail(
  value: unknown,
  base: string,
  findings: ConfigFinding[]
): void {
  const detail = requireRecord(value, base, findings);
  if (!detail) return;

  requireStringArray(detail.propertyOrder, `${base}.propertyOrder`, findings);
  requireString(
    detail.primaryStatusPropertyId,
    `${base}.primaryStatusPropertyId`,
    findings,
    {
      required: false,
      nonEmpty: true
    }
  );
  // Structural shape only — a NEIGHBOUR item-type reference, cross-checked against declared
  // item types by validate.ts (X2), never assignment-filtered (spec FR-021).
  requireStringArray(
    detail.defaultRelatedItemTypes,
    `${base}.defaultRelatedItemTypes`,
    findings,
    { required: false }
  );
}

function validateFallback(
  value: unknown,
  base: string,
  findings: ConfigFinding[]
): void {
  const fallback = requireRecord(value, base, findings);
  if (!fallback) return;

  requireColor(fallback.color, `${base}.color`, findings);
  requireString(fallback.icon, `${base}.icon`, findings, { nonEmpty: true });
  requireRecord(
    fallback.datatypeRenderers,
    `${base}.datatypeRenderers`,
    findings,
    { required: false }
  );
}

/** The surfaces an aiTask may be offered on (RawAiTask.availableTo); absent means both. */
const TASK_AUDIENCES: readonly string[] = ['agent', 'user'];

function validateAiTask(
  value: unknown,
  index: number,
  findings: ConfigFinding[]
): void {
  const base = `aiTasks[${index}]`;
  const task = requireRecord(value, base, findings);
  if (!task) return;

  requireString(task.id, `${base}.id`, findings, { nonEmpty: true });
  requireLocalizedText(task.label, `${base}.label`, findings);
  requireLocalizedText(task.prompt, `${base}.prompt`, findings);
  // A PLAIN string, never localized text — see RawAiTask.agentDescription. Shape-checked here
  // (this pipeline is the CI gate over customization files) but skipped by validate.ts, which
  // only checks default-language entries of localized DISPLAY texts (FR-016a).
  requireString(task.agentDescription, `${base}.agentDescription`, findings, {
    required: false,
    nonEmpty: true
  });
  const availableTo = requireStringArray(
    task.availableTo,
    `${base}.availableTo`,
    findings,
    { required: false }
  );
  availableTo?.forEach((surface, surfaceIndex) => {
    if (!(TASK_AUDIENCES as readonly string[]).includes(surface)) {
      fail(
        'structure',
        `${base}.availableTo[${surfaceIndex}]`,
        `"${base}.availableTo[${surfaceIndex}]" must be one of: ${TASK_AUDIENCES.join(', ')}`,
        findings
      );
    }
  });
}

// -----------------------------------------------------------------------------------------
// Rule S1/FR-025/FR-028 — features (optional; a present section is validated in full, but an
// unrecognized switch inside it is ignored, not rejected).
// -----------------------------------------------------------------------------------------

/**
 * Optional `features` section (spec domain-ui-configuration FR-025/FR-028). Absent is fine;
 * present must be an object, and the ONE switch this reader recognizes must be a boolean when
 * declared. Every other key inside is left alone — a configuration authored for a newer product
 * version stays readable (rule S1's forward-compatibility posture, applied one level down).
 */
function validateFeatures(value: unknown, findings: ConfigFinding[]): void {
  const features = requireRecord(value, 'features', findings, {
    required: false
  });
  if (!features) return;

  requireBoolean(
    features.documentGraphView,
    'features.documentGraphView',
    findings,
    {
      required: false
    }
  );
}

// -----------------------------------------------------------------------------------------
// Generic field-level helpers. Every `require*` reports AT MOST one finding per call: an
// absence finding when required and missing, else a shape finding when present but malformed
// (presence is always shape-checked, independent of `required`).
// -----------------------------------------------------------------------------------------

interface RequireOptions {
  /** @default true */
  required?: boolean;
  /** @default false */
  nonEmpty?: boolean;
}

function fail(
  rule: ConfigRule,
  path: string,
  message: string,
  findings: ConfigFinding[]
): void {
  findings.push({ rule, path, message });
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/** `LocalizedText` per data-model.md §1: a plain string, or a non-empty object of strings. */
function isLocalizedText(value: unknown): value is LocalizedText {
  if (typeof value === 'string') return true;
  if (!isRecord(value)) return false;
  const keys = Object.keys(value);
  return keys.length > 0 && keys.every((key) => typeof value[key] === 'string');
}

function requireRecord(
  value: unknown,
  path: string,
  findings: ConfigFinding[],
  opts?: RequireOptions
): Record<string, unknown> | undefined {
  if (value === undefined) {
    if (opts?.required !== false)
      fail('structure', path, `"${path}" is required`, findings);
    return undefined;
  }
  if (!isRecord(value)) {
    fail('structure', path, `"${path}" must be an object`, findings);
    return undefined;
  }
  return value;
}

function requireArray(
  value: unknown,
  path: string,
  findings: ConfigFinding[],
  opts?: RequireOptions
): unknown[] | undefined {
  if (value === undefined) {
    if (opts?.required !== false)
      fail('structure', path, `"${path}" is required`, findings);
    return undefined;
  }
  if (!Array.isArray(value)) {
    fail('structure', path, `"${path}" must be an array`, findings);
    return undefined;
  }
  if (opts?.nonEmpty && value.length === 0) {
    fail('structure', path, `"${path}" must not be empty`, findings);
    return undefined;
  }
  return value;
}

function requireStringArray(
  value: unknown,
  path: string,
  findings: ConfigFinding[],
  opts?: RequireOptions
): string[] | undefined {
  const array = requireArray(value, path, findings, opts);
  if (array === undefined) return undefined;
  if (!array.every((item) => typeof item === 'string')) {
    fail('structure', path, `"${path}" items must all be strings`, findings);
    return undefined;
  }
  return array as string[];
}

function requireString(
  value: unknown,
  path: string,
  findings: ConfigFinding[],
  opts?: RequireOptions
): string | undefined {
  if (value === undefined) {
    if (opts?.required !== false)
      fail('structure', path, `"${path}" is required`, findings);
    return undefined;
  }
  if (typeof value !== 'string' || (opts?.nonEmpty && value.length === 0)) {
    fail(
      'structure',
      path,
      `"${path}" must be a${opts?.nonEmpty ? ' non-empty' : ''} string`,
      findings
    );
    return undefined;
  }
  return value;
}

/** Backend contract id token (validation-rules.md S4): `^[a-z][a-zA-Z0-9_]*$`, non-empty. */
const ID_PATTERN = /^[a-z][a-zA-Z0-9_]*$/;

function requireId(
  value: unknown,
  path: string,
  findings: ConfigFinding[]
): string | undefined {
  const id = requireString(value, path, findings, { nonEmpty: true });
  if (id !== undefined && !ID_PATTERN.test(id)) {
    fail(
      'structure',
      path,
      `"${path}" must match ${ID_PATTERN} (backend id token format)`,
      findings
    );
    return undefined;
  }
  return id;
}

function requireBoolean(
  value: unknown,
  path: string,
  findings: ConfigFinding[],
  opts?: RequireOptions
): boolean | undefined {
  if (value === undefined) {
    if (opts?.required !== false)
      fail('structure', path, `"${path}" is required`, findings);
    return undefined;
  }
  if (typeof value !== 'boolean') {
    fail('structure', path, `"${path}" must be a boolean`, findings);
    return undefined;
  }
  return value;
}

const COLOR_PATTERN = /^#[0-9a-fA-F]{6}$/;

function requireColor(
  value: unknown,
  path: string,
  findings: ConfigFinding[],
  opts?: RequireOptions
): void {
  if (value === undefined) {
    if (opts?.required !== false)
      fail('structure', path, `"${path}" is required`, findings);
    return;
  }
  if (typeof value !== 'string' || !COLOR_PATTERN.test(value)) {
    fail(
      'structure',
      path,
      `"${path}" must be a "#rrggbb" hex color`,
      findings
    );
  }
}

function requireLocalizedText(
  value: unknown,
  path: string,
  findings: ConfigFinding[],
  opts?: RequireOptions
): void {
  if (value === undefined) {
    if (opts?.required !== false)
      fail('structure', path, `"${path}" is required`, findings);
    return;
  }
  if (!isLocalizedText(value)) {
    fail(
      'structure',
      path,
      `"${path}" must be a string or a locale-keyed object of strings`,
      findings
    );
  }
}

/**
 * Rule S7 (`minGroupSize`, 2026-07-13 schema addition): when present, MUST be a non-negative
 * INTEGER — rejects a non-number, a negative number, or a fractional number. Absent is fine
 * (the field is optional; `resolve.ts` defaults it to `0`).
 */
function requireNonNegativeInteger(
  value: unknown,
  path: string,
  findings: ConfigFinding[],
  opts?: RequireOptions
): number | undefined {
  if (value === undefined) {
    if (opts?.required !== false)
      fail('structure', path, `"${path}" is required`, findings);
    return undefined;
  }
  if (typeof value !== 'number' || !Number.isInteger(value) || value < 0) {
    fail(
      'structure',
      path,
      `"${path}" must be a non-negative integer`,
      findings
    );
    return undefined;
  }
  return value;
}

function requireEnum<T extends string>(
  value: unknown,
  allowed: readonly T[],
  path: string,
  findings: ConfigFinding[],
  opts?: RequireOptions
): T | undefined {
  if (value === undefined) {
    if (opts?.required !== false)
      fail('structure', path, `"${path}" is required`, findings);
    return undefined;
  }
  if (
    typeof value !== 'string' ||
    !(allowed as readonly string[]).includes(value)
  ) {
    fail(
      'structure',
      path,
      `"${path}" must be one of: ${allowed.join(', ')}`,
      findings
    );
    return undefined;
  }
  return value as T;
}
