import os
from pathlib import Path

import boto3


class S3Storage:
    def __init__(self) -> None:
        kwargs = {}
        endpoint_url = os.getenv("AWS_ENDPOINT_URL") or None
        if endpoint_url:
            kwargs["endpoint_url"] = endpoint_url
        self._client = boto3.client("s3", **kwargs)

    def download_file(self, bucket_name: str, entry_name: str, target_path: Path) -> None:
        target_path.parent.mkdir(parents=True, exist_ok=True)
        self._client.download_file(bucket_name, entry_name, str(target_path))

    def upload_file(self, bucket_name: str, entry_name: str, source_path: Path) -> None:
        self._client.upload_file(
            str(source_path),
            bucket_name,
            entry_name,
            ExtraArgs={"ContentType": "application/pdf"},
        )
