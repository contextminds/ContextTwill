#!/usr/bin/env python3
"""Validate Twill workspace templates (customization.json) and their override folders.

Usage, from the repository root:

  python3 twill-apache/lifecycle/validate-customization.py data/customizations
  python3 twill-apache/lifecycle/validate-customization.py data/customizations/my-type
  python3 twill-apache/lifecycle/validate-customization.py twill-apache/lifecycle/*.customization.json

Each argument is one of:
  * a customizations root (the folder mounted at /opt/twill/customizations, by default
    data/customizations): every type folder in it is checked;
  * one type folder, <root>/<typeId>/, holding customization.json and optional prompts/
    and skills/ folders;
  * a single JSON file: a bundled template twill-apache/lifecycle/<typeId>.customization.json,
    a <typeId>/customization.json, or any other Customization File.

Checks:
  * JSON Schema (customization.schema.json beside this script), when the Python package
    jsonschema is installed; otherwise the check is skipped and reported;
  * the cross-reference and cardinality rules that JSON Schema cannot express (see the
    schema's top-level description);
  * the template rules of GET /scripts/customizations.php: the folder name matches
    ^[A-Za-z0-9_-]+$ and equals model.typeId, the folder and customization.json are not
    symbolic links, and the document passes WorkspaceCustomization::isValidDocument;
  * which files in prompts/ and skills/ the container start-up (apply-customizations.sh)
    links and which it ignores.

A finding that keeps a template from being served or a document from being read is an
ERROR. A file that start-up ignores, or anything else worth a look, is a WARNING. The exit
code is 1 when any ERROR was found, otherwise 0. Nothing is changed on disk.
"""
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
SCHEMA_PATH = os.path.join(HERE, "customization.schema.json")
TYPE_ID_RE = re.compile(r"\A[A-Za-z0-9_-]+\Z")  # customizations.php isCustomizationType()
TEMPLATE_NAME = "customization.json"
BUNDLED_SUFFIX = ".customization.json"
SUPPORTED_SCHEMA_MAJOR = 1  # WorkspaceCustomization::SUPPORTED_SCHEMA_MAJOR
# Prompt files twill-ml reads; taken from twill-ml/prompts when this checkout has it.
KNOWN_PROMPT_STEMS_FALLBACK = {
    "compress", "doc-summary-extraction", "kg-extraction", "kg-mapping",
    "kg-relations-extraction", "kg-relations-extraction-with-context",
    "merge-and-compress", "status-extraction", "summary-extraction",
}

DATATYPES = {"enum", "array", "timestamp", "number", "boolean", "string"}
KINDS = {"transactional", "structuralKnowledge"}
ROLES = {"lifecycle", "importance", "summary", "dateTime"}
UNIQUE_ROLES = {"lifecycle", "summary"}  # importance and dateTime may repeat
VIEW_TYPES = {"kanbanColumns", "table"}
# Backend-maintained Node timestamps, valid in views[].orderBy, cardLayout.datePropertyId
# and presentation.itemDetail propertyOrder without declaration/assignment.
INHERENT_PROPERTY_IDS = {"createdAt", "lastModified"}
# Reserved presentation.itemDetail key: the catch-all entry, never an itemTypeId.
ITEM_DETAIL_DEFAULT_KEY = "default"
# Retired item-type ids: the authored-document type has the single canonical id
# 'authoredText'; the legacy tokens must never be declared.
RESERVED_RETIRED_ITEM_TYPE_IDS = {"article", "document"}


def validate_document(doc):
    errors = []
    model = doc.get("model", {})
    item_types = {nt["id"]: nt for nt in model.get("itemTypes", [])}
    props = {p["id"]: p for p in model.get("nodeProperties", [])}

    for tid in item_types:
        if tid in RESERVED_RETIRED_ITEM_TYPE_IDS:
            errors.append(f"itemType id '{tid}' is reserved-retired: the authored-document "
                          f"type must use the canonical id 'authoredText' ")

    # Language settings: JSON Schema checks shape; this validator checks membership.
    for section in ("interfaceLanguage", "kbLanguage"):
        settings = doc.get(section, {})
        available = settings.get("available", [])
        default = settings.get("default")
        if default and default not in available:
            errors.append(f"{section}.default '{default}' is not listed in {section}.available")

    def assigned(prop_id, item_id):
        return prop_id in item_types.get(item_id, {}).get("properties", [])

    # item type property assignments resolve; descriptions present
    for nid, nt in item_types.items():
        if nid == ITEM_DETAIL_DEFAULT_KEY:
            errors.append("itemType id 'default' is reserved (presentation.itemDetail catch-all entry)")
        for p in nt.get("properties", []):
            if p not in props:
                errors.append(f"itemType '{nid}' references unknown property '{p}'")
        if nt.get("kind") not in KINDS:
            errors.append(f"itemType '{nid}' has invalid kind '{nt.get('kind')}'")
        if not (nt.get("description") or "").strip():
            errors.append(f"itemType '{nid}' missing description")

    # role validity/uniqueness; lifecycle values; description present
    role_counts = {}
    for pid, p in props.items():
        if pid in INHERENT_PROPERTY_IDS:
            errors.append(f"property '{pid}' uses a reserved inherent Node property id")
        role = p.get("role")
        if role:
            if role not in ROLES:
                errors.append(f"property '{pid}' has unknown role '{role}'")
            role_counts[role] = role_counts.get(role, 0) + 1
        if p.get("datatype") not in DATATYPES:
            errors.append(f"property '{pid}' has invalid datatype '{p.get('datatype')}'")
        if p.get("datatype") in {"enum", "array"} and not p.get("values"):
            errors.append(f"property '{pid}' is {p.get('datatype')} but has no values")
        if not (p.get("description") or "").strip():
            errors.append(f"property '{pid}' missing description")
        if role == "lifecycle":
            for v in p.get("values", []):
                if v.get("phase") not in {"open", "closed"}:
                    errors.append(f"lifecycle property '{pid}' value '{v.get('id')}' missing phase open|closed")
    for role, n in role_counts.items():
        if role in UNIQUE_ROLES and n > 1:
            errors.append(f"role '{role}' assigned to {n} properties (must be at most 1)")

    # appliesToKinds: property only assigned to allowed kinds
    for pid, p in props.items():
        allowed = p.get("appliesToKinds")
        if allowed:
            for nid, nt in item_types.items():
                if pid in nt.get("properties", []) and nt.get("kind") not in allowed:
                    errors.append(f"property '{pid}' (appliesToKinds {allowed}) assigned to '{nid}' of kind '{nt.get('kind')}'")

    # node notes: uri + visible required; visible implies a label; description present
    for tp in model.get("nodeNotes", []):
        uri = tp.get("uri")
        if not uri:
            errors.append("nodeNote missing uri")
        if not isinstance(tp.get("visible"), bool):
            errors.append(f"nodeNote '{uri}' visible must be a boolean")
        if tp.get("visible") and not tp.get("label"):
            errors.append(f"nodeNote '{uri}' is visible but has no label")
        if not (tp.get("description") or "").strip():
            errors.append(f"nodeNote '{uri}' missing description")

    # views
    for view in doc.get("views", []):
        vid = view.get("id", "?")
        if view.get("type") not in VIEW_TYPES:
            errors.append(f"view '{vid}' has invalid type '{view.get('type')}'")
        shown = view.get("itemTypes", [])
        if not shown:
            errors.append(f"view '{vid}' has empty itemTypes")
        for nid in shown:
            if nid not in item_types:
                errors.append(f"view '{vid}' shows unknown itemType '{nid}'")

        def require_assigned(prop_id, where):
            if prop_id not in props:
                errors.append(f"view '{vid}' {where} references unknown property '{prop_id}'")
                return
            missing = [n for n in shown if n in item_types and not assigned(prop_id, n)]
            if missing:
                errors.append(f"view '{vid}' {where} property '{prop_id}' not assigned to shown item types {missing}")

        ob = view.get("orderBy", {})
        if ob.get("propertyId") not in INHERENT_PROPERTY_IDS:
            require_assigned(ob.get("propertyId"), "orderBy")

        for f in view.get("filters", []):
            if f.get("propertyId") not in props:
                errors.append(f"view '{vid}' filter references unknown property '{f.get('propertyId')}'")

        if view.get("type") == "kanbanColumns":
            cg = view.get("columnGrouping")
            if cg:
                opts = cg.get("options", [])
                opt_ids = [o.get("id") for o in opts]
                if cg.get("default") not in opt_ids:
                    errors.append(f"view '{vid}' grouping default '{cg.get('default')}' is not one of options {opt_ids}")
                if cg.get("userControl") and len(opts) < 2:
                    errors.append(f"view '{vid}' grouping has userControl but fewer than 2 options")
                for o in opts:
                    if o.get("mode") == "byNodeProperty" and o.get("propertyId") not in props:
                        errors.append(f"view '{vid}' grouping option '{o.get('id')}' references unknown property '{o.get('propertyId')}'")
                    if o.get("mode") == "byRelatedItemType" and o.get("relatedItemTypeId") not in item_types:
                        errors.append(f"view '{vid}' grouping option '{o.get('id')}' references unknown related itemType '{o.get('relatedItemTypeId')}'")
            cl = view.get("cardLayout", {})
            require_assigned(cl.get("chipPropertyId"), "cardLayout.chip")
            if cl.get("datePropertyId") not in INHERENT_PROPERTY_IDS:
                require_assigned(cl.get("datePropertyId"), "cardLayout.date")
        elif view.get("type") == "table":
            for c in view.get("columns", []):
                require_assigned(c, "table column")

    # presentation.itemDetail ('default' is the reserved catch-all entry, not an item type)
    detail = doc.get("presentation", {}).get("itemDetail", {})
    for nid, d in detail.items():
        if nid != ITEM_DETAIL_DEFAULT_KEY and nid not in item_types:
            errors.append(f"presentation.itemDetail key '{nid}' is not an item type")
            continue
        for p in d.get("propertyOrder", []):
            if p not in props and p not in INHERENT_PROPERTY_IDS:
                errors.append(f"itemDetail '{nid}' propertyOrder references unknown property '{p}'")
        psp = d.get("primaryStatusPropertyId")
        if psp:
            if nid == ITEM_DETAIL_DEFAULT_KEY:
                if psp not in props:
                    errors.append(f"itemDetail 'default' primaryStatusProperty '{psp}' references unknown property")
            elif not assigned(psp, nid):
                errors.append(f"itemDetail '{nid}' primaryStatusProperty '{psp}' not assigned to that item type")
        # defaultRelatedItemTypes names NEIGHBOUR item types, not properties: membership in
        # item_types only, never assignment-checked (unlike propertyOrder/primaryStatusPropertyId).
        for rt in d.get("defaultRelatedItemTypes", []):
            if rt not in item_types:
                errors.append(f"itemDetail '{nid}' defaultRelatedItemTypes references unknown related itemType '{rt}'")

    return errors



def known_prompt_files():
    root = os.path.normpath(os.path.join(HERE, "..", "..", "twill-ml", "prompts"))
    if os.path.isdir(root):
        names = {n for n in os.listdir(root)
                 if os.path.isfile(os.path.join(root, n)) and n.endswith((".txt", ".json"))}
        if names:
            return names
    names = set()
    for stem in KNOWN_PROMPT_STEMS_FALLBACK:
        names.update({stem + ".txt", stem + "-schema.json"})
    return names


def load_schema_validator(notes):
    try:
        import jsonschema
    except ImportError:
        notes.append("Python package jsonschema is not installed: JSON Schema check skipped "
                     "(pip install jsonschema)")
        return None
    try:
        with open(SCHEMA_PATH) as fh:
            schema = json.load(fh)
    except (OSError, ValueError) as exc:
        notes.append(f"cannot read {SCHEMA_PATH}: {exc}; JSON Schema check skipped")
        return None
    cls = jsonschema.validators.validator_for(schema)
    return cls(schema)


def is_valid_document(doc):
    """Mirror of WorkspaceCustomization::isValidDocument: a document failing it is replaced by
    the bundled default when read for a workspace, and refused by customizations.php."""
    if not isinstance(doc, dict):
        return "the document is not a JSON object"
    model = doc.get("model")
    if not isinstance(model, dict):
        return "model is missing"
    for key in ("itemTypes", "nodeProperties"):
        value = model.get(key)
        if not isinstance(value, list) or not value:
            return f"model.{key} is missing or empty"
    if "schemaVersion" in doc:
        version = doc["schemaVersion"]
        m = re.match(r"^(\d+)\.", version) if isinstance(version, str) else None
        if not m:
            return f"schemaVersion {version!r} has no MAJOR number"
        if int(m.group(1)) != SUPPORTED_SCHEMA_MAJOR:
            return f"schemaVersion MAJOR {m.group(1)} is not the supported {SUPPORTED_SCHEMA_MAJOR}"
    return None


def check_document(path, schema_validator, errors):
    """Content checks shared by every kind of input. Returns the parsed document or None."""
    try:
        with open(path) as fh:
            doc = json.load(fh)
    except (OSError, ValueError) as exc:
        errors.append(f"cannot read JSON: {exc}")
        return None
    problem = is_valid_document(doc)
    if problem:
        errors.append(f"not a usable Customization File ({problem}): readers fall back to the "
                      f"bundled default and customizations.php refuses the template")
        return doc
    if schema_validator is not None:
        for e in sorted(schema_validator.iter_errors(doc), key=lambda e: list(e.absolute_path)):
            where = "/".join(str(p) for p in e.absolute_path) or "(root)"
            errors.append(f"schema: {where}: {e.message}")
    try:
        errors.extend(validate_document(doc))
    except Exception as exc:  # unexpected shapes the schema check did not stop
        errors.append(f"cross-reference check failed: {exc!r}")
    return doc


def type_id_of(doc):
    model = doc.get("model") if isinstance(doc, dict) else None
    return model.get("typeId") if isinstance(model, dict) else None


def check_assets(type_dir, warnings):
    """Report what apply-customizations.sh will link from prompts/ and skills/."""
    known_prompts = known_prompt_files()
    for asset_dir in ("prompts", "skills"):
        folder = os.path.join(type_dir, asset_dir)
        if not os.path.lexists(folder):
            continue
        if os.path.islink(folder) or not os.path.isdir(folder):
            warnings.append(f"{asset_dir}/ is a link or not a folder: start-up ignores it")
            continue
        for name in sorted(os.listdir(folder)):
            path = os.path.join(folder, name)
            if os.path.islink(path) or not os.path.isfile(path):
                warnings.append(f"{asset_dir}/{name} is a link or a folder: start-up ignores it")
                continue
            if asset_dir == "prompts":
                if not name.endswith((".txt", ".json")):
                    warnings.append(f"prompts/{name}: only .txt and .json files are linked")
                elif name not in known_prompts:
                    warnings.append(f"prompts/{name}: twill-ml reads no prompt file of this name")
            else:
                if not (name.endswith(".md") or name == "system-prompt.txt"):
                    warnings.append(f"skills/{name}: only *.md and system-prompt.txt are linked")


def check_type_dir(type_dir, schema_validator, from_root):
    errors, warnings = [], []
    name = os.path.basename(os.path.normpath(type_dir))
    if not TYPE_ID_RE.match(name):
        (warnings if from_root else errors).append(
            f"folder name {name!r} does not match ^[A-Za-z0-9_-]+$: neither customizations.php "
            f"nor start-up uses this folder")
        return errors, warnings
    if os.path.islink(os.path.normpath(type_dir)):
        (warnings if from_root else errors).append("the type folder is a symbolic link: customizations.php does not serve it "
                      "and start-up does not link its prompts or skills")
        return errors, warnings
    template = os.path.join(type_dir, TEMPLATE_NAME)
    if not os.path.lexists(template):
        has_assets = any(os.path.isdir(os.path.join(type_dir, d)) for d in ("prompts", "skills"))
        warnings.append("no customization.json: no workspace template is offered for this type"
                        + ("; its prompt and skill overrides still apply to workspaces whose "
                           f"model.typeId is {name!r}" if has_assets else ""))
    elif os.path.islink(template) or not os.path.isfile(template):
        errors.append("customization.json is a link or not a regular file: customizations.php "
                      "does not serve it")
    else:
        doc = check_document(template, schema_validator, errors)
        if doc is not None and is_valid_document(doc) is None:
            tid = type_id_of(doc)
            if tid != name:
                errors.append(f"model.typeId {tid!r} differs from the folder name {name!r}: "
                              f"customizations.php answers 500 for this template")
    check_assets(type_dir, warnings)
    return errors, warnings


def check_file(path, schema_validator):
    errors, warnings = [], []
    doc = check_document(path, schema_validator, errors)
    base = os.path.basename(path)
    if doc is not None and is_valid_document(doc) is None:
        tid = type_id_of(doc)
        if not (isinstance(tid, str) and TYPE_ID_RE.match(tid)):
            warnings.append(f"model.typeId {tid!r} is missing or malformed: the workspace gets the "
                            f"board prompts and skills")
        in_lifecycle = os.path.basename(os.path.dirname(os.path.abspath(path))) == "lifecycle"
        if in_lifecycle and base.endswith(BUNDLED_SUFFIX) and base != BUNDLED_SUFFIX:
            stem = base[: -len(BUNDLED_SUFFIX)]
            if stem != tid:
                errors.append(f"model.typeId {tid!r} differs from the file name {stem!r}: "
                              f"start-up seeds it as template {stem!r}, which customizations.php "
                              f"answers 500 for")
    return errors, warnings


def report(label, errors, warnings):
    if errors:
        print(f"{label}: {len(errors)} ERROR(S), {len(warnings)} WARNING(S)")
    elif warnings:
        print(f"{label}: OK, {len(warnings)} WARNING(S)")
    else:
        print(f"{label}: OK")
    for e in errors:
        print(f"   ERROR   {e}")
    for w in warnings:
        print(f"   WARNING {w}")
    return bool(errors)


def main(paths):
    if not paths:
        print("\n\n".join(__doc__.strip().split("\n\n")[1:3]), file=sys.stderr)
        return 2
    notes = []
    schema_validator = load_schema_validator(notes)
    for note in notes:
        print(f"NOTE {note}")
    failed = False
    for path in paths:
        if os.path.isfile(path):
            if os.path.basename(path) == TEMPLATE_NAME:
                failed |= report(path, *check_type_dir(os.path.dirname(os.path.abspath(path)),
                                                       schema_validator, False))
            else:
                failed |= report(path, *check_file(path, schema_validator))
        elif os.path.isdir(path):
            if os.path.lexists(os.path.join(path, TEMPLATE_NAME)) or any(
                    os.path.isdir(os.path.join(path, d)) for d in ("prompts", "skills")):
                failed |= report(path, *check_type_dir(path, schema_validator, False))
            else:
                entries = sorted(e for e in os.listdir(path)
                                 if os.path.isdir(os.path.join(path, e)) and not e.startswith("."))
                if not entries:
                    failed |= report(path, ["no type folders found"], [])
                for entry in entries:
                    failed |= report(os.path.join(path, entry),
                                     *check_type_dir(os.path.join(path, entry), schema_validator, True))
        else:
            failed |= report(path, ["no such file or folder"], [])
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
