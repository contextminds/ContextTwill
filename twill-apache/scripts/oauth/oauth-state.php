<?php

use Nette\Caching\Cache;
use Nette\Caching\Storages\FileStorage;

class TwillOAuthState
{
    private Cache $cache;
    private string $directory;

    public function __construct(string $directory)
    {
        if (strpos($directory, '/') !== 0 || is_link($directory)) {
            throw new RuntimeException('Invalid OAuth cache directory.');
        }
        if (!is_dir($directory) && !@mkdir($directory, 0700) && !is_dir($directory)) {
            throw new RuntimeException('Cannot create the OAuth cache directory.');
        }
        $resolved = realpath($directory);
        $docroot = realpath($_SERVER['DOCUMENT_ROOT'] ?? '') ?: realpath(__DIR__ . '/../..');
        $permissions = fileperms($directory);
        if ($resolved === false || is_link($directory) || $permissions === false || ($permissions & 0077) !== 0 ||
            $resolved === $docroot || strpos($resolved, $docroot . '/') === 0 || !is_writable($resolved)) {
            throw new RuntimeException('OAuth cache directory must be private and outside the document root.');
        }
        $this->directory = $resolved;
        $this->cache = new Cache(new FileStorage($resolved), 'Twill MCP OAuth');
    }

    public function get(string $key): ?array
    {
        return $this->cache->load($key);
    }

    public function save(string $key, array $value, int $ttl): void
    {
        $this->cache->save($key, $value, [Cache::Expire => "$ttl seconds"]);
        if ($this->get($key) !== $value) {
            throw new RuntimeException('Cannot write OAuth cache entry.');
        }
    }

    public function remove(string $key): void
    {
        $this->cache->remove($key);
        if ($this->get($key) !== null) {
            throw new RuntimeException('Cannot consume OAuth cache entry.');
        }
    }

    public function locked(callable $operation)
    {
        // Use a stable lock file. Nette locks each cache operation independently.
        $lock = fopen($this->directory . '/oauth.lock', 'c');
        if ($lock === false) {
            throw new RuntimeException('Cannot open the OAuth state lock.');
        }
        try {
            if (!flock($lock, LOCK_EX)) {
                throw new RuntimeException('Cannot lock OAuth state.');
            }
            return $operation();
        } finally {
            fclose($lock);
        }
    }
}
