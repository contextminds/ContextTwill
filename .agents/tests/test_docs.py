"""Link checks for the documentation and the OpenSpec specs.

Run from the repository root: uvx --with pyyaml pytest .agents/tests -q
"""

from pathlib import Path
import re
from urllib.parse import unquote

import pytest

ROOT = Path(__file__).resolve().parents[2]


def markdown_files():
    """Root documents, docs/ without the old design notes, and OpenSpec files."""
    docs = [p for p in (ROOT / "docs").rglob("*.md") if "superpowers" not in p.relative_to(ROOT).parts]
    return sorted([*ROOT.glob("*.md"), *docs, *(ROOT / "openspec").rglob("*.md")])


def without_fences(text):
    return re.sub(r"^ *(```+|~~~+).*?^ *\1[`~]* *$", "", text, flags=re.M | re.S)


def heading_slugs(text):
    """Anchors of a page's headings, the way GitHub builds them."""
    slugs, seen = set(), {}
    for heading in re.findall(r"^#{1,6} +(.+?) *#* *$", without_fences(text), re.M):
        heading = re.sub(r"\[([^\]]*)\]\([^)]*\)", r"\1", heading).lower()
        slug = re.sub(r"[^\w\- ]", "", heading).replace(" ", "-")
        count = seen[slug] = seen.get(slug, -1) + 1
        slugs.add(f"{slug}-{count}" if count else slug)
    return slugs


def broken_links(path):
    """Relative links in a Markdown file whose target file or heading doesn't exist."""
    text = re.sub(r"(`+).+?\1", "", without_fences(path.read_text()))
    broken = []
    for link in re.findall(r"\]\(<?([^)\s>]+)>?(?:\s+\"[^\"]*\")?\)", text):
        if re.match(r"[a-z][a-z0-9+.-]*:", link, re.I):
            continue
        name, _, anchor = unquote(link).partition("#")
        target = path.parent / name if name else path
        if not target.exists() or (anchor and target.suffix == ".md" and anchor not in heading_slugs(target.read_text())):
            broken.append(link)
    return broken


@pytest.mark.parametrize("path", markdown_files(), ids=lambda p: str(p.relative_to(ROOT)))
def test_relative_links_resolve(path):
    assert broken_links(path) == []


@pytest.fixture
def page(tmp_path):
    (tmp_path / "other.md").write_text(
        "# Title\n\n## KB Item (or just \"item\")\n\n## Same\n\n## Same\n\n## `code` & more_words\n\n```\n# not a heading\n```\n"
    )

    def write(text):
        path = tmp_path / "page.md"
        path.write_text(text)
        return path

    return write


@pytest.mark.parametrize("link", [
    "missing.md", "missing.md#title", "other.md#no-such-heading", "other.md#not-a-heading", "#nowhere", "other.md#same-2",
])
def test_broken_link_is_found(page, link):
    assert broken_links(page(f"# Page\n\nSee [x]({link}).\n")) == [link]


@pytest.mark.parametrize("link", [
    "other.md", "other.md#title", "other.md#kb-item-or-just-item", "other.md#same", "other.md#same-1",
    "other.md#code--more_words", "#page", "https://example.com/missing", "mailto:a@example.com", 'other.md "Title"', ".",
])
def test_working_link_is_accepted(page, link):
    assert broken_links(page(f"# Page\n\nSee [x]({link}).\n")) == []


def test_links_in_code_are_ignored(page):
    assert broken_links(page("# Page\n\n`[x](missing.md)`\n\n```md\n[x](missing.md)\n```\n\n  ~~~\n  [x](missing.md)\n  ~~~\n")) == []
