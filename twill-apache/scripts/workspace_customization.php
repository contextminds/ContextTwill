<?php
/**
 * Per-workspace customization document (customization.json).
 *
 * The document conforms to twill-apache/lifecycle/customization.schema.json and
 * is stored whole in the CM backend, fetched via GET workspace/{id}/settings.
 * This class fetches (with a short per-workspace cache), minimally validates,
 * and exposes the domain vocabulary through role/kind-based accessors.
 *
 * Dependency-free by design: it is included from cm_backend_client.php,
 * tool-service.php and document_mapper.php, so it must not require anything.
 * $backend is duck-typed (needs curl_get_json), $cache is duck-typed
 * (needs get($key) / set($key, $value, $duration) — RequestCache matches).
 *
 * Invalid, empty, or unfetchable documents fall back to the bundled board
 * defaults (scripts/default.customization.json) so unprovisioned workspaces
 * keep today's behavior. isFallback() reports which mode an instance is in.
 */
class WorkspaceCustomization
{
    const SUPPORTED_SCHEMA_MAJOR = 1;
    const CACHE_NAMESPACE = 'workspace-customization';
    const CACHE_TTL = '120 seconds';
    const KB_KINDS = ['organizational', 'personal'];

    private const FRAMING = [
        'organizational' => [
            'graphName' => 'the company knowledge graph',
            'implicitWriteValue' => 'would be valuable to other team members in future queries',
            'strategySubject' => "the company's long-term strategic context",
            'ownerFallback' => 'the organization',
            'clientNameFallback' => 'unknown organization (ask if needed)',
            'documents' => "the organization's documents",
        ],
        'personal' => [
            'graphName' => 'the personal knowledge graph',
            'implicitWriteValue' => 'is worth keeping for future conversations',
            'strategySubject' => "%s's long-term goals and context",
            'ownerFallback' => 'the owner of this knowledge base',
            'clientNameFallback' => 'unknown person (ask if needed)',
            'documents' => "the knowledge base owner's documents",
        ],
    ];

    private $doc;
    private $fallback;

    private static $defaultsInstance = null;

    private function __construct(array $doc, bool $fallback)
    {
        $this->doc = $doc;
        $this->fallback = $fallback;
    }

    static function defaults()
    {
        if (self::$defaultsInstance === null) {
            $raw = @file_get_contents(__DIR__ . '/default.customization.json');
            $doc = $raw === false ? null : json_decode($raw, true);
            if (!self::isValidDocument($doc)) {
                // Guarded by a static test; keep the service alive regardless.
                error_log('WorkspaceCustomization: bundled default.customization.json is missing or invalid');
                $doc = ['model' => ['itemTypes' => [], 'nodeProperties' => []]];
            }
            self::$defaultsInstance = new self($doc, true);
        }
        return self::$defaultsInstance;
    }

    static function isValidDocument($doc)
    {
        if (!is_array($doc)) return false;
        if (!isset($doc['model']['itemTypes']) || !is_array($doc['model']['itemTypes']) || empty($doc['model']['itemTypes'])) return false;
        if (!isset($doc['model']['nodeProperties']) || !is_array($doc['model']['nodeProperties']) || empty($doc['model']['nodeProperties'])) return false;
        if (isset($doc['schemaVersion'])) {
            if (!is_string($doc['schemaVersion']) || !preg_match('/^(\d+)\./', $doc['schemaVersion'], $m)) return false;
            if ((int)$m[1] !== self::SUPPORTED_SCHEMA_MAJOR) return false;
        }
        return true;
    }

    static function fromArray($doc)
    {
        if (!self::isValidDocument($doc)) {
            return self::defaults();
        }
        return new self($doc, false);
    }

    /**
     * Fetch the customization for a workspace. Personal scopes (null, '',
     * '_my_', 'user') have no settings document and get the defaults
     * immediately. Fetch failures and invalid documents are logged and fall
     * back to defaults WITHOUT caching, so a later first PUT is picked up on
     * the next request.
     */
    static function forWorkspace($backend, $workspaceId, $cache = null)
    {
        if (!$backend || !is_string($workspaceId) || trim($workspaceId) === ''
            || in_array($workspaceId, ['_my_', 'user'], true)) {
            return self::defaults();
        }

        if ($cache === null && class_exists('RequestCache')) {
            $cache = new RequestCache(self::CACHE_NAMESPACE);
        }

        if ($cache) {
            $cached = $cache->get($workspaceId);
            if (is_array($cached)) {
                return self::fromArray($cached);
            }
        }

        $doc = $backend->curl_get_json('workspace/' . rawurlencode($workspaceId) . '/settings');
        if (!self::isValidDocument($doc)) {
            error_log('WorkspaceCustomization: falling back to bundled defaults for workspace ' . $workspaceId
                . ' (settings missing, empty, or invalid)');
            return self::defaults();
        }

        if (array_key_exists('kbKind', $doc)
            && !(is_string($doc['kbKind']) && in_array($doc['kbKind'], self::KB_KINDS, true))) {
            error_log('WorkspaceCustomization: workspace ' . $workspaceId . ' has unrecognized kbKind '
                . json_encode($doc['kbKind']) . ', reading it as organizational');
        }

        if ($cache) {
            $cache->set($workspaceId, $doc, self::CACHE_TTL);
        }
        return new self($doc, false);
    }

    function raw()
    {
        return $this->doc;
    }

    function isFallback()
    {
        return $this->fallback;
    }

    function typeId()
    {
        $v = $this->doc['model']['typeId'] ?? null;
        return is_string($v) && trim($v) !== '' ? $v : null;
    }

    function companyName()
    {
        $v = $this->doc['companyName'] ?? null;
        return is_string($v) && trim($v) !== '' ? $v : null;
    }

    function kbKind(): string
    {
        $v = $this->doc['kbKind'] ?? null;
        return is_string($v) && in_array($v, self::KB_KINDS, true) ? $v : 'organizational';
    }

    function framing(): array
    {
        $kind = $this->kbKind();
        $phrases = self::FRAMING[$kind];
        if ($kind === 'personal') {
            $phrases['strategySubject'] = sprintf($phrases['strategySubject'], $this->companyName() ?? 'the owner');
        }
        return $phrases;
    }

    function kbLanguageDefault()
    {
        $v = $this->doc['kbLanguage']['default'] ?? null;
        return is_string($v) && trim($v) !== '' ? $v : null;
    }

    function interfaceLanguageDefault()
    {
        $v = $this->doc['interfaceLanguage']['default'] ?? null;
        return is_string($v) && trim($v) !== '' ? $v : 'en';
    }

    /** Full itemType entries as declared. */
    function itemTypes()
    {
        $out = [];
        foreach ($this->doc['model']['itemTypes'] as $type) {
            if (is_array($type) && isset($type['id']) && is_string($type['id'])) {
                $out[] = $type;
            }
        }
        return $out;
    }

    /** Item type ids (== backend stags), optionally filtered by kind. */
    function itemTypeIds($kind = null)
    {
        $ids = [];
        foreach ($this->itemTypes() as $type) {
            if ($kind === null || ($type['kind'] ?? null) === $kind) {
                $ids[] = $type['id'];
            }
        }
        return $ids;
    }

    private function nodeProperties()
    {
        $props = $this->doc['model']['nodeProperties'] ?? [];
        return is_array($props) ? $props : [];
    }

    private function propertyByRole($role)
    {
        foreach ($this->nodeProperties() as $prop) {
            if (is_array($prop) && ($prop['role'] ?? null) === $role) {
                return $prop;
            }
        }
        return null;
    }

    function lifecycleProperty()
    {
        return $this->propertyByRole('lifecycle');
    }

    function lifecyclePropertyId()
    {
        $prop = $this->lifecycleProperty();
        return is_array($prop) && isset($prop['id']) ? $prop['id'] : null;
    }

    private function lifecycleValueIdsByPhase($phase)
    {
        $prop = $this->lifecycleProperty();
        $ids = [];
        foreach (($prop['values'] ?? []) as $value) {
            if (is_array($value) && isset($value['id']) && ($value['phase'] ?? null) === $phase) {
                $ids[] = $value['id'];
            }
        }
        return $ids;
    }

    function openStatusIds()
    {
        return $this->lifecycleValueIdsByPhase('open');
    }

    function closedStatusIds()
    {
        return $this->lifecycleValueIdsByPhase('closed');
    }

    function hasStatusValue($id)
    {
        $prop = $this->lifecycleProperty();
        foreach (($prop['values'] ?? []) as $value) {
            if (is_array($value) && ($value['id'] ?? null) === $id) {
                return true;
            }
        }
        return false;
    }

    function summaryPropertyId()
    {
        $prop = $this->propertyByRole('summary');
        return is_array($prop) && isset($prop['id']) ? $prop['id'] : null;
    }

    /** Ids of node properties declared with datatype boolean (importance flags such as needsBoard). */
    function booleanPropertyIds()
    {
        $ids = [];
        foreach ($this->nodeProperties() as $prop) {
            if (is_array($prop) && isset($prop['id']) && ($prop['datatype'] ?? null) === 'boolean') {
                $ids[] = $prop['id'];
            }
        }
        return $ids;
    }

    /** Id of the first importance-role property, or null when the domain declares none. */
    function importancePropertyId()
    {
        $prop = $this->propertyByRole('importance');
        return is_array($prop) && isset($prop['id']) ? $prop['id'] : null;
    }

    /**
     * The strategy-category property is identified by the conventional id
     * 'strategicCategory' — the schema has no role for it. Workspaces without
     * it do not get the strategy tool.
     */
    function strategicCategoryProperty()
    {
        foreach ($this->nodeProperties() as $prop) {
            if (is_array($prop) && ($prop['id'] ?? null) === 'strategicCategory') {
                return $prop;
            }
        }
        return null;
    }

    function strategicCategoryIds()
    {
        $prop = $this->strategicCategoryProperty();
        $ids = [];
        foreach (($prop['values'] ?? []) as $value) {
            if (is_array($value) && isset($value['id'])) {
                $ids[] = $value['id'];
            }
        }
        return $ids;
    }

    /** Item types that carry strategy: those with strategicCategory assigned. */
    function strategyCarrierTypeIds()
    {
        if (!$this->strategicCategoryProperty()) {
            return [];
        }
        $ids = [];
        foreach ($this->itemTypes() as $type) {
            if (is_array($type['properties'] ?? null) && in_array('strategicCategory', $type['properties'], true)) {
                $ids[] = $type['id'];
            }
        }
        return $ids;
    }

    /**
     * Strategy categories returned when a caller names none: all but the conventional
     * 'strategic_info' (background information), which stays one explicit request away.
     * A workspace whose only declared category is 'strategic_info' falls back to every
     * declared category, so its strategy tool still returns something.
     */
    function defaultStrategyCategoryIds()
    {
        $filtered = array_values(array_filter($this->strategicCategoryIds(), function ($id) {
            return $id !== 'strategic_info';
        }));
        return empty($filtered) ? $this->strategicCategoryIds() : $filtered;
    }

    function nodeNotes()
    {
        $notes = $this->doc['model']['nodeNotes'] ?? [];
        return is_array($notes) ? $notes : [];
    }

    /**
     * Map of <last URI path segment> => <full note URI> for every declared
     * nodeNote. The segment is the metadata key the extraction service emits
     * for that note (e.g. .../DataProperty/summaryDiff -> 'summaryDiff').
     */
    function nodeNoteMetadataKeys()
    {
        $map = [];
        foreach ($this->nodeNotes() as $note) {
            $uri = is_array($note) ? ($note['uri'] ?? null) : null;
            if (!is_string($uri) || trim($uri) === '') {
                continue;
            }
            $segment = basename(rtrim((string)parse_url($uri, PHP_URL_PATH), '/'));
            if ($segment !== '') {
                $map[$segment] = $uri;
            }
        }
        return $map;
    }

    /** The surfaces an aiTask may be offered on; availableTo entries outside this set are dropped. */
    const TASK_AUDIENCES = ['agent', 'user'];

    /**
     * aiTasks with label/prompt resolved to plain strings; invalid entries skipped.
     *
     * agentDescription is deliberately NOT resolved through resolveI18n(): it is a
     * plain string by schema, because agent-facing text is English by default and
     * carries no per-language variants. Null when absent or not a non-empty string.
     * availableTo defaults to both audiences when the key is missing; an empty list
     * is kept as configured (the task is parked). See
     * bm-docs contracts/assistant-skill-catalog.md.
     */
    function aiTasks()
    {
        $tasks = $this->doc['aiTasks'] ?? [];
        if (!is_array($tasks)) {
            return [];
        }
        $out = [];
        foreach ($tasks as $task) {
            if (!is_array($task)) continue;
            $id = $task['id'] ?? null;
            $prompt = $this->resolveI18n($task['prompt'] ?? null);
            if (!is_string($id) || trim($id) === '' || !is_string($prompt) || trim($prompt) === '') {
                error_log('WorkspaceCustomization: skipping aiTask with missing id or prompt: ' . json_encode($task['id'] ?? null));
                continue;
            }
            $label = $this->resolveI18n($task['label'] ?? null);
            $agentDescription = $task['agentDescription'] ?? null;
            $out[] = [
                'id' => $id,
                'label' => is_string($label) && $label !== '' ? $label : $id,
                'prompt' => $prompt,
                'agentDescription' => is_string($agentDescription) && trim($agentDescription) !== ''
                    ? $agentDescription : null,
                'availableTo' => self::normalizeAudience($task['availableTo'] ?? null),
                'toolsToUse' => is_array($task['toolsToUse'] ?? null) ? $task['toolsToUse'] : []
            ];
        }
        return $out;
    }

    /** Absent (or malformed) availableTo means both audiences; otherwise the known values it lists. */
    static function normalizeAudience($value)
    {
        if (!is_array($value)) {
            return self::TASK_AUDIENCES;
        }
        return array_values(array_unique(array_filter($value, function ($surface) {
            return in_array($surface, self::TASK_AUDIENCES, true);
        })));
    }

    /**
     * i18n rule from the schema: plain string used as-is; object resolved by
     * interfaceLanguage.default, falling back to the first entry.
     */
    function resolveI18n($value)
    {
        if (is_string($value)) {
            return $value;
        }
        if (is_array($value) && !empty($value)) {
            $locale = $this->interfaceLanguageDefault();
            if (isset($value[$locale]) && is_string($value[$locale])) {
                return $value[$locale];
            }
            $first = reset($value);
            return is_string($first) ? $first : null;
        }
        return null;
    }

    /** Default overview sections: transactional types, or all types when none are transactional. */
    function defaultOverviewSections()
    {
        $transactional = $this->itemTypeIds('transactional');
        return !empty($transactional) ? $transactional : $this->itemTypeIds();
    }

    /** Domain framing for tool descriptions; companyName is the only safe source. */
    function audienceProse()
    {
        return ($this->companyName() ?? $this->framing()['ownerFallback']) . ' is currently dealing with';
    }
}
