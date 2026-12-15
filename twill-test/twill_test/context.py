"""Run-owned identities, exact object ledger and finalization credentials."""

import json
import secrets
from pathlib import Path
import time
from urllib.parse import quote, urlsplit
import uuid

from .client import Api
from .engine import Outcome


def short_id(value):
    variants = value if isinstance(value, list) else [value]
    for key in ("name", "uuid", "uri"):
        for variant in variants:
            if isinstance(variant, dict) and variant.get(key):
                return str(variant[key]).rstrip("/").rsplit("/", 1)[-1]
    if isinstance(value, str) and value:
        return value
    raise AssertionError("Response has no usable object identifier")


def customization():
    """Small public customization; a new workspace starts with empty settings."""
    return {
        "schemaVersion": "1.0.0", "modelVersion": "twill-test-1",
        "workspaceName": "Acceptance", "companyName": "Acceptance Company",
        "interfaceLanguage": {"available": ["en"], "default": "en"},
        "kbLanguage": {"available": ["English"], "default": "English"},
        "model": {"typeId": "board", "itemTypes": [{"id": "topic", "kind": "structuralKnowledge",
            "displayName": {"singular": "Topic", "plural": "Topics"},
            "description": "Named projects, decisions and facts from the document.",
            "color": "#0ea5e9", "icon": "hash",
            "properties": ["summary", "status", "itemDate", "itemEnteredKB", "refersToTime"]}],
            "nodeProperties": [
                {"id": "summary", "role": "summary", "label": "Summary", "datatype": "string",
                 "description": "A concise summary of the item's known facts."},
                *[{"id": key, "role": "dateTime", "label": label, "datatype": "string", "description": description}
                  for key, label, description in [
                      ("itemDate", "Item date", "The item's own date: YYYY-MM-DD, YYYY-MM, YYYY-Qn or YYYY; omit when unknown."),
                      ("itemEnteredKB", "Entered knowledge base", "Written once by the system; never extract this property from documents."),
                      ("refersToTime", "Refers to", "The time period to which the item's content refers.")]],
                {"id": "status", "role": "lifecycle", "label": "Status", "datatype": "enum",
                 "description": "The item's lifecycle state.",
                 "values": [{"id": "active", "label": "Active", "phase": "open"}]}]},
        "views": [{"id": "situationOverview", "name": "Overview", "type": "kanbanColumns",
                   "itemTypes": ["topic"], "orderBy": {"propertyId": "createdAt", "direction": "desc"},
                   "cardLayout": {"chipPropertyId": "status", "datePropertyId": "itemDate"}}],
        "presentation": {"itemDetail": {"default": {"propertyOrder": ["summary", "status", "itemDate", "itemEnteredKB"]}},
                         "fallback": {"color": "#64748b", "icon": "circle"}},
        "aiTasks": []}


class Context:
    background_operations = {"ingestDocument", "createGraphFromText", "optimizeFileToPdf", "compressFile", "streamClaudeWithTools"}

    def __init__(self, *, url, backend, secret, root, report, contracts, model_family="claude", master_key="",
                 api_factory=Api, sleep=time.sleep):
        # Compose supplies only the selected family, never the operator's env file.
        self.model_family = model_family.strip().lower() or "claude"
        models = {"claude": "HAIKU", "openai": "GPT_LUNA", "litellm": "litellm_basic"}
        if self.model_family not in models:
            raise ValueError("BEDROCK_MODEL_FAMILY must be claude, openai, or litellm")
        self.llm_model = models[self.model_family]
        self.url, self.backend = url.rstrip("/"), backend.rstrip("/")
        for endpoint in (self.url, self.backend):
            parsed = urlsplit(endpoint)
            if parsed.scheme not in ("http", "https") or not parsed.hostname or parsed.username or parsed.password or parsed.query or parsed.fragment:
                raise ValueError("Use an HTTP endpoint without embedded credentials, query or fragment")
        self.secret, self.root, self.report, self.contracts = secret, Path(root), report, contracts
        self.report.redactor.add(secret)
        self.report.redactor.add(quote(secret, safe=""))
        # The backend ignores the key while protection is off, so send it whenever it is set.
        self.master_key_form = {"masterKey": master_key} if master_key else {}
        self.report.redactor.add(master_key)
        self.report.data["models"] = {"family": self.model_family, "requestedModel": self.llm_model}
        self.users, self.objects, self.tasks, self.values = {}, {}, {}, {}
        self.report.data["ledger"] = {"users": {}, "objects": {}, "tasks": {}}
        self.observed, self.uncertain = set(), set()
        self.api = api_factory(self)
        self.sleep = sleep
        self.workspace_owner = "owner"
        self.workspace = None

    @property
    def scope(self):
        if not self.workspace:
            raise AssertionError("No run-owned workspace")
        return "workspace:" + self.workspace

    def own(self, kind, id):
        if not id or not isinstance(id, str):
            raise AssertionError("Cannot record empty object ID")
        self.objects.setdefault(kind, set()).add(id)
        self.report.data["ledger"]["objects"][kind] = sorted(self.objects[kind])
        self.report.save()
        return id

    def require_owned(self, kind, id):
        if id not in self.objects.get(kind, set()):
            raise ValueError("Object is outside this run's ledger: " + kind)

    def login(self, actor):
        user = self.users[actor]
        token = self.api.call("login", actor=None,
            data={"email": user["email"], "password": user["password"]}, validate=False).json()["token"]
        self.report.redactor.add(token)
        self.users[actor]["token"] = token
        return token

    def create_user(self, actor):
        if actor in self.users:
            raise ValueError("Never adopt or recreate an identity")
        email = "twill-test-" + uuid.uuid4().hex + "@example.invalid"
        password = secrets.token_urlsafe(30)
        # Record the generated email before registration, including a lost response.
        self.users[actor] = {"email": email, "password": password, "creation": "unconfirmed"}
        self.report.data["ledger"]["users"][actor] = {"email": email, "creation": "unconfirmed"}
        self.report.save()
        self.report.redactor.add(password)
        registration = self.api.call("register", actor=None, data={"email": email, "password": password,
                                                    "nick": "Acceptance " + actor, "locale": "en",
                                                    **self.master_key_form},
                                     expected=(200, 400, 403, 409), validate=False)
        creation = "registered" if registration.status_code == 200 else "rejected"
        self.users[actor]["creation"] = creation
        self.report.data["ledger"]["users"][actor]["creation"] = creation
        self.report.save()
        if registration.status_code == 403:
            raise AssertionError("Sign-up was denied; check TWILL_PROTECTED_OPERATIONS_MASTER_KEY in local.env")
        if creation == "rejected":
            raise AssertionError("Registration was rejected; the candidate account was not adopted")
        self.users[actor]["registered"] = True
        self.login(actor)
        user = self.api.call("getCurrentUser", actor=actor).json()
        assert user["email"] == email, "Authentication resolved to an unexpected account"
        self.users[actor]["id"] = short_id(user["id"])
        self.report.data["ledger"]["users"][actor]["id"] = self.users[actor]["id"]
        self.report.save()

    def track_task(self, id, kind, graph=None):
        self.tasks[id] = {"kind": kind, "terminal": False, "graph": graph}
        self.report.data["ledger"]["tasks"][id] = {"kind": kind, "graph": graph}
        self.report.save()

    def create_graph(self, name):
        self.require_owned("workspace", self.workspace)
        response = self.api.call("createGraph", data={"name": name, "workspace": self.workspace,
                                                   "isPrivate": True, "comment": "Run-owned acceptance fixture"},
                              validate=False)
        graph = response.json()
        assert short_id(graph["workspace"]) == self.workspace, "Created graph is outside the requested workspace"
        id = self.own("graph", short_id(graph["id"]))
        self.contracts.validate("createGraph", response)
        return id

    def graph_path(self, graph, **extra):
        self.require_owned("graph", graph)
        return {"graphId": graph, **extra}

    def workspace_path(self, **extra):
        self.require_owned("workspace", self.workspace)
        return {"workspaceId": self.workspace, **extra}

    def finalize(self):
        """Drain first; attempt independent eligible cleanups without masking failures."""
        from .processing import drain
        self.report.phase = "draining"
        drain(self)
        started = time.monotonic()
        errors = ["Mutation outcome was not confirmed: " + operation
                  for operation in self.report.data.get("unconfirmedMutations", [])]

        def attempt(name, action):
            self.report.phase = "cleanup:" + name
            try:
                action()
                self.report.data["cleanup"].append({"step": name, "status": "PASS"})
                return True
            except Exception as error:
                message = self.report.redactor.clean(f"{type(error).__name__}: {error}")
                errors.append(name + ": " + message)
                self.report.data["cleanup"].append({"step": name, "status": "FAIL", "message": message})
                return False
            finally:
                self.report.save()

        tasks_clean = True
        def remove_user(actor, user):
            # A rejected/conflicting registration never grants ownership. A lost
            # registration response is recorded as incomplete, not guessed away.
            if user.get("creation") == "rejected":
                self.report.data["cleanup"].append({"step": "user:" + actor, "status": "EXCLUDED",
                                                   "message": "Registration rejected; account was never adopted"})
            elif user.get("creation") == "unconfirmed":
                errors.append("Unconfirmed account creation retained: " + actor)
                self.report.data["cleanup"].append({"step": "user:" + actor, "status": "FAIL",
                                                   "message": "Account creation was not confirmed; no deletion attempted"})
            else:
                attempt("user:" + actor, lambda: self.api.secret_delete_user(user["email"]))
            self.report.save()

        for id, task in self.tasks.items():
            if task["kind"] != "php":
                continue
            def remove(id=id):
                waiting_since = time.monotonic()
                while True:
                    reply = self.api.call("deleteMappingTasks", json_body={"taskIds": [id]},
                                          expected=(200, 409, 500), validate=False)
                    if reply.status_code == 409:
                        self.report.log("cleanup-wait", task=id, reason="DELETE eligibility conflict",
                                        elapsedSeconds=round(time.monotonic() - waiting_since))
                        from .processing import observe_php
                        observe_php(self, id)
                        self.sleep(5)
                        continue
                    data = reply.json()
                    self.report.log("task-cleanup", task=id, response=data)
                    assert reply.status_code == 200 and data["results"][0]["status"] in ("deleted", "alreadyAbsent")
                    repeat = self.api.call("deleteMappingTasks", json_body={"taskIds": [id]}).json()
                    assert repeat["results"][0]["status"] == "alreadyAbsent"
                    break
            tasks_clean = attempt("task:" + id, remove) and tasks_clean
        # Keep account/workspace credentials if failed task cleanup still needs retry.
        if tasks_clean:
            for graph in sorted(self.objects.get("graph", set())):
                attempt("graph:" + graph, lambda graph=graph: self.api.call("deleteGraph", path=self.graph_path(graph),
                                                                          expected=(200, 204, 404), validate=False))
            if self.workspace:
                attempt("workspace:" + self.workspace,
                        lambda: self.api.call("deleteWorkspace", actor=self.workspace_owner,
                                              path=self.workspace_path(), expected=(200, 204, 404), validate=False))
            for actor, user in self.users.items():
                remove_user(actor, user)
        else:
            errors.append("Workspace and accounts retained because task cleanup is incomplete")
            for actor, user in self.users.items():
                if actor not in {"owner", self.workspace_owner}:
                    remove_user(actor, user)
        self.report.result(Outcome("cleanup", "FAIL" if errors else "PASS",
                                   time.monotonic() - started, "; ".join(errors)))
