"""Generate tiny public documents and inspect actual PDF page content."""

from io import BytesIO
import random
import re
from xml.sax.saxutils import escape
from zipfile import ZIP_DEFLATED, ZipFile

from pypdf import PdfReader
from reportlab.pdfgen import canvas


FACTS = ["Project Cedar is owned by Alice Redwood.",
         "Project Cedar has an approved budget of 42000 euros.",
         "The Cedar launch date is 2030-06-15.",
         "The Cedar team meets in the Azure room.",
         "Cedar status reports are delivered every Friday."]


def pdf(pages=4, size_bound=False):
    output = BytesIO()
    document = canvas.Canvas(output, pagesize=(595, 842), pageCompression=1, invariant=1)
    generator = random.Random(14327)
    for index in range(pages):
        document.setFont("Helvetica", 14)
        document.drawString(45, 790, f"Twill acceptance document - PAGE_MARKER_{index + 1}")
        document.setFont("Helvetica", 11)
        document.drawString(45, 755, "Document date: 2030-01-20")
        document.drawString(45, 725, FACTS[index])
        if size_bound:
            # Independent, incompressible vector content makes a modest byte
            # threshold meaningful while each page remains readable.
            for _ in range(1800):
                x, y = generator.uniform(45, 550), generator.uniform(50, 650)
                document.circle(x, y, generator.uniform(.1, .8), stroke=1, fill=0)
        document.showPage()
    document.save()
    return output.getvalue()


def page_markers(content):
    return [re.findall(r"PAGE_MARKER_(\d+)", p.extract_text() or "") for p in PdfReader(BytesIO(content)).pages]


def assert_pdf(content, expected, max_bytes):
    assert len(content) <= max_bytes, "Optimized PDF exceeds the requested byte ceiling"
    markers = page_markers(content)
    assert markers == [[str(i)] for i in expected], f"Unexpected PDF page coverage: {markers}"


def text():
    return ("# Cedar project minutes\nDocument date: 2030-01-20\n\n" + "\n".join(FACTS[:4])).encode()


def docx():
    output = BytesIO()
    body = "".join("<w:p><w:r><w:t>" + escape(line) + "</w:t></w:r></w:p>"
                   for line in text().decode().splitlines())
    with ZipFile(output, "w", ZIP_DEFLATED) as package:
        package.writestr("[Content_Types].xml", '<?xml version="1.0"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>')
        package.writestr("_rels/.rels", '<?xml version="1.0"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>')
        package.writestr("word/document.xml", '<?xml version="1.0"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>' + body + '<w:sectPr/></w:body></w:document>')
    return output.getvalue()
