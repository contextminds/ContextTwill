<?php

require_once(__DIR__ . '/../settings.php');
require_once(__DIR__ . '/document_mapper.php');
require_once(__DIR__ . '/../llm-api/tools/llm-mock.php');
class LlmTaskHandler
{
    function getTaskDataFromFile($taskFilePath)
    {
        $content = file_get_contents($taskFilePath);
        return json_decode($content, true);
    }

    /**
     * Strip optional Markdown code fences and decode JSON.
     * Returns the decoded value, or the original input when it is not a
     * string or not valid JSON.
     */
    function stripFencesAndDecode($data)
    {
        if (!is_string($data)) {
            return $data;
        }
        $clean = preg_replace('/^\s*```[a-z]*json\s*|\s*```\s*$/s', '', $data);
        $decoded = json_decode($clean, true);
        return json_last_error() === JSON_ERROR_NONE ? $decoded : $data;
    }

// Helper: create task file on disk
    function createTaskFile($taskId, $graphId, $filename, $scopes, $options, $url, $docCreatedDate = null, $debug = null, $docCreatedDateSource = null) {
        $taskData = [
            'task-id'   => $taskId,
            'startedAt' => date('Y-m-d H:i:s'),
            'state'     => 'inProgress',
            'progress'  => 0,
            'input'     => [
                'graphId'      => $graphId,
                'filename'     => $filename,
                'accessibleUrl'=> $url,
                'scopes'       => $scopes,
                'options'      => $options,
                'docCreatedDate' => $docCreatedDate,
                'docCreatedDateSource' => $docCreatedDateSource,
            ],
        ];

        if ($debug) {
            $taskData['debugInfo'] = $debug;
        }

        $taskFilePath = sys_get_temp_dir() . "/{$taskId}.json.php";
        file_put_contents($taskFilePath, json_encode($taskData, JSON_PRETTY_PRINT));
        return $taskFilePath;
    }

// Helper: update task file (kept for parity with original script)
    function updateTaskFile($taskFilePath, $updates) {
        $content  = file_get_contents($taskFilePath);
        $taskData = json_decode($content, true);
        foreach ($updates as $key => $value) {
            $taskData[$key] = $value;
        }
        file_put_contents($taskFilePath, json_encode($taskData, JSON_PRETTY_PRINT));
    }

    /**
     * Main callable function that mirrors the flow from start-mapping.php.
     * Starts the remote mapping task, then blocks polling it until it
     * finishes, fails, or times out.
     *
     * @return array ['result' => ..., 'error' => string|null, 'finished' => bool, 'taskId' => string]
     * @throws Exception on error from the ContextMinds API
     */
    function handleLlmMapping($graphId, $filename, $scopes, $options, $userToken, $plainText = null, $documentName = null, $onTaskId = null, $docCreatedDate = null, $customizationDoc = null, $docCreatedDateSource = null, $sourceFileName = null, $heartbeat = null): array
    {
        global $settings;

        // Options may come as JSON string in the original endpoint; normalize to array
        if (!is_array($options)) {
            $decoded = json_decode((string)$options, true);
            if (!is_array($decoded)) {
                throw new Exception('Invalid options parameter: must be a JSON object', 400);
            }
            $options = $decoded;
        }

        $options = llmMockForceOptions($options);

        // SLA check (mirrors original; if not allowed, throw 402)
//    if (!$sla->validateSlaAndIncrement(10)) {
//        // In the HTTP script this would send 402 and exit; here we surface as exception
//        throw new Exception('Payment Required or SLA limit reached', 402);
//    }

        $request = $this->buildMappingRequest($graphId, $filename, $scopes, $options, $plainText, $sourceFileName);
        $accessibleUrl = $request['accessibleUrl'];
        $apiUrl = $request['apiUrl'];
        $postData = $request['postData'];

        $headers = [
            'Authorization: ' . $userToken,
            'Content-Type: application/x-www-form-urlencoded',
        ];

        // Send request to ContextMinds API
        $ch = curl_init($apiUrl);
        curl_setopt($ch, CURLOPT_HTTPHEADER, $headers);
        curl_setopt($ch, CURLOPT_POST, 1);
        curl_setopt($ch, CURLOPT_POSTFIELDS, http_build_query($postData));
        curl_setopt($ch, CURLOPT_RETURNTRANSFER, true);
        $this->applyBackendTimeouts($ch, $settings['cm_backend_timeout'] ?? 600);

        $response = curl_exec($ch);
        $httpCode = curl_getinfo($ch, CURLINFO_HTTP_CODE);
        if ($response === false) {
            $err = curl_error($ch);
            throw new Exception('cURL error: ' . $err, 500);
        }

        if ($httpCode !== 200) {
            // Propagate error with upstream message when possible; always name
            // the HTTP code and state explicitly when the body came back empty.
            $body = (string)$response;
            $msg = "Error from ContextMinds API (HTTP $httpCode): " . ($body !== '' ? $body : '(empty response body)');
            throw new Exception($msg, $httpCode ?: 500);
        }

        // The response is a plain-text task-id
        $taskId = trim((string)$response);
        if ($taskId === '') {
            throw new Exception('ContextMinds API returned an empty extraction task ID', 500);
        }

        // Surface the external task id to the caller immediately if a callback is provided
        if (is_callable($onTaskId)) {
            try {
                $onTaskId($taskId);
            } catch (Throwable $e) {
                error_log('LlmTaskHandler onTaskId callback failed: ' . $e->getMessage());
            }
        }

        // Create task file (keeps same structure and location)
        $taskFilePath = $this->createTaskFile(
            $taskId,
            $graphId,
            $documentName !== null ? $documentName : $filename,
            $scopes,
            $options,
            $accessibleUrl,
            $docCreatedDate,
            ['requestUrl' => $apiUrl, 'requestBody' => http_build_query($postData)],
            $docCreatedDateSource
        );


        error_log("Starting background polling process for task: {$taskId}");

        $customization = $this->resolveCustomization($customizationDoc, $scopes, $userToken, $heartbeat);
        $remote_task_result = $this->pollAndProcess($taskId, $taskFilePath, $userToken, $customization, $heartbeat);

        // Return the task id so callers can track it or poll via existing mechanisms
        $remote_task_result['taskId'] = $taskId;
        return $remote_task_result;
    }

    /** Build extraction request data while keeping the original attachment URL. */
    function buildMappingRequest($graphId, $extractionReadyFileName, $scopes, $options, $plainText = null, $sourceFileName = null): array
    {
        global $settings;
        $sourceFileName = $sourceFileName ?: $extractionReadyFileName;
        $postData = [
            'scope' => $scopes,
            'options' => json_encode($options),
        ];
        $apiUrl = $settings['cm_backend'] . 'graphs/' . $graphId . '/files/' . $extractionReadyFileName . '/create-graph';
        if ($plainText !== null) {
            $apiUrl = $settings['cm_backend'] . 'create-graph-from-text';
            $postData['text'] = $plainText;
        }
        return [
            'apiUrl' => $apiUrl,
            'accessibleUrl' => $settings['external_api_url'] . 'graphs/' . $graphId . '/files/' . $sourceFileName,
            'postData' => $postData,
        ];
    }

    /**
     * Snapshot from the queue payload wins (same config the extraction saw);
     * legacy payloads re-fetch by workspace scope; personal scopes and
     * failures use the bundled defaults.
     */
    function resolveCustomization($customizationDoc, $scopes, $userToken, $heartbeat = null)
    {
        global $settings;
        if (WorkspaceCustomization::isValidDocument($customizationDoc)) {
            return WorkspaceCustomization::fromArray($customizationDoc);
        }
        $workspaceId = null;
        foreach (is_array($scopes) ? $scopes : [$scopes] as $scope) {
            if (is_string($scope) && stripos($scope, 'workspace:') === 0) {
                $workspaceId = substr($scope, strlen('workspace:'));
                break;
            }
        }
        if ($workspaceId) {
            try {
                $dm = new DocumentMapper($settings);
                $tokenHeader = (stripos((string)$userToken, 'Bearer ') === 0) ? $userToken : ('Bearer ' . $userToken);
                $dm->setUserToken($tokenHeader);
                $dm->setHeartbeat($heartbeat);
                return WorkspaceCustomization::forWorkspace($dm, $workspaceId);
            } catch (Throwable $e) {
                error_log('LlmTaskHandler: customization re-fetch failed: ' . $e->getMessage());
            }
        }
        return WorkspaceCustomization::defaults();
    }

    /** Consecutive unanswered status polls (timeout, refused connection) tolerated before the task fails. */
    const MAX_STATUS_TRANSPORT_FAILURES = 3;

    /**
     * Bound a backend request. Without CURLOPT_TIMEOUT a response lost in
     * transit leaves curl_exec() waiting forever, and the worker with it.
     */
    protected function applyBackendTimeouts($ch, $totalSeconds): void
    {
        global $settings;
        curl_setopt($ch, CURLOPT_CONNECTTIMEOUT, (int)($settings['cm_backend_connect_timeout'] ?? 30));
        curl_setopt($ch, CURLOPT_TIMEOUT, max(1, (int)$totalSeconds));
    }

    /**
     * One create-graph-status request.
     *
     * @return array{body: string|false, httpCode: int, curlError: string}
     */
    protected function requestTaskStatus($taskId): array
    {
        global $settings;
        $ch = curl_init($settings['cm_backend'] . 'create-graph-status?taskId=' . rawurlencode((string)$taskId));
        curl_setopt($ch, CURLOPT_HTTPHEADER, ['Content-Type: application/x-www-form-urlencoded']);
        curl_setopt($ch, CURLOPT_RETURNTRANSFER, true);
        $this->applyBackendTimeouts($ch, $settings['cm_backend_status_timeout'] ?? 60);
        $body = curl_exec($ch);
        return [
            'body' => $body,
            'httpCode' => (int)curl_getinfo($ch, CURLINFO_HTTP_CODE),
            'curlError' => (string)curl_error($ch),
        ];
    }

    /** Separate so tests can poll without sleeping. */
    protected function waitBeforeNextPoll(int $seconds): void
    {
        sleep($seconds);
    }

    /**
     * Whether this worker still owns its queue row. No callback means the
     * caller does not track ownership. A callback that throws (the queue
     * database is briefly unreachable) is not a cancellation: the task keeps
     * running and the stale-task reaper remains the backstop.
     */
    protected function stillOwnsTask($heartbeat): bool
    {
        if (!is_callable($heartbeat)) {
            return true;
        }
        try {
            return $heartbeat() !== false;
        } catch (Throwable $e) {
            error_log('LlmTaskHandler: task heartbeat failed, continuing: ' . $e->getMessage());
            return true;
        }
    }

    /** Stop a task whose queue row was cancelled or reaped; never saves a graph. */
    protected function stopLostTask($taskFilePath, $taskId): array
    {
        $error = "Task stopped: its queue record was cancelled or failed while the worker was running (extraction task $taskId).";
        error_log('LlmTaskHandler: ' . $error);
        $this->updateTaskFile($taskFilePath, ['state' => 'error', 'error' => $error]);
        return ['result' => 'cancelled', 'error' => $error, 'finished' => false];
    }

    /**
     * Polls the ContextMinds API for task status, updates the task file, and
     * saves the final graph data when the task finishes.
     *
     * $heartbeat (optional) is called before every poll and before the graph
     * is saved; it returns false once the queue row no longer belongs to this
     * worker, and the poll then stops without saving anything.
     */
    function pollAndProcess($taskId, $taskFilePath, $userAuthToken = null, $customization = null, $heartbeat = null)
    {
        global $settings;

        // Set script to run for extended period
        ini_set('max_execution_time', 0); // 0 = no time limit
        ignore_user_abort(true);

        if (empty($taskId) || empty($taskFilePath)) {
            error_log("Invalid parameters for poll-task.php");
            return [
                'result' => 'error',
                'error' => 'Invalid parameters for polling: missing taskId or taskFilePath.',
                'finished' => false
            ];
        }

        if (!file_exists($taskFilePath)) {
            error_log("Task file not found: $taskFilePath");
            return [
                'result' => 'error',
                'error' => "Task file not found: $taskFilePath",
                'finished' => false
            ];
        }

// Set up polling parameters
        $startTime = time();
        $timeout = $settings['llm_task_timeout_seconds'] ?? 3600;
        $pollInterval = 5; // 5 seconds
        $transportFailures = 0;
        $sawProgress = false;

// Start polling loop
        while (time() - $startTime < $timeout) {
            if (!$this->stillOwnsTask($heartbeat)) {
                return $this->stopLostTask($taskFilePath, $taskId);
            }

            // Poll the status API
            $status = $this->requestTaskStatus($taskId);
            $statusResponse = $status['body'];
            $statusHttpCode = $status['httpCode'];
            $statusCurlError = $status['curlError'];

            // An unanswered poll (timeout, refused connection) may be a blip:
            // retry a few times before giving up on the task.
            if ($statusResponse === false) {
                $transportFailures++;
                if ($transportFailures < self::MAX_STATUS_TRANSPORT_FAILURES) {
                    error_log("LlmTaskHandler: status poll for task $taskId got no response ($transportFailures/"
                        . self::MAX_STATUS_TRANSPORT_FAILURES . '): ' . $statusCurlError);
                    $this->waitBeforeNextPoll($pollInterval);
                    continue;
                }
            } else {
                $transportFailures = 0;
            }


            if ($statusHttpCode === 200) {
                $statusData = json_decode($statusResponse, true);
                if (!is_array($statusData)) {
                    $statusBody = (string)$statusResponse;
                    $error = 'Invalid JSON response from extraction task status API (HTTP ' . $statusHttpCode . '): '
                        . ($statusBody !== '' ? $statusBody : '(empty response body)');
                    $this->updateTaskFile($taskFilePath, [
                        'state' => 'error',
                        'response' => $statusResponse,
                        'error' => $error
                    ]);
                    return [
                        'result' => 'error',
                        'error' => $error,
                        'finished' => false
                    ];
                }

                $updatedResults = [];
                $storedData = $this->getTaskDataFromFile($taskFilePath);
                if (isset($statusData['partialResults']) && is_array($statusData['partialResults'])) {

                    $updatedResults = $storedData['partialResults'] ?? [];

                    foreach ($statusData['partialResults'] as $partialResult) {
                        if (isset($partialResult['data'])) {
                            $partialResult['data'] = $this->stripFencesAndDecode($partialResult['data']);
                        }
                        $updatedResults[] = $partialResult;
                    }
                }

                if (isset($statusData['result']) && isset($statusData['result']['result'])) {
                    // A worker whose row was cancelled or reaped must not write
                    // the graph: the scope may already be running the next task.
                    if (!$this->stillOwnsTask($heartbeat)) {
                        return $this->stopLostTask($taskFilePath, $taskId);
                    }
                    // If userAuthToken is provided, parse final result and save RDF to the graph
                    $error = null;
                    if (!empty($userAuthToken)) {
                        try {
                            $graphData = $this->stripFencesAndDecode($statusData['result']['result']);

                            if (is_array($graphData)) {
                                // Prepare mapper and token
                                $dm = new DocumentMapper($settings);
                                $tokenHeader = (stripos($userAuthToken, 'Bearer ') === 0) ? $userAuthToken : ('Bearer ' . $userAuthToken);
                                $dm->setUserToken($tokenHeader);
                                $dm->setHeartbeat($heartbeat);

                                // Read graph and file info from stored task input
                                $graphId = isset($storedData['input']['graphId']) ? $storedData['input']['graphId'] : null;
                                $documentName = isset($storedData['input']['filename']) ? $storedData['input']['filename'] : 'Document';
                                $accessibleUrl = isset($storedData['input']['accessibleUrl']) ? $storedData['input']['accessibleUrl'] : null;
                                $docCreatedDate = isset($storedData['input']['docCreatedDate']) ? $storedData['input']['docCreatedDate'] : null;
                                $docCreatedDateSource = isset($storedData['input']['docCreatedDateSource']) ? $storedData['input']['docCreatedDateSource'] : null;
                                // Scopes are needed for the existing-node itemDate lookup
                                // (/api/resources) inside generateTurtleFromLlmJson.
                                $scopes = isset($storedData['input']['scopes']) ? $storedData['input']['scopes'] : null;
                                if ($graphId) {
                                    //$accessibleUrl = $settings['cm_backend'] . 'graphs/' . $graphId . '/files/' . urlencode($documentName);
                                    // Process and save graph data (internally generates turtle and saves)
                                    $dm->processMappedGraph($graphData, $graphId, $documentName, $accessibleUrl, $docCreatedDate, $customization, $docCreatedDateSource, $scopes);
                                    $this->updateTaskFile($taskFilePath, ['pollTaskSuccess' => 'Poll-task started processing graph.']);
                                } else {
                                    $error = 'graphId not found in stored task data, skipping saveGraphData.';
                                    error_log("LlmTaskHandler.php: $error");
                                    $this->updateTaskFile($taskFilePath, ['pollTaskError' => $error]);
                                }
                            } else {
                                $error = 'Final result is not a valid array after decoding, skipping saveGraphData.';
                                error_log('LlmTaskHandler: '. $error);
                                $this->updateTaskFile($taskFilePath, ['pollTaskError' => $error]);
                            }
                        } catch (Throwable $e) {
                            $error = "Exception while saving final graph data: " . $e->getMessage();
                            error_log('LlmTaskHandler.php: '.$error);
                            $this->updateTaskFile($taskFilePath, ['pollTaskError' => $error]);
                        }
                    } else {
                        $error = 'Poll task not provided auth token, skipping saveGraphData.';
                        $this->updateTaskFile($taskFilePath, ['pollTaskWarning' => $error]);
                    }

                    $this->updateTaskFile($taskFilePath, [
                        'state' => $error ? 'error' : 'finished',
                        'duration' => time() - strtotime($storedData['startedAt']),
                        'partialResults' => $updatedResults,
                        'response' => $statusData['result'],
                        'progress' => 1
                    ]);
                    return [
                        'result' => $error ? 'error' : 'processed',
                        'error' => $error,
                        'finished' => true
                    ];
                } else if (isset($statusData['progress'])) {
                    $sawProgress = true;
                    $this->updateTaskFile($taskFilePath, [
                        'progress' => $statusData['progress'],
                        'partialResults' => $updatedResults,
                        'duration' => time() - strtotime($storedData['startedAt']),
                        // Never the user's token: mapping-result.php serves this file to every user who may see the task.
                        'pollScriptParams' => ['graphId' => $storedData['input']['graphId'], 'documentName' => $storedData['input']['filename'], 'accessibleUrl' => $storedData['input']['accessibleUrl']]
                    ]);
                }
            } else {
                $statusBody = (string)$statusResponse;
                if ($statusResponse === false) {
                    $error = 'cURL error after ' . self::MAX_STATUS_TRANSPORT_FAILURES . ' consecutive unanswered polls: '
                        . ($statusCurlError !== '' ? $statusCurlError : '(no cURL error message available)');
                } elseif ($statusHttpCode === 404 && $sawProgress) {
                    // The backend serves the final result once and then forgets
                    // the task, so a 404 for a task that was running means that
                    // result (or the task itself) is gone for good.
                    $error = "Extraction result lost: the backend no longer knows task $taskId (HTTP 404 after it had reported progress)";
                } else {
                    $error = 'HTTP ' . $statusHttpCode . ': ' . ($statusBody !== '' ? $statusBody : '(empty response body)');
                }
                $this->updateTaskFile($taskFilePath, [
                    'state' => 'error',
                    'response' => $statusResponse,
                    'error' => $error
                ]);
                return [
                    'result' => 'error',
                    'error' => "Status check failed for taskId=$taskId: $error",
                    'finished' => false
                ];
            }

            // Wait before next poll
            $this->waitBeforeNextPoll($pollInterval);
        }

// The loop only exits by timing out
        $this->updateTaskFile($taskFilePath, [
            'state' => 'timeout'
        ]);
        return [
            'result' => 'timeout',
            'error' => "Timeout of {$timeout} seconds exceeded. Polling ended prematurely.",
            'finished' => false
        ];
    }
}
