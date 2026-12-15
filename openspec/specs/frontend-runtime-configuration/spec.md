# Frontend Runtime Configuration Specification

## Purpose

How the frontend learns the public settings of the installation that decide how sign-in, registration, and workspace creation behave. [apache-public-runtime-configuration](../apache-public-runtime-configuration/spec.md) describes the endpoint.

## Requirements

### Requirement: Read public runtime flags

The frontend SHALL make one same-origin GET to `/scripts/runtime-config.php` when the user first opens sign-in, registration, the no-workspace page, the workspace creation page, or the workspace switcher flyout in a loaded application. These surfaces SHALL share the in-flight request and reuse its resolved configuration or error in memory across client-side navigation. A valid HTTP `200` response SHALL contain `protectedOperations.signUp`, `protectedOperations.workspaceCreation`, and the top-level `backendEmailEnabled` as JSON booleans. The frontend SHALL bypass HTTP caching and exclude the URL from service worker caching. The request SHALL time out after 15 seconds. After a successful load the frontend SHALL use the browser Cache API to store only the three validated flags, replacing the stored entry. Failure to write the cache SHALL leave the valid network configuration usable. Registration and workspace creation SHALL prevent submission while the configuration is unresolved. Credential sign-in SHALL remain available. The runtime flag `backendEmailEnabled` SHALL be the sole source for the frontend's email-mode decisions.

#### Scenario: Either operation can be protected independently

- **WHEN** the server returns a valid document with exactly one protection flag set to `true`
- **THEN** the frontend applies each flag only to its corresponding operation

#### Scenario: Client-side navigation reuses the loaded configuration

- **GIVEN** sign-in loaded a valid runtime configuration
- **WHEN** the user navigates to registration or workspace creation within the loaded application
- **THEN** the destination uses the same validated flags without a new configuration request

#### Scenario: A new page load picks up a changed flag

- **WHEN** a flag of the installation changes and the user reloads the page and opens an affected page
- **THEN** the frontend makes a fresh request, uses the updated flag, and replaces the cached flags

### Requirement: Handle unavailable and invalid configuration

If the request fails at the transport layer, times out, or returns HTTP `502`, `503`, or `504`, the frontend SHALL read the last saved flags from the browser Cache API and validate them before use. It SHALL report a configuration error if those flags are absent, unreadable, or invalid. Redirects, invalid payloads, and other non-`200` responses SHALL result in a configuration error without consulting the cache. Registration and workspace creation SHALL show the error and prevent submission. The sign-in page SHALL keep credential submission available and show the password recovery link only when the active validated flags enable it. The frontend SHALL neither retry the request automatically nor offer an in-page retry action.

#### Scenario: Configuration is unavailable and valid cached flags exist

- **GIVEN** the browser has saved a valid runtime configuration
- **WHEN** a new configuration request fails, times out, or returns HTTP `502`, `503`, or `504`
- **THEN** the frontend uses the cached flags for the affected pages
- **AND** it sends no further configuration request until the application is reloaded

#### Scenario: Configuration is unavailable without valid cached flags

- **WHEN** the configuration request fails, times out, or returns HTTP `502`, `503`, or `504` and the browser has no usable cached entry
- **THEN** registration and workspace creation show a configuration error and prevent submission

#### Scenario: A web page is returned for the runtime URL

- **WHEN** the URL returns HTTP `200` with HTML instead of the expected JSON object
- **THEN** the form shows a configuration error and prevents submission even if a cached entry exists

#### Scenario: Sign-in is usable when configuration cannot be loaded

- **WHEN** the runtime loader reports a configuration error on sign-in
- **THEN** the user can still sign in with credentials
- **AND** the registration and password recovery links are absent

#### Scenario: A reload after recovery uses fresh settings

- **WHEN** the endpoint recovers and the user reloads an affected page
- **THEN** the frontend uses the fresh flags and updates the cached entry
