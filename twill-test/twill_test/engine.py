"""Explicit dependency execution and durable, credential-free diagnostics."""

from dataclasses import asdict, dataclass, field
import json
from pathlib import Path
import re
import threading
import time
import xml.etree.ElementTree as ET

import pytest


@dataclass
class Scenario:
    id: str
    run: object
    requires: tuple = ()
    operations: tuple = ()


@dataclass
class Outcome:
    id: str
    status: str
    seconds: float = 0
    message: str = ""
    causes: list = field(default_factory=list)


class Redactor:
    def __init__(self):
        self.secrets = set()

    def add(self, value):
        if value:
            self.secrets.add(str(value))

    def clean(self, value):
        if isinstance(value, dict):
            return {str(k): "[redacted]" if re.search(r"token|password|authorization|secret|credential|api.?key|access.?key", str(k), re.I)
                    else self.clean(v) for k, v in value.items()}
        if isinstance(value, (tuple, list)):
            return [self.clean(v) for v in value]
        if not isinstance(value, str):
            return value
        value = re.sub(r"[\x00-\x08\x0b\x0c\x0e-\x1f]", "", value)
        value = re.sub(r"(/api/user/)[^/\s]+/", r"\1[redacted]/", value)
        value = re.sub(r"Bearer\s+[^\s\"']+", "Bearer [redacted]", value, flags=re.I)
        for secret in sorted(self.secrets, key=len, reverse=True):
            value = value.replace(secret, "[redacted]")
        return value


def select(scenarios, requested):
    """Resolve and validate a deterministic dependency union before any writes."""
    by_id = {s.id: s for s in scenarios}
    if len(by_id) != len(scenarios):
        raise ValueError("Duplicate scenario ID")
    unknown = set(requested) - by_id.keys()
    if unknown:
        raise ValueError("Unknown test IDs: " + ", ".join(sorted(unknown)))
    selected, visiting = set(), set()

    def visit(id):
        if id in selected:
            return
        if id in visiting:
            raise ValueError("Dependency cycle: " + id)
        if id not in by_id:
            raise ValueError("Missing prerequisite: " + id)
        visiting.add(id)
        for dep in by_id[id].requires:
            visit(dep)
        visiting.remove(id)
        selected.add(id)

    for s in scenarios:
        if not requested or s.id in requested:
            visit(s.id)
    ordered = []
    while len(ordered) < len(selected):
        ready = [s for s in scenarios if s.id in selected and s not in ordered
                 and all(d in {x.id for x in ordered} for d in s.requires)]
        if not ready:
            raise ValueError("Unresolvable dependencies")
        ordered.extend(ready)
    return ordered


class Report:
    def __init__(self, directory, run_id, selected, requested, redactor):
        self.directory = Path(directory) / run_id
        self.directory.mkdir(parents=True, exist_ok=False)
        self.redactor = redactor
        self.phase = "initializing"
        self._log_lock = threading.Lock()
        self._stop_heartbeat = threading.Event()
        self._heartbeat = None
        self.data = {"runId": run_id, "selected": selected, "requested": requested,
                     "prerequisites": [x for x in selected if requested and x not in requested],
                     "results": [], "coverage": [], "cleanup": [], "differences": [],
                     "complete": False}
        self.outcomes = {}

    def log(self, event, **data):
        record = self.redactor.clean({"time": time.time(), "event": event, **data})
        line = json.dumps(record, ensure_ascii=False)
        with self._log_lock:
            print(line, flush=True)
            with (self.directory / "events.jsonl").open("a", encoding="utf-8") as stream:
                stream.write(line + "\n")

    def start_heartbeat(self):
        """Keep progress visible even while a bounded HTTP read is waiting."""
        started = time.monotonic()

        def heartbeat():
            while not self._stop_heartbeat.wait(30):
                self.log("heartbeat", phase=self.phase, elapsedSeconds=round(time.monotonic() - started))

        self._heartbeat = threading.Thread(target=heartbeat, daemon=True)
        self._heartbeat.start()

    def stop_heartbeat(self):
        self._stop_heartbeat.set()
        if self._heartbeat:
            self._heartbeat.join(timeout=1)

    def result(self, result):
        result.message = self.redactor.clean(result.message)
        self.outcomes[result.id] = result
        self.data["results"] = [asdict(x) for x in self.outcomes.values()]
        self.log(result.status, test=result.id, message=result.message)
        self.save()

    def save(self):
        clean = self.redactor.clean(self.data)
        target = self.directory / "report.json"
        temporary = target.with_suffix(".tmp")
        temporary.write_text(json.dumps(clean, indent=2, ensure_ascii=False), encoding="utf-8")
        temporary.replace(target)
        suite = ET.Element("testsuite", name="twill", tests=str(len(self.outcomes)))
        failures = skips = 0
        for result in self.outcomes.values():
            case = ET.SubElement(suite, "testcase", name=result.id, time=str(result.seconds))
            if result.status in ("FAIL", "BLOCKED"):
                failures += 1
                ET.SubElement(case, "failure", type=result.status).text = result.message
            elif result.status == "EXCLUDED":
                skips += 1
                ET.SubElement(case, "skipped").text = result.message
        suite.set("failures", str(failures))
        suite.set("skipped", str(skips))
        ET.ElementTree(suite).write(self.directory / "junit.xml", encoding="utf-8", xml_declaration=True)


def execute(scenario, context):
    """Do not call a blocked operation; preserve its original failed ancestor."""
    started = time.monotonic()
    context.report.phase = scenario.id
    causes = []
    for dep in scenario.requires:
        prior = context.report.outcomes[dep]
        if prior.status != "PASS":
            causes.extend(prior.causes or [dep])
    if causes:
        result = Outcome(scenario.id, "BLOCKED", message="Blocked by " + ", ".join(sorted(set(causes))), causes=causes)
    else:
        try:
            scenario.run(context)
            result = Outcome(scenario.id, "PASS")
        except Exception as error:
            detail = str(error) or "Assertion failed after " + getattr(context, "last_operation", scenario.id)
            result = Outcome(scenario.id, "FAIL", message=f"{type(error).__name__}: {detail}", causes=[scenario.id])
    result.seconds = round(time.monotonic() - started, 3)
    context.report.result(result)
    return result


class ScenarioItem(pytest.Item):
    def __init__(self, *args, scenario, context, **kwargs):
        super().__init__(*args, **kwargs)
        self.scenario, self.context = scenario, context

    def runtest(self):
        result = execute(self.scenario, self.context)
        if result.status != "PASS":
            raise AssertionError(result.message)

    def repr_failure(self, excinfo, style=None):
        return self.context.report.outcomes[self.scenario.id].message

    def reportinfo(self):
        return self.path, 0, self.scenario.id


class ScenarioFile(pytest.File):
    def collect(self):
        for scenario in self.config.twill_plan:
            yield ScenarioItem.from_parent(self, name=scenario.id, scenario=scenario,
                                           context=self.config.twill_context)


class Plugin:
    def __init__(self, context, plan):
        self.context, self.plan = context, plan

    def pytest_configure(self, config):
        config.twill_context, config.twill_plan = self.context, self.plan

    def pytest_collect_file(self, file_path, parent):
        if file_path.name == "scenarios.py":
            return ScenarioFile.from_parent(parent, path=file_path)
