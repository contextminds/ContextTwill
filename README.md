# ContextTwill

ContextTwill (Twill for short) turns organizational documents, such as meeting minutes and reports, into a connected knowledge base. Its AI assistant uses that knowledge to answer questions, prepare meetings, support decisions, and track tasks, risks, and follow-ups.

## Getting started

> [!WARNING]
> Run Twill only on a trusted network: behind a VPN, or with access allowed only from selected IP addresses. Anyone who can reach Twill can create an account and use its LLM features without a usage limit, billed to your AWS account. See [Running ContextTwill safely](SECURITY.md#running-contexttwill-safely), and [close sign-up](#close-sign-up-after-creating-accounts-recommended) once your accounts exist.

### Requirements

- Docker Engine with Linux containers and Docker Compose v2. On Windows, use Docker Desktop with WSL integration and run the commands below in a Linux/WSL Bash shell.
- Internet access for image/package downloads, AWS Bedrock.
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
| `TWILL_AWS_REGION` | AWS region for Bedrock and S3; choose a region supporting your selected models and use model/inference-profile IDs available there |
| `TWILL_POSTGRES_PASSWORD` | A strong database password |
| `TWILL_BACKEND_SLA_SECRET_KEY` | An independent secret for the backend's SLA service |
| `TWILL_S3_ACCESS_KEY_ID`, `TWILL_S3_SECRET_ACCESS_KEY` | A non-empty credential pair of your choice for the local S3 emulator; use real AWS credentials only when switching to AWS S3 |
| `TWILL_BEDROCK_ACCESS_KEY_ID`, `TWILL_BEDROCK_SECRET_ACCESS_KEY` | AWS credentials with permission to invoke the selected Bedrock models |
| `TWILL_BEDROCK_HAIKU_MODEL_ID` | Full Bedrock model or inference-profile ID for Haiku |
| `TWILL_BEDROCK_SONNET_MODEL_ID` | Full Bedrock model or inference-profile ID for Sonnet |
| `TWILL_BEDROCK_OPUS_MODEL_ID` | Full Bedrock model or inference-profile ID for Opus |
| `TWILL_BEDROCK_GPT_SOL_MODEL_ID` | Full Bedrock model or inference-profile ID for GPT Sol |
| `TWILL_BEDROCK_GPT_LUNA_MODEL_ID` | Full Bedrock model or inference-profile ID for GPT Luna |
| `TWILL_BEDROCK_HAIKU_THINKING_MODE`, `TWILL_BEDROCK_SONNET_THINKING_MODE`, `TWILL_BEDROCK_OPUS_THINKING_MODE` | Thinking modes supported by those models; the example suggests `extended`, `adaptive`, and `adaptive`, respectively |

Claude models are used by default. Set `TWILL_BEDROCK_MODEL_FAMILY=openai` to switch to OpenAI models.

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

### Close sign-up after creating accounts (recommended)

Twill has no setting yet to turn off self-registration, so anyone who can open it can create an account. This matters most on a server with a public address. As a workaround, create everyone's accounts while Twill is still private, then block the sign-up endpoints in Apache. This adds to the trusted-network advice above and does not replace it.

This is a temporary solution. A better one will be available in a few days.

**1. Keep Twill private while sign-up is open.** Leave Apache on `127.0.0.1` (the default). Reach it only through a VPN, such as WireGuard or Tailscale, or through a TLS reverse proxy that allows only selected IP addresses.

**2. Create the accounts.** Start Twill as described above and sign up each person in the UI. With email disabled (the default), new accounts are active immediately. With email enabled, each person must also open the activation link they receive before you continue, because the next step blocks activation as well.

**3. Block sign-up.** Save the Apache rule under your data root. If you set `TWILL_DATA_DIR`, use that path in place of `data`:

```bash
mkdir -p data/apache
cat > data/apache/block-signup.conf <<'EOF'
<Location "/api/register">
    Require all denied
</Location>
<Location "/api/activate-account">
    Require all denied
</Location>
EOF
```

Merge the following into `compose.override.yaml` next to `compose.yaml`, creating the file if it does not exist:

```yaml
services:
  twill-apache:
    volumes:
      - type: bind
        source: ${TWILL_DATA_DIR:-./data}/apache/block-signup.conf
        target: /etc/apache2/conf-enabled/zz-block-signup.conf
        read_only: true
        bind:
          create_host_path: false
```

Recreate Apache to apply the mount:

```bash
docker compose --env-file local.env up -d twill-apache
```

Check that sign-up is refused. Add the port to the URL if you changed `TWILL_APACHE_HTTP_PORT`:

```bash
curl -s -o /dev/null -w '%{http_code}\n' -X POST http://localhost/api/register
```

The command should print `403`. Signing in is not affected.

To add someone later:

- **With email enabled,** invite them to a workspace or share a graph with them. The invitation email lets them set a password without going through `/api/register`, so it works with the block in place. Check the links in the invitation templates first; see [Email and SMTP](#email-and-smtp). Any signed-in user can invite people this way.
- **Without email,** remove the volume from `compose.override.yaml` and recreate `twill-apache`. Let the person sign up, then put the volume back and recreate `twill-apache` again. Sign-up is open in between, so keep that window short. Do not invite someone who has no account yet: Twill creates the account but cannot send them the link to set its password, and their address can then no longer be used to sign up.

The [acceptance tests](#testing) sign up their own accounts through Apache, so they also need the block removed while they run.

## Testing

Run tests against an already running installation:

```bash
docker compose --env-file local.env --profile test build twill-test
docker compose --env-file local.env --profile test run --rm --no-deps twill-test
```

Append `--test ID` to select a specific test (repeat it for several tests), or `--list` to list all available tests. Prerequisites are included automatically.

Tests make real, paid LLM calls. Small test inputs and limited output-token budgets help keep token usage and costs low.

Tests create isolated accounts/workspaces and clean up their owned data after observed completion. Reports remain in `data/test-reports/<run-id>/` (or under your chosen `TWILL_DATA_DIR`). The existing PHP worker's optimization timeout fallback is 120 seconds.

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

Data survives container recreation. Changing `TWILL_DATA_DIR` does not move existing data. Back up the data root and stop services before copying database or index files.

## LLM configuration

Twill supports Anthropic Claude and OpenAI/ChatGPT models. Currently, both are accessed **only through AWS Bedrock**, using `TWILL_BEDROCK_ACCESS_KEY_ID`, `TWILL_BEDROCK_SECRET_ACCESS_KEY`, and `TWILL_AWS_REGION`.

| Setting in local.env | Effect |
| --- | --- |
| `TWILL_BEDROCK_MODEL_FAMILY=claude` | Default Claude model roles |
| `TWILL_BEDROCK_MODEL_FAMILY=openai` | OpenAI model roles using the configured GPT Sol and Luna IDs |

The family setting selects PHP's default model roles; ML selects models per request. An OpenAI API key is not used. Apply configuration changes with `docker compose --env-file local.env up -d`.

## Email and SMTP

Email is disabled by default: registration completes without email confirmation. Password recovery and delivery of invitation links require working email.

To enable sending, set these values in `local.env` and recreate the backend with `docker compose --env-file local.env up -d twill-api`:

```dotenv
TWILL_BACKEND_EMAIL_ENABLED=true
TWILL_BACKEND_SMTP_HOST=smtp.example.com
TWILL_BACKEND_SMTP_ADDRESS=twill@example.com
TWILL_BACKEND_SMTP_USER=your-smtp-user
TWILL_BACKEND_SMTP_PASSWORD=your-smtp-password
```

SMTP uses port 587 with STARTTLS and authentication. All four SMTP fields are required when enabled.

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

The first startup creates `data/customizations/product-dev/customization.json` and fills the empty `prompts/` and `skills/` directories with bundled examples. Copy the JSON to create your own template. If you set `TWILL_DATA_DIR`, use that path in place of `data`. On Linux, give your operator account write access to the host customization directory if Docker created it as root. Keep the directories traversable and the files readable by the containers.

```bash
mkdir -p data/customizations/my-type
cp -n data/customizations/product-dev/customization.json data/customizations/my-type/customization.json
```

Edit the new file and set `model.typeId` to `my-type` to match the directory name, which identifies the template.

Add optional `prompts/` and `skills/` subdirectories under your type. Use the bundled [prompt examples](twill-ml/prompts/) (`.txt` and `.json`) and [skill examples](twill-apache/scripts/llm-api/tools/skills/) (`.md` and `system-prompt.txt`) as starting points. Edits to an existing prompt or skill file are picked up on the next read.

Restart Twill after creating a new template directory or adding, renaming, or removing a prompt or skill file. Removing an override restores the bundled file or the usual fallback on restart. If you empty either `product-dev` asset directory, the next startup fills it with bundled defaults again.

```bash
docker compose --env-file local.env restart twill-ml twill-apache
```

After the restart, select the new template when creating a workspace in the Twill UI.

## MCP server

To use Twill as an MCP server, add `https://{servername}/scripts/llm-api/tools/mcp.php` to your MCP client, replacing `{servername}` with your Twill hostname. Use the Streamable HTTP transport and OAuth. Your client must support dynamic client registration and PKCE (S256). When prompted, sign in to Twill in your browser and approve access.

## AWS S3 and Lambda

By default, documents stay in the backend's local S3 emulator and doc2pdf runs in local Docker containers. Bedrock still requires AWS access. You can use real AWS S3 with either local conversion or AWS Lambda; **Lambda requires real AWS S3 and cannot use the bundled local emulator**.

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
