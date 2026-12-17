# Twill acceptance runner

This directory is a complete delivered Docker context after preparation. Build
and run it beside the existing installation using the operator commands in the
package root README. The runner does not start or restart application services.

```bash
docker compose --env-file local.env --profile test build twill-test
docker compose --env-file local.env --profile test run --rm --no-deps twill-test --list
docker compose --env-file local.env --profile test run --rm --no-deps twill-test
docker compose --env-file local.env --profile test run --rm --no-deps twill-test --test ingestion.pdf-compression
docker compose --env-file local.env --profile test run --rm --no-deps twill-test --test graph.metadata --test resources.lookup
```

## Selection and data

`--list` needs no HTTP service or credentials. Repeated `--test ID` values select
the union of their prerequisite closures. An unknown ID exits 2 before HTTP
writes. No selector runs every scenario. Every invocation creates fresh data;
there is no implicit cross-run reuse or recovery/resume mode.

| IDs | Effects and assertions |
| --- | --- |
| `setup.accounts`, `setup.workspace` | Three unique accounts, private workspace and minimal customization; exact-ID ledger |
| `auth.profile` | Nickname, locale and settings read-back; logout on a separate session |
| `workspace.settings`, `workspace.ownership` | Listings, rename/settings, secondary owners and ownership transfer back to the original owner |
| `teams.members`, `folders.nested`, `folders.assignments`, `folders.removal` | New team/members, nested folders, graph/team assignments, denied access, detach and removal |
| `graph.rdf`, `graph.metadata` | One shared RDF graph, Turtle/JSON-LD, known facts, revision conflict, malformed RDF, metadata/viewers, workspace listing as owner and user listing as direct viewer |
| `resources.lookup` | Scoped descriptions, full text, related resources and direct paths; denied-access and validation checks |
| `files.roundtrip` | Exact upload/download bytes, listing, HEAD, HTTP byte ranges and denied access |
| `files.headers` | Independent GET/HEAD comparison through Apache and directly through the backend, with default and identity encoding; allowlisted header diagnostics |
| `files.optimization`, `files.byte-limit` | One PDF, five-page overlap 1-3/3-5, independent small byte-bound vector PDF; download and inspect actual pages |
| `files.compression`, `files.invalidation` | Real Markdown compression and known facts/order, remove derived files while preserving source, delete consumed attachment |
| `chat.persistence` | Session, question/answer and attachment persistence, then removal |
| `ingestion.text`, `ingestion.pdf-default`, `ingestion.pdf-compression`, `ingestion.office` | Real PHP ingestion, original source link, folder, task result and graph facts; default request and real DOCX/LibreOffice conversion |
| `ingestion.validation`, `ingestion.date` | Rejected query limits and date inference; disclose valid null-date degradation |
| `ml.text`, `chat.assistant` | Direct text extraction/status, similarity, assistant NDJSON and known owner fact/tool use |
| `mcp.item-links` | MCP session, tool list and tool calls; the link prefix on results with items, and none without a workspace |

The focused `ingestion.pdf-compression` closure contains only `setup.accounts`,
`setup.workspace`, the selected ingestion and mandatory finalization. It submits
a four-page generated PDF with query limits `maxPages=3`, `overlappingPages=2`,
`maxOutputTokensPerChunk=2048`, `maxOutputTokens=4096`. It inspects downloaded
parts 1-3 and 2-4, compressed facts/order, graph facts, source identity and folder.
The plain-text request uses the existing text extraction path. Only successful
PDF/Office workflows claim indirect `createGraphFromFile` coverage.

The operation inventory comes from the bundled contracts, including the five
frontend PHP routes, task DELETE and the MCP endpoint. The five email-code operations are
explicitly excluded. Extra backend operations that have no assigned scenario
fail coverage and remain visible in reports; update the scenarios deliberately
after reviewing changed contracts. A focused run requires only its assigned
operation obligations. HTTP observations and scenario outcomes are both shown;
an HTTP success by itself does not make a scenario pass.

## Lifetime, failures and cleanup

All writes target newly created run-owned identities and their private
workspace. Shared fixtures are reused within one run. Failed prerequisites block
their descendants with the original cause; other branches continue. Cleanup is
outside the prerequisite DAG and runs after both successful and failed tests.

PHP tasks are observed only through their existing list/result routes. The
runner does not read their upstream extraction status separately. Direct text
extraction owns its existing status reads; reported result errors, including the
documented result-fetch 500, fail that test. Received logs and partial results
are retained in `events.jsonl`. Polls use five-second cadence and at least a
30-second elapsed-time heartbeat, without an overall waiting deadline. Requests
have bounded reads and sizes; a transport timeout never proves completion.
RDF writes with `waitForIndexing=true` allow 300 seconds for indexing, including
ML embedding generation and a possible cold model load. Other requests retain
their existing limits; a lost mutation response is never automatically replayed.
The RDF revision check sends the current `Revision` plus one for a successful
save, then reuses that saved version to verify HTTP 409 without an overwrite.

After known tasks finish, the runner sends authenticated DELETE for their exact
IDs, checks repeated cleanup, deletes its graphs/workspace and uses the internal
SecretService for its generated accounts. DELETE 409 keeps waiting. Account
deletion is checked with that run's known credentials: a wrong
secret's 404 cannot silently count as cleanup while the account still logs in.
A partial task cleanup failure retains the affected workspace and its cleanup identities;
independent eligible cleanup is still attempted. No direct SQL, database
credentials, storage mounts, Docker socket or provider credentials are used.
Rejected/conflicting registration never establishes account ownership. A lost
registration response is recorded as incomplete cleanup and the unconfirmed
candidate account is retained rather than guessed to belong to this run.
Other lost mutation responses remain recorded as unconfirmed; cleanup of known
parent objects cannot turn that unresolved outcome into a successful cleanup claim.

The existing interfaces cannot recover an unobservable submission after a lost
response or certify all remote work after a producer restart. The runner logs
that uncertainty, retains data and intentionally waits indefinitely. Missing
status/404 alone is never completion. Forced termination can leave owned data;
reports identify known objects, but credentials are held only in process memory.
There is no automatic cancellation, queue reset, resubmission or application
tracking extension. Backend conversion-container ownership remains unchanged.

The existing PHP optimization timeout fallback is still 120 seconds. Configured
ceilings below fixture values, provider errors and contract/model differences
are disclosed as affected failures/differences; unrelated branches continue.
Actual extraction and compression consume real model tokens. Small output
budgets can truncate a result and tiny PDFs can produce larger Markdown: byte
reduction is not the compression correctness criterion. Facts/order are checked
instead of fixed generated prose.

## Reports and configuration

PHP's `CM_BACKEND` base URL must end in `/api/`: its client appends route names
directly. A missing final slash produces `/apiuser`, a backend 404 and then a PHP
401 before document-date inference can call Bedrock. This setting is distinct
from the runner's `BACKEND_URL`, which appends its own slash.

Workspace detail responses wrap the entity in `workspace` alongside `role`.
The ownership scenario restores the original primary owner even if its read-back
assertion fails. If restoration also fails, reports preserve the original error
and the cleanup ledger retains the last confirmed owner.

After receiving the corrected root Compose file and test context, update only
the gateway environment and runner image from the delivered directory:

```bash
docker compose --env-file local.env up -d --no-deps twill-apache
docker compose --env-file local.env --profile test build twill-test
docker compose --env-file local.env --profile test run --rm --no-deps twill-test --test workspace.settings --test workspace.ownership
docker compose --env-file local.env --profile test run --rm --no-deps twill-test --test ingestion.date
```

The `CM_BACKEND` correction requires recreating Apache with the updated Compose
environment; a plain container restart does not apply it. No application image
rebuild is needed for that URL correction. Then repeat the full acceptance run.

Compose maps `TWILL_URL=http://twill-apache`,
`BACKEND_URL=http://twill-api:8801/api`, and runtime-only
`BACKEND_SLA_SECRET_KEY` and `PROTECTED_OPERATIONS_MASTER_KEY`. Outside Compose,
these native names can configure an existing deployment. Endpoints must contain
no embedded credentials. The image contains no secrets. The master key and
generated passwords and tokens are never written to reports.

The runner sends the master key when it registers accounts and creates its
workspace, so both protections can stay on. The key may be empty while they are
off. With a missing or wrong key, `setup.accounts` fails, or `setup.workspace` if
only workspace creation is protected, and the tests that depend on it are blocked.

Compose also maps the existing `TWILL_BEDROCK_MODEL_FAMILY` from `local.env` to
`BEDROCK_MODEL_FAMILY` in this container. The runner does not read or mount the
env file. It requests `GPT_LUNA` for `openai`, `HAIKU` for `claude` and
`litellm_basic` for `litellm`. Absent or empty means `claude`, values are case-insensitive, and other values fail before
HTTP calls. This applies to all explicit model choices in ingestion, direct text
extraction and direct compression. Run-start output and the JSON `models` field
record the selected family and requested alias. The PHP worker chooses the
internal compression model according to the server's configured family.

Folder detail read-back unwraps the declared `[folder, permissionLevels]` tuple;
the folder name and parent are checked on its first item.
Folder removal compares exact normalized entity IDs from the same tuple shape
in `getFolders`, checking both the child and parent. Other names, references or
longer IDs cannot trigger a match. Failures report remaining deleted IDs and
returned folder IDs without copying the complete response.

Contract failures include bounded `instancePath`, `schemaPath`, validator names,
missing required property names and matching `oneOf` alternative indices. Nested
alternative failures are included, up to 20 diagnostic entries. Response values
and jsonschema's original error messages are not copied into these diagnostics.
The root JSON pointer is an empty string. Validation remains strict.

For missing file metadata headers, run this independent scenario even when
`files.roundtrip` fails:

```bash
docker compose --env-file local.env --profile test run --rm --no-deps twill-test --test files.headers
```

It uploads its own small text attachment to a new run-owned graph and makes eight
reads: GET/HEAD through Apache and the backend, each with the client's default
encoding and with `Accept-Encoding: identity`. Every attempt emits a `file-headers`
event and appears in the JSON `fileHeaders` array. Only Content-Length,
Content-Type, Content-Encoding, Transfer-Encoding, Vary, ETag, Last-Modified and
Accept-Ranges are recorded, along with target, requested encoding, status and
decoded body size. Authentication and cookie headers are excluded. It continues
the other reads after a request failure and reports that failure at the end.
Normal finalization removes its graph, workspace and users.

Missing Content-Length alone does not fail this diagnostic scenario; GET byte
integrity and an empty HEAD body are still checked. PASS means the comparisons
were collected, not that `files.roundtrip` or the storage implementation is fixed.
The roundtrip scenario requests `Accept-Encoding: identity` for its full GET,
HEAD, range GET and denied-access GET so byte counts and ranges refer to the
same uncompressed representation. It accepts both the current backend's HTTP 200
for a range response and standard HTTP 206. HTTP 200 is an explicitly accepted
compatibility deviation, recorded in a `range-compatibility` event and report
differences. The returned range bytes and Content-Range must still match; a full
file returned with HTTP 200 does not satisfy this range test. Length and permission
assertions are retained. This tolerance does not establish HTTP range compliance.
Compare default versus identity results first, then Apache versus backend. A
backend/storage problem requires further investigation if it persists directly
at the backend; the runner does not receive S3 credentials or access storage.

Reports are written to `/reports/<unique-run-id>/` and survive `run --rm` through
the dedicated host bind. JSON, JSONL progress and JUnit distinguish PASS, FAIL,
BLOCKED and EXCLUDED. Blocked selected tests are JUnit failures, not successful
skips. Reports retain failures after successful cleanup. Exit status is 0 for a
successful selected run and cleanup, 1 for test/blocked/coverage/cleanup failure,
2 for invalid CLI/configuration before application writes.

## Manual harness and stack verification

Build/start/test execution is manual. Static source checks do not establish a
runnable image or accepted stack. After building the image, run its hermetic
fake-client/reporter/fixture checks without networking:

```bash
docker run --rm --network none twill-test:1 --self-test
docker run --rm --network none twill-test:1 --list
```

Then run the full suite on a running stack, preserve its reports and inspect
operation coverage, graph facts, real LibreOffice conversion, conversion-container
SDK/RIE behavior and cleanup. Repeat a focused selector after updating only the
affected service. Verify durable reports and no remaining run-owned users,
workspace or tasks. Use another newly created identity's sentinel workspace when
manually checking failure isolation. A controlled failure while work is active
must retain the failure, log continuing progress, block descendants, continue
independent branches and clean up only after completion. Active/foreign DELETE
rejection and unchanged default ingestion are part of integrated PHP acceptance;
a naturally completed task is not an active-conflict check.

For converter admission/rejection and concurrent isolation acceptance, run two
independent `files.optimization` selectors beside the same existing stack and
record accepted/rejected conversion outcomes, converter cleanup and both report
directories. Never reset the shared queue or remove unrelated containers to make
this check pass. Test admission rejection is a failure to report, not permission
to change backend scheduling or increase limits automatically.

Dependencies are pinned for review and repeatability; their compatibility still
needs the manual image/self-test run. Release metadata was reviewed against
[pytest](https://pypi.org/project/pytest/),
[Requests](https://pypi.org/project/requests/),
[PyYAML](https://pypi.org/project/PyYAML/),
[jsonschema](https://pypi.org/project/jsonschema/),
[RDFLib](https://pypi.org/project/rdflib/),
[ReportLab](https://pypi.org/project/reportlab/) and
[pypdf](https://pypi.org/project/pypdf/).
