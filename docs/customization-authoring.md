# Authoring a customization

What has to exist, and what has to agree, for a workspace of a new type to extract, display and
answer correctly. It covers the three hand-written parts of a customization, where they live in
this repository and in an installation, and the names they share.

Terms used here:

- **Customization File**: the `customization.json` document that configures one workspace. It
  declares the workspace's model (Item Types, Node Properties, Node Notes), views, presentation and
  AI Tasks. It is stored per workspace as the workspace settings document
  (`GET`/`PUT /api/workspace/{id}/settings`).
- **Workspace template**: a Customization File offered when a workspace is created or its template
  is changed.
- **Item Type**: a kind of knowledge-base item, for example a task or a decision. Stored in the
  graph as a tag.
- **Node Property**: a property of an item, for example its status. Stored in the graph as a status
  group.
- **Node Note**: a free-text note attached to an item.
- **AI Task**: a predefined assistant task, offered to users as a suggestion and to the assistant as
  a skill.
- **Type id**: the value of `model.typeId`. It names the workspace type and selects everything else
  in this document.

## The parts

Everything selected by one `model.typeId`:

| Part | Bundled types, in the repository | In an installation | Read at run time from | When missing |
| --- | --- | --- | --- | --- |
| Workspace template | `customizations/<typeId>/customization.json` | `data/customizations/<typeId>/customization.json` | `/opt/twill/customizations/<typeId>/customization.json`, through `GET /scripts/customizations.php` | the type is not offered when creating a workspace |
| Extraction prompts | `customizations/<typeId>/prompts/` | `data/customizations/<typeId>/prompts/` | `/app/prompts/<typeId>/` in `twill-ml`. twill-apache sends `prompts_folder = prompts/<typeId>` with every extraction request | per file: the file of the same name in `twill-ml/prompts/` |
| Assistant skills and persona (`*.md` skills, `system-prompt.txt`) | `customizations/<typeId>/skills/` | `data/customizations/<typeId>/skills/` | `/var/www/html/scripts/llm-api/tools/skills/<typeId>/` in `twill-apache`, chosen by `SkillCatalog::skillsDir()` | the whole folder, or `system-prompt.txt` alone: `skills/board` |

`data` is the default host directory. With `TWILL_DATA_DIR` set, use that path instead.

`typeId` must match `^[A-Za-z0-9_-]+$`. A missing or malformed `typeId` selects the fallbacks.
Every fallback is silent at run time. A workspace whose stored document is unusable gets
`twill-apache/scripts/default.customization.json` (type id `board`).

### How the parts reach the running services

The bundled types are in `customizations/` of the repository, with the same layout as in an
installation. They are built into the images of `twill-ml` and `twill-apache`. A change there has
an effect only in images built afterwards, and an installation that already has its own copies keeps
them.

The `twill-ml` and `twill-apache` containers run `apply-customizations.sh` on every start, before
the service starts:

1. **Seeding.** For each bundled type (`board`, `clinic-rules-compliance-2`, `personal`,
   `product-dev`, `school`), it creates `data/customizations/<typeId>/`. `twill-apache` writes
   `customization.json` from the bundled template if the file does not exist yet. Each service
   fills its own `prompts/` or `skills/` folder with copies of the bundled files if the folder is
   empty.
2. **Overlay.** Each service builds its prompt or skill tree from the bundled files, then links
   every eligible file from `data/customizations/<typeId>/prompts/` or `skills/` over it, file by
   file. Eligible are regular files, not symbolic links: `*.txt` and `*.json` in `prompts/`, `*.md`
   and `system-prompt.txt` in `skills/`. Everything else is ignored. A type folder whose name does
   not match the type id pattern, or that is a symbolic link, is ignored.

Consequences for authors:

- **Operators own seeded files.** Once a bundled type's folder has been seeded, its copies win over
  the image's files. An updated image does not change them. Emptying the folder brings the bundled
  files back on the next start. Deleting `customization.json` re-seeds the template.
- **Edits to an existing prompt or skill file take effect on the next read**, because the running
  tree links to the file. Adding, renaming or removing a file takes effect only after a restart:

  ```bash
  docker compose --env-file local.env restart twill-ml twill-apache
  ```

- **A new type needs its own folder.** Create `data/customizations/<typeId>/`, copy a template into
  it as `customization.json`, set `model.typeId` to the folder name, and add `prompts/` and
  `skills/` as needed. A new type has no bundled files, so every prompt it does not provide falls
  back to the root prompts, and its skills folder exists only if it provides at least one eligible
  skill file.

### Workspace templates

`GET /scripts/customizations.php` lists the template ids, and `GET /scripts/customizations.php?t=<typeId>`
returns one template. A folder is offered only if its name matches the type id pattern, it is not a
symbolic link, and it holds a regular, readable `customization.json`. A listed template is served
only if it is a usable Customization File (non-empty `model.itemTypes` and `model.nodeProperties`,
a supported `schemaVersion` MAJOR) and its `model.typeId` equals the folder name. Otherwise the
endpoint answers 500, and the frontend reports the template as invalid.

- **Creating a workspace** stores a copy of the template with `workspaceName` and `companyName`
  replaced by the values entered in the form.
- **Changing a workspace's template** (workspace administration) stores the template but keeps the
  workspace's `workspaceName`, `companyName`, `interfaceLanguage` and `kbLanguage`.

Either way the workspace keeps its own copy. Later edits to the template do not reach existing
workspaces until the template is applied again.

### Uploads and assistant-written documents

Both get the same bundle options. `prompts_folder`, `language` and `company_name` are added by
`DocumentMapper::withBundleOptions()` (`twill-apache/scripts/docmap-api/document_mapper.php`).
`ingest_doc.php` calls it for uploads, and `DocumentMapper::uploadAndMapText()` calls it for every
text document, including the ones the assistant writes with `knowledge_base_write`. The remaining
extraction options are the same too: both start from
`docmap-api/settings/default_llm_options.json.php`, which `docmapDefaultExtractionOptions()`
(`document-model-options.php`) loads. An upload request can override single keys with its
`options` field; the assistant sends none. The extraction model is not part of a customization.
It comes from the installation's model configuration.

### Root prompts

The root prompts in `twill-ml/prompts/` **are board-domain prompts** (not identical to
`prompts/board/`): they speak of meeting minutes, board documents and "the company". A
customization that omits a domain-bearing prompt file therefore extracts with board instructions.
The domain-bearing files are `kg-extraction.txt`, `kg-relations-extraction.txt`,
`kg-relations-extraction-with-context.txt`, `status-extraction.txt`, `summary-extraction.txt` and
`doc-summary-extraction.txt`, each with its `-schema.json`. The remaining root prompts
(`compress.txt`, `merge-and-compress.txt`, `kg-mapping.txt`) are domain-neutral and are normally
left to the fallback.

## Who reads what

- **twill-ml never reads the Customization File.** It receives only `prompts_folder`, `language`
  (from `kbLanguage.default`) and the prompt variable `company_name` (from `companyName`). Every
  Item Type, Node Property and value the extraction may produce is spelled out in the prompt text
  by hand.
- **twill-apache reads the Customization File** for the assistant's tool definitions
  (`tool-defs.template.json`, expanded by `tool_defs_builder.php` with the Item Type ids, their
  display names, the strategy categories and the skill catalog) and when it writes extracted items
  to the graph (the ids of the `summary` and `lifecycle` properties, the Node Note keys, whether a
  `deleted` status value is declared). It also reads `kbKind` for the wording of tool descriptions
  and name fallbacks, and `customizations.php` reads templates as described above.
- **The frontend reads the Customization File** for views, presentation and AI Tasks. It carries
  `kbKind` without using it yet.
- **The graph stores Item Types as tags and Node Properties as status groups**, and neither twill-ml
  nor the twill-apache graph writer filters them against the Customization File. An id that only
  the prompt knows is therefore stored, and the frontend has no declaration to display it with.

Nothing at run time compares the prompt text with the Customization File. Agreement between them
is the author's job and is checked by `check-customization.py` (see [Checks](#checks)).

## Names that must agree

| In the Customization File | Must appear in | Form |
| --- | --- | --- |
| `model.itemTypes[].id` | `kg-extraction.txt` | the `"type": "a" \| "b" \| …` line of the output structure. The Item Type `entity` is written `"named entity"` (twill-ml maps it back). `authoredText` is the Item Type of a document. The platform creates the item of the ingested document itself, so a prompt never extracts that one. A prompt that lists `authoredText` extracts the documents the text refers to, as the prompts of `product-dev`, `school` and `clinic-rules-compliance-2` do. `check-customization.py` does not report `authoredText` when a prompt leaves it out. |
| `model.nodeProperties[].id` extracted with the item | `kg-extraction.txt` | a key of the `MetadataSchema = { … }` line |
| `model.nodeProperties[].id` assigned after extraction (the `lifecycle` property, importance flags, stage-like enums) | `status-extraction.txt`, and `includeMetadata` in `status-extraction-schema.json` so the current value is shown to the model | named in the instructions and in the output schema |
| every `values[].id` of an enum property | the prompt that sets the property | quoted, with a sentence on when to use it |
| `aiTasks[].id` of a task available to agents | `skills/<typeId>/<id>.md` | file name. A task without its file is logged and left out of the catalog. A task whose `availableTo` omits `agent` removes the file of the same name from the catalog. |
| `companyName` | nowhere in prompts or skills | prompts use `{{ company_name }}`, `system-prompt.txt` uses `${clientName}`. No other `${…}` token is substituted in a system prompt. |

`MetadataSchema` also carries `source` and `confidence`, which are extraction bookkeeping and are
not Node Properties. The `summary` property is written by summary extraction and `itemEnteredKB`
by the platform; neither is emitted by `kg-extraction.txt`.

## Conventions the code relies on

These ids are looked up by name or by role, so a customization gets the behaviour only by using
them:

| Convention | Effect |
| --- | --- |
| Node Property with role `lifecycle`, values with `phase` `open` / `closed` | Defines which items the assistant's open-items overview lists. |
| Node Property with role `summary` | Receives the item summary. |
| Node Properties `itemDate` and `itemEnteredKB` | `itemDate` is the date the item's content refers to, derived during extraction; `itemEnteredKB` is when the item entered the knowledge base, set by the platform. |
| Node Property with the id `strategicCategory` | Enables the tool `knowledge_base_get_strategy_context`. The value `strategic_info` is left out of that tool's default answer. |
| Lifecycle value with the id `deleted` | Lets a later document mark an item deleted. |
| Item Type `kind` `transactional` | These types are the default sections of the open-items overview. Without any, all types are. |
| `model.nodeNotes[].uri` | The last path segment is the metadata key the extraction emits for that note. |

## Kind of knowledge base

The optional top-level `kbKind` declares whose knowledge base the workspace holds:
`organizational` (the default) or `personal`. Values are matched case-sensitively, without
trimming. An unrecognized value, including a non-string, is read as `organizational` and logged
by twill-apache. No reader rejects the document or selects the default customization because of
`kbKind`.

| Key | `organizational` | `personal` |
| --- | --- | --- |
| `graphName` | `the company knowledge graph` | `the personal knowledge graph` |
| `implicitWriteValue` | `would be valuable to other team members in future queries` | `is worth keeping for future conversations` |
| `strategySubject` | `the company's long-term strategic context` | `<name>'s long-term goals and context`; without a usable name `the owner's long-term goals and context` |
| `ownerFallback` | `the organization` | `the owner of this knowledge base` |
| `clientNameFallback` | `unknown organization (ask if needed)` | `unknown person (ask if needed)` |
| `documents` | `the organization's documents` | `the knowledge base owner's documents` |

Bump `modelVersion` when `kbKind` changes, because the tool descriptions change and nothing else
records it.

## Fixed outside the customization

A customization cannot change these. A customization that needs one of them changed is a code
change, not an authoring task:

- The assistant's tools and their descriptions (`tool-defs.template.json`). Only the bracketed
  tokens vary per workspace. `aiTasks[].toolsToUse` is a frontend default, not an allow-list.
- The wording in those descriptions and in the code fallbacks follows `kbKind`. Only the two
  kinds `organizational` and `personal` exist; the examples inside `knowledge_base_write` stay
  organization-flavoured.
- `companyName` is required by the schema and by the frontend parser, and holds the organization's
  or the person's name.
- The extraction pipeline's stages and their order, and the extraction model.
- The list of bundled types that start-up seeds (`apply-customizations.sh`).

## Checks

Run both from the repository root:

```bash
python3 twill-apache/lifecycle/validate-customization.py data/customizations
```

```bash
python3 twill-apache/lifecycle/check-customization.py data/customizations
```

### Validating the Customization File and the folder layout

Instead of the whole customizations folder, the argument can be one type folder
(`data/customizations/<typeId>`) or an individual Customization File. To check the bundled types in
the repository, use `customizations` as the argument. The script checks:

- the document against `twill-apache/lifecycle/customization.schema.json`, if the Python package
  `jsonschema` is installed (`pip install jsonschema`); otherwise it skips this check and says so;
- the cross-references the schema cannot express: every referenced Item Type, Node Property and
  value is declared, view properties are assigned to the item types the view shows, unique roles
  are unique, and the language defaults are among the available languages;
- the template rules of `customizations.php`: the folder name and `model.typeId` agree, and nothing
  on the path is a symbolic link;
- which files in `prompts/` and `skills/` start-up links and which it ignores, and prompt file
  names that twill-ml never reads.

It prints `ERROR` for anything that keeps a template from being served or a document from being
read, and `WARNING` for files start-up ignores. It exits 1 if it found an error, otherwise 0, and
changes nothing.

### Comparing the Customization File with prompts and skills

`check-customization.py` checks the [names that must agree](#names-that-must-agree) and the
fallbacks. It compares each Customization File with the prompts and skills its workspaces get,
assembled the way start-up assembles them: the type's bundled files from `customizations/<typeId>/`,
the eligible override files linked over them, and the root prompts or the `board` skills where the
type has none.

Its arguments work like the validator's. A type folder, or a customizations folder, uses that
folder's overrides. With `customizations`, the folder of the bundled types, there are none to apply.
A loose JSON file is compared with the bundled files only, unless `--customizations <folder>` names
the overrides to apply. Findings name the file they come from, with `(override)` for an operator's
file:

- `MISMATCH`: the parts disagree. A type, property, value or task is named on one side only, a
  system prompt uses a token other than `${clientName}`, or a prompt or skill contains the literal
  `companyName`.
- `FALLBACK`: a file or folder is missing, and the finding names the fallback that applies.
- `NOTE`: worth a look and often intended, for example organization wording in a `personal`
  customization or an undocumented prompt variable.

It reports and does not refuse: it exits 0 whenever it could run, 1 with `--strict` if there is a
`MISMATCH` or `FALLBACK`, and 2 when a file or folder is unreadable. Its comparison of prompt text
is textual, so a finding is a prompt to look. When a difference is intended, record it with the
customization instead of changing the prompt to silence it.

The bundled templates declare `"$schema": "../../twill-apache/lifecycle/customization.schema.json"`,
which resolves in `customizations/<typeId>/` of the repository. In a seeded copy under
`data/customizations/<typeId>/` it does not resolve. That only affects editor hints, not the
validator or the services.

## Reference

[`product-dev`](../customizations/product-dev/) is the customization to copy from. It passes
`check-customization.py` with no findings. For a personal knowledge base, start from `personal`.
