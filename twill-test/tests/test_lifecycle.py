"""Controlled fake application responses; never connect to a database or provider."""

from collections import deque
import json
from pathlib import Path
import re
from types import SimpleNamespace

import pytest
import requests

from twill_test import __main__ as entry
from twill_test.client import Api
from twill_test.context import Context
from twill_test.engine import Outcome, Redactor, Report
from twill_test.processing import await_task, drain
from twill_test.scenarios import workspace


def response(value=None, status=200, headers=None):
    result = requests.Response()
    result.status_code = status
    result._content = json.dumps(value).encode()
    result._content_consumed = True
    result.headers.update(headers or {"Content-Type": "application/json"})
    return result


class FakeApi:
    def __init__(self, context):
        self.context = context
        self.calls = []
        self.answers = deque()
        self.session = SimpleNamespace(close=lambda: None)

    def call(self, operation, **kwargs):
        if operation == "uploadGraphFile":
            # Emulate the backend's source-name route instead of accepting any path.
            assert re.fullmatch(r"[A-Za-z0-9]+\.(?!(?:optimized|compressed)$)[A-Za-z0-9]+",
                                kwargs["path"]["fileName"], flags=re.IGNORECASE)
        self.calls.append((operation, kwargs))
        if self.answers:
            expected, reply = self.answers.popleft()
            assert operation == expected
            if isinstance(reply, Exception):
                raise reply
            return reply
        return response({})

    def secret_delete_user(self, email):
        self.calls.append(("delete-user", email))


@pytest.fixture
def context(tmp_path):
    report = Report(tmp_path, "run", [], [], Redactor())
    context = Context(url="http://gateway", backend="http://backend/api", secret="example-test-secret",
        root=tmp_path, report=report, contracts=SimpleNamespace(), api_factory=FakeApi,
        sleep=lambda seconds: None)
    context.workspace = context.own("workspace", "own-workspace")
    context.users = {"owner": {"email": "own@example.invalid", "password": "unused"},
                     "outsider": {"email": "other-own@example.invalid", "password": "unused"}}
    return context


def test_pending_active_and_terminal_queue_states_are_drained_before_cleanup(context):
    c = context
    id = "a" * 36
    c.tasks[id] = {"kind": "php", "terminal": False}
    for state, finished in (("pending", None), ("in_progress", None), ("completed", "2030-01-01T00:00:00Z")):
        c.api.answers.extend([
            ("listMappingTasks", response({"tasks": [{"taskId": id, "state": state, "finishedAt": finished, "graphId": "own-graph"}]})),
            ("getMappingResult", response({"state": "finished" if finished else "inProgress", "logs": ["phase"], "partialResults": [{"fact": "Cedar"}]}))])
    c.api.answers.extend([
        ("deleteMappingTasks", response({}, 409)),
        ("listMappingTasks", response({"tasks": [{"taskId": id, "state": "completed", "finishedAt": "finished", "graphId": "own-graph"}]})),
        ("getMappingResult", response({"state": "finished"})),
        ("deleteMappingTasks", response({"results": [{"taskId": id, "status": "deleted"}]})),
        ("deleteMappingTasks", response({"results": [{"taskId": id, "status": "alreadyAbsent"}]})),
        ("deleteGraph", response(True)), ("deleteWorkspace", response(True))])
    c.finalize()
    names = [operation for operation, _ in c.api.calls]
    assert names == [
        # Drain pending, active and terminal states before the first DELETE.
        "listMappingTasks", "getMappingResult",
        "listMappingTasks", "getMappingResult",
        "listMappingTasks", "getMappingResult",
        # A 409 requires another observation before retrying task deletion.
        "deleteMappingTasks", "listMappingTasks", "getMappingResult",
        # Delete the task and verify idempotency before dependent cleanup.
        "deleteMappingTasks", "deleteMappingTasks",
        "deleteGraph", "deleteWorkspace", "delete-user", "delete-user",
    ]
    assert not c.api.answers
    assert c.report.outcomes["cleanup"].status == "PASS"
    events = (c.report.directory / "events.jsonl").read_text()
    assert "partialResults" in events and "phase" in events


def test_error_is_retained_while_active_php_task_finishes(context):
    c, id = context, "b" * 36
    c.tasks[id] = {"kind": "php", "terminal": False}
    c.api.answers.extend([
        ("listMappingTasks", response({"tasks": [{"taskId": id, "state": "in_progress", "finishedAt": None}]})),
        ("getMappingResult", response({"error": "extraction failed", "logs": ["error detail"], "partialResults": ["partial fact"]}, 500))])
    with pytest.raises(AssertionError, match="HTTP 500"):
        await_task(c, id)
    assert not c.tasks[id]["terminal"]
    c.report.result(Outcome("ingestion", "FAIL", message="original extraction failure"))
    c.api.answers.extend([
        ("listMappingTasks", response({"tasks": [{"taskId": id, "state": "failed", "finishedAt": "finished"}]})),
        ("getMappingResult", response({"state": "error"}))])
    drain(c)
    assert c.tasks[id]["terminal"]
    assert c.report.outcomes["ingestion"].status == "FAIL"
    assert "partial fact" in (c.report.directory / "events.jsonl").read_text()
    assert not any(operation == "createGraphStatus" for operation, _ in c.api.calls)


def test_unknown_status_does_not_trigger_deletion_or_an_overall_deadline(context):
    c, id = context, "c" * 36
    c.tasks[id] = {"kind": "php", "terminal": False}
    c.api.answers.append(("listMappingTasks", RuntimeError("temporarily unavailable")))

    def stop_after_observation(seconds):
        raise KeyboardInterrupt()

    c.sleep = stop_after_observation
    with pytest.raises(KeyboardInterrupt):
        c.finalize()
    assert not c.tasks[id]["terminal"]
    assert not any(operation.startswith("delete") for operation, _ in c.api.calls)


def test_missing_submission_response_retains_data_and_logs_uncertainty(context):
    c = context
    c.uncertain.add("ingestDocument")
    c.sleep = lambda seconds: (_ for _ in ()).throw(KeyboardInterrupt())
    with pytest.raises(KeyboardInterrupt):
        c.finalize()
    assert c.api.calls == []
    assert "unobservable-work" in (c.report.directory / "events.jsonl").read_text()


def test_cleanup_error_does_not_mask_original_failure_or_skip_independent_cleanup(context):
    c = context
    c.own("graph", "own-graph")
    c.workspace_owner = "owner"
    c.report.result(Outcome("test", "FAIL", message="original failure"))
    c.api.answers.extend([("deleteGraph", RuntimeError("graph cleanup failed")), ("deleteWorkspace", response(True))])
    c.finalize()
    assert c.report.outcomes["test"].message == "original failure"
    assert c.report.outcomes["cleanup"].status == "FAIL"
    assert ("delete-user", "other-own@example.invalid") in c.api.calls


def test_ledger_rejects_existing_objects_and_each_context_starts_empty(tmp_path):
    def fresh(run):
        return Context(url="http://gateway", backend="http://backend/api", secret="secret", root=tmp_path,
            report=Report(tmp_path, run, [], [], Redactor()), contracts=SimpleNamespace(), api_factory=FakeApi)
    first, second = fresh("first"), fresh("second")
    first.own("graph", "first-graph")
    with pytest.raises(ValueError, match="outside this run"):
        second.graph_path("first-graph")
    assert second.users == {} and second.objects == {}


@pytest.mark.parametrize("family, expected", [("claude", "HAIKU"), ("openai", "GPT_LUNA"),
                                             (" OpenAI ", "GPT_LUNA"), ("", "HAIKU"),
                                             (" LiteLLM ", "litellm_basic")])
def test_model_family_selects_and_records_the_requested_alias(tmp_path, family, expected):
    c = Context(url="http://gateway", backend="http://backend/api", secret="secret", root=tmp_path,
        report=Report(tmp_path, "models", [], [], Redactor()), contracts=SimpleNamespace(),
        model_family=family, api_factory=FakeApi)
    assert c.llm_model == expected
    assert c.report.data["models"] == {"family": family.strip().lower() or "claude", "requestedModel": expected}


def test_unknown_model_family_is_rejected_before_creating_an_api(tmp_path):
    def forbidden_api(context):
        pytest.fail("Invalid configuration must not create an HTTP client")

    with pytest.raises(ValueError, match="BEDROCK_MODEL_FAMILY"):
        Context(url="http://gateway", backend="http://backend/api", secret="secret", root=tmp_path,
            report=Report(tmp_path, "invalid-family", [], [], Redactor()), contracts=SimpleNamespace(),
            model_family="unsupported", api_factory=forbidden_api)


@pytest.mark.parametrize("family, expected", [("claude", "HAIKU"), ("openai", "GPT_LUNA"),
                                             ("litellm", "litellm_basic")])
@pytest.mark.parametrize("scenario", ["text", "office", "pdf-default", "pdf-compression", "ml.text", "files.compression"])
def test_document_requests_use_the_selected_model_family(tmp_path, family, expected, scenario):
    from twill_test import scenarios as cases

    c = Context(url="http://gateway", backend="http://backend/api", secret="secret", root=tmp_path,
        report=Report(tmp_path, "request-model", [], [], Redactor()), contracts=SimpleNamespace(),
        model_family=family, api_factory=FakeApi)
    c.workspace = c.own("workspace", "own-workspace")
    c.values.update(graph=c.own("graph", "own-graph"), split="source.pdf",
                    **{"ingestion-folder": c.own("folder", "own-folder")})
    # Stop at the submitted request so no provider or polling is required.
    operation = {"ml.text": "createGraphFromText", "files.compression": "compressFile"}.get(scenario, "ingestDocument")
    c.api.answers.append((operation, RuntimeError("submission captured")))
    with pytest.raises(RuntimeError, match="submission captured"):
        if scenario == "ml.text":
            cases.text_ml(c)
        elif scenario == "files.compression":
            cases.compression(c)
        else:
            cases.ingest(c, scenario)
    assert c.api.calls[0][1]["data"]["options"]["llm_model"] == expected


def contract_with_schema(tmp_path, schema, components=None):
    """Build a local contract fixture without fetching remote schemas."""
    import yaml
    from twill_test.contracts import Contracts

    document = {"paths": {"/resources": {"get": {"operationId": "describeResourcesGet",
        "responses": {"200": {"content": {"application/json": {"schema": schema}}}}}}},
        "components": components or {}}
    (tmp_path / "openapi.yaml").write_text(yaml.safe_dump(document))
    (tmp_path / "php-endpoints.yaml").write_text("paths: {}\n")
    return Contracts(tmp_path)


def test_contract_diagnostics_name_missing_fields_without_response_values(tmp_path):
    from twill_test.contracts import ContractMismatch

    contracts = contract_with_schema(tmp_path, {"type": "array", "items": {
        "type": "object", "required": ["createdAt", "lastModified"]}})
    with pytest.raises(ContractMismatch) as raised:
        contracts.validate("describeResourcesGet", response([{"token": "fixture-private-token"}]))
    assert raised.value.diagnostics == [{"instancePath": "/0", "schemaPath": "/items/required",
        "validator": "required", "missingProperties": ["createdAt", "lastModified"]}]
    assert "fixture-private-token" not in str(raised.value)


def test_oneof_diagnostics_identify_overlapping_component_variants(tmp_path):
    from twill_test.contracts import ContractMismatch

    contracts = contract_with_schema(tmp_path, {"oneOf": [
        {"$ref": "#/components/schemas/Text"}, {"$ref": "#/components/schemas/Pdf"}]},
        {"schemas": {"Text": {"type": "object", "required": ["taskId"]},
                     "Pdf": {"type": "object", "required": ["taskId", "graphId"]}}})
    with pytest.raises(ContractMismatch) as raised:
        contracts.validate("describeResourcesGet", response({"taskId": "fixture-private-id", "graphId": "fixture-graph"}))
    assert raised.value.diagnostics[0]["matchingAlternatives"] == [0, 1]
    assert "fixture-private-id" not in str(raised.value)


def test_oneof_diagnostics_include_missing_fields_when_no_variant_matches(tmp_path):
    from twill_test.contracts import ContractMismatch

    contracts = contract_with_schema(tmp_path, {"oneOf": [
        {"type": "object", "required": ["taskId"]}, {"type": "object", "required": ["graphId"]}]})
    with pytest.raises(ContractMismatch) as raised:
        contracts.validate("describeResourcesGet", response({"token": "fixture-private-token"}))
    assert raised.value.diagnostics[0]["matchingAlternatives"] == []
    assert [item["missingProperties"] for item in raised.value.diagnostics[1:]] == [["taskId"], ["graphId"]]
    assert "fixture-private-token" not in str(raised.value)


def test_schema_diagnostics_reach_console_and_report_without_values(context, tmp_path, monkeypatch):
    from twill_test.contracts import ContractMismatch

    c = context
    c.contracts = contract_with_schema(tmp_path, {"type": "object", "required": ["createdAt"]})
    api = Api(c)
    monkeypatch.setattr(api.session, "request", lambda *args, **kwargs: response({"token": "fixture-private-token"}))
    with pytest.raises(ContractMismatch):
        api.call("describeResourcesGet")
    assert c.report.data["differences"][0]["diagnostics"][0]["missingProperties"] == ["createdAt"]
    events = (c.report.directory / "events.jsonl").read_text()
    assert "contract-mismatch" in events and "createdAt" in events
    assert "fixture-private-token" not in events


def test_schema_diagnostics_limit_the_number_of_entries(tmp_path):
    from twill_test.contracts import ContractMismatch

    contracts = contract_with_schema(tmp_path, {"type": "array", "items": {"type": "object", "required": ["createdAt"]}})
    with pytest.raises(ContractMismatch) as raised:
        contracts.validate("describeResourcesGet", response([{} for _ in range(30)]))
    assert len(raised.value.diagnostics) == 20


@pytest.mark.parametrize("value, valid", [
    ({"taskId": "a" * 36}, True),
    ({"taskId": "b" * 36, "graphId": "own-graph", "accessibleUrl": "http://gateway/api/graphs/own-graph/files/fixture.pdf"}, True),
    ({"taskId": "c" * 36, "graphId": "own-graph"}, False),
    ({"taskId": "d" * 36, "accessibleUrl": "http://gateway/fixture.pdf"}, False),
    ({"graphId": "own-graph", "accessibleUrl": "http://gateway/fixture.pdf"}, False),
])
def test_bundled_ingestion_contract_has_disjoint_complete_variants(value, valid):
    from twill_test.contracts import Contracts, ContractMismatch

    contracts = Contracts(Path(__file__).resolve().parents[1] / "contracts")
    if valid:
        contracts.validate("ingestDocument", response(value))
    else:
        with pytest.raises(ContractMismatch):
            contracts.validate("ingestDocument", response(value))


@pytest.mark.parametrize("operation", ["describeResourcesGet", "describeResourcesPost"])
@pytest.mark.parametrize("timestamps, valid", [
    ({}, True),
    ({"createdAt": 1793027782000, "lastModified": 1793027783000}, True),
    ({"createdAt": "not-a-timestamp"}, False),
])
def test_bundled_resource_contract_allows_absent_timestamps(operation, timestamps, valid):
    """Validate the canonical delivered shape without weakening other fields."""
    from twill_test.contracts import Contracts, ContractMismatch

    contracts = Contracts(Path(__file__).resolve().parents[1] / "contracts")
    resource = {"id": "urn:twill-test:resource", "labels": [], "notes": [], "tags": [], "statuses": [], **timestamps}
    if valid:
        contracts.validate(operation, response([resource]))
    else:
        with pytest.raises(ContractMismatch):
            contracts.validate(operation, response([resource]))
    resource.pop("labels")
    with pytest.raises(ContractMismatch):
        contracts.validate(operation, response([resource]))


@pytest.mark.parametrize("operation", ["describeResourcesGet", "describeResourcesPost"])
@pytest.mark.parametrize("note_value, valid", [
    ({"body": "Fixture description", "metadata": []}, True),
    ({"body": "Fixture description", "metadata": [], "subject": None}, True),
    ({"body": "Fixture description", "metadata": [], "timestamp": None}, True),
    ({"body": "Fixture description", "metadata": [], "subject": None, "timestamp": None}, True),
    ({"body": "Fixture description", "metadata": [], "subject": {"uri": "urn:twill-test:subject"}}, True),
    ({"body": "Fixture description", "metadata": [], "subject": {"uri": "urn:twill-test:subject", "label": "Subject"},
      "timestamp": 1793096158000}, True),
    ({"body": "Fixture description", "metadata": [], "subject": {"uri": "urn:twill-test:subject", "label": None}}, True),
    ({"metadata": []}, False),
    ({"body": "Fixture description"}, False),
    ({"body": "Fixture description", "metadata": [], "subject": {}}, False),
    ({"body": "Fixture description", "metadata": [], "timestamp": "not-a-timestamp"}, False),
    ({"body": "Fixture description", "metadata": [], "subject": {"uri": "urn:twill-test:subject", "label": 42}}, False),
])
def test_bundled_text_notes_allow_omitted_optional_fields(operation, note_value, valid):
    """Match backend Option omission while retaining required-field and type checks."""
    from twill_test.contracts import Contracts, ContractMismatch

    contracts = Contracts(Path(__file__).resolve().parents[1] / "contracts")
    resource = {"id": "urn:twill-test:resource", "labels": [], "tags": [], "statuses": [],
                "notes": [{"note": {"type": "text", "value": note_value}, "score": 1, "scopes": ["user"]}]}
    if valid:
        contracts.validate(operation, response([resource]))
    else:
        with pytest.raises(ContractMismatch):
            contracts.validate(operation, response([resource]))


@pytest.mark.parametrize("operation", ["describeResourcesGet", "describeResourcesPost"])
@pytest.mark.parametrize("outcome", ["global-labels", "empty", "forbidden", "not-found",
                                     "private-description", "private-note", "private-tags", "private-statuses",
                                     "missing-owner-description"])
def test_resource_lookup_allows_global_labels_but_protects_scoped_data(context, operation, outcome):
    from twill_test.contracts import Contracts
    from twill_test.scenarios import ALICE, CEDAR, resources

    c = context
    private_description = "Private fixture details for this run"
    c.values["private-description"] = private_description
    validated = []
    contracts = Contracts(Path(__file__).resolve().parents[1] / "contracts")

    def validate(name, reply):
        """Keep real schema validation while recording the exercised boundaries."""
        contracts.validate(name, reply)
        validated.append(name)

    def note(body):
        """Match a backend text note with unavailable optional fields omitted."""
        return {"note": {"type": "text", "value": {"body": body, "metadata": []}},
                "score": 1, "scopes": [c.scope]}

    c.contracts = SimpleNamespace(validate=validate)
    public = {"id": str(CEDAR), "labels": [{"value": "Cedar acceptance project"}],
              "notes": [], "tags": [], "statuses": []}
    owner = {**public, "notes": [note(private_description)]}
    for name in ("describeResourcesGet", "describeResourcesPost"):
        value = public if outcome == "missing-owner-description" and name == operation else owner
        c.api.answers.append((name, response([value])))
    c.api.answers.extend([
        ("fulltextResources", response([{"resource": str(CEDAR)}])),
        ("relatedResources", response([{"resource": str(ALICE)}])),
        ("directPaths", response([{"source": str(CEDAR), "target": str(ALICE)}])),
        ("fulltextResources", response({}, 400))])
    for name in ("describeResourcesGet", "describeResourcesPost"):
        value, status = [public], 200
        if name == operation:
            if outcome == "empty":
                value = []
            elif outcome in ("forbidden", "not-found"):
                value, status = {}, 403 if outcome == "forbidden" else 404
            elif outcome == "private-description":
                value = [owner]
            elif outcome.startswith("private-"):
                field = {"private-note": "notes", "private-tags": "tags", "private-statuses": "statuses"}[outcome]
                scoped = {"notes": [note("Other scoped fixture data")],
                          "tags": [{"tag": "private-fixture", "score": 1, "scopes": [c.scope]}],
                          "statuses": [{"value": "active", "group": "state", "timestamp": None}]}
                value = [{**public, field: scoped[field]}]
        c.api.answers.append((name, response(value, status)))

    if outcome.startswith("private-") or outcome == "missing-owner-description":
        with pytest.raises(AssertionError, match="private|scope-bound"):
            resources(c)
    else:
        resources(c)
        assert not c.api.answers
        outsider_calls = [(name, kwargs) for name, kwargs in c.api.calls if kwargs.get("actor") == "outsider"]
        assert [name for name, _ in outsider_calls] == ["describeResourcesGet", "describeResourcesPost"]
        assert validated == [name for name in ("describeResourcesGet", "describeResourcesPost")
                             if name != operation or outcome not in ("forbidden", "not-found")]


@pytest.mark.parametrize("fields, valid", [
    ({"context": {}}, True),
    ({"context": {"topic": 2}}, True),
    ({"types": {}}, False),
    ({"context": {"topic": "two"}}, False),
    ({"context": []}, False),
])
def test_bundled_chat_summary_requires_context_counts(fields, valid):
    """Input headers and session outputs share this backend summary schema."""
    from jsonschema import Draft202012Validator
    from twill_test.contracts import Contracts

    contracts = Contracts(Path(__file__).resolve().parents[1] / "contracts")
    components = contracts.documents["openapi"]["components"]
    schema = {**components["schemas"]["GraphChatSummary"], "components": components}
    summary = {"title": "Acceptance chat", "contentStyle": "Concise", **fields}
    assert Draft202012Validator(schema).is_valid(summary) is valid


def test_secret_service_redacts_transport_exception_and_rejects_unowned_accounts(context, monkeypatch):
    api = Api(context)

    def fail(url, **kwargs):
        raise requests.ConnectionError(url)

    monkeypatch.setattr(api.session, "delete", fail)
    with pytest.raises(RuntimeError) as raised:
        api.secret_delete_user("own@example.invalid")
    assert "example-test-secret" not in str(raised.value)
    with pytest.raises(ValueError, match="outside this run"):
        api.secret_delete_user("existing-unrelated@example.invalid")


def test_partial_task_cleanup_failure_retains_workspace_and_cleanup_user(context):
    c, id = context, "d" * 36
    c.tasks[id] = {"kind": "php", "terminal": True}
    c.api.answers.append(("deleteMappingTasks", response({"results": [{"taskId": id, "status": "error"}]}, 500)))
    c.finalize()
    assert not any(operation in ("deleteGraph", "deleteWorkspace") for operation, _ in c.api.calls)
    assert ("delete-user", "own@example.invalid") not in c.api.calls
    assert ("delete-user", "other-own@example.invalid") in c.api.calls
    assert c.report.outcomes["cleanup"].status == "FAIL"


def test_registration_uses_new_generated_accounts_and_never_adopts_an_existing_one(tmp_path):
    emails = []
    for index in range(2):
        report = Report(tmp_path, "identity-" + str(index), [], [], Redactor())
        c = Context(url="http://gateway", backend="http://backend/api", secret="secret", root=tmp_path,
                    report=report, contracts=SimpleNamespace(), api_factory=FakeApi)

        def answer(operation, **kwargs):
            if operation == "register":
                emails.append(kwargs["data"]["email"])
                assert c.users["owner"]["email"] == kwargs["data"]["email"]
                return response(True)
            if operation == "login":
                return response({"token": "runtime-token"})
            return response({"id": [{"name": "new-user"}], "email": c.users["owner"]["email"]})

        c.api.call = answer
        c.create_user("owner")
        with pytest.raises(ValueError, match="Never adopt"):
            c.create_user("owner")
        ledger = json.loads((report.directory / "report.json").read_text())["ledger"]
        assert ledger["users"]["owner"]["email"] == emails[-1]
        assert "password" not in json.dumps(ledger) and "runtime-token" not in json.dumps(ledger)
    assert emails[0] != emails[1]


def test_direct_error_result_is_terminal_failure_without_a_php_upstream_reader(context):
    c, id = context, "direct-task"
    c.tasks[id] = {"kind": "direct", "terminal": False}
    c.api.answers.append(("createGraphStatus", response({"code": "InternalServerError", "message": "extraction failed"}, 500)))
    with pytest.raises(AssertionError, match="HTTP 500"):
        await_task(c, id)
    assert c.tasks[id]["terminal"]
    assert [name for name, _ in c.api.calls] == ["createGraphStatus"]


def test_cleanup_keeps_the_transferred_owner_as_authority(context):
    c = context
    c.workspace_owner = "outsider"
    c.api.answers.append(("deleteWorkspace", response(True)))
    c.finalize()
    assert c.api.calls[0][1]["actor"] == "outsider"


@pytest.mark.parametrize("via_backend", [False, True])
def test_expired_session_refresh_preserves_original_mutation_body(context, monkeypatch, via_backend):
    c = context
    c.contracts = SimpleNamespace(operations={"renameWorkspace": ("openapi", "POST", "/workspace/{workspaceId}", {})},
                                  validate=lambda *args: None)
    c.users["owner"]["token"] = "expired-token"
    c.login = lambda actor: c.users[actor].update(token="fresh-token")
    api = Api(c)
    calls = []
    urls = []

    def request(method, url, **kwargs):
        urls.append(url)
        calls.append(kwargs)
        return response(True, 401 if len(calls) == 1 else 200)

    monkeypatch.setattr(api.session, "request", request)
    api.call("renameWorkspace", path={"workspaceId": "own-workspace"}, data={"name": "New name"}, via_backend=via_backend)
    assert len(calls) == 2
    assert calls[0]["data"] == calls[1]["data"] == [("name", "New name")]
    assert calls[1]["headers"]["Authorization"] == "Bearer fresh-token"
    base = c.backend if via_backend else c.url + "/api"
    assert urls == [base + "/workspace/own-workspace"] * 2


def test_user_profile_changes_have_read_back_and_a_separate_logout_session(context):
    from twill_test.scenarios import profile
    c = context
    c.api.answers.extend([
        ("updateCurrentUser", response(True)), ("getCurrentUser", response({"nick": "Acceptance owner updated"})),
        ("getUserSettings", response({"existing": "preserved"})), ("putUserSettings", response(True)),
        ("getUserSettings", response({"twillAcceptance": "run"})), ("login", response({"token": "logout-session"})),
        ("logout", response(True)), ("getCurrentUser", response({}, 401)), ("login", response({"token": "cleanup-session"}))])
    profile(c)
    write = next(kwargs for operation, kwargs in c.api.calls if operation == "putUserSettings")
    assert write["json_body"]["existing"] == "preserved"
    assert c.users["owner"]["token"] == "cleanup-session"
    assert not c.api.answers


def test_workspace_read_back_and_denied_access_use_only_the_owned_id(context):
    from twill_test.scenarios import workspace_settings
    c = context
    c.api.answers.extend([
        ("getWorkspaces", response([{ "id": [{"name": c.workspace}]}])),
        ("getWorkspace", response({"workspace": {"id": [{"name": c.workspace}]}, "role": "owner"})),
        ("renameWorkspace", response(True)),
        ("getWorkspace", response({"workspace": {"name": "Acceptance renamed"}, "role": "owner"})),
        ("getWorkspaceSettings", response({"model": {"typeId": "board"}})),
        ("getWorkspaceGraphs", response([])), ("getWorkspace", response({}, 403))])
    workspace_settings(c)
    assert not c.api.answers
    for operation, kwargs in c.api.calls:
        if "path" in kwargs:
            assert kwargs["path"]["workspaceId"] == "own-workspace"


@pytest.mark.parametrize("wrong_owner", [False, True])
def test_ownership_restores_shared_fixture_even_when_read_back_fails(context, wrong_owner):
    from twill_test.scenarios import ownership
    c = context
    c.users["owner"]["id"] = "original-owner"
    c.users["member"] = {"email": "member-own@example.invalid", "id": "new-owner"}
    c.api.answers.extend([
        ("addWorkspaceSecondaryOwner", response(True)),
        ("getWorkspaceSecondaryOwners", response([c.users["member"]["email"]])),
        ("getWorkspace", response({"workspace": {}, "role": "admin"})),
        ("removeWorkspaceSecondaryOwner", response(True)), ("getWorkspaceSecondaryOwners", response([])),
        ("transferWorkspaceOwnership", response(True)),
        ("getWorkspace", response({"workspace": {"owner": [{"name": "wrong" if wrong_owner else "new-owner"}]},
                                   "role": "owner"})),
        ("transferWorkspaceOwnership", response(True))])
    if wrong_owner:
        with pytest.raises(AssertionError):
            ownership(c)
    else:
        c.api.answers.append(("getWorkspace", response({"workspace": {"owner": [{"name": "original-owner"}]},
                                                       "role": "owner"})))
        ownership(c)
    assert c.workspace_owner == c.report.data["ledger"]["workspaceOwner"] == "owner"
    transfers = [kwargs for name, kwargs in c.api.calls if name == "transferWorkspaceOwnership"]
    assert [(call["actor"], call["data"]["user"]) for call in transfers] == [
        ("owner", c.users["member"]["email"]), ("member", c.users["owner"]["email"])]
    assert not c.api.answers


@pytest.mark.parametrize("wrong_owner", [False, True])
def test_failed_ownership_restore_retains_cleanup_authority_and_original_error(context, wrong_owner):
    from twill_test.scenarios import ownership
    c = context
    c.users["owner"]["id"] = "original-owner"
    c.users["member"] = {"email": "member-own@example.invalid", "id": "new-owner"}
    c.api.answers.extend([
        ("addWorkspaceSecondaryOwner", response(True)),
        ("getWorkspaceSecondaryOwners", response([c.users["member"]["email"]])),
        ("getWorkspace", response({"workspace": {}, "role": "admin"})),
        ("removeWorkspaceSecondaryOwner", response(True)), ("getWorkspaceSecondaryOwners", response([])),
        ("transferWorkspaceOwnership", response(True)),
        ("getWorkspace", response({"workspace": {"owner": [{"name": "wrong" if wrong_owner else "new-owner"}]},
                                   "role": "owner"})),
        ("transferWorkspaceOwnership", RuntimeError("restore failed"))])
    with pytest.raises(AssertionError if wrong_owner else RuntimeError):
        ownership(c)
    assert c.workspace_owner == c.report.data["ledger"]["workspaceOwner"] == "member"
    if wrong_owner:
        assert "ownership-restore-failed" in (c.report.directory / "events.jsonl").read_text()
    assert not c.api.answers


def test_folder_assignments_detach_graph_and_team_after_positive_read_back(context):
    from twill_test.scenarios import assignments
    c = context
    c.values.update(graph=c.own("graph", "own-graph"), folder=c.own("folder", "own-folder"), team=c.own("team", "own-team"))
    c.api.answers.extend([
        ("addGraphToFolder", response(True)), ("getFolderGraphs", response([{"id": "own-graph"}])),
        ("getGraphFolders", response([{"id": "own-folder"}])), ("addTeamToFolder", response(True)),
        ("getFolderTeams", response([{"id": "own-team"}])), ("getFolderGraphs", response([{"id": "own-graph"}])),
        ("getFolderGraphs", response({}, 403)), ("removeTeamFromFolder", response(True)),
        ("getFolderTeams", response([])), ("removeGraphFromFolder", response(True)), ("getFolderGraphs", response([]))])
    assignments(c)
    assert not c.api.answers
    names = [name for name, _ in c.api.calls]
    assert names.index("removeGraphFromFolder") > names.index("getGraphFolders")


@pytest.mark.parametrize("listed_ids", [
    [], ["own-folder-suffix", "own-child-suffix"],
    ["own-folder"], ["own-child"], ["own-folder", "own-child"],
], ids=["empty", "substring-collisions", "retained-parent", "retained-child", "retained-both"])
def test_folder_removal_checks_exact_parent_and_child_ids(context, listed_ids):
    from twill_test.scenarios import delete_teams_folders

    c = context
    c.users["member"] = {"email": "member-own@example.invalid"}
    c.values.update(team="own-team", folder="own-folder", child="own-child")
    # Names and workspace references must not be mistaken for folder entity IDs.
    listing = [[{"id": [{"uri": "http://rknown.com/folder/" + id}, {"name": id}],
                 "name": "own-folder own-child", "workspace": [{"name": "own-folder"}]}, ["canRead"]]
               for id in listed_ids]
    c.api.answers.extend([
        ("removeTeamMember", response(True)), ("getTeamMembers", response([])),
        ("deleteTeam", response(True)), ("getTeams", response([])),
        ("deleteFolder", response(True)), ("deleteFolder", response(True)),
        ("getFolders", response(listing))])
    remaining = sorted({"own-folder", "own-child"} & set(listed_ids))
    if remaining:
        with pytest.raises(AssertionError, match="getFolders still returns deleted folder IDs") as error:
            delete_teams_folders(c)
        assert "remaining=" + json.dumps(remaining) in str(error.value)
        assert "returned=" + json.dumps(sorted(listed_ids)) in str(error.value)
    else:
        delete_teams_folders(c)
    assert not c.api.answers
    deleted_paths = [kwargs["path"]["folderId"] for operation, kwargs in c.api.calls if operation == "deleteFolder"]
    assert deleted_paths == ["own-child", "own-folder"]


def test_new_team_and_nested_folders_are_recorded_before_later_consumers(context):
    from twill_test.scenarios import folders, teams
    c = context
    c.users["member"] = {"email": "member-own@example.invalid", "password": "unused"}
    c.api.answers.extend([
        ("createTeam", response({"id": [{"name": "own-team"}]})),
        ("getTeams", response([{"id": "own-team"}])), ("renameTeam", response(True)),
        ("getTeam", response({"name": "Acceptance team renamed"})),
        ("addTeamMembers", response(True)), ("getTeamMembers", response([{"email": c.users["member"]["email"]}])),
        ("getTeam", response({}, 403)),
        ("createFolder", response({"id": [{"name": "own-folder"}]})),
        ("createFolder", response({"id": [{"name": "own-child"}]})), ("updateFolder", response(True)),
        ("getFolder", response([{"name": "Acceptance child renamed", "parent": [{"name": "own-folder"}]}, ["canRead"]])),
        ("getFolders", response([{"id": "own-child"}])), ("getFolder", response({}, 403))])
    teams(c)
    folders(c)
    assert not c.api.answers
    assert c.objects["team"] == {"own-team"}
    assert c.objects["folder"] == {"own-folder", "own-child"}


def test_file_roundtrip_detects_wrong_bytes_before_destructive_operations(context):
    from twill_test.scenarios import files
    c = context
    c.values["graph"] = c.own("graph", "own-graph")
    wrong = response(None)
    wrong._content = b"wrong data"
    c.api.answers.extend([("uploadGraphFile", response(True)),
                          ("getGraphFiles", response([{"path": "acceptance.txt"}])),
                          ("downloadGraphFile", wrong)])
    with pytest.raises(AssertionError):
        files(c)
    assert not any(name.startswith("delete") for name, _ in c.api.calls)


@pytest.mark.parametrize("range_status", [200, 206])
@pytest.mark.parametrize("fault", [None, "head-size", "range-bytes", "range-header", "range-full"])
def test_file_roundtrip_requests_identity_and_checks_lengths_and_ranges(context, fault, range_status):
    from twill_test.scenarios import files

    c = context
    c.values["graph"] = c.own("graph", "own-graph")
    original = b"Run-owned graph attachment for HTTP ranges.\n"
    full = response(None)
    full._content = original
    head = response(None, headers={"Content-Length": str(len(original) + (1 if fault == "head-size" else 0))})
    head._content = b""
    content_range = f"bytes {'1-9' if fault == 'range-header' else '0-8'}/{len(original)}"
    part = response(None, status=range_status, headers={"Content-Range": content_range})
    part._content = original if fault == "range-full" else b"incorrect" if fault == "range-bytes" else original[:9]
    c.api.answers.extend([
        ("uploadGraphFile", response(True)), ("getGraphFiles", response([{"path": "acceptance.txt"}])),
        ("downloadGraphFile", full), ("headGraphFile", head),
        ("downloadGraphFile", part), ("downloadGraphFile", response({}, status=403))])
    if fault:
        with pytest.raises(AssertionError):
            files(c)
    else:
        files(c)
        assert not c.api.answers
    reads = [(operation, kwargs) for operation, kwargs in c.api.calls
             if operation in ("downloadGraphFile", "headGraphFile")]
    assert reads and all(kwargs["headers"]["Accept-Encoding"] == "identity" for _, kwargs in reads)
    if fault != "head-size":
        assert reads[2][1]["headers"]["Range"] == "bytes=0-8"
        assert reads[2][1]["expected"] == (200, 206)
        differences = c.report.data["differences"]
        assert any(item.get("status") == 200 for item in differences) == (range_status == 200)


@pytest.mark.parametrize("fail_first", [False, True])
def test_file_header_diagnostics_are_independent_allowlisted_and_continue_after_errors(context, fail_first):
    from twill_test.scenarios import file_headers

    c = context
    c.contracts = SimpleNamespace(validate=lambda *args: None)
    c.api.answers.extend([
        ("createGraph", response({"id": "header-graph", "workspace": c.workspace})),
        ("uploadGraphFile", response(True))])
    original = b"Run-owned attachment for HTTP header diagnostics.\n"
    for target in ("apache", "backend"):
        for encoding in ("default", "identity"):
            for operation in ("downloadGraphFile", "headGraphFile"):
                reply = response(None, headers={"Content-Type": "text/plain", "ETag": '"fixture-etag"',
                                                "Set-Cookie": "fixture-cookie", "Authorization": "fixture-auth"})
                reply._content = original if operation == "downloadGraphFile" else b""
                if encoding == "identity":
                    reply.headers["Content-Length"] = str(len(original))
                if fail_first and target == "apache" and encoding == "default" and operation == "downloadGraphFile":
                    reply = RuntimeError("controlled read failure")
                c.api.answers.append((operation, reply))
    if fail_first:
        with pytest.raises(AssertionError, match="request failed"):
            file_headers(c)
    else:
        file_headers(c)
    assert not c.api.answers
    records = c.report.data["fileHeaders"]
    assert len(records) == 8
    assert records[1]["headers"]["Content-Length"] is None
    assert records[-1]["headers"]["Content-Length"] == str(len(original))
    assert c.objects["graph"] == {"header-graph"}
    reads = c.api.calls[2:]
    for record, (_, kwargs) in zip(records, reads):
        assert kwargs["via_backend"] == (record["target"] == "backend")
        assert kwargs["headers"] == ({"Accept-Encoding": "identity"} if record["encoding"] == "identity" else None)
    events = (c.report.directory / "events.jsonl").read_text()
    assert "fixture-cookie" not in events and "fixture-auth" not in events
    assert events.count('"event": "file-headers"') == 8


def test_direct_backend_mode_rejects_php_routes_before_http(context):
    c = context
    c.contracts = SimpleNamespace(operations={"ingestDocument": ("php-endpoints", "POST", "/scripts/ingest.php", {})})
    with pytest.raises(ValueError, match="backend contract"):
        Api(c).call("ingestDocument", via_backend=True)


@pytest.mark.parametrize("deletion", ["correct", "unchanged", "wrong-pair", "partial"])
def test_chat_read_back_precedes_removal_of_questions_and_attachments(context, deletion):
    from twill_test.scenarios import chat
    c = context
    c.values.update(graph=c.own("graph", "own-graph"), file="acceptance.txt")
    initial = [{"question": {"text": "Which project is this?"}}, {"answer": {"text": "Project Cedar"}}]
    appended = [{"question": {"text": "Who owns Cedar?"}}, {"answer": {"text": "Alice Redwood"}}]
    qas = [*initial, *appended]
    remaining = {"correct": initial, "unchanged": qas, "wrong-pair": appended, "partial": qas[:3]}[deletion]
    attached = [*qas, {"attachment": {"realName": "acceptance.txt"}}]
    c.api.answers.extend([
        ("createGraphChatSession", response({"id": [{"uuid": "own-chat"}]})),
        ("getGraphChatSessions", response([{"id": "own-chat"}])),
        ("getGraphChatSession", response({"summary": {"title": "Acceptance chat"}})),
        ("addGraphChatQa", response(True)), ("getGraphChatQas", response(qas)),
        ("addGraphChatAttachments", response(True)), ("getGraphChatQas", response(attached)),
        ("removeGraphChatAttachment", response(True)), ("getGraphChatQas", response(qas)),
        ("getGraphChatQas", response(qas)), ("removeGraphChatQa", response(True)),
        ("getGraphChatQas", response(remaining))])
    if deletion == "correct":
        c.api.answers.extend([("deleteGraphChatSession", response(True)),
                              ("getGraphChatSession", response({}, 404))])
        chat(c)
    else:
        with pytest.raises(AssertionError, match="Chat Q&A deletion"):
            chat(c)
    assert not c.api.answers
    assert c.api.calls[0] == ("createGraphChatSession", {
        "path": c.graph_path(c.values["graph"]),
        "json_body": [{"header": {"title": "Acceptance chat", "contentStyle": "Concise", "context": {}}},
                      {"question": {"text": "Which project is this?", "displayedText": "Which project is this?"}},
                      {"answer": "Project Cedar"}]})
    removal = next(kwargs for name, kwargs in c.api.calls if name == "removeGraphChatQa")
    assert removal["params"] == {"index": 1}
    names = [name for name, _ in c.api.calls]
    if deletion == "correct":
        assert names.index("deleteGraphChatSession") > names.index("removeGraphChatQa")
    else:
        assert "deleteGraphChatSession" not in names


def test_missing_owned_objects_are_harmless_during_cleanup(context):
    c = context
    c.own("graph", "already-absent-graph")
    c.api.answers.extend([("deleteGraph", response({}, 404)), ("deleteWorkspace", response({}, 404))])
    c.finalize()
    assert c.report.outcomes["cleanup"].status == "PASS"
    for name, kwargs in c.api.calls:
        if name in ("deleteGraph", "deleteWorkspace"):
            assert 404 in kwargs["expected"]


def test_secret_route_404_cannot_hide_an_account_that_still_authenticates(context, monkeypatch):
    c = context
    c.users["owner"]["id"] = "own-user"
    api = Api(c)
    monkeypatch.setattr(api.session, "delete", lambda *args, **kwargs: response({}, 404))
    monkeypatch.setattr(api, "call", lambda *args, **kwargs: response({"token": "probe-token"}))
    with pytest.raises(RuntimeError, match="still authenticates"):
        api.secret_delete_user("own@example.invalid")


@pytest.mark.parametrize("reply", [response({"code": "AlreadyExists"}, 400), RuntimeError("lost registration response")])
def test_unconfirmed_or_rejected_registration_never_authorizes_account_deletion(tmp_path, reply):
    c = Context(url="http://gateway", backend="http://backend/api", secret="secret", root=tmp_path,
        report=Report(tmp_path, "registration", [], [], Redactor()), contracts=SimpleNamespace(), api_factory=FakeApi)
    c.api.answers.append(("register", reply))
    with pytest.raises((AssertionError, RuntimeError)):
        c.create_user("owner")
    c.finalize()
    assert not any(name == "delete-user" for name, _ in c.api.calls)
    assert "account" in json.dumps(c.report.data["cleanup"]).lower()


def test_lost_mutation_response_is_not_replayed_or_reported_as_complete_cleanup(context, monkeypatch):
    c = context
    c.contracts = SimpleNamespace(operations={"createWorkspace": ("openapi", "POST", "/workspace", {})})
    api = Api(c)
    calls = []

    def timeout(*args, **kwargs):
        calls.append(kwargs)
        raise requests.Timeout("lost response")

    monkeypatch.setattr(api.session, "request", timeout)
    with pytest.raises(RuntimeError, match="not replayed"):
        api.call("createWorkspace", data={"name": "New workspace"})
    assert len(calls) == 1
    c.finalize()
    assert c.report.outcomes["cleanup"].status == "FAIL"
    assert c.report.data["unconfirmedMutations"] == ["createWorkspace"]


def protected_context(tmp_path, master_key, api_factory=FakeApi):
    contracts = SimpleNamespace(validate=lambda *args: None,
                                operations={"register": ("openapi", "POST", "/register", {})})
    return Context(url="http://gateway", backend="http://backend/api", secret="secret", root=tmp_path,
        report=Report(tmp_path, "protected", [], [], Redactor()), contracts=contracts,
        master_key=master_key, api_factory=api_factory)


@pytest.mark.parametrize("master_key, sent", [("shared-master-key", {"masterKey": "shared-master-key"}), ("", {})])
def test_registration_sends_the_master_key_only_when_configured(tmp_path, master_key, sent):
    c = protected_context(tmp_path, master_key)
    forms = {}

    def answer(operation, **kwargs):
        forms[operation] = kwargs.get("data")
        if operation == "login":
            return response({"token": "runtime-token"})
        return response({"id": [{"name": "new-user"}], "email": c.users["owner"]["email"]})

    c.api.call = answer
    c.create_user("owner")
    assert {k: v for k, v in forms["register"].items() if k == "masterKey"} == sent


@pytest.mark.parametrize("master_key, sent", [("shared-master-key", {"masterKey": "shared-master-key"}), ("", {})])
def test_workspace_creation_sends_the_master_key_only_when_configured(tmp_path, master_key, sent):
    c = protected_context(tmp_path, master_key)
    c.api.answers.append(("createWorkspace", response({"id": [{"name": "new-workspace"}]})))
    workspace(c)
    operation, kwargs = c.api.calls[0]
    assert operation == "createWorkspace"
    assert {k: v for k, v in kwargs["data"].items() if k == "masterKey"} == sent


def test_master_key_never_reaches_the_reports(tmp_path):
    c = protected_context(tmp_path, "shared-master-key")
    c.report.log("http-error", response={"message": "Rejected value shared-master-key"})
    events = (c.report.directory / "events.jsonl").read_text()
    assert "Rejected value" in events and "shared-master-key" not in events


def test_denied_registration_names_the_setting_and_is_not_an_unconfirmed_account(tmp_path, monkeypatch):
    c = protected_context(tmp_path, "wrong-key", api_factory=Api)
    monkeypatch.setattr(c.api.session, "request", lambda *args, **kwargs: response({"code": "Forbidden"}, 403))
    with pytest.raises(AssertionError, match="TWILL_PROTECTED_OPERATIONS_MASTER_KEY"):
        c.create_user("owner")
    c.finalize()
    assert c.report.data["ledger"]["users"]["owner"]["creation"] == "rejected"
    assert c.report.outcomes["cleanup"].status == "PASS"


def test_runner_reads_the_master_key_from_its_environment(tmp_path, monkeypatch):
    received = {}

    def stop_before_http(**kwargs):
        received.update(kwargs)
        raise RuntimeError("stop before any HTTP call")

    monkeypatch.setattr(entry, "Context", stop_before_http)
    monkeypatch.setenv("BACKEND_SLA_SECRET_KEY", "example-test-secret")
    monkeypatch.setenv("PROTECTED_OPERATIONS_MASTER_KEY", "shared-master-key")
    assert entry.main(["--reports", str(tmp_path), "--test", "setup.accounts"]) == 2
    assert received["master_key"] == "shared-master-key"
