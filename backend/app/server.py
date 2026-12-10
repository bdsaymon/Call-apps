"""REST API server for SMFTA Apps Build."""

import base64
import io
import json
import os
import re
import time
import urllib.parse
import zipfile
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Any, Dict, Optional, Tuple

from . import ai_proxy, artifact_verifier, github_client, web_to_apk
from .config import Settings, get_settings
from .database import Database
from .security import (
    TokenCipher,
    hash_password,
    load_or_create_master_key,
    redact_secrets,
    validate_upload,
    verify_password,
)


class AppContext:
    def __init__(self, settings: Settings):
        self.settings = settings
        data_dir = os.path.dirname(os.path.abspath(settings.db_path))
        master_key = load_or_create_master_key(data_dir, settings.master_secret)
        self.cipher = TokenCipher(master_key)
        self.db = Database(settings.db_path)
        self.uploads_dir = os.path.join(data_dir, "uploads")
        os.makedirs(self.uploads_dir, exist_ok=True)


def make_handler(ctx: AppContext):
    class SmftaRequestHandler(BaseHTTPRequestHandler):
        server_version = "SMFTA-Apps-Build/1.0"

        def log_message(self, format: str, *args: Any) -> None:
            # Suppress noisy stdout logging during tests; redact secrets if logged.
            pass

        def _send_json(self, status: int, payload: Dict[str, Any]) -> None:
            body = json.dumps(payload).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.send_header("X-Content-Type-Options", "nosniff")
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(body)

        def _read_json(self) -> Tuple[Optional[Dict[str, Any]], Optional[str]]:
            try:
                length = int(self.headers.get("Content-Length", "0"))
            except ValueError:
                return None, "Invalid Content-Length header."
            if length <= 0:
                return {}, None
            if length > ctx.settings.max_upload_bytes + 1024 * 1024:
                return None, "Request body exceeds maximum allowed limit."
            raw = self.rfile.read(length)
            try:
                data = json.loads(raw.decode("utf-8"))
                if not isinstance(data, dict):
                    return None, "JSON body must be an object."
                return data, None
            except Exception:
                return None, "Invalid JSON payload."

        def _require_user(self) -> Optional[Dict[str, Any]]:
            auth = self.headers.get("Authorization", "")
            if not auth.startswith("Bearer "):
                self._send_json(401, {"error": "Missing or invalid Authorization header."})
                return None
            token = auth[len("Bearer "):].strip()
            user = ctx.db.get_session_user(token)
            if not user:
                self._send_json(401, {"error": "Invalid or expired session token."})
                return None
            user["_session_token"] = token
            return user

        def _require_github_token(self, user_id: str) -> Optional[str]:
            conn = ctx.db.get_github_connection(user_id)
            if not conn:
                self._send_json(400, {"error": "GitHub account is not connected."})
                return None
            try:
                return ctx.cipher.decrypt(conn["encrypted_token"])
            except Exception:
                self._send_json(500, {"error": "Failed to decrypt stored GitHub token. Please reconnect."})
                return None

        def do_GET(self) -> None:
            parsed = urllib.parse.urlparse(self.path)
            path = parsed.path
            query = urllib.parse.parse_qs(parsed.query)

            if path == "/health":
                self._send_json(200, {"status": "ok", "service": "smfta-apps-build-api", "version": "1.0.0"})
                return

            if path == "/api/quota":
                self._send_json(
                    200,
                    {
                        "tier": "zero_cost_free_tier",
                        "github_actions_free_minutes": ctx.settings.github_free_minutes_limit,
                        "max_upload_mb": ctx.settings.max_upload_bytes // (1024 * 1024),
                        "paid_services_enabled": False,
                    },
                )
                return

            user = self._require_user()
            if not user:
                return

            if path == "/api/auth/me":
                self._send_json(200, {"user": {k: v for k, v in user.items() if not k.startswith("_")}})
                return

            if path == "/api/github/status":
                conn = ctx.db.get_github_connection(user["id"])
                if not conn:
                    self._send_json(200, {"connected": False})
                else:
                    self._send_json(
                        200,
                        {
                            "connected": True,
                            "username": conn["github_username"],
                            "auth_type": conn["auth_type"],
                            "scopes": conn["scopes"],
                            "updated_at": conn["updated_at"],
                        },
                    )
                return

            if path == "/api/github/repos":
                token = self._require_github_token(user["id"])
                if not token:
                    return
                page = int(query.get("page", ["1"])[0])
                try:
                    repos = github_client.list_repositories(token, page=page)
                    self._send_json(200, {"repositories": repos})
                except github_client.GitHubApiError as exc:
                    self._send_json(exc.status_code, {"error": str(exc), "rate_limit": exc.rate_limit})
                return

            m_branch = re.match(r"^/api/github/repos/([^/]+)/([^/]+)/branches$", path)
            if m_branch:
                token = self._require_github_token(user["id"])
                if not token:
                    return
                owner, repo = m_branch.group(1), m_branch.group(2)
                try:
                    branches = github_client.list_branches(token, owner, repo)
                    self._send_json(200, {"branches": branches})
                except github_client.GitHubApiError as exc:
                    self._send_json(exc.status_code, {"error": str(exc)})
                return

            if path == "/api/projects":
                projects = ctx.db.list_projects(user["id"])
                self._send_json(200, {"projects": projects})
                return

            if path == "/api/builds":
                builds = ctx.db.list_build_jobs(user["id"])
                self._send_json(200, {"builds": builds})
                return

            if path == "/api/diagnostics":
                gh_conn = ctx.db.get_github_connection(user["id"])
                providers = ctx.db.list_ai_providers(user["id"])
                ai_cfg = ctx.db.get_ai_config(user["id"])
                checks = [
                    {"name": "Backend API", "status": "PASS", "detail": "REST API operational"},
                    {"name": "Database (SQLite WAL)", "status": "PASS", "detail": os.path.basename(ctx.settings.db_path)},
                    {
                        "name": "GitHub Connection",
                        "status": "PASS" if gh_conn else "NOT_CONFIGURED",
                        "detail": f"@{gh_conn['github_username']} (scopes: {gh_conn['scopes']})" if gh_conn else "Connect GitHub token",
                    },
                    {
                        "name": "AI Provider",
                        "status": "PASS" if (providers or ai_cfg) else "NOT_CONFIGURED",
                        "detail": f"{len(providers)} provider(s) configured" if providers else ("Legacy provider configured" if ai_cfg else "No AI provider configured"),
                    },
                    {"name": "Artifact Storage", "status": "PASS" if os.path.isdir(ctx.uploads_dir) else "FAIL", "detail": ctx.uploads_dir},
                ]
                self._send_json(200, {"checks": checks})
                return

            if path == "/api/queue":
                self._send_json(200, {"queue": ctx.db.list_queue(user["id"])})
                return

            if path == "/api/ai/providers":
                self._send_json(200, {"providers": ctx.db.list_ai_providers(user["id"])})
                return

            m_dl = re.match(r"^/api/artifacts/([^/]+)/download$", path)
            if m_dl:
                art = ctx.db.get_artifact(m_dl.group(1), user["id"])
                if not art:
                    self._send_json(404, {"error": "Artifact not found."})
                    return
                if not art["verified"]:
                    self._send_json(403, {"error": "Artifact has not passed verification. Download is blocked."})
                    return
                local_path = art.get("local_path", "")
                if not local_path or not os.path.exists(local_path):
                    self._send_json(404, {"error": "Verified artifact file missing on server."})
                    return
                with open(local_path, "rb") as f:
                    raw = f.read()
                self.send_response(200)
                self.send_header("Content-Type", "application/octet-stream")
                self.send_header("Content-Disposition", f'attachment; filename="{os.path.basename(local_path)}"')
                self.send_header("Content-Length", str(len(raw)))
                self.send_header("X-Artifact-SHA256", art.get("sha256", ""))
                self.end_headers()
                self.wfile.write(raw)
                return

            m_build = re.match(r"^/api/builds/([^/]+)$", path)
            if m_build:
                build = ctx.db.get_build_job(m_build.group(1), user["id"])
                if not build:
                    self._send_json(404, {"error": "Build job not found."})
                    return
                if build["github_run_id"] and build["status"] in {"QUEUED", "IN_PROGRESS", "queued", "in_progress", "UNKNOWN"}:
                    conn = ctx.db.get_github_connection(user["id"])
                    if conn:
                        try:
                            token = ctx.cipher.decrypt(conn["encrypted_token"])
                            owner, repo = build["github_repo"].split("/", 1)
                            details = github_client.get_workflow_run_details(token, owner, repo, build["github_run_id"])
                            new_status = details["workflow_status"]
                            completed_at = int(time.time()) if new_status in {"SUCCESS", "FAILURE", "CANCELLED"} else 0
                            ctx.db.update_build_job(
                                build["id"],
                                status=new_status,
                                commit_sha=details["commit_sha"],
                                steps=details["steps"],
                                completed_at=completed_at,
                            )
                            build["status"] = new_status
                            build["commit_sha"] = details["commit_sha"]
                            build["steps"] = details["steps"]
                            build["completed_at"] = completed_at
                        except Exception:
                            pass
                self._send_json(200, {"build": build})
                return

            m_logs = re.match(r"^/api/builds/([^/]+)/logs$", path)
            if m_logs:
                build = ctx.db.get_build_job(m_logs.group(1), user["id"])
                if not build:
                    self._send_json(404, {"error": "Build job not found."})
                    return
                logs = build.get("logs", "")
                if build["github_run_id"]:
                    conn = ctx.db.get_github_connection(user["id"])
                    if conn:
                        try:
                            token = ctx.cipher.decrypt(conn["encrypted_token"])
                            owner, repo = build["github_repo"].split("/", 1)
                            logs = github_client.get_run_jobs_summary(token, owner, repo, build["github_run_id"])
                            ctx.db.update_build_job(build["id"], logs=logs)
                        except Exception:
                            pass
                self._send_json(200, {"build_id": build["id"], "logs": redact_secrets(logs)})
                return

            m_art = re.match(r"^/api/builds/([^/]+)/artifacts$", path)
            if m_art:
                build = ctx.db.get_build_job(m_art.group(1), user["id"])
                if not build:
                    self._send_json(404, {"error": "Build job not found."})
                    return
                if build["github_run_id"]:
                    conn = ctx.db.get_github_connection(user["id"])
                    if conn:
                        try:
                            token = ctx.cipher.decrypt(conn["encrypted_token"])
                            owner, repo = build["github_repo"].split("/", 1)
                            gh_arts = github_client.list_run_artifacts(token, owner, repo, build["github_run_id"])
                            existing = {a["github_artifact_id"] for a in ctx.db.list_artifacts(build["id"], user["id"])}
                            for a in gh_arts:
                                if a["id"] not in existing:
                                    atype = "aab" if "aab" in a["name"].lower() else "apk"
                                    ctx.db.add_artifact(
                                        build["id"],
                                        user["id"],
                                        a["name"],
                                        atype,
                                        a["id"],
                                        a["archive_download_url"],
                                        a["size_in_bytes"],
                                    )
                        except Exception:
                            pass
                self._send_json(200, {"artifacts": ctx.db.list_artifacts(build["id"], user["id"])})
                return

            if path == "/api/ai/config":
                cfg = ctx.db.get_ai_config(user["id"])
                if not cfg:
                    self._send_json(200, {"configured": False})
                else:
                    self._send_json(
                        200,
                        {
                            "configured": True,
                            "provider": cfg["provider"],
                            "endpoint_url": cfg["endpoint_url"],
                            "model_name": cfg["model_name"],
                            "has_api_key": True,
                            "updated_at": cfg["updated_at"],
                        },
                    )
                return

            self._send_json(404, {"error": f"Endpoint not found: {path}"})

        def do_POST(self) -> None:
            path = urllib.parse.urlparse(self.path).path
            body, err = self._read_json()
            if err:
                self._send_json(400, {"error": err})
                return
            assert body is not None

            if path == "/api/auth/register":
                email = str(body.get("email", "")).strip()
                display_name = str(body.get("display_name", "")).strip()
                password = str(body.get("password", ""))
                if not email or "@" not in email or not display_name:
                    self._send_json(400, {"error": "Valid email and display_name are required."})
                    return
                if ctx.db.get_user_by_email(email):
                    self._send_json(409, {"error": "An account with this email already exists."})
                    return
                try:
                    pw_hash = hash_password(password)
                except ValueError as exc:
                    self._send_json(400, {"error": str(exc)})
                    return
                user = ctx.db.create_user(email, display_name, pw_hash)
                token = ctx.db.create_session(user["id"], ctx.settings.token_ttl_seconds)
                self._send_json(201, {"user": user, "access_token": token})
                return

            if path == "/api/auth/login":
                email = str(body.get("email", "")).strip()
                password = str(body.get("password", ""))
                user = ctx.db.get_user_by_email(email)
                if not user or not verify_password(password, user["password_hash"]):
                    self._send_json(401, {"error": "Invalid email or password."})
                    return
                token = ctx.db.create_session(user["id"], ctx.settings.token_ttl_seconds)
                safe_user = {k: user[k] for k in ("id", "email", "display_name", "created_at")}
                self._send_json(200, {"user": safe_user, "access_token": token})
                return

            user = self._require_user()
            if not user:
                return

            if path == "/api/auth/logout":
                ctx.db.delete_session(user["_session_token"])
                self._send_json(200, {"logged_out": True})
                return

            if path == "/api/github/connect":
                pat = str(body.get("token", "")).strip()
                auth_type = str(body.get("auth_type", "pat")).strip()
                if not pat:
                    self._send_json(400, {"error": "GitHub authorization token is required."})
                    return
                try:
                    gh_user = github_client.get_authenticated_user(pat)
                except github_client.GitHubApiError as exc:
                    self._send_json(exc.status_code, {"error": str(exc)})
                    return
                enc = ctx.cipher.encrypt(pat)
                ctx.db.save_github_connection(user["id"], gh_user["login"], auth_type, enc, gh_user.get("scopes", ""))
                self._send_json(
                    200,
                    {
                        "connected": True,
                        "username": gh_user["login"],
                        "scopes": gh_user.get("scopes", ""),
                        "rate_limit": gh_user.get("rate_limit", {}),
                    },
                )
                return

            if path == "/api/github/oauth/exchange":
                code = str(body.get("code", "")).strip()
                redirect_uri = str(body.get("redirect_uri", "")).strip()
                if not ctx.settings.github_client_id or not ctx.settings.github_client_secret:
                    self._send_json(400, {"error": "GitHub OAuth client credentials are not configured on backend."})
                    return
                try:
                    oauth = github_client.exchange_oauth_code(
                        ctx.settings.github_client_id, ctx.settings.github_client_secret, code, redirect_uri
                    )
                    access_token = oauth["access_token"]
                    gh_user = github_client.get_authenticated_user(access_token)
                    enc = ctx.cipher.encrypt(access_token)
                    ctx.db.save_github_connection(user["id"], gh_user["login"], "oauth", enc, oauth.get("scope", ""))
                    self._send_json(200, {"connected": True, "username": gh_user["login"]})
                except github_client.GitHubApiError as exc:
                    self._send_json(exc.status_code, {"error": str(exc)})
                return

            if path == "/api/github/workflow/setup":
                token = self._require_github_token(user["id"])
                if not token:
                    return
                repo_full = str(body.get("repo_full_name", "")).strip()
                branch = str(body.get("branch", "main")).strip()
                if "/" not in repo_full:
                    self._send_json(400, {"error": "repo_full_name must be in 'owner/repo' format."})
                    return
                owner, repo = repo_full.split("/", 1)
                try:
                    res = github_client.put_workflow_file(token, owner, repo, branch)
                    self._send_json(200, {"configured": True, **res})
                except github_client.GitHubApiError as exc:
                    self._send_json(exc.status_code, {"error": str(exc)})
                return

            if path == "/api/projects/upload":
                filename = str(body.get("filename", "")).strip()
                content_b64 = str(body.get("content_base64", ""))
                source_type = str(body.get("source_type", "zip")).strip()
                package_name = str(body.get("package_name", "com.smfta.generated")).strip()
                try:
                    raw = base64.b64decode(content_b64)
                except Exception:
                    self._send_json(400, {"error": "Invalid base64 file content."})
                    return
                ok, reason = validate_upload(filename, raw, ctx.settings.max_upload_bytes)
                if not ok:
                    self._send_json(400, {"error": reason})
                    return
                safe_name = os.path.basename(filename)
                user_dir = os.path.join(ctx.uploads_dir, user["id"])
                os.makedirs(user_dir, exist_ok=True)
                dest = os.path.join(user_dir, f"{int(time.time())}_{safe_name}")
                with open(dest, "wb") as f:
                    f.write(raw)
                proj = ctx.db.create_project(
                    user_id=user["id"],
                    name=os.path.splitext(safe_name)[0],
                    source_type=source_type,
                    package_name=package_name,
                    storage_path=dest,
                    metadata={"size_bytes": len(raw), "filename": safe_name},
                )
                self._send_json(201, {"project": proj})
                return

            if path == "/api/projects/web-to-apk":
                app_name = str(body.get("app_name", "SMFTA WebApp")).strip()
                package_name = str(body.get("package_name", "com.smfta.webapp")).strip()
                version_name = str(body.get("version_name", "1.0.0")).strip()
                version_code = int(body.get("version_code", 1))
                website_url = str(body.get("website_url", "")).strip()
                html_b64 = str(body.get("html_base64", "")).strip()
                html_zip_b64 = str(body.get("html_zip_base64", "")).strip()

                if not website_url and not html_b64 and not html_zip_b64:
                    self._send_json(400, {"error": "Provide website_url, html_base64, or html_zip_base64."})
                    return

                html_bytes = base64.b64decode(html_b64) if html_b64 else None
                html_zip_bytes = base64.b64decode(html_zip_b64) if html_zip_b64 else None

                project_files = web_to_apk.generate_android_webview_project(
                    app_name=app_name,
                    package_name=package_name,
                    version_name=version_name,
                    version_code=version_code,
                    website_url=website_url,
                    html_content=html_bytes,
                    html_zip_bytes=html_zip_bytes,
                )
                zip_bytes = web_to_apk.package_project_as_zip(project_files)
                user_dir = os.path.join(ctx.uploads_dir, user["id"])
                os.makedirs(user_dir, exist_ok=True)
                dest = os.path.join(user_dir, f"{int(time.time())}_generated_gradle.zip")
                with open(dest, "wb") as f:
                    f.write(zip_bytes)

                proj = ctx.db.create_project(
                    user_id=user["id"],
                    name=app_name,
                    source_type="web_to_apk",
                    package_name=package_name,
                    storage_path=dest,
                    metadata={
                        "size_bytes": len(zip_bytes),
                        "generated_files": sorted(project_files.keys()),
                        "website_url": website_url,
                    },
                )
                self._send_json(201, {"project": proj, "generated_files": sorted(project_files.keys())})
                return

            if path == "/api/builds/trigger":
                token = self._require_github_token(user["id"])
                if not token:
                    return
                project_id = str(body.get("project_id", "")).strip()
                project_name = str(body.get("project_name", "Android Project")).strip()
                repo_full = str(body.get("github_repo", "")).strip()
                branch = str(body.get("github_branch", "main")).strip()
                build_type = str(body.get("build_type", "debug_apk")).strip()
                if build_type not in {"debug_apk", "release_apk", "release_aab"}:
                    self._send_json(400, {"error": "build_type must be debug_apk, release_apk, or release_aab."})
                    return
                if "/" not in repo_full:
                    self._send_json(400, {"error": "github_repo must be in 'owner/repo' format."})
                    return
                owner, repo = repo_full.split("/", 1)
                inputs = {
                    "build_type": build_type,
                    "app_name": str(body.get("app_name", "")),
                    "version_name": str(body.get("version_name", "")),
                    "version_code": str(body.get("version_code", "")),
                }
                try:
                    github_client.dispatch_workflow(token, owner, repo, "smfta-android-build.yml", branch, inputs)
                    runs = github_client.list_workflow_runs(token, owner, repo, "smfta-android-build.yml")
                    run_id = runs[0]["id"] if runs else 0
                    job = ctx.db.create_build_job(
                        user_id=user["id"],
                        project_id=project_id,
                        project_name=project_name,
                        build_type=build_type,
                        github_repo=repo_full,
                        github_branch=branch,
                        github_run_id=run_id,
                        status="queued",
                    )
                    self._send_json(202, {"build": job})
                except github_client.GitHubApiError as exc:
                    self._send_json(exc.status_code, {"error": str(exc)})
                return

            m_cancel = re.match(r"^/api/builds/([^/]+)/cancel$", path)
            if m_cancel:
                build = ctx.db.get_build_job(m_cancel.group(1), user["id"])
                if not build:
                    self._send_json(404, {"error": "Build job not found."})
                    return
                token = self._require_github_token(user["id"])
                if not token:
                    return
                if build["github_run_id"]:
                    owner, repo = build["github_repo"].split("/", 1)
                    try:
                        github_client.cancel_workflow_run(token, owner, repo, build["github_run_id"])
                    except github_client.GitHubApiError as exc:
                        self._send_json(exc.status_code, {"error": str(exc)})
                        return
                ctx.db.update_build_job(build["id"], status="cancelled", completed_at=int(time.time()))
                self._send_json(200, {"build_id": build["id"], "status": "cancelled"})
                return

            if path == "/api/ai/config":
                provider = str(body.get("provider", "gemini")).strip().lower()
                endpoint_url = str(body.get("endpoint_url", "")).strip()
                model_name = str(body.get("model_name", "gemini-2.5-flash")).strip()
                api_key = str(body.get("api_key", "")).strip()
                if not api_key or not model_name:
                    self._send_json(400, {"error": "model_name and api_key are required."})
                    return
                enc_key = ctx.cipher.encrypt(api_key)
                ctx.db.save_ai_config(user["id"], provider, endpoint_url, model_name, enc_key)
                self._send_json(200, {"configured": True, "provider": provider, "model_name": model_name})
                return

            if path == "/api/ai/test":
                cfg = ctx.db.get_ai_config(user["id"])
                provider = str(body.get("provider") or (cfg["provider"] if cfg else "gemini"))
                endpoint_url = str(body.get("endpoint_url") or (cfg["endpoint_url"] if cfg else ""))
                model_name = str(body.get("model_name") or (cfg["model_name"] if cfg else "gemini-2.5-flash"))
                api_key = str(body.get("api_key", "")).strip()
                if not api_key and cfg:
                    api_key = ctx.cipher.decrypt(cfg["encrypted_api_key"])
                try:
                    result = ai_proxy.test_connection(provider, endpoint_url, model_name, api_key)
                    self._send_json(200, result)
                except ai_proxy.AIProviderError as exc:
                    self._send_json(exc.status_code, {"error": str(exc)})
                return

            if path == "/api/ai/analyze":
                cfg = ctx.db.get_ai_config(user["id"])
                if not cfg:
                    self._send_json(400, {"error": "AI provider is not configured."})
                    return
                api_key = ctx.cipher.decrypt(cfg["encrypted_api_key"])
                build_logs = str(body.get("build_logs", ""))
                source_files = body.get("source_files", [])
                if not build_logs.strip():
                    self._send_json(400, {"error": "build_logs is required for analysis."})
                    return
                try:
                    result = ai_proxy.analyze_build_error(
                        cfg["provider"],
                        cfg["endpoint_url"],
                        cfg["model_name"],
                        api_key,
                        build_logs,
                        source_files if isinstance(source_files, list) else [],
                    )
                    self._send_json(200, result)
                except ai_proxy.AIProviderError as exc:
                    self._send_json(exc.status_code, {"error": str(exc)})
                return

            if path == "/api/queue":
                item = ctx.db.enqueue_build(
                    user_id=user["id"],
                    project_id=str(body.get("project_id", "")),
                    project_name=str(body.get("project_name", "Android Project")),
                    build_type=str(body.get("build_type", "debug_apk")),
                    github_repo=str(body.get("github_repo", "")),
                    github_branch=str(body.get("github_branch", "main")),
                    config=body.get("config", {}) if isinstance(body.get("config"), dict) else {},
                )
                self._send_json(201, {"queue_item": item})
                return

            if path == "/api/ai/providers":
                name = str(body.get("name", "")).strip()
                ptype = str(body.get("provider_type", "gemini")).strip().lower()
                base_url = str(body.get("base_url", "")).strip()
                model_name = str(body.get("model_name", "")).strip()
                api_key = str(body.get("api_key", "")).strip()
                if not name or not model_name or not api_key:
                    self._send_json(400, {"error": "name, model_name, and api_key are required."})
                    return
                enc = ctx.cipher.encrypt(api_key)
                prov = ctx.db.create_ai_provider(
                    user_id=user["id"],
                    name=name,
                    provider_type=ptype,
                    base_url=base_url,
                    model_name=model_name,
                    auth_type=str(body.get("auth_type", "bearer")),
                    headers=body.get("headers", {}) if isinstance(body.get("headers"), dict) else {},
                    timeout_sec=int(body.get("timeout_sec", 45)),
                    enabled=bool(body.get("enabled", True)),
                    encrypted_api_key=enc,
                )
                self._send_json(201, {"provider": prov})
                return

            m_ptest = re.match(r"^/api/ai/providers/([^/]+)/test$", path)
            if m_ptest:
                prov = ctx.db.get_ai_provider(m_ptest.group(1), user["id"])
                if not prov:
                    self._send_json(404, {"error": "AI provider not found."})
                    return
                api_key = ctx.cipher.decrypt(prov["encrypted_api_key"])
                try:
                    res = ai_proxy.test_connection(prov["provider_type"], prov["base_url"], prov["model_name"], api_key)
                    self._send_json(200, res)
                except ai_proxy.AIProviderError as exc:
                    self._send_json(exc.status_code, {"error": str(exc)})
                return

            if path == "/api/ai/apply-patch":
                token = self._require_github_token(user["id"])
                if not token:
                    return
                repo_full = str(body.get("github_repo", "")).strip()
                base_branch = str(body.get("base_branch", "main")).strip()
                file_path = str(body.get("file_path", "")).strip()
                new_content = str(body.get("new_content", ""))
                if "/" not in repo_full or not file_path or not new_content:
                    self._send_json(400, {"error": "github_repo, file_path, and new_content are required."})
                    return
                owner, repo = repo_full.split("/", 1)
                new_branch = f"smfta-autoheal-{int(time.time())}"
                try:
                    res = github_client.create_autoheal_branch_and_commit(
                        token,
                        owner,
                        repo,
                        base_branch,
                        new_branch,
                        file_path,
                        new_content,
                        f"SMFTA AI Auto-Heal: fix {file_path}",
                    )
                    self._send_json(200, {"applied": True, **res})
                except github_client.GitHubApiError as exc:
                    self._send_json(exc.status_code, {"error": str(exc)})
                return

            m_verify = re.match(r"^/api/builds/([^/]+)/verify$", path)
            if m_verify:
                build = ctx.db.get_build_job(m_verify.group(1), user["id"])
                if not build:
                    self._send_json(404, {"error": "Build job not found."})
                    return
                token = self._require_github_token(user["id"])
                if not token:
                    return
                owner, repo = build["github_repo"].split("/", 1)
                try:
                    details = github_client.get_workflow_run_details(token, owner, repo, build["github_run_id"])
                    gh_arts = github_client.list_run_artifacts(token, owner, repo, build["github_run_id"])
                    if not gh_arts:
                        ctx.db.update_build_job(
                            build["id"],
                            verification_status="VERIFICATION_FAILED",
                            error_summary="No GitHub Actions artifacts found for this run.",
                        )
                        self._send_json(422, {"verification_status": "VERIFICATION_FAILED", "reason": "No artifacts found."})
                        return
                    target_art = gh_arts[0]
                    zip_bytes = github_client.download_artifact_bytes(token, target_art["archive_download_url"])
                    extracted_bytes = b""
                    extracted_name = target_art["name"]
                    with zipfile.ZipFile(io.BytesIO(zip_bytes), "r") as zf:
                        for name in zf.namelist():
                            if name.lower().endswith((".apk", ".aab")):
                                extracted_bytes = zf.read(name)
                                extracted_name = os.path.basename(name)
                                break
                    ver = artifact_verifier.verify_artifact_bytes(
                        artifact_bytes=extracted_bytes,
                        build_type=build["build_type"],
                        workflow_conclusion=details["workflow_conclusion"],
                        job_conclusion=details["job_conclusion"],
                        expected_package=build.get("package_name", ""),
                    )
                    art_dir = os.path.join(ctx.uploads_dir, user["id"], "artifacts")
                    os.makedirs(art_dir, exist_ok=True)
                    saved_path = os.path.join(art_dir, f"{build['id']}_{extracted_name}")
                    if ver["verified"]:
                        with open(saved_path, "wb") as f:
                            f.write(extracted_bytes)
                    art_record = ctx.db.add_artifact(
                        build_id=build["id"],
                        user_id=user["id"],
                        name=extracted_name,
                        artifact_type="aab" if build["build_type"] == "release_aab" else "apk",
                        github_artifact_id=target_art["id"],
                        download_url="",
                        size_bytes=ver["size_bytes"],
                        local_path=saved_path if ver["verified"] else "",
                        sha256=ver["sha256"],
                        signing_status=ver["signing_status"],
                        verified=ver["verified"],
                    )
                    ctx.db.update_build_job(
                        build["id"],
                        verification_status=ver["verification_status"],
                        verification_details=ver,
                    )
                    self._send_json(200 if ver["verified"] else 422, {"verification": ver, "artifact": art_record})
                except Exception as exc:
                    self._send_json(500, {"error": redact_secrets(str(exc))})
                return

            self._send_json(404, {"error": f"Endpoint not found: {path}"})

        def do_DELETE(self) -> None:
            path = urllib.parse.urlparse(self.path).path
            user = self._require_user()
            if not user:
                return
            if path == "/api/github/disconnect":
                ctx.db.delete_github_connection(user["id"])
                self._send_json(200, {"disconnected": True})
                return
            m_qdel = re.match(r"^/api/queue/([^/]+)$", path)
            if m_qdel:
                removed = ctx.db.remove_from_queue(m_qdel.group(1), user["id"])
                self._send_json(200 if removed else 404, {"removed": removed})
                return
            m_pdel = re.match(r"^/api/ai/providers/([^/]+)$", path)
            if m_pdel:
                removed = ctx.db.delete_ai_provider(m_pdel.group(1), user["id"])
                self._send_json(200 if removed else 404, {"removed": removed})
                return
            self._send_json(404, {"error": f"Endpoint not found: {path}"})

    return SmftaRequestHandler


def create_server(settings: Optional[Settings] = None) -> ThreadingHTTPServer:
    cfg = settings or get_settings()
    ctx = AppContext(cfg)
    return ThreadingHTTPServer((cfg.host, cfg.port), make_handler(ctx))
