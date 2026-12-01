import math
import subprocess
from collections.abc import Iterable
from pathlib import Path
from tempfile import NamedTemporaryFile
from typing import NoReturn

from .errors import PdfSplitError

PageRange = tuple[int, int]


class _CandidatePool:
    """Create each candidate once and own its temporary file until selected."""

    def __init__(self, source_pdf: Path, output_dir: Path, max_size_bytes: int) -> None:
        self._source_pdf = source_pdf
        self._output_dir = output_dir
        self._max_size_bytes = max_size_bytes
        self._paths: dict[PageRange, Path] = {}

    def path(self, page_range: PageRange) -> Path:
        """Return a cached candidate, extracting it with qpdf on first use."""
        candidate_path = self._paths.get(page_range)
        if candidate_path is None:
            candidate_path = _write_candidate(self._source_pdf, page_range, self._output_dir)
            self._paths[page_range] = candidate_path
        return candidate_path

    def size(self, page_range: PageRange) -> int:
        """Return the measured byte size of a cached candidate."""
        return self.path(page_range).stat().st_size

    def fits(self, page_range: PageRange) -> bool:
        """Report whether an extracted candidate satisfies the size limit."""
        return self.size(page_range) <= self._max_size_bytes

    @property
    def max_size_bytes(self) -> int:
        """Expose the common limit used by range-search calculations."""
        return self._max_size_bytes

    def take(self, page_range: PageRange) -> Path:
        """Transfer the selected candidate out of this pool's cleanup ownership."""
        self.path(page_range)
        return self._paths.pop(page_range)

    def cleanup(self) -> None:
        """Delete all candidates that were measured but not selected."""
        _delete_paths(self._paths.values())
        self._paths.clear()


def split_pdf(
    source_pdf: Path,
    output_dir: Path,
    max_size_bytes: int,
    max_pages: int,
    base_name: str,
    page_count: int | None = None,
    overlapping_pages: int = 0,
) -> list[Path]:
    """Split a PDF into bounded parts, optionally repeating boundary pages."""
    if max_size_bytes <= 0:
        raise PdfSplitError("maxDocSize must be greater than zero.")
    if max_pages <= 0:
        raise PdfSplitError("maxPages must be greater than zero.")
    if overlapping_pages < 0:
        raise PdfSplitError("overlappingPages must be greater than or equal to zero.")

    page_count = get_pdf_page_count(source_pdf) if page_count is None else page_count
    if page_count <= 0:
        raise PdfSplitError("The converted PDF does not contain any pages.")

    output_dir.mkdir(parents=True, exist_ok=True)
    if overlapping_pages == 0:
        return _split_pdf_without_overlap(
            source_pdf,
            output_dir,
            max_size_bytes,
            max_pages,
            base_name,
            page_count,
        )

    return _split_pdf_with_overlap(
        source_pdf,
        output_dir,
        max_size_bytes,
        max_pages,
        overlapping_pages,
        base_name,
        page_count,
    )


def _split_pdf_without_overlap(
    source_pdf: Path,
    output_dir: Path,
    max_size_bytes: int,
    max_pages: int,
    base_name: str,
    page_count: int,
) -> list[Path]:
    """Preserve the original range-selection behavior for zero overlap."""
    initial_part_count = min(page_count, math.ceil(source_pdf.stat().st_size / max_size_bytes))
    target_pages_per_part = min(max_pages, math.ceil(page_count / initial_part_count))
    accepted_paths: list[Path] = []
    start_page = 0

    try:
        while start_page < page_count:
            end_page = min(start_page + target_pages_per_part - 1, page_count - 1)

            while True:
                page_range = (start_page, end_page)
                candidate_path = _write_candidate(source_pdf, page_range, output_dir)
                candidate_size = candidate_path.stat().st_size

                if candidate_size <= max_size_bytes:
                    accepted_paths.append(candidate_path)
                    start_page = end_page + 1
                    break

                candidate_path.unlink(missing_ok=True)

                if start_page == end_page:
                    _raise_oversized_page(start_page, candidate_size, max_size_bytes)

                end_page = _estimate_reduced_range(page_range, candidate_size, max_size_bytes)[1]

        return _rename_parts(accepted_paths, output_dir, base_name)
    except Exception:
        _delete_paths(accepted_paths)
        raise


def _split_pdf_with_overlap(
    source_pdf: Path,
    output_dir: Path,
    max_size_bytes: int,
    max_pages: int,
    overlapping_pages: int,
    base_name: str,
    page_count: int,
) -> list[Path]:
    """Split while tracking coverage separately from each overlapping range."""
    accepted_paths: list[Path] = []
    next_uncovered_page = 0
    previous_range: PageRange | None = None

    try:
        while next_uncovered_page < page_count:
            # The output may start before this cursor, but accepting it must move
            # the cursor forward so an overlap-only part can never be emitted.
            requested_overlap = _get_effective_overlap(
                overlapping_pages,
                previous_range,
                max_pages,
                next_uncovered_page,
            )
            candidates = _CandidatePool(source_pdf, output_dir, max_size_bytes)

            try:
                accepted_range = _select_overlapping_range(
                    candidates,
                    max_pages,
                    page_count,
                    next_uncovered_page,
                    requested_overlap,
                )
                accepted_paths.append(candidates.take(accepted_range))
                previous_range = accepted_range
                next_uncovered_page = accepted_range[1] + 1
            finally:
                candidates.cleanup()

        return _rename_parts(accepted_paths, output_dir, base_name)
    except Exception:
        _delete_paths(accepted_paths)
        raise


def _get_effective_overlap(
    overlapping_pages: int,
    previous_range: PageRange | None,
    max_pages: int,
    next_uncovered_page: int,
) -> int:
    """Cap overlap so the next part always has room for one uncovered page."""
    previous_page_count = (
        0 if previous_range is None else previous_range[1] - previous_range[0] + 1
    )
    return min(overlapping_pages, previous_page_count, max_pages - 1, next_uncovered_page)


def _select_overlapping_range(
    candidates: _CandidatePool,
    max_pages: int,
    page_count: int,
    next_uncovered_page: int,
    requested_overlap: int,
) -> PageRange:
    """Prefer full overlap, then select the largest fitting end page found."""
    overlap = requested_overlap
    start_page = next_uncovered_page - overlap
    maximum_range = _maximum_page_range(start_page, max_pages, page_count)

    # Most chunks fit this optimistic probe and need no further search.
    if candidates.fits(maximum_range):
        return maximum_range

    minimum_range = (start_page, next_uncovered_page)
    if not candidates.fits(minimum_range):
        overlap = _find_fitting_overlap(
            candidates,
            next_uncovered_page,
            overlap,
        )
        start_page = next_uncovered_page - overlap
        minimum_range = (start_page, next_uncovered_page)

    maximum_range = _maximum_page_range(start_page, max_pages, page_count)
    if candidates.fits(maximum_range):
        return maximum_range

    return _find_fitting_end_page(candidates, minimum_range, maximum_range)


def _maximum_page_range(start_page: int, max_pages: int, page_count: int) -> PageRange:
    """Build the longest page-count-compliant range from a fixed start."""
    return (start_page, min(start_page + max_pages - 1, page_count - 1))


def _find_fitting_overlap(
    candidates: _CandidatePool,
    next_uncovered_page: int,
    oversized_overlap: int,
) -> int:
    """Find the largest fitting overlap under the monotonic-size assumption."""
    single_page_range = (next_uncovered_page, next_uncovered_page)
    if not candidates.fits(single_page_range):
        _raise_oversized_page(
            next_uncovered_page,
            candidates.size(single_page_range),
            candidates.max_size_bytes,
        )

    fitting_overlap = 0
    failing_overlap = oversized_overlap
    # Prepending pages is assumed to grow the extracted file monotonically, so
    # a fitting/failing bracket can be narrowed without probing every overlap.
    while fitting_overlap + 1 < failing_overlap:
        candidate_overlap = (fitting_overlap + failing_overlap) // 2
        candidate_range = (next_uncovered_page - candidate_overlap, next_uncovered_page)
        if candidates.fits(candidate_range):
            fitting_overlap = candidate_overlap
        else:
            failing_overlap = candidate_overlap

    return fitting_overlap


def _find_fitting_end_page(
    candidates: _CandidatePool,
    minimum_range: PageRange,
    maximum_range: PageRange,
) -> PageRange:
    """Estimate and then binary-search the largest fitting end page."""
    start_page = minimum_range[0]
    fitting_end_page = minimum_range[1]
    failing_end_page = maximum_range[1]
    maximum_size = candidates.size(maximum_range)
    maximum_page_count = maximum_range[1] - maximum_range[0] + 1
    estimated_page_count = math.floor(candidates.max_size_bytes * maximum_page_count / maximum_size)
    estimated_end_page = start_page + max(1, estimated_page_count) - 1

    # The size ratio usually lands close to the boundary; binary search then
    # guarantees the optimum under the agreed monotonic-size assumption.
    if fitting_end_page < estimated_end_page < failing_end_page:
        estimated_range = (start_page, estimated_end_page)
        if candidates.fits(estimated_range):
            fitting_end_page = estimated_end_page
        else:
            failing_end_page = estimated_end_page

    while fitting_end_page + 1 < failing_end_page:
        candidate_end_page = (fitting_end_page + failing_end_page) // 2
        candidate_range = (start_page, candidate_end_page)
        if candidates.fits(candidate_range):
            fitting_end_page = candidate_end_page
        else:
            failing_end_page = candidate_end_page

    return (start_page, fitting_end_page)


def get_pdf_page_count(source_pdf: Path) -> int:
    """Read and validate the source PDF page count through qpdf."""
    command = ["qpdf", "--show-npages", str(source_pdf)]
    result = _run_qpdf(command, "to read PDF page count")

    try:
        page_count = int(result.stdout.strip())
    except ValueError as exc:
        raise PdfSplitError(f"qpdf returned an invalid page count: {result.stdout.strip()}") from exc

    if page_count <= 0:
        raise PdfSplitError("The converted PDF does not contain any pages.")
    return page_count


def _estimate_reduced_range(page_range: PageRange, candidate_size: int, max_size_bytes: int) -> PageRange:
    """Estimate a shorter legacy range from the candidate-to-limit size ratio."""
    start_page, end_page = page_range
    page_count = end_page - start_page + 1
    estimated_page_count = math.floor(max_size_bytes * page_count / candidate_size)
    reduced_page_count = min(page_count - 1, max(1, estimated_page_count))
    reduced_end_page = start_page + reduced_page_count - 1
    return (start_page, reduced_end_page)


def _raise_oversized_page(page_index: int, candidate_size: int, max_size_bytes: int) -> NoReturn:
    """Raise the common error for a page that cannot satisfy the size limit."""
    raise PdfSplitError(
        f"Page {page_index + 1} ({candidate_size}) is larger than maxDocSize "
        f"({max_size_bytes}) and cannot be split further."
    )


def _write_candidate(source_pdf: Path, page_range: PageRange, output_dir: Path) -> Path:
    """Extract one temporary candidate and remove partial output on failure."""
    with NamedTemporaryFile(suffix=".pdf", dir=output_dir, delete=False) as candidate_file:
        candidate_path = Path(candidate_file.name)
    try:
        _write_page_range(source_pdf, page_range, candidate_path)
    except Exception:
        candidate_path.unlink(missing_ok=True)
        raise
    return candidate_path


def _write_page_range(source_pdf: Path, page_range: PageRange, target_path: Path) -> None:
    """Extract and recompress an inclusive zero-based page range with qpdf."""
    start_page, end_page = page_range
    qpdf_range = f"{start_page + 1}-{end_page + 1}"
    command = [
        "qpdf",
        "--empty",
        "--remove-unreferenced-resources=yes",
        "--object-streams=generate",
        "--compress-streams=y",
        "--recompress-flate",
        "--compression-level=9",
        "--pages",
        str(source_pdf),
        qpdf_range,
        "--",
        str(target_path),
    ]
    _run_qpdf(command, f"to split PDF page range {qpdf_range}")


def _run_qpdf(command: list[str], action: str) -> subprocess.CompletedProcess[str]:
    """Run qpdf and normalize process-start and non-zero-exit failures."""
    try:
        result = subprocess.run(command, capture_output=True, text=True, check=False)
    except OSError as exc:
        raise PdfSplitError(f"qpdf failed to start: {exc}") from exc

    if result.returncode != 0:
        message = result.stderr.strip() or result.stdout.strip() or "qpdf failed without output."
        raise PdfSplitError(f"qpdf failed {action}: {message}")
    return result


def _delete_paths(paths: Iterable[Path]) -> None:
    """Best-effort cleanup for request-scoped temporary PDF files."""
    for path in paths:
        path.unlink(missing_ok=True)


def _rename_parts(paths: list[Path], output_dir: Path, base_name: str) -> list[Path]:
    """Rename accepted temporary candidates to stable one-based local names."""
    renamed_paths: list[Path] = []

    for index, source_path in enumerate(paths, start=1):
        target_path = output_dir / f"{base_name}-{index}.pdf"
        if source_path != target_path:
            source_path.replace(target_path)
        renamed_paths.append(target_path)

    return renamed_paths
