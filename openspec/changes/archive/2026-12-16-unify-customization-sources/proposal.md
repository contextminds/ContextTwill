# Proposal

## Why

Everything that belongs to one type of workspace (its template, extraction prompts and assistant skills) is written by hand and must use the same names, but the repository keeps the three parts in three places of two services. An author has to find and compare them across folders, and the layout differs from the one that operators see in `data/customizations/<typeId>/`.

## What Changes

- A new folder `customizations/<typeId>/` at the root of the repository holds `customization.json`, `prompts/` and `skills/` of each type. The layout is the same as in an installation.
- The folders of types move there from `twill-ml/prompts/` and `twill-apache/scripts/llm-api/tools/skills/`, and the templates from `twill-apache/lifecycle/`. `twill-ml/prompts/` keeps only the default prompts, which apply when a type has no file of its own.
- The images of `twill-ml` and `twill-apache` are built with the new folder. The paths inside the images, the startup script and the running services don't change.
- **BREAKING:** The prompts and skills of `clinic-internal-docs`, `clinic-rules-compliance` and `health-clinic-compliance` are removed. These types are legacy: they have no template, so nobody can choose them for a new workspace. An existing workspace with one of these types uses the default prompts and the skills of `board` after the update, unless the operator keeps the files (see [design.md](design.md#migration-plan)).
- `check-customization.py` and `validate-customization.py` work with the new folder.
- A test in CI checks that the folder, the templates and the startup script agree.
- **BREAKING** for developers only: `docker build twill-ml` and `docker build twill-apache` need the additional option `--build-context customizations=customizations`. The documented `docker compose build` commands stay the same.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `install-customizations`: where the source of the bundled types is, how it relates to the folder in an installation, and that the images contain no other types.
- `assistant-skill-catalog`: the requirement names the skill files of a type without a path in the repository that no longer exists.
- `item-date-display`: the two requirements about the shipped templates name their new folder.

## Impact

- **Files:** 66 prompts, 20 skill files and 5 templates move. Their content stays, except for the `$schema` line of the templates, which only editors use. 41 prompts and 7 skill files of the legacy types are deleted.
- **Build:** `compose.yaml`, `twill-ml/Dockerfile`, `twill-apache/Dockerfile`.
- **Tools and CI:** the two scripts in `twill-apache/lifecycle/`, and a new test in `.agents/tests/`.
- **Documentation:** `README.md`, `CONTRIBUTING.md`, `AGENTS.md`, `docs/customization-authoring.md`, `docs/glossary.md`, `docs/contracts/assistant-skill-catalog.md`, `docs/contracts/entity-dates.md`.
- **Installations:** files in `data/customizations/` stay as they are, and an update works as before. Only workspaces with a legacy type are affected.
- **API, database, frontend:** no change, apart from comments that name the old path.
