/**
 * The one backend call the document graph view makes: `GET /api/graphs/{graphId}/data`
 * (openspec change `document-graph-visualizer`, design.md D11).
 *
 * THE CONTRACT IS AN ONTOLOGY, NOT A JSON SCHEMA. `openapi.yaml`'s schema for this response is
 * literally `{}`; the real contract is `../bm-docs/datamodels/graph-schema.ttl` and the SHACL
 * shapes beside it. This module therefore returns the body as `unknown` and hands the shape
 * question to `parse.ts` (D3), whose assumptions `tests/live/graph-view.live.test.ts` asserts
 * against a real payload.
 *
 * WHY SESSION EXPIRY IS NARROWED TO {401} (spec FR-022, and the lesson feature 009 learned):
 * `authFetch` defaults to treating BOTH 401 and 403 as session expiry — clear the session,
 * redirect to /sign-in?reason=expired. A 403 from this endpoint is a real authorization
 * outcome: this member may not read this document's data. Left at the default, opening a
 * shared link to a document you lack rights to would SIGN YOU OUT. It must surface as the
 * page's own "no access" state instead, with the member still signed in.
 */

import { authFetch } from '$lib/auth';

/**
 * Mirrors `LibraryApiError`/`ShellApiError`'s shape and message format, with ONE deliberate
 * widening: `status` is nullable. A response that arrives fine but whose body will not parse
 * has no meaningful HTTP status to report — carrying the response's own `200` made the page
 * render "The backend answered with status 200." underneath a heading saying loading failed.
 * `null` means "the transport said nothing useful", which the store maps to `httpStatus: null`
 * and the page renders as `graph_state_error_body_unknown` ("The graph content could not be
 * read"). A genuine non-OK response still carries its real status.
 */
export class GraphDataError extends Error {
  readonly endpoint: string;
  readonly status: number | null;

  constructor(endpoint: string, status: number | null) {
    super(
      status === null
        ? `${endpoint} returned a body that could not be read`
        : `${endpoint} failed with status ${status}`
    );
    this.name = 'GraphDataError';
    this.endpoint = endpoint;
    this.status = status;
  }
}

/** See this module's header: 403 is a real refusal here, never session expiry. */
const SESSION_EXPIRY_STATUSES = new Set([401]);

/**
 * Reads one document's graph content as JSON-LD. Non-OK responses and unreadable bodies both
 * become a `GraphDataError`, which the store maps to a truthful page state (403 -> forbidden,
 * 404 -> not found, another status -> error naming that status, a NULL status -> error with no
 * cause named). A `SessionExpiredError` raised by `authFetch` on a real 401 propagates
 * unchanged — the page is being left.
 */
export async function getGraphData(graphId: string): Promise<unknown> {
  const endpoint = `/api/graphs/${encodeURIComponent(graphId)}/data`;

  const response = await authFetch(
    endpoint,
    { headers: { Accept: 'application/ld+json' } },
    { sessionExpiryStatuses: SESSION_EXPIRY_STATUSES }
  );

  if (!response.ok) {
    throw new GraphDataError(endpoint, response.status);
  }

  try {
    return await response.json();
  } catch {
    // A 200 whose body cannot be read is a failure, never an empty graph — the empty state
    // must mean "nothing was extracted", not "we could not read the answer" (FR-021). The
    // status is deliberately NOT passed on: the response's own status (a 200, here) describes
    // the transport, not this failure, and reporting it to the reader as the cause is a lie
    // (see this class's own comment).
    throw new GraphDataError(endpoint, null);
  }
}
