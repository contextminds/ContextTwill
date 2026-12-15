# Domain and UI Configuration Specification

## Purpose

How the frontend loads, validates and applies the configuration of a workspace, which the rest of the product and [docs/customization-authoring.md](../../../docs/customization-authoring.md) call a customization. Nothing about a domain is written into the product: item types, node properties, views, item detail layouts, the assistant's suggested tasks, and their labels, icons and colors all come from this configuration. The schema is `twill-apache/lifecycle/customization.schema.json`.

## Requirements

### Requirement: Domain presented entirely from workspace configuration

The product SHALL present every domain concept — item types, node properties, views, item-detail layouts, AI assistant tasks, and every label, icon, and color — purely from the active workspace's configuration, so that a member of a board-governance workspace sees governance concepts throughout (decisions, risks, problems, board-status chips) while a member of a health-clinic workspace sees compliance concepts (findings, corrective actions, incidents, compliance-status chips) in the same product. Neither workspace SHALL require any change to the product itself: a new domain is a new configuration, never a new build.

- **FR-001**: The product MUST NOT hardcode any domain concept. Every item type, node property, view, item-detail layout, AI assistant task, and every presentation attribute (labels, icons, colors) MUST be read from the active workspace's configuration.
- **FR-003**: The product MUST resolve item types from the configuration, each providing at minimum a stable identifier, singular and plural display names, a description, a color, an icon, an ordered set of assigned node properties, and a mark of whether it is transactional or structural knowledge.
- **FR-004**: The product MUST resolve node properties from the configuration, each providing at minimum a stable identifier, a display label, a description, and a datatype; for enumerations it MUST resolve the allowed values and their display colors.
- **FR-005**: The product MUST recognize the special roles a node property can carry — including the lifecycle status (whose values are each marked open or closed), one or more importance/priority signals, summary, and one or more date/time markers (`dateTime` — e.g. the item date or a due date) — and MUST make those roles available to the surfaces that depend on them (e.g., the history/active filter driven by the open/closed lifecycle). Surfaces that need one specific date property (card date, table column, ordering) name it by its property identifier; the `dateTime` role does not single out individual date properties.
- **FR-005a**: The product MUST honor a configured restriction of a node property to an item-type kind (transactional or structural knowledge), so that a property declared as applying only to one kind is resolved for and presented on item types of that kind only.
- **FR-005b**: The product MUST recognize the two inherent item timestamps — creation time and last-modified time — that the platform maintains for every item outside the configuration. A configuration may reference them (by their reserved identifiers `createdAt` and `lastModified`) wherever it names a date to order a view by, to show as a card's date, or to include in an item-detail property order; such references require no declaration and no per-type assignment. The identifiers are reserved: a configuration declaring a node property with either identifier is invalid (FR-011). Inherent timestamps carry no configured label or datatype — their presentation (localized labels, date rendering) is owned by the product.
- **FR-006**: The product MUST resolve node notes from the configuration, each with an identifier, a description, and a visibility flag, and MUST present only those marked visible while never presenting those marked system-only.
- **FR-007**: The product MUST resolve dashboard views from the configuration, including each view's name, description, type, the item types it shows, its ordering (whose ordering property may be a declared node property or an inherent timestamp, FR-005b), and its filter controls with their default states; for column-based views it MUST resolve the column-grouping options — each of which groups columns by item type, by related item type, or by the value of a node property, and each of which may carry a minimum group size (a non-negative whole number, zero when omitted) for the dashboard's merging of small columns ([knowledge-base-dashboard](../knowledge-base-dashboard/spec.md)) — the default grouping, whether the user may switch grouping at runtime, and the card layout (which node property is shown as the chip and which date is shown; the date reference may be a declared node property or an inherent timestamp, while the chip is always a declared property); for table views it MUST resolve the ordered list of properties shown as columns. A column-based view's grouping options and card layout are each OPTIONAL: the product MUST accept a column-based view that omits either or both, resolving the section as absent rather than failing validation, and MUST leave what to present in its place to the consuming surface (FR-007a). When a runtime grouping toggle is offered, the product MUST resolve every alternative grouping it switches between as an explicitly declared option rather than inferring one.
- **FR-008**: The product MUST resolve, per item type, the item-detail layout from the configuration: which properties are displayed and in what order, and which property serves as the primary status chip (which need not be the lifecycle status). The configured item-detail section may carry one entry per item type plus a single reserved default entry; an item type resolves to its own entry when present, else to the default entry when present, else to the ordered properties assigned to it — a keyed entry fully replaces the default entry, with no merging. An entry's property order may include inherent timestamps (FR-005b); listed properties not assigned to the resolved item type are skipped rather than treated as an error. A configured primary-status-chip designation applies only where the named property is assigned to the item type; elsewhere it is ignored, leaving the lifecycle property as the fallback chip.
- **FR-009**: The product MUST resolve the AI assistant's predefined tasks from the configuration as an ordered list, each carrying a label, its prompt text, an optional set of assistant capabilities the task may request (a request default only, never an access-control decision), an optional agent-facing description (a plain, non-localized string — it is read by agents, not presented to members, so FR-016a does not apply to it; its use is described in [assistant-skill-catalog](../assistant-skill-catalog/spec.md)), and an optional audience — the surfaces the task is offered on, over the values `agent` and `user`, defaulting to both when the configuration omits it. The product MUST resolve as assistant tasks only those whose audience includes `user`; a task offered to agents only MUST NOT reach any user-facing surface. An empty audience is valid configuration and resolves to no task.
- **FR-016**: The product MUST render each node-property value according to its declared datatype (e.g., timestamps as dates, booleans as an affirmative/negative label, enumerations as colored chips), and MUST apply a neutral fallback presentation for any value or type it cannot resolve to configured presentation.
- **FR-016a**: Configured display texts (item-type names, node-property labels, view names and descriptions, assistant-task labels, node-note labels) are localizable per interface language. The product MUST present the entry for the active interface language and MUST fall back to the configuration's default interface language when the active language has no entry; a plain-string display text is that default-language entry. Validation MUST require every localized display text to provide the default-interface-language entry, so the fallback always resolves.
- **FR-017**: Changing a workspace's configuration MUST be sufficient to change the presented domain, without a change to the product's code.

#### Scenario: Board-governance workspace presents board concepts

- **GIVEN** a workspace whose configuration defines the board domain
- **WHEN** the user opens the workspace
- **THEN** the domain concepts presented throughout the product (item type names, property labels, view names and columns, chip colors, icons) match that configuration exactly and no health-clinic concept appears anywhere

#### Scenario: Health-clinic workspace presents clinic concepts with the same product

- **GIVEN** a workspace whose configuration defines the health-clinic domain
- **WHEN** a different user opens that workspace
- **THEN** the presented domain concepts match the clinic configuration exactly, using the same product with no code difference

#### Scenario: Properties presented in configured order and rendered by datatype

- **GIVEN** a valid configuration that declares an ordered set of node properties for an item type
- **WHEN** an item of that item type is presented
- **THEN** its properties are shown in the order the configuration specifies, each rendered according to its declared datatype

#### Scenario: Item-detail entry lists an unassigned property

- **GIVEN** an item-detail entry (per-item-type or default)
- **WHEN** the entry lists a property that is not assigned to the resolved item type
- **THEN** the property is skipped for that item type — not an error — so the default entry can list properties that only some item types have

#### Scenario: Enumeration value without a display color

- **GIVEN** a node property that declares no display color for an enumeration value
- **WHEN** that value appears at runtime
- **THEN** the value is presented with a neutral fallback color

#### Scenario: Agent-only task is not offered to the member

- **GIVEN** a configuration whose assistant tasks include one whose audience is agents only
- **WHEN** the configuration is resolved
- **THEN** that task is absent from the resolved assistant-task list, while every task with no audience configured is present

#### Scenario: Agent description is not a localized display text

- **GIVEN** an assistant task whose agent-facing description is a single plain string with no per-language entries
- **WHEN** the configuration is validated
- **THEN** no localized-display-text finding is raised for it, and the task resolves normally

#### Scenario: Agent description missing

- **GIVEN** an assistant task that configures no agent-facing description
- **WHEN** the configuration is resolved and validated
- **THEN** the task resolves normally with no finding — the description is optional and has no user-facing consumer

### Requirement: Configuration reloaded on workspace switch

When a user who belongs to more than one workspace switches from one to another, the product SHALL load the newly active workspace's configuration and present that workspace's domain, so the user is never left looking at the item types, labels, or views of the workspace they left.

- **FR-002**: The product MUST load and validate the active workspace's configuration when a workspace is opened, and MUST re-read and re-apply it when the user switches to a different workspace, so the presented domain always matches the active workspace.

#### Scenario: Switching workspaces replaces the presented domain

- **GIVEN** a user viewing workspace A (one domain) who also has access to workspace B (a different domain)
- **WHEN** the user switches to workspace B
- **THEN** the product re-reads and applies workspace B's configuration and no concept from workspace A's configuration remains visible

#### Scenario: No partial mix of two workspaces' configurations

- **GIVEN** the user has switched to a workspace
- **WHEN** the workspace's configuration finishes loading
- **THEN** all configuration-driven surfaces (views, presentation, assistant tasks) reflect the newly active configuration consistently, with no partial mix of the two workspaces

### Requirement: Unobtainable fresh configuration falls back to the last validated copy

- **FR-002a**: When a fresh configuration cannot be obtained for the active workspace (offline or retrieval failure), the product MUST present the workspace using the last successfully validated configuration, indicated as previously loaded content as [app-platform-pwa](../app-platform-pwa/spec.md) describes; only when no previously validated configuration exists does the product not present the workspace and inform the user, distinct from the invalid-configuration error. A configuration that is obtained but invalid MUST still fail fast per FR-013 — a cached copy MUST NOT mask an invalid fresh configuration.

#### Scenario: Fresh configuration unobtainable but a validated copy exists

- **GIVEN** a previously validated configuration copy exists for the workspace
- **WHEN** a fresh configuration cannot be obtained when the workspace is opened (offline or retrieval failure)
- **THEN** the workspace is presented using the last successfully validated configuration, with the notice about previously loaded content; a configuration that is obtained but invalid still fails fast — the cached copy never masks it

#### Scenario: Fresh configuration unobtainable and no validated copy exists

- **GIVEN** no previously validated configuration exists for the workspace
- **WHEN** a fresh configuration cannot be obtained when the workspace is opened
- **THEN** the workspace cannot be presented and the user is informed, distinct from the invalid-configuration error

### Requirement: Invalid configuration fails fast with an explicit operator error

When a workspace has a configuration that is structurally broken — it does not match the required structure, uses an unsupported configuration-structure version, or references an item type, property, or value that it never declares — the product SHALL refuse to present that workspace and SHALL show an explicit operator-facing error that identifies the problem, rather than silently guessing or half-working. The workspace settings stay available. `validate-customization.py` finds the same problems before a template is used.

- **FR-007a**: The product MUST NOT reject a configuration that passes the configuration schema and `validate-customization.py`, with one exception: it refuses an unsupported configuration-structure version (FR-012). It accepts more than the schema in two places: the set of view types is open (FR-010), and an unknown knowledge base kind is accepted. In particular, a column-based view is valid with no grouping options and no card layout (FR-007). An optional section that is present is still validated in full.
- **FR-011**: The product MUST validate the configuration on load against both its required structure and cross-reference integrity — every item type, node property, and value referenced by a view or an item-detail layout MUST resolve to a declared element; declared identifiers MUST be unique within their scope (no two item types or node properties sharing an id, no enumeration declaring the same value twice); and every localized display text MUST provide the configuration's default-interface-language entry (FR-016a). Inherent-timestamp references (FR-005b) are exempt from the resolution requirement in the positions that admit them (view ordering, card date, item-detail property order), and the reserved item-detail default entry is not an item-type reference — but its primary-status-chip designation must still resolve to a declared property. Validation MUST fail a configuration that declares a node property with a reserved inherent-timestamp identifier, or an item type with the identifier reserved for the default entry, with an error naming the reserved identifier.
- **FR-011a**: Validation MUST also fail a configuration in which more than one node property has the role `lifecycle` or more than one has the role `summary`; a value of the lifecycle property isn't marked open or closed; a property restricted to one item-type kind is assigned to an item type of the other kind; the default grouping isn't one of the view's grouping options; a runtime switch of the grouping is offered with fewer than two options; or a default language isn't among the available ones.
- **FR-012**: The product MUST refuse a configuration whose configuration-structure version (`schemaVersion`) has an unsupported major version (the supported one is 1), with an explicit error, rather than attempting to interpret it.
- **FR-013**: On a structurally invalid configuration (failing the structure check, the version check, or the cross-reference check), the product MUST fail fast with an explicit error that lists every problem found and where it is, and MUST NOT present the workspace or fall back silently.

#### Scenario: Structure violation refuses the workspace

- **GIVEN** a workspace configuration that does not conform to the required structure
- **WHEN** the workspace is opened
- **THEN** the product does not present the workspace and instead shows an explicit operator error describing that the configuration is invalid, rather than falling back silently

#### Scenario: Unsupported configuration-structure version

- **GIVEN** a configuration whose declared configuration-structure version is not supported
- **WHEN** it is read
- **THEN** the product refuses it with an explicit unsupported-version error

#### Scenario: Unresolved cross-reference fails validation

- **GIVEN** a configuration whose view or item-detail layout references an item type, node property, or value that the configuration never declares
- **WHEN** it is validated
- **THEN** validation fails with an explicit error naming the unresolved reference, and the workspace is not presented

#### Scenario: Valid structure but unresolved reference

- **GIVEN** a configuration that is valid against the required structure
- **WHEN** it references an undeclared item type, property, or value
- **THEN** the cross-reference check fails, the configuration is treated as invalid, and the workspace is not presented

#### Scenario: Duplicate declared identifiers

- **WHEN** a configuration declares two elements with the same identifier (two item types, two node properties, or one enumeration declaring a value twice)
- **THEN** validation fails like an unresolved reference — the workspace is not presented and the error names the duplicate

#### Scenario: Reserved identifier declared

- **WHEN** a configuration declares a node property under a reserved inherent-timestamp identifier, or an item type under the identifier reserved for the item-detail default entry
- **THEN** validation fails with an error naming the reserved identifier (FR-005b/FR-011)

#### Scenario: Column-based view without grouping options or card layout

- **GIVEN** a column-based view that declares no grouping options, no card layout, or neither
- **WHEN** the configuration is validated
- **THEN** it is valid — each section is optional (FR-007/FR-007a); the view resolves with that section absent, and the dashboard decides what to present

#### Scenario: Unsupported version refused outright

- **WHEN** a configuration declares an unsupported configuration-structure version
- **THEN** it is refused outright, independent of any other content it contains

#### Scenario: Empty views or assistant-task lists

- **GIVEN** a configuration well-formed but carrying an empty views list or an empty assistant-task list
- **WHEN** the workspace is presented
- **THEN** an empty domain is presented (no configured views / no configured tasks) rather than erroring, and empty-state guidance is left to the consuming surfaces; a configuration with no item types is a different case — the required structure demands at least one item type (and at least one node property), so an empty item-type set is a structure violation that fails fast per FR-013, not an empty domain

### Requirement: Runtime data not covered by the configuration degrades gracefully

When a workspace has a perfectly valid configuration but the knowledge base contains an item whose item type — or whose status value — the configuration does not describe (for example, content extracted before the configuration changed), the product SHALL NOT fail. Where it shows the item, it SHALL use a generic, neutral presentation, and SHALL treat an unknown or missing status value as open so that a missing status never removes an item from the active views. Which surfaces list items of undeclared item types is described in [knowledge-base-dashboard](../knowledge-base-dashboard/spec.md) and [item-detail-sidebar](../item-detail-sidebar/spec.md).

- **FR-010**: The product MUST treat the set of view types as open at runtime: a view type it does not recognize is a valid configured value that MUST NOT cause validation to refuse the configuration (the enumerated view types in the configuration schema are an authoring-time aid, not a runtime restriction), and MUST be rendered as a generic fallback rather than failing.
- **FR-014**: For runtime data not covered by an otherwise-valid configuration — an item whose item type is not declared — the product MUST present the item with a generic fallback presentation and MUST NOT treat it as an error.
- **FR-015**: For the lifecycle property, an item whose value is not declared in an otherwise-valid configuration — or that carries no lifecycle value at all — MUST be treated as open (active): the item remains in active views and leaves them only via an explicitly declared closed value.
- **FR-018**: The configuration MUST affect presentation and querying only; the product MUST NOT rely on the configuration to alter knowledge-base data, and the two failure modes — invalid configuration (fail fast) versus uncovered runtime data (graceful fallback) — MUST remain distinct.

#### Scenario: Undeclared item type gets a generic presentation

- **GIVEN** a valid configuration and an item whose item type is not declared in it
- **WHEN** the item is presented
- **THEN** it is shown with a generic fallback presentation (neutral icon and color, item name, summary and notes, without properties) and never as an error

#### Scenario: Undeclared or missing status value treated as open

- **GIVEN** a valid configuration and an item whose status value is not declared in it — or that carries no status value at all
- **WHEN** the item is presented
- **THEN** the unknown or missing status is treated as open: the item remains included in views limited to active items, its status presented with a neutral fallback

#### Scenario: Unrecognized view type renders a generic fallback

- **GIVEN** a view whose type is not one the product recognizes
- **WHEN** the view is rendered
- **THEN** the product renders a generic fallback for that view rather than failing

#### Scenario: Declared item type with an undeclared property value

- **GIVEN** an item that carries an item type that is declared
- **WHEN** the item carries a node-property value that is not declared
- **THEN** the item presents normally except that the unknown value falls back to generic, neutral presentation; for the lifecycle property an unknown — or entirely missing — value counts as open (FR-015)

#### Scenario: Item missing some or all configured properties

- **WHEN** only some, or none, of an item type's configured properties are present on a given item
- **THEN** the item presents with whatever properties it has; missing configured properties are simply omitted rather than shown as blank or erroring

### Requirement: Workspace configuration can withhold the document graph view

A workspace SHALL be able to declare, in its configuration, whether the document graph view is offered to its members, so that this debugging tool can be turned off for a workspace without a deployment. The declaration SHALL be optional everywhere: a configuration that does not mention it MUST behave exactly as if the view were turned on.

- **FR-025**: The product MUST accept an optional feature-switch section in the workspace configuration, keyed by product capability, and MUST accept a configuration that omits it entirely (FR-007a). The first switch is the document graph view.
- **FR-026**: The product MUST resolve the document graph view switch as on when the section or the switch is absent, as on when it is explicitly true, and as off when it is explicitly false.
- **FR-027**: When the switch resolves as off, the product MUST withhold the document library's extracted-data action ([document-library-folders](../document-library-folders/spec.md)) and the document graph view MUST present its turned-off state ([document-graph-view](../document-graph-view/spec.md)); when it resolves as on, both behave as their capabilities specify. The switch governs what the product offers, not who may read the underlying data.
- **FR-028**: A feature-switch section that is present MUST be validated in full: a declared switch whose value is not a boolean is a validation failure handled like any other (FR-011). A switch within the section that the product does not recognize MUST be ignored rather than rejected, so that a configuration authored for a newer product version remains readable.

#### Scenario: Switch absent resolves as on

- **GIVEN** a configuration with no feature-switch section, or one that does not mention the document graph view
- **WHEN** the configuration is resolved
- **THEN** the document graph view resolves as on, as if the switch had been set to true

#### Scenario: Switch explicitly off

- **GIVEN** a configuration whose feature-switch section sets the document graph view to false
- **WHEN** the configuration is resolved
- **THEN** the document graph view resolves as off, the library withholds the extracted-data action, and the graph page presents its turned-off state

#### Scenario: Switch explicitly on

- **GIVEN** a configuration whose feature-switch section sets the document graph view to true
- **WHEN** the configuration is resolved
- **THEN** the document graph view resolves as on

#### Scenario: Non-boolean switch value fails validation

- **GIVEN** a configuration whose feature-switch section gives the document graph view a value that is not a boolean
- **WHEN** the configuration is validated
- **THEN** validation fails with an explicit error naming the switch, like any other invalid configuration (FR-011)

#### Scenario: Unrecognized switch is ignored

- **GIVEN** a configuration whose feature-switch section contains a switch the product does not know
- **WHEN** the configuration is resolved
- **THEN** the unknown switch is ignored, the known switches resolve normally, and the configuration is not rejected

### Requirement: Item-detail entries configure which related item types are shown first

A workspace SHALL be able to declare, per item type, which related item types matter beside an item of that type — the risks and corrective actions beside a decision, the findings beside a control — so that the item detail's related-items filter starts from the workspace's own judgement rather than from a product default. The declaration extends the configured item-detail entry (FR-008) and SHALL be optional everywhere: when a configuration declares none, the filter starts with every item type.

- **FR-020**: The product MUST resolve, per item type, an optional default set of related item types from the configured item-detail entry. The set MUST resolve by the same order as the rest of that entry: the item type's own entry when present, else the reserved default entry when present, else unresolved — a keyed entry fully replaces the default entry, with no merging (FR-008).
- **FR-021**: Each member of a declared default set MUST name a declared item type. The set names item types to be shown as an item's neighbours; unlike the entry's property order, its members are NOT required to be assigned to the item type holding the entry, and the skip-unassigned rule (FR-008) MUST NOT be applied to them.
- **FR-022**: When no default set resolves for an item type, the product MUST resolve it as unset, and consuming surfaces MUST treat unset as "every item type" rather than as "no item type".
- **FR-023**: A resolved default set that ends up empty MUST be treated as unset (FR-022). The product MUST NOT resolve a configuration into a state where an item's related items are filtered down to nothing before the member has chosen anything.
- **FR-024**: A default set naming an item type the configuration never declares is an unresolved cross-reference and MUST fail validation like any other (FR-011). Should such a value nonetheless reach resolution, the product MUST drop the unresolvable member and resolve the remainder rather than failing at runtime, applying FR-023 if nothing remains.

#### Scenario: Default related item types resolved for an item type

- **GIVEN** a configuration whose item-detail entry for an item type declares a default set of related item types
- **WHEN** that item type is resolved
- **THEN** the declared set is resolved as its default related item types, in the order declared

#### Scenario: Reserved default entry supplies the set

- **GIVEN** a configuration whose reserved default item-detail entry declares a default set of related item types, and an item type with no entry of its own
- **WHEN** that item type is resolved
- **THEN** it resolves the default entry's set

#### Scenario: A keyed entry fully replaces the default entry

- **GIVEN** a configuration where both the reserved default entry and an item type's own entry declare a default set of related item types
- **WHEN** that item type is resolved
- **THEN** it resolves its own entry's set alone, with no merging of the two

#### Scenario: A keyed entry declaring no set does not inherit one

- **GIVEN** a configuration where the reserved default entry declares a default set and an item type has its own entry that declares none
- **WHEN** that item type is resolved
- **THEN** its default related item types resolve as unset, because the keyed entry fully replaces the default entry (FR-008)

#### Scenario: No declaration anywhere resolves as unset

- **GIVEN** a configuration declaring no default related item types in any item-detail entry
- **WHEN** its item types are resolved
- **THEN** every item type resolves its default related item types as unset, and consuming surfaces show every item type

#### Scenario: The set names a type not assigned to the entry's item type

- **GIVEN** an item-detail entry for one item type whose default set names a different item type
- **WHEN** that item type is resolved
- **THEN** the named item type is kept, because the set names neighbour item types rather than properties assigned to the entry's item type (FR-021)

#### Scenario: An undeclared item type in the set fails validation

- **GIVEN** a configuration whose default set names an item type the configuration never declares
- **WHEN** the configuration is validated
- **THEN** validation fails with an explicit error naming the unresolved reference, and the workspace is not presented (FR-011)

#### Scenario: An empty set resolves as unset

- **GIVEN** an item-detail entry declaring an empty default set of related item types
- **WHEN** that item type is resolved
- **THEN** it resolves as unset and consuming surfaces show every item type, rather than resolving to a filter that matches nothing

### Requirement: The resolved configuration carries the knowledge base kind

The product SHALL expose the knowledge base kind of the active workspace on the resolved configuration as one of `organizational` and `personal`. A configuration that carries no `kbKind`, or a value other than `personal`, SHALL resolve to `organizational`. No `kbKind` value SHALL be a validation finding: a configuration SHALL NOT fail to load, and a workspace SHALL NOT be blocked, because of it. When the product writes the workspace settings back, a `kbKind` present in the configuration SHALL be preserved unchanged.

The schema lists the recognized values, so `validate-customization.py` reports any other; the product accepts it (FR-007a). What the kind changes is described in [knowledge-base-framing](../knowledge-base-framing/spec.md).

#### Scenario: A configuration without the field

- **WHEN** a workspace's configuration carries no `kbKind`
- **THEN** the resolved configuration's knowledge base kind is `organizational`

#### Scenario: A personal configuration

- **WHEN** a workspace's configuration carries `kbKind: "personal"`
- **THEN** the resolved configuration's knowledge base kind is `personal`

#### Scenario: An unrecognized value does not block the workspace

- **WHEN** a workspace's configuration carries `kbKind: "family"`
- **THEN** the configuration loads without a finding and its knowledge base kind resolves to `organizational`

#### Scenario: The field survives a settings update

- **WHEN** an admin changes the default content language of a workspace whose configuration carries `kbKind: "personal"`
- **THEN** the settings document written back still carries `kbKind: "personal"`
