"""Configuration settings for the SMFTA Apps Build backend."""

import os
from dataclasses import dataclass


@dataclass(frozen=True)
class Settings:
    host: str = os.getenv("SMFTA_HOST", "127.0.0.1")
    port: int = int(os.getenv("SMFTA_PORT", "8000"))
    db_path: str = os.getenv(
        "SMFTA_DB_PATH",
        os.path.join(os.path.dirname(os.path.dirname(__file__)), "data", "smfta.db"),
    )
    master_secret: str = os.getenv("SMFTA_MASTER_SECRET", "")
    github_client_id: str = os.getenv("GITHUB_CLIENT_ID", "")
    github_client_secret: str = os.getenv("GITHUB_CLIENT_SECRET", "")
    max_upload_bytes: int = int(os.getenv("SMFTA_MAX_UPLOAD_BYTES", str(50 * 1024 * 1024)))
    token_ttl_seconds: int = int(os.getenv("SMFTA_TOKEN_TTL_SECONDS", str(7 * 24 * 3600)))
    github_free_minutes_limit: int = 2000


def get_settings() -> Settings:
    return Settings()
