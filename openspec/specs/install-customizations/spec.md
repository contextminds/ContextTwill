# Installation Customizations Specification

## Purpose

An operator can change the workspace templates, extraction prompts and assistant skills of an installation, and add their own types of workspaces, without building images. This spec covers where these files are, how they combine with the files in the images, and how the application offers templates. How to write them is described in [customization-authoring.md](../../../docs/customization-authoring.md).

## Requirements

### Requirement: One folder per type

Each type of workspace SHALL have a folder `${TWILL_DATA_DIR}/customizations/<typeId>/`:

| File or folder | Content | Used by |
| --- | --- | --- |
| `customization.json` | workspace template | `twill-apache` |
| `prompts/` | extraction prompts, `.txt` and `.json` | `twill-ml` |
| `skills/` | assistant skills, `.md`, and `system-prompt.txt` | `twill-apache` |

The name of the folder SHALL be the `model.typeId` of the template and SHALL contain only letters, digits, `_` and `-`.

Twill SHALL come with the types `board`, `clinic-rules-compliance-2`, `personal`, `product-dev` and `school`.

#### Scenario: A new type

- **WHEN** an operator adds a folder `my-type` with a valid `customization.json`
- **THEN** users can choose the template when they create a workspace

### Requirement: Default files on the first start

On each start, `twill-apache` SHALL create a missing `customization.json` and fill a missing or empty `skills/` of each bundled type with the files from its image. `twill-ml` SHALL do the same with `prompts/`. Both SHALL finish before they accept requests.

Files that exist SHALL NOT be changed, and a folder that isn't empty SHALL NOT be filled, also after an update of the image.

If a path that should be a folder or a file is something else, such as a symbolic link, the start SHALL fail with a message that names the path.

#### Scenario: First start

- **WHEN** Twill starts with an empty data folder
- **THEN** the five types are there with their templates, prompts and skills

#### Scenario: An edited template and an update

- **WHEN** an operator has edited `board/customization.json` and installs a newer version of Twill
- **THEN** the edited file stays

### Requirement: Own files replace the defaults one by one

On each start, the services SHALL combine the files from the image with the files in the customization folder. A file of the operator SHALL replace the file of the same type and name from the image. All other files from the image SHALL stay available.

Only regular files with the names listed above SHALL be used. Symbolic links, subfolders, other files and folders with an invalid name SHALL be ignored.

#### Scenario: One changed prompt

- **WHEN** the folder `product-dev/prompts/` contains only `kg-extraction.txt`
- **THEN** this file is used, together with the other prompts from the image

#### Scenario: A symbolic link

- **WHEN** `skills/` contains a symbolic link to a file elsewhere
- **THEN** the link is ignored

### Requirement: When changes take effect

A change of the content of a prompt or a skill that is in use SHALL take effect with its next use. Adding, renaming or removing such a file SHALL take effect after a restart of `twill-ml` or `twill-apache`. A change of a template SHALL take effect at once for new workspaces. It SHALL NOT change the workspaces that use it, because each workspace has its own copy in its settings.

After a file is removed, the service SHALL use the one from its image. If there is none, the usual replacement applies, see [assistant-skill-catalog](../assistant-skill-catalog/spec.md) for skills and [extraction-document-to-graph](../extraction-document-to-graph/spec.md) for prompts. The removed file SHALL be created again only if its folder is empty at the next start.

#### Scenario: A prompt is edited

- **WHEN** an operator edits a prompt that is in use and a user uploads a document
- **THEN** the extraction uses the new text without a restart

#### Scenario: An own prompt is removed

- **WHEN** an operator removes their `kg-extraction.txt` and restarts `twill-ml`
- **THEN** the prompt from the image is used

### Requirement: List of templates

`GET /scripts/customizations.php` SHALL return the IDs of all types that have a readable `customization.json`, sorted by name. With the parameter `t`, it SHALL return the template of this type. Both SHALL be read from the disk with each request.

Every signed-in user SHALL be able to use it, also one without a workspace.

| Case | Response |
| --- | --- |
| no valid sign-in | 401 |
| invalid or repeated `t` | 400 |
| no template for the type | 404 |
| the template isn't valid, or its `model.typeId` isn't the name of the folder | 500, without the content |
| the backend can't check the sign-in | 503 |

#### Scenario: A user creates their first workspace

- **WHEN** a new user without a workspace asks for the list
- **THEN** they get the IDs of all templates

#### Scenario: An invalid template

- **WHEN** an operator makes a mistake in the JSON of a template and a user chooses it
- **THEN** the request fails with 500, and no workspace is created from it

### Requirement: Files can't be read directly

The files in the customization folder, the default files in the image and the combined skills SHALL NOT be reachable by their path over HTTP. No value of `t` SHALL make it possible to read another file.

#### Scenario: A path in the parameter

- **WHEN** a user sends `t=../../etc`
- **THEN** the response is 400

### Requirement: One startup script for both services

`twill-ml/apply-customizations.sh` and `twill-apache/lifecycle/apply-customizations.sh` SHALL be identical. The list of bundled types in them SHALL match the folders in `customizations/`.

#### Scenario: A new bundled type

- **WHEN** a developer adds a type to Twill
- **THEN** they add its folder with the template, prompts and skills to `customizations/`, and its name to both copies of the script

### Requirement: One source folder per type

The repository SHALL keep the files of each type in `customizations/<typeId>/`, with the same layout as the folder of the type in an installation: `customization.json`, `prompts/` and `skills/`. Each folder SHALL have all three parts, and its name SHALL be the `model.typeId` of the template.

The images SHALL contain prompts, skills and templates of these types only.

`twill-ml/prompts/` SHALL contain only the default prompts, which apply when a type has no file of its own.

#### Scenario: The source and a new installation are the same

- **WHEN** Twill starts with an empty data folder
- **THEN** the folder of each bundled type in the installation has the same files with the same content as its folder in `customizations/`

#### Scenario: The tools accept the source folder

- **WHEN** an author runs `validate-customization.py` or `check-customization.py` with the folder `customizations`
- **THEN** the tool checks every type, together with its prompts and skills

### Requirement: An installation doesn't read the source folder

A running installation SHALL use only the files in its images and in `${TWILL_DATA_DIR}/customizations/`. A change in `customizations/` of the repository SHALL take effect only in images that are built afterwards, and SHALL NOT change files that the installation already has.

#### Scenario: A prompt is changed in the repository

- **WHEN** an operator updates to a version with a changed prompt of `board`, and their `board/prompts/` already has a file with this name
- **THEN** their file stays and is used
