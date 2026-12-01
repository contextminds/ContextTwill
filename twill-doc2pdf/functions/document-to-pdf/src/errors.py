class ConversionError(Exception):
    """Base exception for expected conversion failures."""


class ValidationError(ConversionError):
    """Raised when the Lambda input or source document is invalid."""


class LibreOfficeError(ConversionError):
    """Raised when LibreOffice fails to create the output PDF."""


class PdfSplitError(ConversionError):
    """Raised when a PDF cannot be split below the configured size limit."""
