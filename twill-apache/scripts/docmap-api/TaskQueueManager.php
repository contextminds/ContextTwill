<?php
/**
 * PostgreSQL-backed task queue manager.
 *
 * Responsibilities:
 * - Connect to PostgreSQL (using PDO) via environment variables or optional settings.
 * - Ensure the queue table exists on first use.
 * - Enqueue new tasks (currently: llm_mapping) with payload and scope key.
 * - Provide low-level helpers for the Worker to claim tasks with FOR UPDATE SKIP LOCKED.
 */

require_once __DIR__ . '/TaskResultFiles.php';

class TaskQueueManager
{
    /** @var PDO */
    private $pdo;
    /** @var array */
    private $settings = [];

    public function __construct($settings = [])
    {
        $this->settings = is_array($settings) ? $settings : [];
        $this->pdo = $this->connect($settings);
        $this->ensureSchema();
    }

    public function getPdo(): PDO
    {
        return $this->pdo;
    }

    /**
     * Resolves DSN/user/pass from $settings and environment variables.
     * Pure (no I/O) so it can be unit tested without a live PostgreSQL
     * connection — see TaskQueueManagerConnectionParamsTest.
     *
     * @return array{dsn: string, user: mixed, pass: mixed}
     */
    public static function resolveConnectionParams(array $settings): array
    {
        // Prefer explicit settings if provided, otherwise use ENV variables
        $dsn = $settings['pg_dsn'] ?? getenv('PG_DSN');
        $user = $settings['pg_user'] ?? getenv('PGUSER') ?: getenv('PG_USER');
        $pass = $settings['pg_password'] ?? getenv('PGPASSWORD') ?: getenv('PG_PASSWORD');

        if (!$dsn) {
            // Compose DSN from parts. pg_port is the one exception to the
            // "settings wins over env" rule above: PGPORT, when set, always
            // takes priority over $settings['pg_port'] — the env var is not
            // merely a fallback for an unset setting.
            $host = $settings['pg_host'] ?? getenv('PGHOST') ?: '127.0.0.1';
            $port = getenv('PGPORT') ?: ($settings['pg_port'] ?? '5432');
            $db   = $settings['pg_database'] ?? getenv('PGDATABASE') ?: 'postgres';
            $dsn = "pgsql:host={$host};port={$port};dbname={$db};";
        }

        return ['dsn' => $dsn, 'user' => $user, 'pass' => $pass];
    }

    private function connect($settings): PDO
    {
        $params = self::resolveConnectionParams($settings);

        $options = [
            PDO::ATTR_ERRMODE => PDO::ERRMODE_EXCEPTION,
            PDO::ATTR_DEFAULT_FETCH_MODE => PDO::FETCH_ASSOC,
            PDO::ATTR_EMULATE_PREPARES => false,
        ];

        return new PDO($params['dsn'], $params['user'], $params['pass'], $options);
    }

    private function ensureSchema(): void
    {
        $sql = <<<SQL
        CREATE TABLE IF NOT EXISTS task_queue (
            id              BIGSERIAL PRIMARY KEY,
            shared_id       TEXT,
            task_type       TEXT NOT NULL,
            scope           TEXT,
            status          TEXT NOT NULL DEFAULT 'pending', -- pending | in_progress | completed | failed
            payload         JSONB NOT NULL,
            user_id         TEXT,
            attempts        INTEGER NOT NULL DEFAULT 0,
            available_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
            created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
            updated_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
            started_at      TIMESTAMPTZ,
            finished_at     TIMESTAMPTZ,
            locked_by       TEXT,
            last_error      TEXT,
            external_task_id TEXT
        );
        ALTER TABLE task_queue ADD COLUMN IF NOT EXISTS shared_id TEXT;
        ALTER TABLE task_queue ADD COLUMN IF NOT EXISTS finished_at TIMESTAMPTZ;
        ALTER TABLE task_queue ADD COLUMN IF NOT EXISTS user_id TEXT;
        ALTER TABLE task_queue ADD COLUMN IF NOT EXISTS heartbeat_at TIMESTAMPTZ;
        CREATE UNIQUE INDEX IF NOT EXISTS idx_task_queue_shared_id ON task_queue(shared_id);
        CREATE INDEX IF NOT EXISTS idx_task_queue_lookup ON task_queue(task_type, status, available_at);
        CREATE INDEX IF NOT EXISTS idx_task_queue_scope ON task_queue(task_type, scope, status);
        SQL;

        // CREATE TABLE IF NOT EXISTS is not concurrency-safe when several fresh
        // workers try to create BIGSERIAL's sequence at exactly the same time.
        // Serialize schema initialization across all processes using a
        // transaction-scoped PostgreSQL advisory lock.
        $this->pdo->beginTransaction();
        try {
            $this->pdo->exec('SELECT pg_advisory_xact_lock(1414676812)');

            // Split on ';' and execute each statement separately.
            foreach (array_filter(array_map('trim', explode(';', $sql))) as $stmt) {
                if ($stmt !== '') {
                    $this->pdo->exec($stmt);
                }
            }

            $this->pdo->commit();
        } catch (Throwable $e) {
            if ($this->pdo->inTransaction()) {
                $this->pdo->rollBack();
            }
            throw $e;
        }
    }

    public function scopeKey($scopes)
    {
        if (is_array($scopes)) {
            $flat = $scopes;
        } else {
            $flat = [$scopes];
        }
        // Normalize: trim, unique, sort and join. Scope ids are case-sensitive
        // (workspace ids may differ only by case), so only fixed tokens are
        // canonicalized: the 'workspace:' prefix and the bare 'user'/'default'
        // scopes.
        $flat = array_map(function ($s) {
            $s = trim((string)$s);
            if (stripos($s, 'workspace:') === 0) {
                return 'workspace:' . substr($s, strlen('workspace:'));
            }
            $lower = strtolower($s);
            if ($lower === 'user' || $lower === 'default') {
                return $lower;
            }
            return $s;
        }, $flat);
        $flat = array_values(array_unique($flat));
        sort($flat);
        return implode(',', $flat);
    }

    /**
     * Enqueue an LLM mapping task.
     * Returns a shared string id suitable for external polling.
     */
    public function enqueue_llm_mapping($graphId, $fileName, $scopes, $options, $plainText = null, $documentName = null, $userToken = null, $documentCreatedDate = null, $userId = null, $customizationDoc = null, $documentCreatedDateSource = null, array $preprocessing = []): string
    {
        $scope = $this->scopeKey($scopes);
        $payload = [
            'graphId' => $graphId, // id of the graph where the document will be extracted into
            'filename' => $fileName, // compatibility alias; source file for new tasks, extraction-ready file for legacy rows
            'sourceFileName' => $fileName, // uploaded source; its presence distinguishes new preprocessing-aware payloads
            'scopes' => $scopes, // array of either 'user' or 'workspace:{ws_id}
            'options' => $options, // parameters for LLM extraction
            'plainText' => $plainText, // optional source text of the document
            'documentName' => $documentName, // human readable name of the document
            'docCreatedDate' => $documentCreatedDate, // unix epoch timestamp in SECONDS (integer), validated at ingest
            'docCreatedDateSource' => $documentCreatedDateSource, // how the client obtained docCreatedDate; null when not supplied
            'userToken' => $userToken, // auth token to use for LLM services (temporary hack for prototype purposes)
            'customization' => $customizationDoc, // workspace settings snapshot taken at enqueue time (null for legacy/personal)
        ];
        if ($preprocessing) {
            $payload['preprocessing'] = $preprocessing;
        }
        return $this->enqueue_task('llm_mapping', $scope, $payload, $userId);
    }

    /**
     * Generic enqueue for any task type.
     * Returns a shared string id suitable for external polling.
     */
    public function enqueue_task(string $taskType, ?string $scope, array $payload, ?string $userId = null): string
    {
        $scopeVal = $scope === null || $scope === '' ? 'default' : $this->scopeKey($scope);
        if ($userId === '') $userId = null;

        // Generate a hard-to-guess shared id for external polling
        $attempts = 0;
        while (true) {
            $attempts++;
            $sharedId = bin2hex(random_bytes(18)); // 36-char hex
            try {
                $sql = "INSERT INTO task_queue (shared_id, task_type, scope, status, payload, user_id) VALUES (:shared_id, :task_type, :scope, 'pending', :payload::jsonb, :user_id) RETURNING shared_id";
                $stmt = $this->pdo->prepare($sql);
                $stmt->execute([
                    ':shared_id' => $sharedId,
                    ':task_type' => $taskType,
                    ':scope' => $scopeVal,
                    ':payload' => json_encode($payload, JSON_UNESCAPED_UNICODE),
                    ':user_id' => $userId,
                ]);
                $row = $stmt->fetch(PDO::FETCH_ASSOC);
                return (string)$row['shared_id'];
            } catch (PDOException $e) {
                // Unique violation; retry with a new id (should be extremely rare)
                if ($e->getCode() === '23505' && $attempts < 5) {
                    continue;
                }
                throw $e;
            }
        }
    }

    /**
     * Seconds without a heartbeat after which an in_progress task's worker is
     * presumed dead. Never below the longest single backend request a worker
     * can block on (plus connect time and a margin), so raising a
     * cm_backend_*_timeout cannot make a healthy worker look dead.
     */
    public static function heartbeatTimeoutSeconds(array $settings): int
    {
        $longestCall = max(
            (int)($settings['cm_backend_timeout'] ?? 300),
            (int)($settings['cm_backend_upload_timeout'] ?? 300),
            (int)($settings['cm_backend_optimize_timeout'] ?? 120),
            (int)($settings['cm_backend_compress_timeout'] ?? 600),
            (int)($settings['cm_backend_status_timeout'] ?? 60)
        ) + (int)($settings['cm_backend_connect_timeout'] ?? 30);
        return max((int)($settings['llm_task_heartbeat_timeout_seconds'] ?? 900), $longestCall + 300);
    }

    /**
     * Fail in_progress tasks whose worker is gone, so their scope can run its
     * next task: no heartbeat for heartbeatTimeoutSeconds() (the worker died,
     * was restarted, or is wedged), or running longer than
     * llm_task_timeout_seconds overall. Rows that predate the heartbeat column
     * count from started_at.
     *
     * @return array<int, array{id: int, shared_id: string, task_type: string, payload: array, last_error: string}>
     *         the reaped rows, so the caller can clean up after them
     */
    public function reap_stale_tasks(string $taskType): array
    {
        $timeoutSeconds = (int)($this->settings['llm_task_timeout_seconds'] ?? 3600);
        $staleSeconds = self::heartbeatTimeoutSeconds($this->settings);
        $statement = $this->pdo->prepare("UPDATE task_queue
            SET status = 'failed', attempts = attempts + 1, updated_at = NOW(),
                finished_at = NOW(),
                last_error = CASE
                    WHEN started_at < NOW() - (:timeout_seconds * INTERVAL '1 second') THEN :timeout_error
                    ELSE :stale_error
                END
            WHERE task_type = :tt
              AND status = 'in_progress'
              AND started_at IS NOT NULL
              AND (started_at < NOW() - (:timeout_seconds * INTERVAL '1 second')
                   OR COALESCE(heartbeat_at, started_at) < NOW() - (:stale_seconds * INTERVAL '1 second'))
            RETURNING id, shared_id, task_type, payload, last_error");
        $statement->execute([
            ':tt' => $taskType,
            ':timeout_seconds' => $timeoutSeconds,
            ':stale_seconds' => $staleSeconds,
            ':timeout_error' => "Auto-failed: in_progress timeout ({$timeoutSeconds}s)",
            ':stale_error' => "Auto-failed: no worker heartbeat for {$staleSeconds}s (worker lost)",
        ]);
        $rows = $statement->fetchAll(PDO::FETCH_ASSOC);
        foreach ($rows as &$row) {
            $row['id'] = (int)$row['id'];
            $decoded = is_string($row['payload']) ? json_decode($row['payload'], true) : $row['payload'];
            $row['payload'] = is_array($decoded) ? $decoded : [];
        }
        unset($row);
        return $rows;
    }

    /**
     * Record that $workerId is still working on task $id. Returns false when
     * the row is no longer this worker's in_progress task — cancelled,
     * reaped, or finished — and the worker must then stop without writing
     * any result.
     */
    public function heartbeat(int $id, string $workerId): bool
    {
        $statement = $this->pdo->prepare("UPDATE task_queue SET heartbeat_at = NOW()
            WHERE id = :id AND status = 'in_progress' AND locked_by = :w");
        $statement->execute([':id' => $id, ':w' => $workerId]);
        return $statement->rowCount() > 0;
    }

    /**
     * Claim the next available task for given type with optional additional WHERE condition.
     * Ensures no other in-progress task with the same scope exists (for llm_mapping) by using NOT EXISTS.
     * Stale tasks are not reaped here: the worker calls reap_stale_tasks()
     * first, so it can clean up after the tasks it fails.
     */
    public function claim_next_llm_mapping(string $workerId, string $taskType = 'llm_mapping')
    {
        $this->pdo->beginTransaction();
        try {
            $sql = "
                SELECT id, payload, scope, task_type
                FROM task_queue t
                WHERE t.task_type = :tt
                  AND t.status = 'pending'
                  AND t.available_at <= NOW()
                  AND NOT EXISTS (
                    SELECT 1 FROM task_queue t2
                    WHERE t2.task_type = :tt
                      AND t2.scope = t.scope
                      AND t2.status = 'in_progress'
                  )
                  AND NOT EXISTS (
                    SELECT 1 FROM task_queue t3
                    WHERE t3.task_type = :tt
                      AND t3.scope = t.scope
                      AND t3.status = 'pending'
                      AND t3.id < t.id
                  )
                ORDER BY t.id
                FOR UPDATE SKIP LOCKED
                LIMIT 1
            ";
            $stmt = $this->pdo->prepare($sql);
            $stmt->execute([':tt' => $taskType]);
            $row = $stmt->fetch(PDO::FETCH_ASSOC);

            if (!$row) {
                $this->pdo->commit();
                return null;
            }

            // Try to mark in_progress, but only if no in-progress exists for the same scope
            $update = $this->pdo->prepare("UPDATE task_queue t
                SET status='in_progress', started_at=NOW(), updated_at=NOW(), heartbeat_at=NOW(), locked_by=:w
                WHERE t.id=:id AND NOT EXISTS (
                    SELECT 1 FROM task_queue t2
                    WHERE t2.task_type = :tt
                      AND t2.scope = t.scope
                      AND t2.status = 'in_progress'
                )");
            $update->execute([':w' => $workerId, ':id' => $row['id'], ':tt' => $taskType]);
            if ($update->rowCount() === 0) {
                // Could not take due to scope already in progress; release and skip
                $this->pdo->commit();
                return null;
            }

            $this->pdo->commit();
            $row['payload'] = json_decode($row['payload'], true);
            return $row; // ['id' => ..., 'payload' => [...], 'scope' => '...', 'task_type' => '...']
        } catch (Throwable $e) {
            if ($this->pdo->inTransaction()) {
                $this->pdo->rollBack();
            }
            throw $e;
        }
    }

    /**
     * Complete an in_progress task. With $workerId, only that worker's claim
     * can complete it. Returns false when the row was no longer in progress
     * (cancelled or reaped meanwhile): the late result is not recorded.
     */
    public function mark_completed(int $id, $externalTaskId = null, ?string $workerId = null): bool
    {
        $stmt = $this->pdo->prepare("UPDATE task_queue SET status='completed', updated_at=NOW(), finished_at=NOW(), external_task_id = COALESCE(:ext, external_task_id)
            WHERE id=:id AND status = 'in_progress'" . ($workerId !== null ? ' AND locked_by = :w' : ''));
        $params = [':id' => $id, ':ext' => $externalTaskId];
        if ($workerId !== null) {
            $params[':w'] = $workerId;
        }
        $stmt->execute($params);
        return $stmt->rowCount() > 0;
    }

    /** Persist the current document-processing phase in the existing JSONB payload. */
    public function set_processing_phase_by_id(int $id, string $phase): void
    {
        $allowed = ['optimizing', 'compressing', 'extracting'];
        if (!in_array($phase, $allowed, true)) {
            throw new InvalidArgumentException('Unsupported task processing phase: ' . $phase);
        }
        $stmt = $this->pdo->prepare("UPDATE task_queue
            SET payload = jsonb_set(payload, '{processingPhase}', to_jsonb(CAST(:phase AS text)), true),
                updated_at = NOW()
            WHERE id = :id");
        $stmt->execute([':id' => $id, ':phase' => $phase]);
    }

    /**
     * Fail (or reschedule) an in_progress task. With $workerId, only that
     * worker's claim can fail it. Returns true only when this call failed it
     * terminally; false for a reschedule or when the row was no longer in
     * progress (cancelled or reaped, whose reason is then kept).
     */
    public function mark_failed_with_backoff(int $id, string $errorMsg, int $maxAttempts = 1, ?string $workerId = null): bool
    {
        // Increment attempts, and either set failed terminally or schedule retry with backoff.
        $sql = <<<SQL
        UPDATE task_queue
        SET 
            attempts = attempts + 1,
            status = CASE WHEN attempts + 1 >= :max THEN 'failed' ELSE 'pending' END,
            last_error = :err,
            updated_at = NOW(),
            finished_at = CASE WHEN attempts + 1 >= :max THEN NOW() ELSE finished_at END,
            available_at = CASE
                WHEN attempts + 1 >= :max THEN available_at
                ELSE NOW() + ((POWER(2, GREATEST(attempts,1))) || ' minutes')::interval
            END
        WHERE id = :id AND status = 'in_progress'
        SQL;
        $params = [':id' => $id, ':err' => mb_substr($errorMsg, 0, 8000), ':max' => $maxAttempts];
        if ($workerId !== null) {
            $sql .= ' AND locked_by = :w';
            $params[':w'] = $workerId;
        }
        $stmt = $this->pdo->prepare($sql . ' RETURNING status');
        $stmt->execute($params);
        return $stmt->fetchColumn() === 'failed';
    }

    /**
     * List tasks of a given type for a scope, newest first.
     * The scope input is normalized the same way as on enqueue.
     * When $userId is given, only rows enqueued by that user are returned
     * (used to restrict the shared 'user' scope to the caller's own tasks).
     * Returns rows with timestamps, status and decoded payload.
     */
    public function list_tasks_by_scope(string $taskType, $scopes, int $limit = 500, ?string $userId = null): array
    {
        $scope = $this->scopeKey($scopes);
        $sql = "SELECT shared_id, status, created_at, started_at, finished_at, payload
                FROM task_queue
                WHERE task_type = :tt AND scope = :scope"
                . ($userId !== null ? " AND user_id = :uid" : "") . "
                ORDER BY id DESC
                LIMIT :lim";
        $stmt = $this->pdo->prepare($sql);
        $stmt->bindValue(':tt', $taskType);
        $stmt->bindValue(':scope', $scope);
        if ($userId !== null) {
            $stmt->bindValue(':uid', $userId);
        }
        $stmt->bindValue(':lim', $limit, PDO::PARAM_INT);
        $stmt->execute();
        $rows = $stmt->fetchAll(PDO::FETCH_ASSOC);
        foreach ($rows as &$row) {
            if (isset($row['payload']) && is_string($row['payload'])) {
                $decoded = json_decode($row['payload'], true);
                if (json_last_error() === JSON_ERROR_NONE) {
                    $row['payload'] = $decoded;
                }
            }
        }
        unset($row);
        return $rows;
    }

    /** Validate the entire owner-scoped batch before removing any known result or row. */
    public function delete_completed_mapping_tasks(array $taskIds, string $userId, ?TaskResultFiles $files = null): array
    {
        if ($userId === '' || !$taskIds || count($taskIds) > 100) {
            throw new TaskCleanupException('A user and 1 to 100 task IDs are required.', 400);
        }
        foreach ($taskIds as $id) {
            if (!is_string($id) || !preg_match('/\A[a-f0-9]{36}\z/', $id)) {
                throw new TaskCleanupException('Invalid shared task ID.', 400);
            }
        }
        $taskIds = array_values(array_unique($taskIds));
        sort($taskIds, SORT_STRING);
        $files = $files ?? new TaskResultFiles();
        $this->pdo->beginTransaction();
        try {
            $placeholders = implode(',', array_fill(0, count($taskIds), '?'));
            $statement = $this->pdo->prepare("SELECT shared_id, user_id, status, finished_at, external_task_id
                FROM task_queue WHERE task_type = ? AND shared_id IN ($placeholders)
                ORDER BY shared_id FOR UPDATE");
            $statement->execute(array_merge(['llm_mapping'], $taskIds));
            $rows = [];
            foreach ($statement->fetchAll(PDO::FETCH_ASSOC) as $row) {
                $rows[$row['shared_id']] = $row;
            }
            // Check every owner first, so a mixed batch never partially deletes authorized rows.
            foreach ($rows as $row) {
                if ($row['user_id'] === null || (string)$row['user_id'] !== $userId) {
                    throw new TaskCleanupException('Task does not belong to the authenticated user.', 403);
                }
            }
            $paths = [];
            foreach ($rows as $id => $row) {
                if (!in_array($row['status'], ['completed', 'failed'], true) || empty($row['finished_at'])) {
                    throw new TaskCleanupException('Task has not finished.', 409);
                }
                $paths[$id] = $files->paths($row);
                $files->assertFinished($paths[$id]);
            }
            $delete = $this->pdo->prepare('DELETE FROM task_queue WHERE shared_id = :sid AND user_id = :uid AND task_type = :tt');
            $results = [];
            foreach ($taskIds as $id) {
                if (!isset($rows[$id])) {
                    $results[] = ['taskId' => $id, 'status' => 'alreadyAbsent'];
                    continue;
                }
                try {
                    $files->remove($paths[$id]);
                } catch (Throwable $e) {
                    // Keep diagnostics free of paths, result content and payload tokens.
                    $results[] = ['taskId' => $id, 'status' => 'error', 'error' => 'Task result cleanup failed.'];
                    continue;
                }
                $delete->execute([':sid' => $id, ':uid' => $userId, ':tt' => 'llm_mapping']);
                $results[] = ['taskId' => $id, 'status' => 'deleted'];
            }
            $this->pdo->commit();
            return $results;
        } catch (Throwable $e) {
            if ($this->pdo->inTransaction()) {
                $this->pdo->rollBack();
            }
            throw $e;
        }
    }

    /**
     * Cancel the caller's own unfinished tasks: pending and in_progress rows
     * become failed with last_error 'Cancelled by user'. A running worker
     * learns of it at its next heartbeat and stops without saving a graph;
     * the backend extraction itself cannot be cancelled and runs to its end.
     * Ownership is checked for the whole batch first (403, nothing changed).
     *
     * @return array<int, array> per requested id, in request order:
     *   {taskId, status: 'cancelled', previousState, graphId}
     *   | {taskId, status: 'alreadyFinished', state} | {taskId, status: 'alreadyAbsent'}
     */
    public function cancel_mapping_tasks(array $taskIds, string $userId, string $taskType = 'llm_mapping'): array
    {
        if ($userId === '' || !$taskIds || count($taskIds) > 100) {
            throw new TaskCleanupException('A user and 1 to 100 task IDs are required.', 400);
        }
        foreach ($taskIds as $id) {
            if (!is_string($id) || !preg_match('/\A[a-f0-9]{36}\z/', $id)) {
                throw new TaskCleanupException('Invalid shared task ID.', 400);
            }
        }
        $taskIds = array_values(array_unique($taskIds));
        $this->pdo->beginTransaction();
        try {
            $placeholders = implode(',', array_fill(0, count($taskIds), '?'));
            $statement = $this->pdo->prepare("SELECT shared_id, user_id, status, payload
                FROM task_queue WHERE task_type = ? AND shared_id IN ($placeholders)
                ORDER BY shared_id FOR UPDATE");
            $statement->execute(array_merge([$taskType], $taskIds));
            $rows = [];
            foreach ($statement->fetchAll(PDO::FETCH_ASSOC) as $row) {
                $rows[$row['shared_id']] = $row;
            }
            foreach ($rows as $row) {
                if ($row['user_id'] === null || (string)$row['user_id'] !== $userId) {
                    throw new TaskCleanupException('Task does not belong to the authenticated user.', 403);
                }
            }
            $cancel = $this->pdo->prepare("UPDATE task_queue
                SET status = 'failed', attempts = attempts + 1, updated_at = NOW(), finished_at = NOW(),
                    last_error = 'Cancelled by user'
                WHERE shared_id = :sid AND task_type = :tt AND status IN ('pending', 'in_progress')");
            $results = [];
            foreach ($taskIds as $id) {
                $row = $rows[$id] ?? null;
                if ($row === null) {
                    $results[] = ['taskId' => $id, 'status' => 'alreadyAbsent'];
                    continue;
                }
                if (!in_array($row['status'], ['pending', 'in_progress'], true)) {
                    $results[] = ['taskId' => $id, 'status' => 'alreadyFinished', 'state' => $row['status']];
                    continue;
                }
                $cancel->execute([':sid' => $id, ':tt' => $taskType]);
                $payload = is_string($row['payload']) ? json_decode($row['payload'], true) : $row['payload'];
                $results[] = [
                    'taskId' => $id,
                    'status' => 'cancelled',
                    'previousState' => $row['status'],
                    'graphId' => is_array($payload) ? ($payload['graphId'] ?? null) : null,
                ];
            }
            $this->pdo->commit();
            return $results;
        } catch (Throwable $e) {
            if ($this->pdo->inTransaction()) {
                $this->pdo->rollBack();
            }
            throw $e;
        }
    }

    /**
     * Set external_task_id early, without changing scope/payload/status.
     */
    public function set_external_task_id_by_id(int $id, string $externalTaskId): void
    {
        $stmt = $this->pdo->prepare("UPDATE task_queue SET external_task_id = :ext, updated_at = NOW() WHERE id = :id");
        $stmt->execute([':id' => $id, ':ext' => $externalTaskId]);
    }

    /**
     * Reset the task queue by dropping the task_queue table.
     */
    public function reset(): void
    {
        $this->pdo->exec("DROP TABLE IF EXISTS task_queue");
    }
}
