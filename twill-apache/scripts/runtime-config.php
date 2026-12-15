<?php

header('Cache-Control: no-store');

require __DIR__ . '/settings.php';

header('Content-Type: application/json');
echo json_encode([
    'protectedOperations' => [
        'signUp' => (bool) $settings['protected_operations_sign_up'],
        'workspaceCreation' => (bool) $settings['protected_operations_workspace_creation'],
    ],
    'backendEmailEnabled' => (bool) $settings['backend_email_enabled'],
]);
