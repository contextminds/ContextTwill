# Item Detail Sidebar Specification

## Purpose

The item detail sidebar: open any knowledge-base item beside the current view to see its properties, its notes with links to source documents, and its related items. The item page ([workspace-resource-detail-page](../workspace-resource-detail-page/spec.md)) shows the same detail at its own address.

## Requirements

### Requirement: Inspect an item beside the current view

A workspace member looking at the current knowledge base — a dashboard card, an item mentioned in an assistant answer, a node in a document graph, or a related item in another detail — SHALL be able to open an item and see everything the system knows about it without losing their place: a panel slides in over the trailing edge of the current content showing the item name, its item type, its summary, and its configured properties. The content behind the panel SHALL NOT move or resize, so their place is literally preserved; when done, they close the panel and are exactly where they were.

- **FR-001**: The system MUST let a user open an item's detail from anywhere the item is shown or mentioned (a dashboard card or table row, an inline reference in an assistant answer, a node in the document graph view, or a related item in another item's detail).
- **FR-002**: The item detail MUST open as a panel over the current content without navigating away from the current view, and MUST be closable, returning the user to the unchanged prior view. On viewports wide enough to show content beside the panel, the panel MUST cover only the content's trailing edge, and opening and closing it MUST NOT re-lay-out the content behind it: the underlying view keeps its size and position and stays visible and interactive. On narrow viewports (up to 56.25rem) the panel covers the view entirely, and neither guarantee applies. Both the close button and Escape MUST close the panel, and the focus MUST return to where it was. The show/hide transition MUST be animated, and MUST honor a user's reduced-motion preference by suppressing that animation.
- **FR-003**: The detail header MUST show the item name together with its item type, using the icon and color configured for that item type in the workspace configuration.
- **FR-004**: The detail MUST show the item summary — the latest value of the item's summary property. The summary MUST be shown as the item's own prose, and MUST NOT additionally be repeated as one of the listed properties of FR-005, even when the applicable layout names the summary among them. Unlike the listed properties, the summary is not subject to FR-005's omission rule: it is shown whether or not a layout names it.
- **FR-005**: The detail MUST show exactly the properties named by the configured layout that applies to its item type, in the order that layout gives — the item type's own entry when present, else the configured default entry when present, else the ordered properties assigned to the item type (a keyed entry fully replaces the default; no merging). Where an entry applies, its list is the complete set shown: a property assigned to the item type but NOT named by that entry MUST NOT be displayed, even when the item carries a value for it — the entry both orders and omits. Conversely, properties named by the applicable entry but not assigned to the item's type MUST be skipped silently. Neither omission is an error. (Only the no-entry fallback shows every assigned property.) On a given item, only some or none of the shown properties may carry values. The item summary is not one of these listed properties even when the layout names it — it is shown once as prose under FR-004.
- **FR-005a**: When the applicable configured layout lists an inherent timestamp (the item's creation time or last-modified time), the detail MUST show it among the properties at its listed position, rendered as a date under the product's own localized label ("Created" / "Last modified" — inherent timestamps carry no configured label or datatype). When no applicable entry lists them, they are not shown among the properties.
- **FR-006**: The system MUST render each property value according to its datatype: timestamps as dates, boolean values as Yes or No, and enumerated values as colored chips. A date-typed property value that is imprecise (for example a bare year, or a span of years rather than a single day) MUST be shown verbatim as authored rather than expanded into a full date — the product MUST NOT invent precision the value does not carry.
- **FR-007**: The detail MUST show a primary status chip below the properties, as defined by the workspace configuration for that item type (which need not be the lifecycle status). When the applicable layout designates no chip property for that item type — or designates one not assigned to it — the lifecycle-status property serves as the fallback chip; an inherent timestamp can never be the chip. The chip is resolved independently of the applicable entry's property list: assignment to the item type is the only test, so a property the entry omits from the displayed properties (FR-005) MAY still serve as the chip, and designating a property as the chip does not add it to the property list.

#### Scenario: Panel opens over the current view

- **GIVEN** a user is viewing content that references an item
- **WHEN** they open that item's detail
- **THEN** a closable panel appears over the trailing edge of the current content without navigating away, and the underlying view remains visible, interactive, and in the same state

#### Scenario: Opening and closing does not re-lay-out the view

- **GIVEN** a user is viewing content that references an item
- **WHEN** they open and then close that item's detail
- **THEN** the content behind the panel is not re-laid-out at either moment — it keeps the same size and position throughout, so no element under the user shifts

#### Scenario: Header shows name, item type, icon, and color

- **GIVEN** an item's detail is open
- **WHEN** the user reads the header
- **THEN** it shows the item name together with its item type, using the icon and color configured for that item type

#### Scenario: Body shows the item summary

- **GIVEN** an item's detail is open
- **WHEN** the user reads the body
- **THEN** it shows the item summary

#### Scenario: Properties follow the applicable layout and their datatypes

- **GIVEN** an item has configured properties
- **WHEN** the detail is shown
- **THEN** exactly the properties named by the layout that applies to its item type are displayed, in that order, with dates shown as dates, Yes/No values shown as Yes or No, and enumerated values shown as colored chips

#### Scenario: Layout entry omitting an assigned property

- **GIVEN** an item type whose applicable layout entry omits a property that is assigned to that item type
- **WHEN** the detail is shown
- **THEN** that property is not displayed at all, even when the item carries a value for it, because a workspace hides a property from the detail by leaving it out of the entry

#### Scenario: Closing the panel leaves the view unchanged

- **GIVEN** an item's detail is open
- **WHEN** the user closes it
- **THEN** the panel disappears and the underlying view is unchanged

#### Scenario: Item with few or no property values

- **GIVEN** an item that carries values for only some, or none, of the properties its layout names
- **WHEN** the detail is shown
- **THEN** the properties with values are shown and the rest are omitted without leaving gaps or placeholders

#### Scenario: Layout entry listing an unassigned property

- **GIVEN** the configured layout that applies to the item's type (its own entry or the default entry) lists a property not assigned to that type
- **WHEN** the detail is shown
- **THEN** the property is skipped silently — no gap, no placeholder, no error — so one default entry can serve different item types (FR-005)

#### Scenario: Item type with no configured layout entry

- **GIVEN** an item type with neither its own entry nor a configured default entry
- **WHEN** the detail is shown
- **THEN** all its assigned properties appear in their configured order, without the inherent timestamps (FR-005a)

### Requirement: Read an item's node notes and reach their sources

A workspace member reviewing an item SHALL be able to see how it came to be: the chronological entries that make it up and, for any entry, the original document it was extracted from. They expand the node notes list, see each dated node note with its content, and follow a node note's link to open or download the source document — but only for documents they are allowed to see. The interface calls node notes just "notes".

- **FR-008**: The detail MUST show the item's node notes as a list ordered by node note date, most recent first (with a stable, repeatable order for node notes sharing a date), each node note showing its date, its content, and a link to the source document it was extracted from.
- **FR-008a**: The detail MUST list only those node notes whose kind the workspace configuration declares AND marks visible. A note of a kind the configuration marks system-only, or of a kind it does not declare at all, MUST NOT be shown, and MUST NOT be counted in the note count of FR-009 — the count states what the user can actually read. Filtering a note kind out MUST never be an error.
- **FR-009**: The node notes list MUST be collapsed by default and MUST display the count of node notes.
- **FR-010**: A node note's source-document link MUST open or download the source document when activated.
- **FR-011**: Access to a node note's source document MUST be permission-guarded: the document is available only to users allowed to access the corresponding source. A node note without a usable source MUST be shown with a disabled link and the reason. When the server refuses access or the document can't be opened, the panel MUST say so after the user activates the link. The node note itself is displayed in every case.

#### Scenario: Node notes collapsed by default with count

- **GIVEN** an item's detail is open
- **WHEN** the user looks at the node notes section
- **THEN** it is collapsed by default and shows the number of node notes

#### Scenario: Expanding lists dated node notes with source links

- **GIVEN** the node notes section is collapsed
- **WHEN** the user expands it
- **THEN** each node note is listed ordered by date with the most recent first, with its date, its content, and a link to the source document it was extracted from

#### Scenario: Accessible source document opens or downloads

- **GIVEN** a node note whose source document the user is allowed to access
- **WHEN** the user activates its source link
- **THEN** the source document opens or downloads

#### Scenario: Node note without a usable source

- **GIVEN** a node note that carries no usable link to a source document
- **WHEN** the user looks at that node note
- **THEN** the node note is still shown, but its source link is disabled and the reason is explained

#### Scenario: Source document the user may not open

- **GIVEN** a node note whose source document the user isn't allowed to access
- **WHEN** the user activates its source link
- **THEN** the panel says that the user has no access to this document, and the node note stays displayed

#### Scenario: Item with no readable node notes

- **GIVEN** an item with no node notes, or whose every note is of a system-only or undeclared kind (FR-008a)
- **WHEN** the user views and expands the node notes section
- **THEN** the count shown is zero and the expanded section states that there are no notes yet

#### Scenario: Note kind not declared by the configuration

- **GIVEN** a note whose kind the workspace configuration does not declare
- **WHEN** the detail lists the item's node notes
- **THEN** the note is not shown and not counted (FR-008a), because the configuration gives no name for its kind; the item itself is never hidden by this

### Requirement: Explore related items with drill-down and back navigation

A member investigating an item SHALL be able to follow the threads connecting it to other items — the risks tied to a decision, the corrective actions tied to a finding. They see a list of related items, open one to replace the current detail with the related item's detail, keep drilling as far as the connections lead, and step back through the items they came from to return to where they started.

- **FR-012**: The detail MUST show related items, each with its item type icon, name, a truncated summary, the chip of its lifecycle status, and a date. Related items are the items connected to the displayed item in the knowledge graph directly or through one other item, whose item type the workspace configuration declares. The heading MUST show how many are loaded.
- **FR-013**: Selecting a related item MUST replace the panel content with that item's detail (drill-down), without opening an additional panel.
- **FR-014**: The panel MUST provide back navigation through the items previously displayed in it during the current drill-down, returning step by step to the item the user started from. Back history accumulates only from in-panel drill-down: selecting a different item in the underlying view while the panel is open MUST reset the history to that newly selected item as the new origin, and closing the panel MUST discard it.
- **FR-014a**: Back navigation MUST restore the related-items section as the member left it for that item — the filter selection that was applied and the related items that had been loaded — without retrieving them again.

#### Scenario: Related items listed with compact details

- **GIVEN** an item's detail is open and the item has related items
- **WHEN** the user views the related-items section
- **THEN** related items are ordered by last edit date (newest first), each with its item type icon, name, a truncated summary, a status chip, and a date

#### Scenario: Drill-down replaces the panel content

- **GIVEN** the related-items list is shown
- **WHEN** the user selects a related item
- **THEN** the panel content is replaced by that related item's detail (drill-down) without opening a second panel

#### Scenario: Back navigation steps through the history

- **GIVEN** the user has drilled into one or more related items
- **WHEN** they use back navigation
- **THEN** the panel returns to the previously displayed item's detail, step by step, back to the item they started from

#### Scenario: Back navigation restores the related-items section

- **GIVEN** the user applied a related-items filter and loaded further related items, then drilled into one of them
- **WHEN** they navigate back to that item
- **THEN** the related-items section is restored with the same filter selection and the same related items loaded, without retrieving them again

#### Scenario: Different item selected while the panel is open

- **GIVEN** the panel is open, possibly with drill-down history accumulated
- **WHEN** the user selects a different item in the underlying view
- **THEN** the panel switches to the newly selected item, which becomes the new origin, and any drill-down history from the previously displayed item is discarded rather than extended, so back navigation never returns to an item the user did not reach through this panel (FR-014)

#### Scenario: Item with no related items

- **GIVEN** an item with no related items
- **WHEN** the user views the related-items section
- **THEN** it states that there are no related items rather than showing an empty list

#### Scenario: Back navigation ends at the origin

- **GIVEN** the user has drilled in and returned all the way back
- **WHEN** they reach the origin item
- **THEN** back navigation is no longer offered

### Requirement: Reach related items beyond the first page

A member whose item has more neighbours than one page holds SHALL be able to reach them by continuing to read, rather than being told that items are hidden with no way to see them. The list grows in place, in steps of 25, up to a ceiling of 100 items, and it MUST never discard rows the member is already reading in order to load more of them.

- **FR-018**: The related-items section MUST offer a way to load more related items whenever the current list fills the requested page and the ceiling has not been reached. The offer MUST be an operable control — activating it MUST load the next step — and MUST NOT be reachable by scrolling alone, so that a member using a keyboard or a screen reader can reach it.
- **FR-019**: Reaching the end of the related-items list by scrolling MUST load the next step automatically, without requiring the member to activate the control.
- **FR-020**: While a further step is loading, the related items already displayed MUST remain visible and in place; they MUST NOT be replaced by a loading placeholder, and the member's scroll position MUST be preserved across the load.
- **FR-021**: When the ceiling is reached and the list still fills the requested page, the section MUST state that it is showing the first N items and MUST NOT continue to offer loading more. When the list no longer fills the requested page, the section MUST NOT offer loading more, because there is nothing further to load.
- **FR-022**: If loading a further step fails, the related items already displayed MUST remain visible, and the section MUST state that loading more failed and offer to retry. A failed step MUST NOT replace the section with an error state, and MUST NOT be remembered — a later attempt MUST re-request rather than replay the failure.

#### Scenario: Loading more items extends the list

- **GIVEN** an item whose related-items list fills the first page and the ceiling is not reached
- **WHEN** the member activates the load-more control, or scrolls to the end of the list
- **THEN** further related items are loaded and appended to what is shown, and the items already displayed stay in place

#### Scenario: Items already shown survive the load

- **GIVEN** a related-items list with a further step loading
- **WHEN** the member looks at the section while that load is in flight
- **THEN** the previously loaded related items are still displayed and the scroll position is unchanged, with a loading indication shown at the end of the list rather than in place of it

#### Scenario: Load-more is operable without scrolling

- **GIVEN** a related-items list that can load more
- **WHEN** a member navigating by keyboard reaches the end of the list
- **THEN** an operable load-more control is available and activating it loads the next step, so reaching further items never depends on scrolling

#### Scenario: The ceiling is reached

- **GIVEN** a related-items list grown to the ceiling that still fills the requested page
- **WHEN** the member reaches the end of the list
- **THEN** the section states that it is showing the first N related items and no longer offers to load more

#### Scenario: Fewer items than the page holds

- **GIVEN** an item whose related items do not fill the requested page
- **WHEN** the member views the related-items section
- **THEN** no load-more offer is shown, because the list is already complete

#### Scenario: Loading a further step fails

- **GIVEN** a related-items list with items displayed
- **WHEN** loading a further step fails
- **THEN** the displayed items remain visible, the section states that loading more failed and offers to retry, and retrying re-attempts the load rather than replaying the failure

### Requirement: Narrow related items by item type

A member investigating an item SHALL be able to narrow its related items to the item types they care about — the risks behind a decision, the corrective actions behind a finding — and a workspace SHALL be able to configure which types that narrowing starts from, so that the most relevant neighbour types are shown first without the member choosing them every time.

- **FR-023**: The related-items section MUST offer a filter by item type. The filter MUST allow selecting any combination of the offered types, selecting all of them, and clearing the selection, and the currently applied selection MUST be visible without opening the filter.
- **FR-024**: When the workspace configuration declares a default set of related item types for the displayed item's type, the filter MUST start from that set. When it declares none, the filter MUST start showing all item types. The filter offers the item types that the configuration declares.
- **FR-025**: Applying a filter MUST narrow which related items are retrieved, not merely which retrieved items are displayed, so that the loaded list is filled with the selected types rather than filtered down to whatever the unfiltered list happened to contain.
- **FR-026**: The filter MUST offer, for each type, how many related items of that type are present. A count MUST be stated as exact only when the section knows the complete set of related items; otherwise it MUST be presented as a lower bound (`12+`). The section MUST NOT present a count as a workspace-wide total.
- **FR-027**: A filter selection MUST apply for the current panel session only — it MUST NOT persist after the panel is closed, and MUST NOT carry over to a different item, which starts from its own configured default.
- **FR-028**: When a filter is applied and no related items match it, the section MUST say so distinctly from an item that has no related items at all, and MUST offer to clear the filter.
- **FR-029**: If changing the filter fails to retrieve the new list, the section MUST show its error state with a retry, since there is no valid list for the new selection to preserve.

#### Scenario: Filtering narrows the related-items list

- **GIVEN** an item whose related items span several item types
- **WHEN** the member selects a subset of those types in the filter
- **THEN** the related-items list shows only items of the selected types, the applied selection is visible without opening the filter, and the list is filled with the selected types rather than reduced to the subset of an unfiltered list

#### Scenario: Configured default types are pre-selected

- **GIVEN** a workspace configuration declaring a default set of related item types for the displayed item's type
- **WHEN** the member opens that item's detail
- **THEN** the related-items filter starts from the configured set and the list shows only those types

#### Scenario: No configured default shows every type

- **GIVEN** a workspace configuration declaring no default related item types for the displayed item's type and no default entry
- **WHEN** the member opens that item's detail
- **THEN** the filter starts showing all item types and the related-items list is unfiltered

#### Scenario: Counts state what they actually know

- **GIVEN** a related-items filter being opened
- **WHEN** the complete set of related items is known
- **THEN** each type's count is stated exactly; and when it is not known, each count is presented as a lower bound, such as `12+`

#### Scenario: Clearing the filter restores every type

- **GIVEN** a related-items list with a filter applied
- **WHEN** the member clears the filter
- **THEN** items of every declared item type are shown again and the list is retrieved without the narrowing

#### Scenario: The filter matches nothing

- **GIVEN** an item that has related items
- **WHEN** the applied filter matches none of them
- **THEN** the section states that no related items match the filter — distinctly from stating that the item has no related items — and offers to clear the filter

#### Scenario: Related item of an undeclared item type

- **GIVEN** a related item that carries no item type, or one the configuration doesn't declare
- **WHEN** the member views the related-items section, with or without a filter
- **THEN** that item is not listed, and the filter offers no option that would claim to include it

#### Scenario: Configured default names a type with no related items

- **GIVEN** a configured default set naming an item type that has no related items for this item
- **WHEN** the member opens the filter
- **THEN** that type is still offered as a selected option, so the member can deselect it, rather than being applied invisibly

#### Scenario: Changing the filter fails

- **GIVEN** a related-items list with items displayed
- **WHEN** changing the filter fails to retrieve the new list
- **THEN** the section shows its error state with a retry, and retrying re-attempts the retrieval

#### Scenario: Filter selection does not outlive the panel session

- **GIVEN** a member who applied a filter and then closed the panel
- **WHEN** they open the same item's detail again
- **THEN** the filter starts from the configured default again, not from the selection they last applied

### Requirement: Unresolvable items and unconfigured data never break the panel

- **FR-015**: When an item cannot be resolved or the user has no access to it, the panel MUST show an explanatory message in place of the detail. When loading fails, it MUST say so and offer to retry.
- **FR-016**: When an item's item type, or a property or status value, is not covered by the workspace configuration, the detail MUST render it with a generic fallback presentation rather than failing. An item of an undeclared item type is shown with its name, summary and notes and without properties, because the configuration assigns none to it. An unconfigured status value — or an item carrying no status value at all — MUST be treated as open (active), never closed.

#### Scenario: Unresolvable or inaccessible item

- **WHEN** an item cannot be resolved (unknown reference) or the user has no access to it
- **THEN** the panel shows an explanatory message in place of the detail rather than an empty or broken panel

#### Scenario: Unconfigured item type or property value

- **GIVEN** an item whose item type is not covered by the workspace configuration, or a property or status value not covered by it
- **WHEN** the detail is shown
- **THEN** it is rendered with a generic fallback presentation (a neutral icon and color, the raw value as plain text) rather than an error, and an unconfigured status value — or an item carrying no status value at all — is treated as open (active), never closed

### Requirement: The detail is read-only

The detail SHALL be read-only: it offers no way to edit the item.

- **FR-017**: The detail MUST NOT offer editing of the item or its notes.

#### Scenario: No editing offered from the detail

- **GIVEN** an item's detail is open
- **WHEN** the user looks for a way to edit the item
- **THEN** no editing capability is offered — the detail is read-only
