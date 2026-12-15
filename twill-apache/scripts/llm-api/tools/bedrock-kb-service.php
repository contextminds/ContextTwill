<?php
/**
 * Shared foundation for the Bedrock Knowledge Base baseline routes
 * (capability baseline-retrieval-endpoint).
 *
 * This file writes nothing to the response and requires no bootstrap, so it
 * is unit-testable without a server. Everything that touches the response
 * envelope lives in the routes themselves.
 *
 * "Knowledge Base" here always means the *Bedrock* one -- the vector index.
 * Twill's own Knowledge Base is the graph-backed item store the
 * `knowledge_base_*` tools read, and this file never touches it.
 */

use Aws\BedrockAgent\BedrockAgentClient;
use Aws\BedrockAgentRuntime\BedrockAgentRuntimeClient;
use Aws\S3\S3Client;

/** Wire-side excerpt bound. Same value and same reason as `skillPreview`. */
if (!defined('BM_KB_EXCERPT_CHARS')) {
    define('BM_KB_EXCERPT_CHARS', (int) (getenv('BM_KB_EXCERPT_CHARS') ?: 300));
}

/**
 * Baseline system-prompt file path, overridable via `BM_KB_PROMPT_PATH` --
 * same env-var-with-a-default idiom as BM_KB_EXCERPT_CHARS above, but
 * resolved live on every call rather than cached in a `define()`d
 * constant: this override exists specifically so a single unit test can
 * point bedrockKbSystemPrompt() at a nonexistent path (to exercise its
 * "file cannot be loaded" branch) without ever renaming
 * baseline-system-prompt.txt -- a file this repository tracks -- on disk.
 * A `define()`d constant is fixed at first require for the whole process
 * and could not be un-set for the tests that run after that one.
 */
function bedrockKbPromptPath()
{
    $override = getenv('BM_KB_PROMPT_PATH');
    return $override !== false && $override !== '' ? $override : (__DIR__ . '/baseline-system-prompt.txt');
}

function bedrockKbConfig($settings)
{
    $settings = is_array($settings) ? $settings : [];
    return [
        'knowledgeBaseId' => (string) (getenv('BEDROCK_KB_ID')
            ?: ($settings['bedrock_kb_id'] ?? '')),
        'dataSourceId' => (string) (getenv('BEDROCK_KB_DATA_SOURCE_ID')
            ?: ($settings['bedrock_kb_data_source_id'] ?? '')),
        // Deliberately not CLAUDE_BEDROCK_REGION: this file must load without
        // aws-claude-tools.php so the unit tests need no bootstrap.
        // `?:` throughout (not `??`) so this falls through on an empty
        // string too, not just an absent key -- settings.php's no-KB shape
        // is empty strings, not missing keys, and a bare `??` would let a
        // present-but-empty 'bedrock_kb_region' silently win as ''.
        'region' => (string) (getenv('BEDROCK_KB_REGION')
            ?: ($settings['bedrock_kb_region'] ?? '')
            ?: (getenv('AWS_REGION') ?: 'eu-central-1')),
        // Overridable so a test can point the SDK at a local fake, and so a
        // VPC endpoint can be used in a confined deployment.
        'endpoint' => getenv('BEDROCK_AGENT_ENDPOINT')
            ?: ($settings['bedrock_agent_endpoint'] ?? null),
        'enabled' => getenv('BEDROCK_KB_ENABLED') !== false
            ? getenv('BEDROCK_KB_ENABLED')
            : ($settings['bedrock_kb_enabled'] ?? false),
        // VECTOR (a vector store the account owns) or MANAGED (a managed
        // knowledge base: AWS owns the embeddings and the index). Retrieve
        // accepts only the search shape matching the KB's type, so this must
        // match the KB -- see bedrockKbRetrievalConfiguration().
        'type' => strtoupper(trim((string) (getenv('BEDROCK_KB_TYPE')
            ?: ($settings['bedrock_kb_type'] ?? '')))) ?: 'VECTOR',
        'workspaces' => array_values(array_filter(array_map(
            'trim',
            getenv('BEDROCK_KB_WORKSPACES') !== false
                ? explode(',', (string) getenv('BEDROCK_KB_WORKSPACES'))
                : (array) ($settings['bedrock_kb_workspaces'] ?? [])
        ), static fn ($w) => $w !== '')),
    ];
}

function bedrockKbIsConfigured($config)
{
    return isset($config['knowledgeBaseId']) && $config['knowledgeBaseId'] !== '';
}

/**
 * Off unless explicitly turned on. `filter_var` because settings.php stores
 * flags as the STRINGS 'true'/'false' -- a plain truth test reads 'false' as
 * true, which here would mean serving client passages from a disabled route.
 */
function bedrockKbIsEnabled($config)
{
    return filter_var($config['enabled'], FILTER_VALIDATE_BOOLEAN);
}

/**
 * Authorization, which `getUserId()` does not provide: it establishes that a
 * caller is signed in, not what they may read. The chat route scopes reads per
 * workspace behind each tool call; this route has no tool call to scope and one
 * index for the whole instance, so the scope lives here.
 */
function bedrockKbWorkspaceAllowed($config, $workspace)
{
    $allowed = $config['workspaces'];
    if (!is_array($allowed) || $allowed === []) {
        return false;
    }
    return is_string($workspace) && $workspace !== '' && in_array($workspace, $allowed, true);
}

/**
 * The two knowledge-base types whose Retrieve semantics this route knows.
 * KENDRA and SQL knowledge bases retrieve differently and are refused rather
 * than queried with a shape they would reject.
 */
function bedrockKbTypeIsSupported($config)
{
    return in_array($config['type'] ?? null, ['VECTOR', 'MANAGED'], true);
}

/**
 * The Retrieve `retrievalConfiguration` for the configured knowledge-base
 * type; `$topK` is Bedrock's numberOfResults, bounded 1..100 for both shapes.
 *
 * A managed knowledge base always searches hybrid (keyword + semantic) and
 * reranks by default with a service model. The reranking is pinned to that
 * default (`MANAGED`) rather than left implicit: it is what the managed KB
 * does out of the box, and an omitted field would silently follow any change
 * AWS makes to the default between two evaluation runs. The route reports it
 * on the retrieval envelope from this array -- what was sent, not what was
 * configured.
 */
function bedrockKbRetrievalConfiguration($config, $topK)
{
    if (($config['type'] ?? null) === 'MANAGED') {
        return ['managedSearchConfiguration' => [
            'numberOfResults' => $topK,
            'rerankingModelType' => 'MANAGED',
        ]];
    }
    return ['vectorSearchConfiguration' => ['numberOfResults' => $topK]];
}

function bedrockKbClientArgs($config)
{
    $args = ['version' => 'latest', 'region' => $config['region']];
    if (!empty($config['endpoint'])) {
        $args['endpoint'] = $config['endpoint'];
    }
    return $args;
}

function bedrockKbRuntimeClient($config, $override = null)
{
    return $override !== null
        ? $override
        : new BedrockAgentRuntimeClient(bedrockKbClientArgs($config));
}

function bedrockKbAgentClient($config, $override = null)
{
    return $override !== null
        ? $override
        : new BedrockAgentClient(bedrockKbClientArgs($config));
}

/**
 * The S3 client the corpus route's fallback listing uses (capability
 * baseline-retrieval-endpoint, Task 5). `use_path_style_endpoint` only
 * applies when a custom endpoint is configured -- that is, only in tests,
 * where the fake bucket name cannot resolve as a real subdomain of the local
 * stub. A real deployment gets an unmodified S3Client, virtual-hosted style,
 * same as everywhere else in this codebase.
 */
function bedrockKbS3Client($config, $override = null)
{
    if ($override !== null) {
        return $override;
    }
    $args = bedrockKbClientArgs($config);
    if (!empty($config['endpoint'])) {
        $args['use_path_style_endpoint'] = true;
    }
    return new S3Client($args);
}

/**
 * `s3://bucket/key` -> [bucket, key]; null for anything that is not one.
 * A URI with no key is NOT half-parsed: a bucket without a key cannot
 * identify a Document, and a half identity would map to the wrong one.
 */
function bedrockKbSplitS3Uri($uri)
{
    if (!is_string($uri) || strncmp($uri, 's3://', 5) !== 0) {
        return null;
    }
    $rest = substr($uri, 5);
    $slash = strpos($rest, '/');
    if ($slash === false || $slash === 0 || $slash === strlen($rest) - 1) {
        return null;
    }
    return [substr($rest, 0, $slash), substr($rest, $slash + 1)];
}

/**
 * A retrieval result's document identity as [bucket, key], or null.
 *
 * `location.s3Location.uri` first -- `s3://bucket/key` on a vector-store
 * knowledge base. A MANAGED knowledge base reports that location as an https
 * URL instead, and carries the canonical `s3://bucket/key` in `documentId`,
 * the same form the corpus listing's identifiers take, so the two join
 * without any decoding. The https URL is deliberately not parsed: its key may
 * be percent-encoded, and a decoded key that differed from the listing's would
 * read as a corpus mismatch instead of an unresolved passage.
 *
 * Shared by the wire (bedrockKbNormalizePassage) and the prompt
 * (bedrockKbGroundingBlock), so a passage's reported key and the source label
 * the model sees can never disagree.
 */
function bedrockKbResultS3Identity(array $result)
{
    $location = isset($result['location']) && is_array($result['location']) ? $result['location'] : [];
    $split = bedrockKbSplitS3Uri($location['s3Location']['uri'] ?? null);
    return $split !== null ? $split : bedrockKbSplitS3Uri($result['documentId'] ?? null);
}

/**
 * One Bedrock retrieval result as it appears ON THE WIRE (design D4).
 *
 * The client maps bucket/key to a Document URI on its own side, so no
 * knowledge-graph URI is emitted here. A passage whose origin is not S3
 * keeps `locationType` and no key, so a consumer can COUNT it as unresolved
 * instead of silently losing it -- the difference between "the subject never
 * reached this Document" and "the subject reached something unmappable".
 */
function bedrockKbNormalizePassage(array $result, $order)
{
    $passage = ['order' => (int) $order];

    if (array_key_exists('score', $result)) {
        // Unrounded and unnormalized: normalization is a second undocumented
        // transform, and these scores compare only within one query anyway.
        $passage['score'] = $result['score'];
    }
    if (isset($result['documentId'])) {
        $passage['documentId'] = $result['documentId'];
    }

    $split = bedrockKbResultS3Identity($result);
    if ($split !== null) {
        $passage['bucket'] = $split[0];
        $passage['key'] = $split[1];
    } else {
        $location = isset($result['location']) && is_array($result['location']) ? $result['location'] : [];
        $passage['locationType'] = isset($location['type']) ? (string) $location['type'] : 'UNKNOWN';
    }

    $text = $result['content']['text'] ?? null;
    if (is_string($text) && $text !== '') {
        $passage['excerpt'] = mb_substr($text, 0, BM_KB_EXCERPT_CHARS);
    }

    return $passage;
}

/**
 * Neutralize the grounding block's own delimiter tokens in passage text by
 * inserting a zero-width space (U+200B) after the `<`, breaking the tag
 * pattern so the model can trust the order and source labels.
 *
 * Uses a case-insensitive regex to match tag shapes (e.g. `</PASSAGE>`,
 * `< /passage>`, `<passage order="9">`) rather than exact strings, closing
 * evasions through case variation, internal whitespace, and attributes.
 * On PCRE backtrack limit or other failure, falls back to un-neutralized
 * text rather than deleting the evidence.
 */
function bedrockKbNeutralizeDelimiters($text)
{
    $zwsp = "\u{200B}"; // zero-width space

    // Match opening <, optional whitespace, optional /, optional whitespace,
    // tag name (passage or retrieved_passages), non-word-char boundary,
    // anything to closing >. Case-insensitive (i) and Unicode-aware (u).
    $pattern = '/<\s*\/?(?:\s*)(passage|retrieved_passages)(?![a-z_])[^>]*>/iu';

    $result = preg_replace_callback($pattern, static function($matches) use ($zwsp) {
        // Insert ZWSP immediately after the opening <, breaking the tag pattern
        return '<' . $zwsp . substr($matches[0], 1);
    }, $text);

    // On PCRE failure (e.g. backtrack limit on pathological input),
    // fall back to un-neutralized text. Losing the defense is bad,
    // but silently losing the passage text is worse.
    if ($result === null) {
        return $text;
    }

    return $result;
}

/**
 * The passages as the MODEL sees them (design D9): full text, labelled by
 * order and source, appended to the last user message so the system prompt
 * stays stable across turns and its recorded hash identifies the prompt
 * rather than the prompt plus the corpus.
 *
 * An empty result set still renders a block: the model must be able to tell
 * "nothing was found" from "grounding was never supplied".
 */
function bedrockKbGroundingBlock(array $retrievalResults)
{
    // Reindex to ensure order matches between wire and grounding, regardless
    // of whether the input array has sequential keys (e.g. after array_filter).
    $retrievalResults = array_values($retrievalResults);

    $out = ["<retrieved_passages>"];
    foreach ($retrievalResults as $i => $result) {
        $split = bedrockKbResultS3Identity($result);
        $source = $split !== null
            ? $split[0] . '/' . $split[1]
            : ('(' . ($result['location']['type'] ?? 'unknown') . ')');
        // The label is the one part of this block the model is asked to
        // trust unquestioned, so it gets the same delimiter neutralization
        // as passage TEXT (below) -- a crafted S3 key otherwise injects a
        // literal <passage …>/</passage> token via this attribute value,
        // since quote-escaping alone does nothing against an unescaped `<`.
        $safeSource = bedrockKbNeutralizeDelimiters(str_replace('"', '&quot;', $source));
        $out[] = '<passage order="' . (int) $i . '" source="'
            . $safeSource . '">';
        $text = (string) ($result['content']['text'] ?? '');
        $out[] = bedrockKbNeutralizeDelimiters($text);
        $out[] = '</passage>';
    }
    $out[] = "</retrieved_passages>";
    return implode("\n", $out);
}

/**
 * The last message index satisfying design D3's "last user message" rule --
 * shared so the query (bedrockKbLastUserText) and the grounding insertion
 * point (aws-claude-bedrock-kb.php) can never disagree on which message that
 * is. A user message whose content is not a plain string (e.g. multi-part
 * content blocks) is skipped, not stringified.
 */
function bedrockKbLastUserMessageIndex(array $messages)
{
    for ($i = count($messages) - 1; $i >= 0; $i--) {
        if (($messages[$i]['role'] ?? null) === 'user' && is_string($messages[$i]['content'] ?? null)) {
            return $i;
        }
    }
    return null;
}

/** The query is the caller's last user message, verbatim (design D3). */
function bedrockKbLastUserText(array $messages)
{
    $i = bedrockKbLastUserMessageIndex($messages);
    return $i === null ? '' : $messages[$i]['content'];
}

/**
 * The baseline's own framing (design D8). The workspace persona orders
 * `knowledge_base_*` calls; a turn with no tool channel framed that way
 * writes tool-invocation syntax as prose instead of answering. A caller's
 * `systemPrompt` replaces it on exactly the chat route's terms -- non-empty
 * string only, so a blank value never blanks the prompt.
 *
 * Returns null when the baseline prompt file cannot be loaded -- the caller
 * must refuse the turn rather than run it unframed (a baseline that was
 * never given its baseline framing is a silent-failure class this design
 * refuses everywhere else).
 */
function bedrockKbSystemPrompt($request_data, $customization = null)
{
    // Mirrors loadSystemPrompt()'s own fallback exactly: a customization
    // that is not a real WorkspaceCustomization instance falls back to
    // WorkspaceCustomization::defaults(), not to a hardcoded string, so a
    // direct call to this function behaves identically to the route's own
    // (which always passes a real instance).
    $c = $customization instanceof WorkspaceCustomization
        ? $customization : WorkspaceCustomization::defaults();
    $clientName = $c->companyName() ?: $c->framing()['clientNameFallback'];
    if (isset($request_data['clientName']) && is_scalar($request_data['clientName'])) {
        $clientName = (string) $request_data['clientName'];
    }

    $prompt = null;
    if (isset($request_data['systemPrompt'])
            && is_string($request_data['systemPrompt'])
            && trim($request_data['systemPrompt']) !== '') {
        $prompt = $request_data['systemPrompt'];
    } else {
        $prompt = @file_get_contents(bedrockKbPromptPath());
        if ($prompt === false) {
            // logForRequest() lives in aws-claude-tools.php, which this
            // file's own docblock promises NOT to require (unit-testable
            // without a server) -- function_exists() so calling this
            // function outside the route (as the unit test does) never
            // fatals on an undefined function.
            if (function_exists('logForRequest')) {
                logForRequest('Unable to load the baseline system prompt');
            } else {
                error_log('Unable to load the baseline system prompt');
            }
            return null;
        }
    }

    // Expand the prompt's documents token before inserting names, which may
    // contain that text literally. Keep the historical name-token order.
    $prompt = str_replace('${kbDocuments}', $c->framing()['documents'], $prompt);
    return str_replace(['${clientName}', '${customization.clientName}'], $clientName, $prompt);
}

/**
 * A refusal the S3 fallback makes on its own account -- the data source has
 * no bucket to list, or its shape breaks an AWS guarantee -- as distinct from
 * an AWS fault. Its message is written here, names nothing but the data
 * source's own type, and is safe to return to the caller; the corpus route
 * reports it as a typed failure instead of letting its catch-all flatten it
 * into an anonymous "Internal error".
 */
class BedrockKbCorpusUnavailableException extends \RuntimeException
{
}

/**
 * The corpus route's weaker source (Task 5): ListKnowledgeBaseDocuments
 * reports what actually INDEXED, but this data source's vector store does
 * not support that call, so all this can report is what is PRESENT in the
 * bucket. A document that is present but failed to index is exactly the
 * case a set comparison against this listing alone would pass -- which is
 * why the caller tags the response `source: 's3-listing'` rather than
 * letting it masquerade as the primary source.
 *
 * Returns only ITS OWN piece of the envelope -- ['source', 'documents',
 * 'nextCursor'?] -- for the route to merge into the response it already
 * started; this file's own docblock promises that everything touching the
 * response envelope lives in the routes, not here.
 *
 * inclusionPrefixes is modeled by AWS (S3Prefixes: min 1, max 1) as either
 * ABSENT or exactly one entry -- never empty, never more than one -- so
 * there is exactly one Prefix to apply, not a list to iterate. More than
 * one would mean the response no longer matches that guarantee; this fails
 * outright rather than silently using the first and dropping the rest,
 * which would be exactly the kind of quiet truncation this route exists to
 * refuse.
 *
 * $cursor/the returned nextCursor are a bare pass-through of S3's own
 * ContinuationToken/NextContinuationToken, same as the primary source's
 * nextToken pass-through -- opaque to the caller either way. The route
 * only ever calls this with $cursor === null (see its own comment on why a
 * fault on a continuation request can never safely fall back), but the
 * parameter stays meaningful on its own terms for a direct/unit-tested
 * call.
 */
function bedrockKbCorpusFromS3($agent, $config, $limit, $cursor, $s3Override = null)
{
    $dataSource = $agent->getDataSource([
        'knowledgeBaseId' => $config['knowledgeBaseId'],
        'dataSourceId' => $config['dataSourceId'],
    ]);
    $s3Config = $dataSource['dataSource']['dataSourceConfiguration']['s3Configuration'] ?? null;
    $bucketArn = is_array($s3Config) ? ($s3Config['bucketArn'] ?? null) : null;
    if (!is_string($bucketArn) || $bucketArn === '') {
        // A managed knowledge base's MANAGED_KNOWLEDGE_BASE_CONNECTOR data
        // source is the case that first hit this: no s3Configuration at all.
        $dataSourceType = (string) ($dataSource['dataSource']['dataSourceConfiguration']['type'] ?? 'UNKNOWN');
        throw new BedrockKbCorpusUnavailableException(
            'The data source (type ' . $dataSourceType . ') has no S3 bucket to fall back to.');
    }
    // An ARN (arn:aws:s3:::my-bucket), not a bucket name -- the bucket is
    // everything after the last colon.
    $bucket = substr($bucketArn, strrpos($bucketArn, ':') + 1);

    $rawPrefixes = is_array($s3Config) ? ($s3Config['inclusionPrefixes'] ?? []) : [];
    $rawPrefixes = is_array($rawPrefixes) ? array_values($rawPrefixes) : [];
    if (count($rawPrefixes) > 1) {
        throw new BedrockKbCorpusUnavailableException('Unexpected multiple inclusionPrefixes on the S3 fallback data source (AWS models at most one).');
    }
    // Absent (or, defensively, empty) means no prefix filter -- the whole bucket.
    $prefix = $rawPrefixes[0] ?? null;

    $params = ['Bucket' => $bucket, 'MaxKeys' => $limit];
    if ($prefix !== null) {
        $params['Prefix'] = $prefix;
    }
    if ($cursor !== null) {
        $params['ContinuationToken'] = $cursor;
    }

    $s3 = bedrockKbS3Client($config, $s3Override);
    $page = $s3->listObjectsV2($params);

    $documents = [];
    foreach (($page['Contents'] ?? []) as $object) {
        if (!isset($object['Key'])) {
            continue;
        }
        $document = ['bucket' => $bucket, 'key' => $object['Key']];
        if (isset($object['LastModified'])) {
            $document['updatedAt'] = (string) $object['LastModified'];
        }
        $documents[] = $document;
    }

    $result = ['source' => 's3-listing', 'documents' => $documents];
    if (!empty($page['NextContinuationToken'])) {
        $result['nextCursor'] = $page['NextContinuationToken'];
    }
    return $result;
}
