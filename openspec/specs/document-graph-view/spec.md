# Document Graph View Specification

## Purpose

A page that draws what was extracted from one document, its items and the relationships between them, and gives access to the raw data of each item. It helps to judge an extraction and to find out why an item or a relationship is missing.

## Requirements

### Requirement: A document's extracted graph has its own page

A workspace member SHALL be able to open a page showing the graph extracted from one document — the items the document contributed and the relationships between them — reached from the document's detail in the library and directly by its own address, so that a link to it can be shared in a bug report and the picture can be inspected without leaving the workspace environment.

- **FR-001**: The product MUST provide a page for a document's extracted graph at its own address within the workspace environment, reachable from the document's detail in the library ([document-library-folders](../document-library-folders/spec.md)) and by opening that address directly; the workspace stays selected and the page is titled like every other workspace page.
- **FR-002**: The page MUST show the document's name and a way back to the library.
- **FR-003**: The page MUST read the document's graph content once per visit and MUST NOT modify it; selecting, filtering, or revealing items on the page MUST NOT re-read the content.

#### Scenario: Opened from the document's detail

- **GIVEN** a member viewing a document's metadata in the library
- **WHEN** they choose to browse the document's extracted data
- **THEN** the page for that document's extracted graph opens, titled and placed within the same workspace, showing the document's name and a way back to the library

#### Scenario: Opened directly by address

- **GIVEN** a member who can access a document
- **WHEN** they open the page's address directly, for example from a link in a bug report
- **THEN** the same page opens with the document's extracted graph, with no prior visit to the library required

#### Scenario: Exploring never re-reads the graph

- **GIVEN** the page has loaded a document's graph
- **WHEN** the member selects nodes, changes the legend emphasis, or reveals hidden items
- **THEN** the graph content is not read again

### Requirement: Items and relationships are drawn from the graph content by fixed mapping rules

The page SHALL draw exactly what the graph content holds — one node per item, one edge per
relationship — presented through the workspace's own item-type configuration, with no special
treatment of any particular item type, so that the picture is a faithful, domain-neutral
rendering of the extraction.

- **FR-004**: Every item node in the graph content MUST be drawn as a node labeled with the
  item's name, falling back to a readable form of its identifier when it has no name, and
  presented with the icon and color the workspace configuration declares for its item type
  ([domain-ui-configuration](../domain-ui-configuration/spec.md)); an item type the configuration does not declare MUST use
  the generic fallback presentation, and no item-type token MAY be treated specially.
- **FR-005**: Every named relationship between two item nodes of the graph MUST be drawn exactly
  once as a directed edge labeled with the relationship's name, however many encodings of that
  relationship the graph content carries; an unnamed relationship MUST be drawn as an unlabeled
  directed edge.
- **FR-006**: A relationship record whose source or target is not an item node of this graph MUST
  NOT be drawn, and the number of such records MUST be reported on the page so that a member
  debugging the extraction can see they exist.
- **FR-007**: Notes, relationship records, type and tag definitions, attachments, and the graph's
  own record MUST NOT be drawn as nodes.
- **FR-031**: A name longer than 24 characters MUST be shortened in the picture to keep it readable;
  the node MUST then make the whole name available on hovering the node — anywhere on it, not only
  over the drawn label — without opening a panel and without navigating away.

#### Scenario: Node presented through the item-type configuration

- **GIVEN** an item node whose item type the workspace configuration declares with an icon and a
  color
- **WHEN** the graph is drawn
- **THEN** the node shows that icon and color together with the item's name

#### Scenario: Undeclared item type falls back

- **GIVEN** an item node whose item type the workspace configuration does not declare
- **WHEN** the graph is drawn
- **THEN** the node is drawn with the generic fallback icon and color and is otherwise treated
  like every other node

#### Scenario: A relationship encoded more than once is drawn once

- **GIVEN** a relationship between two items that the graph content carries both as a
  relationship record and as a direct link
- **WHEN** the graph is drawn
- **THEN** exactly one edge connects the two nodes, labeled with the relationship's name

#### Scenario: Dangling relationship records are counted, not drawn

- **GIVEN** graph content containing a relationship record whose target is not an item node of
  this graph
- **WHEN** the graph is drawn
- **THEN** no edge is drawn for it and the page reports the number of such records

#### Scenario: Notes and definitions are not nodes

- **GIVEN** graph content containing notes attached to items, relationship records, and type
  definitions
- **WHEN** the graph is drawn
- **THEN** only the item nodes appear as nodes; the notes, records, and definitions do not

#### Scenario: The whole name on hover

- **GIVEN** a node whose name is too long to be drawn in full, so its label is shortened
- **WHEN** the member rests the pointer on the node — over its symbol as readily as over its
  drawn label
- **THEN** the whole name is shown, and the picture is otherwise unchanged

### Requirement: The picture is laid out automatically and can be explored

The page SHALL lay the graph out by itself and let the member move around it — pan, zoom, fit,
drag, and emphasize by item type — so that a graph of dozens of nodes can be read without any
stored layout. A node the member has placed by hand SHALL stay where they put it until they
release it back to the layout.

- **FR-008**: The product MUST lay the graph out automatically, needing no stored positions, and
  MUST fit the whole graph to the visible area when the page opens.
- **FR-009**: The member MUST be able to pan and zoom the picture, fit the whole graph to the
  visible area on demand, and drag a node to a new position; a dragged node MUST stay where it
  was dropped.
- **FR-010**: The page MUST show a legend listing the item types present in the graph with the
  number of nodes of each; choosing an entry MUST emphasize that type's nodes and de-emphasize
  the others, and choosing it again MUST restore full emphasis. Nodes without an item type
  have an entry too, which can't be chosen.
- **FR-011**: The product MUST keep relationship labels legible: below a zoom level at which they
  would overlap illegibly it MUST hide them, and above that level it MUST show them.
- **FR-033**: A node that is not drawn MUST NOT influence where the drawn nodes sit. Whenever the
  drawn set changes — a node hidden, a node restored, hidden items revealed or withdrawn — the
  nodes that remain MUST be allowed to settle into the arrangement they would have without the
  ones that left, so that hiding a node connected to everything actually opens the picture up
  rather than only removing one symbol from it. A node the member has placed by dragging MUST
  keep the position they gave it, and the settling MUST NOT change the pan or zoom of the view.
- **FR-034**: The member MUST be able to release a node they have placed, returning it to the
  automatic layout: the node MUST then take the position the layout gives it and MUST settle with
  the picture from then on, exactly like a node that was never dragged. The release MUST be
  offered only for a node that is currently held in place by the member, because on any other
  node it would have no observable effect.

#### Scenario: Graph fitted on open

- **GIVEN** a document with an extracted graph
- **WHEN** its page opens
- **THEN** the whole graph is laid out and visible within the page area without any manual
  adjustment

#### Scenario: Dragged node stays put

- **GIVEN** the graph is drawn
- **WHEN** the member drags a node to a new position and releases it
- **THEN** the node remains at the new position while the rest of the picture settles around it

#### Scenario: Legend emphasizes one item type

- **GIVEN** the legend lists the item types present with their counts
- **WHEN** the member chooses one entry
- **THEN** nodes of that type keep full emphasis and every other node is de-emphasized; choosing
  the entry again restores full emphasis everywhere

#### Scenario: Relationship labels follow the zoom level

- **GIVEN** the graph is drawn
- **WHEN** the member zooms far enough out that labels would overlap illegibly
- **THEN** relationship labels are hidden, and they reappear when the member zooms back in

#### Scenario: Releasing a node back to the layout

- **GIVEN** a node the member has dragged to a position of their own choosing
- **WHEN** they release it back to the automatic layout
- **THEN** the node moves to where the layout puts it, settles together with the rest of the
  picture, and from then on moves with it like any node that was never dragged

#### Scenario: A node that was never placed offers no release

- **GIVEN** a node the member has not dragged
- **WHEN** they open that node's actions
- **THEN** no release is offered, because the node is already part of the automatic layout

### Requirement: Hidden-by-system items are withheld until revealed

Items and relationships that the graph content marks as hidden from end users, together with
nodes the member hides while reading the picture, SHALL stay out of the picture by default, and
SHALL be revealable in a visibly distinct style, so that the normal view stays clean while a
member debugging the extraction can still see everything the graph holds.

- **FR-012**: Nodes the graph content marks as hidden-by-system, and relationships whose record
  is so marked, MUST NOT be drawn by default.
- **FR-013**: The page MUST offer a control, showing the number of hidden nodes and relationships, that reveals
  them in a visibly distinct, de-emphasized style; relationships touching a hidden node MUST
  disappear and reappear together with it. The control MUST be present even when nothing is
  hidden, disabled and showing zero, so that its absence is never mistaken for missing data.
- **FR-027**: A member MUST be able to hide any node that is currently drawn, and to restore a
  node they have hidden. A node the member has hidden MUST be treated in every respect as a
  hidden item — withheld from the picture by default, revealed by the control of FR-013 in the
  same visibly distinct style, counted by that control, excluded from the item-type counts the
  legend shows, and, while not revealed, excluded from the neighborhood a selection highlights — and the
  relationships touching it MUST be withheld and revealed together with it.
- **FR-028**: Hiding by the member MUST apply to the current visit only: it MUST NOT be stored,
  MUST NOT be sent to the backend, and MUST NOT survive reloading the page or leaving the page
  and returning to it. Hiding or restoring a node MUST NOT re-read the graph content and MUST
  NOT alter it.
- **FR-029**: Hiding the node that is currently selected MUST deselect it, closing its item
  detail.

#### Scenario: Hidden items are not drawn by default

- **GIVEN** graph content containing a node marked hidden-by-system and a relationship whose
  record is marked hidden
- **WHEN** the page opens
- **THEN** neither is drawn, and the reveal control shows their number

#### Scenario: Revealing hidden items

- **GIVEN** hidden items exist in the graph content
- **WHEN** the member turns the reveal control on
- **THEN** the hidden nodes and relationships appear in a visibly distinct, de-emphasized style,
  and turning the control off withdraws them again

#### Scenario: Nothing hidden

- **GIVEN** graph content with no hidden items
- **WHEN** the page opens
- **THEN** the reveal control is present, disabled, and shows zero

#### Scenario: Hiding a node withdraws it and its relationships

- **GIVEN** a drawn node connected to several other nodes, with hidden items not revealed
- **WHEN** the member hides that node
- **THEN** the node and every relationship touching it leave the picture, and the reveal
  control's number grows to include what was withdrawn

#### Scenario: The picture opens up once a hub node is hidden

- **GIVEN** a node connected to nearly every other node, holding them clustered around it
- **WHEN** the member hides it
- **THEN** the remaining nodes settle into the arrangement they would have had without it, in
  one step rather than as an animation the member has to wait through, and the view stays at the
  pan and zoom the member had set

#### Scenario: A node the member placed keeps its position

- **GIVEN** the member has dragged a node to a chosen position
- **WHEN** they hide another node and the rest of the picture settles
- **THEN** the node they placed is still exactly where they put it

#### Scenario: A hidden node is revealed by the same control

- **GIVEN** a node the member has hidden
- **WHEN** the member turns the reveal control on
- **THEN** the node and its relationships reappear in the same visibly distinct, de-emphasized
  style as any other hidden item, and turning the control off withdraws them again

#### Scenario: Restoring a node the member hid

- **GIVEN** a node the member has hidden, revealed by the reveal control
- **WHEN** the member restores it
- **THEN** the node and its relationships are drawn normally again, no longer de-emphasized, and
  the reveal control's number falls accordingly

#### Scenario: Hiding while hidden items are revealed

- **GIVEN** the reveal control is on, so hidden items are drawn de-emphasized
- **WHEN** the member hides a node
- **THEN** the node stays drawn and becomes de-emphasized like every other hidden item, and it
  leaves the picture as soon as the reveal control is turned off

#### Scenario: Hiding the selected node closes its detail

- **GIVEN** a node is selected and its item detail is open
- **WHEN** the member hides that node
- **THEN** the node is deselected, the item detail closes, and the rest of the picture returns to
  full emphasis

#### Scenario: Hiding does not outlive the visit

- **GIVEN** the member has hidden several nodes
- **WHEN** they reload the page, or leave it and open it again
- **THEN** every node is drawn again as the graph content describes it, and only the items the
  graph content itself marks hidden remain withheld

### Requirement: Selecting a node opens the item detail and highlights its neighborhood

Selecting a node SHALL do what selecting the same item anywhere else in the product does — open the item-detail panel beside the picture — and SHALL additionally emphasize the node's direct neighborhood, so that the member can read what the knowledge base knows about the item while seeing what this document connected it to.

- **FR-014**: Selecting a node MUST open the standard item-detail panel for that item over the trailing edge of the page, exactly as selecting the item elsewhere does ([item-detail-sidebar](../item-detail-sidebar/spec.md)), without navigating away and without re-reading the graph.
- **FR-015**: While a node is selected, the product MUST keep that node, its directly connected nodes, and the edges between them at full emphasis and de-emphasize everything else; deselecting MUST restore full emphasis. The neighborhood MUST be computed over the relationships currently drawn, so hidden relationships count only when revealed.
- **FR-016**: Keyboard focus on a node without selection MUST NOT change emphasis; closing the item-detail panel MUST deselect the node.

#### Scenario: Selection opens the item detail

- **GIVEN** the graph is drawn
- **WHEN** the member selects a node
- **THEN** the item-detail panel for that item opens over the trailing edge of the page, and the picture behind it stays in place and interactive

#### Scenario: Selection highlights the neighborhood

- **GIVEN** a node with several direct connections
- **WHEN** the member selects it
- **THEN** the node, its directly connected nodes, and the edges between them keep full emphasis while every other node and edge is de-emphasized

#### Scenario: Closing the panel deselects

- **GIVEN** a node is selected and its item detail is open
- **WHEN** the member closes the panel
- **THEN** the node is deselected and the whole picture returns to full emphasis

#### Scenario: Focus alone does not highlight

- **GIVEN** the graph is drawn
- **WHEN** the member moves keyboard focus across nodes without selecting one
- **THEN** the focused node shows a focus indicator and no node or edge changes emphasis

### Requirement: A node's raw data is available on demand

Every node SHALL offer, on demand, exactly what the graph content holds for it — its own record
and the records that belong to it — both for reading in place and for download, because the
item-detail panel shows the knowledge base's aggregate across all documents while debugging an
extraction needs this document's data, unmodified. The same menu SHALL carry the node's
visibility action and, where it applies, its release back to the automatic layout.

- **FR-017**: Every node MUST offer a menu of node actions, reachable by pointer (secondary
  click), by touch (long press), and by keyboard from the focused node, containing at least
  "show raw data", "download raw data", the visibility action of FR-030, and — for a node the
  member is currently holding in place — the release action of FR-034.
- **FR-018**: Showing raw data MUST present the node's own record from the graph content together
  with the records that belong to it — its notes and its relationship records — unmodified and in
  the form the backend delivered, in a dismissable panel anchored near the node that stays open
  until dismissed by its close button, by Escape or by a click outside it, and whose content can be copied; it MUST NOT be a display that disappears when
  the pointer moves.
- **FR-019**: Downloading raw data MUST deliver the same content as a JSON-LD document in a new
  browser tab; when the browser prevents the tab from opening, the product MUST say so rather
  than fail silently.
- **FR-030**: The menu's visibility action MUST name what it will do to the node it was opened
  on: it MUST offer to hide a node that is drawn normally, and to restore a node the member has
  hidden. On a node the graph content itself marks hidden, the menu MUST omit the action
  entirely, because the reveal control of FR-013 already governs that node and hiding it again
  would have no observable effect. Whether the action is offered MUST NOT change how the menu is
  reached, nor the presence of the raw-data actions.
- **FR-032**: When choosing the visibility action removes from the picture the very node the menu
  was opened on, keyboard focus MUST move to the control that reveals hidden items rather than
  being lost, so that a member working by keyboard is left on the control that governs where the
  node went. In every other case the menu MUST return focus to the node it was opened on, as
  FR-025 requires.

#### Scenario: Menu reached by secondary click

- **GIVEN** the graph is drawn
- **WHEN** the member secondary-clicks a node
- **THEN** a menu opens at the pointer offering "show raw data" and "download raw data"

#### Scenario: Menu reached by keyboard

- **GIVEN** a node has keyboard focus
- **WHEN** the member presses the keyboard's context-menu shortcut
- **THEN** the same menu opens anchored at the node, with its first action focused, and
  dismissing it returns focus to the node

#### Scenario: Raw data shown in place

- **GIVEN** the node menu is open
- **WHEN** the member chooses "show raw data"
- **THEN** a panel anchored near the node shows the node's own record and the records belonging
  to it, exactly as delivered by the backend, with a copy action, and it stays open until the
  member dismisses it

#### Scenario: Raw data downloaded

- **GIVEN** the node menu is open
- **WHEN** the member chooses "download raw data"
- **THEN** a new browser tab opens holding the same content as a JSON-LD document

#### Scenario: Browser blocks the new tab

- **GIVEN** the browser prevents new tabs from opening
- **WHEN** the member chooses "download raw data"
- **THEN** the product states that the tab could not be opened rather than appearing to succeed

#### Scenario: The menu names the visibility action for the node it was opened on

- **GIVEN** the graph is drawn with hidden items revealed
- **WHEN** the member opens the menu on a node drawn normally, then on a node they have hidden
- **THEN** the first menu offers to hide that node and the second offers to restore that node,
  each alongside the two raw-data actions

#### Scenario: The menu offers the release only on a node being held

- **GIVEN** the member has dragged one node to a position of their own and left another untouched
- **WHEN** they open the menu on each in turn
- **THEN** the dragged node's menu offers to release it back to the layout and the untouched
  node's menu does not, both alongside the actions every node's menu carries

#### Scenario: Focus after the node it came from is gone

- **GIVEN** a member working by keyboard has opened the menu on a node, with hidden items not
  revealed
- **WHEN** they choose to hide that node, and the node leaves the picture
- **THEN** focus lands on the control that reveals hidden items, whose stated number now includes
  what was just hidden, rather than being lost from the page

#### Scenario: No visibility action on a node the graph content hides

- **GIVEN** hidden items are revealed, so a node the graph content marks hidden is drawn
- **WHEN** the member opens the menu on that node
- **THEN** the menu offers the raw-data actions and no visibility action, and it is reached
  exactly as any other node's menu is

### Requirement: Every page state is explicit and truthful

The page SHALL name its situation plainly — loading, nothing extracted, no access, not found, or failed — and SHALL never present an empty or partial picture as if it were the document's graph.

- **FR-021**: The page MUST show distinguishable states for loading, for a document whose graph holds no items yet, for a document the member may not read, for a document that does not exist, and for any other failure, the last naming the reason; none of these MAY be shown as an empty picture.
- **FR-022**: A refusal by the backend to deliver a document's graph MUST be shown as a refusal and MUST NOT be treated as an expired session; an expired session MUST be handled as [auth-account-access](../auth-account-access/spec.md) defines.
- **FR-023**: A graph with more than 400 nodes MUST still be drawn in full, with a notice that layout may take longer; the product MUST NOT truncate the graph.

#### Scenario: Nothing extracted yet

- **GIVEN** a document whose graph holds no items, for example one still being processed or one whose processing failed
- **WHEN** its page opens
- **THEN** the page states that nothing has been extracted for this document rather than showing an empty picture

#### Scenario: Document the member may not read

- **GIVEN** a document whose graph the backend refuses to deliver to this member
- **WHEN** its page opens
- **THEN** the page states that the member has no access to this document's data, and the member remains signed in

#### Scenario: Document that does not exist

- **GIVEN** an address naming a document that does not exist
- **WHEN** it is opened
- **THEN** the page states that the document was not found

#### Scenario: Large graph

- **GIVEN** a document whose graph has more than 400 nodes
- **WHEN** its page opens
- **THEN** the whole graph is drawn, accompanied by a notice that layout may take longer

### Requirement: The view honors the workspace's feature switch

The page SHALL respect the workspace configuration's decision whether the document graph view is offered, so that a workspace can turn the surface off and a link that reaches the page anyway explains itself.

- **FR-024**: When the workspace configuration resolves the document graph view as off ([domain-ui-configuration](../domain-ui-configuration/spec.md)), the page MUST present an explicit state saying the view is turned off in this workspace instead of the graph, and MUST NOT read the graph content; when it resolves as on, the page MUST behave as this capability specifies.

#### Scenario: View turned off in the workspace

- **GIVEN** a workspace whose configuration turns the document graph view off
- **WHEN** a member opens a document's graph page by its address
- **THEN** the page states that the view is turned off in this workspace and shows no graph

#### Scenario: View on or unspecified

- **GIVEN** a workspace whose configuration turns the document graph view on or does not mention it
- **WHEN** a member opens a document's graph page
- **THEN** the document's extracted graph is shown

### Requirement: Accessible, localized, and themed like the rest of the product

The page SHALL be usable by keyboard and assistive technology, SHALL speak the application language, and SHALL follow the product's light and dark themes, like every other workspace page.

- **FR-025**: Every node MUST be reachable and selectable by keyboard and MUST expose an accessible name composed of its label and its item-type name; every control on the page MUST be operable by keyboard; the node menu and the raw-data panel MUST return focus to where it came from when dismissed.
- **FR-026**: Every text the page shows MUST come from the application-language catalog in both supported languages, except item names, relationship names, and item-type names, which come from the graph content and the workspace configuration; the page MUST render correctly in both the light and the dark theme using the product's theme tokens, the configured item-type color being the only color taken from the workspace configuration.

#### Scenario: Keyboard traversal

- **GIVEN** the graph is drawn
- **WHEN** a member moves through the page by keyboard alone
- **THEN** every node and every control can be reached and activated, each node announces its name and item type, and dismissing the node menu or the raw-data panel returns focus to the node it came from

#### Scenario: Both themes and both languages

- **GIVEN** the page is open
- **WHEN** the member switches between the light and dark themes and between the application languages
- **THEN** every part of the page remains legible and every text the page owns follows the chosen language
