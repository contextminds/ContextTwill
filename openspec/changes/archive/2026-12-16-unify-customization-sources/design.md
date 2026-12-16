# Design

## Context

See [proposal.md](proposal.md) for the reason. How it works now:

- Compose builds each service with its own folder as the build context, so `twill-ml` and `twill-apache` can't see files elsewhere in the repository.
- `twill-ml/Dockerfile` copies `prompts/` to `/app/default-prompts/`. `twill-apache/Dockerfile` moves `scripts/llm-api/tools/skills/` to `/opt/twill/default-skills/` and copies `lifecycle/`, with the templates, to `/opt/twill/lifecycle/`.
- On each start, `apply-customizations.sh` reads these three folders, fills `data/customizations/` and builds the folders that the services read. The services know only the result.
- A missing prompt or skill isn't an error. The default prompts or the skills of `board` are used instead. Startup stops when the image has no files for a bundled type, but only if the folder of the installation is empty.

## Goals / Non-Goals

**Goals:**

- The images contain the same files at the same paths as before, without the files of the legacy types. This makes the change possible to check without comparing the behaviour of the services.
- `customizations/` and `data/customizations/` have the same layout, so the same tools work with both.

**Non-Goals:**

- One startup script instead of two copies, or a list of bundled types that is derived from the folders. Both become easier with this change, but they change how the services start.
- Changes of prompts, skills or templates. `check-customization.py` reports 3 mismatches for `board` and 9 for `clinic-rules-compliance-2`, and it should report the same after the change.

## Decisions

### A second build context

`compose.yaml` gives both builds the folder as a named context:

```yaml
build:
  context: ./twill-ml
  additional_contexts:
    customizations: ./customizations
```

The versions of Compose (2.24) and buildx (0.17) that Twill requires support it.

Alternatives:

- The root of the repository as the build context. Rejected, because the context would contain `data/` and `local.env` unless an ignore file excludes them, and every `COPY` in both files would change.
- Symbolic links from the services to the new folder. Rejected, because a build can't follow links that leave its context.
- A script that copies the files before the build. Rejected, because every documented build and update would need one more step.

### The build restores the old layout

Each Dockerfile gets a small stage that reads the named context and sorts the files:

| Source | In the image |
| --- | --- |
| `customizations/<typeId>/prompts/` | `twill-ml`: `/app/default-prompts/<typeId>/` |
| `customizations/<typeId>/skills/` | `twill-apache`: `/opt/twill/default-skills/<typeId>/` |
| `customizations/<typeId>/customization.json` | `twill-apache`: `/opt/twill/lifecycle/<typeId>.customization.json` |

The stage goes through the folders it finds, so a new type needs no change in a Dockerfile. `twill-apache/Dockerfile` no longer moves `tools/skills/`, because the folder isn't in the sources. Startup creates it, as before.

Alternative: copy `customizations/` unchanged into both images and adapt the startup script. Rejected for this change, because then a difference between the old and the new images would be expected, and a mistake would be hard to see.

### The legacy types are removed

The files of `clinic-internal-docs`, `clinic-rules-compliance` and `health-clinic-compliance` are deleted instead of moved. `clinic-rules-compliance-2` is the type that Twill offers for this purpose. Then every folder in `customizations/` is a complete type, and the list in the startup script matches the folders.

Nothing in the code names these types. A workspace that still has one gets the same replacement as any type without files. Twill doesn't change its `model.typeId`.

### What stays where it is

- The default prompts stay in `twill-ml/prompts/`. They belong to no type.
- `twill-apache/scripts/default.customization.json` stays. It has the type `board`, but it isn't the template: it is used when the settings of a workspace are missing or unusable.
- The schema and the two Python scripts stay in `twill-apache/lifecycle/`, because several specs and documents name them there.

### The `$schema` line

The templates get `"$schema": "../../twill-apache/lifecycle/customization.schema.json"`, so editors find the schema. No service reads the line. In `data/customizations/` it doesn't resolve, as before. It is the only difference in content that the move makes.

### The tools treat the source as "bundled files only"

`check-customization.py` looks for bundled files in `customizations/`. When its argument is this folder or something in it, there are no overrides to apply, and the labels and the summary say so. `validate-customization.py` can already read a folder with this layout. It loses the special case for `lifecycle/<typeId>.customization.json`.

### A test for what must agree

`.agents/tests/test_customizations.py` runs in the existing CI job and needs no services. It checks that both startup scripts are identical, that their list matches the folders in `customizations/`, that each folder has a template, prompts and skills, that the folder names match `model.typeId`, that `twill-ml/prompts/` has no folders, and that the validator finds no errors. The specs require most of this already, but nothing checks it.

### A short README in the new folder

Two folders with the name `customizations` can be confused. `customizations/README.md` says that this one is the source for the images, and that operators edit `data/customizations/`. The build and the tools look only at folders, so the file doesn't disturb them.

## Risks / Trade-offs

- [A file is missing in an image, and the default is used silently. An existing installation hides this, because its own copies win] → Compare lists of the files in the old and the new images, and fill an empty data folder from the new images and compare it with `customizations/`.
- [A workspace still has a legacy type. After the update, extraction uses prompts for another domain, and no message says so] → The proposal names the types, and the migration plan says how to find such a workspace and how to keep the files.
- [`docker build twill-ml` without the new option fails with a message about an image `customizations`] → `CONTRIBUTING.md` explains the option. The documented builds of both services use Compose.
- [The services, started from the repository without Docker, don't find the files of the types] → This was never documented. `CONTRIBUTING.md` says that the files are put together in the build.
- [An operator edits `customizations/` in their clone, and nothing happens] → The README in the folder and the main README say which folder to edit.
- [An operator added their own files to the old folders in their clone] → Git doesn't move them. The update instructions already stop when `git status` lists such files. They belong in `data/customizations/`.

## Migration Plan

Operators update as before: get the new code, build, start. `data/customizations/` isn't changed. To go back, check out the previous version and build again.

The type of a workspace is `model.typeId` in its settings. If it is a legacy type, the operator has two options:

- Apply a current template in the workspace settings, for example `clinic-rules-compliance-2`. New documents are then extracted with its prompts.
- Keep the type. Before the update, copy the files of the type from the previous version, `twill-ml/prompts/<typeId>/` and `twill-apache/scripts/llm-api/tools/skills/<typeId>/`, to `prompts/` and `skills/` in `data/customizations/<typeId>/`. Startup uses them like the files of any own type.

The move, the build and the documentation are one pull request, because the images can't be built with only a part of it.
