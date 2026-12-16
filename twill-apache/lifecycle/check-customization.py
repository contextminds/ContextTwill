#!/usr/bin/env python3
"""Compare a Twill Customization File with the prompts and skills its workspaces will get.

A customization is the three parts selected by one model.typeId (see
docs/customization-authoring.md):

  * the Customization File            <customizations>/<typeId>/customization.json
  * the extraction prompts            customizations/<typeId>/prompts/, overlaid by
                                      <customizations>/<typeId>/prompts/
  * the assistant skills and persona  customizations/<typeId>/skills/, overlaid by
                                      <customizations>/<typeId>/skills/

customizations/ in the repository holds the bundled types. <customizations> is the folder
mounted at /opt/twill/customizations (by default data/customizations), or customizations/
itself. The prompts and skills are compared as container start-up (apply-customizations.sh)
assembles them: the bundled files of the type, with every eligible override file linked
over them, and the usual fallbacks (root prompts in twill-ml/prompts/ per file, the board
skills folder) where the type has none. The three parts are written by hand and nothing at
run time compares them, so their vocabularies drift. This script reports where they differ.
It reads files only.

Checks include item types, node properties and values, prompt variables, skill tasks,
embedded company names, and organization wording in personal customizations. Unknown kbKind
values are reported as notes.

Findings:
  MISMATCH  the parts disagree (a type, property, value or task named on one side only)
  FALLBACK  a file or folder is missing, so the run-time fallback named in the finding applies
  NOTE      worth a look, often intended

Each argument is a customizations folder (every type folder with a customization.json in
it is checked), one type folder, or a JSON file. A type folder or its customization.json
uses the overrides of its own customizations folder; in customizations/ of the repository
there are none. Any other JSON file is compared with the bundled prompts and skills only,
unless --customizations names a customizations folder whose overrides apply.

Exit status: 0 when the check ran (findings or not), 1 with --strict when there is any
MISMATCH or FALLBACK, 2 when a check could not run (unreadable file, folder not found).

Usage, from the repository root:
  python3 twill-apache/lifecycle/check-customization.py data/customizations
  python3 twill-apache/lifecycle/check-customization.py data/customizations/my-type
  python3 twill-apache/lifecycle/check-customization.py customizations
  python3 twill-apache/lifecycle/check-customization.py FILE --customizations data/customizations --strict
"""
import argparse
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
TEMPLATE_NAME = "customization.json"
TYPE_ID_RE = re.compile(r"^[A-Za-z0-9_-]+$")
DEFAULT_TYPE_ID = "board"  # SkillCatalog::DEFAULT_TYPE_ID in twill-apache
# Extraction emits this label; twill-ml stores it under the right-hand id (cm/doc2kg.py stags_mappings).
PROMPT_TYPE_ALIASES = {"named entity": "entity"}
# Created by the platform for authored documents, never by extraction.
PLATFORM_ITEM_TYPES = {"authoredText"}
# Extraction bookkeeping keys in MetadataSchema that are not node properties.
EXTRACTION_ONLY_KEYS = {"source", "confidence"}
# Root prompts that carry domain wording (they are the board prompts). The other root
# prompts (compress, merge-and-compress, kg-mapping) are domain-neutral.
DOMAIN_PROMPTS = [
    "kg-extraction.txt", "kg-relations-extraction.txt", "kg-relations-extraction-with-context.txt",
    "status-extraction.txt", "summary-extraction.txt", "doc-summary-extraction.txt",
]
PROMPT_VARS_ALWAYS = {"company_name", "language"}
SYSTEM_PROMPT_TOKENS = {"${clientName}", "${customization.clientName}"}
PLACEHOLDER_COMPANY_NAMES = {"new company", "acme inc.", "acme inc"}
KB_KINDS = {"organizational", "personal"}
ORG_WORDING = re.compile(r"\b(compan(?:y|ies)|organi[sz]ations?|team members?|employees?|colleagues?)\b", re.IGNORECASE)

TYPE_UNION_RE = re.compile(r'"type":\s*((?:"[^"]+"\s*\|\s*)+"[^"]+")')
METADATA_SCHEMA_RE = re.compile(r"^MetadataSchema\s*=\s*\{(.*)\}\s*$", re.M)
METADATA_KEY_RE = re.compile(r'"([A-Za-z0-9_]+)"\s*\?')
JINJA_VAR_RE = re.compile(r"\{\{\s*([A-Za-z_][A-Za-z0-9_]*)")
DOLLAR_TOKEN_RE = re.compile(r"\$\{[A-Za-z.]+\}")


def read(path):
    with open(path, encoding="utf-8") as fh:
        return fh.read()


def quoted(text, token):
    return f'"{token}"' in text



def read(path):
    with open(path, encoding="utf-8") as fh:
        return fh.read()


def quoted(text, token):
    return f'"{token}"' in text


def eligible(asset_dir, name, path):
    """apply-customizations.sh supported_file(), plus its regular-file and no-link rule."""
    if os.path.islink(path) or not os.path.isfile(path):
        return False
    if asset_dir == "prompts":
        return name.endswith((".txt", ".json"))
    return name.endswith(".md") or name == "system-prompt.txt"


class Layout:
    """The repository's bundled prompts and skills, and optionally a customizations folder."""

    def __init__(self, repo, customizations=None):
        self.prompts_root = os.path.join(repo, "twill-ml", "prompts")
        self.bundled_root = os.path.join(repo, "customizations")
        # The source folder of the bundled types doesn't override itself.
        if customizations and os.path.realpath(customizations) == os.path.realpath(self.bundled_root):
            customizations = None
        self.customizations = customizations

    def override_dir(self, type_id, asset_dir):
        if not self.customizations:
            return None
        type_dir = os.path.join(self.customizations, type_id)
        folder = os.path.join(type_dir, asset_dir)
        if os.path.islink(type_dir) or not os.path.isdir(type_dir):
            return None
        if os.path.islink(folder) or not os.path.isdir(folder):
            return None
        return folder

    def files(self, type_id, asset_dir):
        """{name: (path, label)} as start-up assembles <asset_dir>/<type_id>/, and whether the
        folder exists at run time at all."""
        bundled = os.path.join(self.bundled_root, type_id, asset_dir)
        result, exists = {}, False
        if os.path.isdir(bundled):
            exists = True
            for name in sorted(os.listdir(bundled)):
                path = os.path.join(bundled, name)
                if os.path.isfile(path):
                    result[name] = (path, f"{asset_dir}/{type_id}/{name}")
        override = self.override_dir(type_id, asset_dir)
        if override:
            for name in sorted(os.listdir(override)):
                path = os.path.join(override, name)
                if eligible(asset_dir, name, path):
                    exists = True
                    result[name] = (path, f"{asset_dir}/{type_id}/{name} (override)")
        return result, exists


def check(doc, layout, customization_name="Customization File"):
    findings = []

    def add(level, text):
        findings.append((level, text))

    model = doc.get("model", {})
    item_types = {t["id"]: t for t in model.get("itemTypes", [])}
    props = {p["id"]: p for p in model.get("nodeProperties", [])}
    note_keys = {os.path.basename(n.get("uri", "").rstrip("/")) for n in model.get("nodeNotes", [])}

    # --- typeId and folders -------------------------------------------------
    type_id = model.get("typeId")
    if not isinstance(type_id, str) or not TYPE_ID_RE.match(type_id):
        add("FALLBACK", f"model.typeId is {type_id!r}: extraction uses the root (board) prompts and the "
                        f"assistant uses skills/{DEFAULT_TYPE_ID}")
        type_id = None

    prompt_files, prompts_exist = layout.files(type_id, "prompts") if type_id else ({}, False)
    skill_files_map, skills_exist = layout.files(type_id, "skills") if type_id else ({}, False)

    if type_id and not prompts_exist:
        add("FALLBACK", f"no prompts for type '{type_id}', bundled or override: every prompt comes from "
                        f"the root (board) set")
    if type_id and not skills_exist:
        add("FALLBACK", f"no skills for type '{type_id}', bundled or override: the assistant gets the "
                        f"{DEFAULT_TYPE_ID} persona and the {DEFAULT_TYPE_ID} skills")

    def root_prompt(name):
        path = os.path.join(layout.prompts_root, name)
        return path if os.path.isfile(path) else None

    def prompt(name):
        """Text and label of the prompt file extraction would actually load."""
        if name in prompt_files:
            path, label = prompt_files[name]
            return read(path), label
        path = root_prompt(name)
        return (read(path) if path else ""), f"root {name}"

    if prompts_exist:
        for name in DOMAIN_PROMPTS:
            if name not in prompt_files:
                add("FALLBACK", f"prompts/{type_id}/{name} is missing: the root (board) {name} is used")

    # --- item types: kg-extraction.txt vs model.itemTypes ---------------------
    kg_text, where = prompt("kg-extraction.txt")
    union = TYPE_UNION_RE.search(kg_text)
    if not union:
        add("NOTE", f'{where}: no `"type": "a" | "b" ...` line found, item types not compared')
    else:
        emitted = {PROMPT_TYPE_ALIASES.get(t, t) for t in re.findall(r'"([^"]+)"', union.group(1))}
        for t in sorted(emitted - set(item_types)):
            add("MISMATCH", f"{where} emits item type '{t}', which model.itemTypes does not declare")
        for t in sorted(set(item_types) - emitted - PLATFORM_ITEM_TYPES):
            add("MISMATCH", f"item type '{t}' is declared but {where} never emits it")

    # --- node properties: MetadataSchema and status prompt vs model.nodeProperties
    status_text, status_where = prompt("status-extraction.txt")
    meta = METADATA_SCHEMA_RE.search(kg_text)
    meta_keys = set(METADATA_KEY_RE.findall(meta.group(1))) if meta else set()
    if not meta:
        add("NOTE", f"{where}: no `MetadataSchema = {{ ... }}` line found, properties not compared")
    for key in sorted(meta_keys - set(props) - EXTRACTION_ONLY_KEYS):
        add("MISMATCH", f"{where} emits metadata key '{key}', which model.nodeProperties does not declare")

    for pid, prop in sorted(props.items()):
        role = prop.get("role")
        in_kg = pid in meta_keys
        # An all-lowercase id ('impact', 'goal') is also an ordinary word, so it must be quoted to count.
        distinctive = pid != pid.lower() or "_" in pid
        in_status = quoted(status_text, pid) or (
            distinctive and re.search(rf"\b{re.escape(pid)}\b", status_text) is not None)
        if role == "summary" or pid == "itemEnteredKB":
            continue  # written by summary extraction / the platform, not by these two prompts
        if not in_kg and not in_status:
            add("MISMATCH", f"node property '{pid}' is declared but neither {where} nor {status_where} mentions it")
            continue
        text, text_where = (kg_text, where) if in_kg else (status_text, status_where)
        for value in prop.get("values", []):
            if not quoted(text, value["id"]):
                add("MISMATCH", f"value '{value['id']}' of node property '{pid}' is not named in {text_where}")

    # --- status-extraction-schema.json includeMetadata ------------------------
    schema_name = "status-extraction-schema.json"
    if schema_name in prompt_files:
        schema_path, schema_label = prompt_files[schema_name]
    else:
        schema_path, schema_label = root_prompt(schema_name), f"root {schema_name}"
    if schema_path:
        for rule in json.loads(read(schema_path)).get("entities", []):
            include = rule.get("includeMetadata")
            for key in (include if isinstance(include, list) else []):
                if key not in props and key not in note_keys:
                    add("NOTE", f"{schema_label} feeds metadata key '{key}' to status "
                                f"extraction, but it is not a declared node property")

    # --- prompt template variables -------------------------------------------
    for name, (path, label) in sorted(prompt_files.items()):
        if not name.endswith(".txt"):
            continue
        companion_name = name[:-4].replace("-with-context", "") + "-schema.json"
        known = set(PROMPT_VARS_ALWAYS)
        companion_path = prompt_files[companion_name][0] if companion_name in prompt_files else root_prompt(companion_name)
        if companion_path:
            companion = json.loads(read(companion_path))
            known |= {v["name"] for v in companion.get("hardCodedVariables", [])}
            known |= {e["name"] for e in companion.get("entities", [])}
        for var in sorted(set(JINJA_VAR_RE.findall(read(path))) - known):
            add("NOTE", f"{label} uses {{{{ {var} }}}}, which {companion_name} does not document")

    # --- skills and system prompt --------------------------------------------
    if skills_exist:
        effective_skills, skills_label = skill_files_map, f"skills/{type_id}"
    else:
        effective_skills, _ = layout.files(DEFAULT_TYPE_ID, "skills")
        skills_label = f"skills/{DEFAULT_TYPE_ID} (fallback)"
    skill_files = {n[:-3] for n in effective_skills if n.endswith(".md")}

    if skills_exist:
        if "system-prompt.txt" not in skill_files_map:
            add("FALLBACK", f"skills/{type_id}/system-prompt.txt is missing: the {DEFAULT_TYPE_ID} persona is used")
        else:
            sp_path, sp_label = skill_files_map["system-prompt.txt"]
            for token in sorted(set(DOLLAR_TOKEN_RE.findall(read(sp_path))) - SYSTEM_PROMPT_TOKENS):
                add("MISMATCH", f"{sp_label} uses {token}, which is not substituted "
                                f"(only ${{clientName}} is)")

    task_ids = set()
    for task in doc.get("aiTasks", []):
        tid = task.get("id")
        task_ids.add(tid)
        audience = task.get("availableTo", ["agent", "user"])  # absent means both
        if "agent" in audience and tid not in skill_files:
            add("MISMATCH", f"aiTask '{tid}' is available to the agent but {skills_label}/{tid}.md does not exist: "
                            f"it is logged and left out of the skill catalog")
        if "agent" not in audience and tid in skill_files:
            add("NOTE", f"{skills_label}/{tid}.md exists but aiTask '{tid}' is not available to the agent: "
                        f"the file is removed from the catalog")
    for name in sorted(skill_files - task_ids):
        body = read(effective_skills[name + ".md"][0])
        if not re.match(r"^---\s*\n.*?^description:", body, re.S | re.M):
            add("NOTE", f"{skills_label}/{name}.md matches no aiTask and has no frontmatter description: "
                        f"the agent sees it undescribed")

    # Files of this type only, as the type's workspaces get them.
    own_texts = [(path, label) for files in (prompt_files, skill_files_map)
                 for name, (path, label) in sorted(files.items()) if name.endswith((".txt", ".md"))]

    # --- company name must not be written into prompts or skills --------------
    company = (doc.get("companyName") or "").strip()
    if company and company.lower() not in PLACEHOLDER_COMPANY_NAMES:
        for path, label in own_texts:
            if company in read(path):
                add("MISMATCH", f"{label} contains the company name '{company}': use "
                                f"{'{{ company_name }}' if label.startswith('prompts') else '${clientName}'} instead")

    # --- kind and organization wording ----------------------------------------
    kb_kind = doc.get("kbKind")
    if "kbKind" in doc and not (isinstance(kb_kind, str) and kb_kind in KB_KINDS):
        add("NOTE", f"kbKind is {kb_kind!r}: readers treat it as organizational")
    if kb_kind == "personal":
        def wording_note(label, texts):
            matches = [match.group(0) for text in texts for match in ORG_WORDING.finditer(text)]
            if matches:
                examples = ", ".join(list(dict.fromkeys(matches))[:3])
                add("NOTE", f"{label}: {len(matches)} organization wording match(es) in a personal customization ({examples})")

        for path, label in own_texts:
            wording_note(label, [read(path)])

        def string_values(value):
            if isinstance(value, str):
                yield value
            elif isinstance(value, dict):
                for child in value.values():
                    yield from string_values(child)
            elif isinstance(value, list):
                for child in value:
                    yield from string_values(child)

        wording_note(customization_name, string_values(doc))
    return findings


ORDER = {"MISMATCH": 0, "FALLBACK": 1, "NOTE": 2}


def run_one(path, layout, label):
    """Print the findings for one Customization File. Returns the counts, or None if unreadable."""
    try:
        doc = json.loads(read(path))
    except (OSError, ValueError) as exc:
        print(f"cannot run: {path}: {exc}", file=sys.stderr)
        return None
    if not isinstance(doc, dict):
        print(f"cannot run: {path}: not a JSON object", file=sys.stderr)
        return None
    findings = check(doc, layout, os.path.basename(path))
    for level, text in sorted(findings, key=lambda f: ORDER[f[0]]):
        print(f"{level:9}{text}")
    counts = {lvl: sum(1 for f in findings if f[0] == lvl) for lvl in ORDER}
    overlay = f"overrides from {layout.customizations}" if layout.customizations else "bundled files only"
    print(f"{label} ({overlay}): " + ", ".join(f"{n} {lvl}" for lvl, n in counts.items()))
    return counts


def targets(arg, customizations_opt):
    """[(customization file, customizations folder or None, label)] for one argument."""
    if os.path.isdir(arg):
        if os.path.lexists(os.path.join(arg, TEMPLATE_NAME)):
            return [(os.path.join(arg, TEMPLATE_NAME), os.path.dirname(os.path.abspath(arg)), arg)]
        found = []
        for entry in sorted(os.listdir(arg)):
            type_dir = os.path.join(arg, entry)
            template = os.path.join(type_dir, TEMPLATE_NAME)
            if os.path.isdir(type_dir) and not entry.startswith(".") and os.path.isfile(template):
                found.append((template, os.path.abspath(arg), type_dir))
        return found
    if os.path.basename(arg) == TEMPLATE_NAME:
        type_dir = os.path.dirname(os.path.abspath(arg))
        return [(arg, os.path.dirname(type_dir), arg)]
    return [(arg, customizations_opt, arg)]


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n\n")[0],
                                 formatter_class=argparse.RawDescriptionHelpFormatter,
                                 epilog=__doc__.split("\n\n", 1)[1])
    ap.add_argument("paths", nargs="+", metavar="PATH",
                    help="a customizations folder, a type folder, or a Customization File")
    ap.add_argument("--repo", default=os.path.normpath(os.path.join(HERE, "..", "..")),
                    help="repository root holding customizations and twill-ml (default: this checkout)")
    ap.add_argument("--customizations", metavar="DIR",
                    help="customizations folder whose overrides apply to loose JSON files")
    ap.add_argument("--strict", action="store_true", help="exit 1 on any MISMATCH or FALLBACK")
    args = ap.parse_args()

    for label, path in (("twill-ml prompts", os.path.join(args.repo, "twill-ml", "prompts")),
                        ("bundled customizations", os.path.join(args.repo, "customizations"))):
        if not os.path.isdir(path):
            print(f"cannot run: {label} folder not found at {path}", file=sys.stderr)
            return 2
    if args.customizations and not os.path.isdir(args.customizations):
        print(f"cannot run: customizations folder not found at {args.customizations}", file=sys.stderr)
        return 2

    status, strict_hit, first = 0, False, True
    for arg in args.paths:
        if not os.path.exists(arg):
            print(f"cannot run: {arg}: no such file or folder", file=sys.stderr)
            status = 2
            continue
        found = targets(arg, args.customizations)
        if not found:
            print(f"cannot run: {arg}: no customization.json found", file=sys.stderr)
            status = 2
        for path, customizations, label in found:
            if not first:
                print()
            first = False
            counts = run_one(path, Layout(args.repo, customizations), label)
            if counts is None:
                status = 2
            elif counts["MISMATCH"] or counts["FALLBACK"]:
                strict_hit = True
    if status:
        return status
    return 1 if args.strict and strict_hit else 0


if __name__ == "__main__":
    sys.exit(main())
