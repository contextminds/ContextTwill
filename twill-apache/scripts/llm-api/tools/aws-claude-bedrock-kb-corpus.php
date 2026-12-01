<?php
/**
 * What the Bedrock Knowledge Base can retrieve (capability
 * baseline-retrieval-endpoint).
 *
 * The answer-quality evaluation refuses to score a retrieval subject whose
 * retrievable set does not match the pool its gold was curated against, and
 * it holds no cloud credential -- so it cannot enumerate the index itself.
 * This route is the only channel by which it can learn one side of that
 * comparison.
 *
 * Indexing state is part of the answer, not a nicety: a document that is
 * present but failed to index is exactly the case a set comparison alone
 * would pass while every one of its Documents reads as unreached.
 *
 * Unlike the answering route (aws-claude-bedrock-kb.php), this route never
 * streams -- it returns a single JSON document -- so its HTTP status is
 * always meaningful and the "status is already committed once streaming
 * starts" caveat does not apply here.
 */

header("Access-Control-Allow-Origin: *");
header("Access-Control-Allow-Headers: Authorization");
header("Content-Type: application/json; charset=UTF-8");
header("Cache-Control: no-cache");

ini_set('display_errors', '0');
ini_set('html_errors', '0');
// Same reasoning and same closure shape as the answering route
// (aws-claude-bedrock-kb.php): emitFatalStreamError() is defined by the
// include below, and register_shutdown_function() validates a string
// callback at registration time -- so this registers a closure that checks
// function_exists() instead, which is what keeps a fatal DURING the
// bootstrap from escaping as an HTTP 500 with a completely empty body
// (this route suppresses display_errors but, before this fix, registered
// nothing to replace what that suppression removes). Its {"error": …}
// output is a valid single JSON document for this route too.
register_shutdown_function(function () {
    if (function_exists('emitFatalStreamError')) {
        emitFatalStreamError();
    }
});

if ($_SERVER['REQUEST_METHOD'] === 'OPTIONS') {
    http_response_code(200);
    exit;
}

if (!defined('AWS_CLAUDE_TOOLS_INCLUDE_ONLY')) {
    define('AWS_CLAUDE_TOOLS_INCLUDE_ONLY', true);
}
// Same chdir-bracketed include as aws-claude-bedrock-kb.php: aws-claude-tools.php
// requires its dependencies with bare relative paths, which resolve against
// the current working directory rather than include_path or this file's own
// directory -- and a php -S router does not chdir into the requested
// script's directory for us.
$bedrockKbCwd = getcwd();
chdir(__DIR__);
require_once(__DIR__ . '/aws-claude-tools.php');
require_once(__DIR__ . '/bedrock-kb-service.php');
if ($bedrockKbCwd !== false) {
    chdir($bedrockKbCwd);
}

use Aws\Exception\AwsException;

function bedrockKbCorpusFail($status, $message)
{
    http_response_code($status);
    echo json_encode(['error' => $message]);
    exit;
}

/**
 * Typed-502-with-AWS-error-code shape for a fault raised BY the S3 fallback
 * itself (bedrockKbCorpusFromS3()'s GetDataSource/ListObjectsV2 calls) --
 * shared by both call sites (a first-fallback-page call made from inside
 * the primary listing's own AwsException handler, and a tagged-cursor
 * continuation routed straight to the fallback) so the two report the same
 * class of failure identically rather than drifting the way an earlier
 * review round found (Finding 9): no partial set is returned either way.
 */
function bedrockKbCorpusFailFromS3FallbackException(AwsException $e, $primaryFault = null)
{
    logForRequest('Bedrock KB corpus S3 fallback listing failed: ' . $e->getMessage());
    bedrockKbCorpusFail(502, bedrockKbCorpusWhyFallback($primaryFault)
        . ($e->getAwsErrorCode() ?: 'ListException') . ': ' . ($e->getAwsErrorMessage() ?: $e->getMessage()));
}

/**
 * On a first page, the fallback runs only because ListKnowledgeBaseDocuments
 * failed in a fallback-shaped way, and a fallback failure reported without
 * that fault hides whether the primary listing is unsupported for this data
 * source or merely rejected a parameter. A tagged-cursor continuation never
 * attempted the primary listing, so it has no primary fault to report.
 */
function bedrockKbCorpusWhyFallback($primaryFault)
{
    return $primaryFault === null ? '' : 'ListKnowledgeBaseDocuments failed (' . $primaryFault . '); S3 fallback: ';
}

/**
 * The fallback's own refusal (bedrockKbCorpusFromS3() found nothing it can
 * list), reported as a typed 502 carrying its message -- not left to the
 * catch-all, which would answer an anonymous "Internal error" and hide the
 * one fact the caller needs: that this data source cannot be listed this way.
 * No partial set is returned.
 */
function bedrockKbCorpusFailFromS3FallbackRefusal(BedrockKbCorpusUnavailableException $e, $primaryFault = null)
{
    logForRequest('Bedrock KB corpus S3 fallback refused: ' . $e->getMessage());
    bedrockKbCorpusFail(502, bedrockKbCorpusWhyFallback($primaryFault) . $e->getMessage());
}

/**
 * Calls the S3 fallback and tags the cursor it hands back with `s3:` --
 * the one thing that makes the fallback source pageable to completion. The
 * primary source's own nextToken is tagged too (`kb:`, see the branch
 * below): the vendored SDK models NextToken as `pattern: \S*`, `max:
 * 2048` -- any non-whitespace string -- so an UNTAGGED cursor cannot
 * safely be assumed to be a primary token; it is refused instead. An
 * S3-tagged cursor on a later request is routed straight back here
 * without ever re-attempting a primary call the token was never minted
 * for. This is a single two-valued discriminator, not the multi-prefix
 * index an earlier version of this file carried (and a review found
 * untested and unnecessary, since AWS models at most one prefix): no
 * arithmetic, no clamp, nothing for a forged tag to resume wrongly -- a
 * forged `s3:` cursor still only ever yields an S3 listing of this same
 * configured data source, honestly labelled.
 */
function bedrockKbCorpusFallbackTagged($agent, $kbConfig, $limit, $cursor)
{
    $fallback = bedrockKbCorpusFromS3($agent, $kbConfig, $limit, $cursor);
    if (isset($fallback['nextCursor'])) {
        $fallback['nextCursor'] = 's3:' . $fallback['nextCursor'];
    }
    return $fallback;
}

try {
    $sla = new CMSLAClient('gpt3');
    if (!$sla->getUserId()) {
        bedrockKbCorpusFail(400, 'Only signed in users can use this service; provide a valid token.');
    }

    $kbConfig = bedrockKbConfig($settings);
    if (!bedrockKbIsConfigured($kbConfig)) {
        bedrockKbCorpusFail(500, 'No Bedrock knowledge base is configured for this instance.');
    }
    // Route-local, not a change to the shared bedrockKbIsConfigured(): the
    // answering route legitimately makes no data-source-scoped call and
    // needs no dataSourceId, but every AWS operation below is scoped to
    // {knowledgeBaseId}/datasources/{dataSourceId} -- the SDK does not
    // reject an empty one client-side, so an unconfigured dataSourceId
    // would otherwise reach AWS as "…/datasources//documents" and come back
    // as an opaque fault (or, worse, one shaped like the fallback trigger).
    if (!isset($kbConfig['dataSourceId']) || $kbConfig['dataSourceId'] === '') {
        bedrockKbCorpusFail(500, 'No Bedrock data source is configured for this instance.');
    }
    if (!bedrockKbIsEnabled($kbConfig)) {
        bedrockKbCorpusFail(403, 'The baseline retrieval route is not enabled on this instance.');
    }
    if (!bedrockKbWorkspaceAllowed($kbConfig, $_REQUEST['workspace'] ?? null)) {
        // A listing of what the corpus holds is exactly the disclosure the
        // allow-list exists to prevent, so it is scoped the same way as the
        // answering route.
        bedrockKbCorpusFail(403, 'The baseline retrieval route is not enabled for this workspace.');
    }

    $limit = isset($_REQUEST['limit']) && is_numeric($_REQUEST['limit'])
        ? max(1, min(1000, (int) $_REQUEST['limit'])) : 1000;
    $rawCursor = isset($_REQUEST['cursor']) && is_string($_REQUEST['cursor']) && $_REQUEST['cursor'] !== ''
        ? $_REQUEST['cursor'] : null;
    // BOTH sources are tagged (`kb:`, `s3:`) -- not just the fallback's.
    // The vendored SDK models the primary's own NextToken as `pattern:
    // \S*`, `max: 2048` (any non-whitespace string), so an untagged
    // "anything else is primary" rule is not collision-proof: a primary
    // token that happened to begin `s3:` would be stripped and routed to
    // the fallback, silently switching an in-progress listing to the
    // weaker source -- precisely the splice this tagging exists to
    // prevent. A cursor carrying neither tag is refused outright rather
    // than guessed at.
    $isS3Cursor = false;
    $cursor = null;
    if ($rawCursor !== null) {
        if (strncmp($rawCursor, 's3:', 3) === 0) {
            $isS3Cursor = true;
            $cursor = substr($rawCursor, 3);
        } elseif (strncmp($rawCursor, 'kb:', 3) === 0) {
            $cursor = substr($rawCursor, 3);
        } else {
            bedrockKbCorpusFail(400, 'Malformed cursor.');
        }
    }

    $agent = bedrockKbAgentClient($kbConfig);
    $out = [
        'knowledgeBaseId' => $kbConfig['knowledgeBaseId'],
        'dataSourceId' => $kbConfig['dataSourceId'],
        'source' => 'kb-documents',
        'documents' => [],
    ];

    if ($isS3Cursor) {
        // Already committed to the weaker source for this listing -- go
        // straight there without ever re-attempting a primary call this
        // cursor was never meant for (that call would fault the same way it
        // did on page 1, and Finding 1's guard below would then have to
        // refuse it as a continuation fault -- handing the caller a cursor
        // it is guaranteed to reject).
        try {
            $out = array_merge($out, bedrockKbCorpusFallbackTagged($agent, $kbConfig, $limit, $cursor));
        } catch (AwsException $e) {
            bedrockKbCorpusFailFromS3FallbackException($e);
        } catch (BedrockKbCorpusUnavailableException $e) {
            bedrockKbCorpusFailFromS3FallbackRefusal($e);
        }
    } else {
        try {
            $params = [
                'knowledgeBaseId' => $kbConfig['knowledgeBaseId'],
                'dataSourceId' => $kbConfig['dataSourceId'],
                // The service refuses more than 100 here, although the SDK's
                // shared MaxResults shape says 1000 -- and it refuses with a
                // ValidationException, the very code the fallback below reads
                // as "listing unsupported". A page is only a page: the caller
                // drains nextCursor either way, so capping it changes no answer.
                'maxResults' => min($limit, 100),
            ];
            if ($cursor !== null) {
                $params['nextToken'] = $cursor;
            }
            $page = $agent->listKnowledgeBaseDocuments($params);

            foreach (($page['documentDetails'] ?? []) as $detail) {
                $split = bedrockKbSplitS3Uri($detail['identifier']['s3']['uri'] ?? null);
                // A non-S3 identifier stays COUNTABLE rather than silently
                // dropping bucket/key -- same reasoning as a non-S3 passage's
                // `locationType` on the answering route (bedrockKbNormalizePassage):
                // a consumer indexing by bucket/key must be able to tell "this
                // document exists but isn't resolvable this way" from "this
                // document was silently lost", or it reads as an unmatchable
                // Document either way -- a false corpus mismatch.
                $document = $split !== null
                    ? ['bucket' => $split[0], 'key' => $split[1]]
                    : ['locationType' => $detail['identifier']['dataSourceType'] ?? 'UNKNOWN'];
                if (isset($detail['status'])) {
                    $document['status'] = $detail['status'];
                }
                if (isset($detail['statusReason'])) {
                    $document['statusReason'] = $detail['statusReason'];
                }
                if (isset($detail['updatedAt'])) {
                    $document['updatedAt'] = (string) $detail['updatedAt'];
                }
                $out['documents'][] = $document;
            }
            if (!empty($page['nextToken'])) {
                $out['nextCursor'] = 'kb:' . $page['nextToken'];
            }
        } catch (AwsException $e) {
            // Only an unsupported-operation-shaped fault on a FIRST request
            // (no cursor -- an S3-tagged cursor never reaches this branch at
            // all) falls back. `ValidationException` is not a dedicated
            // "operation unsupported" code -- AWS also returns it for an
            // expired or malformed nextToken -- so a fault on what is still
            // a kb-documents continuation request (an untagged cursor
            // already in hand) can never be trusted to mean "fall back":
            // doing so would silently restart the listing from the weaker
            // source mid-pagination, handing a consumer concatenating pages
            // a kb-documents prefix plus an unrelated from-scratch
            // s3-listing suffix presented as one complete listing -- exactly
            // the corpus mismatch this route exists to prevent. A source
            // change mid-pagination is not resumable, so it is a typed
            // error instead. Any other fault (any code, at any point) is
            // likewise a failure: a listing that silently shortened would
            // look exactly like a finding.
            $isFallbackTrigger = in_array($e->getAwsErrorCode(), ['ValidationException', 'UnsupportedOperationException'], true);
            if (!$isFallbackTrigger || $cursor !== null) {
                logForRequest('Bedrock KB corpus listing failed: ' . $e->getMessage());
                bedrockKbCorpusFail(502, ($e->getAwsErrorCode() ?: 'ListException') . ': ' . ($e->getAwsErrorMessage() ?: $e->getMessage()));
            }
            // $cursor is guaranteed null here (the guard above just refused
            // every other case), so this is always a FIRST fallback page.
            $primaryFault = $e->getAwsErrorCode() . ': ' . ($e->getAwsErrorMessage() ?: $e->getMessage());
            logForRequest('Bedrock KB corpus listing falls back to S3 after ' . $primaryFault);
            //
            // A second, inner catch: bedrockKbCorpusFallbackTagged() makes
            // its own AWS calls (GetDataSource, ListObjectsV2), and a fault
            // thrown from inside THIS catch block is not caught by this
            // same clause -- it would otherwise fall through to the outer
            // \Throwable handler as a generic 500, reporting the identical
            // underlying ListObjectsV2 failure differently depending on
            // whether it happened on page 1 (here) or on a later,
            // s3:-tagged continuation (the branch above, which already
            // catches it) -- the asymmetry Finding 9's own fix would
            // otherwise have introduced instead of closed.
            try {
                $out = array_merge($out, bedrockKbCorpusFallbackTagged($agent, $kbConfig, $limit, null));
            } catch (AwsException $fallbackException) {
                bedrockKbCorpusFailFromS3FallbackException($fallbackException, $primaryFault);
            } catch (BedrockKbCorpusUnavailableException $fallbackRefusal) {
                bedrockKbCorpusFailFromS3FallbackRefusal($fallbackRefusal, $primaryFault);
            }
        }
    }

    try {
        $jobs = $agent->listIngestionJobs([
            'knowledgeBaseId' => $kbConfig['knowledgeBaseId'],
            'dataSourceId' => $kbConfig['dataSourceId'],
            'maxResults' => 1,
            'sortBy' => ['attribute' => 'STARTED_AT', 'order' => 'DESCENDING'],
        ]);
        $job = ($jobs['ingestionJobSummaries'] ?? [])[0] ?? null;
        if ($job !== null) {
            $out['ingestion'] = [
                'jobId' => $job['ingestionJobId'] ?? null,
                'status' => $job['status'] ?? null,
                'startedAt' => isset($job['startedAt']) ? (string) $job['startedAt'] : null,
                'updatedAt' => isset($job['updatedAt']) ? (string) $job['updatedAt'] : null,
                'statistics' => $job['statistics'] ?? null,
            ];
        }
    } catch (AwsException $e) {
        // The ingestion report is context, not the answer: note it and go on
        // rather than failing a listing that itself succeeded.
        $out['ingestion'] = ['error' => $e->getAwsErrorCode() ?: 'ListIngestionJobsException'];
    }

    echo json_encode($out);
} catch (\Throwable $t) {
    // $t->getMessage() is logged, never echoed: a general \Throwable caught
    // here can be a transport-level exception whose message embeds the
    // request URL -- i.e. the configured bedrock_agent_endpoint host --
    // which must not reach the client any more than the request payload
    // itself does.
    //
    // NOTE: the 502 path above is NOT actually narrower than this one on
    // that count. Its own fallback, ($e->getAwsErrorMessage() ?:
    // $e->getMessage()), echoes $e->getMessage() -- and so the same
    // endpoint host -- for a transport-level AwsException, where
    // getAwsErrorMessage() is null precisely in that case. That is
    // deliberate parity with the answering route's identical fallback
    // (aws-claude-bedrock-kb.php, its own AwsException catch block, and the
    // pre-existing chat route before either of these) and is NOT being
    // changed here; only this comment's incorrect claim about it is.
    logForRequest('Bedrock KB corpus unhandled error: ' . $t->getMessage());
    if (!headers_sent()) {
        http_response_code(500);
    }
    echo json_encode(['error' => 'Internal error while listing the knowledge base corpus.']);
}
