# Item Date Display Specification

## Purpose

How item dates are shown: never more precisely than they are known, and without exposing internal timestamps. Where the dates come from is described in [docs/contracts/entity-dates.md](../../../docs/contracts/entity-dates.md).

## Requirements

### Requirement: Precision-honest date rendering
The frontend SHALL render an `itemDate`/`itemEnteredKB` property value of shape `YYYY-MM-DD` using the locale date formatter (e.g. `11. 6. 2024` in Czech, `Jun 11, 2024` in English) wherever the property is displayed (cards, table cells, item detail). Values of shape `YYYY-MM`, `YYYY-Qn`, and `YYYY` SHALL render verbatim. The frontend MUST NOT expand a partial date into a fabricated exact date. The same rule applies to every other property with the role `dateTime`. Such a property can hold free text (`within 24 hours`), which SHALL be shown as it is and never hidden.

#### Scenario: Exact date is localized
- **WHEN** a card's date property value is "2024-06-11" and the UI locale is cs
- **THEN** the card shows "11. 6. 2024"

#### Scenario: Free text in a date property
- **WHEN** an item's `dueDate` value is "within 24 hours"
- **THEN** the card, the table and the item detail show that text

#### Scenario: Quarter stays a quarter
- **WHEN** an item's itemDate value is "2024-Q2"
- **THEN** every surface shows the text "2024-Q2", never a specific day in that quarter

### Requirement: createdAt serves ordering only
`dc:created` (the inherent timestamp `createdAt`) SHALL serve ordering only in the workspace templates shipped in `twill-apache/lifecycle/`: they MUST NOT name `createdAt` in `cardLayout.datePropertyId` or `itemDetail.propertyOrder`, where they use `itemDate` or another declared date. Views that list the newest items first SHALL order by `createdAt desc`, which follows the date the item is about. `itemDate` MUST NOT be used in `orderBy`, because its values have mixed shapes and don't sort.

#### Scenario: Card shows itemDate, sorts by createdAt
- **WHEN** a dashboard view renders items with `orderBy: createdAt desc` and `cardLayout.datePropertyId: itemDate`
- **THEN** items are ordered by the date they are about, while each card displays its itemDate value as precisely as it is known

#### Scenario: An old decision appears at its own date
- **WHEN** a document containing a 2019 decision is uploaded in 2026
- **THEN** the decision appears at its 2019 position in newest-first lists and its card shows "2019", not an upload date

### Requirement: Shipped templates declare the date properties
Every workspace template in `twill-apache/lifecycle/` SHALL declare `itemDate` and `itemEnteredKB` as node properties with `role: dateTime`, datatype `string`, and English and Czech labels, and SHALL assign both to every item type. The templates MUST pass `validate-customization.py`.

#### Scenario: Validation passes
- **WHEN** `python3 twill-apache/lifecycle/validate-customization.py twill-apache/lifecycle/*.customization.json` runs
- **THEN** it reports every file as OK

### Requirement: The origin of a date is not shown
Cards, tables and the item detail SHALL show the date value alone. They MUST NOT fail or show a placeholder because the metadata that records where the date came from is present or missing.

#### Scenario: Metadata absent
- **WHEN** the backend returns an `itemDate` status without metadata
- **THEN** the item shows its date normally

#### Scenario: Metadata present
- **WHEN** the backend returns an `itemDate` status whose metadata contains `dateSource: "extractedFromText"`
- **THEN** the item shows the same date, without a note about its origin
