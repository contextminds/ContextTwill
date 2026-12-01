import os
import re
import shutil
import subprocess
import uuid
from pathlib import Path, PurePosixPath

from .config import CONFIG
from .errors import LibreOfficeError, ValidationError
from .pdf_splitter import get_pdf_page_count, split_pdf
from shared.s3_storage import S3Storage

PDF_EXTENSION = ".pdf"
ENTRY_NAME_PATTERN = re.compile(
    r"^(?:[^/]+/)*[a-z0-9]+\.(?P<extension>doc|docx|ppt|pptx|xls|xlsx|pdf)$",
    re.ASCII | re.IGNORECASE,
)


def convert_s3_document(
    bucket_name: str,
    entry_name: str,
    max_doc_size: int | str,
    max_pages: int | str,
    overlapping_pages: int | str = 0,
) -> list[str]:
    """Convert one S3 document and upload one or more bounded PDF outputs."""
    max_size_bytes = parse_max_doc_size(max_doc_size)
    max_page_count = parse_max_pages(max_pages)
    overlap_page_count = parse_overlapping_pages(overlapping_pages)
    extension = validate_entry_name(entry_name)

    request_id = uuid.uuid4().hex
    work_dir = Path(CONFIG.work_dir) / request_id
    input_dir = work_dir / "input"
    output_dir = work_dir / "output"
    split_dir = work_dir / "split"

    try:
        source_path = input_dir / f"source{extension}"
        storage = S3Storage()
        storage.download_file(bucket_name, entry_name, source_path)

        base_output_key = build_pdf_output_key(entry_name)
        pdf_path = source_path if extension == PDF_EXTENSION else convert_to_pdf(source_path, output_dir)
        page_count = get_pdf_page_count(pdf_path)

        if pdf_path.stat().st_size <= max_size_bytes and page_count <= max_page_count:
            storage.upload_file(bucket_name, base_output_key, pdf_path)
            return [base_output_key]

        base_name = PurePosixPath(build_optimized_output_stem(entry_name)).name
        split_paths = split_pdf(
            pdf_path,
            split_dir,
            max_size_bytes,
            max_page_count,
            base_name,
            page_count,
            overlap_page_count,
        )
        output_keys = build_split_output_keys(entry_name, len(split_paths))

        for output_key, split_path in zip(output_keys, split_paths, strict=True):
            storage.upload_file(bucket_name, output_key, split_path)

        return output_keys
    finally:
        # A request-scoped directory prevents concurrent Lambda invocations from
        # sharing temporary files and gives every exit path one cleanup point.
        shutil.rmtree(work_dir, ignore_errors=True)


def validate_entry_name(entry_name: str) -> str:
    """Validate the supported S3-key syntax and return its normalized extension."""
    match = ENTRY_NAME_PATTERN.fullmatch(entry_name)
    if match is None:
        raise ValidationError(
            "entryName must have non-empty folder segments and an ASCII alphanumeric filename "
            "with one of these extensions: doc, docx, ppt, pptx, xls, xlsx, pdf."
        )

    return f".{match.group('extension').lower()}"


def parse_max_doc_size(value: int | str) -> int:
    """Parse the strict positive byte limit used for every PDF output."""
    size = _parse_strict_integer(value, "maxDocSize", "bytes")
    if size <= 0:
        raise ValidationError("maxDocSize must be greater than zero.")
    return size


def parse_max_pages(value: int | str) -> int:
    """Parse the strict positive page limit used for every PDF output."""
    page_count = _parse_strict_integer(value, "maxPages", "pages")
    if page_count <= 0:
        raise ValidationError("maxPages must be greater than zero.")
    return page_count


def parse_overlapping_pages(value: int | str) -> int:
    """Parse the strict non-negative overlap requested between adjacent parts."""
    page_count = _parse_strict_integer(value, "overlappingPages", "pages")
    if page_count < 0:
        raise ValidationError("overlappingPages must be greater than or equal to zero.")
    return page_count


def _parse_strict_integer(value: int | str, parameter_name: str, unit: str) -> int:
    """Accept only JSON integers or non-empty ASCII decimal strings."""
    if isinstance(value, bool):
        raise ValidationError(f"{parameter_name} must be an integer number of {unit}.")

    if isinstance(value, int):
        return value

    if isinstance(value, str) and value and value.isascii() and value.isdecimal():
        try:
            return int(value)
        except ValueError as exc:
            raise ValidationError(f"{parameter_name} must be an integer number of {unit}.") from exc

    raise ValidationError(f"{parameter_name} must be an integer number of {unit}.")


def build_pdf_output_key(entry_name: str) -> str:
    """Build the S3 key for a processed PDF that does not need splitting."""
    return f"{build_optimized_output_stem(entry_name)}.pdf"


def build_split_output_keys(entry_name: str, count: int) -> list[str]:
    """Build ordered one-based S3 keys for split PDF parts."""
    output_stem = build_optimized_output_stem(entry_name)
    return [f"{output_stem}.{index}.pdf" for index in range(1, count + 1)]


def build_optimized_output_stem(entry_name: str) -> str:
    """Replace the source extension with the common optimized-output stem."""
    path = PurePosixPath(entry_name)
    return f"{path.with_suffix('')}.optimized"


def convert_to_pdf(source_path: Path, output_dir: Path) -> Path:
    """Convert one supported Office document to PDF with isolated LibreOffice state."""
    output_dir.mkdir(parents=True, exist_ok=True)
    profile_dir = output_dir / "lo-profile"

    env = os.environ.copy()
    env["HOME"] = str(output_dir)

    command = [
        "libreoffice",
        "--headless",
        "--invisible",
        "--nologo",
        "--nodefault",
        "--nofirststartwizard",
        f"-env:UserInstallation=file://{profile_dir.as_posix()}",
        "--convert-to",
        "pdf",
        "--outdir",
        str(output_dir),
        str(source_path),
    ]

    result = subprocess.run(
        command,
        capture_output=True,
        env=env,
        text=True,
        timeout=CONFIG.libreoffice_timeout_seconds,
        check=False,
    )

    if result.returncode != 0:
        raise LibreOfficeError(
            f"LibreOffice conversion failed with exit code {result.returncode}: {result.stderr or result.stdout}"
        )

    pdf_candidates = [path for path in output_dir.glob("*.pdf") if path.is_file()]
    if not pdf_candidates:
        raise LibreOfficeError("LibreOffice did not create a PDF file.")

    return max(pdf_candidates, key=lambda path: path.stat().st_mtime)
