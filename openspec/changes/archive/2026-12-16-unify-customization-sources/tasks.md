# Tasks

## 1. Record the state before the change

- [x] 1.1 On the commit before the change, build `twill-ml` and `twill-apache`. For `/app/default-prompts`, `/opt/twill/default-skills` and `/opt/twill/lifecycle`, save a sorted list with the path, the mode and the SHA-256 of each file, outside the repository. Check: the lists have 125, 27 and 12 files.
- [x] 1.2 Save the output of `check-customization.py` for the five templates, outside the repository. Check: `board` has 3 mismatches and 2 notes, `clinic-rules-compliance-2` 9 mismatches, `personal` 3 notes, `product-dev` and `school` nothing.

## 2. Move the files and change the builds

- [x] 2.1 Delete the folders of `clinic-internal-docs`, `clinic-rules-compliance` and `health-clinic-compliance`. With `git mv`, move the folders of the other types from `twill-ml/prompts/` and `twill-apache/scripts/llm-api/tools/skills/`, and the templates from `twill-apache/lifecycle/`, to `customizations/<typeId>/`. Check: 91 files are there in 5 folders, 18 files stay in `twill-ml/prompts/`, and `git status` shows only 91 renames and 48 deletions.
- [x] 2.2 Set `$schema` in the five templates to `../../twill-apache/lifecycle/customization.schema.json`. Check: the path exists from each template, and the diff of each has one changed line.
- [x] 2.3 In `compose.yaml`, add the context `customizations` to the builds of `twill-ml` and `twill-apache`. Check: `docker compose --env-file local.env config` shows it for both.
- [x] 2.4 In `twill-ml/Dockerfile`, add the stage that sorts the prompts, and copy its result next to the default prompts. Check: the image builds, and the list of `/app/default-prompts` is the same as in 1.1 without the 41 files of the legacy types.
- [x] 2.5 In `twill-apache/Dockerfile`, add the stage that sorts the skills and templates, copy its result to the paths in the design, and remove the `mv` of `tools/skills`. Check: the image builds, the list of `/opt/twill/default-skills` is the same as in 1.1 without the 7 files of the legacy types, and in `/opt/twill/lifecycle` only the five templates differ, each in the `$schema` line. After group 3, the two Python scripts differ too.
- [x] 2.6 Write `customizations/README.md`: what the folder is, the layout, that operators edit `data/customizations/` instead, and a link to `docs/customization-authoring.md`. Check: the link works.
- [x] 2.7 Update the paths in `README.md`, `AGENTS.md`, `docs/glossary.md` ("Customization File", "Customization Bundle"), `docs/contracts/assistant-skill-catalog.md`, `docs/contracts/entity-dates.md`, the tables and the section "Reference" in `docs/customization-authoring.md`, and the comments in `twill-apache/frontend/src/lib/components/icons/registry.ts`. Check: `uvx --with pyyaml pytest .agents/tests -q` passes, and `git grep` finds no old path of a type or template outside `openspec/` and `docs/superpowers/`, except in the two Python scripts, which group 3 changes.
- [x] 2.8 In `CONTRIBUTING.md`, add `customizations` to the project layout, and describe the option for `docker build` without Compose and that the files are put together in the build. Check: `docker build --build-context customizations=customizations twill-ml` works as written, and without the option the build fails.

## 3. Tools and test

- [x] 3.1 Write `.agents/tests/test_customizations.py` with the checks listed in the design, and add `--with jsonschema` to the command in `.github/workflows/docs.yml`, so that the validator checks the schema too. Check: the test passes. It fails when a type is taken out of one startup script, when a folder of a type is renamed, when a type has no template, and when a folder is added to `twill-ml/prompts/`.
- [x] 3.2 In `check-customization.py`, read the bundled files from `customizations/`, and apply no overrides when the argument is in this folder. Update the description and the examples in the script. Check: `check-customization.py customizations` finds the same as in 1.2, apart from the names of the files. With a copy of `board` in a temporary folder and one changed prompt, it marks this prompt with `(override)`.
- [x] 3.3 In `validate-customization.py`, remove the special case for `lifecycle/<typeId>.customization.json`, and update the description and the examples. Check: `validate-customization.py customizations` exits with 0 and reports the five types as OK without warnings.
- [x] 3.4 Update the section "Checks" in `docs/customization-authoring.md`. Check: each command in it runs as written.

## 4. Check the result

- [x] 4.1 Run `apply-customizations.sh` of both new images with an empty temporary folder at `/opt/twill/customizations`. Check: the folder has exactly the five bundled types, and `diff -r` finds no difference between each of them and its folder in `customizations/`.
- [x] 4.2 In the same way, check a workspace with a legacy type. Check: after startup, `/app/prompts/` and `tools/skills/` in the containers have no folder for `clinic-rules-compliance`. With the files copied to the temporary folder as in the migration plan, both have its files.
- [x] 4.3 Start a local installation that has its own files in `data/customizations/`. Check: both services become healthy, none of these files changed, the dialog for a new workspace offers the same templates as before, and a document uploaded to a `product-dev` workspace gives items with the types of this template.
- [x] 4.4 Run `npx --yes @fission-ai/openspec@1.11.0 validate --all --strict`, the version that CI uses. Check: it passes.
