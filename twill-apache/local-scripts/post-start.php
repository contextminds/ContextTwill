<?php
if (php_sapi_name() !== 'cli') {
    http_response_code(403);
    die("CLI only\n");
}

require_once __DIR__ . '/../scripts/settings.php';
require_once __DIR__ . '/../scripts/docmap-api/TaskQueueManager.php';

// Make sure the task queue table exists (TaskQueueManager creates or migrates
// it on connect). Never reset it here: tasks queued before a container start
// must survive the start. A deliberate reset is local-scripts/reset-queue.php.
global $settings;
new TaskQueueManager($settings);

$threadCount = 3;

/*
if (isset($argv[1]) && is_numeric($argv[1])) {
    $threadCount = max(1, (int)$argv[1]);
}*/

// Start the queue worker
$path = $settings['llm_worker_path'] ?? '/var/www/html/local-scripts/queue-worker.php';
$command = 'setpriv --reuid=www-data --regid=www-data --init-groups -- '
    . 'php -d log_errors=1 -d error_log=/dev/stderr '
    . escapeshellarg($path);
$command .= ' > /proc/1/fd/1 2> /proc/1/fd/2 < /dev/null & echo $!';

for ($i = 0; $i < $threadCount; $i++) {
    $output = [];
    $return_var = null;

    exec($command, $output, $return_var);
    if ($return_var === 0 && isset($output[0])) {
        error_log("Started task worker #".$i." with PID ".$output[0]);
    } else {
        error_log("Failed to start task worker #".$i);
    }
}
