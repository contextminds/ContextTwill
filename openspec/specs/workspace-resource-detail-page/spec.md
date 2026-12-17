# Item Page Specification

## Purpose

A page with the detail of one knowledge-base item at its own address, so that members can share a link to the item and explore related items from there. The address calls the item a resource.

## Requirements

### Requirement: Open a resource by URL within its workspace

The application SHALL resolve the resource identified by the `uri` query parameter at `/w/{workspaceId}/resource` under the access and configuration of that workspace. It SHALL accept a fully encoded query value or a directly pasted HTTP(S) resource URI and preserve percent escapes that belong to the resource URI. It SHALL render the read-only detail in the workspace's main content area with the standard workspace title bar and navigation. The detail SHALL provide the same applicable content and related-item controls as the item-detail sidebar for that resource.

To link to an item, use the address of the Twill installation and the ID of the item's workspace:

```text
https://{hostname}/w/{workspaceId}/resource?uri={encodedResourceUri}
```

Percent-encode the entire resource URI as one query parameter value, in JavaScript with
`encodeURIComponent(resourceUri)`. Existing escapes such as `%20` and `%26` become `%2520` and `%2526` in the link.
Decoding the query value once restores the original resource URI.

For the resource URI `http://rknown.com/data/RKnownObject/graph-123/Budget%20for%20R%26D` in workspace `ws-123`, the link is

```text
https://twill.example.com/w/ws-123/resource?uri=http%3A%2F%2Frknown.com%2Fdata%2FRKnownObject%2Fgraph-123%2FBudget%2520for%2520R%2526D
```

A resource URI that consists only of letters, digits, `-`, `.`, `_`, `~`, `:`, `/` and percent escapes MAY instead be appended
to `?uri=` unchanged. Document extraction creates resource URIs in this form. For the resource URI above, that link is

```text
https://twill.example.com/w/ws-123/resource?uri=http://rknown.com/data/RKnownObject/graph-123/Budget%20for%20R%26D
```

#### Scenario: Open a shared URL

- **GIVEN** a workspace member with access to the linked resource
- **WHEN** they open `/w/{workspaceId}/resource?uri={uri}` directly
- **THEN** the page shows that resource's name, type, summary, configured properties, notes and their source links, and related-item controls as applicable
- **AND** the workspace title bar and desktop sidebar or mobile navigation equivalent are visible

#### Scenario: Preserve characters in the resource URI

- **WHEN** the member opens a link for a resource whose URI contains characters such as `#`, `&`, `+`, or `%` encoded in the query parameter
- **THEN** the page resolves the original resource URI, preserving those characters

#### Scenario: Paste an escaped resource URI directly

- **GIVEN** an HTTP(S) resource URI that includes escapes such as `%20` or `%26`
- **WHEN** the member pastes it directly as the value of `uri`
- **THEN** the application preserves those escapes and opens the same resource as a link with the whole query value encoded

#### Scenario: Handle a missing or empty resource parameter

- **WHEN** a member opens the resource page without a `uri` parameter or with an empty value
- **THEN** a centered message in the main area explains that the link does not identify a resource
- **AND** workspace navigation remains available

#### Scenario: Handle an unavailable resource

- **WHEN** the requested resource cannot be resolved within the workspace because it is missing or inaccessible
- **THEN** a centered message in the main area reports that the resource is unavailable
- **AND** workspace navigation remains available

#### Scenario: Retry a failed detail request

- **WHEN** a retryable error interrupts loading the requested resource
- **THEN** the detail shows an error with a retry control for the same resource

### Requirement: Explore related resources using the detail history

The application SHALL replace the current detail on the same page when the member selects a related resource and update the URL to that resource. The detail header SHALL provide a Back control whenever the current visit has a previous resource. Back SHALL restore the previous detail, including its related-item filter and loaded results, and update the URL. These transitions SHALL use the detail's history without adding browser history entries.

#### Scenario: Follow related resources and return one step at a time

- **GIVEN** a member opened resource A, applied a related-item filter and loaded additional results
- **WHEN** they follow related resources from A to B to C and activate Back in the detail header twice
- **THEN** the page and its URL show B after the first Back action and A after the second
- **AND** A's applied filter and previously loaded results are restored
- **AND** the detail header has no Back control at A, the start of this visit

#### Scenario: Return from a failed related-resource lookup

- **GIVEN** a member follows a related resource from a loaded detail
- **WHEN** the destination fails to load or is unavailable
- **THEN** the detail header still offers Back to the previous resource

#### Scenario: Reopen the current resource from its URL

- **GIVEN** a member has followed a related resource from A to B
- **WHEN** they refresh the page or open its current URL in a new tab
- **THEN** the page opens B as the start of a fresh detail history

#### Scenario: Use browser Back after following a related resource

- **GIVEN** a member entered the resource page from another page in the same tab and followed a related resource
- **WHEN** they activate the browser's Back control
- **THEN** the browser returns to the page they visited before entering the resource detail
