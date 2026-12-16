# Contributing to ContextTwill

Thank you for your interest in ContextTwill. Bug reports, fixes, documentation improvements and new ideas are all welcome.

ContextTwill is maintained by a small team, so replies to issues and pull requests can take a while. Following the steps below makes a contribution much easier to review.

## Before you start

- **Bugs:** open an issue. Include the commit or version you run, what you expected, what happened, steps to reproduce, and relevant logs (`docker compose --env-file local.env logs <service>`). Remove credentials, tokens and personal data from logs before posting.
- **Security vulnerabilities:** do not open a public issue. Follow [SECURITY.md](SECURITY.md).
- **Larger changes** (new features, new dependencies, API or data-model changes): open an issue first and describe what you plan. This avoids work on something that cannot be merged.
- **Small fixes** (typos, obvious bugs, documentation): open a pull request directly.

## Project layout

| Directory | Contents |
| --- | --- |
| `twill-api` | Main backend (Scala, sbt) |
| `twill-apache` | Public endpoint: PHP scripts and the SvelteKit frontend in `frontend/` |
| `twill-ml` | Knowledge extraction, embeddings and retrieval (Python) |
| `twill-doc2pdf` | Office-to-PDF conversion and PDF splitting |
| `twill-opensearch` | OpenSearch image used for full-text and vector search |
| `twill-test` | Acceptance-test runner and the API contracts in `contracts/` |
| `customizations` | The bundled types of workspaces: template, extraction prompts and assistant skills of each |

The [README](README.md) describes what each service does.

## Development setup

1. Follow [Getting started](README.md#getting-started) in the README to configure `local.env`, build the images and start a local installation. LLM features need AWS Bedrock credentials.
2. After changing a service, rebuild and recreate only that service, for example:

   ```bash
   docker compose --env-file local.env build twill-ml
   docker compose --env-file local.env up -d twill-ml
   ```

   For `twill-doc2pdf`, add `--profile doc2pdf-build` to the build command. The backend starts conversion containers on demand, so it picks up the new image without a restart.

The images of `twill-ml` and `twill-apache` also contain the files in `customizations/`. The build puts them in place, so the services don't find them when you start them from their source folders. Compose passes the folder to the build. If you build without Compose, pass it yourself:

```bash
docker build --build-context customizations=customizations twill-ml
```

An existing installation keeps its own copies in `data/customizations/`. To try a changed prompt, skill or template, change it there too, or remove the copy and restart the service.

### Frontend

The frontend needs Node.js 24 (see `twill-apache/frontend/.nvmrc`) and pnpm. To work on it with hot reload against your running installation:

```bash
cd twill-apache/frontend
pnpm install
API_PROXY_TARGET=http://localhost pnpm run dev
```

`API_PROXY_TARGET` is the address of your local Twill. Change it if you set `TWILL_APACHE_HTTP_PORT` to something other than 80. Rebuild the `twill-apache` image to check the production build.

## Testing

The acceptance suite in `twill-test` checks the running services end to end:

```bash
docker compose --env-file local.env --profile test build twill-test
docker compose --env-file local.env --profile test run --rm --no-deps twill-test --list
docker compose --env-file local.env --profile test run --rm --no-deps twill-test --test <id>
```

The tests make real, paid LLM calls. Use `--test` to run the scenarios your change affects, and run the full suite before larger pull requests. The runner's own offline checks need no running services or credentials:

```bash
docker run --rm --network none twill-test:1 --self-test
```

[twill-test/README.md](twill-test/README.md) describes every scenario, the reports and the exit codes.

If your change adds or changes an HTTP endpoint, update the contracts in `twill-test/contracts/` and the affected scenarios in the same pull request.

## Specifications and larger changes

`openspec/specs/` describes what Twill does, one folder per capability. Larger changes start as a proposal next to those specs, written with [OpenSpec](https://github.com/Fission-AI/OpenSpec). [AGENTS.md](AGENTS.md#when-to-propose-a-change) says which changes need one.

1. Install OpenSpec, which needs Node.js, and set it up for your coding agent. Git ignores the files it generates for Claude Code and Codex. If you use another agent, don't commit them.

   ```bash
   npm install -g @fission-ai/openspec@1.11.0
   openspec init
   ```

2. Ask your agent to propose the change, or run `openspec new change <name>` and write the files yourself.
3. Check it with `openspec validate --all --strict`.
4. Implement it, then run `openspec archive <name>`, which moves its requirements into `openspec/specs/`. Put the proposal, the code and the updated specs in the same pull request. For something big, open a pull request with only the proposal first.

Proposals are public. Leave out customer names, private hosts, credentials and unfixed security problems.

## Pull requests

- Branch from `main` and keep each pull request focused on one change.
- Match the style of the code around your change.
- Write commit messages in the [Conventional Commits](https://www.conventionalcommits.org/) style, with the module as the scope, for example `fix(ml): retry failed OpenSearch writes` or `feat(frontend): add folder search`.
- In the pull request description, explain what changed and why, and list the `twill-test` scenarios or manual checks you ran.
- Never commit credentials, `local.env`, real documents or personal data. Test fixtures must be made up or freely licensed.

## License of contributions

ContextTwill is licensed under the [Apache License 2.0](LICENSE). By submitting a contribution, you confirm that you have the right to submit it and agree that it is licensed under the Apache License 2.0, as described in Section 5 of the license. No separate contributor agreement is needed.
