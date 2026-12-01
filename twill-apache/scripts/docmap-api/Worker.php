<?php

/*
 * How to run as deamon on Linux>
 *
 *
 * ini# /etc/systemd/system/php-worker.service
[Unit]
Description=PHP Task Worker

[Service]
ExecStart=/usr/bin/php /var/www/worker.php
Restart=always

[Install]
WantedBy=multi-user.target

then run
bashsystemctl enable --now php-worker
 */


require_once __DIR__ . '/../settings.php';
require_once __DIR__ . '/TaskQueueManager.php';
require_once __DIR__ . '/PreprocessingLimits.php';
require_once __DIR__ . '/document_mapper.php';
require_once __DIR__ . '/LlmTaskHandler.php';

class TaskWorker
{
    private TaskQueueManager $queue;
    private LlmTaskHandler $handler;
    private string $workerId;
    private int $sleepSeconds;
    private $settings;
    private $mapperFactory;

    public function __construct($settings, ?string $workerId = null, int $sleepSeconds = 2, ?TaskQueueManager $queue = null, ?LlmTaskHandler $handler = null, $mapperFactory = null)
    {
        $this->settings = $settings;
        $this->queue = $queue ?: new TaskQueueManager($settings);
        $this->handler = $handler ?: new LlmTaskHandler();
        $this->mapperFactory = $mapperFactory;
        $this->workerId = $workerId ?: ($this->detectWorkerId());
        $this->sleepSeconds = $sleepSeconds;
    }

    private function createMapper(): DocumentMapper
    {
        $mapper = is_callable($this->mapperFactory)
            ? call_user_func($this->mapperFactory, $this->settings)
            : new DocumentMapper($this->settings);
        if (!$mapper instanceof DocumentMapper) {
            throw new RuntimeException('TaskWorker mapper factory must return a DocumentMapper');
        }
        return $mapper;
    }

    private function setMapperToken(DocumentMapper $mapper, $userToken): void
    {
        $tokenHeader = stripos((string)$userToken, 'Bearer ') === 0
            ? $userToken
            : 'Bearer ' . $userToken;
        $mapper->setUserToken($tokenHeader);
    }

    private function detectWorkerId(): string
    {
        $host = function_exists('gethostname') ? gethostname() : 'php-worker';
        $pid = function_exists('getmypid') ? getmypid() : rand(1000,9999);
        return $host . ':' . $pid;
    }

    /** Best-effort cleanup after a terminally failed mapping task. */
    private function deleteFailedTaskGraph(array $taskRow): void
    {
        if (($taskRow['task_type'] ?? null) !== 'llm_mapping') {
            return;
        }

        $payload = $taskRow['payload'] ?? [];
        $graphId = is_array($payload) ? ($payload['graphId'] ?? null) : null;
        $userToken = is_array($payload) ? ($payload['userToken'] ?? null) : null;
        if (!$graphId || !$userToken) {
            error_log("[Worker {$this->workerId}] Cannot delete graph for failed task: graphId or user token is missing");
            return;
        }

        try {
            $mapper = $this->createMapper();
            $this->setMapperToken($mapper, $userToken);
            if ($mapper->deleteGraph($graphId)) {
                error_log("[Worker {$this->workerId}] Deleted graph {$graphId} after terminal task failure");
            } else {
                $lastError = $mapper->getLastError();
                $detail = is_array($lastError) ? $lastError['message'] : 'no backend error recorded';
                error_log("[Worker {$this->workerId}] Failed to delete graph {$graphId} after terminal task failure: {$detail}");
            }
        } catch (Throwable $e) {
            error_log("[Worker {$this->workerId}] Exception while deleting graph {$graphId} after terminal task failure: " . $e->getMessage());
        }
    }

    /**
     * Derive the file passed to extraction for a new preprocessing-aware task.
     * Legacy and plain-text tasks bypass this method in processTaskRow().
     */
    public function prepareExtractionReadyFileName(array $payload, DocumentMapper $mapper, array $options, $onPhase = null): string
    {
        $graphId = $payload['graphId'] ?? null;
        $sourceFileName = $payload['sourceFileName'] ?? null;
        if (!$graphId || !is_string($sourceFileName) || $sourceFileName === '') {
            throw new RuntimeException('Invalid preprocessing payload: graphId or sourceFileName is missing');
        }

        if (is_callable($onPhase)) {
            $onPhase('optimizing');
        }
        $limits = array_replace(PreprocessingLimits::defaults($this->settings),
            is_array($payload['preprocessing'] ?? null) ? $payload['preprocessing'] : []);
        $optimizedFiles = $mapper->optimizeFileToPdf(
            $graphId,
            $sourceFileName,
            $limits['maxDocSize'],
            $limits['maxPages'],
            $limits['overlappingPages']
        );
        if ($optimizedFiles === null) {
            $lastError = $mapper->getLastError();
            $detail = is_array($lastError) ? $lastError['message'] : 'no backend error recorded';
            throw new RuntimeException("Backend optimization request failed for graphId=$graphId, sourceFileName=$sourceFileName: $detail");
        }
        if (count($optimizedFiles) === 0) {
            throw new RuntimeException('File optimization returned no PDF files');
        }

        $optimizedPaths = [];
        foreach ($optimizedFiles as $file) {
            $path = is_array($file) ? ($file['path'] ?? null) : null;
            if (!is_string($path) || $path === '') {
                throw new RuntimeException('File optimization returned an invalid file entry');
            }
            $optimizedPaths[] = $path;
        }

        if (count($optimizedPaths) === 1) {
            return $optimizedPaths[0];
        }
        if (count($optimizedPaths) > 20) {
            throw new RuntimeException('File optimization returned more than the maximum 20 PDF splits');
        }

        $compressionOptions = $options;
        $compressionOptions['llm_model'] = docmapModelAlias('document_compression');
        $compressionOptions = llmMockForceOptions($compressionOptions);
        if (is_callable($onPhase)) {
            $onPhase('compressing');
        }
        $compressedFile = $mapper->compressFile(
            $graphId,
            $sourceFileName,
            $limits['maxOutputTokens'],
            $limits['maxOutputTokensPerChunk'],
            $compressionOptions
        );
        $compressedPath = is_array($compressedFile) ? ($compressedFile['path'] ?? null) : null;
        if (!is_string($compressedPath) || $compressedPath === '') {
            $lastError = $mapper->getLastError();
            $detail = is_array($lastError) ? $lastError['message'] : 'no backend error recorded';
            throw new RuntimeException("Backend compression request failed or returned an invalid file for graphId=$graphId, sourceFileName=$sourceFileName: $detail");
        }
        return $compressedPath;
    }

    /** Process one claimed row; public so orchestration can be tested without an infinite worker loop. */
    public function processTaskRow(array $taskRow): bool
    {
        $id = (int)($taskRow['id'] ?? 0);
        $payload = $taskRow['payload'] ?? [];
        $type = $taskRow['task_type'] ?? 'llm_mapping';

        if ($type === 'llm_mapping') {
            $graphId = $payload['graphId'] ?? null;
            $filename = $payload['filename'] ?? null;
            $scopes = $payload['scopes'] ?? null;
            $options = $payload['options'] ?? [];
            $plainText = $payload['plainText'] ?? null;
            $documentName = $payload['documentName'] ?? null;
            $userToken = $payload['userToken'] ?? null;
            $documentCreatedDate = $payload['docCreatedDate'] ?? null;
            $documentCreatedDateSource = $payload['docCreatedDateSource'] ?? null;
            $customizationDoc = $payload['customization'] ?? null;

            if (!$graphId || !$filename || !$scopes || !$userToken) {
                throw new Exception('Invalid payload for llm_mapping task: missing required fields');
            }
            if (!is_array($options)) {
                $decodedOptions = json_decode((string)$options, true);
                if (!is_array($decodedOptions)) {
                    throw new Exception('Invalid options parameter: must be a JSON object');
                }
                $options = $decodedOptions;
            }

            $sourceFileName = array_key_exists('sourceFileName', $payload)
                ? $payload['sourceFileName']
                : null;
            $extractionReadyFileName = $filename;
            $preprocessingEnabled = filter_var($this->settings['optimizeFiles'] ?? true, FILTER_VALIDATE_BOOLEAN);
            $isNewFileTask = $plainText === null && array_key_exists('sourceFileName', $payload);
            $setPhase = function (string $phase) use ($id) {
                $this->queue->set_processing_phase_by_id($id, $phase);
            };
            $heartbeat = $this->heartbeatFor($id);
            if ($isNewFileTask && $preprocessingEnabled) {
                $mapper = $this->createMapper();
                $this->setMapperToken($mapper, $userToken);
                $mapper->setHeartbeat($heartbeat);
                $extractionReadyFileName = $this->prepareExtractionReadyFileName($payload, $mapper, $options, $setPhase);
                if (!$this->stillOwns($heartbeat)) {
                    error_log("[Worker {$this->workerId}] Task {$id} was cancelled or reaped during preprocessing; not starting extraction");
                    $this->deleteFailedTaskGraph($taskRow);
                    return false;
                }
            }

            $setPhase('extracting');
            error_log("[Worker {$this->workerId}] Processing task {$id} llm_mapping scope={$taskRow['scope']} graphId={$graphId} source={$filename} extractionFile={$extractionReadyFileName}");
            $remoteTaskResult = $this->handler->handleLlmMapping(
                $graphId,
                $extractionReadyFileName,
                $scopes,
                $options,
                $userToken,
                $plainText,
                $documentName,
                function (string $externalTaskId) use ($id) {
                    $this->queue->set_external_task_id_by_id($id, $externalTaskId);
                },
                $documentCreatedDate,
                $customizationDoc,
                $documentCreatedDateSource,
                $sourceFileName,
                $heartbeat
            );

            if (($remoteTaskResult['result'] ?? null) === 'cancelled') {
                // The row already says why it ended (cancelled or reaped);
                // nothing will be written to this graph any more.
                error_log("[Worker {$this->workerId}] Task {$id} stopped: {$remoteTaskResult['error']}");
                $this->deleteFailedTaskGraph($taskRow);
                return false;
            }
            if ($remoteTaskResult['error']) {
                error_log("[Worker {$this->workerId}] Error processing task {$id} with result {$remoteTaskResult['result']}: {$remoteTaskResult['error']}");
                throw new Exception($remoteTaskResult['error']);
            }
            if (!$this->queue->mark_completed($id, $remoteTaskResult['taskId'], $this->workerId)) {
                error_log("[Worker {$this->workerId}] Task {$id} finished after its queue record was cancelled or reaped; the record keeps its failure");
                return true;
            }
            error_log("[Worker {$this->workerId}] Completed task {$id} (external task " . $remoteTaskResult['taskId'] . ")");
            return true;
        }

        throw new Exception('Unsupported task_type: ' . $type);
    }

    public function runForever(): void
    {
        // Long running worker
        ini_set('max_execution_time', 0);
        ignore_user_abort(true);

        while (true) {
            $this->runOnce();
        }
    }

    /** One worker loop iteration: reap lost tasks, then claim and process at most one task. */
    public function runOnce(): void
    {
        $this->reapStaleTasks();

        $taskRow = null;
        $mappingSucceeded = false;
        try {
            $taskRow = $this->queue->claim_next_llm_mapping($this->workerId, 'llm_mapping');
            if (!$taskRow) {
                // No task pending; short sleep and continue
                sleep($this->sleepSeconds);
                return;
            }

            $mappingSucceeded = $this->processTaskRow($taskRow);
        } catch (Throwable $e) {
            $msg = $e->getMessage();
            error_log("[Worker {$this->workerId}] Error: {$msg}");
            if ($taskRow && isset($taskRow['id'])) {
                // Mark failed (maxAttempts defaults to 1 — no retry/backoff is scheduled).
                // Fenced to this worker: a row cancelled or reaped meanwhile keeps its reason.
                $terminalFailure = false;
                try {
                    $terminalFailure = $this->queue->mark_failed_with_backoff((int)$taskRow['id'], $msg, 1, $this->workerId);
                } catch (Throwable $queueError) {
                    error_log("[Worker {$this->workerId}] Failed to update task {$taskRow['id']} after error: " . $queueError->getMessage());
                }
                if ($terminalFailure && !$mappingSucceeded) {
                    $this->deleteFailedTaskGraph($taskRow);
                }
            } else {
                // No task claimed; just sleep a bit to avoid hot loop on repeated errors
                sleep($this->sleepSeconds);
            }
        }
    }

    /**
     * Fail tasks whose worker is gone (see TaskQueueManager::reap_stale_tasks())
     * and delete their graphs, as for any other terminal failure. A reaper
     * error never stops the worker from processing tasks.
     */
    private function reapStaleTasks(): void
    {
        foreach (['llm_mapping'] as $taskType) {
            try {
                foreach ($this->queue->reap_stale_tasks($taskType) as $row) {
                    error_log("[Worker {$this->workerId}] Reaped task {$row['id']} ({$taskType}): {$row['last_error']}");
                    $this->deleteFailedTaskGraph($row);
                }
            } catch (Throwable $e) {
                error_log("[Worker {$this->workerId}] Reaping stale {$taskType} tasks failed: " . $e->getMessage());
            }
        }
    }

    /**
     * Liveness callback for task $id: refreshes this worker's claim and
     * returns false once the row is no longer this worker's in_progress task.
     */
    private function heartbeatFor(int $id): callable
    {
        return function () use ($id) {
            return $this->queue->heartbeat($id, $this->workerId);
        };
    }

    /** A heartbeat that throws (queue briefly unreachable) is not a cancellation. */
    private function stillOwns(callable $heartbeat): bool
    {
        try {
            return $heartbeat() !== false;
        } catch (Throwable $e) {
            error_log("[Worker {$this->workerId}] Heartbeat failed, continuing: " . $e->getMessage());
            return true;
        }
    }
}
