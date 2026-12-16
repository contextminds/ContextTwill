# Guide for coding agents

**Were you asked to install, update, connect or repair Twill?** Follow [install-instructions-for-llm.md](install-instructions-for-llm.md) and the `twill-*` skills in `.agents/skills/`. You don't need the rest of this page.

The rest is for changing ContextTwill itself.

## Where things are

- [CONTRIBUTING.md](CONTRIBUTING.md): project layout, development setup, tests and pull requests
- [docs/glossary.md](docs/glossary.md): the terms to use in code, specs and documentation
- [docs/contracts/](docs/contracts/): behaviour that spans several services. Check it before changing anything that another service reads or calls.
- [docs/datamodels/](docs/datamodels/): the ontology and SHACL shapes of the knowledge graph
- [customizations/](customizations/): the bundled types of workspaces, each with its template, extraction prompts and assistant skills
- [docs/customization-authoring.md](docs/customization-authoring.md): how to write a workspace template, with its prompts and skills
- [twill-test/contracts/](twill-test/contracts/): the HTTP API of the backend (`openapi.yaml`) and of the PHP scripts (`php-endpoints.yaml`)
- [openspec/](openspec/): what each capability does (`specs/`) and proposed changes (`changes/`)

## When to propose a change

| Change | What to do |
| --- | --- |
| New feature or capability, breaking change, change to the API, the data model or the architecture | Write an OpenSpec change first |
| Bug fix that restores the specified behaviour, tests, dependency update, documentation, typo | Go straight to a pull request |

- Read the spec of the capability you're changing first. If the code and the spec disagree, say so and ask which one is right.
- Specs describe what Twill does now. Planned work stays in `openspec/changes/` until it's implemented.
- Use the glossary's terms. If a new term comes up repeatedly, add it there.
- Don't add design documents to `docs/superpowers/`. New designs belong in an OpenSpec change.

## What must not be written here

This repository is public. Never write customer names, private hosts, credentials, personal data or real documents into code, specs, proposals, test data or commit messages. Report security problems as described in [SECURITY.md](SECURITY.md), not in an issue or a proposal.

## References in older code comments

Some comments cite `research.md`, `data-model.md`, `decisions-log.md`, `contracts/backend-usage.md` or `specs/0NN-…`. Those design notes were never published. Rely on the code and on `openspec/specs/` instead, and remove such a reference when you change the code around it.
