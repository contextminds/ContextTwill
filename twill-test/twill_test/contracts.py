"""Operation inventory and local-only JSON-schema response validation."""

from itertools import islice
import json
from pathlib import Path

from jsonschema import Draft202012Validator
import yaml


EMAIL_EXCLUSIONS = {"activateAccount", "resetPassword", "changePassword",
                    "validateInvitationCode", "loginWithInvitationCode"}
PHP_REQUIRED = {"ingestDocument", "listMappingTasks", "getMappingResult",
                "inferDocumentDate", "streamClaudeWithTools", "deleteMappingTasks", "mcpJsonRpc"}


def pointer(parts):
    """Render a JSON pointer without including response values."""
    escaped = [str(part).replace("~", "~0").replace("/", "~1") for part in parts]
    return "/" + "/".join(escaped) if escaped else ""


class ContractMismatch(AssertionError):
    """Expose bounded schema diagnostics without jsonschema's instance dumps."""

    def __init__(self, operation, errors, validator):
        self.diagnostics = []

        def describe(error):
            if len(self.diagnostics) >= 20:
                return
            detail = {"instancePath": pointer(error.absolute_path),
                      "schemaPath": pointer(error.absolute_schema_path), "validator": error.validator}
            if error.validator == "required" and isinstance(error.instance, dict):
                detail["missingProperties"] = [key for key in error.validator_value if key not in error.instance]
            if error.validator == "oneOf":
                # Evolve preserves the root resolver for local component references.
                detail["matchingAlternatives"] = [index for index, branch in enumerate(error.validator_value)
                    if validator.evolve(schema=branch).is_valid(error.instance)]
            if detail not in self.diagnostics:
                self.diagnostics.append(detail)
            for child in error.context:
                describe(child)

        for error in errors:
            describe(error)
        super().__init__(operation + ": JSON schema mismatch: " + json.dumps(self.diagnostics))


class Contracts:
    def __init__(self, root):
        self.documents, self.operations = {}, {}
        for name in ("openapi", "php-endpoints"):
            document = yaml.safe_load((Path(root) / f"{name}.yaml").read_text(encoding="utf-8"))
            self.documents[name] = document
            for path, item in document["paths"].items():
                for method in ("get", "post", "put", "delete", "head", "patch", "options"):
                    operation = item.get(method)
                    if operation:
                        id = operation["operationId"]
                        if id in self.operations:
                            raise ValueError("Duplicate operation ID: " + id)
                        self.operations[id] = (name, method.upper(), path, operation)

    def resolve(self, name, value):
        while "$ref" in value:
            ref = value["$ref"]
            if not ref.startswith("#/"):
                raise ValueError("External contract references are unsupported")
            result = self.documents[name]
            for part in ref[2:].split("/"):
                result = result[part.replace("~1", "/").replace("~0", "~")]
            value = {**result, **{k: v for k, v in value.items() if k != "$ref"}}
        return value

    def validate(self, id, response):
        name, method, path, op = self.operations[id]
        definition = op.get("responses", {}).get(str(response.status_code))
        if not definition:
            return
        content = self.resolve(name, definition).get("content", {})
        mime = response.headers.get("Content-Type", "").split(";")[0].strip()
        if mime == "application/json" and mime in content:
            schema = content[mime].get("schema", {})
            schema = {**schema, "components": self.documents[name].get("components", {})}
            validator = Draft202012Validator(schema)
            errors = list(islice(validator.iter_errors(response.json()), 20))
            if errors:
                raise ContractMismatch(id, errors, validator)

    def inventory(self, scenarios, selected, observations):
        owners = {}
        for scenario in scenarios:
            for operation in scenario.operations:
                owners.setdefault(operation, []).append(scenario.id)
        rows = []
        for id, (name, method, path, op) in self.operations.items():
            if name == "php-endpoints" and id not in PHP_REQUIRED:
                continue
            reason = "Email-code dependency" if id in EMAIL_EXCLUSIONS else ""
            scenario_ids = owners.get(id, [])
            rows.append({"operation": id, "contract": name, "method": method,
                         "path": path, "classification": "excluded" if reason else
                         "indirect" if id == "createGraphFromFile" else "direct",
                         "reason": reason, "scenarios": scenario_ids,
                         "required": not reason and (not selected or any(s in selected for s in scenario_ids)),
                         "observed": id in observations,
                         "unassigned": not reason and not scenario_ids})
        return rows
