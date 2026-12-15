# Document Library and Folders Specification

## Purpose

The document library: browse a folder tree with team-based permissions and, within a folder, list, search, sort, inspect, move and delete documents.

## Requirements

### Requirement: Browse the permitted folder tree and its documents

A workspace member who opens the document library SHALL see the folders they are allowed to access, arranged as a tree that mirrors how the workspace is organized, with the number of documents next to each folder name so they can judge where to look before opening anything. Opening a folder SHALL show the list of documents inside it, each with its name and creation date. Two special folders SHALL always be present: an "All" folder that gathers every document the member can access across the workspace, and an "Unassigned" folder that gathers documents that belong to no folder.

- **FR-001**: The document library MUST present the workspace's folders as a tree, showing only the folders the member is permitted to access — the workspace owner and workspace admins see every folder, and every other member sees a folder only when a team they belong to is assigned to it — and MUST follow the parent/child tree structure.
- **FR-002**: The library MUST display, next to each folder name in the tree, the number of documents directly in that folder, without its subfolders.
- **FR-003**: A member MUST be able to open any folder they can see and view the list of documents in that folder.
- **FR-004**: Each document in a folder's list MUST show at least its name and creation date, together with the actions available to the member for that document.
- **FR-005**: The library MUST provide a special, immutable "Unassigned" folder that lists all documents the member can access that are not assigned to any folder.
- **FR-006**: The library MUST provide a special "All" folder that lists all documents in the workspace the member can access, regardless of folder assignment.

#### Scenario: Folder tree with per-folder counts

- **GIVEN** a workspace with folders nested into a tree and documents assigned to some of them
- **WHEN** the member opens the document library
- **THEN** the folders the member is allowed to access are shown following the tree structure, each with its name and the number of documents it contains

#### Scenario: Opening a folder lists its documents

- **GIVEN** the folder tree is displayed
- **WHEN** the member opens a folder
- **THEN** the member sees the list of documents in that folder, each showing at least the document name and creation date

#### Scenario: All folder shows every accessible document

- **GIVEN** the folder tree is displayed
- **WHEN** the member opens the "All" folder
- **THEN** the member sees every document in the workspace they are allowed to access, regardless of folder assignment

#### Scenario: Unassigned folder shows unassigned documents

- **GIVEN** documents exist that are not assigned to any folder
- **WHEN** the member opens the "Unassigned" folder
- **THEN** the member sees exactly those unassigned documents they are allowed to access, and the "Unassigned" folder cannot be renamed or deleted

#### Scenario: Inaccessible folders are hidden

- **GIVEN** a folder the member is not permitted to access
- **WHEN** the folder tree is shown
- **THEN** that folder and its documents are not shown to the member

#### Scenario: Empty folder

- **GIVEN** a folder that contains no documents
- **WHEN** the folder tree is shown and the member opens the folder
- **THEN** the folder is still shown in the tree with a count of zero, and opening it shows an explicit empty state rather than a blank page

#### Scenario: No documents in the whole workspace

- **GIVEN** the member can access no documents at all
- **WHEN** the member opens the "All" folder
- **THEN** the "All" folder shows an explicit empty state

### Requirement: The Documents page works on desktop and mobile

The document list SHALL have a header with the folder's name, a search field, a selection control, a Name column, a Created column, and actions for each document. It MUST NOT show a Tags column or tag filters. The actions of a document SHALL include Open in new tab and Copy link, which use the same stable URL. For a real folder, the header SHALL offer Rename, Permissions and Delete to the workspace owner and workspace admins only. The page SHALL offer the same functions on desktop and mobile and in the light and dark theme.

#### Scenario: Administrator sees the folder controls

- **WHEN** a workspace owner or workspace admin opens a real folder
- **THEN** the header shows Rename, Permissions and Delete
- **AND** the document list stays visible below the header

#### Scenario: Member does not see the folder controls

- **WHEN** a member who is not a workspace owner or workspace admin opens a real folder
- **THEN** Rename, Permissions and Delete for the folder are absent
- **AND** a document's actions are shown only when the member is allowed to use them

#### Scenario: Permissions opens above the list

- **WHEN** a workspace owner or workspace admin opens Permissions for a real folder
- **THEN** the permission editor opens in the context of the folder
- **AND** the document list stays visible

#### Scenario: Rename changes only the name

- **WHEN** a workspace owner or workspace admin opens Rename for a real folder
- **THEN** a name input with a confirm and a cancel control is shown
- **AND** no parent-folder selector is offered

#### Scenario: Mobile layout

- **WHEN** the Documents page is shown on a small screen
- **THEN** the folder tree opens in a drawer and document details fill the screen
- **AND** every control can be used by touch, and the content scrolls without being cut off

### Requirement: Use the effective graph role as the document-action authority

Every graph accessible to a user SHALL carry exactly one effective `GraphRole`: `viewer`, `contentEditor`, or `metadataEditor`. When more than one rule applies, the system MUST return the strongest applicable role in the order `metadataEditor` over `contentEditor` over `viewer`. A graph is the stored form of a document. Its owner SHALL be a `metadataEditor`. When the graph belongs to a workspace, the workspace owner and workspace admins SHALL also be `metadataEditor`s. A user explicitly assigned as an editor of the graph SHALL be a `contentEditor`; a workspace member SHALL also be a `contentEditor` for a graph assigned to a folder when the member belongs to a team with `canAdd` permission on that folder. A user explicitly assigned as a viewer of the graph SHALL be a `viewer`; a workspace member SHALL also be a `viewer` for a graph assigned to a folder when the member belongs to a team with `canRead` permission on that folder. Anyone who opens a graph with link sharing turned on SHALL be at least a `viewer`.

A `viewer` SHALL be able to read the graph but SHALL NOT be able to change its content or metadata or permanently delete it. A `contentEditor` SHALL additionally be able to change graph content, including RDF content, attachments, and graph chats, but SHALL NOT be able to change graph metadata or permanently delete the graph. A `metadataEditor` SHALL be able to change graph content and metadata and permanently delete the graph. The Documents page MUST use the effective `GraphRole` returned for each graph as the only source for whether to offer metadata editing and permanent deletion; it MUST NOT derive them from graph ownership, workspace roles, or folder permissions.

#### Scenario: Graph ownership or workspace management grants metadata editor

- **WHEN** the system determines the effective role for a graph owner, or for a workspace owner or workspace admin accessing a graph in that workspace
- **THEN** it returns `metadataEditor`
- **AND** the user can edit graph content and metadata and permanently delete the graph

#### Scenario: Explicit graph editor can change content only

- **WHEN** a user is explicitly assigned as an editor of a graph and does not qualify as a metadata editor
- **THEN** the effective role is `contentEditor`
- **AND** the user can edit graph content but cannot edit graph metadata or permanently delete the graph

#### Scenario: Folder add permission grants content editor

- **WHEN** a workspace graph is assigned to a folder and a workspace member belongs to a team with `canAdd` permission on that folder
- **THEN** the member's effective role for the graph is at least `contentEditor`
- **AND** folder access alone does not grant metadata editing or permanent deletion

#### Scenario: Explicit or folder-derived viewer remains read-only

- **WHEN** a user is explicitly assigned as a graph viewer, or a workspace graph is assigned to a folder where the user's team has `canRead` but not `canAdd`
- **THEN** the user's effective role for the graph is `viewer` unless a stronger rule applies
- **AND** the user can read the graph but cannot edit its content or metadata or permanently delete it

#### Scenario: Strongest applicable graph role wins

- **WHEN** multiple explicit, ownership, workspace, or folder rules apply to the same user and graph
- **THEN** the system returns exactly one effective role
- **AND** it selects `metadataEditor` over `contentEditor` and `contentEditor` over `viewer`

### Requirement: Search documents within the current folder by name

Inside the currently open folder or special view, a member SHALL be able to narrow the visible documents by typing part of a document name. Search SHALL NOT expose document tags as filters. The library SHALL distinguish a genuinely empty folder or workspace from a search with no matching results.

#### Scenario: Name search narrows the current view

- **GIVEN** the current folder or special view contains multiple accessible documents
- **WHEN** the member types part of a document name into the search
- **THEN** the list shows only documents whose names contain that text within the current view

#### Scenario: Clearing search restores the current view

- **GIVEN** name search has narrowed the document list
- **WHEN** the member clears the search
- **THEN** the complete accessible document list for the current view is restored

#### Scenario: No documents match the name search

- **WHEN** name search excludes every document from the current view
- **THEN** the library shows an explicit no-match state distinct from a genuinely empty folder or workspace

#### Scenario: Switching folders re-scopes the search

- **GIVEN** a name search is active
- **WHEN** the member opens a different folder or special view
- **THEN** the search is evaluated against the newly opened view's documents

### Requirement: Sort documents by name or creation date

Within the currently open folder or special view, the Documents list SHALL let a member sort the visible documents by Name or Created. The default order SHALL be Created descending. Activating the active column heading again SHALL reverse its direction, while activating the other sortable column SHALL select that column in ascending order. Sorting SHALL be applied after folder or special-view scoping and name-search filtering, and SHALL NOT change which documents are selected or which actions are available.

The sortable column headings MUST be operable by pointer and keyboard, MUST expose the active sort column and direction to assistive technology. Documents without a usable creation date MUST appear after documents with a usable creation date in both date directions. Equal values MUST use deterministic tie-breakers so the displayed order does not change unpredictably.

#### Scenario: Documents default to newest first

- **GIVEN** the current view contains documents with different creation dates
- **WHEN** the Documents list is first presented
- **THEN** Created is the active sort column in descending order
- **AND** documents with newer creation dates appear before documents with older creation dates

#### Scenario: Repeated activation reverses the active direction

- **GIVEN** Name or Created is the active sort column
- **WHEN** the member activates that column heading again
- **THEN** the sort direction changes from ascending to descending or from descending to ascending
- **AND** the visible document rows are reordered accordingly

#### Scenario: Activating another column starts ascending

- **GIVEN** one sortable column is active in either direction
- **WHEN** the member activates the other sortable column
- **THEN** the newly selected column becomes active in ascending order
- **AND** the visible document rows are reordered by that column

#### Scenario: Name sorting uses the active locale

- **WHEN** Name is the active sort column
- **THEN** documents are ordered alphabetically according to the active application locale
- **AND** documents with equal names retain a deterministic order

#### Scenario: Missing creation dates remain last

- **GIVEN** the visible result contains documents with usable creation dates and documents without usable creation dates
- **WHEN** the member sorts by Created in either direction
- **THEN** every document with a usable creation date appears before every document without one
- **AND** documents within each group retain a deterministic order

#### Scenario: Sorting applies to the filtered current view

- **GIVEN** folder or special-view scoping and name search determine the visible result set
- **WHEN** the member changes the sort column or direction
- **THEN** only that visible result set is reordered
- **AND** document selection and capability-gated actions remain unchanged

#### Scenario: Sort state remains available after switching views

- **GIVEN** the member has selected a sort column and direction
- **WHEN** the member opens another folder or special view without leaving the Documents page
- **THEN** the same sort column and direction are applied to the newly visible documents

#### Scenario: Sort headings communicate interaction and state

- **WHEN** the sortable Name and Created headings are presented
- **THEN** each heading is operable by pointer and keyboard
- **AND** the active heading and its ascending or descending direction are exposed to assistive technology

### Requirement: Select documents and perform the supported bulk actions

A member SHALL be able to select individual visible documents and select or clear all visible documents in the current list. When at least one document is selected, the library SHALL expose only the supported bulk actions for which every selected document is eligible: Move to folder, Remove from folder, and Delete. Selection and action availability SHALL remain capability-driven for workspace owners, workspace admins, and regular members.

#### Scenario: Select individual documents

- **WHEN** the member selects one or more document rows
- **THEN** each selected row has an observable selected state
- **AND** the bulk-action surface reports the current selection count

#### Scenario: Select all visible documents

- **WHEN** the member activates the list's select-all control
- **THEN** every document currently visible after folder and name-search filtering is selected
- **AND** activating the control again clears those selections

#### Scenario: Selection is reconciled after the visible scope changes

- **GIVEN** one or more documents are selected
- **WHEN** the member changes folder, special view, or name search
- **THEN** documents outside the new visible result set are no longer selected
- **AND** the bulk-action surface reflects only the remaining visible selection

#### Scenario: Bulk move is offered only when every selected document is eligible

- **GIVEN** one or more documents are selected
- **WHEN** the library evaluates Move to folder for a target
- **THEN** the action is enabled only when every selected document can be removed from its source assignment, if any, and can be added to that target
- **AND** the target is not the current assignment of any selected document

#### Scenario: Bulk remove is scoped to a real folder

- **GIVEN** one or more documents are selected in a real folder
- **WHEN** every selected document may be removed from that folder
- **THEN** Remove from folder is available
- **AND** confirming it leaves every selected document intact and Unassigned

#### Scenario: Bulk remove is unavailable in a special view

- **WHEN** one or more documents are selected in All or Unassigned
- **THEN** Remove from folder is not offered

#### Scenario: Bulk delete requires entitlement for every selected document

- **GIVEN** one or more documents are selected
- **WHEN** every selected document reports the member's effective role as `metadataEditor`
- **THEN** Delete is available and requires confirmation that distinguishes deletion from folder removal

#### Scenario: Mixed entitlement suppresses an unsafe bulk action

- **GIVEN** a selection containing at least one document for which the member lacks the required capability
- **WHEN** bulk actions are evaluated
- **THEN** the action requiring that capability is unavailable for the complete selection
- **AND** the library does not silently operate on only an eligible subset

#### Scenario: Successful bulk action refreshes affected state

- **WHEN** a confirmed bulk action completes successfully
- **THEN** the document list, folder counts, open detail, and selection state reflect the resulting documents and assignments

#### Scenario: Partial bulk failure remains truthful and recoverable

- **WHEN** a bulk operation succeeds for some documents but fails for others
- **THEN** the library names the documents that failed and the reason
- **AND** those documents stay selected, so the member can try again
- **AND** it does not report success

### Requirement: Inspect document details, view the original file, and delete permitted documents

A member SHALL be able to open a detail view with the document's name, description, creation date, last-edit date, and owner. On desktop it SHALL slide over the trailing edge of the document list, as item details do on the dashboard. On mobile it SHALL fill the screen. A close control and Escape SHALL close it and return the focus. Members who may edit the document SHALL be able to edit the name and the description independently. Opening the document SHALL show the original uploaded file in a new browser tab. Permanent deletion and removal from the current folder SHALL be separate actions, each offered only to members who may use it.

- **FR-009**: A member MUST be able to view a document's description, creation date, last-edit date, and owner name. Tags MUST NOT appear in the Documents detail.
- **FR-010**: A member whose effective role for a document is `metadataEditor` MUST be able to delete it; deleting a document MUST remove it from every library view including the "All" view. Members whose effective role is `viewer` or `contentEditor` MUST NOT be offered a delete action for it.
- **FR-011**: A member whose effective role for a document is `metadataEditor` MUST be able to change the document's name and description independently. Members whose effective role is `viewer` or `contentEditor` MUST NOT be offered metadata-editing controls. The Documents UI MUST NOT offer tag editing, and metadata updates MUST preserve stored fields that are not exposed by this UI.
- **FR-023**: A member who can access a document MUST be able to open that document's original uploaded file in a separate browser tab, directly from the document's listing or detail view, without leaving the library. When a document has more than one file, the oldest one opens.
- **FR-024**: Opening document details on desktop MUST overlay the trailing edge of the unchanged list without causing reflow and without a desktop scrim. The panel MUST provide a close control, Escape handling, focus entry and restoration, appropriate motion with a reduced-motion alternative, and its own scrolling region.
- **FR-025**: Opening document details on mobile MUST present a full-screen detail surface with equivalent content, permission gating, close behavior, scrolling, and theme support.

#### Scenario: Viewing document metadata

- **GIVEN** a document in the current view
- **WHEN** the member opens its details
- **THEN** the member sees the document's name, description, creation date, last-edit date, and owner name
- **AND** no tags or tag-editing controls are shown

#### Scenario: Desktop detail overlays without reflow

- **WHEN** the member opens a document at a desktop viewport
- **THEN** the detail panel slides over the trailing edge of the unchanged document list
- **AND** the list retains its prior width and position
- **AND** no scrim blocks interaction with the visible list

#### Scenario: Mobile detail uses the full-screen presentation

- **WHEN** the member opens a document at a mobile viewport
- **THEN** the detail fills the screen
- **AND** its content and actions remain scrollable and touch-operable

#### Scenario: Closing document details

- **GIVEN** document details are open
- **WHEN** the member activates the visible close control or presses Escape
- **THEN** the detail closes
- **AND** focus returns to the control or row that opened it when that target remains available

#### Scenario: Editing a document name independently

- **GIVEN** a member entitled to edit a document
- **WHEN** the member edits and saves the document name
- **THEN** the new name appears in the detail and list without requiring a description edit
- **AND** the document's description and hidden stored metadata remain unchanged

#### Scenario: Editing a document description independently

- **GIVEN** a member entitled to edit a document
- **WHEN** the member edits and saves the document description
- **THEN** the new description appears in the detail without requiring a name edit
- **AND** the document's name and hidden stored metadata remain unchanged

#### Scenario: Read-only detail for a member without edit capability

- **GIVEN** a member whose effective role for a document is `viewer` or `contentEditor`
- **WHEN** the member opens its details
- **THEN** the name and description are presented without edit controls
- **AND** only actions for which the member is entitled are shown

#### Scenario: Viewing the original file in a new tab

- **GIVEN** a document the member can access
- **WHEN** the member chooses Open in new tab in the list or Open document in the detail
- **THEN** the original uploaded file opens in a new browser tab
- **AND** the library remains open in its own tab

#### Scenario: Copying the original-file link

- **GIVEN** a document the member can access
- **WHEN** the member chooses Copy link from its row menu
- **THEN** the clipboard receives the same URL that Open in new tab uses (`/w/{workspaceId}/documents/{documentId}`)
- **AND** a signed-in member who opens it and may access the document sees the original file
- **AND** the URL contains no token

#### Scenario: Browsing the document's extracted data

- **GIVEN** a document the member can access, in a workspace whose configuration turns the document graph view on or does not mention it
- **WHEN** the member views the document's metadata
- **THEN** an action to browse the document's extracted data is offered below the action that opens the original file, and using it opens the document's extracted-graph page (see `document-graph-view`)

#### Scenario: Extracted-data action withheld when the view is turned off

- **GIVEN** a workspace whose configuration turns the document graph view off
- **WHEN** a member views any document's metadata
- **THEN** no action to browse extracted data is offered, while viewing the original file, editing, and deleting still work

#### Scenario: Delete action for entitled members

- **GIVEN** a member whose effective role for the document is `metadataEditor`
- **WHEN** they view the document menu or detail
- **THEN** a delete action is available
- **AND** confirming it permanently removes the document

#### Scenario: No delete action without entitlement

- **GIVEN** a member whose effective role for the document is `viewer` or `contentEditor`
- **WHEN** they view the document menu or detail
- **THEN** no permanent-delete action is offered for that document

#### Scenario: Deleted document disappears everywhere

- **WHEN** permanent document deletion completes
- **THEN** the document no longer appears in any folder or special library view

#### Scenario: Delete right versus folder-removal right

- **GIVEN** a member may remove a document from its folder but may not delete the document, or vice versa
- **WHEN** actions are presented
- **THEN** each action is offered only when the member has its distinct entitlement
- **AND** their labels and confirmations do not conflate removal with permanent deletion

#### Scenario: Document with more than one original file

- **GIVEN** a document was technically created from more than one uploaded file
- **WHEN** the member opens the original document
- **THEN** the oldest file opens
- **AND** the member is not asked to choose

### Requirement: Organize documents into folders and manage the folder structure

A workspace admin or workspace owner SHALL be able to create folders at the workspace root or nested under an existing folder, rename folders, delete folders, and manage team permissions for them. Rename SHALL change the folder name only and SHALL NOT expose a parent-folder selector. The page offers no way to change the parent of a folder; the API does. The control for permissions SHALL be labelled Permissions and SHALL offer the levels read, add, and delete. When a folder is created, every team SHALL default to no folder permissions: `canRead=false`, `canAdd=false`, and `canRemove=false`. A team with no permissions SHALL have no access to the folder. The Permissions editor SHALL allow the administrator to select any combination of `canRead`, `canAdd`, and `canRemove`, including selecting none; selecting `canAdd` SHALL automatically select `canRead`, and selecting `canRemove` SHALL automatically select both `canAdd` and `canRead`. Clearing a higher level SHALL clear any implied higher levels as needed, and clearing `canRead` SHALL be supported so that all three permissions can be cleared. The Documents page SHALL show each document as Unassigned or assigned to exactly one real folder. Assignment from Unassigned and movement between real folders SHALL use Move to folder rather than additive membership. A regular member SHALL be able to move a document only when their team grants delete permission on the source folder and add permission on the target folder. Removing a document from its folder SHALL leave the document intact and make it Unassigned.

- **FR-012**: Only the workspace owner and workspace admins MUST be able to create, rename, and delete folders. Folder creation MUST allow an authorized user to choose the workspace root or an existing visible folder as the new folder's parent and MUST preselect the currently open real folder when one is open. Other members MUST NOT be offered these folder-management actions. Deleting a folder MUST NOT delete its documents; each contained document becomes Unassigned.
- **FR-013**: A folder MUST have either exactly one parent folder or no parent, chosen when it's created. Rename MUST change only the folder's name, which has 1 to 50 characters.
- **FR-014**: A workspace admin or workspace owner MUST be able to assign a team to a folder and select the team's permission level from read, add, and delete through a control visibly labelled Permissions. A newly created folder MUST assign no permissions to every team by default.
- **FR-015**: Folder permissions MUST be represented as `canRead`, `canAdd`, and `canRemove`, where `canRemove` is the delete level. `canRemove` MUST imply `canAdd` and `canRead`, and `canAdd` MUST imply `canRead`. The interface MUST reflect these implications when selecting permissions, while still allowing the administrator to clear all three permissions, including `canRead`, so that the team has no access to the folder.
- **FR-016**: A member whose team has read permission on a folder MUST be able to read its documents but MUST NOT be able to add, move, or remove documents by virtue of read permission alone.
- **FR-017**: A member whose team has add permission on a folder MUST be able to move an Unassigned document into it and SHALL receive at least the `contentEditor` role for documents assigned to that folder. Folder add permission MUST NOT authorize editing document metadata, permanently deleting a document, or moving a document out of another folder by itself.
- **FR-018**: A member whose team has delete permission on a folder MUST be able to remove documents from it, including documents they do not own. The owner of a document MUST be able to remove it from any folder they can see. Removing a document MUST NOT delete it and MUST make it Unassigned.
- **FR-019**: A member who is the workspace owner, a workspace admin, or has add permission on a target folder MUST be able to assign an Unassigned document to that folder. Moving an assigned document to a different folder MUST require both permission to remove it from its source and permission to add it to its target.
- **FR-020**: On the Documents page, a document MUST be assigned to zero or one real folder. Moving an assigned document MUST replace the source assignment with the target assignment and MUST NOT create an additional membership.
- **FR-026**: For a regular member, Move to folder MUST require the source folder's delete permission and the target folder's add permission. Document ownership without source-folder delete permission MUST NOT by itself authorize the move. Workspace owners and workspace admins retain their folder-management override.
- **FR-027**: Move to folder MUST open an anchored popup picker from the requesting action, list only eligible target folders, exclude the current assignment, close when a target is chosen, and keep an error visible when the move does not complete. The loading overlay prevents duplicate interaction while the move is pending.
- **FR-028**: A move MUST NOT be reported as successful until the document is assigned only to the target folder. A failed or partially completed replacement MUST remain explicit and recoverable.
- **FR-029**: When a real folder is open, Remove from this folder MUST be offered in an eligible document's row menu and in its detail. It MUST NOT be offered from All or Unassigned.
- **FR-030**: Open in new tab and Copy link MUST use the same stable URL of the document on Twill's own address. The page behind it MUST load the original file with the member's own sign-in, and the URL MUST NOT contain a token or a temporary address.
- **FR-031**: After a single-document Move to folder, Remove from this folder, or Delete document action is confirmed, the initiating detail or popup picker MUST close immediately and the complete document-list surface, including its content header, MUST be blocked, visibly muted, and covered by an accessible loader until the action has finished and the list has been reloaded. The loader MUST go away after success and failure alike, and an error MUST stay visible afterwards.

#### Scenario: Folder management restricted to admins

- **GIVEN** a workspace owner or workspace admin
- **WHEN** they create, rename, delete, or manage Permissions for a folder
- **THEN** the change is reflected for members who can see the folder
- **AND** a member without workspace-management rights is not offered those folder-management controls

#### Scenario: Creating a folder within the open folder

- **GIVEN** a workspace owner or workspace admin has a real folder open
- **WHEN** they create a folder without changing the proposed parent
- **THEN** the new folder is created as a child of the open folder and appears in the folder tree

#### Scenario: Creating a root-level folder

- **GIVEN** a workspace owner or workspace admin is creating a folder
- **WHEN** they choose the workspace root as the parent
- **THEN** the new folder is created without a parent and appears at the root of the folder tree

#### Scenario: Renaming a folder

- **GIVEN** a workspace owner or workspace admin has a real folder open
- **WHEN** they use Rename and save a valid new name
- **THEN** the new name appears in the content header and folder tree without replacing the document list
- **AND** Rename does not offer or change the folder's parent

#### Scenario: Team assignment grants folder access

- **GIVEN** a workspace owner or workspace admin has a real folder open
- **WHEN** they open Permissions and assign a team a read, add, or delete level
- **THEN** the team's members receive that level and its implied lower capabilities
- **AND** the document list remains in the current folder context

#### Scenario: New folders grant no team permissions by default

- **WHEN** a workspace owner or workspace admin creates a new folder
- **THEN** every team has `canRead=false`, `canAdd=false`, and `canRemove=false` for that folder until explicitly changed
- **AND** members of those teams do not have access to the folder by default

#### Scenario: Permission selection cascades upward

- **GIVEN** a workspace owner or workspace admin is editing a team's Permissions for a folder
- **WHEN** they select `canAdd`
- **THEN** `canRead` is selected automatically
- **AND** when they select `canRemove`, both `canAdd` and `canRead` are selected automatically

#### Scenario: Permission selection can be cleared completely

- **GIVEN** a team has one or more permissions selected for a folder
- **WHEN** the administrator clears the selected permission checkboxes, including `canRead`
- **THEN** `canRead`, `canAdd`, and `canRemove` can all be cleared
- **AND** the team has no access to the folder

#### Scenario: Assigning a document to a folder

- **GIVEN** an Unassigned document and a member permitted to add to a target folder
- **WHEN** the member confirms Move to folder
- **THEN** the document is assigned to that target folder
- **AND** it no longer appears under Unassigned

#### Scenario: Moving a document between folders as an administrator

- **GIVEN** a document assigned to one real folder and a different eligible target folder
- **WHEN** a workspace owner or workspace admin confirms Move to folder
- **THEN** the source assignment is removed and the target assignment is created
- **AND** the document belongs only to the target folder

#### Scenario: Moving a document between folders as a regular member

- **GIVEN** a regular member has delete permission on the source folder and add permission on an eligible target folder
- **WHEN** the member confirms Move to folder
- **THEN** the source assignment is removed and the target assignment is created
- **AND** the document belongs only to the target folder

#### Scenario: Member lacks permission on the source or target

- **GIVEN** a regular member lacks delete permission on the source folder or add permission on the target folder
- **WHEN** move targets and document actions are presented
- **THEN** the unauthorized move is not offered

#### Scenario: Moving a document from All

- **GIVEN** an accessible document shown in All has exactly one real-folder assignment
- **WHEN** the member is entitled to remove it from that source and add it to a different target
- **THEN** Move to folder can replace the source assignment with the target assignment

#### Scenario: Removing a document from a folder

- **GIVEN** a real folder is open and the member is permitted to remove one of its documents
- **WHEN** the member confirms Remove from this folder
- **THEN** the document leaves the folder without being deleted
- **AND** it becomes Unassigned

#### Scenario: Special folders are immutable

- **WHEN** All or Unassigned is open
- **THEN** it cannot be renamed, deleted, or given team permissions
- **AND** Remove from this folder is not offered

#### Scenario: Deleting a folder that contains documents

- **GIVEN** a real folder contains documents
- **WHEN** a workspace owner or workspace admin deletes the folder
- **THEN** the documents are not deleted
- **AND** every formerly contained document becomes Unassigned

#### Scenario: Permission implication

- **GIVEN** a team has add or delete permission on a folder
- **WHEN** the member's folder capabilities are evaluated
- **THEN** add permission also grants read
- **AND** delete permission also grants add and read

#### Scenario: Document assigned to multiple folders

- **GIVEN** a document was assigned to more than one folder through the API
- **WHEN** a member moves it on the Documents page
- **THEN** the selected target replaces all its folders
- **AND** the move requires removal permission for every source folder and add permission for the target

#### Scenario: Move failure is not reported as success

- **WHEN** removal from the source or assignment to the target does not complete
- **THEN** the library shows an error and doesn't announce a move
- **AND** it puts the document back into its source folder where possible and reloads the list, so the move can be tried again

#### Scenario: Confirmed document mutation blocks the list until refresh

- **WHEN** a member confirms moving, removing, or permanently deleting one document
- **THEN** the detail or popup picker closes
- **AND** the list stays visible but muted beneath an accessible loader and can't be used by pointer or keyboard
- **AND** when the action has finished, the loader goes away and any error is shown

### Requirement: The library speaks of documents, not graphs

A document is stored as a graph, and the API speaks of graphs. The library hides this from members.

- **FR-022**: The library MUST present the underlying entities to the member as documents throughout; the member MUST NOT need to understand any underlying storage representation to browse, search, inspect, assign, or delete documents.
- **FR-022a**: The document's extracted-data view (document-graph-view capability) is the only place where a document's extracted content is visualized. It MUST be reached from the document and phrased as that document's own extracted data, and offering it MUST NOT change how the library presents documents: browsing, searching, inspecting, assigning, and deleting MUST remain expressible entirely in terms of documents and folders.

#### Scenario: Storage representation never exposed

- **WHEN** a member browses, searches, inspects, assigns, or deletes documents in the library
- **THEN** every item is presented as a document, and the member never needs to understand any underlying storage representation

#### Scenario: Extracted-data view leaves the library's vocabulary intact

- **GIVEN** the extracted-data action is offered on a document's metadata view
- **WHEN** a member uses the library without choosing that action
- **THEN** nothing in the library refers to any storage representation, and the action itself is phrased as the document's own extracted data
