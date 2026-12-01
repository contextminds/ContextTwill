<?php
// CLI entry script to run the queue worker.
// Usage:
//   php local-scripts/queue-worker.php [sleepSeconds]
//
// Environment / settings for PostgreSQL connection (either settings.php or ENV):
//   PG_DSN (e.g. pgsql:host=127.0.0.1;port=5432;dbname=cmqueue)
//   PGUSER / PG_USER
//   PGPASSWORD / PG_PASSWORD
//   PGHOST (default 127.0.0.1)
//   PGPORT (default 5432)
//   PGDATABASE (default postgres)
//
// The worker uses FOR UPDATE SKIP LOCKED and ensures only one in-progress
// llm_mapping task per scope at a time.

if (php_sapi_name() !== 'cli') {
    http_response_code(403);
    die("CLI only\n");
}

require_once __DIR__ . '/../scripts/settings.php';
require_once __DIR__ . '/../scripts/docmap-api/Worker.php';

$config = $settings ?? [];

$sleep = 2;
if (isset($argv[1]) && is_numeric($argv[1])) {
    $sleep = max(1, (int)$argv[1]);
}

$worker = new TaskWorker($config, null, $sleep);
$worker->runForever();
