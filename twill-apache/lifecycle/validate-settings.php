<?php
/** Validate local settings without initializing services or disclosing values. */
function failStartupValidation(string $reason): void
{
    ob_end_clean();
    fwrite(STDERR, "PHP startup validation failed: " . $reason . "\n");
    exit(1);
}

set_error_handler(static function () {
    throw new RuntimeException('PHP startup validation warning');
});
ob_start();
try {
    foreach (['grpc', 'pdo', 'pdo_pgsql', 'pgsql', 'bcmath', 'curl', 'mbstring'] as $extension) {
        if (!extension_loaded($extension)) {
            failStartupValidation('Missing required PHP extension: ' . $extension);
        }
    }
    require '/var/www/html/scripts/settings.php';
    if (!isset($settings) || !is_array($settings)) {
        failStartupValidation('settings.php must define a settings array.');
    }
    // Match PHP truthiness used by post-start.php; the string "false" is truthy.
    if (!in_array($settings['debug'] ?? null, [false, 0, '0'], true)) {
        failStartupValidation('debug must be disabled using DEBUG=0.');
    }
    $expectedSettings = [
        'llm_worker_path' => '/var/www/html/local-scripts/queue-worker.php',
        'pg_host' => 'twill-postgresql',
        'pg_port' => '5432',
        'pg_database' => 'cm',
        'pg_user' => 'cm',
    ];
    foreach ($expectedSettings as $name => $expected) {
        if ((string) ($settings[$name] ?? '') !== $expected) {
            failStartupValidation('Unexpected effective setting: ' . $name);
        }
    }
    if (($settings['pg_password'] ?? '') === '') {
        failStartupValidation('pg_password must be configured.');
    }
    if (!empty($settings['pg_dsn'])) {
        failStartupValidation('pg_dsn must be empty for the Community database mapping.');
    }
    ob_end_clean();
} catch (Throwable $error) {
    // Exception messages may include configuration values; never print them.
    failStartupValidation('PHP error while checking extensions or loading settings.php.');
}
