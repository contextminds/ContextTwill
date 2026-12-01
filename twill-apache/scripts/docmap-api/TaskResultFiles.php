<?php

/** Expected request failure during explicit task cleanup, without internal path diagnostics. */
final class TaskCleanupException extends RuntimeException {}

/** Operates only on result files derived from authorized persisted task identifiers. */
class TaskResultFiles
{
    private string $directory;

    public function __construct(?string $directory = null)
    {
        $resolved = realpath($directory ?? sys_get_temp_dir());
        if ($resolved === false || !is_dir($resolved)) {
            throw new RuntimeException('Task result directory is unavailable.');
        }
        $this->directory = rtrim($resolved, '/\\');
    }

    public function paths(array $row): array
    {
        $ids = [$row['shared_id']];
        if (isset($row['external_task_id']) && $row['external_task_id'] !== '') {
            $ids[] = $row['external_task_id'];
        }
        $paths = [];
        foreach (array_unique($ids) as $id) {
            if (!is_string($id) || !preg_match('/\A[A-Za-z0-9_-]{1,128}\z/', $id)) {
                throw new RuntimeException('Persisted task result identifier is invalid.');
            }
            $paths[] = $this->directory . DIRECTORY_SEPARATOR . $id . '.json.php';
        }
        return $paths;
    }

    /** A terminal queue record must not erase a result that still reports active processing. */
    public function assertFinished(array $paths): void
    {
        foreach ($paths as $path) {
            if (!$this->exists($path)) {
                continue;
            }
            $content = @file_get_contents($path);
            if ($content === false) {
                throw new RuntimeException('Cannot read task result.');
            }
            $result = json_decode($content, true);
            if (!is_array($result) || !in_array($result['state'] ?? null, ['finished', 'error', 'failed', 'timeout', 'completed'], true)) {
                throw new TaskCleanupException('Task result is still active or its completion is unknown.', 409);
            }
        }
    }

    /** Recheck each path before removal; a failed unlink leaves its row available for retry. */
    public function remove(array $paths): void
    {
        foreach ($paths as $path) {
            $this->assertFinished([$path]);
            if ($this->exists($path) && !$this->unlink($path)) {
                throw new RuntimeException('Cannot remove task result.');
            }
        }
    }

    protected function unlink(string $path): bool
    {
        return @unlink($path);
    }

    private function exists(string $path): bool
    {
        clearstatcache(true, $path);
        if (dirname($path) !== $this->directory || is_link($path)) {
            throw new RuntimeException('Unsafe task result path.');
        }
        if (!file_exists($path)) {
            return false;
        }
        if (!is_file($path) || realpath($path) !== $path) {
            throw new RuntimeException('Unsafe task result path.');
        }
        return true;
    }
}
