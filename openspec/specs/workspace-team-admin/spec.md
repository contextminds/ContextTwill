# Workspace and Team Administration Specification

## Purpose

What owners, admins, and team editors can change in a workspace: its name, content language, and template, its owner and admins, its teams and their members, and its deletion.

## Requirements

### Requirement: Manage teams and their members

Owners and admins SHALL be able to create, rename, and delete teams and to add and remove people. A person is added by email address, whether or not they have an account, or together with everyone at a domain through a wildcard. Each person is a Team member or a Team editor, and the role can be changed later. A team editor SHALL be able to manage the members of the teams they edit. The application SHALL NOT offer team editors to remove themselves or change their own role.

- **FR-009**: Owners and Admins MUST see all teams of the workspace. A Team editor MUST see only the teams in which they are an editor.
- **FR-010**: Owners and Admins MUST be able to create, rename, and delete teams. The application accepts 1 to 50 characters for the name of a new team. Deleting a team MUST be confirmed first. Removing a member from a team other than `Everyone` and removing an admin take effect without a confirmation.
- **FR-011**: The Owner, Admins, and the editor of a given team MUST be able to add members to that team and remove members from it.
- **FR-012**: When adding a member, the manager MUST be able to specify the member's role as either Team member or Team editor.
- **FR-013**: An existing member's role MUST be changeable between Team member and Team editor by the Owner, Admins, and that team's editor.
- **FR-014**: A member MUST be addable by email address or by a wildcard of the form `*@domain`. The person does not need an account and does not have to agree to being added. A wildcard MUST always have the role Team member; the backend rejects a wildcard with the role Team editor.
- **FR-015**: Adding an email address without an account MUST create a pending account with a first-login code. When backend email is enabled, the backend MUST send the invitation link to that address. When it is disabled, an Owner or Admin passes the link on, as the requirement about pending invitations describes.
- **FR-016**: A wildcard MUST give access to the team to everyone whose account has an email address on that domain, including accounts created later.
- **FR-020**: For a Team editor's own entry, the application MUST show the role as text and offer neither a role change nor removal.
- **FR-020a**: A workspace MUST have at most 500 teams and 500 admins, and a team at most 10,000 members.

#### Scenario: Create a team

- **GIVEN** an owner or admin in workspace administration
- **WHEN** they create a team with a name
- **THEN** the new team appears in the list of teams and can have members added to it

#### Scenario: Rename or delete a team

- **GIVEN** an existing team
- **WHEN** an owner or admin renames it, or deletes it and confirms the deletion
- **THEN** the change is reflected in the team list (the team is renamed, or removed)

#### Scenario: Add a member by email with a role

- **GIVEN** a team
- **WHEN** an owner, admin, or that team's editor adds a person by email address and chooses the role Team member or Team editor
- **THEN** the person becomes a member of the team with the chosen role and of the workspace

#### Scenario: Adding a person without an account

- **GIVEN** backend email is enabled
- **WHEN** an email address without an account is added to a team
- **THEN** the person is added right away and receives an email with the invitation link

#### Scenario: Add a whole-domain wildcard

- **GIVEN** the add-member action
- **WHEN** a wildcard (for example `*@example.org`) is entered with the role Team member
- **THEN** everyone with an account on that domain, now or later, gains access to the team

#### Scenario: Change a member's role

- **GIVEN** an existing team member
- **WHEN** the Owner, an Admin, or that team's editor changes their role between Team member and Team editor
- **THEN** the member's role is updated

#### Scenario: Remove a member from a team

- **GIVEN** a team member
- **WHEN** an owner, admin, or that team's editor removes them from the team
- **THEN** the person is no longer a member of that team

#### Scenario: Team editor sees only their teams

- **GIVEN** a team editor viewing the team list
- **WHEN** they open workspace administration
- **THEN** they see only the teams in which they hold the editor role, and not teams where they are only a Team member

#### Scenario: Team editor cannot remove or demote themselves

- **GIVEN** a team editor managing their own team
- **WHEN** they look at their own entry
- **THEN** their role is shown as text, without a role selection or a remove button

#### Scenario: Which actions ask for a confirmation

- **WHEN** an administrator uses an action that removes something
- **THEN** deleting a team and removing a person from `Everyone` ask for a confirmation, and deleting the workspace requires typed confirmation
- **AND** removing a member from another team, removing an admin, and transferring ownership take effect right away

### Requirement: Share pending invitations from the team member list

When backend email is disabled, an Owner or Admin SHALL see a clock beside each member who has not signed in yet. It opens the invitation link, so that they can pass it on.

The backend SHALL return a member's first-login code in the team member list only when all of these apply:

- backend email is disabled;
- the caller is an Owner or Admin of the workspace;
- the invited account has no role, team, or share in any other workspace, also not through a wildcard.

Anyone who has the code can set the password of the invited account, so the code SHALL NOT reach other people. The frontend SHALL keep no copy of it for offline use.

The clock SHALL have an accessible name saying that the member awaits their first sign-in and SHALL be operable by keyboard. The link SHALL open `/sign-in-with-invitation-code` on the same installation, with the member's email and code in the encoded query parameters `email` and `code`. [auth-account-access](../auth-account-access/spec.md) describes the page.

#### Scenario: Copy an invitation

- **GIVEN** backend email is disabled and an Owner or Admin views a team
- **WHEN** they activate the clock beside a member
- **THEN** a popover explains that the member has not signed in, warns that the link must be sent manually, and shows the link in a labeled read-only field with a Copy action
- **AND** opening the popover leaves the clipboard unchanged
- **AND** Copy copies the complete link and confirms it accessibly

#### Scenario: Runtime configuration is not available

- **WHEN** the popover is opened and the frontend has no validated `backendEmailEnabled` flag
- **THEN** the link can be copied and the warning is absent

#### Scenario: The browser cannot copy the link

- **WHEN** copying the invitation link fails
- **THEN** the popover says so and keeps the full link selectable

#### Scenario: Backend email is enabled

- **WHEN** anyone views the member list of a team while backend email is enabled
- **THEN** no entry has a clock, because only the invited address receives the link

#### Scenario: Team editor views the members

- **WHEN** a Team editor who is not an Owner or Admin views the member list
- **THEN** no entry has a clock

#### Scenario: Invited account has access to another workspace

- **GIVEN** a person awaiting their first sign-in also belongs to another workspace
- **WHEN** an Owner or Admin views the member list
- **THEN** the person is listed without a clock

#### Scenario: A list entry has no pending first-login code

- **WHEN** the list shows a wildcard, or a member who has signed in
- **THEN** the entry has no clock

### Requirement: Configure workspace settings

Owners and Admins SHALL be able to set the content language and apply a workspace template. The Owner SHALL also be able to rename and delete the workspace.

- **FR-001**: The name, content language, template, and admins of a workspace MUST be available only to its Owner and Admins. Team editors reach the same page, which shows them only the teams they edit (FR-009).
- **FR-002**: Only the Owner MUST be able to rename the workspace. The name has 1 to 50 characters. Renaming MUST save the name of the workspace and the `workspaceName` of its Customization File, and the application MUST show the new name.
- **FR-003**: Owners and Admins MUST be able to choose the content language from the languages in `kbLanguage.available` of the Customization File. The choice is saved as `kbLanguage.default`.
- **FR-004**: Only the Owner MUST be offered **Delete workspace**, and the backend MUST enforce the same. The confirmation MUST name the workspace, say that deletion is irreversible and deletes all documents, and require the exact, case-sensitive text `Delete`.
- **FR-004a**: Owners and Admins MUST be able to apply one of the templates that [workspace-creation](../workspace-creation/spec.md) offers. The confirmation MUST say that the configuration is replaced and that some items may disappear from its views. The new Customization File MUST be the template with `workspaceName`, `companyName`, `interfaceLanguage`, and `kbLanguage` taken from the workspace's current file.

#### Scenario: Owner renames the workspace

- **GIVEN** an owner viewing Workspace Settings
- **WHEN** they save a new workspace name
- **THEN** the new name is saved as the name of the workspace and as `workspaceName` in its Customization File
- **AND** the rest of the Customization File is unchanged and the application shows the new name

#### Scenario: Name is saved in only one place

- **WHEN** the workspace is renamed but its Customization File cannot be saved
- **THEN** the application shows the new name and says that the name in the configuration could not be updated
- **AND** the Owner can retry that step, which uses the current name and the latest Customization File

#### Scenario: Owner or admin selects the content language

- **GIVEN** an owner or admin viewing Workspace Settings
- **WHEN** they select a content language from the available languages
- **THEN** the selection is saved as the workspace's content language
- **AND** if someone else changed the Customization File meanwhile, the application tries once more with the latest file and then reports a conflict

#### Scenario: Workspace deletion requires the owner and exact confirmation

- **WHEN** the owner opens the deletion dialog
- **THEN** the application shows the warning and enables confirmation only for the exact text `Delete`
- **AND** closing the dialog leaves the workspace as it is

#### Scenario: Deletion takes several minutes

- **WHEN** the owner confirms deletion
- **THEN** the application sends one delete request and covers the whole page with a loading status until it ends, for up to 3.5 minutes; the backend answers within 3 minutes
- **AND** after a confirmed deletion the workspace is gone from the list and another accessible workspace or the no-workspace page opens

#### Scenario: Deletion response is uncertain

- **WHEN** the deletion request times out, loses its response, or fails with a status other than HTTP `403`
- **THEN** the application checks whether the workspace is still accessible before it reports a result
- **AND** it says that the deletion could not be confirmed and some documents may already be gone, lets the Owner check again, and does not send another delete request

#### Scenario: Owner or admin applies a template

- **WHEN** the owner or an admin selects an available template and confirms replacement
- **THEN** the Customization File is the selected template with the names and languages of the workspace
- **AND** the application loads the new configuration and the documents stay in the workspace

#### Scenario: Template replacement cannot complete safely

- **WHEN** the template cannot be loaded, the current file lacks its names or languages, the resulting file is invalid, or someone else changed the file meanwhile
- **THEN** the application says which of these happened and the stored Customization File stays unchanged

#### Scenario: Administration is gated to owners and admins

- **WHEN** a Member opens the settings of the workspace
- **THEN** only personal settings are offered, as [workspace-shell-navigation](../workspace-shell-navigation/spec.md) describes
- **AND** the backend rejects their requests to change the workspace, its admins, or its teams

### Requirement: Transfer ownership and manage admins

The Owner SHALL be able to hand the workspace over to another user. Owners and Admins SHALL be able to add and remove admins.

- **FR-005**: The Owner MUST be able to transfer ownership to a user by entering the email address of their account. The transfer MUST take effect immediately, without a confirmation. It does not give the previous Owner another role: unless they are also an admin or a member of a team, they lose access to the workspace.
- **FR-006**: When the email address for an ownership transfer does not belong to an account, the application MUST say so and the Owner MUST stay the same.
- **FR-007**: Owners and Admins MUST be able to see the list of Admins, add an Admin by email address, and remove one. An email address without an account MUST be added too: the backend creates a pending account and, when backend email is enabled, sends the invitation link to that address.
- **FR-008**: An Admin MUST NOT be able to remove the Owner or transfer ownership. If the Owner is also in the list of Admins, the entry MUST be marked as the Owner and have no remove button.

#### Scenario: Immediate ownership transfer

- **GIVEN** the owner in workspace settings
- **WHEN** they enter the email address of another user's account and submit it
- **THEN** that user is the Owner right away and the previous Owner keeps only the roles they have as an admin or in teams

#### Scenario: View the admin list

- **GIVEN** an owner or admin
- **WHEN** they view the workspace's admin list
- **THEN** the current admins are listed

#### Scenario: Add an admin

- **GIVEN** an owner or admin
- **WHEN** they add a user as an admin by email address
- **THEN** that user appears in the admin list and gains admin abilities

#### Scenario: Remove an admin

- **GIVEN** an owner or admin
- **WHEN** they remove someone from the admin list
- **THEN** that person no longer appears in the list and loses admin abilities

#### Scenario: Ownership transfer to an unknown address

- **WHEN** the Owner enters an email address without an account
- **THEN** the application says that no user was found and the Owner stays the same

#### Scenario: Admin without an account

- **GIVEN** backend email is enabled
- **WHEN** an Owner or Admin adds an email address without an account as an admin
- **THEN** the address appears in the admin list and receives an email with the invitation link

### Requirement: The Everyone team marks workspace membership

Every workspace SHALL have a team named `Everyone`, to which everyone in any team belongs. Adding a person to a team SHALL add them to `Everyone`, and removing them from `Everyone` SHALL remove them from every team.

- **FR-017**: Every workspace MUST have a team named `Everyone` that cannot be renamed or deleted. Its members MUST be manageable like those of any other team.
- **FR-018**: A person or wildcard added to any team MUST also be added to `Everyone`, with the role Team member. An entry that is already there MUST keep its role.
- **FR-019**: A person or wildcard removed from `Everyone` MUST be removed from every other team. The application MUST first ask for a confirmation that says they lose access to every team. Someone who is also the Owner, an Admin, or covered by a remaining wildcard keeps that access.

#### Scenario: Everyone cannot be renamed or deleted

- **GIVEN** the `Everyone` team of a workspace
- **WHEN** an owner or admin manages it
- **THEN** controls to rename or delete it are not offered, while viewing members, adding members, removing members, and changing member roles work as on any other team

#### Scenario: Adding to any team adds to Everyone

- **WHEN** a person is added to any team
- **THEN** they are also a member of `Everyone`

#### Scenario: Removing from Everyone removes from the workspace

- **GIVEN** a person who is a member of the `Everyone` team
- **WHEN** someone who manages the team removes them from `Everyone` and confirms it
- **THEN** the person is removed from every other team in the workspace
