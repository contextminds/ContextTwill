<?php

/** Request-local limits; server settings and existing compression defaults are never changed. */
final class PreprocessingLimits
{
    public static function defaults(array $settings): array
    {
        $optimize = $settings['docmap_optimize'] ?? [];
        return [
            'maxDocSize' => $optimize['max_doc_size'] ?? 15 * 1024 * 1024,
            'maxPages' => $optimize['max_pages'] ?? 50,
            'overlappingPages' => $optimize['overlapping_pages'] ?? 2,
            'maxOutputTokensPerChunk' => 15000,
            'maxOutputTokens' => 150000,
        ];
    }

    /** Validate decimal query strings before casting, so oversized numbers cannot overflow. */
    public static function fromQuery(array $query, array $settings): array
    {
        $overrides = [];
        foreach (self::defaults($settings) as $name => $ceiling) {
            if (!array_key_exists($name, $query)) {
                continue;
            }
            $raw = $query[$name];
            if (!is_string($raw) || !preg_match('/\A[0-9]+\z/', $raw)) {
                throw new InvalidArgumentException("Invalid parameter $name: expected a decimal integer.");
            }
            $digits = ltrim($raw, '0');
            $digits = $digits === '' ? '0' : $digits;
            $maximum = (string)$ceiling;
            if (strlen($digits) > strlen($maximum)
                || (strlen($digits) === strlen($maximum) && strcmp($digits, $maximum) > 0)) {
                throw new InvalidArgumentException("Invalid parameter $name: must not exceed $maximum.");
            }
            if ($digits === '0' && $name !== 'overlappingPages') {
                throw new InvalidArgumentException("Invalid parameter $name: must be positive.");
            }
            $overrides[$name] = (int)$digits;
        }
        return $overrides;
    }
}
