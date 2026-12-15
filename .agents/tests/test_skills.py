"""Structure and template checks for the deployment skills.

Run from the repository root: uvx --with pyyaml pytest .agents/tests -q
"""

from pathlib import Path
import re

import pytest
import yaml

ROOT = Path(__file__).resolve().parents[2]


def skill_dirs():
    """Every deployment skill, plus the assistant skill for end users' apps."""
    return sorted(p for p in (ROOT / ".agents/skills").glob("*/")) + [ROOT / "skills/twill-assistant-tools"]


def frontmatter(path):
    return yaml.safe_load(path.read_text().split("---\n", 2)[1])


@pytest.mark.parametrize("d", skill_dirs(), ids=lambda d: d.name)
def test_frontmatter_and_size(d):
    meta = frontmatter(d / "SKILL.md")
    assert meta["name"] == d.name
    assert 0 < len(meta["description"]) <= 1024
    assert len((d / "SKILL.md").read_text().splitlines()) < 300


@pytest.mark.parametrize("d", skill_dirs(), ids=lambda d: d.name)
def test_linked_files_exist(d):
    for md in d.rglob("*.md"):
        for target in re.findall(r"\]\((?!https?:|#|mailto:)([^)#]+)", md.read_text()):
            assert (md.parent / target).exists(), f"{md}: {target}"


def test_assistant_skill_matches_current_overview_limits():
    text = (ROOT / "skills/twill-assistant-tools/SKILL.md").read_text()
    assert "at most 100 items per call" not in text
    assert "up to 500 with `limit`" in text and 'itemView: "lean"' in text
