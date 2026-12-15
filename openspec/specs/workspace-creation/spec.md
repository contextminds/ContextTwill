# Workspace Creation Specification

## Purpose

How a signed-in user creates a workspace from a customization template and opens it.

## Requirements

### Requirement: Discover workspace templates

The creation page SHALL request the available template IDs from `GET /scripts/customizations.php` and SHALL offer the IDs returned in a valid JSON array of strings. The request SHALL carry the signed-in user's Bearer token in the `Authorization` header. Submitting the form SHALL require an available template, a workspace name, and an organization name.

The templates are the folders with a `customization.json` in `/opt/twill/customizations` of the `twill-apache` container. An ID SHALL contain only letters, digits, `_`, and `-`, and SHALL equal `model.typeId` of the file. The endpoint SHALL require a signed-in user and answer HTTP `401` without one, `404` for an unknown ID, and `500` for a template that is not a valid Customization File.

#### Scenario: Template IDs are available
- **WHEN** the user opens the page and the endpoint returns a nonempty JSON array of template IDs
- **THEN** the user can select a returned ID and enter both names
- **AND** the form can be submitted only with a selection and both nonblank names

#### Scenario: No templates are defined
- **WHEN** the list endpoint returns HTTP 404 or a successful empty JSON array
- **THEN** the page explains that the workspace cannot be created because no templates are defined
- **AND** the user cannot submit a creation request

#### Scenario: Template list cannot be loaded
- **WHEN** the list request fails or returns data other than an array of strings
- **THEN** the page shows an error, offers to load the templates again, and prevents submission

### Requirement: Initialize and open the workspace

On submission, the system SHALL fetch the selected template from `GET /scripts/customizations.php?t={id}` with the signed-in user's Bearer token in the `Authorization` header. It SHALL create a workspace only after obtaining HTTP 200 and a customization document usable with the supplied names. The workspace SHALL have the supplied name. Its Customization File SHALL be the selected template with `workspaceName` and `companyName` set to the supplied workspace and organization names. The system SHALL open the new workspace's dashboard after the Customization File is saved.

#### Scenario: Workspace is created from a valid template
- **WHEN** the selected template is valid and both the workspace and its Customization File are saved
- **THEN** the signed-in user owns the new workspace, whose Customization File is the template with both supplied names
- **AND** the dashboard opens in that workspace and uses its configuration

#### Scenario: Template is invalid
- **WHEN** the selected template request returns a status other than HTTP 200 or its body cannot produce a valid customization
- **THEN** the form says the template is invalid and asks the user to contact an administrator for review
- **AND** no workspace is created

#### Scenario: Workspace creation is rejected
- **WHEN** the creation API rejects the workspace request
- **THEN** the form displays the creation error
- **AND** nothing is saved and the dashboard does not open

#### Scenario: Creation cannot be confirmed

- **WHEN** the creation request ends with a network failure, a timeout, or a server error
- **THEN** the form says that the creation could not be confirmed, because the workspace may exist

#### Scenario: Session expired

- **WHEN** a request of the form is answered with HTTP `401`
- **THEN** the form says that the session expired and offers a link to sign-in, and the filled form stays visible

#### Scenario: Creation progress stays visible
- **WHEN** the user submits the creation form and the request is in progress
- **THEN** the filled form stays visible with a progress indicator and its inputs are unavailable
- **AND** the indicator stays visible until the dashboard opens
- **AND** if creation fails, the indicator gives way to the error; if only opening the dashboard fails, the form links to the new workspace

#### Scenario: Submission is already in progress
- **WHEN** the user attempts to submit the form again before the current attempt finishes
- **THEN** no other workspace is created

### Requirement: Recover from a settings write failure

If the Customization File cannot be saved after the workspace is created, the system SHALL try to delete the new workspace, report the failure, and say whether the workspace was removed. It SHALL NOT open the workspace.

#### Scenario: Removal is confirmed
- **WHEN** the Customization File cannot be saved and the new workspace is deleted
- **THEN** the form reports that settings could not be saved and that the new workspace was removed
- **AND** the user can correct or retry their submission

#### Scenario: Removal cannot be confirmed
- **WHEN** the Customization File cannot be saved and the removal of the new workspace cannot be confirmed
- **THEN** the form reports the settings failure, explains that the workspace may still exist, and includes its ID for follow-up

### Requirement: Require a master key for protected workspace creation

The workspace creation form SHALL require a masked, nonblank Master key field when `protectedOperations.workspaceCreation` is true. It SHALL send the entered value unchanged as `masterKey` in the authenticated `POST /api/workspace` form. When the flag is false, the form SHALL hide the input and omit the field.

#### Scenario: Other inputs are valid and a required key is missing

- **GIVEN** workspace creation protection is enabled
- **WHEN** the user supplies a template, workspace name, and organization name but leaves Master key blank
- **THEN** the form identifies the missing key and does not send the workspace creation request

#### Scenario: Workspace creation is forbidden

- **WHEN** the backend returns HTTP `403` to the authenticated workspace creation request
- **THEN** the form reports the denial and lets the user correct the key and submit again
- **AND** the user stays signed in and nothing is saved

#### Scenario: Workspace creation protection is disabled

- **WHEN** a signed-in user submits a valid workspace creation form with its protection flag disabled
- **THEN** the request omits `masterKey` regardless of the sign-up flag

### Requirement: Keep the workspace creation key in transient form state

The frontend SHALL keep the entered key in transient form state, clear it on success or when the form is left, and send it only to the workspace creation operation.

#### Scenario: The workspace is created and customized

- **WHEN** a protected workspace creation request succeeds
- **THEN** the frontend clears the key and continues saving the selected customization
- **AND** the requests for the template and the Customization File do not contain the key
