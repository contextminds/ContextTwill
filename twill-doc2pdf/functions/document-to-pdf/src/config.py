import os
from dataclasses import dataclass


@dataclass(frozen=True)
class AppConfig:
    work_dir: str = os.getenv("WORK_DIR", "/tmp/bm-doc2pdf")
    libreoffice_timeout_seconds: int = int(os.getenv("LIBREOFFICE_TIMEOUT_SECONDS", "840"))


CONFIG = AppConfig()
