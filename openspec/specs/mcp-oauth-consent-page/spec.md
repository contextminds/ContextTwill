# MCP OAuth Consent Page Specification

## Purpose

Let Twill users sign in and decide whether a remote MCP client may use their Twill permissions for a selected period.

## Requirements

### Requirement: Load the browser-bound authorization request

The public `/oauth` page SHALL use the opaque `request_id` to load consent details from `/scripts/oauth/consent.php` on the Twill origin with same-origin cookies. The page SHALL display the client-supplied name as plain text and SHALL NOT display the callback host. It SHALL explain that the application can read and write through MCP within the user's current Twill permissions. The page SHALL present its interface and errors in Czech and English, using Twill's light and dark themes.

#### Scenario: A client opens a valid request
- **WHEN** the browser opens `/oauth?request_id=<opaque-id>` and the consent API returns the details
- **THEN** the page identifies the application and explains the access being requested
- **AND** the page doesn't show the callback host

#### Scenario: A visitor opens a missing or unusable request
- **WHEN** the request ID is absent, the browser binding is rejected, or the request is invalid, expired, or completed
- **THEN** the page explains that the connection must be restarted from the client
- **AND** the user stays signed in to Twill

### Requirement: Sign in and continue the same authorization request

The page SHALL verify a stored Twill bearer token with `GET /api/user`. For a missing token or HTTP 401 it SHALL offer Twill's email and password sign-in through `POST /api/login` and store a successful login as a normal Twill session. Successful sign-in SHALL continue the current consent request and require a separate authorization decision.

#### Scenario: A valid stored session opens consent
- **WHEN** the stored Twill token is accepted
- **THEN** the user can review and decide the consent request immediately

#### Scenario: Sign-in fails and the user tries again
- **WHEN** a signed-out visitor submits unsuccessful credentials and then signs in successfully
- **THEN** the page shows the sign-in error and allows correction
- **AND** after successful sign-in, the page shows consent for the same authorization request

#### Scenario: The stored session cannot be checked
- **WHEN** the session check fails due to a transport error or a response other than success or HTTP 401
- **THEN** the page preserves the stored session and offers a retry
- **AND** the visitor can decline the valid authorization request

### Requirement: Choose a lifetime and submit a consent decision

The page SHALL offer the durations returned by the consent API and preselect its default. The supported choices are 1 hour, 1 day, 1 week, 2 weeks, and 1 month (30 days), with 30 days as the default. The selected duration SHALL apply to the client's access token. The page SHALL allow denial at both sign-in and consent. Both decisions SHALL send the request ID and CSRF token to the consent API as same-origin JSON. Approval SHALL also send the Twill login bearer in the Authorization header and the chosen duration in minutes. The page SHALL prevent duplicate submissions and navigate to the callback URL returned by the consent API after a successful decision. Twill login tokens SHALL stay out of URLs and callbacks.

#### Scenario: A signed-in user approves a selected duration
- **WHEN** the user approves after selecting one of the five offered durations
- **THEN** the consent API receives that duration in minutes with the approval and the Twill bearer
- **AND** the browser follows the callback URL supplied by the consent API

#### Scenario: A signed-out user declines
- **WHEN** the user selects Decline while the sign-in form is displayed
- **THEN** the consent API receives the denial without a login token or duration
- **AND** the browser follows the denial callback URL supplied by the consent API

### Requirement: Recover from a failed decision submission

The page SHALL clear an expired Twill session on HTTP 401 during approval and offer sign-in again for the same request while it remains valid. It SHALL allow the user to revise the duration after an HTTP 400. It SHALL preserve the session on HTTP 403, 404, or 410 and guide the user to restart from the client. If a network error or HTTP 5xx leaves the outcome unconfirmed, the page SHALL explain that uncertainty and offer a retry while the request can still be used.

#### Scenario: The Twill session expires during approval
- **WHEN** the consent API returns HTTP 401 for an approval
- **THEN** the page allows the user to sign in again and review the same consent request

#### Scenario: The decision cannot be confirmed
- **WHEN** an attempt to send a decision encounters a network error or receives HTTP 5xx
- **THEN** the page reports that the decision could not be confirmed and offers a retry
- **AND** if the retry returns HTTP 410, the page explains that the request expired or was already completed and that the user can restart from the client

#### Scenario: The selected duration is rejected
- **WHEN** the consent API returns HTTP 400 for a duration that the user can revise
- **THEN** the page shows a validation error and allows the user to choose a duration and approve again

### Requirement: Serve the public OAuth discovery documents

In a Twill installation, `/.well-known/oauth-protected-resource` and `/.well-known/oauth-authorization-server` SHALL return the corresponding JSON metadata with HTTP 200 at those public URLs. A direct browser visit to `/oauth` SHALL open the consent page.

#### Scenario: A client requests discovery metadata and opens the browser flow
- **WHEN** the client requests the two public discovery URLs on the Twill origin
- **THEN** the protected-resource JSON contains `resource` and `authorization_servers`
- **AND** the authorization-server JSON contains `issuer` and `authorization_endpoint`
- **AND** opening `/oauth` directly reaches the consent page
