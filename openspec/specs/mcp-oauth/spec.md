# MCP OAuth Specification

## Purpose

Allow local and remote MCP clients to obtain a time-limited Twill bearer token through browser consent and an OAuth authorization code exchange protected by PKCE.

## Requirements

### Requirement: MCP OAuth discovery

When OAuth is configured, the MCP endpoint SHALL return an HTTP 401 bearer challenge with an absolute `resource_metadata` URL at the configured canonical origin when its credentials are missing, invalid, or expired. The protected resource metadata SHALL identify the canonical MCP URL and its same-origin authorization server. The authorization server metadata SHALL advertise authorization, token exchange, dynamic registration, and PKCE S256 for the authorization code grant.

#### Scenario: Client discovers where to authorize

- **WHEN** a client sends an unauthenticated MCP request
- **THEN** it receives HTTP 401 with a `WWW-Authenticate` bearer challenge pointing to `/.well-known/oauth-protected-resource`
- **AND** the two well-known URLs return JSON identifying the MCP resource, its issuer, and the OAuth endpoints.

### Requirement: HTTP OAuth on loopback

Twill SHALL support the authorization server, browser consent page, and MCP endpoint at one explicitly configured HTTP origin with host `localhost`, `127.0.0.1`, or `[::1]` for a deployment whose listener is exposed only on loopback. The bearer discovery challenge, metadata, issuer, and advertised endpoint URLs SHALL use the configured scheme, host, and port. Twill SHALL require HTTPS for every non-loopback OAuth origin. In both modes the consent request SHALL remain browser-bound and protected by same-origin and CSRF checks. The browser-binding cookie SHALL use `HttpOnly` and `SameSite` in both modes and SHALL use `Secure` with HTTPS.

#### Scenario: Local client completes authorization over HTTP

- **WHEN** a local client connects to a loopback-only Twill installation configured with `http://127.0.0.1:8080`
- **THEN** its discovery challenge and metadata advertise the configured HTTP origin and port
- **AND** the browser can submit consent and the client can exchange the code and use the resulting bearer token through the same origin.

#### Scenario: Non-loopback HTTP is configured

- **WHEN** the configured OAuth origin uses HTTP with a LAN address or a public hostname
- **THEN** Twill rejects that OAuth origin and does not advertise it in its discovery challenge.

### Requirement: Public client registration and authorization request validation

The authorization server SHALL accept dynamic registration for public clients with a declared set of redirect URIs and return a generated `client_id`. It SHALL retain the registered redirect URIs and the supplied display name when present.

When `grant_types` is omitted, the server SHALL default to `["authorization_code"]`. When supplied, `grant_types` SHALL be a JSON array of non-empty strings that contains `authorization_code`. The server SHALL ignore additional grant types and SHALL store and return `["authorization_code"]` as the registered `grant_types`. It SHALL reject malformed values and arrays without `authorization_code` with HTTP 400 `invalid_client_metadata`.

Authorization requests SHALL use `response_type=code`, an exact registered redirect URI, and a valid S256 challenge. If supplied, the resource indicator SHALL identify this MCP endpoint, optionally with a single `workspace` query parameter. The server SHALL reject requests for OAuth scopes.

#### Scenario: Client requests authorization code and refresh token grants

- **WHEN** a public client submits otherwise valid registration metadata with `grant_types` set to `["authorization_code", "refresh_token"]`
- **THEN** the server returns HTTP 201 with a generated `client_id` and `grant_types` set to `["authorization_code"]`.

#### Scenario: Client requests only an unsupported grant

- **WHEN** a public client submits registration metadata with `grant_types` set to `["refresh_token"]`
- **THEN** the server returns HTTP 400 `invalid_client_metadata`.

#### Scenario: Client opens a valid authorization request

- **WHEN** a registered client starts authorization with a matching redirect URI and a valid S256 challenge
- **THEN** the server directs the browser to the Twill consent page with a short-lived authorization request identifier.

#### Scenario: Redirect URI or challenge is invalid

- **WHEN** the client supplies an unregistered redirect URI or omits a valid S256 challenge
- **THEN** the server rejects the authorization request and issues no code
- **AND** it does not redirect to an unregistered URI.

### Requirement: Twill user consent and lifetime selection

The consent API (`consent.php`) SHALL return the display name and allowed duration choices for an active browser-bound authorization request. The server SHALL require a valid Twill login token to approve consent and SHALL accept only 60, 1440, 10080, 20160, or 43200 minutes. The consent information SHALL designate 43200 minutes as the default. The API SHALL return a callback URL using the registered redirect URI and preserve the original OAuth `state` when present.

#### Scenario: User grants access

- **WHEN** an authenticated Twill user approves a valid request with an allowed duration
- **THEN** the API returns the client callback URL with a short-lived authorization code and the original `state` when supplied.

#### Scenario: User declines access

- **WHEN** the user declines a valid authorization request
- **THEN** the API returns the registered callback URL with `error=access_denied` and the original `state` when supplied
- **AND** no code or token is issued.

#### Scenario: Consent cannot be approved

- **WHEN** the authorization request has expired, the browser binding is invalid, the user's Twill login token is invalid, or the submitted duration is unsupported
- **THEN** the API reports the error and issues no code.

### Requirement: Single-use code exchange and direct Twill bearer token

The token endpoint SHALL accept a form-encoded `authorization_code` exchange. It SHALL verify the code lifetime, client ID, exact redirect URI, and S256 verifier, and SHALL verify the resource indicator against the authorization request when present. A verified code SHALL be consumed atomically before requesting a token. The endpoint SHALL request an exclusive token from the backend (`POST /api/user/new-token` with `exclusive=true`) for the authorized user and approved lifetime and return that token directly as the OAuth `access_token` with type `Bearer` and expiry in seconds. The endpoint SHALL issue no refresh token and SHALL reject other grant types.

#### Scenario: Registered client exchanges the code

- **WHEN** the registered client submits a valid code, matching redirect URI, matching resource when present, and the correct verifier
- **THEN** the endpoint obtains the exclusive token from the backend and returns the same token as the access token with a fixed lifetime based on the approved duration.

#### Scenario: A code is replayed or an exchange fails validation

- **WHEN** an exchange uses an expired or consumed code, an incorrect verifier, or mismatched client, redirect URI, or resource
- **THEN** the endpoint returns an OAuth error and issues no token
- **AND** parallel valid exchanges of one code can trigger at most one request to issue a backend token.

### Requirement: MCP access uses the user's Twill permissions

The MCP endpoint SHALL accept the issued token in the Authorization bearer header and apply Twill's user and workspace access rules. It SHALL reject expired or invalid tokens even when an MCP transport session already exists. It SHALL also accept any other valid Twill bearer token.

#### Scenario: User can invoke MCP until the exclusive token expires

- **WHEN** the client makes MCP requests using the issued token
- **THEN** it can invoke MCP tools within the user's Twill permissions while the token is valid
- **AND** a request after fixed expiry receives the bearer discovery challenge.
