# Spec Delta

## MODIFIED Requirements

### Requirement: createdAt serves ordering only
`dc:created` (the inherent timestamp `createdAt`) SHALL serve ordering only in the workspace templates shipped in `customizations/`: they MUST NOT name `createdAt` in `cardLayout.datePropertyId` or `itemDetail.propertyOrder`, where they use `itemDate` or another declared date. Views that list the newest items first SHALL order by `createdAt desc`, which follows the date the item is about. `itemDate` MUST NOT be used in `orderBy`, because its values have mixed shapes and don't sort.

#### Scenario: Card shows itemDate, sorts by createdAt
- **WHEN** a dashboard view renders items with `orderBy: createdAt desc` and `cardLayout.datePropertyId: itemDate`
- **THEN** items are ordered by the date they are about, while each card displays its itemDate value as precisely as it is known

#### Scenario: An old decision appears at its own date
- **WHEN** a document containing a 2019 decision is uploaded in 2026
- **THEN** the decision appears at its 2019 position in newest-first lists and its card shows "2019", not an upload date

### Requirement: Shipped templates declare the date properties
Every workspace template in `customizations/` SHALL declare `itemDate` and `itemEnteredKB` as node properties with `role: dateTime`, datatype `string`, and English and Czech labels, and SHALL assign both to every item type. The templates MUST pass `validate-customization.py`.

#### Scenario: Validation passes
- **WHEN** `python3 twill-apache/lifecycle/validate-customization.py customizations` runs
- **THEN** it reports every type as OK
