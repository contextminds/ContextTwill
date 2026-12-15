# Knowledge Base Resource Lookup Specification

## Purpose

How the PHP scripts read the details of knowledge-base items from the backend: in batches the backend accepts, and without ever passing off a failure as an empty or partial result. The lookup is `getResources()` in `twill-apache/scripts/cm_backend_client.php`.

## Requirements

### Requirement: Resource descriptions are fetched in batches under the backend cap
When the PHP scripts describe resources by URI through the backend's `POST /api/resources`, they SHALL send at most 100 `uri`
values per request, splitting a longer list into consecutive batches that each carry every requested scope. The combined result
MUST contain the descriptions from all batches in request order. An empty URI list MUST return an empty result without a backend
request.

#### Scenario: More URIs than the cap are all described
- **WHEN** a caller asks for descriptions of 250 resource URIs
- **THEN** 3 requests are sent, with 100, 100 and 50 URIs, each with the caller's scopes, and all 250
  descriptions are returned in the order requested

#### Scenario: Exactly the cap is one request
- **WHEN** a caller asks for descriptions of 100 resource URIs
- **THEN** a single request is sent

#### Scenario: Nothing to describe
- **WHEN** a caller asks for descriptions of an empty URI list
- **THEN** an empty list is returned and no request is sent

### Requirement: A failed resource lookup is never returned as data
If any batch of a resource lookup fails (non-2xx response, transport failure, or a body that is not a list of descriptions), the
scripts MUST report the whole lookup as failed, with the failing request's details available to the caller, and MUST NOT
return the backend's error body or the descriptions from the batches that succeeded.

#### Scenario: Over-cap rejection is not read as resources
- **WHEN** the backend answers a describe request with HTTP 400 and the body `{"code":"InvalidArgument","message":"..."}`
- **THEN** the lookup reports failure and the caller receives no resource list

#### Scenario: One failing batch fails the lookup
- **WHEN** a lookup of 250 URIs succeeds for the first batch and the second batch fails
- **THEN** the lookup reports failure carrying the second batch's error, and no partial list of 100 descriptions is returned

### Requirement: Strategy context returns every strategy item and reports failed fetches
The `knowledge_base_get_strategy_context` tool SHALL return every strategy item that matches its listing, regardless of how many
items the workspace holds, up to the listing limit of 500. When listing or describing the strategy items fails, the tool MUST
return an error result (`error` plus a `detail` with the HTTP status and a message) instead of an empty strategy context; a
transport-level failure's detail MUST NOT include the backend's address.

#### Scenario: Workspace with more strategy items than one describe request allows
- **WHEN** a workspace holds 352 current strategy items and the tool is called with all categories requested
- **THEN** all 352 items are returned, grouped by strategic category, and `summary.totalItems` is 352

#### Scenario: Failed describe is an error, not an empty strategy
- **WHEN** the backend rejects the describe request for the strategy items
- **THEN** the tool result carries `error` and `detail.httpCode` of the rejection, has no `summary`, and over MCP is marked
  `isError: true`

#### Scenario: Transport failure detail is redacted
- **WHEN** the describe request fails before any HTTP response (connection refused to the backend's internal address)
- **THEN** the tool's error detail says the request failed before receiving a response and does not contain that address
