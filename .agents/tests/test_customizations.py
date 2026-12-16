"""Checks of the bundled types in customizations/ and the files that must agree with them.

Run from the repository root: uvx --with pyyaml --with jsonschema pytest .agents/tests -q
"""

import json
from pathlib import Path
import re
import subprocess
import sys

import pytest

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "customizations"
STARTUP_SCRIPTS = [ROOT / "twill-ml/apply-customizations.sh", ROOT / "twill-apache/lifecycle/apply-customizations.sh"]


def type_dirs():
    return sorted(p for p in SOURCE.iterdir() if p.is_dir())


def test_startup_scripts_are_identical():
    ml, apache = (script.read_bytes() for script in STARTUP_SCRIPTS)
    assert ml == apache


@pytest.mark.parametrize("script", STARTUP_SCRIPTS, ids=lambda p: str(p.relative_to(ROOT)))
def test_startup_lists_every_type(script):
    listed = re.search(r"^readonly -a bundled_types=\((.*)\)$", script.read_text(), re.M).group(1).split()
    assert sorted(listed) == [d.name for d in type_dirs()]


@pytest.mark.parametrize("d", type_dirs(), ids=lambda d: d.name)
def test_type_is_complete(d):
    assert json.loads((d / "customization.json").read_text())["model"]["typeId"] == d.name
    assert list((d / "prompts").glob("*.txt"))
    # A type whose AI tasks are only for users has a persona and no skills.
    assert (d / "skills/system-prompt.txt").is_file()


def test_default_prompts_belong_to_no_type():
    """A missing prompt falls back to these files, so the folder of a type doesn't belong here."""
    prompts = ROOT / "twill-ml/prompts"
    assert list(prompts.glob("*.txt"))
    assert [p.name for p in prompts.iterdir() if p.is_dir()] == []


def test_validator_accepts_every_type():
    script = ROOT / "twill-apache/lifecycle/validate-customization.py"
    result = subprocess.run([sys.executable, script, SOURCE], capture_output=True, text=True)
    assert result.returncode == 0, result.stdout + result.stderr
