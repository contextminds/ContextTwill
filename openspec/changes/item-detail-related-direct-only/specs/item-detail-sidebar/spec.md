## MODIFIED Requirements

### Requirement: Explore related items with drill-down and back navigation

A member investigating an item SHALL be able to follow the threads connecting it to other items — the risks tied to a decision, the corrective actions tied to a finding. They see a list of the items directly connected to it, open one to replace the current detail with the related item's detail, keep drilling as far as the connections lead, and step back through the items they came from to return to where they started.

- **FR-012**: The detail MUST show related items, each with its item type icon, name, a truncated summary, the chip of its lifecycle status, and a date. The heading MUST show how many are loaded.
- **FR-012a**: Related items are the items directly connected to the displayed item in the knowledge graph, whose item type the workspace configuration declares. An item connected only through another item, or only in the same graph, is not a related item. The section MUST NOT show it, and MUST NOT count it in the list, in the filter by item type, or when it decides whether there are more items to load.
- **FR-013**: Selecting a related item MUST replace the panel content with that item's detail (drill-down), without opening an additional panel.
- **FR-014**: The panel MUST provide back navigation through the items previously displayed in it during the current drill-down, returning step by step to the item the user started from. Back history accumulates only from in-panel drill-down: selecting a different item in the underlying view while the panel is open MUST reset the history to that newly selected item as the new origin, and closing the panel MUST discard it.
- **FR-014a**: Back navigation MUST restore the related-items section as the member left it for that item — the filter selection that was applied and the related items that had been loaded — without retrieving them again.

#### Scenario: Related items listed with compact details

- **GIVEN** an item's detail is open and the item has related items
- **WHEN** the user views the related-items section
- **THEN** related items are ordered by last edit date (newest first), each with its item type icon, name, a truncated summary, a status chip, and a date

#### Scenario: Only direct neighbours are listed

- **GIVEN** an item directly connected to the items A and B, and an item C that is connected only to B
- **WHEN** the user views the related-items section
- **THEN** A and B are listed, and C is neither listed nor counted

#### Scenario: Indirect neighbours don't fill the list

- **GIVEN** an item with 10 direct neighbours and 40 items that are connected only through them
- **WHEN** the user views the related-items section
- **THEN** the 10 direct neighbours are shown, and loading more is not offered

#### Scenario: The filter counts direct neighbours

- **GIVEN** an item with 3 directly connected risks and 12 risks that are connected only through other items
- **WHEN** the user opens the filter by item type
- **THEN** the count of risks is 3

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

#### Scenario: Item with indirect neighbours only

- **GIVEN** an item without direct neighbours whose graph contains other items
- **WHEN** the user views the related-items section
- **THEN** it states that there are no related items

#### Scenario: Back navigation ends at the origin

- **GIVEN** the user has drilled in and returned all the way back
- **WHEN** they reach the origin item
- **THEN** back navigation is no longer offered
