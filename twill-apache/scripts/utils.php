<?php

function formatByteSize($bytes): string
{
    $megabytes = $bytes / (1024 * 1024);
    return rtrim(rtrim(number_format($megabytes, 2, '.', ''), '0'), '.') . ' MB';
}

/** Convert a php.ini size such as 20M or 1G to bytes. */
function iniSizeToBytes($value): int
{
    $value = trim((string)$value);
    if ($value === '') return 0;

    $number = (float)$value;
    $unit = strtolower(substr($value, -1));
    if ($unit === 'g') return (int)($number * 1024 * 1024 * 1024);
    if ($unit === 'm') return (int)($number * 1024 * 1024);
    if ($unit === 'k') return (int)($number * 1024);
    return (int)$number;
}

function respond($code, $message) {
    http_response_code($code);
    echo $message;
    exit;
}

/**
 * Plausibility bounds for `docCreatedDate` (epoch SECONDS), per
 * ../../bm-docs/contracts/entity-dates.md §6 and php-endpoints.yaml:
 * 1900-01-01T00:00:00Z .. 2200-01-01T00:00:00Z.
 */
define('DOC_CREATED_DATE_MIN', -2208988800);
define('DOC_CREATED_DATE_MAX', 7258118400);

/** Accepted values of the optional `docCreatedDateSource` ingest field. */
function docCreatedDateSourceValues(): array
{
    return ['llm', 'filename', 'metadata', 'fallback', 'userEdited'];
}

/**
 * Validate a raw `docCreatedDate` request value.
 *
 * Returns ['ok' => true, 'value' => int|null] — value null when the field was
 * absent or empty (both stay valid and mean "no document date") — or
 * ['ok' => false, 'message' => string] when the value is present but is not an
 * integer number of epoch seconds inside the plausibility bounds.
 * A fractional value ("1780272000.0") is rejected: the wire contract pins the
 * field as an integer so the queue payload can never hold a timestamp shape
 * that later corrupts dc:created.
 */
function validateDocCreatedDate($raw): array
{
    if ($raw === null) return ['ok' => true, 'value' => null];
    $raw = trim((string)$raw);
    if ($raw === '') return ['ok' => true, 'value' => null];

    $message = 'docCreatedDate must be an integer number of epoch seconds between '
        . DOC_CREATED_DATE_MIN . ' and ' . DOC_CREATED_DATE_MAX . '.';

    if (preg_match('/^-?\d+$/', $raw) !== 1) {
        return ['ok' => false, 'message' => $message];
    }
    // A digit string too long for a 64-bit int saturates to PHP_INT_MIN/MAX,
    // which the bounds check below rejects.
    $value = (int)$raw;
    if ($value < DOC_CREATED_DATE_MIN || $value > DOC_CREATED_DATE_MAX) {
        return ['ok' => false, 'message' => $message];
    }
    return ['ok' => true, 'value' => $value];
}

/**
 * Validate the optional `docCreatedDateSource` request value against its enum.
 * Absence and an empty string are valid and mean "not supplied" (backward
 * compatible with clients that predate the field).
 */
function validateDocCreatedDateSource($raw): array
{
    if ($raw === null) return ['ok' => true, 'value' => null];
    $raw = trim((string)$raw);
    if ($raw === '') return ['ok' => true, 'value' => null];

    if (!in_array($raw, docCreatedDateSourceValues(), true)) {
        return ['ok' => false, 'message' => 'docCreatedDateSource must be one of: '
            . implode(', ', docCreatedDateSourceValues()) . '.'];
    }
    return ['ok' => true, 'value' => $raw];
}

/** Preserve an HTTP error response received from the backend optimization call. */
function respondWithBackendError($error) {
    $code = is_array($error) ? (int)($error['httpCode'] ?? 0) : 0;
    $body = is_array($error) ? ($error['body'] ?? null) : null;
    if ($code >= 100 && $code <= 599 && is_string($body) && $body !== '') {
        respond($code, $body);
    }

    respond(502, jsonBody([
        'error' => 'Backend optimization request failed',
        'detail' => clientSafeDetail($error)
    ]));
}