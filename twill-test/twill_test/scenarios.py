"""Acceptance scenarios with explicit data ownership and prerequisite declarations."""

import json
import re
import time
from urllib.parse import unquote, urlsplit

from rdflib import Graph, Literal, Namespace, OWL, RDF, RDFS, URIRef

from . import documents
from .context import customization, short_id
from .engine import Scenario
from .processing import await_task


RK = Namespace("http://rknown.com/")
ALICE = URIRef("urn:twill-test:cedar:alice")
CEDAR = URIRef("urn:twill-test:cedar:project")


def contains(value, expected):
    assert expected in json.dumps(value, ensure_ascii=False), "Read-back does not contain the expected fixture value"


def accounts(c):
    for actor in ("owner", "member", "outsider"):
        c.create_user(actor)


def workspace(c):
    response = c.api.call("createWorkspace", data={"name": "Twill acceptance " + c.report.data["runId"],
                                                  **c.master_key_form}, validate=False)
    c.workspace = c.own("workspace", short_id(response.json()["id"]))
    c.contracts.validate("createWorkspace", response)
    c.api.call("putWorkspaceSettings", path=c.workspace_path(), json_body=customization())


def profile(c):
    nick = "Acceptance owner updated"
    c.api.call("updateCurrentUser", data={"nick": nick, "locale": "en"})
    assert c.api.call("getCurrentUser").json()["nick"] == nick
    settings = c.api.call("getUserSettings").json()
    assert isinstance(settings, dict)
    expected = {**settings, "twillAcceptance": c.report.data["runId"]}
    c.api.call("putUserSettings", json_body=expected)
    assert c.api.call("getUserSettings").json()["twillAcceptance"] == c.report.data["runId"]
    # A second session exercises logout, keeping the cleanup session in memory.
    token = c.api.call("login", actor=None, data={"email": c.users["owner"]["email"],
                                              "password": c.users["owner"]["password"]}, validate=False).json()["token"]
    c.report.redactor.add(token)
    c.api.call("logout", actor=None, headers={"Authorization": "Bearer " + token})
    c.api.call("getCurrentUser", actor=None, headers={"Authorization": "Bearer " + token},
               expected=(400, 401, 403), validate=False)
    c.login("owner")


def workspace_settings(c):
    contains(c.api.call("getWorkspaces").json(), c.workspace)
    assert short_id(c.api.call("getWorkspace", path=c.workspace_path()).json()["workspace"]["id"]) == c.workspace
    c.api.call("renameWorkspace", path=c.workspace_path(), data={"name": "Acceptance renamed"})
    assert c.api.call("getWorkspace", path=c.workspace_path()).json()["workspace"]["name"] == "Acceptance renamed"
    settings = c.api.call("getWorkspaceSettings", path=c.workspace_path()).json()
    assert settings["model"]["typeId"] == "board"
    c.api.call("getWorkspaceGraphs", path=c.workspace_path())
    c.api.call("getWorkspace", actor="outsider", path=c.workspace_path(), expected=(403, 404), validate=False)


def transfer_workspace_ownership(c, actor, new_owner):
    """Record cleanup authority immediately after a confirmed ownership transfer."""
    c.api.call("transferWorkspaceOwnership", actor=actor, path=c.workspace_path(),
               data={"user": c.users[new_owner]["email"]}, validate=False)
    c.workspace_owner = new_owner
    c.report.data["ledger"]["workspaceOwner"] = new_owner
    c.report.save()


def ownership(c):
    email = c.users["member"]["email"]
    c.api.call("addWorkspaceSecondaryOwner", path=c.workspace_path(), data={"user": email})
    contains(c.api.call("getWorkspaceSecondaryOwners", path=c.workspace_path()).json(), email)
    c.api.call("getWorkspace", actor="member", path=c.workspace_path())
    c.api.call("removeWorkspaceSecondaryOwner", path=c.workspace_path(email=email))
    assert email not in json.dumps(c.api.call("getWorkspaceSecondaryOwners", path=c.workspace_path()).json())
    try:
        transfer_workspace_ownership(c, "owner", "member")
        detail = c.api.call("getWorkspace", actor="member", path=c.workspace_path()).json()
        assert short_id(detail["workspace"]["owner"]) == c.users["member"]["id"]
        assert detail["role"] == "owner"
    except BaseException:
        # Restore shared fixture permissions without masking the original failure.
        if c.workspace_owner == "member":
            try:
                transfer_workspace_ownership(c, "member", "owner")
            except Exception as error:
                c.report.log("ownership-restore-failed", message=type(error).__name__ + ": " + str(error))
        raise
    else:
        transfer_workspace_ownership(c, "member", "owner")
    detail = c.api.call("getWorkspace", path=c.workspace_path()).json()
    assert short_id(detail["workspace"]["owner"]) == c.users["owner"]["id"]
    assert detail["role"] == "owner"


def teams(c):
    team = c.api.call("createTeam", path=c.workspace_path(), data={"name": "Acceptance team"}).json()
    c.values["team"] = c.own("team", short_id(team["id"]))
    path = c.workspace_path(teamId=c.values["team"])
    contains(c.api.call("getTeams", path=c.workspace_path()).json(), c.values["team"])
    c.api.call("renameTeam", path=path, data={"name": "Acceptance team renamed"})
    assert c.api.call("getTeam", path=path).json()["name"] == "Acceptance team renamed"
    c.api.call("addTeamMembers", path=path, data={"email": c.users["member"]["email"], "editor": False})
    contains(c.api.call("getTeamMembers", path=path).json(), c.users["member"]["email"])
    c.api.call("getTeam", actor="outsider", path=path, expected=(403, 404), validate=False)


def folders(c):
    parent = c.api.call("createFolder", path=c.workspace_path(), data={"name": "Acceptance root"}).json()
    c.values["folder"] = c.own("folder", short_id(parent["id"]))
    child = c.api.call("createFolder", path=c.workspace_path(),
                       data={"name": "Acceptance child", "parent": c.values["folder"]}).json()
    c.values["child"] = c.own("folder", short_id(child["id"]))
    path = c.workspace_path(folderId=c.values["child"])
    c.api.call("updateFolder", path=path, data={"name": "Acceptance child renamed"})
    # Folder details are a [folder, permissionLevels] tuple, not a bare folder.
    read, _ = c.api.call("getFolder", path=path).json()
    assert read["name"] == "Acceptance child renamed"
    assert short_id(read["parent"]) == c.values["folder"]
    contains(c.api.call("getFolders", path=c.workspace_path()).json(), c.values["child"])
    c.api.call("getFolder", actor="outsider", path=path, expected=(403, 404), validate=False)


def rdf(c):
    graph = c.values["graph"] = c.create_graph("Acceptance shared RDF")
    model = Graph()
    for name in ("data.ttl", "data2.ttl", "test2.ttl", "test3.ttl"):
        source = Graph().parse(c.root / "fixtures" / name, format="turtle")
        assert len(source) > 0, "Empty RDF fixture: " + name
        model += source
    model.add((CEDAR, RK.type, RK.RKnownObject))
    model.add((CEDAR, RDF.type, URIRef("http://rknown.com/data/SemanticType/topic")))
    model.add((CEDAR, RDFS.label, Literal("Cedar acceptance project")))
    private_description = "Private Cedar acceptance details for run " + c.report.data["runId"]
    c.values["private-description"] = private_description
    model.add((CEDAR, URIRef("http://purl.org/dc/terms/description"), Literal(private_description)))
    model.add((ALICE, RK.type, RK.RKnownObject))
    model.add((ALICE, RDF.type, URIRef("http://rknown.com/data/SemanticType/topic")))
    model.add((ALICE, RDFS.label, Literal("Alice Redwood")))
    # The backend indexes supported predicate namespaces, not arbitrary OWL properties.
    predicate, relation = URIRef("http://rknown.com/data/ObjectProperty/twillTestOwnedBy"), URIRef("urn:twill-test:cedar:ownership")
    model.add((predicate, RDF.type, OWL.ObjectProperty))
    model.add((predicate, RK.type, OWL.ObjectProperty))
    model.add((predicate, RDFS.label, Literal("owned by")))
    model.add((CEDAR, predicate, ALICE))
    model.add((CEDAR, RK.RKnownLink, relation))
    model.add((relation, RK.RKnownLink, ALICE))
    model.add((relation, RK.type, RK.RKnownRelation))
    model.add((relation, RK.predicate, predicate))
    model.add((relation, RDFS.label, Literal("owned by")))
    c.values["rdf"] = model
    path = c.graph_path(graph)
    # Indexing also waits for ML embeddings, including a possible cold model load.
    c.api.call("insertGraphData", path=path, params={"waitForIndexing": "true"},
               raw=model.serialize(format="turtle").encode(), headers={"Content-Type": "text/turtle"}, timeout=300)
    response = c.api.call("getGraphData", path=path, headers={"Accept": "text/turtle"})
    read = Graph().parse(data=response.text, format="turtle")
    assert (CEDAR, RDFS.label, Literal("Cedar acceptance project")) in read
    for label in ("Les", "ahoj1", "A", "C"):
        assert any(value == Literal(label) for value in read.objects(None, RDFS.label)), "Missing imported RDF fixture label: " + label
    revision = response.headers.get("Revision")
    assert revision is not None, "Missing RDF revision"
    # The API requires the version being saved: current revision + 1.
    next_revision = str(int(revision) + 1)
    model.add((CEDAR, RK.xcoord, Literal(123)))
    c.api.call("insertGraphData", path=path, params={"waitForIndexing": "true"},
               raw=model.serialize(format="json-ld").encode(),
               headers={"Content-Type": "application/ld+json", "Revision": next_revision}, timeout=300)
    read_json = c.api.call("getGraphData", path=path, headers={"Accept": "application/ld+json"})
    assert (CEDAR, RDFS.label, Literal("Cedar acceptance project")) in Graph().parse(data=read_json.text, format="json-ld")
    # Reusing the version just saved must conflict rather than overwrite data.
    c.api.call("insertGraphData", path=path, raw=model.serialize(format="turtle").encode(),
               headers={"Content-Type": "text/turtle", "Revision": next_revision}, expected=(409,), validate=False)
    c.api.call("insertGraphData", path=path, raw=b"not valid turtle {", headers={"Content-Type": "text/turtle"},
               expected=(400,), validate=False)
    assert (CEDAR, RDFS.label, Literal("Cedar acceptance project")) in Graph().parse(
        data=c.api.call("getGraphData", path=path, headers={"Accept": "text/turtle"}).text, format="turtle")


def metadata(c):
    graph = c.values["graph"]
    path = c.graph_path(graph)
    c.api.call("updateGraph", path=path, data={"name": "Acceptance RDF renamed", "comment": "Read-back marker",
               "linkSharing": False, "tags": ("twill-acceptance",),
               "viewers": ({"email": c.users["member"]["email"], "role": "viewer"},)})
    read = c.api.call("getGraph", path=path).json()
    assert read["name"] == "Acceptance RDF renamed" and read["comment"] == "Read-back marker"
    assert read["linkSharing"] is False and "twill-acceptance" in read["tags"]
    # Workspace ownership uses the workspace listing; direct viewers use the user listing.
    contains(c.api.call("getWorkspaceGraphs", path=c.workspace_path()).json(), graph)
    contains(c.api.call("getGraphs", actor="member").json(), graph)
    contains(c.api.call("getGraphViewers", path=path).json(), c.users["member"]["email"])
    c.api.call("getGraphFolders", path=path)
    c.api.call("getGraph", actor="member", path=path)
    c.api.call("getGraph", actor="outsider", path=path, expected=(403, 404), validate=False)
    c.api.call("updateGraph", actor="outsider", path=path, data={"name": "Forbidden edit"}, expected=(403, 404), validate=False)


def assignments(c):
    path = c.workspace_path(folderId=c.values["folder"])
    graph, team = c.values["graph"], c.values["team"]
    c.api.call("addGraphToFolder", path=path, data={"graph": graph})
    contains(c.api.call("getFolderGraphs", path=path).json(), graph)
    contains(c.api.call("getGraphFolders", path=c.graph_path(graph)).json(), c.values["folder"])
    c.api.call("addTeamToFolder", path=path, data={"team": team, "permissionLevel": ("canRead",)})
    contains(c.api.call("getFolderTeams", path=path).json(), team)
    c.api.call("getFolderGraphs", actor="member", path=path)
    c.api.call("getFolderGraphs", actor="outsider", path=path, expected=(403, 404), validate=False)
    c.api.call("removeTeamFromFolder", path={**path, "teamId": team})
    assert team not in json.dumps(c.api.call("getFolderTeams", path=path).json())
    c.api.call("removeGraphFromFolder", path={**path, "graphId": graph})
    assert graph not in json.dumps(c.api.call("getFolderGraphs", path=path).json())


def delete_teams_folders(c):
    path = c.workspace_path(teamId=c.values["team"])
    c.api.call("removeTeamMember", path={**path, "email": c.users["member"]["email"]})
    assert c.users["member"]["email"] not in json.dumps(c.api.call("getTeamMembers", path=path).json())
    c.api.call("deleteTeam", path=path)
    assert c.values["team"] not in json.dumps(c.api.call("getTeams", path=c.workspace_path()).json())
    deleted_ids = (c.values["child"], c.values["folder"])
    for id in deleted_ids:
        c.api.call("deleteFolder", path=c.workspace_path(folderId=id))
    listing = c.api.call("getFolders", path=c.workspace_path()).json()
    # Only entity IDs identify surviving folders; names and references may overlap.
    listed_ids = {short_id(folder["id"]) for folder, _ in listing}
    remaining = sorted(set(deleted_ids) & listed_ids)
    assert not remaining, ("getFolders still returns deleted folder IDs: remaining=" + json.dumps(remaining)
                           + "; returned=" + json.dumps(sorted(listed_ids)))


def resources(c):
    private_description = c.values["private-description"]
    describe_calls = (("describeResourcesGet", {"params": [("uri", str(CEDAR)), ("scope", c.scope)]}),
                      ("describeResourcesPost", {"data": {"uri": (str(CEDAR),), "scope": (c.scope,)}}))
    for operation, kwargs in describe_calls:
        value = c.api.call(operation, **kwargs).json()
        contains(value, "Cedar acceptance project")
        assert private_description in json.dumps(value), operation + ": owner response is missing the private fixture description"
    contains(c.api.call("fulltextResources", params={"text": "Cedar", "limit": 20, "scope": c.scope}).json(), str(CEDAR))
    related = c.api.call("relatedResources", data={"resource": (str(CEDAR),), "scope": (c.scope,), "limit": 20}).json()
    contains(related, str(ALICE))
    paths = c.api.call("directPaths", data={"resource": (str(CEDAR), str(ALICE)), "scope": (c.scope,), "limit": 10}).json()
    contains(paths, str(CEDAR))
    contains(paths, str(ALICE))
    c.api.call("fulltextResources", params={"text": "Cedar", "limit": 20, "scope": c.scope, "sort": "bad-sort"},
               expected=(400,), validate=False)
    for operation, kwargs in describe_calls:
        denied = c.api.call(operation, actor="outsider", **kwargs, expected=(200, 403, 404), validate=False)
        assert private_description not in denied.text, operation + ": outsider received the private fixture description"
        if denied.status_code == 200:
            c.contracts.validate(operation, denied)
            # Labels are global by URI; these fields must remain scope-restricted.
            for value in denied.json():
                for field in ("notes", "tags", "statuses"):
                    assert value[field] == [], operation + ": outsider received scope-bound " + field


def upload(c, graph, name, content, mime="application/octet-stream"):
    c.api.call("uploadGraphFile", path=c.graph_path(graph, fileName=name), raw=content, headers={"Content-Type": mime})
    return name


def download(c, graph, file):
    return c.api.call("downloadGraphFile", path=c.graph_path(graph, fileName=file)).content


def files(c):
    graph = c.values["graph"]
    original = b"Run-owned graph attachment for HTTP ranges.\n"
    name = c.values["file"] = upload(c, graph, "acceptance.txt", original, "text/plain")
    path = c.graph_path(graph, fileName=name)
    # Length and byte ranges must refer to the same uncompressed representation.
    identity = {"Accept-Encoding": "identity"}
    contains(c.api.call("getGraphFiles", path=c.graph_path(graph)).json(), name)
    assert c.api.call("downloadGraphFile", path=path, headers=identity).content == original
    head = c.api.call("headGraphFile", path=path, headers=identity)
    assert int(head.headers["Content-Length"]) == len(original)
    # The operator accepts the current backend's HTTP 200 for a partial response.
    part = c.api.call("downloadGraphFile", path=path, headers={**identity, "Range": "bytes=0-8"}, expected=(200, 206))
    if part.status_code == 200:
        difference = {"operation": "downloadGraphFile", "status": 200,
                      "message": "Accepted backend range response with HTTP 200 instead of 206"}
        c.report.data["differences"].append(difference)
        c.report.log("range-compatibility", **difference)
    assert part.content == original[:9] and part.headers.get("Content-Range", "").startswith("bytes 0-8/")
    c.api.call("downloadGraphFile", actor="outsider", path=path, headers=identity, expected=(403, 404), validate=False)


def file_headers(c):
    """Compare proxy/backend metadata without relying on Content-Length presence."""
    graph = c.create_graph("Acceptance HTTP header diagnostics")
    original = b"Run-owned attachment for HTTP header diagnostics.\n"
    # The backend source attachment route accepts an alphanumeric stem only.
    name = upload(c, graph, "headerdiagnostics.txt", original, "text/plain")
    path = c.graph_path(graph, fileName=name)
    allowed = ("Content-Length", "Content-Type", "Content-Encoding", "Transfer-Encoding",
               "Vary", "ETag", "Last-Modified", "Accept-Ranges")
    failures = []
    for target in ("apache", "backend"):
        for encoding in ("default", "identity"):
            for operation in ("downloadGraphFile", "headGraphFile"):
                record = {"target": target, "encoding": encoding, "operation": operation}
                headers = {"Accept-Encoding": "identity"} if encoding == "identity" else None
                try:
                    result = c.api.call(operation, path=path, headers=headers,
                                        via_backend=target == "backend", expected=(200,), validate=False)
                    record.update(status=result.status_code, bodyBytes=len(result.content),
                                  headers={key: result.headers.get(key) for key in allowed})
                    if operation == "downloadGraphFile" and result.content != original:
                        failures.append(f"{target}/{encoding}: downloaded bytes differ")
                    if operation == "headGraphFile" and result.content:
                        failures.append(f"{target}/{encoding}: HEAD returned a body")
                except Exception as error:
                    # Retain diagnostics from the other routes after one read fails.
                    record["error"] = type(error).__name__ + ": " + str(error)
                    failures.append(f"{target}/{encoding}/{operation}: request failed")
                c.report.data.setdefault("fileHeaders", []).append(record)
                c.report.log("file-headers", **record)
    c.report.save()
    assert not failures, "; ".join(failures)


def chat(c):
    graph = c.values["graph"]
    path = c.graph_path(graph)
    initial_question, initial_answer = "Which project is this?", "Project Cedar"
    # Creation always reserves a Q&A slot in the current backend; populate it.
    created = c.api.call("createGraphChatSession", path=path,
        json_body=[{"header": {"title": "Acceptance chat", "contentStyle": "Concise", "context": {}}},
                   {"question": {"text": initial_question, "displayedText": initial_question}},
                   {"answer": initial_answer}]).json()
    chat_id = c.own("chat", short_id(created["id"]))
    path = {**path, "chatId": chat_id}
    contains(c.api.call("getGraphChatSessions", path=c.graph_path(graph)).json(), chat_id)
    contains(c.api.call("getGraphChatSession", path=path).json(), "Acceptance chat")
    c.api.call("addGraphChatQa", path=path,
               json_body=[{"question": {"text": "Who owns Cedar?", "displayedText": "Who owns Cedar?"}},
                          {"answer": "Alice Redwood"}])
    contains(c.api.call("getGraphChatQas", path=path).json(), "Alice Redwood")
    attachment = {"realName": c.values["file"], "name": "Acceptance attachment"}
    c.api.call("addGraphChatAttachments", path=path, json_body=[attachment])
    contains(c.api.call("getGraphChatQas", path=path).json(), c.values["file"])
    c.api.call("removeGraphChatAttachment", path={**path, "fileName": c.values["file"]})
    assert c.values["file"] not in json.dumps(c.api.call("getGraphChatQas", path=path).json())
    qas = c.api.call("getGraphChatQas", path=path).json()
    assert [item["question"]["text"] for item in qas if "question" in item] == [initial_question, "Who owns Cedar?"], \
        "Chat Q&A creation/append did not preserve both questions in order"
    assert [item["answer"]["text"] for item in qas if "answer" in item] == [initial_answer, "Alice Redwood"], \
        "Chat Q&A creation/append did not preserve both answers in order"
    c.api.call("removeGraphChatQa", path=path, params={"index": 1})
    remaining = c.api.call("getGraphChatQas", path=path).json()
    assert len(remaining) == len(qas) - 2, \
        f"Chat Q&A deletion at index 1 did not remove exactly one pair (items before={len(qas)}, after={len(remaining)})"
    assert [item["question"]["text"] for item in remaining if "question" in item] == [initial_question], \
        "Chat Q&A deletion did not retain only the initial question"
    assert [item["answer"]["text"] for item in remaining if "answer" in item] == [initial_answer], \
        "Chat Q&A deletion did not retain only the initial answer"
    c.api.call("deleteGraphChatSession", path=path)
    c.api.call("getGraphChatSession", path=path, expected=(404,), validate=False)


def optimized_parts(c, graph, file, ranges, maximum):
    parts = c.api.call("getOptimizedPdfFiles", path=c.graph_path(graph, fileName=file)).json()
    assert len(parts) == len(ranges), f"Expected {len(ranges)} optimized parts, got {len(parts)}"
    # Backend list order is part of the compression input contract.
    for part, expected in zip(parts, ranges):
        documents.assert_pdf(download(c, graph, part["path"]), expected, maximum)
    return parts


def optimize(c):
    graph = c.values["graph"]
    for name, content, pages, overlap, ranges in [
        ("single.pdf", documents.pdf(1), 3, 0, [[1]]),
        ("split.pdf", documents.pdf(5), 3, 1, [[1, 2, 3], [3, 4, 5]])]:
        upload(c, graph, name, content, "application/pdf")
        c.api.call("optimizeFileToPdf", path=c.graph_path(graph, fileName=name),
                   data={"maxDocSize": 1024 * 1024, "maxPages": pages, "overlappingPages": overlap}, timeout=180)
        optimized_parts(c, graph, name, ranges, 1024 * 1024)
        assert download(c, graph, name) == content
    c.values["split"] = "split.pdf"


def optimize_bytes(c):
    graph = c.values["graph"]
    content = documents.pdf(3, size_bound=True)
    # One source page plus PDF overhead fits, while the complete source does not.
    from io import BytesIO
    from pypdf import PdfReader, PdfWriter
    reader = PdfReader(BytesIO(content))
    sizes = []
    for page in reader.pages:
        output = BytesIO()
        writer = PdfWriter()
        writer.add_page(page)
        writer.write(output)
        sizes.append(len(output.getvalue()))
    ceiling = max(sizes) + 8192
    assert len(content) > ceiling, "Generated byte-bound fixture is not feasible"
    name = upload(c, graph, "bytebound.pdf", content, "application/pdf")
    c.api.call("optimizeFileToPdf", path=c.graph_path(graph, fileName=name),
               data={"maxDocSize": ceiling, "maxPages": 10, "overlappingPages": 0}, timeout=180)
    parts = c.api.call("getOptimizedPdfFiles", path=c.graph_path(graph, fileName=name)).json()
    assert len(parts) > 1
    markers = []
    for part in parts:
        result = download(c, graph, part["path"])
        assert len(result) <= ceiling
        markers.extend(documents.page_markers(result))
    assert markers == [["1"], ["2"], ["3"]]


def compression(c):
    graph, file = c.values["graph"], c.values["split"]
    path = c.graph_path(graph, fileName=file)
    c.api.call("compressFile", path=path, data={"maxOutputTokens": 4096, "maxOutputTokensPerChunk": 2048,
               "options": {"llm_model": c.llm_model, "language": "English"}}, timeout=600)
    compressed = c.api.call("getCompressedFile", path=path).json()
    content = download(c, graph, compressed["path"]).decode("utf-8")
    assert_facts(content)
    assert content.lower().index("alice") < content.lower().index("azure"), "Compressed facts lost source ordering"
    c.values["compressed"] = compressed["path"]


def invalidate(c):
    graph, file = c.values["graph"], c.values["split"]
    path = c.graph_path(graph, fileName=file)
    c.api.call("deleteCompressedFile", path=path)
    c.api.call("getCompressedFile", path=path, expected=(404,), validate=False)
    c.api.call("deleteOptimizedPdfFiles", path=path)
    assert c.api.call("getOptimizedPdfFiles", path=path).json() == []
    assert download(c, graph, file).startswith(b"%PDF-")
    c.api.call("deleteGraphFile", path=c.graph_path(graph, fileName=c.values["file"]))
    c.api.call("downloadGraphFile", path=c.graph_path(graph, fileName=c.values["file"]), expected=(404,), validate=False)


def assert_facts(content):
    normalized = re.sub(r"[ ,]", "", content.lower())
    for fact in ("cedar", "alice", "42000", "azure"):
        assert fact in normalized, "Missing extracted fixture fact: " + fact


def ingest(c, kind):
    name, content = {"text": ("cedar.md", documents.text()), "office": ("cedar.docx", documents.docx()),
                     "pdf-default": ("cedar-default.pdf", documents.pdf(1)),
                     "pdf-compression": ("cedar-split.pdf", documents.pdf(4))}[kind]
    limits = {"maxPages": 3, "overlappingPages": 2, "maxOutputTokensPerChunk": 2048, "maxOutputTokens": 4096} if kind == "pdf-compression" else None
    # The ingestion folder is independent of folder lifecycle tests and shared by uploads.
    if "ingestion-folder" not in c.values:
        folder = c.api.call("createFolder", path=c.workspace_path(), data={"name": "Ingestion fixtures"}).json()
        c.values["ingestion-folder"] = c.own("folder", short_id(folder["id"]))
    response = c.api.call("ingestDocument", params=limits, data={"workspaceId": c.workspace,
        "folderId": c.values["ingestion-folder"], "options": {"language": "English", "llm_model": c.llm_model,
        "llm_max_output_tokens": 4096}}, files={"file": (name, content)}, timeout=120, validate=False)
    try:
        value = response.json()
        assert isinstance(value, dict)
    except (ValueError, AssertionError):
        c.uncertain.add("ingestDocument: unreadable submission response")
        raise AssertionError("Ingestion response cannot identify submitted work; data retained") from None
    if value.get("graphId"):
        c.own("graph", value["graphId"])
    if not isinstance(value.get("taskId"), str) or not re.fullmatch(r"[a-f0-9]{36}", value["taskId"]):
        c.uncertain.add("ingestDocument: missing submission ID")
        raise AssertionError("Ingestion returned no task ID; data retained")
    id = value["taskId"]
    c.track_task(id, "php", value.get("graphId"))
    c.values["ingestion-" + kind] = id
    c.contracts.validate("ingestDocument", response)
    # A different run-owned account cannot clean up the owner's task.
    c.api.call("deleteMappingTasks", actor="outsider", json_body={"taskIds": [id]}, expected=(403,), validate=False)
    await_task(c, id)
    graph = c.tasks[id]["graph"]
    assert graph, "No graph ID was observable for the completed ingestion"
    facts = c.api.call("getGraphData", path=c.graph_path(graph), headers={"Accept": "text/turtle"}).text
    if kind != "pdf-default":
        assert_facts(facts)
    else:
        assert "cedar" in facts.lower() and "alice" in facts.lower()
    graph_metadata = c.api.call("getGraph", path=c.graph_path(graph)).json()
    assert short_id(graph_metadata["workspace"]) == c.workspace, "Ingestion graph is outside the requested workspace"
    contains(c.api.call("getGraphFolders", path=c.graph_path(graph)).json(), c.values["ingestion-folder"])
    deadline = time.monotonic() + 120
    while True:
        hits = c.api.call("fulltextResources", params={"text": "Cedar", "limit": 20, "scope": c.scope}, timeout=15).json()
        if "cedar" in json.dumps(hits).lower():
            break
        assert time.monotonic() < deadline, "Completed ingestion facts were not searchable within the indexing read-back window"
        c.report.log("indexing-wait", graph=graph)
        c.sleep(5)
    if value.get("accessibleUrl"):
        original = unquote(urlsplit(value["accessibleUrl"]).path.rsplit("/", 1)[-1])
        assert download(c, graph, original) == content
        assert original in unquote(facts), "Extracted graph lost original source attachment identity"
        if kind == "pdf-compression":
            optimized_parts(c, graph, original, [[1, 2, 3], [2, 3, 4]], 15 * 1024 * 1024)
            compressed = c.api.call("getCompressedFile", path=c.graph_path(graph, fileName=original)).json()
            markdown = download(c, graph, compressed["path"]).decode()
            assert_facts(markdown)
            assert markdown.lower().index("alice") < markdown.lower().index("azure")
        if kind == "office":
            parts = c.api.call("getOptimizedPdfFiles", path=c.graph_path(graph, fileName=original)).json()
            assert parts
            from io import BytesIO
            from pypdf import PdfReader
            converted = download(c, graph, parts[0]["path"])
            assert converted.startswith(b"%PDF-")
            assert_facts("\n".join(page.extract_text() or "" for page in PdfReader(BytesIO(converted)).pages))
    if kind != "text":
        c.observed.add("createGraphFromFile")  # Indirect: only after graph facts/source checks.


def ingestion_validation(c):
    for limits in ({"maxPages": "0"}, {"maxPages": "1.5"}, {"maxOutputTokens": "150001"}):
        c.api.call("ingestDocument", params=limits, data={"workspaceId": c.workspace},
                   files={"file": ("invalid-limit.pdf", documents.pdf(1))}, expected=(400,), validate=False)


def dates(c):
    response = c.api.call("inferDocumentDate", files={"file": ("cedar.md", documents.text())}, timeout=120).json()
    # Null is a valid degraded response; disclose it rather than claim model success.
    if response.get("date") is None:
        c.report.data["differences"].append("Date inference returned null; provider success was not established")
    else:
        contains(response, "2030-01-20")


def text_ml(c):
    response = c.api.call("createGraphFromText", data={"text": documents.text().decode(), "scope": (c.scope,),
               "mapping": True, "options": {"llm_model": c.llm_model, "llm_max_output_tokens": 4096}}, validate=False)
    id = response.text.strip().strip('"')
    if not re.fullmatch(r"[A-Za-z0-9_-]{1,200}", id):
        c.uncertain.add("createGraphFromText: missing submission ID")
        raise AssertionError("Text extraction returned no task ID")
    c.track_task(id, "direct")
    result = await_task(c, id)
    assert_facts(json.dumps(result))
    similar = c.api.call("similarResourcesFromText", data={"text": "Cedar acceptance project", "limit": 10,
                                                          "scope": (c.scope,)}).json()
    contains(similar, str(CEDAR))


def assistant(c):
    response = c.api.call("streamClaudeWithTools", json_body={"workspace": c.workspace,
        "messages": [{"role": "user", "content": "Find the owner of the Cedar acceptance project in this workspace. Answer briefly."}],
        "toolsToUse": ["knowledge_base_get_items", "knowledge_base_get_item_details"]}, timeout=300, validate=False)
    text, used = [], False
    for line in response.text.splitlines():
        if not line.strip():
            continue
        event = json.loads(line)
        assert isinstance(event, dict) and event
        c.report.log("assistant-event", value=event)
        assert "error" not in event, "Assistant/provider returned an error envelope"
        if "model" in event:
            c.report.data["differences"].append({"effectiveAssistantModel": event["model"]})
        used = used or "toolData" in event
        if "data" in event:
            assert isinstance(event["data"], str)
            text.append(event["data"])
    assert "".join(text).strip(), "Assistant returned no visible answer"
    assert used, "Assistant did not consult the run-owned knowledge base"
    assert "alice" in "".join(text).lower(), "Assistant missed the known owner fact"


class Mcp:
    """One MCP session against the knowledge-base endpoint, for a workspace or without one."""

    def __init__(self, c, workspace=None):
        self.c, self.params, self.headers, self.id = c, {"workspace": workspace} if workspace else None, {}, 0
        version = "2025-03-26"
        response, _ = self.send("initialize", {"protocolVersion": version, "capabilities": {},
                                               "clientInfo": {"name": "twill-test", "version": "1.0.0"}})
        self.headers = {"Mcp-Session-Id": response.headers["Mcp-Session-Id"], "Mcp-Protocol-Version": version}
        self.post({"jsonrpc": "2.0", "method": "notifications/initialized"}, expected=(202,))

    def post(self, message, **kwargs):
        return self.c.api.call("mcpJsonRpc", params=self.params, json_body=message,
                               headers={"Accept": "application/json, text/event-stream", **self.headers}, **kwargs)

    def send(self, method, params):
        self.id += 1
        response = self.post({"jsonrpc": "2.0", "id": self.id, "method": method, "params": params})
        text = response.content.decode("utf-8")
        if response.headers.get("Content-Type", "").startswith("text/event-stream"):
            text = next(line[5:] for line in text.splitlines() if line.startswith("data:") and '"id"' in line)
        message = json.loads(text)
        assert "result" in message, method + ": MCP returned a protocol error"
        return response, message["result"]

    def tool(self, name, **arguments):
        """The JSON payload of a tool call, checked to be the same as text and as structured content."""
        _, result = self.send("tools/call", {"name": name, "arguments": arguments})
        payload = json.loads(result["content"][0]["text"])
        assert result["structuredContent"] == payload, name + ": text and structured content differ"
        return payload

    def descriptions(self):
        _, result = self.send("tools/list", {})
        return {tool["name"]: tool["description"] for tool in result["tools"]}


def mcp_item_links(c):
    """Results with items carry the prefix that turns an item's uri into a link to its page."""
    challenge = c.api.call("mcpJsonRpc", actor=None, json_body={"jsonrpc": "2.0", "id": 1, "method": "ping"},
                           expected=(401,)).headers["WWW-Authenticate"]
    metadata = re.search(r'resource_metadata="([^"]+)"', challenge)
    assert metadata, "The MCP endpoint names no public origin; check MCP_OAUTH_PUBLIC_ORIGIN"
    origin = urlsplit(metadata.group(1))
    prefix = f"{origin.scheme}://{origin.netloc}/w/{c.workspace}/resource?uri="

    mcp = Mcp(c, c.workspace)
    details = mcp.tool("knowledge_base_get_item_details", item_uris=[str(CEDAR)])
    assert [item["uri"] for item in details["items"]] == [str(CEDAR)]
    assert details.get("itemLinkPrefix") == prefix, "Item details carry no or a wrong itemLinkPrefix"
    assert json.dumps(details).count("/resource?uri=") == 1, "The link prefix is repeated in the result"
    assert "itemLinkPrefix" not in mcp.tool("get_current_datetime")
    assert "itemLinkPrefix" not in mcp.tool("knowledge_base_get_item_details", item_uris=[])

    item_tools = {"knowledge_base_open_topics_overview", "knowledge_base_get_items",
                  "knowledge_base_get_item_details", "knowledge_base_get_strategy_context"}
    descriptions = mcp.descriptions()
    assert ({name for name, text in descriptions.items() if "itemLinkPrefix" in text}
            == item_tools & descriptions.keys()), "Not exactly the tools that return items explain the link"

    # Without a workspace there is no item page to link to.
    unscoped = Mcp(c)
    assert "itemLinkPrefix" not in unscoped.tool("knowledge_base_get_item_details", item_uris=[str(CEDAR)])
    assert not [name for name, text in unscoped.descriptions().items() if "itemLinkPrefix" in text]


def scenarios():
    """Stable selectors. Cleanup runs unconditionally outside this dependency graph."""
    return [
        Scenario("setup.accounts", accounts, operations=("register", "login", "getCurrentUser")),
        Scenario("setup.workspace", workspace, ("setup.accounts",), ("createWorkspace", "putWorkspaceSettings", "deleteWorkspace")),
        Scenario("auth.profile", profile, ("setup.accounts",), ("updateCurrentUser", "getUserSettings", "putUserSettings", "logout")),
        Scenario("workspace.settings", workspace_settings, ("setup.workspace",), ("getWorkspaces", "getWorkspace", "renameWorkspace", "getWorkspaceSettings", "getWorkspaceGraphs")),
        Scenario("workspace.ownership", ownership, ("setup.workspace",), ("addWorkspaceSecondaryOwner", "getWorkspaceSecondaryOwners", "removeWorkspaceSecondaryOwner", "transferWorkspaceOwnership")),
        Scenario("teams.members", teams, ("setup.workspace",), ("createTeam", "getTeams", "getTeam", "renameTeam", "addTeamMembers", "getTeamMembers")),
        Scenario("folders.nested", folders, ("setup.workspace",), ("createFolder", "getFolders", "getFolder", "updateFolder")),
        Scenario("graph.rdf", rdf, ("setup.workspace",), ("createGraph", "insertGraphData", "getGraphData", "deleteGraph")),
        Scenario("graph.metadata", metadata, ("graph.rdf",), ("getGraphs", "getWorkspaceGraphs", "getGraph", "updateGraph", "getGraphViewers", "getGraphFolders")),
        Scenario("folders.assignments", assignments, ("folders.nested", "teams.members", "graph.rdf"), ("addGraphToFolder", "getFolderGraphs", "addTeamToFolder", "getFolderTeams", "removeTeamFromFolder", "removeGraphFromFolder")),
        Scenario("folders.removal", delete_teams_folders, ("folders.assignments",), ("removeTeamMember", "deleteTeam", "deleteFolder")),
        Scenario("resources.lookup", resources, ("graph.rdf",), ("describeResourcesGet", "describeResourcesPost", "fulltextResources", "relatedResources", "directPaths")),
        Scenario("files.roundtrip", files, ("graph.rdf",), ("uploadGraphFile", "getGraphFiles", "downloadGraphFile", "headGraphFile")),
        Scenario("files.headers", file_headers, ("setup.workspace",),
                 ("createGraph", "uploadGraphFile", "downloadGraphFile", "headGraphFile", "deleteGraph")),
        Scenario("chat.persistence", chat, ("files.roundtrip",), ("getGraphChatSessions", "createGraphChatSession", "getGraphChatSession", "deleteGraphChatSession", "getGraphChatQas", "addGraphChatQa", "removeGraphChatQa", "addGraphChatAttachments", "removeGraphChatAttachment")),
        Scenario("files.optimization", optimize, ("files.roundtrip",), ("optimizeFileToPdf", "getOptimizedPdfFiles")),
        Scenario("files.byte-limit", optimize_bytes, ("files.roundtrip",), ("optimizeFileToPdf",)),
        Scenario("files.compression", compression, ("files.optimization",), ("compressFile", "getCompressedFile")),
        Scenario("files.invalidation", invalidate, ("files.compression", "chat.persistence"), ("deleteCompressedFile", "deleteOptimizedPdfFiles", "deleteGraphFile")),
        *[Scenario("ingestion." + kind, lambda c, kind=kind: ingest(c, kind), ("setup.workspace",),
                   ("ingestDocument", "listMappingTasks", "getMappingResult", "deleteMappingTasks")
                   + (("createGraphFromFile",) if kind != "text" else ()))
          for kind in ("text", "pdf-default", "pdf-compression", "office")],
        Scenario("ingestion.validation", ingestion_validation, ("setup.workspace",)),
        Scenario("ingestion.date", dates, ("setup.accounts",), ("inferDocumentDate",)),
        Scenario("ml.text", text_ml, ("graph.rdf",), ("createGraphFromText", "createGraphStatus", "similarResourcesFromText")),
        Scenario("chat.assistant", assistant, ("graph.rdf",), ("streamClaudeWithTools",)),
        Scenario("mcp.item-links", mcp_item_links, ("graph.rdf",), ("mcpJsonRpc",)),
    ]
