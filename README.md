# ContextTwill

ContextTwill (Twill or ctxTwill for short) creates and manages a shared context for humans and AI agents. It is a GraphRAG knowledge base for companies, teams, or just you.

## How it works

ContextTwill builds its knowledge graph incrementally, one document at a time. Like Graphiti, it resolves each new document against the existing graph instead of re-indexing a corpus, using lexical and embedding candidate retrieval, a neighbourhood-aware similarity score and LLM confirmation. Like iText2KG, it extracts from whole documents, compressing long ones instead of chunking them. Unlike most GraphRAG systems, it tracks the *state* of what it knows: items move through a domain lifecycle with an LLM-stated reason, and every update records what changed in the real world. The graph is stored as plain RDF files, one per document. The files are the source of truth, and the merged view is a set of search indexes derived from them. A single `customization.json` defines the item types, lifecycles and views for each domain.

Read more:

- [Knowledge graph extraction pipeline](docs/extraction-pipeline.md): how a document becomes nodes, relations and properties in the graph.
- [Customizing ContextTwill](docs/customization.md): how `customization.json`, prompts and skills together define a domain.
- [Agent tools and the MCP server](docs/mcp-tools.md): the tools agents use to read and write the graph, and how an AI app connects over MCP.
- [ContextTwill and the GraphRAG state of the art](docs/graphrag-comparison.md): what is similar to other systems, what is unique, and where the gaps are.

## Getting started

An AI agent that can run commands, such as Codex or Claude Code, can install Twill for you. Ask it: *"Follow https://github.com/contextminds/ContextTwill/blob/main/install-instructions-for-llm.md and install Twill for me."* To install it yourself, continue below.

Before you make Twill reachable from other machines, read [Running ContextTwill safely](SECURITY.md#running-contexttwill-safely).

### Requirements

- Docker Engine with Linux containers and Docker Compose v2. On Windows, use Docker Desktop with WSL integration and run the commands below in a Linux/WSL Bash shell.
- Internet access for image and package downloads, plus access to your selected LLM provider.
- For a few users and occasional use of one doc2pdf container, budget approximately **6 GiB of RAM available to Docker** (3.5 GiB in default OpenSearch/ML/backend limits, up to 2 GiB for doc2pdf, plus PostgreSQL, Apache, and overhead). For higher load with up to three concurrent doc2pdf containers, budget **12 GiB or more**.
- On the Linux Docker Engine host, set `vm.max_map_count` to at least `262144`, for example with `sudo sysctl -w vm.max_map_count=262144`. [OpenSearch](https://docs.opensearch.org/latest/install-and-configure/install-opensearch/index/) needs this limit for memory-mapped index files and can fail to start if it is too low. For Docker Desktop, apply this in the daemon's Linux VM.

### Get the code

```bash
git clone https://github.com/contextminds/ContextTwill.git
cd ContextTwill
```

### Configure local.env

Run all commands from the repository root, the directory containing `compose.yaml`. Create `local.env` once:

```bash
cp local.env.example local.env
chmod 600 local.env
```

Uncomment and fill the following required settings. Keep credentials in `local.env`, outside build contexts and version control. Always pass `--env-file local.env` to Compose.

| Required setting | Value to supply |
| --- | --- |
| `TWILL_AWS_REGION` | AWS region for S3 and for direct Bedrock calls when used |
| `TWILL_POSTGRES_PASSWORD` | A strong database password |
| `TWILL_BACKEND_SLA_SECRET_KEY` | An independent secret for the backend's SLA service |
| `TWILL_S3_ACCESS_KEY_ID`, `TWILL_S3_SECRET_ACCESS_KEY` | A non-empty credential pair of your choice for the local S3 emulator; use real AWS credentials only when switching to AWS S3 |
| `TWILL_PROTECTED_OPERATIONS_MASTER_KEY` | A long random key that people need to sign up, for example from `openssl rand -hex 32`. The backend does not start without it while [sign-up protection](#protected-operations) is on, as it is in `local.env.example` |

Fill in the settings for your selected [LLM family](#llm-configuration) before starting.

### Remove the test-user endpoint (recommended)

The backend includes a legacy endpoint, `DELETE /api/delete-test-user`, that needs no login. It deletes the account registered as `test@contextminds.com`, if one exists, and is protected only by a password hardcoded in [SecretService.scala](twill-api/api/src/main/scala/org/rknown/backend/api/service/SecretService.scala). Because that password is public, remove the `namedPath("delete-test-user", ...)` route from the file before building, or replace the password with your own secret. See [SECURITY.md](SECURITY.md#running-contexttwill-safely).

### Build and start

Build all application images, including doc2pdf, without the optional test image:

```bash
docker compose --env-file local.env --profile doc2pdf-build build
```

Start the application services:

```bash
docker compose --env-file local.env up -d
```

Once services are ready, open [http://localhost](http://localhost) on the Docker host when using the default hostname and port. Apache publishes its port on `127.0.0.1`. Use Docker Engine 28 or later for loopback-only HTTP OAuth. PostgreSQL comes from a public image. The backend starts doc2pdf containers only when needed; no permanent converter or test service starts with the application. Use one local installation per Docker Engine with the supplied conversion-owner defaults.

### Create accounts

Sign-up is protected by the master key from `local.env`, so the sign-in page shows no sign-up link. Create the first account at [http://localhost/register](http://localhost/register) using the key.

To add someone later, invite them from a workspace's team member list, or give them the master key and let them sign up at `/register`. See [Protected operations](#protected-operations) for how invitations work with and without email, and for protecting workspace creation as well.

## Testing

Run tests against an already running installation:

```bash
docker compose --env-file local.env --profile test build twill-test
docker compose --env-file local.env --profile test run --rm --no-deps twill-test
```

Append `--test ID` to select a specific test (repeat it for several tests), or `--list` to list all available tests. Prerequisites are included automatically.

Tests make real, paid LLM calls. Small test inputs and limited output-token budgets help keep token usage and costs low.

Tests use the master key from `local.env`, so you can leave [sign-up and workspace protection](#protected-operations) on. They create isolated accounts/workspaces and clean up their owned data after observed completion. Reports remain in `data/test-reports/<run-id>/` (or under your chosen `TWILL_DATA_DIR`). The existing PHP worker's optimization timeout fallback is 120 seconds.

## Storage

Twill uses PostgreSQL, OpenSearch, S3-compatible object storage, and its own graph repository. Compose automatically creates missing host data directories and bind-mounts them under `TWILL_DATA_DIR` (default: `./data`):

| Host directory under the data root | Container path | Contents |
| --- | --- | --- |
| `postgresql/` | `/var/lib/postgresql` | Accounts, metadata, subscriptions, and upload queue |
| `opensearch/` | `/usr/share/opensearch/data` | Search indexes and vectors |
| `storage/` | `/root/storage` | Backend graph repository in `db/`, caches, and working files |
| `storage/s3-emulator/` | `/root/storage/s3-emulator` | Local S3 objects; part of the backend storage mount |
| `ml/emb-model/` | `/app/emb-model` | Downloaded local embedding model |
| `customizations/` | `/opt/twill/customizations` | Workspace templates and optional prompt and skill overrides |
| `test-reports/` | `/reports` in twill-test | Optional test reports |

On Linux, if OpenSearch reports a permission error, grant its container user write access to the host `opensearch/` directory under your data root.

Data survives container recreation. Changing `TWILL_DATA_DIR` does not move existing data.

### Backups

Set up scheduled backups. A PostgreSQL dump plus a snapshot of the data root covers all of Twill's data:

```bash
docker compose --env-file local.env exec -T twill-postgresql pg_dumpall -U cm > twill-postgres.sql
```

- **Snapshot:** use an atomic filesystem or disk snapshot, such as your hosting provider's volume snapshots. Without one, stop the services before copying the data root, because files copied while Twill is running can be inconsistent.
- **Configuration:** also back up `local.env` and, if you have one, `compose.override.yaml`. They are outside the data root.
- **Storage:** backups contain account data and credentials. Keep them private, with a copy on another machine.

## LLM configuration

Select a family in `local.env` using `TWILL_BEDROCK_MODEL_FAMILY`.

| Family | Settings to fill in |
| --- | --- |
| `claude` (default) | Bedrock credentials and the Haiku, Sonnet and Opus model IDs |
| `openai` | Bedrock credentials and the GPT Sol and Luna model IDs |
| `litellm` | `TWILL_LITELLM_BASE_URL` ending in `/v1` and `TWILL_LITELLM_API_KEY` with access to both configured gateway models |

For direct Bedrock, use `TWILL_BEDROCK_ACCESS_KEY_ID`, `TWILL_BEDROCK_SECRET_ACCESS_KEY` and complete model or inference-profile IDs valid in `TWILL_AWS_REGION`. See `local.env.example` for the setting names and optional Claude thinking modes.

LiteLLM uses the Responses API. Set `TWILL_LITELLM_BASIC_MODEL_ID` and `TWILL_LITELLM_PRO_MODEL_ID` to your gateway's model names if they differ from `basic` and `pro`. Prefer models with native PDF support. For text-only models, configure PDF-to-text conversion in the gateway. For both `basic` and `pro`, Twill sends `reasoning.effort` as `low` for `thinking=false` and `high` for `thinking=true`. Configure any required effort mapping in LiteLLM.

Apply configuration changes with `docker compose --env-file local.env up -d`.

## Email and SMTP

Email is disabled by default, so registration completes without email confirmation. Password recovery and automatic delivery of invitation links require working email. Without it, workspace owners and admins can copy an invitation link and pass it on; see [Protected operations](#protected-operations).

Set the following values in `local.env` to enable sending.

```dotenv
TWILL_BACKEND_EMAIL_ENABLED=true
TWILL_BACKEND_SMTP_HOST=smtp.example.com
TWILL_BACKEND_SMTP_ADDRESS=twill@example.com
TWILL_BACKEND_SMTP_USER=your-smtp-user
TWILL_BACKEND_SMTP_PASSWORD=your-smtp-password
```

SMTP uses port 587 with STARTTLS and authentication. All four SMTP fields are required when enabled. Apply the settings to both services with `docker compose --env-file local.env up -d twill-api twill-apache`.

| Operation | Email template directory |
| --- | --- |
| Registration confirmation | `ActivationCode` |
| Forgotten password | `ResetPassword` |
| Adding a workspace team member | `NewWorkspaceMember` / `NewWorkspaceNoExistingMember` |
| Adding a secondary workspace owner | `NewWorkspaceAdmin` / `NewWorkspaceNoExistingAdmin` |
| Sharing a graph with a new user | `NewGraphNoExistingViewer` |

Customize individual FreeMarker `.ftl` files with read-only host mounts. For example, copy the registration template from the running backend:

```bash
mkdir -p ./data/backend/email-templates/ActivationCode
docker compose --env-file local.env cp \
  twill-api:/root/email-templates/ActivationCode/en.ftl \
  ./data/backend/email-templates/ActivationCode/en.ftl
```

Edit it, preserving FreeMarker variables such as `${code}`, and replace literal `{TWILL_ADDRESS}` placeholders with your public URL. Some invitation templates also contain fixed URLs: review every template you enable. Merge the following into `compose.override.yaml` (use your configured data root):

```yaml
services:
  twill-api:
    volumes:
      - type: bind
        source: ${TWILL_DATA_DIR:-./data}/backend/email-templates/ActivationCode/en.ftl
        target: /root/email-templates/ActivationCode/en.ftl
        read_only: true
        bind:
          create_host_path: false
```

Run `docker compose --env-file local.env up -d twill-api` to apply the mount. Repeat for other templates/locales. Subjects and locale mappings live in each directory's `schema.json`, which can be overridden in the same way.

## Services

| Module | Responsibility |
| --- | --- |
| `twill-api` | Main Scala backend: metadata and graph storage, indexing, S3 emulation, emails, and subscription/usage limits through the SLA module. Owns on-demand conversion containers and is the only service with the Docker socket. |
| `twill-ml` | Python service: LLM knowledge extraction, local text embeddings, vector indexing, and retrieval for RAG. |
| `twill-doc2pdf` | Office-to-PDF conversion and splitting large PDFs. Runs on demand in backend-managed Docker containers or as an AWS Lambda function. |
| `twill-postgresql` | Relational database for application metadata and queues. |
| `twill-opensearch` | Full-text and vector search storage. |
| `twill-apache` | Public endpoint containing the frontend and PHP helpers for document processing, upload queues, and LLM chat/tools. |
| `twill-test` | Optional acceptance-test runner checking the connected services. |

## Workspace templates and customizations

Twill bundles five workspace templates: `board`, `clinic-rules-compliance-2`, `personal`, `product-dev`, and `school`. At startup, it creates missing `customization.json` files and fills missing or empty `prompts/` and `skills/` directories under `data/customizations/<typeId>/`. Existing JSON files and nonempty asset directories are preserved across restarts and image upgrades.

Always edit the files under `data/customizations/`. The [customizations/](customizations/) folder of the repository is only the source for the images, and a running installation doesn't read it.

[Customizing ContextTwill](docs/customization.md) explains the format of `customization.json` and how each part is used. [Authoring a customization](docs/customization-authoring.md) describes how to write and check a new type.

Copy a template to create your own. If you set `TWILL_DATA_DIR`, use that path in place of `data`. On Linux, give your operator account write access if Docker created the directory as root. Keep the directories traversable and the files readable by the containers.

```bash
mkdir -p data/customizations/my-type
cp -n data/customizations/product-dev/customization.json data/customizations/my-type/customization.json
```

Edit the new file and set `model.typeId` to `my-type` to match the directory name, which identifies the template.

Add optional `prompts/` and `skills/` subdirectories under your type. Use the prompts (`.txt` and `.json`) and skills (`.md` and `system-prompt.txt`) of the bundled types as starting points. They are in `data/customizations/` after the first start. Edits to an existing prompt or skill file are picked up on the next read.

Restart the affected service after adding, renaming, or removing a prompt or skill file. If other entries remain in the directory, the service uses the image default or usual fallback for a removed override. To restore a full set of bundled files on the host, empty that asset directory before restarting the service.

```bash
docker compose --env-file local.env restart twill-ml twill-apache
```

Select a template when creating a workspace in the Twill UI. To switch templates for an existing workspace, open **Workspace settings**, select a different template, and confirm **Apply template**. To pick up changes to the current template, select that same template and confirm **Apply template** again. Twill saves the latest template to the workspace settings and preserves the workspace name, organization name, and language settings.

## MCP server

To use Twill as an MCP server, add `https://{servername}/scripts/llm-api/tools/mcp.php?workspace={workspaceId}` to your MCP client. Replace `{servername}` with your Twill hostname and `{workspaceId}` with the ID from the workspace's address in the web app (`/w/{workspaceId}/…`). Each connection belongs to one workspace. Use the Streamable HTTP transport and OAuth. Your client must support dynamic client registration and PKCE (S256). When prompted, sign in to Twill in your browser and approve access.

For what the tools do and how an agent uses them, see [Agent tools and the MCP server](docs/mcp-tools.md). The connection gives an app the tools but not the assistant's instructions. Those are installed in the app as a skill, see [Instructions for the app](docs/mcp-tools.md#instructions-for-the-app-the-client-skill).

## Protected operations

Protected operations restrict selected actions in Twill to people who know a shared master key.

- `TWILL_PROTECTED_OPERATIONS_SIGN_UP` protects self-service account registration, including the first sign-in with Google. The sign-in page then hides its sign-up link. People with the key open `/register` directly, for example [http://localhost/register](http://localhost/register).
- `TWILL_PROTECTED_OPERATIONS_WORKSPACE_CREATION` protects workspace creation by signed-in users. The UI then hides its create-workspace button. People with the key open `/workspaces/new` directly.

`local.env.example` turns on sign-up protection and leaves workspace creation open. A protection that is not set in `local.env` is off, so an installation configured before these options existed stays open until you add them. To enable either one, set its option to `true` in `local.env` and set `TWILL_PROTECTED_OPERATIONS_MASTER_KEY`. Use a long random key, for example from `openssl rand -hex 32`, because Twill does not limit the number of attempts. The backend does not start if a protection is on and the key is blank. Apply the settings with `docker compose --env-file local.env up -d twill-api twill-apache`.

With sign-up protected, you can still invite people by email address from a workspace's team member list. Twill creates an account for a new invitee. The invitee opens the link containing their invitation code, sets their first password, and signs in without a master key.

- **With email enabled,** Twill sends the link to the invitee. Check the links in the invitation templates first; see [Email and SMTP](#email-and-smtp).
- **Without email,** workspace owners and admins copy the link from the team member list and pass it on. Send it privately: whoever opens it first sets the password for that account. Twill shows no link when the person already has access to another workspace, because the link would also open that access.

Twill cannot check who owns an email address while email is disabled. Give owner and admin roles only to people you trust to invite the right person.

## AWS S3 and Lambda

By default, documents stay in the backend's local S3 emulator and doc2pdf runs in local Docker containers. Direct Bedrock inference requires AWS access. You can use real AWS S3 with either local conversion or AWS Lambda; **Lambda requires real AWS S3 and cannot use the bundled local emulator**.

1. Create a private S3 bucket named `twill-files` in your selected region. Give the backend/PHP/ML S3 credentials appropriate bucket/object access. For an existing installation, migrate objects before switching endpoints.
2. For Lambda, create a private ECR repository in the function's region. Build from the bundled context with `docker buildx build --platform linux/amd64 --provenance=false --load -t twill-doc2pdf:1 ./twill-doc2pdf`, then authenticate, tag, and push using ECR's **View push commands**.
3. Create a Lambda function from that ECR image, using `x86_64`, timeout `900` seconds, memory `2048` MB, and ephemeral storage `4096` MB as starting settings. Its execution role needs CloudWatch logging and scoped S3 read/write permissions; the backend's S3 identity separately needs `lambda:InvokeFunction`. Keep the image entrypoint/command and leave custom S3 endpoint variables unset in Lambda. See the [AWS container-image deployment guide](https://docs.aws.amazon.com/lambda/latest/dg/python-image.html).

For AWS S3, update `local.env` with real S3 keys and matching regional endpoints, for example:

```dotenv
TWILL_AWS_REGION=eu-central-1
TWILL_S3_ACCESS_KEY_ID=your-aws-access-key
TWILL_S3_SECRET_ACCESS_KEY=your-aws-secret-key
TWILL_S3_ENDPOINT=https://s3.eu-central-1.amazonaws.com
TWILL_S3_ENDPOINT_URL=https://s3.eu-central-1.amazonaws.com
TWILL_BACKEND_JVM_OPS='-Dcm.s3-emulator.enabled=false -Dpekko.connectors.s3.endpoint-url='
```

To also select Lambda, append `-Dcm.doc2pdf.execution-mode=lambda -Dcm.doc2pdf.lambda.function-name=your-function-name` inside the existing `TWILL_BACKEND_JVM_OPS` value. Preserve any other JVM options. Bedrock credentials remain separate.

Disabling the emulator also requires replacing its listener check. Merge this into `compose.override.yaml`, alongside any template mounts:

```yaml
services:
  twill-api:
    healthcheck:
      test: >-
        bash -c 'for port in 8801 9902 9903; do
        timeout 2 bash -c "exec 3<>/dev/tcp/127.0.0.1/$$port" || exit 1;
        done'
```

Stop Apache and the backend and let active local conversions finish before changing storage. Apply with `docker compose --env-file local.env up -d` and verify a real document conversion. Switching settings does not migrate data or deploy/update Lambda.

For advanced configuration, inspect `compose.yaml` and the bundled source (an AI agent can help), or ask in the project's Issues.

## License

Copyright 2026 ContextMinds s.r.o. Licensed under the [Apache License 2.0](LICENSE); see also [NOTICE](NOTICE).
