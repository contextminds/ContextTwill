# Public Runtime Configuration Endpoint Specification

## Purpose

The endpoint that tells the frontend, before anyone signs in, which operations of the installation need the master key and whether the backend sends email.

## Requirements

### Requirement: Resolve public flags from the installation's settings

The endpoint SHALL read three settings independently of each other. Each is `false` unless set to another boolean:

| Response field | Environment variable of `twill-apache` | Setting in `local.env` |
| --- | --- | --- |
| `protectedOperations.signUp` | `PROTECTED_OPERATIONS_SIGN_UP` | `TWILL_PROTECTED_OPERATIONS_SIGN_UP` |
| `protectedOperations.workspaceCreation` | `PROTECTED_OPERATIONS_WORKSPACE_CREATION` | `TWILL_PROTECTED_OPERATIONS_WORKSPACE_CREATION` |
| `backendEmailEnabled` | `BACKEND_EMAIL_ENABLED` | `TWILL_BACKEND_EMAIL_ENABLED` |

`compose.yaml` SHALL pass the same three values to the backend, so that the forms match what the backend enforces.

#### Scenario: An installation sets none of the flags

- **WHEN** a client requests the configuration with none of the flags set
- **THEN** all three booleans in the response are `false`

#### Scenario: One operation is protected

- **WHEN** only `TWILL_PROTECTED_OPERATIONS_SIGN_UP` is set to `true`
- **THEN** the response contains `protectedOperations.signUp` set to `true` and `protectedOperations.workspaceCreation` set to `false`

#### Scenario: Backend email is enabled

- **WHEN** `TWILL_BACKEND_EMAIL_ENABLED` is set to `true`
- **THEN** the response contains `backendEmailEnabled` set to `true`

#### Scenario: A value is not a boolean

- **WHEN** one of the environment variables cannot be parsed as a boolean
- **THEN** the request fails with HTTP `500`
- **AND** the server log names the setting and omits its value

### Requirement: Publish only allowlisted public data

The successful JSON response SHALL contain only the `protectedOperations` object with its two boolean fields `signUp` and `workspaceCreation`, plus the top-level boolean `backendEmailEnabled`. The endpoint SHALL exclude master keys, SMTP configuration, credentials, and unrelated settings from the response and its diagnostics.

#### Scenario: The installation has other settings

- **WHEN** a client requests the configuration of an installation with other settings and a master key
- **THEN** the response contains only the two booleans under `protectedOperations` and the top-level `backendEmailEnabled` boolean

### Requirement: Serve runtime configuration without HTTP caching

Apache SHALL serve `GET /scripts/runtime-config.php` without authentication and not replace it with the frontend's fallback page. On success it SHALL return HTTP `200`, `Content-Type: application/json`, and `Cache-Control: no-store`. The endpoint SHALL omit `ETag`.

#### Scenario: An anonymous client requests the flags

- **WHEN** a client sends a GET to `/scripts/runtime-config.php` without authentication
- **THEN** Apache returns HTTP `200` with the current JSON and `Cache-Control: no-store`

#### Scenario: A flag changes between requests

- **WHEN** a client sends a new GET after the effective configuration changes
- **THEN** Apache returns HTTP `200` with the updated flags and no `ETag` header
