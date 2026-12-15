# User Settings Specification

## Purpose

A user's own settings, the same in every workspace: appearance (dark or light), interface language (Czech or English), password, and display name.

## Requirements

### Requirement: Appearance and interface language apply immediately and follow the user

A workspace member SHALL be able to switch between a dark and a light appearance, and switch the interface language between Czech and English, from their personal settings. The change SHALL take effect immediately and SHALL be remembered the next time they open the application, on any device. The sidebar offers the same two switches.

- **FR-002**: Users MUST be able to change the appearance of the interface between a dark and a light mode, with the change taking effect immediately.
- **FR-003**: Users MUST be able to change the interface language between Czech and English, with the change taking effect immediately across interface text.
- **FR-004**: The chosen appearance and interface language MUST be saved to the user's account and apply on every device. The saved choices are authoritative when a signed-in user opens the application; the copy kept in the browser only applies them before the saved values arrive. Changes made while signed out affect only that browser and MUST NOT be written to the account. While the account has no saved value, the browser's current value stays in effect until the user's next change is saved.

#### Scenario: Switching to light appearance

- **GIVEN** the settings are open
- **WHEN** the user selects the light appearance
- **THEN** the interface immediately switches to light appearance and the choice applies on the next visit

#### Scenario: Switching to dark appearance

- **GIVEN** the settings are open
- **WHEN** the user selects the dark appearance
- **THEN** the interface immediately switches to dark appearance and the choice applies on the next visit

#### Scenario: Switching the interface language

- **GIVEN** the settings are open
- **WHEN** the user selects a different interface language
- **THEN** interface text is presented in the selected language and the choice applies on the next visit

#### Scenario: Preferences follow the user to another device

- **GIVEN** a user who has previously chosen an appearance and language
- **WHEN** they open the application on a different device and sign in
- **THEN** their chosen appearance and language are applied

#### Scenario: Account preferences override device-local choices at sign-in

- **GIVEN** a device whose appearance or language was changed while signed out, or by another user of the device
- **WHEN** the user signs in
- **THEN** the appearance and language saved for their account are applied, replacing the device-local choice, which is never written to the account

#### Scenario: Account with no saved preference yet

- **GIVEN** a device whose locally remembered appearance or language differs from the account
- **WHEN** the user signs in and their account has no saved value yet
- **THEN** the device's current choice remains in effect until the user's next explicit change is saved

### Requirement: Change password using only the signed-in session

A member SHALL be able to change their password from settings by entering a new password, repeating it, and saving. The signed-in session authorizes the change: no current password is asked for.

- **FR-005**: Users MUST be able to change their password from settings.
- **FR-006**: The password change MUST require only the new password and its matching confirmation. The signed-in session authorizes the change and the user MUST NOT be asked for their current password.
- **FR-007**: A new password MUST meet the password rule of [auth-account-access](../auth-account-access/spec.md) (FR-016) and be confirmed by a repeated entry that matches, otherwise the change MUST NOT proceed.
- **FR-008**: A password change rejected by the system MUST be reported with a clear message. The password stays unchanged and the entered values are kept, so the user can retry.
- **FR-008a**: A successful password change MUST be confirmed with a message next to the form, and the fields MUST be cleared.

#### Scenario: Successful password change

- **GIVEN** the settings are open
- **WHEN** the user supplies a compliant new password and a matching confirmation
- **THEN** the password is changed, a confirmation is shown, the fields are cleared, and signing in works only with the new password

#### Scenario: Weak or mismatched new password

- **GIVEN** the new-password fields
- **WHEN** the new password does not meet the strength requirement or the repeated entry does not match
- **THEN** the change does not proceed and the unmet requirement is indicated

#### Scenario: Rejected password change

- **GIVEN** the settings are open
- **WHEN** the user submits a password change that the system rejects
- **THEN** a clear failure message is shown, the password stays unchanged, and the entered values are kept

### Requirement: Update the display name

A member SHALL be able to edit and save the display name that other people see.

- **FR-009**: Users MUST be able to change the display name that is visible to other users. It MUST have 1 to 30 characters after leading and trailing spaces are removed.

#### Scenario: Editing the display name

- **GIVEN** the settings are open
- **WHEN** the user edits their display name and saves
- **THEN** the new display name is stored and shown in the sidebar
- **AND** a failed save is reported and the last saved name stays in effect

### Requirement: Personal settings is a clearly indicated navigation destination

The application SHALL give the user access to their personal settings, separate from workspace settings, through the profile control in the navigation (the user's name). While personal settings are open, the profile control SHALL be highlighted like a selected menu item, and no other navigation item SHALL be.

- **FR-001**: The application MUST give the user access to their personal settings, separate from workspace settings.
- **FR-013**: The profile control MUST behave like the other navigation items: while personal settings are open, it MUST be shown as selected and every other item, including Settings, as not selected.

#### Scenario: Profile control highlights when personal settings opens

- **GIVEN** the user is on a workspace page
- **WHEN** they open their personal settings from the profile control
- **THEN** the profile control is shown in the selected (highlighted) state and every other navigation item is shown de-selected

#### Scenario: Workspace Settings item is not selected in personal settings

- **WHEN** the user is viewing their personal settings
- **THEN** the workspace-level Settings navigation item is not shown as selected

#### Scenario: Leaving personal settings de-selects the profile control

- **GIVEN** the user is viewing their personal settings
- **WHEN** they navigate to a different section
- **THEN** the profile control returns to the de-selected state and the destination section's navigation item becomes highlighted

### Requirement: No email change or account deletion from settings

Settings SHALL show the email address as read-only account information: the user SHALL NOT be able to change their email address or delete their own account.

- **FR-010**: The user MUST NOT be able to change their email address.
- **FR-011**: The user MUST NOT be able to delete their own user account.

#### Scenario: Email is read-only and the account cannot be deleted

- **GIVEN** the settings are open
- **WHEN** the user views their account information
- **THEN** the email address is shown as read-only account information — there is no control to change it, and there is no control to delete the account

### Requirement: Failed settings saves are reported and revert

When a settings change cannot be saved, the application SHALL inform the user and keep the last saved values, so that what the user sees matches what applies on the next visit.

- **FR-012**: When a settings change cannot be saved, the application MUST inform the user. An appearance or language change that was applied immediately MUST revert to the last saved choice.

#### Scenario: Save failure reverts an applied change

- **GIVEN** an appearance or language change that was applied immediately
- **WHEN** saving the change cannot be completed (for example, connectivity is lost)
- **THEN** the user is informed and the interface reverts to the last saved choice
