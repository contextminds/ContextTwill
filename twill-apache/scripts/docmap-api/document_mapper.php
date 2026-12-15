<?php
require_once __DIR__ . '/../cm_backend_client.php';
require_once __DIR__ . '/TaskQueueManager.php';
require_once __DIR__ . '/../workspace_customization.php';
require_once __DIR__ . '/document-model-options.php';

class DocumentMapper extends CM_Backend {

    private $nodeMap = null;

    /**
     * Node Property ids fixed by ../../../bm-docs/contracts/entity-dates.md.
     * They are NOT read from the workspace customization: the `dateTime` role is
     * repeatable (itemDate, itemEnteredKB, refersToTime, dueDate all use it), so
     * the contract names these two ids directly.
     */
    const ITEM_DATE_PROPERTY = 'itemDate';
    const ITEM_ENTERED_KB_PROPERTY = 'itemEnteredKB';

    /**
     * Canonical item-type token (stag) of the authored-document type — the doc
     * node itself and any document merely mentioned in a text share it. A fixed
     * platform constant, not resolved from the workspace customization: a single
     * name everywhere is the point (see bm-docs glossary.md, entry Document).
     * Displayed as "Document" via the customization's displayName.
     */
    const AUTHORED_TEXT_STAG = 'authoredText';

    /**
     * Plausibility bounds for a document date in epoch SECONDS (1900-01-01 ..
     * 2200-01-01). ingest_doc.php rejects out-of-bounds values outright (see
     * validateDocCreatedDate() in utils.php); the same bounds are re-applied
     * here because queue rows enqueued before that validation existed may still
     * hold a string or an implausible number.
     */
    const DOC_DATE_MIN_SECONDS = -2208988800;
    const DOC_DATE_MAX_SECONDS = 7258118400;

    function __construct($settings) {
        parent::__construct($settings);
    }

    /**
     * Adds the workspace's customization bundle to extraction options: the
     * company name as a prompt variable, the content language and the prompts
     * folder of the model type. Each is set only when the settings document
     * carries it; anything that is not an array leaves the options untouched.
     * The one place this mapping lives — used by ingest_doc.php for uploads and
     * by uploadAndMapText() for every text document.
     */
    static function withBundleOptions($options, $settingsDoc) {
        if (!is_array($options) || !is_array($settingsDoc)) {
            return $options;
        }
        if (!isset($options['additional_prompt_vars']) || !is_array($options['additional_prompt_vars'])) {
            $options['additional_prompt_vars'] = [];
        }
        if (isset($settingsDoc['companyName'])) {
            $options['additional_prompt_vars']['company_name'] = $settingsDoc['companyName'];
        }
        if (isset($settingsDoc['kbLanguage']['default'])) {
            $options['language'] = $settingsDoc['kbLanguage']['default'];
        }
        if (isset($settingsDoc['model']['typeId'])) {
            $options['prompts_folder'] = 'prompts/' . $settingsDoc['model']['typeId'];
        }
        return $options;
    }

    function uploadAndMapText($text, $documentName, $workspace, $debug = false, $_options = null, $folderId = null, $docCreatedDate = null, $customizationDoc = null, $docCreatedDateSource = null) {
        $options = docmapExtractionOptions($_options ?? [
            'mapping_llm' => true,
            'mapping_llm_reasoning' => true,
            'mapping_llm_thinking' => true,
            'status_extraction' => true,
            'status_extraction_reasoning' => true,
            'status_extraction_thinking' => true,
            'kg_extraction_thinking' => true,
            'relation_extraction' => true,
            'relation_extraction_thinking' => true,
            'relation_extraction_with_context' => true,
            'relation_extraction_with_context_thinking' => true,
            'summary_extraction' => true,
            'summary_extraction_thinking' => true,
            'llm_max_output_tokens' => 64000
        ]);
        $fileName = round(microtime(true) * 1000) . '.txt';
        $filePath = sys_get_temp_dir() . "/$fileName";
        file_put_contents($filePath, $text);

        $graphId = $this->createGraph($documentName, true, $workspace);
        if (!$graphId) {
            @unlink($filePath);
            return ['error' => 'Failed to create graph'];
        }

        $mappingStarted = false;
        try {
            $remoteFileName = $this->uploadAttachment($graphId, $filePath, $fileName);
            if (!$remoteFileName) {
                return ['error' => 'Failed to upload document'];
            }

            if ($folderId && $folderId !== '') {
                $moved = $this->moveGraphToFolder($graphId, $folderId, $workspace);
                if (!$moved) {
                    return "Failed to move graph to folder: $folderId";
                }
            }

            // Personal-space uploads get the 'user' scope, mirroring the PDF path
            // in ingest_doc.php (previously this produced 'workspace:_my_').
            $scopes = ($workspace && $workspace !== '_my_' && $workspace !== 'user') ? 'workspace:' . $workspace : 'user';
            if ($customizationDoc === null && $workspace && $workspace !== '_my_' && $workspace !== 'user') {
                $fetched = $this->curl_get_json('workspace/' . rawurlencode($workspace) . '/settings');
                $customizationDoc = WorkspaceCustomization::isValidDocument($fetched) ? $fetched : null;
            }
            // Callers that pass no options (the assistant's knowledge_base_write)
            // would otherwise be extracted with the root prompts, the default
            // language and no company name. Re-applying is harmless for callers
            // that already enriched their options (ingest_doc.php).
            $options = self::withBundleOptions($options, $customizationDoc);
            $taskId = $this->startMappingTask($graphId, $remoteFileName, $scopes, $options, $text, $documentName, $docCreatedDate, $customizationDoc, $docCreatedDateSource);
            $mappingStarted = (bool)$taskId;

            return [
                'success' => true,
                'info' => 'Document is being process in the background. It can take up to 3 minutes to complete.',
                'taskId' => $taskId
            ];
        } finally {
            @unlink($filePath);
            if (!$mappingStarted) {
                $lastError = $this->getLastError();
                $this->deleteGraph($graphId);
                $this->lastError = $lastError;
            }
        }
    }

    /**
     * Creates a graph
     */
    function createGraph($name, $isPrivate = true, $workspaceId = null) {
        $this->lastError = null;
        $postData = [
            'name' => $name,
            'isPrivate' => $isPrivate,
            'comment' => '',
            'tags' => [],
            'workspace' => (($workspaceId === '_my_' || $workspaceId === 'user') ? null : $workspaceId)
        ];

        $ch = curl_init();
        $this->applyCurlTimeouts($ch);
        $headers = [
            'Authorization: ' . $this->token,
            'Content-Type: application/x-www-form-urlencoded'
        ];
        curl_setopt($ch, CURLOPT_HTTPHEADER, $headers);
        curl_setopt($ch, CURLOPT_RETURNTRANSFER, true);
        curl_setopt($ch, CURLOPT_URL, $this->urlBase . 'graphs');
        curl_setopt($ch, CURLOPT_POST, true);
        curl_setopt($ch, CURLOPT_POSTFIELDS, http_build_query($postData));
        $result = curl_exec($ch);
        $httpCode = curl_getinfo($ch, CURLINFO_HTTP_CODE);


        if ($httpCode >= 200 && $httpCode < 300 && $result) {
            $json = json_decode($result, true);
            if (isset($json['id']) && is_array($json['id'])) {
                foreach($json['id'] as $idObject) {
                    if (array_key_exists('name', $idObject)) {
                        return $idObject['name'];
                    }
                }
            }
            $this->lastError = [
                'httpCode' => $httpCode,
                'message' => 'No graph id in create-graph response',
                'body' => $result,
                'request' => 'graphs'
            ];
            error_log('DocumentMapper::createGraph: no graph id in response: ' . $result);
        } else {
            $this->recordRequestFailure('graphs', $httpCode, $result, curl_error($ch));
            error_log('DocumentMapper::createGraph failed: ' . $this->lastError['message']);
        }
        return null;
    }

    /**
     * Deletes a graph, including its content and attachments.
     *
     * @param string $graphId Graph identifier (idName)
     * @return bool True on success, false otherwise
     */
    function deleteGraph($graphId) {
        $this->lastError = null;
        $requestPart = 'graphs/' . rawurlencode($graphId);
        $ch = curl_init();
        $this->applyCurlTimeouts($ch);
        curl_setopt($ch, CURLOPT_HTTPHEADER, [
            'Authorization: ' . $this->token
        ]);
        curl_setopt($ch, CURLOPT_RETURNTRANSFER, true);
        curl_setopt($ch, CURLOPT_URL, $this->urlBase . $requestPart);
        curl_setopt($ch, CURLOPT_CUSTOMREQUEST, 'DELETE');

        $result = curl_exec($ch);
        $httpCode = curl_getinfo($ch, CURLINFO_HTTP_CODE);

        if ($httpCode >= 200 && $httpCode < 300) {
            return true;
        }

        $this->recordRequestFailure($requestPart, $httpCode, $result, curl_error($ch));
        error_log("DocumentMapper::deleteGraph failed. graphId:$graphId. " . $this->lastError['message']);
        return false;
    }

    /**
     * Uploads a file to a graph
     */
    function uploadAttachment($graphId, $filePath, $fileName) {
        $this->lastError = null;
        $ch = curl_init();
        $this->applyCurlTimeouts($ch);
        // Uploads POST full document contents, so the default total timeout
        // is too short for large files; keep the tight connect timeout but
        // allow more time for the transfer itself.
        curl_setopt($ch, CURLOPT_TIMEOUT, $this->settings['cm_backend_upload_timeout'] ?? 300);
        $headers = [
            'Authorization: ' . $this->token,
            'Content-Type: ' . (mime_content_type($filePath) ?: 'application/octet-stream')
        ];
        
        $fileStream = fopen($filePath, 'r');
        $fileSize = filesize($filePath);

        $ext = strtolower(pathinfo($fileName, PATHINFO_EXTENSION));

        $accessibleFileName = round(microtime(true) * 1000) . '.' . $ext;

        $uploadUrl = $this->urlBase . 'graphs/' . $graphId . '/files/' . $accessibleFileName;
        $accessibleUrl = $this->externalUrlBase . 'graphs/' . $graphId . '/files/' . $accessibleFileName;

        curl_setopt($ch, CURLOPT_HTTPHEADER, $headers);
        curl_setopt($ch, CURLOPT_RETURNTRANSFER, true);
        curl_setopt($ch, CURLOPT_URL, $uploadUrl);
        curl_setopt($ch, CURLOPT_PUT, true);
        curl_setopt($ch, CURLOPT_INFILE, $fileStream);
        curl_setopt($ch, CURLOPT_INFILESIZE, $fileSize);
        
        $result = curl_exec($ch);
        $httpCode = curl_getinfo($ch, CURLINFO_HTTP_CODE);

        fclose($fileStream);

        if ($httpCode >= 200 && $httpCode < 300) {
            return $accessibleFileName;
        } else {
            $this->recordRequestFailure('graphs/' . $graphId . '/files/' . $accessibleFileName, $httpCode, $result, curl_error($ch));
            error_log("DocumentMapper::uploadAttachment failed. graphId:$graphId, filePath:$filePath, accessibleUrl:$accessibleUrl. " . $this->lastError['message']);
            return null;
        }
    }

    /**
     * Returns $fileName with its extension lowercased, leaving the base
     * filename (everything before the final dot) and any filename with
     * no extension untouched.
     */
    private function withLowercaseExtension(string $fileName): string {
        $ext = pathinfo($fileName, PATHINFO_EXTENSION);
        return $ext === ''
            ? $fileName
            : substr($fileName, 0, -strlen($ext)) . strtolower($ext);
    }

    /** Execute a transform request up to five times, retrying HTTP 503 only. */
    private function executeTransformRequest($ch): array {
        $delaySeconds = 3;
        for ($attempt = 1; ; $attempt++) {
            $result = curl_exec($ch);
            $httpCode = curl_getinfo($ch, CURLINFO_HTTP_CODE);
            if ($httpCode !== 503 || $attempt >= 5) {
                return [$result, $httpCode];
            }
            $this->waitForTransformRetry($delaySeconds);
            $delaySeconds *= 2;
            // Each retry can run for the full transform timeout again.
            $this->beat();
        }
    }

    /** Separate waiting so loopback tests can record delays without sleeping. */
    protected function waitForTransformRetry(int $seconds): void {
        sleep($seconds);
    }

    /**
     * Converts an uploaded document to one or more size-limited PDF files.
     *
     * @return array|null FileInfo objects returned by the backend, or null on failure
     */
    function optimizeFileToPdf($graphId, $fileName, $maxDocSize, $maxPages = 50, $overlappingPages = 2) {
        $this->lastError = null;
        $normalizedFileName = $this->withLowercaseExtension($fileName);
        $requestPart = 'graphs/' . rawurlencode($graphId) . '/files/' . rawurlencode($normalizedFileName) . '/optimized-pdf';
        $ch = curl_init();
        $this->applyCurlTimeouts($ch);
        // The backend documents this operation as taking up to two minutes.
        curl_setopt($ch, CURLOPT_TIMEOUT, $this->settings['cm_backend_optimize_timeout'] ?? 120);
        curl_setopt($ch, CURLOPT_HTTPHEADER, [
            'Authorization: ' . $this->token,
            'Content-Type: application/x-www-form-urlencoded'
        ]);
        curl_setopt($ch, CURLOPT_RETURNTRANSFER, true);
        curl_setopt($ch, CURLOPT_URL, $this->urlBase . $requestPart);
        curl_setopt($ch, CURLOPT_POST, true);
        curl_setopt($ch, CURLOPT_POSTFIELDS, http_build_query([
            'maxDocSize' => $maxDocSize,
            'maxPages' => $maxPages,
            'overlappingPages' => $overlappingPages,
        ]));

        [$result, $httpCode] = $this->executeTransformRequest($ch);

        if ($httpCode < 200 || $httpCode >= 300) {
            $this->recordRequestFailure($requestPart, $httpCode, $result, curl_error($ch));
            error_log("DocumentMapper::optimizeFileToPdf failed. graphId:$graphId, fileName:$fileName. " . $this->lastError['message']);
            return null;
        }

        $files = json_decode($result, true);
        $isList = is_array($files) && (empty($files) || array_keys($files) === range(0, count($files) - 1));
        if (!$isList || json_last_error() !== JSON_ERROR_NONE) {
            $this->lastError = [
                'httpCode' => $httpCode,
                'message' => 'Invalid optimized-pdf response: expected a JSON array',
                'body' => $result,
                'request' => $requestPart
            ];
            error_log('DocumentMapper::optimizeFileToPdf returned an invalid response. graphId:'
                . $graphId . ', fileName:' . $fileName . '. ' . $this->describeCurlFailure($httpCode, $result, ''));
            return null;
        }

        return $files;
    }

    /**
     * Compresses a source document's optimized PDFs into one Markdown file.
     *
     * @return array|null FileInfo returned by the backend, or null on failure
     */
    function compressFile($graphId, $fileName, $maxOutputTokens, $maxOutputTokensPerChunk, $options) {
        $this->lastError = null;
        $normalizedFileName = $this->withLowercaseExtension($fileName);
        $requestPart = 'graphs/' . rawurlencode($graphId) . '/files/' . rawurlencode($normalizedFileName) . '/compressed';
        $ch = curl_init();
        $this->applyCurlTimeouts($ch);
        // Compression is synchronous and can take several minutes.
        curl_setopt($ch, CURLOPT_TIMEOUT, $this->settings['cm_backend_compress_timeout'] ?? 600);
        curl_setopt($ch, CURLOPT_HTTPHEADER, [
            'Authorization: ' . $this->token,
            'Content-Type: application/x-www-form-urlencoded'
        ]);
        curl_setopt($ch, CURLOPT_RETURNTRANSFER, true);
        curl_setopt($ch, CURLOPT_URL, $this->urlBase . $requestPart);
        curl_setopt($ch, CURLOPT_POST, true);

        $encodedOptions = json_encode($options);
        if ($encodedOptions === false) {
            $this->lastError = [
                'httpCode' => 0,
                'message' => 'Failed to encode compression options as JSON',
                'body' => null,
                'request' => $requestPart
            ];
            return null;
        }
        curl_setopt($ch, CURLOPT_POSTFIELDS, http_build_query([
            'maxOutputTokens' => $maxOutputTokens,
            'maxOutputTokensPerChunk' => $maxOutputTokensPerChunk,
            'options' => $encodedOptions,
        ]));

        [$result, $httpCode] = $this->executeTransformRequest($ch);
        if ($httpCode < 200 || $httpCode >= 300) {
            $this->recordRequestFailure($requestPart, $httpCode, $result, curl_error($ch));
            error_log("DocumentMapper::compressFile failed. graphId:$graphId, fileName:$fileName. " . $this->lastError['message']);
            return null;
        }

        $file = json_decode($result, true);
        $validFileInfo = is_array($file)
            && isset($file['path']) && is_string($file['path']) && $file['path'] !== ''
            && isset($file['size']) && is_int($file['size'])
            && array_key_exists('lastModified', $file)
            && isset($file['etag']) && is_string($file['etag']);
        if (!$validFileInfo || json_last_error() !== JSON_ERROR_NONE) {
            $this->lastError = [
                'httpCode' => $httpCode,
                'message' => 'Invalid compressed response: expected a FileInfo object',
                'body' => $result,
                'request' => $requestPart
            ];
            error_log('DocumentMapper::compressFile returned an invalid response. graphId:'
                . $graphId . ', fileName:' . $fileName . '. ' . $this->describeCurlFailure($httpCode, $result, ''));
            return null;
        }

        return $file;
    }

    /**
     * Triggers the LLM mapping task
     */
    function startMappingTask($graphId, $fileName, $scopes, $options, $plainText = null, $documentName = null, $docCreatedDate = null, $customizationDoc = null, $docCreatedDateSource = null, array $preprocessing = []) {
        // Enqueue into PostgreSQL-backed queue instead of directly calling request_llm_mapping
        try {
            $tqm = new TaskQueueManager($this->settings);
            // Resolve the enqueuing user's id so user-scoped tasks can later be
            // listed per user (mapping-tasks.php). Null on failure — enqueue anyway.
            $userId = $this->getUserId();
            $queueId = $tqm->enqueue_llm_mapping($graphId, $fileName, $scopes, $options, $plainText, $documentName, $this->token, $docCreatedDate, $userId, $customizationDoc, $docCreatedDateSource, $preprocessing);
            error_log("Enqueued llm_mapping task queueId={$queueId} for graphId={$graphId}, fileName={$fileName}");
            return (string)$queueId;
        } catch (Throwable $e) {
            error_log('Failed to enqueue llm_mapping task: ' . $e->getMessage());
            // Fallback (optional): you may choose to throw to propagate error to caller
            throw $e;
        }
    }

    /**
     * Mimics AttachmentController_Finn.processMappedGraph
     * 
     * @param array $graphData The JSON graph data array from LLM parser
     * @param string $graphId The ID of the target graph
     * @param string $documentName
     * @param string $accessibleUrl
     * @param int|null $docCreatedDate    validated document date, epoch SECONDS
     * @param string|null $docCreatedDateSource  how the client obtained it (itemDate provenance)
     * @param string|array|null $scopes   scopes of the mapped graph; required for the
     *                                    existing-node itemDate lookup (/api/resources)
     */
    function processMappedGraph($graphData, $graphId, $documentName, $accessibleUrl, $docCreatedDate = null, $customization = null, $docCreatedDateSource = null, $scopes = null) {
        // 1. Convert JSON $graphData to RDF/Turtle (simplified approximation of LlmJsonGraphParser + article linking)
        $turtleRdf = $this->generateTurtleFromLlmJson($graphData, $documentName, $accessibleUrl, $graphId, $docCreatedDate, $customization, $docCreatedDateSource, $scopes);

        // 2. Load graph props, modify, and save graph data
        // In the original JS: backend.saveGraph(graphId, graphForSaving.getRdf()) -> POST to /graphs/{graphName}/data
        if (!$this->saveGraphData($graphId, $turtleRdf)) {
            throw new RuntimeException('Failed to save mapped graph data');
        }
        return $turtleRdf;
    }

    /**
     * Helper to escape strings for RDF literals
     */
    private function escapeForLiteral($text) {
        if ($text === null) return '';
        $text = str_replace('\\', '\\\\', $text);
        $text = str_replace('"', '\\"', $text);
        $text = str_replace("\n", '\\n', $text);
        $text = str_replace("\r", '\\r', $text);
        return $text;
    }

    /**
     * Creates a URI from a name, mimicking Uri.createUriFromName(name, resourceType, specificIdentifier)
     * uriBase = "http://rknown.com/data/"
     */
    private function createUriFromName($name, $resourceType, $specificIdentifier = null) {
        $uriBase = 'http://rknown.com/data/';
        $disambiguation = $specificIdentifier ? '/' . $specificIdentifier : '';
        $localUri = rawurlencode($name);
        if (strlen($localUri) + strlen($disambiguation) > 150) {
            $localUri = substr($localUri, 0, 100) . '-' . $this->simpleHash($localUri);
            $localUri = str_replace('%', '', $localUri);
        }
        if ($resourceType) return $uriBase . $resourceType . $disambiguation . '/' . $localUri;
        else return $uriBase . $disambiguation . $localUri;
    }

    /**
     * Port of Uri.simpleHash
     */
    private function simpleHash($s) {
        $a = 0;
        for ($h = strlen($s) - 1; $h >= 0; $h--) {
            $o = ord($s[$h]);
            $a = (($a << 6) & 268435455) + $o + ($o << 14);
            $c = $a & 266338304;
            $a = ($c !== 0) ? ($a ^ ($c >> 21)) : $a;
        }
        return strval($a);
    }

    /* ------------------------------------------------------------------ *
     * Item dates — see ../../../bm-docs/contracts/entity-dates.md
     * ------------------------------------------------------------------ */

    /**
     * Strict parse of the four normalized item-date shapes (contract §2):
     * `YYYY-MM-DD`, `YYYY-MM`, `YYYY-Qn` (n = 1..4), `YYYY`.
     *
     * Returns the canonical string, or null when the value does not match one
     * of the four shapes — the contract requires such a value to be treated as
     * absent (never repaired, never guessed at). Calendar validity is enforced
     * too, so `2024-02-31` and `2024-13` fail. The `Q` must be uppercase.
     *
     * @param mixed $raw
     * @return string|null
     */
    public static function normalizeItemDate($raw)
    {
        if (is_bool($raw) || is_array($raw) || $raw === null) return null;
        if (!is_string($raw) && !is_numeric($raw)) return null;
        $value = trim((string)$raw);
        if ($value === '') return null;

        if (preg_match('/^(\d{4})-(\d{2})-(\d{2})$/', $value, $m)) {
            return checkdate((int)$m[2], (int)$m[3], (int)$m[1]) ? $value : null;
        }
        if (preg_match('/^(\d{4})-(\d{2})$/', $value, $m)) {
            $month = (int)$m[2];
            return ($month >= 1 && $month <= 12) ? $value : null;
        }
        if (preg_match('/^\d{4}-Q[1-4]$/', $value)) {
            return $value;
        }
        if (preg_match('/^\d{4}$/', $value)) {
            return $value;
        }
        return null;
    }

    /**
     * Precision carried by the shape of an item-date value (contract §2):
     * 'day' | 'month' | 'quarter' | 'year', or null when the value is not a
     * normalized item date.
     *
     * @param mixed $raw
     * @return string|null
     */
    public static function itemDatePrecision($raw)
    {
        $value = self::normalizeItemDate($raw);
        if ($value === null) return null;
        if (preg_match('/^\d{4}-\d{2}-\d{2}$/', $value)) return 'day';
        if (preg_match('/^\d{4}-\d{2}$/', $value)) return 'month';
        if (preg_match('/^\d{4}-Q[1-4]$/', $value)) return 'quarter';
        return 'year';
    }

    /** Ordering of precisions: day > month > quarter > year (contract §5). */
    private static function itemDatePrecisionRank($precision)
    {
        $ranks = ['year' => 1, 'quarter' => 2, 'month' => 3, 'day' => 4];
        return isset($ranks[$precision]) ? $ranks[$precision] : 0;
    }

    /**
     * Parse an item-date value to epoch SECONDS with start-of-period fill at
     * midnight UTC (contract §2.1): `2024` → Jan 1, `2024-Q2` → Apr 1,
     * `2024-06` → Jun 1. Returns null when the value is not a normalized item
     * date, so the caller falls through to the next rung of the ladder.
     *
     * @param mixed $raw
     * @return int|null
     */
    public static function itemDateToEpochSeconds($raw)
    {
        $value = self::normalizeItemDate($raw);
        if ($value === null) return null;

        if (preg_match('/^(\d{4})-(\d{2})-(\d{2})$/', $value, $m)) {
            $epoch = gmmktime(0, 0, 0, (int)$m[2], (int)$m[3], (int)$m[1]);
        } elseif (preg_match('/^(\d{4})-(\d{2})$/', $value, $m)) {
            $epoch = gmmktime(0, 0, 0, (int)$m[2], 1, (int)$m[1]);
        } elseif (preg_match('/^(\d{4})-Q([1-4])$/', $value, $m)) {
            $epoch = gmmktime(0, 0, 0, ((int)$m[2] - 1) * 3 + 1, 1, (int)$m[1]);
        } else {
            $epoch = gmmktime(0, 0, 0, 1, 1, (int)$value);
        }
        return $epoch === false ? null : $epoch;
    }

    /**
     * Should $candidate replace the item's current $existing itemDate?
     *
     * INTERIM RULE (contract §5.1): `/api/resources` does not emit status note
     * metadata yet, so the provenance of $existing is invisible and only
     * precision can be compared. Equal precision keeps the existing value.
     * When the backend starts emitting metadata this becomes the two-level
     * comparison of contract §5 (provenance rank first, precision as tie-break)
     * and nothing else in the pipeline changes.
     *
     * An $existing value that is not a normalized item date counts as absent.
     *
     * @return bool
     */
    public static function isItemDateBetter($candidate, $existing)
    {
        $candidate = self::normalizeItemDate($candidate);
        if ($candidate === null) return false;

        $existing = self::normalizeItemDate($existing);
        if ($existing === null) return true;

        return self::itemDatePrecisionRank(self::itemDatePrecision($candidate))
            > self::itemDatePrecisionRank(self::itemDatePrecision($existing));
    }

    /**
     * Coerce a stored document date to plausible epoch SECONDS, or null.
     * Tolerates the numeric strings older queue rows may hold (php-endpoints.yaml
     * documents that readers must coerce), and rejects anything else rather than
     * letting it reach the Turtle as a broken literal.
     *
     * @return int|null
     */
    public static function normalizeDocCreatedDate($raw)
    {
        if ($raw === null || is_bool($raw) || is_array($raw)) return null;
        if (is_string($raw)) {
            $raw = trim($raw);
            if ($raw === '' || preg_match('/^-?\d+$/', $raw) !== 1) return null;
        } elseif (!is_int($raw) && !is_float($raw)) {
            return null;
        }
        $value = (int)$raw;
        if ($value < self::DOC_DATE_MIN_SECONDS || $value > self::DOC_DATE_MAX_SECONDS) return null;
        return $value;
    }

    /**
     * The itemDate this document can assert for one entity, plus the sort key
     * derived from it (the dc:created ladder of contract §3).
     *
     * Rung 1 is the extracted, precision-honest value; rung 2 is the confirmed
     * document date (day precision, and only a proxy for the item's own date);
     * rung 3 (ingestion time) supplies no itemDate at all — only a sort key.
     *
     * @return array{value: string|null, source: string|null, sortDate: int}
     */
    private function itemDateCandidate($entity, $docCreatedDate, $claimDate)
    {
        $metadata = isset($entity['metadata']) && is_array($entity['metadata']) ? $entity['metadata'] : [];
        $extracted = self::normalizeItemDate($metadata[self::ITEM_DATE_PROPERTY] ?? null);

        if ($extracted !== null) {
            return [
                'value' => $extracted,
                'source' => 'extractedFromText',
                'sortDate' => self::itemDateToEpochSeconds($extracted),
            ];
        }
        // Rungs 2 and 3 are exactly $claimDate (docCreatedDate ?? time()).
        return [
            'value' => $docCreatedDate !== null ? gmdate('Y-m-d', $docCreatedDate) : null,
            'source' => $docCreatedDate !== null ? 'confirmedDocDate' : null,
            'sortDate' => $claimDate,
        ];
    }

    /**
     * Looks up the current aggregated itemDate for the given existing-node URIs
     * (contract §5) via getResources(), which batches the URIs under the
     * backend's 100-URI cap (RESOURCES_BATCH_MAX).
     *
     * Returns [uri => itemDate string|null], or NULL when the lookup could not
     * be made at all (no scopes available, or the backend call failed). A null
     * return means "provenance unknown" and callers MUST NOT write an itemDate
     * for existing nodes — silently overwriting a better value is the failure
     * mode this whole rule exists to prevent.
     *
     * @return array<string, string|null>|null
     */
    private function fetchExistingItemDates($uris, $scopes)
    {
        if (empty($uris)) return [];

        $scopeList = is_array($scopes) ? array_values($scopes) : (($scopes === null || $scopes === '') ? [] : [$scopes]);
        if (empty($scopeList)) {
            error_log('DocumentMapper: no scopes available for the existing-node itemDate lookup; skipping itemDate updates for existing nodes.');
            return null;
        }

        $response = $this->getResources(array_values(array_unique($uris)), $scopeList);
        if (!is_array($response)) {
            $lastError = $this->getLastError();
            $detail = is_array($lastError) ? $lastError['message'] : 'no backend error recorded';
            error_log('DocumentMapper: /resources lookup for existing itemDate values failed (' . $detail
                . '); skipping itemDate updates for existing nodes.');
            return null;
        }

        $found = [];
        foreach ($response as $item) {
            if (!is_array($item) || !isset($item['id']) || !is_string($item['id'])) continue;
            $found[$item['id']] = null;
            $statuses = isset($item['statuses']) && is_array($item['statuses']) ? $item['statuses'] : [];
            foreach ($statuses as $status) {
                if (!is_array($status)) continue;
                if (($status['group'] ?? null) !== self::ITEM_DATE_PROPERTY) continue;
                if (!array_key_exists('value', $status)) continue;
                if (is_scalar($status['value'])) {
                    $found[$item['id']] = (string)$status['value'];
                }
            }
        }
        return $found;
    }

    /**
     * Converts JSON graph data to N-Triples, mimicking LlmJsonGraphParser.parse(),
     * RModel.getRdf(), RNode.triplify(), Link.triplify()
     *
     * Expects $graphData with 'entities' and 'relations' arrays matching the LLM JSON format:
     *   entities[]: { id, name[], desc[], stags[], tags[], metadata{} }
     *   relations[]: { name, sourceId, targetId }
     */
    private function generateTurtleFromLlmJson($graphData, $documentName, $accessibleUrl, $graphId, $docTimestampSeconds = null, $customization = null, $docCreatedDateSource = null, $scopes = null) {

        $docTimestampSeconds = self::normalizeDocCreatedDate($docTimestampSeconds);
        $documentDate = ($docTimestampSeconds ? gmdate('Y-m-d H:i:s', $docTimestampSeconds) : null);
        error_log("Notice: Generating Turtle from JSON for document: " . $documentName . ", docTimestamp " . $documentDate);
        $turtle = "";

        $c = $customization instanceof WorkspaceCustomization
            ? $customization : WorkspaceCustomization::defaults();
        $noteKeyUris = $c->nodeNoteMetadataKeys();
        // initialDescription is fed by desc[], summaryUpdate by the summary-update
        // rule below — neither is a direct metadata-key mapping.
        $metadataNoteKeys = array_diff_key($noteKeyUris, ['initialDescription' => 1, 'summaryUpdate' => 1]);
        $summaryKey = $c->summaryPropertyId() ?? 'summary';
        $lifecycleKey = $c->lifecyclePropertyId() ?? 'status';
        $deletedDeclared = $c->hasStatusValue('deleted');
        
        // --- The three timestamp roles of contracts/entity-dates.md §4. They
        // were a single value ($entityCreatedDate) before this change; collapsing
        // all three back into one restores the previous behaviour exactly.
        //
        //   $writeStamp — "the KB was touched now": dc:modified, and the note
        //                 timestamps of itemDate / itemEnteredKB (their
        //                 correctness is enforced at write time instead, §4).
        //   $claimDate  — "the document asserts this": timestamps of every
        //                 regular status and content note, and dc:created of the
        //                 document node. Makes the backend's latest-value-wins
        //                 aggregation follow document recency, not upload order.
        //   $sortDate   — per entity, the dc:created ladder result (§3). Computed
        //                 inside the entity loop; equals $claimDate on rungs 2/3.
        $writeStamp = time();
        $claimDate = $docTimestampSeconds ?? $writeStamp;
        // Relation nodes are not KB items and carry no claims; they keep the
        // write-time stamp they have always had.
        $timestamp = $writeStamp;

        // Collect unique SemanticType names (stags) to declare them after nodes
        $semanticTypes = [];
        $deletedTypeUri = 'http://rknown.com/data/RKnownType/_deleted';
        $deletedTypeUsed = false;

        $docUri = null;

        $srcDocument = ['name' => $documentName, 'url' => $accessibleUrl, 'timestampSec' => $docTimestampSeconds];
        $noteMetadata = json_encode(['srcDocument' => $srcDocument]);

        if ($accessibleUrl) {
            $path = parse_url($accessibleUrl, PHP_URL_PATH);
            $docRemoteFilename = basename($path);

            // Document node URI — created like RNode_Finn.fromText(documentName)
            $docUri = $this->createUriFromName($documentName, 'RKnownObject', $graphId);

            // Document node: type, label, stag, timestamps, isTextBox
            $turtle .= "<$docUri> <http://rknown.com/type> <http://rknown.com/RKnownObject> .\r\n";
            $turtle .= "<$docUri> <http://www.w3.org/2000/01/rdf-schema#label> \"" . $this->escapeForLiteral($documentName) . "\" .\r\n";
            $turtle .= "<$docUri> <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> <http://rknown.com/data/SemanticType/" . self::AUTHORED_TEXT_STAG . "> .\r\n";
            // Track that the authored-text semantic type is used
            $semanticTypes[self::AUTHORED_TEXT_STAG] = true;
            $turtle .= "<$docUri> <http://purl.org/dc/terms/created> $claimDate .\r\n";
            $turtle .= "<$docUri> <http://purl.org/dc/terms/modified> $writeStamp .\r\n";

            // Document URL as a valuation/note (dc_description predicate)
            $bnode = "<_:lNoteDoc-0>";
            $turtle .= "$bnode <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> <http://rknown.com/RKnownNote> .\r\n";
            $turtle .= "$bnode <http://rknown.com/timestamp> $claimDate .\r\n";
            $turtle .= "$bnode <http://purl.org/dc/terms/description> \"" . $this->escapeForLiteral($accessibleUrl) . "\" .\r\n";
            $turtle .= "$bnode <http://rknown.com/order> 1 .\r\n";
            $turtle .= "$bnode <http://rknown.com/showedInMap> false .\r\n";
            $turtle .= "<$docUri> <http://rknown.com/data/DataProperty/AccessibleUrl> $bnode .\r\n";

            $bnode = "<_:lNoteDoc-1>";
            $turtle .= "$bnode <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> <http://rknown.com/RKnownNote> .\r\n";
            $turtle .= "$bnode <http://rknown.com/timestamp> $claimDate .\r\n";
            $turtle .= "$bnode <http://purl.org/dc/terms/description> \"" . $this->escapeForLiteral($accessibleUrl) . "\" .\r\n";
            $turtle .= "$bnode <http://rknown.com/order> 1 .\r\n";
            $turtle .= "$bnode <http://rknown.com/showedInMap> false .\r\n";
            $turtle .= "<$docUri> <http://rknown.com/data/NonIndexedDataProperty/Source> $bnode .\r\n";

            $bnode = "<_:lNoteDoc-2>";
            $turtle .= "$bnode <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> <http://rknown.com/RKnownNote> .\r\n";
            $turtle .= "$bnode <http://rknown.com/timestamp> $claimDate .\r\n";
            $turtle .= "$bnode <http://purl.org/dc/terms/description> \"" . $this->escapeForLiteral('maps/'.$graphId.'/'.$docRemoteFilename) . "\" .\r\n";
            $turtle .= "$bnode <http://rknown.com/order> 1 .\r\n";
            $turtle .= "$bnode <http://rknown.com/showedInMap> false .\r\n";
            $turtle .= "<$docUri> <http://rknown.com/data/DataProperty/S3Key> $bnode .\r\n";

            if (isset($graphData['summary']) && is_string($graphData['summary']) && strlen($graphData['summary']) > 0) {
                $bnode = "<_:lNoteDoc-3>";
                $turtle .= "$bnode <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> <http://rknown.com/RKnownNote/Status> .\r\n";
                $turtle .= "$bnode <http://rknown.com/timestamp> $claimDate .\r\n";
                $turtle .= "$bnode <http://purl.org/dc/terms/description> \"" . $this->escapeForLiteral($graphData['summary']) . "\" .\r\n";
                $turtle .= "$bnode <http://rknown.com/order> 1 .\r\n";
                $turtle .= "$bnode <http://rknown.com/showedInMap> false .\r\n";
                $turtle .= "$bnode <http://rknown.com/group> \"" . $this->escapeForLiteral($summaryKey) . "\" .\r\n";
                $turtle .= "<$docUri> <http://purl.org/dc/terms/description> $bnode .\r\n";
            }
        }
        
        // Map entity id -> resolved node URI for relation lookups
        $this->nodeMap = [];
        $nodeIndex = 0;

        // --- itemDate pre-pass (contract §5) -------------------------------
        // Work out each entity's candidate itemDate up front, then resolve the
        // current aggregated value of every EXISTING node that has a candidate
        // via getResources(), which batches the URIs under the backend's
        // 100-URI cap and returns null if any batch fails. New nodes need no
        // lookup — they are always written.
        $entities = (isset($graphData['entities']) && is_array($graphData['entities'])) ? $graphData['entities'] : [];
        $itemDateCandidates = [];
        $existingUrisToCheck = [];
        foreach ($entities as $entityKey => $entity) {
            if (!is_array($entity)) continue;
            $candidate = $this->itemDateCandidate($entity, $docTimestampSeconds, $claimDate);
            $itemDateCandidates[$entityKey] = $candidate;
            $entityId = $entity['id'] ?? null;
            if ($candidate['value'] !== null && is_string($entityId) && strpos($entityId, 'http') === 0) {
                $existingUrisToCheck[] = $entityId;
            }
        }
        // null => the lookup could not be made; existing nodes keep their itemDate.
        $existingItemDates = $this->fetchExistingItemDates($existingUrisToCheck, $scopes);

        // Process entities (matching LlmJsonGraphParser.parse)
        if (!empty($entities)) {
            foreach ($entities as $entityKey => $entity) {
                // name: first entry of name[] array, or "Unnamed"
                $name = (isset($entity['name']) && is_array($entity['name']) && count($entity['name']) > 0)
                    ? $entity['name'][0] : 'Unnamed';
                
                // stag: first entry of stags[] array, default to 'Topic'
                $stagStr = (isset($entity['stags']) && is_array($entity['stags']) && count($entity['stags']) > 0)
                    ? $entity['stags'][0] : '';
                $stagStr = str_replace(' ', '_', $stagStr);
                $stagName = !empty($stagStr) ? $stagStr : 'topic';
                
                // Determine node URI: if id starts with 'http', use it directly; otherwise generate via createUriFromName
                $entityId = isset($entity['id']) ? $entity['id'] : null;
                $isNew = true;
                
                if ($entityId !== null && is_string($entityId) && strpos($entityId, 'http') === 0) {
                    $nodeUri = $entityId;
                    $isNew = false;
                } else {
                    // Mimics RNode_Finn.fromTextAndStag -> fromText -> Uri.createUriFromName(label, 'RKnownObject', modelName)
                    $nodeUri = $this->createUriFromName($name, 'RKnownObject', $graphId);
                }
                
                // Node type, label, isTextBox
                $turtle .= "<$nodeUri> <http://rknown.com/type> <http://rknown.com/RKnownObject> .\r\n";
                $turtle .= "<$nodeUri> <http://www.w3.org/2000/01/rdf-schema#label> \"" . $this->escapeForLiteral($name) . "\" .\r\n";


                // dc:created is the ladder result (§3) and is written for NEW
                // nodes only — an existing node's dc:created must never change.
                // dc:modified is the write time, so "last modified" keeps meaning
                // "recently touched in the KB".
                $candidate = $itemDateCandidates[$entityKey] ?? ['value' => null, 'source' => null, 'sortDate' => $claimDate];
                $sortDate = $candidate['sortDate'];
                if ($isNew) $turtle .= "<$nodeUri> <http://purl.org/dc/terms/created> $sortDate .\r\n";
                $turtle .= "<$nodeUri> <http://purl.org/dc/terms/modified> $writeStamp .\r\n";
                
                // If mapped to existing URI, add Mapped type
//                if (!$isNew) {
//                    $turtle .= "<$nodeUri> <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> <http://rknown.com/data/RKnownType/Mapped> .\r\n";
//                }
                
                // Stags serialization (matching RNode.triplify stags loop)
                $turtle .= "<$nodeUri> <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> <http://rknown.com/data/SemanticType/" . urlencode($stagName) . "> .\r\n";
                // Track semantic type name for declaration
                $semanticTypes[$stagName] = true;
                if (isset($entity['metadata']) && is_array($entity['metadata'])
                    && $deletedDeclared
                    && ($entity['metadata'][$lifecycleKey] ?? null) == 'deleted') {
                    $turtle .= "<$nodeUri> <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> <$deletedTypeUri> .\r\n";
                    $deletedTypeUsed = true;
                }
                
                // Build valuations array matching the JS logic
                $valuations = [];
                
                // desc[] entries become valuations with dc_description predicate, no group, note type
                // Mimics: nodeFinn.withNotes(ValuationNote.fromText(entity.desc.join('\n')))
                // ValuationNote.fromText -> Valuation.createFromLabel("", text, true)
                // -> predicate = dc_description, value = text, type = noteTypes.note, group = null
                if ($isNew && isset($entity['desc']) && is_array($entity['desc']) && count($entity['desc']) > 0) {
                    $descText = implode("\n", $entity['desc']);
                    $valuations[] = [
                        'predicate_uri' => 'http://purl.org/dc/terms/description',
                        'predicate_name' => '',
                        'value' => $descText,
                        'type' => 'http://rknown.com/RKnownNote/Status',
                        'group' => $summaryKey,
                        'timestamp' => $claimDate,
                        'showedInMap' => false
                    ];
                    if (isset($noteKeyUris['initialDescription'])) {
                        $valuations[] = [
                            'predicate_uri' => $noteKeyUris['initialDescription'],
                            'predicate_name' => 'initialDescription',
                            'value' => $descText,
                            'type' => 'http://rknown.com/RKnownNote',
                            'group' => null,
                            'timestamp' => $claimDate,
                            'showedInMap' => false,
                            'metadata' => $noteMetadata
                        ];
                    }
                }
                
                // metadata entries become internal valuations with group set to key name
                // Mimics: Valuation.createWithMetadataGroup(String(value), key)
                // -> predicate = dc_description, type = noteTypes.status, group = key, internal = true
                if (isset($entity['metadata']) && is_array($entity['metadata'])) {
                    foreach ($entity['metadata'] as $key => $value) {
                        $isNoteKey = isset($metadataNoteKeys[$key]);
                        $isEmptyValue = $value === null || $value === ''
                            || (is_string($value) && strtolower(trim($value)) === 'none');
                        if ($key === 'additionalEntity' || ($isNoteKey && $isEmptyValue)) {
                            continue;
                        }
                        // The two date properties never travel this generic path:
                        // they are written below with $writeStamp timestamps, the
                        // precedence rule and provenance metadata (contract §5, §7).
                        if ($key === self::ITEM_DATE_PROPERTY || $key === self::ITEM_ENTERED_KB_PROPERTY) {
                            continue;
                        }
                        $newValuation = [
                            'predicate_uri' => 'http://purl.org/dc/terms/description',
                            'predicate_name' => '',
                            'value' => strval($value),
                            'type' => 'http://rknown.com/RKnownNote/Status',
                            'timestamp' => $claimDate,
                            'showedInMap' => false,
                            'group' => null
                        ];
                        if ($isNoteKey) {
                            $newValuation['type'] = 'http://rknown.com/RKnownNote';
                            $newValuation['predicate_uri'] = $metadataNoteKeys[$key];
                            $newValuation['predicate_name'] = $key;
                            $newValuation['value'] = $value;
                            $newValuation['metadata'] = $noteMetadata;
                        } else {
                            $newValuation['group'] = $key;
                        }
                        $valuations[] = $newValuation;
                        if ($key == $summaryKey && !$isNew && isset($noteKeyUris['summaryUpdate'])) {
                            $valuations[] = [
                                'type' => 'http://rknown.com/RKnownNote',
                                'predicate_uri' => $noteKeyUris['summaryUpdate'],
                                'predicate_name' => 'summaryUpdate',
                                'value' => strval($value),
                                'timestamp' => $claimDate,
                                'metadata' => $noteMetadata,
                                'showedInMap' => false,
                                'group' => null
                            ];
                        }
                    }
                }

                // --- itemDate (contract §5) --------------------------------
                // New node: always write the best available value. Existing node:
                // write only when the candidate beats what the item already has.
                // The note carries $writeStamp, not $claimDate — correctness is
                // enforced here at write time, so the newest write is by
                // construction the best value and latest-wins aggregation picks it.
                if ($candidate['value'] !== null) {
                    $shouldWriteItemDate = $isNew;
                    if (!$isNew && $existingItemDates !== null) {
                        $shouldWriteItemDate = self::isItemDateBetter(
                            $candidate['value'],
                            $existingItemDates[$nodeUri] ?? null
                        );
                    }
                    if ($shouldWriteItemDate) {
                        $itemDateMetadata = ['dateSource' => $candidate['source'], 'srcDocument' => $srcDocument];
                        if ($docCreatedDateSource !== null && $docCreatedDateSource !== '') {
                            $itemDateMetadata['inputSource'] = $docCreatedDateSource;
                        }
                        $valuations[] = [
                            'predicate_uri' => 'http://purl.org/dc/terms/description',
                            'predicate_name' => '',
                            'value' => $candidate['value'],
                            'type' => 'http://rknown.com/RKnownNote/Status',
                            'group' => self::ITEM_DATE_PROPERTY,
                            'timestamp' => $writeStamp,
                            'showedInMap' => false,
                            'metadata' => json_encode($itemDateMetadata)
                        ];
                    }
                }

                // --- itemEnteredKB (contract §7) ---------------------------
                // Written exactly once per node ever, under the $isNew guard, so
                // latest-wins aggregation cannot drift it and no merge rule is needed.
                if ($isNew) {
                    $valuations[] = [
                        'predicate_uri' => 'http://purl.org/dc/terms/description',
                        'predicate_name' => '',
                        'value' => gmdate('Y-m-d', $writeStamp),
                        'type' => 'http://rknown.com/RKnownNote/Status',
                        'group' => self::ITEM_ENTERED_KB_PROPERTY,
                        'timestamp' => $writeStamp,
                        'showedInMap' => false
                    ];
                }

                // Serialize valuations (matching RNode.triplify valuations loop)
                for ($i = 0; $i < count($valuations); $i++) {
                    $val = $valuations[$i];
                    $predUri = $val['predicate_uri'];
                    $predName = $val['predicate_name'];
                    $valValue = $val['value'];
                    $valType = $val['type'];
                    $valGroup = $val['group'];
                    $valTimestamp = $val['timestamp'];
                    $valShowedInMap = $val['showedInMap'] ? 'true' : 'false';
                    $valMetadata = isset($val['metadata']) && $val['metadata'] ? $this->escapeForLiteral($val['metadata']) : null;
                    
                    $noteDesc = '';
                    if ($predUri === 'http://rknown.com/thumbnail') {
                        $noteDesc = '<' . $this->escapeForLiteral($valValue) . '>';
                    } else {
                        $noteDesc = '"' . $this->escapeForLiteral($valValue) . '"';
                    }
                    
                    $bnode = "<_:lNote{$nodeIndex}-{$i}>";
                    $turtle .= "$bnode <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> <http://rknown.com/RKnownNote> .\r\n";
                    if ($valType !== 'http://rknown.com/RKnownNote') {
                        $turtle .= "$bnode <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> <$valType> .\r\n";
                    }
                    if ($valGroup !== null) {
                        $turtle .= "$bnode <http://rknown.com/group> \"" . $this->escapeForLiteral($valGroup) . "\" .\r\n";
                    }
                    if ($valTimestamp !== null) {
                        $turtle .= "$bnode <http://rknown.com/timestamp> $valTimestamp .\r\n";
                    }
                    $turtle .= "$bnode <http://purl.org/dc/terms/description> $noteDesc .\r\n";
                    $turtle .= "$bnode <http://rknown.com/order> " . ($i + 1) . " .\r\n";
                    $turtle .= "$bnode <http://rknown.com/showedInMap> $valShowedInMap .\r\n";
                    if ($valMetadata !== null) {
                        $turtle .= "$bnode <http://rknown.com/metadata> \"$valMetadata\" .\r\n";
                    }
                    
                    $turtle .= "<$nodeUri> <$predUri> $bnode .\r\n";
                    if ($predUri !== 'http://purl.org/dc/terms/description') {
                        $turtle .= "<$predUri> <http://www.w3.org/2000/01/rdf-schema#label> \"" . $this->escapeForLiteral($predName) . "\" .\r\n";
                        $turtle .= "<$predUri> <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> <http://www.w3.org/2002/07/owl#DataProperty> .\r\n";
                        $turtle .= "<$predUri> <http://rknown.com/type> <http://www.w3.org/2002/07/owl#DataProperty> .\r\n";
                    }
                }
                
                // Store in nodeMap for relation lookups
                $this->nodeMap[strval($entityId)] = $nodeUri;
                $nodeIndex++;
            }
        }
        
        // After processing all nodes, declare SemanticType resources used in the graph
        if (!empty($semanticTypes)) {
            foreach (array_keys($semanticTypes) as $stag) {
                $turtle .= "<http://rknown.com/data/SemanticType/" . urlencode($stag) . "> <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> <http://rknown.com/SemanticType> .\r\n";
                $turtle .= "<http://rknown.com/data/SemanticType/" . urlencode($stag) . "> <http://www.w3.org/2000/01/rdf-schema#label> \"" . $this->escapeForLiteral($stag) . "\" .\r\n";
            }
        }
        if ($deletedTypeUsed) {
            $turtle .= "<$deletedTypeUri> <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> <http://www.w3.org/2000/01/rdf-schema#Class> .\r\n";
            $turtle .= "<$deletedTypeUri> <http://www.w3.org/2000/01/rdf-schema#label> \"Deleted\" .\r\n";
        }
        
        // Process relations (matching LlmJsonGraphParser.parse)
        $relIndex = 0;
        if (isset($graphData['relations']) && is_array($graphData['relations'])) {
            
            foreach ($graphData['relations'] as $rel) {
                $turtle .= $this->createRelationTurtle($rel, $relIndex, $timestamp, $graphId);
                $relIndex++;
            }
        }

        if ($docUri) {
            foreach ($this->nodeMap as $nodeUri) {
                $turtle .= $this->createRelationTurtle(['sourceId' => $nodeUri, 'targetId' => $docUri, 'name' => 'mentioned in'], $relIndex, $timestamp, $graphId);
                $relIndex++;
            }
        }

        error_log("Turtle generated for: $accessibleUrl, bytes generated: ".strlen($turtle));
        
        return $turtle;
    }
    
    function createRelationTurtle($rel, $relIndex, $timestamp, $graphId): string
    {
        $simpleLinkUri = 'http://rknown.com/RKnownLink';
        $relatedToPredicate = 'http://rknown.com/relatedTo';
        $sourceUri = isset($rel['sourceId']) && str_starts_with($rel['sourceId'], 'http') ? strval($rel['sourceId']) : (isset($this->nodeMap[strval($rel['sourceId'])]) ? $this->nodeMap[strval($rel['sourceId'])] : null);
        $targetUri = isset($rel['targetId']) && str_starts_with($rel['targetId'], 'http') ? strval($rel['targetId']) : (isset($this->nodeMap[strval($rel['targetId'])]) ? $this->nodeMap[strval($rel['targetId'])] : null);
        $turtle = "";

        if (!$sourceUri || !$targetUri) return '';

        // Determine link URI and name (matching LlmJsonGraphParser logic)
        $relName = isset($rel['name']) ? $rel['name'] : '';
        if (!empty($relName) && $relName !== 'is related to') {
            $linkUri = $this->createUriFromName($relName, 'ObjectProperty');
            $linkName = $relName;
        } else {
            $linkUri = $relatedToPredicate;
            $linkName = '';
        }

        // Relation node URI (mimics RModel.addRelationLink -> creates RKnownRelation node)
        $relationNodeUri = $this->createUriFromName(
                $linkName ?: 'relatedTo',
                'RKnownRelation',
                $graphId
            ) . '/document_mapper.php/' . $relIndex;

        // 1. Relation Node (type RKnownRelation)
        $turtle .= "<$relationNodeUri> <http://rknown.com/type> <http://rknown.com/RKnownRelation> .\r\n";
        $turtle .= "<$relationNodeUri> <http://www.w3.org/2000/01/rdf-schema#label> \"" . $this->escapeForLiteral($linkName) . "\" .\r\n";
        $turtle .= "<$relationNodeUri> <http://purl.org/dc/terms/created> $timestamp .\r\n";
        $turtle .= "<$relationNodeUri> <http://purl.org/dc/terms/modified> $timestamp .\r\n";
        $turtle .= "<$relationNodeUri> <http://rknown.com/predicate> <$linkUri> .\r\n";

        // Predicate definition (ObjectProperty)
        $turtle .= "<$linkUri> <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> <http://www.w3.org/2002/07/owl#ObjectProperty> .\r\n";
        $turtle .= "<$linkUri> <http://rknown.com/type> <http://www.w3.org/2002/07/owl#ObjectProperty> .\r\n";
        $turtle .= "<$linkUri> <http://www.w3.org/2000/01/rdf-schema#label> \"" . $this->escapeForLiteral($linkName) . "\" .\r\n";

        // 2. Simple links: source -> relationNode -> target (Link.triplify)
        $turtle .= "<$sourceUri> <$simpleLinkUri> <$relationNodeUri> .\r\n";
        $turtle .= "<$relationNodeUri> <$simpleLinkUri> <$targetUri> .\r\n";

        // Simple link predicate declarations
        $turtle .= "<$simpleLinkUri> <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> <http://www.w3.org/2002/07/owl#ObjectProperty> .\r\n";
        $turtle .= "<$simpleLinkUri> <http://rknown.com/type> <http://www.w3.org/2002/07/owl#ObjectProperty> .\r\n";
        $turtle .= "<$simpleLinkUri> <http://www.w3.org/2000/01/rdf-schema#label> \"\" .\r\n";

        $turtle.= "<$sourceUri> <$linkUri> <$targetUri> .\r\n";
        
        return $turtle;
    }

    /**
     * Moves an existing graph to a folder within a workspace
     * 
     * @param string $graphId Graph identifier (idName)
     * @param string $folderId Target folder ID
     * @param string $workspaceId Workspace ID; defaults to '_my_'
     * @return bool True on success, false otherwise
     */
    function moveGraphToFolder($graphId, $folderId, $workspaceId = '_my_') {
        $this->lastError = null;
        $ch = curl_init();
        $this->applyCurlTimeouts($ch);
        $headers = [
            'Authorization: ' . $this->token,
            'Content-Type: application/x-www-form-urlencoded'
        ];
        $url = $this->urlBase . 'workspace/' . $workspaceId . '/folders/' . $folderId . '/graphs';
        $payload = http_build_query(['graph' => $graphId]);

        curl_setopt($ch, CURLOPT_HTTPHEADER, $headers);
        curl_setopt($ch, CURLOPT_RETURNTRANSFER, true);
        curl_setopt($ch, CURLOPT_URL, $url);
        curl_setopt($ch, CURLOPT_POST, true);
        curl_setopt($ch, CURLOPT_POSTFIELDS, $payload);

        $result = curl_exec($ch);
        $httpCode = curl_getinfo($ch, CURLINFO_HTTP_CODE);


        if ($httpCode >= 200 && $httpCode < 300) {
            return true;
        } else {
            $this->recordRequestFailure('workspace/' . $workspaceId . '/folders/' . $folderId . '/graphs', $httpCode, $result, curl_error($ch));
            error_log("DocumentMapper::moveGraphToFolder failed. graphId:$graphId, folderId:$folderId, workspaceId:$workspaceId. " . $this->lastError['message']);
            return false;
        }
    }

    /**
     * Saves RDF data to the graph
     */
    function saveGraphData($graphId, $turtleData) {
        $this->lastError = null;
        error_log('Notice: Started saving graph data: ' . $graphId . ', size: ' . strlen($turtleData) . ' bytes.');
        $ch = curl_init();
        $this->applyCurlTimeouts($ch);
        $headers = [
            'Authorization: ' . $this->token,
            'Content-Type: text/turtle; charset=UTF-8'
        ];
        
        curl_setopt($ch, CURLOPT_HTTPHEADER, $headers);
        curl_setopt($ch, CURLOPT_RETURNTRANSFER, true);
        curl_setopt($ch, CURLOPT_URL, $this->urlBase . 'graphs/' . $graphId . '/data?waitForIndexing=true');
        curl_setopt($ch, CURLOPT_POST, true);
        curl_setopt($ch, CURLOPT_POSTFIELDS, $turtleData);
        
        $result = curl_exec($ch);
        $httpCode = curl_getinfo($ch, CURLINFO_HTTP_CODE);
        
        if ($httpCode >= 200 && $httpCode < 300) {
            error_log("Notice: Saved graph data: " . $graphId);
            return true;
        } else {
            $this->recordRequestFailure('graphs/' . $graphId . '/data', $httpCode, $result, curl_error($ch));
            error_log("DocumentMapper::saveGraphData failed. graphId:$graphId. " . $this->lastError['message']);
            return false;
        }
    }
}
?>
