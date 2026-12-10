"""SQLite persistence layer with schema migrations for SMFTA Apps Build."""

import json
import os
import secrets
import sqlite3
import time
from contextlib import contextmanager
from typing import Any, Dict, List, Optional


class Database:
    """Thread-safe SQLite wrapper using per-call connections with WAL mode and migrations."""

    def __init__(self, db_path: str):
        self.db_path = os.path.abspath(db_path)
        os.makedirs(os.path.dirname(self.db_path), exist_ok=True)
        self._init_schema()
        self._run_migrations()

    def _connect(self) -> sqlite3.Connection:
        conn = sqlite3.connect(self.db_path, timeout=15)
        conn.row_factory = sqlite3.Row
        conn.execute("PRAGMA foreign_keys = ON")
        conn.execute("PRAGMA journal_mode = WAL")
        return conn

    @contextmanager
    def _connection(self):
        """Commit/rollback and always close a per-operation SQLite connection."""
        conn = self._connect()
        try:
            yield conn
            conn.commit()
        except Exception:
            conn.rollback()
            raise
        finally:
            conn.close()

    def _init_schema(self) -> None:
        with self._connection() as conn:
            conn.executescript(
                """
                CREATE TABLE IF NOT EXISTS users (
                    id TEXT PRIMARY KEY,
                    email TEXT UNIQUE NOT NULL,
                    display_name TEXT NOT NULL,
                    password_hash TEXT NOT NULL,
                    role TEXT DEFAULT 'developer',
                    created_at INTEGER NOT NULL
                );

                CREATE TABLE IF NOT EXISTS sessions (
                    token TEXT PRIMARY KEY,
                    user_id TEXT NOT NULL,
                    expires_at INTEGER NOT NULL,
                    created_at INTEGER NOT NULL,
                    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
                );

                CREATE TABLE IF NOT EXISTS github_connections (
                    user_id TEXT PRIMARY KEY,
                    github_username TEXT NOT NULL,
                    auth_type TEXT NOT NULL,
                    encrypted_token TEXT NOT NULL,
                    scopes TEXT NOT NULL,
                    updated_at INTEGER NOT NULL,
                    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
                );

                CREATE TABLE IF NOT EXISTS ai_configs (
                    user_id TEXT PRIMARY KEY,
                    provider TEXT NOT NULL,
                    endpoint_url TEXT NOT NULL,
                    model_name TEXT NOT NULL,
                    encrypted_api_key TEXT NOT NULL,
                    updated_at INTEGER NOT NULL,
                    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
                );

                CREATE TABLE IF NOT EXISTS ai_providers (
                    id TEXT PRIMARY KEY,
                    user_id TEXT NOT NULL,
                    name TEXT NOT NULL,
                    provider_type TEXT NOT NULL,
                    base_url TEXT NOT NULL,
                    model_name TEXT NOT NULL,
                    auth_type TEXT DEFAULT 'bearer',
                    headers_json TEXT DEFAULT '{}',
                    timeout_sec INTEGER DEFAULT 45,
                    enabled INTEGER DEFAULT 1,
                    encrypted_api_key TEXT NOT NULL,
                    updated_at INTEGER NOT NULL,
                    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
                );

                CREATE TABLE IF NOT EXISTS projects (
                    id TEXT PRIMARY KEY,
                    user_id TEXT NOT NULL,
                    name TEXT NOT NULL,
                    source_type TEXT NOT NULL,
                    package_name TEXT NOT NULL,
                    github_repo TEXT DEFAULT '',
                    github_branch TEXT DEFAULT '',
                    storage_path TEXT DEFAULT '',
                    metadata_json TEXT NOT NULL,
                    created_at INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL,
                    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
                );

                CREATE TABLE IF NOT EXISTS build_jobs (
                    id TEXT PRIMARY KEY,
                    user_id TEXT NOT NULL,
                    project_id TEXT NOT NULL,
                    project_name TEXT NOT NULL,
                    package_name TEXT DEFAULT '',
                    version_name TEXT DEFAULT '1.0.0',
                    version_code INTEGER DEFAULT 1,
                    build_type TEXT NOT NULL,
                    github_repo TEXT NOT NULL,
                    github_branch TEXT NOT NULL,
                    github_run_id INTEGER DEFAULT 0,
                    commit_sha TEXT DEFAULT '',
                    status TEXT NOT NULL,
                    verification_status TEXT DEFAULT 'PENDING',
                    verification_details_json TEXT DEFAULT '{}',
                    steps_json TEXT DEFAULT '[]',
                    logs TEXT DEFAULT '',
                    error_summary TEXT DEFAULT '',
                    started_at INTEGER NOT NULL,
                    completed_at INTEGER DEFAULT 0,
                    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
                );

                CREATE TABLE IF NOT EXISTS build_queue (
                    id TEXT PRIMARY KEY,
                    user_id TEXT NOT NULL,
                    project_id TEXT NOT NULL,
                    project_name TEXT NOT NULL,
                    build_type TEXT NOT NULL,
                    github_repo TEXT NOT NULL,
                    github_branch TEXT NOT NULL,
                    config_json TEXT NOT NULL,
                    position INTEGER NOT NULL,
                    status TEXT NOT NULL,
                    created_at INTEGER NOT NULL,
                    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
                );

                CREATE TABLE IF NOT EXISTS artifacts (
                    id TEXT PRIMARY KEY,
                    build_id TEXT NOT NULL,
                    user_id TEXT NOT NULL,
                    name TEXT NOT NULL,
                    artifact_type TEXT NOT NULL,
                    github_artifact_id INTEGER DEFAULT 0,
                    download_url TEXT NOT NULL,
                    local_path TEXT DEFAULT '',
                    sha256 TEXT DEFAULT '',
                    signing_status TEXT DEFAULT 'UNVERIFIED',
                    verified INTEGER DEFAULT 0,
                    size_bytes INTEGER DEFAULT 0,
                    created_at INTEGER NOT NULL,
                    FOREIGN KEY (build_id) REFERENCES build_jobs(id) ON DELETE CASCADE
                );

                CREATE TABLE IF NOT EXISTS ai_repair_history (
                    id TEXT PRIMARY KEY,
                    user_id TEXT NOT NULL,
                    build_id TEXT DEFAULT '',
                    error_summary TEXT NOT NULL,
                    root_cause TEXT NOT NULL,
                    changed_files_json TEXT DEFAULT '[]',
                    patch_branch TEXT DEFAULT '',
                    test_status TEXT DEFAULT 'NOT_TESTED',
                    rebuild_status TEXT DEFAULT 'NOT_TESTED',
                    created_at INTEGER NOT NULL,
                    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
                );

                CREATE TABLE IF NOT EXISTS security_scan_reports (
                    id TEXT PRIMARY KEY,
                    user_id TEXT NOT NULL,
                    package_name TEXT NOT NULL,
                    sha256 TEXT DEFAULT '',
                    signing_status TEXT DEFAULT 'UNVERIFIED',
                    permissions_json TEXT DEFAULT '[]',
                    findings_json TEXT DEFAULT '[]',
                    overall_status TEXT NOT NULL,
                    created_at INTEGER NOT NULL,
                    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
                );

                CREATE TABLE IF NOT EXISTS system_settings (
                    key TEXT PRIMARY KEY,
                    value TEXT NOT NULL,
                    updated_at INTEGER NOT NULL
                );
                """
            )

    def _run_migrations(self) -> None:
        """Idempotent column migrations for existing SQLite databases."""
        migrations = {
            "users": [("role", "TEXT DEFAULT 'developer'")],
            "build_jobs": [
                ("package_name", "TEXT DEFAULT ''"),
                ("version_name", "TEXT DEFAULT '1.0.0'"),
                ("version_code", "INTEGER DEFAULT 1"),
                ("commit_sha", "TEXT DEFAULT ''"),
                ("verification_status", "TEXT DEFAULT 'PENDING'"),
                ("verification_details_json", "TEXT DEFAULT '{}'"),
                ("steps_json", "TEXT DEFAULT '[]'"),
            ],
            "artifacts": [
                ("local_path", "TEXT DEFAULT ''"),
                ("sha256", "TEXT DEFAULT ''"),
                ("signing_status", "TEXT DEFAULT 'UNVERIFIED'"),
                ("verified", "INTEGER DEFAULT 0"),
            ],
        }
        with self._connection() as conn:
            for table, cols in migrations.items():
                existing = {
                    row["name"]
                    for row in conn.execute(f"PRAGMA table_info({table})").fetchall()
                }
                for col_name, col_def in cols:
                    if col_name not in existing:
                        conn.execute(f"ALTER TABLE {table} ADD COLUMN {col_name} {col_def}")

    # --- Users & Sessions ---
    def create_user(self, email: str, display_name: str, password_hash: str, role: str = "developer") -> Dict[str, Any]:
        user_id = f"usr_{secrets.token_hex(8)}"
        now = int(time.time())
        with self._connection() as conn:
            conn.execute(
                "INSERT INTO users (id, email, display_name, password_hash, role, created_at) VALUES (?, ?, ?, ?, ?, ?)",
                (user_id, email.lower().strip(), display_name.strip(), password_hash, role, now),
            )
        return {"id": user_id, "email": email.lower().strip(), "display_name": display_name.strip(), "role": role, "created_at": now}

    def get_user_by_email(self, email: str) -> Optional[Dict[str, Any]]:
        with self._connection() as conn:
            row = conn.execute("SELECT * FROM users WHERE email = ?", (email.lower().strip(),)).fetchone()
            return dict(row) if row else None

    def get_user_by_id(self, user_id: str) -> Optional[Dict[str, Any]]:
        with self._connection() as conn:
            row = conn.execute("SELECT id, email, display_name, role, created_at FROM users WHERE id = ?", (user_id,)).fetchone()
            return dict(row) if row else None

    def create_session(self, user_id: str, ttl_seconds: int) -> str:
        token = f"smfta_{secrets.token_urlsafe(32)}"
        now = int(time.time())
        with self._connection() as conn:
            conn.execute(
                "INSERT INTO sessions (token, user_id, expires_at, created_at) VALUES (?, ?, ?, ?)",
                (token, user_id, now + ttl_seconds, now),
            )
        return token

    def get_session_user(self, token: str) -> Optional[Dict[str, Any]]:
        now = int(time.time())
        with self._connection() as conn:
            row = conn.execute(
                """
                SELECT u.id, u.email, u.display_name, u.role, u.created_at
                FROM sessions s
                JOIN users u ON s.user_id = u.id
                WHERE s.token = ? AND s.expires_at > ?
                """,
                (token, now),
            ).fetchone()
            return dict(row) if row else None

    def delete_session(self, token: str) -> None:
        with self._connection() as conn:
            conn.execute("DELETE FROM sessions WHERE token = ?", (token,))

    # --- GitHub Connections ---
    def save_github_connection(
        self, user_id: str, username: str, auth_type: str, encrypted_token: str, scopes: str
    ) -> None:
        now = int(time.time())
        with self._connection() as conn:
            conn.execute(
                """
                INSERT INTO github_connections (user_id, github_username, auth_type, encrypted_token, scopes, updated_at)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT(user_id) DO UPDATE SET
                    github_username = excluded.github_username,
                    auth_type = excluded.auth_type,
                    encrypted_token = excluded.encrypted_token,
                    scopes = excluded.scopes,
                    updated_at = excluded.updated_at
                """,
                (user_id, username, auth_type, encrypted_token, scopes, now),
            )

    def get_github_connection(self, user_id: str) -> Optional[Dict[str, Any]]:
        with self._connection() as conn:
            row = conn.execute("SELECT * FROM github_connections WHERE user_id = ?", (user_id,)).fetchone()
            return dict(row) if row else None

    def delete_github_connection(self, user_id: str) -> None:
        with self._connection() as conn:
            conn.execute("DELETE FROM github_connections WHERE user_id = ?", (user_id,))

    # --- Legacy single AI config + Multi-Provider AI Manager ---
    def save_ai_config(
        self, user_id: str, provider: str, endpoint_url: str, model_name: str, encrypted_api_key: str
    ) -> None:
        now = int(time.time())
        with self._connection() as conn:
            conn.execute(
                """
                INSERT INTO ai_configs (user_id, provider, endpoint_url, model_name, encrypted_api_key, updated_at)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT(user_id) DO UPDATE SET
                    provider = excluded.provider,
                    endpoint_url = excluded.endpoint_url,
                    model_name = excluded.model_name,
                    encrypted_api_key = excluded.encrypted_api_key,
                    updated_at = excluded.updated_at
                """,
                (user_id, provider, endpoint_url, model_name, encrypted_api_key, now),
            )

    def get_ai_config(self, user_id: str) -> Optional[Dict[str, Any]]:
        with self._connection() as conn:
            row = conn.execute("SELECT * FROM ai_configs WHERE user_id = ?", (user_id,)).fetchone()
            return dict(row) if row else None

    def create_ai_provider(
        self,
        user_id: str,
        name: str,
        provider_type: str,
        base_url: str,
        model_name: str,
        auth_type: str,
        headers: Dict[str, str],
        timeout_sec: int,
        enabled: bool,
        encrypted_api_key: str,
    ) -> Dict[str, Any]:
        pid = f"aip_{secrets.token_hex(6)}"
        now = int(time.time())
        with self._connection() as conn:
            conn.execute(
                """
                INSERT INTO ai_providers (id, user_id, name, provider_type, base_url, model_name, auth_type, headers_json, timeout_sec, enabled, encrypted_api_key, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (pid, user_id, name, provider_type, base_url, model_name, auth_type, json.dumps(headers), timeout_sec, int(enabled), encrypted_api_key, now),
            )
        return {
            "id": pid,
            "name": name,
            "provider_type": provider_type,
            "base_url": base_url,
            "model_name": model_name,
            "auth_type": auth_type,
            "timeout_sec": timeout_sec,
            "enabled": enabled,
            "updated_at": now,
        }

    def list_ai_providers(self, user_id: str) -> List[Dict[str, Any]]:
        with self._connection() as conn:
            rows = conn.execute(
                "SELECT id, name, provider_type, base_url, model_name, auth_type, headers_json, timeout_sec, enabled, updated_at FROM ai_providers WHERE user_id = ? ORDER BY updated_at DESC",
                (user_id,),
            ).fetchall()
            out = []
            for r in rows:
                d = dict(r)
                d["enabled"] = bool(d["enabled"])
                d["headers"] = json.loads(d.pop("headers_json") or "{}")
                out.append(d)
            return out

    def get_ai_provider(self, provider_id: str, user_id: str) -> Optional[Dict[str, Any]]:
        with self._connection() as conn:
            row = conn.execute("SELECT * FROM ai_providers WHERE id = ? AND user_id = ?", (provider_id, user_id)).fetchone()
            return dict(row) if row else None

    def delete_ai_provider(self, provider_id: str, user_id: str) -> bool:
        with self._connection() as conn:
            cur = conn.execute("DELETE FROM ai_providers WHERE id = ? AND user_id = ?", (provider_id, user_id))
            return cur.rowcount > 0

    # --- Projects ---
    def create_project(
        self,
        user_id: str,
        name: str,
        source_type: str,
        package_name: str,
        github_repo: str = "",
        github_branch: str = "",
        storage_path: str = "",
        metadata: Optional[Dict[str, Any]] = None,
    ) -> Dict[str, Any]:
        project_id = f"prj_{secrets.token_hex(8)}"
        now = int(time.time())
        meta_json = json.dumps(metadata or {})
        with self._connection() as conn:
            conn.execute(
                """
                INSERT INTO projects (id, user_id, name, source_type, package_name, github_repo, github_branch, storage_path, metadata_json, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (project_id, user_id, name, source_type, package_name, github_repo, github_branch, storage_path, meta_json, now, now),
            )
        return {
            "id": project_id,
            "user_id": user_id,
            "name": name,
            "source_type": source_type,
            "package_name": package_name,
            "github_repo": github_repo,
            "github_branch": github_branch,
            "metadata": metadata or {},
            "created_at": now,
        }

    def get_project(self, project_id: str, user_id: str) -> Optional[Dict[str, Any]]:
        with self._connection() as conn:
            row = conn.execute(
                "SELECT * FROM projects WHERE id = ? AND user_id = ?",
                (project_id, user_id),
            ).fetchone()
            if not row:
                return None
            item = dict(row)
            item["metadata"] = json.loads(item.pop("metadata_json") or "{}")
            return item

    def list_projects(self, user_id: str) -> List[Dict[str, Any]]:
        with self._connection() as conn:
            rows = conn.execute(
                "SELECT id, name, source_type, package_name, github_repo, github_branch, metadata_json, created_at, updated_at FROM projects WHERE user_id = ? ORDER BY updated_at DESC",
                (user_id,),
            ).fetchall()
            out = []
            for r in rows:
                d = dict(r)
                d["metadata"] = json.loads(d.pop("metadata_json") or "{}")
                out.append(d)
            return out

    # --- Build Queue ---
    def enqueue_build(
        self,
        user_id: str,
        project_id: str,
        project_name: str,
        build_type: str,
        github_repo: str,
        github_branch: str,
        config: Dict[str, Any],
    ) -> Dict[str, Any]:
        qid = f"que_{secrets.token_hex(6)}"
        now = int(time.time())
        with self._connection() as conn:
            row = conn.execute("SELECT COALESCE(MAX(position), 0) AS max_pos FROM build_queue WHERE user_id = ?", (user_id,)).fetchone()
            pos = int(row["max_pos"]) + 1
            conn.execute(
                """
                INSERT INTO build_queue (id, user_id, project_id, project_name, build_type, github_repo, github_branch, config_json, position, status, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'WAITING', ?)
                """,
                (qid, user_id, project_id, project_name, build_type, github_repo, github_branch, json.dumps(config), pos, now),
            )
        return {
            "id": qid,
            "project_id": project_id,
            "project_name": project_name,
            "build_type": build_type,
            "github_repo": github_repo,
            "github_branch": github_branch,
            "config": config,
            "position": pos,
            "status": "WAITING",
            "created_at": now,
        }

    def list_queue(self, user_id: str) -> List[Dict[str, Any]]:
        with self._connection() as conn:
            rows = conn.execute("SELECT * FROM build_queue WHERE user_id = ? ORDER BY position ASC", (user_id,)).fetchall()
            out = []
            for r in rows:
                d = dict(r)
                d["config"] = json.loads(d.pop("config_json") or "{}")
                out.append(d)
            return out

    def remove_from_queue(self, queue_id: str, user_id: str) -> bool:
        with self._connection() as conn:
            cur = conn.execute("DELETE FROM build_queue WHERE id = ? AND user_id = ?", (queue_id, user_id))
            return cur.rowcount > 0

    # --- Build Jobs & Artifacts ---
    def create_build_job(
        self,
        user_id: str,
        project_id: str,
        project_name: str,
        build_type: str,
        github_repo: str,
        github_branch: str,
        github_run_id: int = 0,
        status: str = "QUEUED",
        package_name: str = "",
        version_name: str = "1.0.0",
        version_code: int = 1,
    ) -> Dict[str, Any]:
        build_id = f"bld_{secrets.token_hex(8)}"
        now = int(time.time())
        with self._connection() as conn:
            conn.execute(
                """
                INSERT INTO build_jobs (id, user_id, project_id, project_name, package_name, version_name, version_code, build_type, github_repo, github_branch, github_run_id, status, started_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (build_id, user_id, project_id, project_name, package_name, version_name, version_code, build_type, github_repo, github_branch, github_run_id, status, now),
            )
        return {
            "id": build_id,
            "project_id": project_id,
            "project_name": project_name,
            "package_name": package_name,
            "version_name": version_name,
            "version_code": version_code,
            "build_type": build_type,
            "github_repo": github_repo,
            "github_branch": github_branch,
            "github_run_id": github_run_id,
            "commit_sha": "",
            "status": status,
            "verification_status": "PENDING",
            "steps": [],
            "started_at": now,
            "completed_at": 0,
        }

    def update_build_job(
        self,
        build_id: str,
        status: Optional[str] = None,
        github_run_id: Optional[int] = None,
        commit_sha: Optional[str] = None,
        steps: Optional[List[Dict[str, Any]]] = None,
        verification_status: Optional[str] = None,
        verification_details: Optional[Dict[str, Any]] = None,
        logs: Optional[str] = None,
        error_summary: Optional[str] = None,
        completed_at: Optional[int] = None,
    ) -> None:
        fields = []
        values: List[Any] = []
        if status is not None:
            fields.append("status = ?")
            values.append(status)
        if github_run_id is not None:
            fields.append("github_run_id = ?")
            values.append(github_run_id)
        if commit_sha is not None:
            fields.append("commit_sha = ?")
            values.append(commit_sha)
        if steps is not None:
            fields.append("steps_json = ?")
            values.append(json.dumps(steps))
        if verification_status is not None:
            fields.append("verification_status = ?")
            values.append(verification_status)
        if verification_details is not None:
            fields.append("verification_details_json = ?")
            values.append(json.dumps(verification_details))
        if logs is not None:
            fields.append("logs = ?")
            values.append(logs)
        if error_summary is not None:
            fields.append("error_summary = ?")
            values.append(error_summary)
        if completed_at is not None:
            fields.append("completed_at = ?")
            values.append(completed_at)
        if not fields:
            return
        values.append(build_id)
        with self._connection() as conn:
            conn.execute(f"UPDATE build_jobs SET {', '.join(fields)} WHERE id = ?", values)

    def get_build_job(self, build_id: str, user_id: str) -> Optional[Dict[str, Any]]:
        with self._connection() as conn:
            row = conn.execute("SELECT * FROM build_jobs WHERE id = ? AND user_id = ?", (build_id, user_id)).fetchone()
            if not row:
                return None
            d = dict(row)
            d["steps"] = json.loads(d.pop("steps_json") or "[]")
            d["verification_details"] = json.loads(d.pop("verification_details_json") or "{}")
            return d

    def list_build_jobs(self, user_id: str) -> List[Dict[str, Any]]:
        with self._connection() as conn:
            rows = conn.execute(
                "SELECT id, project_id, project_name, package_name, version_name, version_code, build_type, github_repo, github_branch, github_run_id, commit_sha, status, verification_status, error_summary, started_at, completed_at FROM build_jobs WHERE user_id = ? ORDER BY started_at DESC",
                (user_id,),
            ).fetchall()
            return [dict(r) for r in rows]

    def add_artifact(
        self,
        build_id: str,
        user_id: str,
        name: str,
        artifact_type: str,
        github_artifact_id: int,
        download_url: str,
        size_bytes: int,
        local_path: str = "",
        sha256: str = "",
        signing_status: str = "UNVERIFIED",
        verified: bool = False,
    ) -> Dict[str, Any]:
        art_id = f"art_{secrets.token_hex(8)}"
        now = int(time.time())
        with self._connection() as conn:
            conn.execute(
                """
                INSERT INTO artifacts (id, build_id, user_id, name, artifact_type, github_artifact_id, download_url, local_path, sha256, signing_status, verified, size_bytes, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (art_id, build_id, user_id, name, artifact_type, github_artifact_id, download_url, local_path, sha256, signing_status, int(verified), size_bytes, now),
            )
        return {
            "id": art_id,
            "build_id": build_id,
            "name": name,
            "artifact_type": artifact_type,
            "github_artifact_id": github_artifact_id,
            "download_url": f"/api/artifacts/{art_id}/download",
            "sha256": sha256,
            "signing_status": signing_status,
            "verified": verified,
            "size_bytes": size_bytes,
            "created_at": now,
        }

    def get_artifact(self, artifact_id: str, user_id: str) -> Optional[Dict[str, Any]]:
        with self._connection() as conn:
            row = conn.execute("SELECT * FROM artifacts WHERE id = ? AND user_id = ?", (artifact_id, user_id)).fetchone()
            if not row:
                return None
            d = dict(row)
            d["verified"] = bool(d["verified"])
            return d

    def update_artifact_verification(
        self, artifact_id: str, local_path: str, sha256: str, signing_status: str, verified: bool, size_bytes: int, name: str
    ) -> None:
        with self._connection() as conn:
            conn.execute(
                """
                UPDATE artifacts SET local_path = ?, sha256 = ?, signing_status = ?, verified = ?, size_bytes = ?, name = ?
                WHERE id = ?
                """,
                (local_path, sha256, signing_status, int(verified), size_bytes, name, artifact_id),
            )

    def list_artifacts(self, build_id: str, user_id: str) -> List[Dict[str, Any]]:
        with self._connection() as conn:
            rows = conn.execute(
                "SELECT id, build_id, name, artifact_type, github_artifact_id, sha256, signing_status, verified, size_bytes, created_at FROM artifacts WHERE build_id = ? AND user_id = ? ORDER BY created_at DESC",
                (build_id, user_id),
            ).fetchall()
            out = []
            for r in rows:
                d = dict(r)
                d["verified"] = bool(d["verified"])
                d["download_url"] = f"/api/artifacts/{d['id']}/download" if d["verified"] else ""
                out.append(d)
            return out

    # --- Admin / Customer Management ---
    def list_users(self) -> List[Dict[str, Any]]:
        with self._connection() as conn:
            rows = conn.execute("SELECT id, email, display_name, role, created_at FROM users ORDER BY created_at DESC").fetchall()
            return [dict(r) for r in rows]

    # --- AI Repair Audit History ---
    def add_repair_history(
        self,
        user_id: str,
        build_id: str,
        error_summary: str,
        root_cause: str,
        changed_files: List[str],
        patch_branch: str,
        test_status: str = "NOT_TESTED",
        rebuild_status: str = "NOT_TESTED",
    ) -> Dict[str, Any]:
        rid = f"rep_{secrets.token_hex(6)}"
        now = int(time.time())
        with self._connection() as conn:
            conn.execute(
                """
                INSERT INTO ai_repair_history (id, user_id, build_id, error_summary, root_cause, changed_files_json, patch_branch, test_status, rebuild_status, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (rid, user_id, build_id, error_summary, root_cause, json.dumps(changed_files), patch_branch, test_status, rebuild_status, now),
            )
        return {
            "id": rid,
            "build_id": build_id,
            "error_summary": error_summary,
            "root_cause": root_cause,
            "changed_files": changed_files,
            "patch_branch": patch_branch,
            "test_status": test_status,
            "rebuild_status": rebuild_status,
            "created_at": now,
        }

    def list_repair_history(self, user_id: str) -> List[Dict[str, Any]]:
        with self._connection() as conn:
            rows = conn.execute("SELECT * FROM ai_repair_history WHERE user_id = ? ORDER BY created_at DESC", (user_id,)).fetchall()
            out = []
            for r in rows:
                d = dict(r)
                d["changed_files"] = json.loads(d.pop("changed_files_json") or "[]")
                out.append(d)
            return out

    # --- Security Scan Reports ---
    def add_security_scan(
        self,
        user_id: str,
        package_name: str,
        sha256: str,
        signing_status: str,
        permissions: List[str],
        findings: List[str],
        overall_status: str,
    ) -> Dict[str, Any]:
        sid = f"sec_{secrets.token_hex(6)}"
        now = int(time.time())
        with self._connection() as conn:
            conn.execute(
                """
                INSERT INTO security_scan_reports (id, user_id, package_name, sha256, signing_status, permissions_json, findings_json, overall_status, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (sid, user_id, package_name, sha256, signing_status, json.dumps(permissions), json.dumps(findings), overall_status, now),
            )
        return {
            "id": sid,
            "package_name": package_name,
            "sha256": sha256,
            "signing_status": signing_status,
            "permissions": permissions,
            "findings": findings,
            "overall_status": overall_status,
            "created_at": now,
        }

    def list_security_scans(self, user_id: str) -> List[Dict[str, Any]]:
        with self._connection() as conn:
            rows = conn.execute("SELECT * FROM security_scan_reports WHERE user_id = ? ORDER BY created_at DESC", (user_id,)).fetchall()
            out = []
            for r in rows:
                d = dict(r)
                d["permissions"] = json.loads(d.pop("permissions_json") or "[]")
                d["findings"] = json.loads(d.pop("findings_json") or "[]")
                out.append(d)
            return out

    # --- System Settings ---
    def set_system_setting(self, key: str, value: str) -> None:
        now = int(time.time())
        with self._connection() as conn:
            conn.execute(
                """
                INSERT INTO system_settings (key, value, updated_at)
                VALUES (?, ?, ?)
                ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at
                """,
                (key, value, now),
            )

    def get_system_settings(self) -> Dict[str, str]:
        with self._connection() as conn:
            rows = conn.execute("SELECT key, value FROM system_settings").fetchall()
            return {r["key"]: r["value"] for r in rows}
