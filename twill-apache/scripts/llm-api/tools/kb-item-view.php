<?php
/**
 * Knowledge-base item view: the agent-facing shape of a KB item, built from one raw
 * POST /resources description and the item's typed direct neighbours.
 *
 * Include-only, dependency-free, PHP 7.4 syntax. Three levels:
 * - compact (knowledge_base_open_topics_overview up to 100 items, knowledge_base_get_items):
 *   labels-only related items, three sources, the latest change;
 * - full (knowledge_base_get_item_details): related items with uris, every source
 *   with its document uri, the change history, aliases, tags;
 * - lean (knowledge_base_open_topics_overview above 100 items, kbLeanItemView()):
 *   uri, type, label, status and the item's own dates only.
 *
 * Values keep their own type: a status value is never reinterpreted as an epoch.
 * The only dates shown are itemDate (verbatim) and the source documents' dates on
 * sources and changes (srcDocument.timestampSec; the backend emits milliseconds in
 * places although the contract says seconds, so both are accepted). No KB-internal
 * timestamp — createdAt, lastModified, itemEnteredKB, status or note timestamps —
 * is ever shown; createdAt is read only to order lists.
 * Spec: bm-docs openspec/changes/kb-tool-result-shaping.
 */

define('KB_VIEW_COMPACT_RELATED_MAX', 8);
define('KB_VIEW_COMPACT_SOURCES_MAX', 3);
define('KB_VIEW_CHANGE_TEXT_MAX', 300);
define('KB_VIEW_FULL_RELATED_MAX', 40);
define('KB_VIEW_FULL_CHANGES_MAX', 10);
define('KB_VIEW_LEAN_KEYS', ['uri', 'type', 'label', 'status', 'itemDate', 'dueDate', 'refersToTime']);

/** Epoch seconds or milliseconds -> 'YYYY-MM-DD' (UTC); anything else -> null. */
function kbEpochToDate($value) {
    if (!is_numeric($value)) {
        return null;
    }
    $seconds = (float) $value;
    if ($seconds > 1e11) {
        $seconds = $seconds / 1000; // milliseconds
    }
    $seconds = (int) $seconds;
    $year = (int) gmdate('Y', $seconds);
    // Floor 1971, not 1900: a bare year such as '2025' is numeric and would otherwise read as 2025 seconds -> 1970-01-01.
    if ($year < 1971 || $year > 2200) {
        return null;
    }
    return gmdate('Y-m-d', $seconds);
}

/** Precision-honest date string -> start-of-period 'YYYY-MM-DD' for sorting; null for any other shape. */
function kbDateSortKey($value) {
    if (!is_string($value)) {
        return null;
    }
    if (preg_match('/^\d{4}-\d{2}-\d{2}$/', $value)) {
        return $value;
    }
    if (preg_match('/^(\d{4})-(\d{2})$/', $value, $m)) {
        return $m[1] . '-' . $m[2] . '-01';
    }
    if (preg_match('/^(\d{4})-Q([1-4])$/', $value, $m)) {
        return $m[1] . '-' . sprintf('%02d', ((int) $m[2] - 1) * 3 + 1) . '-01';
    }
    if (preg_match('/^\d{4}$/', $value)) {
        return $value . '-01-01';
    }
    return null;
}

/** group => ['value' => mixed, 'ts' => epoch|null] from the raw statuses array. */
function kbStatusRows($resource) {
    $rows = [];
    foreach ((array) ($resource['statuses'] ?? []) as $status) {
        if (!is_array($status) || !isset($status['group']) || !is_scalar($status['group']) || !array_key_exists('value', $status)) {
            continue;
        }
        $rows[(string) $status['group']] = ['value' => $status['value'], 'ts' => $status['timestamp'] ?? null];
    }
    return $rows;
}

/**
 * Notes as [['kind', 'body', 'ts', 'sources' => [['name', 'date'], ...]], ...]; ts orders notes and is never shown.
 * kind = last path segment of the subject uri ('summaryDiff', 'S3Key', ...), 'description' when absent.
 * Metadata entries are JSON strings; entries that do not decode or carry no srcDocument are ignored.
 */
function kbNoteRows($resource) {
    $rows = [];
    foreach ((array) ($resource['notes'] ?? []) as $note) {
        $value = $note['note']['value'] ?? null;
        if (!is_array($value) || !isset($value['body']) || !is_scalar($value['body'])) {
            continue;
        }
        $subject = $value['subject']['uri'] ?? null;
        $kind = is_string($subject) && $subject !== '' ? basename($subject) : 'description';
        $sources = [];
        foreach ((array) ($value['metadata'] ?? []) as $meta) {
            $decoded = is_string($meta) ? json_decode($meta, true) : null;
            $doc = is_array($decoded) ? ($decoded['srcDocument'] ?? null) : null;
            if (is_array($doc) && isset($doc['name']) && is_string($doc['name']) && $doc['name'] !== '') {
                $sources[] = ['name' => $doc['name'], 'date' => kbEpochToDate($doc['timestampSec'] ?? null)];
            }
        }
        $ts = $value['timestamp'] ?? null;
        $rows[] = [
            'kind' => $kind,
            'body' => (string) $value['body'],
            'ts' => is_numeric($ts) ? (float) $ts : 0.0,
            'sources' => $sources
        ];
    }
    return $rows;
}

function kbSemanticType($resource) {
    foreach ((array) ($resource['tags'] ?? []) as $entry) {
        if (($entry['tag']['type'] ?? null) === 'semantic' && isset($entry['tag']['name'])) {
            return (string) $entry['tag']['name'];
        }
    }
    return null;
}

function kbPlainTags($resource) {
    $out = [];
    foreach ((array) ($resource['tags'] ?? []) as $entry) {
        $tag = is_array($entry) && array_key_exists('tag', $entry) ? $entry['tag'] : $entry;
        if (is_string($tag)) {
            $out[] = $tag;
        } else if (is_array($tag) && isset($tag['name']) && ($tag['type'] ?? null) !== 'semantic') {
            $out[] = (string) $tag['name'];
        }
    }
    return array_values(array_unique($out));
}

/**
 * The item view.
 *
 * @param array  $resource   one raw POST /resources item
 * @param array  $neighbours [['uri' => string, 'label' => string, 'type' => string], ...] typed direct
 *                           neighbours in backend (score) order; documents (type authoredText) feed sources
 * @param string $level      'compact' | 'full'
 * @param array  $opts       booleanGroups (status groups rendered as booleans, default ['needsBoard']),
 *                           relatedMax, sourcesMax (compact only), changesMax (full only)
 */
function kbItemView($resource, $neighbours, $level = 'compact', $opts = []) {
    $full = $level === 'full';
    $booleanGroups = isset($opts['booleanGroups']) && is_array($opts['booleanGroups']) ? $opts['booleanGroups'] : ['needsBoard'];
    $relatedMax = isset($opts['relatedMax']) ? (int) $opts['relatedMax'] : ($full ? KB_VIEW_FULL_RELATED_MAX : KB_VIEW_COMPACT_RELATED_MAX);
    $sourcesMax = $full ? null : (isset($opts['sourcesMax']) ? (int) $opts['sourcesMax'] : KB_VIEW_COMPACT_SOURCES_MAX);
    $changesMax = isset($opts['changesMax']) ? (int) $opts['changesMax'] : KB_VIEW_FULL_CHANGES_MAX;
    $plumbing = ['S3Key', 'AccessibleUrl'];

    $statuses = kbStatusRows($resource);
    $notes = kbNoteRows($resource);

    $labels = [];
    foreach ((array) ($resource['labels'] ?? []) as $label) {
        $text = is_array($label) ? ($label['value'] ?? null) : $label;
        if (is_string($text) && trim($text) !== '' && !in_array($text, $labels, true)) {
            $labels[] = $text;
        }
    }
    $uri = (string) ($resource['id'] ?? '');

    $item = ['uri' => $uri, 'type' => kbSemanticType($resource), 'label' => $labels[0] ?? $uri];
    if ($full && count($labels) > 1) {
        $item['aliases'] = array_slice($labels, 1);
    }

    $item['status'] = isset($statuses['status']) && is_scalar($statuses['status']['value']) ? (string) $statuses['status']['value'] : null;
    foreach (['itemDate', 'refersToTime'] as $group) {
        if (isset($statuses[$group]) && is_scalar($statuses[$group]['value'])) {
            $item[$group] = $statuses[$group]['value'];
        }
    }
    if (isset($statuses['dueDate']) && is_scalar($statuses['dueDate']['value'])) {
        $item['dueDate'] = $statuses['dueDate']['value'];
    } else if (isset($statuses['deadline']) && is_scalar($statuses['deadline']['value'])) {
        $item['dueDate'] = $statuses['deadline']['value'];
    }
    foreach ($booleanGroups as $group) {
        if (isset($statuses[$group])) {
            $item[$group] = filter_var($statuses[$group]['value'], FILTER_VALIDATE_BOOLEAN);
        }
    }

    // Every other status group is a domain property (strategicCategory, effectiveFrom, version, ...): verbatim.
    $handled = array_merge(['status', 'summary', 'itemDate', 'itemEnteredKB', 'refersToTime', 'dueDate', 'deadline'], $booleanGroups);
    $properties = [];
    foreach ($statuses as $group => $row) {
        if (!in_array($group, $handled, true)) {
            $properties[$group] = $row['value'];
        }
    }
    if (!empty($properties)) {
        $item['properties'] = $properties;
    }

    // Summary: the summary property, else the initial description, else the first content note.
    if (isset($statuses['summary']) && is_scalar($statuses['summary']['value']) && trim((string) $statuses['summary']['value']) !== '') {
        $item['summary'] = (string) $statuses['summary']['value'];
    } else {
        $fallback = null;
        foreach ($notes as $note) {
            if ($note['kind'] === 'initialDescription') {
                $fallback = $note;
                break;
            }
        }
        if ($fallback === null) {
            foreach ($notes as $note) {
                if (!in_array($note['kind'], $plumbing, true) && $note['kind'] !== 'summaryUpdate') {
                    $fallback = $note;
                    break;
                }
            }
        }
        if ($fallback !== null) {
            $item['summary'] = $fallback['body'];
        }
    }

    // Change history: status-change reasons and "new information" notes, newest first.
    $changes = [];
    foreach ($notes as $note) {
        if ($note['kind'] === 'statusChangedReason' || $note['kind'] === 'summaryDiff') {
            $changes[] = $note;
        }
    }
    usort($changes, function ($a, $b) {
        return $b['ts'] <=> $a['ts'];
    });
    $formatChange = function ($note) {
        $entry = [
            'date' => !empty($note['sources']) ? $note['sources'][0]['date'] : null, // the source document's date, never the note timestamp
            'kind' => $note['kind'] === 'statusChangedReason' ? 'statusChange' : 'newInformation',
            'text' => mb_substr($note['body'], 0, KB_VIEW_CHANGE_TEXT_MAX)
        ];
        if (!empty($note['sources'])) {
            $entry['source'] = $note['sources'][0]['name'];
        }
        return $entry;
    };
    if (!empty($changes)) {
        if ($full) {
            $item['changes'] = array_map($formatChange, array_slice($changes, 0, $changesMax));
        } else {
            $item['latestChange'] = $formatChange($changes[0]);
        }
    }

    // Sources (documents) and related items (everything else).
    $documents = [];
    $others = [];
    foreach ((array) $neighbours as $neighbour) {
        if (!is_array($neighbour) || !isset($neighbour['uri']) || !is_scalar($neighbour['uri'])) {
            continue;
        }
        if (($neighbour['type'] ?? null) === 'authoredText') {
            $documents[is_scalar($neighbour['label'] ?? null) ? (string) $neighbour['label'] : ''] = (string) $neighbour['uri'];
        } else {
            $others[] = $neighbour;
        }
    }
    $sources = [];
    foreach ($notes as $note) {
        foreach ($note['sources'] as $source) {
            $name = $source['name'];
            if (!isset($sources[$name]) || (string) $source['date'] > (string) $sources[$name]['date']) {
                $sources[$name] = ['name' => $name, 'date' => $source['date']];
            }
        }
    }
    // Sources are the srcDocument names found in the note metadata; a document neighbour only supplies the uri (full view).
    $sources = array_values($sources);
    usort($sources, function ($a, $b) {
        return strcmp((string) $b['date'], (string) $a['date']);
    });
    $moreSources = 0;
    if ($full) {
        foreach ($sources as $index => $source) {
            $sources[$index]['uri'] = $documents[$source['name']] ?? null;
        }
    } else if ($sourcesMax !== null && count($sources) > $sourcesMax) {
        $moreSources = count($sources) - $sourcesMax;
        $sources = array_slice($sources, 0, $sourcesMax);
    }
    if (!empty($sources)) {
        $item['sources'] = $sources;
    }
    if ($moreSources > 0) {
        $item['moreSources'] = $moreSources;
    }

    $related = [];
    foreach (array_slice($others, 0, $relatedMax) as $neighbour) {
        $type = is_scalar($neighbour['type'] ?? null) ? (string) $neighbour['type'] : 'other';
        $label = is_scalar($neighbour['label'] ?? null) ? (string) $neighbour['label'] : '';
        $related[$type][] = $full ? ['label' => $label, 'uri' => (string) $neighbour['uri']] : $label;
    }
    if (!empty($related)) {
        $item['related'] = $related;
    }
    if (count($others) > $relatedMax) {
        $item['moreRelated'] = count($others) - $relatedMax;
    }

    if ($full) {
        $tags = kbPlainTags($resource);
        if (!empty($tags)) {
            $item['tags'] = $tags;
        }
    }
    foreach ($notes as $note) {
        if ($note['kind'] === 'AccessibleUrl') {
            $item['document'] = ['fullTextAvailable' => true];
            break;
        }
    }
    return $item;
}

/**
 * The lean view: a compact (or full) item cut down to KB_VIEW_LEAN_KEYS, in that order. Values are
 * the item's own, so they never differ from the compact view. `status` is always present (null =
 * no lifecycle recorded); the dates only when the item has them. Sort before projecting: the lean
 * item no longer carries the importance flag kbSortItems() reads.
 */
function kbLeanItemView($item) {
    $lean = [];
    foreach (KB_VIEW_LEAN_KEYS as $key) {
        if (array_key_exists($key, $item)) {
            $lean[$key] = $item[$key];
        } else if ($key === 'status') {
            $lean[$key] = null;
        }
    }
    return $lean;
}

/**
 * Order for a list of views: importance flag true first (skipped when $importanceGroup is null or
 * empty: the workspace has no boolean importance property), then newest itemDate (precision-honest
 * strings compared by start of period), then newest createdAt ($createdByUri: uri => epoch).
 */
function kbSortItems($items, $createdByUri = [], $importanceGroup = 'needsBoard') {
    usort($items, function ($a, $b) use ($createdByUri, $importanceGroup) {
        if ($importanceGroup !== null && $importanceGroup !== '') {
            $importance = (int) !empty($b[$importanceGroup]) <=> (int) !empty($a[$importanceGroup]);
            if ($importance !== 0) {
                return $importance;
            }
        }
        $dateA = kbDateSortKey($a['itemDate'] ?? null);
        $dateB = kbDateSortKey($b['itemDate'] ?? null);
        if ($dateA !== $dateB) {
            return strcmp((string) $dateB, (string) $dateA);
        }
        return ((float) ($createdByUri[$b['uri']] ?? 0)) <=> ((float) ($createdByUri[$a['uri']] ?? 0));
    });
    return $items;
}
