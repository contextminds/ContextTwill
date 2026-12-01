import json
from typing import Any

from .converter import convert_s3_document
from .errors import ValidationError


def handler(event: dict[str, Any], context: Any) -> dict[str, Any]:
    try:
        bucket_name = event["bucketName"]
        entry_name = event["entryName"]
        max_doc_size = event["maxDocSize"]
        max_pages = event["maxPages"]
    except KeyError as exc:
        raise ValidationError(f"Missing required parameter: {exc.args[0]}") from exc

    overlapping_pages = event.get("overlappingPages", 0)
    files = convert_s3_document(bucket_name, entry_name, max_doc_size, max_pages, overlapping_pages)
    return {"files": files}


if __name__ == "__main__":
    import sys

    payload = json.loads(sys.stdin.read())
    print(json.dumps(handler(payload, None)))
