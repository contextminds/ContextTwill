"""Check synthetic public fixtures without services or model calls."""

from io import BytesIO
from pathlib import Path
from zipfile import ZipFile
import xml.etree.ElementTree as ET

from rdflib import Graph

from twill_test import documents


def test_numbered_pages_and_expected_overlap_inputs():
    content = documents.pdf(5)
    assert documents.page_markers(content) == [[str(i)] for i in range(1, 6)]
    assert len(content) < 100 * 1024
    assert documents.page_markers(documents.pdf(4)) == [["1"], ["2"], ["3"], ["4"]]


def test_byte_bound_fixture_is_small_but_not_a_repeated_compressible_blob():
    from pypdf import PdfReader, PdfWriter
    content = documents.pdf(3, size_bound=True)
    sizes = []
    for page in PdfReader(BytesIO(content)).pages:
        target = BytesIO()
        writer = PdfWriter()
        writer.add_page(page)
        writer.write(target)
        sizes.append(len(target.getvalue()))
    assert len(content) > max(sizes) + 8192
    assert len(content) < 2 * 1024 * 1024
    assert documents.page_markers(content) == [["1"], ["2"], ["3"]]


def test_docx_is_a_valid_minimal_package_and_contains_the_public_facts():
    with ZipFile(BytesIO(documents.docx())) as package:
        for name in ("[Content_Types].xml", "_rels/.rels", "word/document.xml"):
            ET.fromstring(package.read(name))
        content = package.read("word/document.xml").decode()
        assert "Alice Redwood" in content and "42000" in content


def test_reviewed_rdf_inputs_parse_and_contain_public_known_labels():
    root = Path(__file__).resolve().parents[1] / "fixtures"
    for name, label in (("data.ttl", "Les"), ("data2.ttl", "ahoj1"), ("test2.ttl", "A"), ("test3.ttl", "C")):
        graph = Graph().parse(root / name, format="turtle")
        assert any(str(value) == label for _, _, value in graph)
