# Notes of a document node

Every uploaded document has its own node in the graph. This page describes the notes on that node that point to the uploaded
file, and the metadata that tells which document a note was extracted from. They are written by
`twill-apache/scripts/docmap-api/document_mapper.php` and returned by `POST /api/resources`
([openapi.yaml](../../twill-test/contracts/openapi.yaml)).

## Metadata of a note

The `metadata` of a note is an array of strings, and each string is a JSON object. Parse each entry on its own. Skip an
entry that can't be parsed or has an unknown key; don't reject the note.

### `srcDocument`: where the text came from

```json
{
  "srcDocument": {
    "name": "2026-06-09-board-meeting.md",
    "url": "https://twill.example.com/api/graphs/cD4zW/files/1781078400123.md",
    "timestampSec": 1780963200
  }
}
```

- `name`: the name of the uploaded document. Show it as the text of the link.
- `url`: the absolute URL of `GET /api/graphs/{graphId}/files/{fileName}`. The stored file has its own name, the time of the
  upload in milliseconds with the extension. A client on the same origin should take `{graphId}` and `{fileName}` out of the
  URL and build a relative one, because the host can differ from the one the client uses.
- `timestampSec`: the date of the document in seconds since 1970, or `null` when it isn't known. See
  [entity-dates.md](entity-dates.md).

The notes `S3Key` and `AccessibleUrl` described below have no metadata, so a missing `srcDocument` is normal.

`srcDocument` says which document the **text of the note** came from. It doesn't say which file a **node** is. When one
document mentions another, the mention is merged into the node of the mentioned document, and its notes carry the
`srcDocument` of the document that mentions it. The node of a document that no other document mentions has no such note. To get
a node's own file, use `AccessibleUrl`.

## `AccessibleUrl`: the file of a document node

The node of an uploaded file has a note whose subject is `http://rknown.com/data/DataProperty/AccessibleUrl`. The **body** of the note is the
absolute URL of the file:

```json
{
  "note": {
    "type": "text",
    "value": {
      "body": "https://twill.example.com/api/graphs/cD4zW/files/1781078400123.md",
      "metadata": [],
      "subject": {"uri": "http://rknown.com/data/DataProperty/AccessibleUrl"}
    }
  }
}
```

Take `{graphId}` and `{fileName}` (the stored file name) out of it, as with `srcDocument.url`. Only the node of an uploaded file
has this note. A document that is only mentioned in another document, for example an older version that was never uploaded, has none.

## `S3Key`: the file in the object storage

The same node has a note whose subject is `http://rknown.com/data/DataProperty/S3Key`. Its **body** is the key of the file in the files bucket:
`maps/{graphId}/{fileName}`.

The assistant's tool `knowledge_base_get_document_text` finds the file this way:

1. `POST /api/resources` with the URI of the document and the scope of the workspace. The response contains the `notes` of the node.
2. Find the note whose `note.value.subject.uri` is `http://rknown.com/data/DataProperty/S3Key`.
3. Its `note.value.body` is the key. It can be used as it is in `attachments[].remoteFileName` of a chat request
   (`POST /scripts/llm-api/tools/aws-claude-tools.php`), which reads from the same bucket.

If only the URL of the file is known, take `/api/graphs/{graphId}/files/{fileName}` out of it and build the key
`maps/{graphId}/{fileName}` with both parts URL-decoded. The name of the bucket is a server setting (`files_bucket`) and the API never returns it.

## List all uploaded documents of a workspace

`POST /api/resources` without a `uri` returns an empty array, so it can't list documents. Use these steps:

1. `GET /api/resources/fulltext` with an **empty `text`**, which returns the resources that the filters select. Set a `limit`,
   `stag=authoredText` and `scope=workspace:{workspaceId}`. The hits contain the URI (`resource`), but not the type. Some are
   documents that are only mentioned and have no file.
   - In workspaces filled by an older version of Twill, also send `stag=article`. That was the earlier name of the type.
2. Get the notes of the hits with `POST /api/resources`: up to 100 repeated `uri` form fields per call, and the `scope`. Use POST, because
   many URIs make a GET request line too long.
3. Every node with an `AccessibleUrl` note is an uploaded document:
   - The URI of the node identifies the document. Don't build it from the file name: the mapper shortens long
     names and adds a hash.
   - The label of the node is the original file name.
   - The `S3Key` note is the key of the file. If it is missing, build it from `AccessibleUrl` as described above.

**Don't use `srcDocument` to list documents.** It finds the documents that mention others, and misses every document that no other document
mentions.

To check the result, compare it with the graphs: every uploaded document has its own graph. `GET /api/workspace/{workspaceId}/graphs`
lists them with the original file name as `name`, and `GET /api/graphs/{graphId}/files` returns the stored file.

The `statuses` of a document node hold its properties as `group` and `value`, for example `version`, `effectiveFrom`,
`effectiveTo`, `docType`, `itemDate` and `summary`. The properties depend on the workspace's Customization File.
