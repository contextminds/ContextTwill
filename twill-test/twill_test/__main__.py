"""One-shot acceptance entry point. --list and selection validation are offline."""

import argparse
import importlib.metadata
import os
from pathlib import Path
import sys
import uuid

import pytest

from .context import Context
from .contracts import Contracts, EMAIL_EXCLUSIONS
from .engine import Outcome, Plugin, Redactor, Report, select
from .scenarios import scenarios


def main(argv=None):
    parser = argparse.ArgumentParser(description="Twill acceptance tests against an existing stack")
    parser.add_argument("--list", action="store_true", help="List stable test IDs and prerequisites without HTTP calls")
    parser.add_argument("--test", action="append", default=[], metavar="ID", help="Select a test and its prerequisites; repeatable")
    parser.add_argument("--reports", default="/reports", help="Persistent report root")
    parser.add_argument("--self-test", action="store_true", help="Run hermetic harness tests; no services or secrets needed")
    args = parser.parse_args(argv)
    root = Path(__file__).resolve().parent.parent
    if args.self_test:
        return int(pytest.main([str(root / "tests"), "-q", "-p", "no:cacheprovider"]))
    all_scenarios = scenarios()
    try:
        plan = select(all_scenarios, args.test)
    except ValueError as error:
        print(str(error), file=sys.stderr)
        print("Available IDs: " + ", ".join(s.id for s in all_scenarios), file=sys.stderr)
        return 2
    if args.list:
        for scenario in plan:
            print(scenario.id + "  requires: " + (", ".join(scenario.requires) or "none"))
        return 0
    secret = os.environ.get("BACKEND_SLA_SECRET_KEY", "")
    if not secret:
        print("Missing BACKEND_SLA_SECRET_KEY for run-owned account cleanup", file=sys.stderr)
        return 2
    redactor = Redactor()
    redactor.add(secret)
    try:
        contracts = Contracts(root / "contracts")
        report = Report(args.reports, uuid.uuid4().hex, [s.id for s in plan], args.test, redactor)
        context = Context(url=os.environ.get("TWILL_URL", "http://twill-apache"),
            backend=os.environ.get("BACKEND_URL", "http://twill-api:8801/api"), secret=secret,
            root=root, report=report, contracts=contracts,
            model_family=os.environ.get("BEDROCK_MODEL_FAMILY", "claude"),
            master_key=os.environ.get("PROTECTED_OPERATIONS_MASTER_KEY", ""))
    except Exception as error:
        print(redactor.clean(f"Configuration error: {type(error).__name__}: {error}"), file=sys.stderr)
        return 2
    report.data["libraries"] = {name: importlib.metadata.version(name) for name in
                                ("pytest", "requests", "PyYAML", "jsonschema", "rdflib", "reportlab", "pypdf")}
    report.data["differences"].append("Existing PHP optimization timeout fallback remains 120 seconds")
    selected_ids = [s.id for s in plan]
    report.data["coverage"] = contracts.inventory(all_scenarios, selected_ids if args.test else [], context.observed)
    for operation in sorted(EMAIL_EXCLUSIONS):
        report.result(Outcome("excluded." + operation, "EXCLUDED", message="Email-code dependency"))
    report.log("run-start", selected=selected_ids, reports=str(report.directory),
               modelFamily=context.model_family, requestedModel=context.llm_model)
    report.start_heartbeat()
    code = 1
    try:
        # Disable third-party plugin autoload and environment-injected pytest options.
        os.environ["PYTEST_DISABLE_PLUGIN_AUTOLOAD"] = "1"
        os.environ.pop("PYTEST_ADDOPTS", None)
        code = int(pytest.main([str(root / "twill_test" / "scenarios.py"), "-q", "-s", "--tb=no",
                               "--no-header", "-p", "no:cacheprovider"], plugins=[Plugin(context, plan)]))
    finally:
        try:
            context.finalize()
        except Exception as error:
            report.result(Outcome("cleanup", "FAIL", message=redactor.clean(str(error))))
        report.data["coverage"] = contracts.inventory(all_scenarios, selected_ids if args.test else [], context.observed)
        missing = [x["operation"] for x in report.data["coverage"]
                   if x["required"] and (x["unassigned"] or not x["observed"])]
        report.result(Outcome("coverage", "FAIL" if missing else "PASS",
                              message="Missing positive operation coverage: " + ", ".join(missing) if missing else ""))
        report.data["complete"] = True
        report.save()
        report.stop_heartbeat()
        context.api.session.close()
    failed = any(r.status in ("FAIL", "BLOCKED") for r in report.outcomes.values())
    report.log("run-finished", successful=not failed and code == 0, reports=str(report.directory))
    return 1 if failed or code != 0 else 0


if __name__ == "__main__":
    sys.exit(main())
