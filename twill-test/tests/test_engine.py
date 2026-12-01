"""Hermetic dependency/report checks. Execution is a manual operator action."""

import json
from types import SimpleNamespace
import xml.etree.ElementTree as ET

import pytest

from twill_test.engine import Outcome, Redactor, Report, Scenario, execute, select
from twill_test.scenarios import scenarios


def test_selection_unions_prerequisites_once_and_rejects_unknown_before_calls():
    calls = []
    plan = [Scenario("setup", lambda c: calls.append("setup")),
            Scenario("a", lambda c: calls.append("a"), ("setup",)),
            Scenario("b", lambda c: calls.append("b"), ("setup",)),
            Scenario("unrelated", lambda c: calls.append("unrelated"))]
    assert [s.id for s in select(plan, ["b", "a", "b"])] == ["setup", "a", "b"]
    with pytest.raises(ValueError, match="Unknown test IDs"):
        select(plan, ["missing"])
    assert calls == []
    with pytest.raises(ValueError, match="cycle"):
        select([Scenario("cycle", None, ("cycle",))], [])


def test_focused_pdf_does_not_include_unrelated_scenarios():
    assert [s.id for s in select(scenarios(), ["ingestion.pdf-compression"])] == [
        "setup.accounts", "setup.workspace", "ingestion.pdf-compression"]


def test_header_diagnostics_do_not_depend_on_the_failed_file_roundtrip():
    assert [s.id for s in select(scenarios(), ["files.headers"])] == [
        "setup.accounts", "setup.workspace", "files.headers"]


def test_failure_blocks_descendants_but_independent_branch_runs(tmp_path):
    report = Report(tmp_path, "run", ["a", "b", "c", "independent"], [], Redactor())
    context = SimpleNamespace(report=report)
    calls = []

    def fail(c):
        raise AssertionError("original failure")

    plan = [Scenario("a", fail), Scenario("b", lambda c: calls.append("b"), ("a",)),
            Scenario("c", lambda c: calls.append("c"), ("b",)),
            Scenario("independent", lambda c: calls.append("independent"))]
    for item in select(plan, []):
        execute(item, context)
    assert calls == ["independent"]
    assert report.outcomes["c"].causes == ["a"]
    assert report.outcomes["c"].status == "BLOCKED"
    report.result(Outcome("cleanup", "PASS"))
    assert report.outcomes["a"].status == "FAIL"
    junit = ET.parse(report.directory / "junit.xml")
    assert len(junit.findall(".//failure")) == 3
    assert junit.findall(".//skipped") == []


def test_reports_survive_objects_and_redact_nested_credentials(tmp_path):
    redactor = Redactor()
    redactor.add("private-key")
    report = Report(tmp_path, "durable", ["test"], ["test"], redactor)
    report.log("provider", password="private-password", nested={"token": "private-token"})
    report.result(Outcome("test", "FAIL", message="DELETE http://api/api/user/private-key/test@example.invalid Bearer private-token"))
    report.result(Outcome("email-flow", "EXCLUDED", message="Email code required"))
    directory = report.directory
    del report
    for path in directory.iterdir():
        text = path.read_text()
        assert "private-key" not in text and "private-password" not in text and "private-token" not in text
    assert json.loads((directory / "report.json").read_text())["results"][0]["status"] == "FAIL"
    assert ET.parse(directory / "junit.xml").find(".//skipped") is not None


def test_all_contract_operations_have_declared_coverage():
    from pathlib import Path
    from twill_test.contracts import Contracts, EMAIL_EXCLUSIONS, PHP_REQUIRED
    root = Path(__file__).resolve().parents[1]
    contracts = Contracts(root / "contracts")
    inventory = contracts.inventory(scenarios(), [], set())
    assert not [row for row in inventory if row["unassigned"]]
    assert {row["operation"] for row in inventory if row["classification"] == "excluded"} == EMAIL_EXCLUSIONS
    assert PHP_REQUIRED <= {row["operation"] for row in inventory}


def test_focused_inventory_requires_only_its_selected_obligations():
    from pathlib import Path
    from twill_test.contracts import Contracts
    chosen = [s.id for s in select(scenarios(), ["ingestion.pdf-compression"])]
    contracts = Contracts(Path(__file__).resolve().parents[1] / "contracts")
    rows = {r["operation"]: r for r in contracts.inventory(scenarios(), chosen, set())}
    assert rows["ingestDocument"]["required"]
    assert rows["createGraphFromFile"]["classification"] == "indirect"
    assert not rows["getGraphChatSessions"]["required"]
    assert not rows["createTeam"]["required"]
