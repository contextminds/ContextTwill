# Spec Delta

## ADDED Requirements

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

## MODIFIED Requirements

### Requirement: One startup script for both services

`twill-ml/apply-customizations.sh` and `twill-apache/lifecycle/apply-customizations.sh` SHALL be identical. The list of bundled types in them SHALL match the folders in `customizations/`.

#### Scenario: A new bundled type

- **WHEN** a developer adds a type to Twill
- **THEN** they add its folder with the template, prompts and skills to `customizations/`, and its name to both copies of the script
