# Workspace Shell and Navigation Specification

## Purpose

The frame around every page of a workspace: open the workspace used last, move between pages, switch workspaces, see who is signed in and with which role, reach settings, and sign out.

## Requirements

### Requirement: Land in the last-opened workspace and navigate its pages

After signing in, a workspace member SHALL arrive in the workspace they opened last, SHALL see a persistent main menu, and SHALL be able to move between its pages without leaving the workspace.

- **FR-001**: On entering the application, the system MUST open the workspace the user opened last and show its home page, the dashboard. The last opened workspace is saved to the user's account.
- **FR-002**: When no last opened workspace is saved, the system MUST open the first workspace in the list of workspaces the user can access.
- **FR-003**: When the signed-in user belongs to no workspace, the system MUST show a starting screen with the message "Ask your admin to assign you to a workspace to start working." and a sign-out control, without workspace navigation or content. The screen MUST offer a Create workspace action only when the validated runtime configuration sets `protectedOperations.workspaceCreation` to `false`.
- **FR-004**: The main menu MUST list Dashboard, Assistant, Documents, Upload, and Settings. On a narrow screen it MUST be available in a drawer.
- **FR-015**: When the last opened workspace, or the workspace in the opened address, is not accessible, the system MUST open another accessible workspace, or the no-workspace page if there is none.

#### Scenario: Land on the most recently opened workspace

- **GIVEN** a signed-in user who belongs to at least one workspace
- **WHEN** the workspace environment loads
- **THEN** the home page of the most recently opened workspace is shown

#### Scenario: Main menu lists every available page

- **GIVEN** a user in a workspace
- **WHEN** they look at the main menu
- **THEN** Dashboard, Assistant, Documents, Upload, and Settings are listed, whatever the user's role, and the page they are on is highlighted

#### Scenario: Navigation keeps the workspace selected

- **GIVEN** a user viewing any workspace page
- **WHEN** they navigate to another page via the main menu
- **THEN** the destination page loads and the same workspace stays selected

#### Scenario: First-ever arrival opens an accessible workspace

- **GIVEN** a signed-in user who has never opened any workspace before
- **WHEN** the environment loads
- **THEN** the first workspace in their list is opened

#### Scenario: No workspace at all

- **GIVEN** a signed-in user who belongs to no workspace
- **WHEN** the environment loads
- **THEN** the starting screen shows the invitation guidance and a sign-out control, without workspace navigation or content
- **AND** the Create workspace action appears only when the validated configuration says that workspace creation is not protected

#### Scenario: Workspace is not accessible

- **GIVEN** the workspace the user opened last, or whose address they open, is not accessible to them
- **WHEN** the application loads
- **THEN** it opens another workspace they can access, or the no-workspace page if there is none

#### Scenario: Session expiry mid-navigation

- **WHEN** the session expires while the user moves between pages
- **THEN** the user is taken to sign-in, as [auth-account-access](../auth-account-access/spec.md) describes, and not shown an empty page

### Requirement: Current workspace, identity, and role are always visible

A workspace member SHALL always see which workspace is selected, who they are signed in as, and what role they hold in this workspace.

- **FR-005**: The system MUST always show which workspace is selected.
- **FR-008**: The system MUST show the signed-in user's name and, under it, their role in the selected workspace.
- **FR-009**: The role shown MUST be the user's role in the selected workspace.
- **FR-010**: The system MUST recognise four workspace roles: Owner, Admin, Editor, and Member. Someone who is an editor of at least one team is an Editor; someone who belongs to a team, by email or by domain, is a Member. Where more than one applies, the highest role counts.

#### Scenario: Current workspace is clearly identified

- **GIVEN** a user in a workspace
- **WHEN** they look at the shell
- **THEN** the currently selected workspace is clearly identified

#### Scenario: Identity and role are shown

- **GIVEN** a user in a workspace
- **WHEN** they look at the shell
- **THEN** their signed-in identity and their role in that workspace (Owner, Admin, Editor, or Member) are shown

#### Scenario: Role matches the selected workspace

- **GIVEN** a user whose role differs between two workspaces
- **WHEN** they view each workspace
- **THEN** the role shown always matches the workspace currently selected

#### Scenario: Role changes while signed in

- **GIVEN** a user's role in the workspace was changed
- **WHEN** they open the workspace the next time
- **THEN** the shell shows the new role and the settings available to it

### Requirement: Switch between accessible workspaces

A user SHALL be able to see the workspaces they can access and switch to another one. The chosen workspace becomes the selected one and its home page opens.

- **FR-006**: The workspace switcher MUST list every workspace the user can access, mark the selected one, and let the user choose another by mouse or keyboard.
- **FR-007**: When the user switches workspace, the system MUST load and validate the configuration of the chosen workspace before it shows its content, as [domain-ui-configuration](../domain-ui-configuration/spec.md) describes.

#### Scenario: Switcher lists all accessible workspaces

- **GIVEN** a user who belongs to more than one workspace
- **WHEN** they open the workspace switcher
- **THEN** all workspaces they can access are listed with the current one marked

#### Scenario: Switching changes the active context

- **GIVEN** a user viewing workspace A
- **WHEN** they switch to workspace B
- **THEN** workspace B becomes the selected workspace and its home page is shown

#### Scenario: Switched workspace becomes the landing workspace

- **GIVEN** a user has switched to workspace B
- **WHEN** they open the application the next time
- **THEN** workspace B is opened

#### Scenario: Only one accessible workspace

- **GIVEN** a user with exactly one accessible workspace
- **WHEN** they view the sidebar
- **THEN** the workspace is identified, and its control does not use the icon that stands for a choice of workspaces
- **AND** opening the control shows the one workspace and, if workspace creation is not protected, the Create workspace action

### Requirement: Reach workspace creation from the shell

The workspace switcher and the no-workspace page SHALL offer a Create workspace action only when the validated runtime configuration sets `protectedOperations.workspaceCreation` to `false`. The switcher action SHALL appear below the list for users with one or more accessible workspaces. Both actions SHALL open the same signed-in workspace creation page, which SHALL also remain reachable directly at `/workspaces/new`. [workspace-creation](../workspace-creation/spec.md) describes the page and the master key.

#### Scenario: Create from the workspace switcher

- **GIVEN** a signed-in user with at least one accessible workspace and a validated configuration that disables workspace creation protection
- **WHEN** the user opens the workspace switcher and activates Create workspace below the list
- **THEN** the workspace creation page opens

#### Scenario: Create the first workspace

- **GIVEN** a signed-in user with no accessible workspaces and a validated configuration that disables workspace creation protection
- **WHEN** the user activates Create workspace on the no-workspace page
- **THEN** the same workspace creation page opens

#### Scenario: Workspace creation is protected

- **GIVEN** the validated configuration sets `protectedOperations.workspaceCreation` to `true`
- **WHEN** a signed-in user views the no-workspace page or opens the workspace switcher
- **THEN** the Create workspace action is absent
- **AND** opening `/workspaces/new` directly displays the protected workspace creation form

### Requirement: Reach settings and sign out

From any page of a workspace, a user SHALL be able to reach their personal settings and, if their role permits, the settings of the workspace, and SHALL be able to sign out.

- **FR-011**: The shell MUST keep personal settings apart from workspace settings. [user-settings](../user-settings/spec.md) describes the former and [workspace-team-admin](../workspace-team-admin/spec.md) the latter.
- **FR-012**: The settings page MUST offer workspace settings to Owners, Admins, and Editors, and MUST NOT offer them to Members. Editors can manage only the teams they edit there. A Member who opens the address of workspace settings MUST be taken to the settings page.
- **FR-013**: The user MUST be able to sign out from any page of a workspace and from the no-workspace page.
- **FR-014**: Signing out MUST end the session, delete the API responses kept in the browser, and return the user to sign-in, even when the server cannot be reached.

#### Scenario: Personal settings are reachable by any user

- **GIVEN** any user in a workspace
- **WHEN** they open Settings
- **THEN** they can reach their personal settings

#### Scenario: Workspace settings offered to Owner, Admin, and Editor

- **GIVEN** a user whose role in the workspace is Owner, Admin, or Editor
- **WHEN** they open Settings
- **THEN** workspace settings are offered

#### Scenario: Workspace settings withheld from Member

- **GIVEN** a user whose role in the workspace is Member
- **WHEN** they open Settings
- **THEN** only personal settings are offered
- **AND** opening the address of workspace settings leads back to Settings

#### Scenario: Signing out ends the session

- **GIVEN** any signed-in user
- **WHEN** they choose to sign out
- **THEN** their session ends and they are returned to sign-in

#### Scenario: Sign-out on a shared device

- **WHEN** the user has signed out
- **THEN** workspace content cannot be opened without signing in again, also when the device is offline
