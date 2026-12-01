<?php

require_once __DIR__ . '/cm_sla_and_caching.php';
require_once __DIR__ . '/workspace_customization.php';

const CUSTOMIZATION_ROOT = '/opt/twill/customizations';

function customizationError(int $status, string $message): void
{
    http_response_code($status);
    echo json_encode(['error' => $message]);
    exit;
}

function isCustomizationType(string $type): bool
{
    return preg_match('/\A[A-Za-z0-9_-]+\z/', $type) === 1;
}

function requestedCustomizationType(): ?string
{
    // Read the raw parameter names so repeated or array-valued t cannot collapse to a scalar.
    $type = null;
    foreach (explode('&', $_SERVER['QUERY_STRING'] ?? '') as $parameter) {
        [$name, $value] = array_pad(explode('=', $parameter, 2), 2, '');
        $name = urldecode($name);
        if ($name !== 't' && strncmp($name, 't[', 2) !== 0) {
            continue;
        }
        $value = urldecode($value);
        if ($name !== 't' || $type !== null || !isCustomizationType($value)) {
            customizationError(400, 'Invalid customization type');
        }
        $type = $value;
    }
    return $type;
}

// Only real, immediate type directories and regular template files are eligible.
function customizationTemplatePath(string $type): ?string
{
    if (!isCustomizationType($type)) {
        return null;
    }
    $directory = CUSTOMIZATION_ROOT . '/' . $type;
    if (is_link($directory) || !is_dir($directory)) {
        return null;
    }
    $path = $directory . '/customization.json';
    if (is_link($path) || !is_file($path) || realpath($path) !== $path) {
        return null;
    }
    return $path;
}

header('Content-Type: application/json; charset=utf-8');
header('Cache-Control: no-store');
if (($_SERVER['REQUEST_METHOD'] ?? '') !== 'GET') {
    header('Allow: GET');
    customizationError(405, 'Method not allowed');
}

$token = CMSLAClient::resolveAuthorizationHeader(
    function_exists('apache_request_headers') ? (apache_request_headers() ?: []) : [],
    $_SERVER
);
if (!is_string($token) || trim($token) === '') {
    customizationError(401, 'Unauthorized');
}

$backend = new CM_Backend($settings);
$backend->setUserToken($token);
$userId = $backend->getUserId();
$failure = $backend->getLastError();
if ($failure !== null && !in_array($failure['httpCode'], [401, 403], true)) {
    customizationError(503, 'Authentication service unavailable');
}
if ($failure !== null || !is_string($userId) || $userId === '') {
    customizationError(401, 'Unauthorized');
}

$type = requestedCustomizationType();
if ($type === null) {
    $entries = @scandir(CUSTOMIZATION_ROOT, SCANDIR_SORT_NONE);
    if ($entries === false) {
        customizationError(500, 'Cannot list customization templates');
    }
    $types = [];
    foreach ($entries as $entry) {
        $path = customizationTemplatePath($entry);
        if ($path !== null && is_readable($path)) {
            $types[] = $entry;
        }
    }
    sort($types, SORT_STRING);
    echo json_encode($types);
    exit;
}

$path = customizationTemplatePath($type);
if ($path === null) {
    customizationError(404, 'Customization template not found');
}

$contents = @file_get_contents($path);
$document = $contents === false ? null : json_decode($contents, true);
if (!WorkspaceCustomization::isValidDocument($document) || ($document['model']['typeId'] ?? null) !== $type) {
    customizationError(500, 'Invalid or unreadable customization template');
}
echo $contents;
