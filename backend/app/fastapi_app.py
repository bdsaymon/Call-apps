"""FastAPI ASGI application for SMFTA Apps Build (Render-ready)."""

import base64
import io
import logging
import os
import time
import zipfile
import re
import secrets
from typing import Any, Dict, List, Optional

from fastapi import Depends, FastAPI, Header, HTTPException, Response
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field

from . import ai_proxy, artifact_verifier, github_client, web_to_apk
from .config import get_settings
from .security import hash_password, redact_secrets, validate_upload, verify_password
from .server import AppContext

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s %(message)s")
logger = logging.getLogger("smfta.api")


class AuthPayload(BaseModel):
    email: str
    password: str
    display_name: Optional[str] = None


class GithubConnectPayload(BaseModel):
    token: str
    auth_type: str = "pat"


class WorkflowSetupPayload(BaseModel):
    repo_full_name: str
    branch: str = "main"


class TriggerBuildPayload(BaseModel):
    project_id: str = ""
    project_name: str = "Android Project"
    package_name: str = ""
    version_name: str = "1.0.0"
    version_code: int = 1
    github_repo: str
    github_branch: str = "main"
    build_type: str = "debug_apk"
    app_name: str = ""


class AiConfigPayload(BaseModel):
    provider: str = "gemini"
    endpoint_url: str = ""
    model_name: str = ""
    api_key: str = ""


class AiProviderCreatePayload(BaseModel):
    name: str
    provider_type: str = "gemini"
    base_url: str = ""
    model_name: str
    api_key: str
    auth_type: str = "bearer"
    timeout_sec: int = 45
    enabled: bool = True


class AiAnalyzePayload(BaseModel):
    build_logs: str
    source_files: List[Dict[str, str]] = []


class ApplyPatchPayload(BaseModel):
    github_repo: str
    base_branch: str = "main"
    file_path: str
    original_snippet: str
    fixed_snippet: str
    build_id: str = ""
    error_summary: str = ""
    root_cause: str = ""


class SecurityScanPayload(BaseModel):
    package_name: str
    sha256: str = ""
    signing_status: str = "UNVERIFIED"
    permissions: List[str] = []
    findings: List[str] = []
    overall_status: str = "NOT_TESTED"


class QueuePayload(BaseModel):
    project_id: str = ""
    project_name: str = "Android Project"
    build_type: str = "debug_apk"
    github_repo: str = ""
    github_branch: str = "main"


class WebToApkPayload(BaseModel):
    app_name: str = "SMFTA WebApp"
    package_name: str = "com.smfta.webapp"
    version_name: str = "1.0.0"
    version_code: int = 1
    website_url: str = ""
    html_base64: str = ""
    html_zip_base64: str = ""


def create_fastapi_app() -> FastAPI:
    settings = get_settings()
    ctx = AppContext(settings)

    app = FastAPI(title="SMFTA Apps Build API", version="1.0.0")
    app.add_middleware(
        CORSMiddleware,
        allow_origins=["*"],
        allow_methods=["*"],
        allow_headers=["*"],
    )

    def current_user(authorization: str = Header(default="")) -> Dict[str, Any]:
        if not authorization.startswith("Bearer "):
            raise HTTPException(status_code=401, detail="Missing or invalid Authorization header.")
        token = authorization[len("Bearer ") :].strip()
        user = ctx.db.get_session_user(token)
        if not user:
            raise HTTPException(status_code=401, detail="Invalid or expired session token.")
        user["_session_token"] = token
        return user

    @app.get("/health")
    def health() -> Dict[str, Any]:
        return {"status": "ok", "service": "smfta-apps-build-api", "version": "1.0.0"}

    @app.get("/api/quota")
    def quota() -> Dict[str, Any]:
        return {
            "tier": "zero_cost_free_tier",
            "github_actions_free_minutes": ctx.settings.github_free_minutes_limit,
            "max_upload_mb": ctx.settings.max_upload_bytes // (1024 * 1024),
            "paid_services_enabled": False,
        }

    @app.post("/api/auth/register", status_code=201)
    def register(body: AuthPayload) -> Dict[str, Any]:
        if not body.email or "@" not in body.email or not (body.display_name or "").strip():
            raise HTTPException(status_code=400, detail="Valid email and display_name are required.")
        if ctx.db.get_user_by_email(body.email):
            raise HTTPException(status_code=409, detail="Account already exists.")
        try:
            pw_hash = hash_password(body.password)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc
        user = ctx.db.create_user(body.email, body.display_name or "Developer", pw_hash, role="customer")
        token = ctx.db.create_session(user["id"], ctx.settings.token_ttl_seconds)
        return {"user": user, "access_token": token}

    @app.post("/api/auth/login")
    def login(body: AuthPayload) -> Dict[str, Any]:
        user = ctx.db.get_user_by_email(body.email)
        if not user or not verify_password(body.password, user["password_hash"]):
            raise HTTPException(status_code=401, detail="Invalid email or password.")
        token = ctx.db.create_session(user["id"], ctx.settings.token_ttl_seconds)
        safe_user = {k: user[k] for k in ("id", "email", "display_name", "role", "created_at")}
        return {"user": safe_user, "access_token": token}

    @app.post("/api/auth/logout")
    def logout(user: Dict[str, Any] = Depends(current_user)) -> Dict[str, bool]:
        ctx.db.delete_session(user["_session_token"])
        return {"logged_out": True}

    @app.get("/api/auth/me")
    def me(user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        return {"user": {k: v for k, v in user.items() if not k.startswith("_")}}

    @app.get("/api/admin/customers")
    def list_customers(user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        if user.get("role") != "admin":
            raise HTTPException(status_code=403, detail="Admin role required.")
        return {"customers": ctx.db.list_users()}

    @app.get("/api/diagnostics")
    def diagnostics(user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        gh = ctx.db.get_github_connection(user["id"])
        providers = ctx.db.list_ai_providers(user["id"])
        return {
            "checks": [
                {"name": "Backend API (FastAPI)", "status": "PASS", "detail": "Operational"},
                {"name": "Database", "status": "PASS" if os.path.exists(ctx.settings.db_path) else "WARNING", "detail": f"SQLite: {os.path.basename(ctx.settings.db_path)}; local filesystem durability is not guaranteed on Render Free"},
                {"name": "GitHub Connection", "status": "PASS" if gh else "NOT_CONFIGURED", "detail": f"@{gh['github_username']}" if gh else "Not connected"},
                {"name": "AI Provider", "status": "PASS" if providers else "NOT_CONFIGURED", "detail": f"{len(providers)} provider(s)"},
                {"name": "Artifact Storage", "status": "WARNING" if os.path.isdir(ctx.uploads_dir) else "FAIL", "detail": "Local upload storage is ephemeral on Render Free; configure durable object storage before production." if os.path.isdir(ctx.uploads_dir) else "Upload directory unavailable"},
            ]
        }

    @app.get("/api/security/scans")
    def list_scans(user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        return {"scans": ctx.db.list_security_scans(user["id"])}

    @app.post("/api/security/scans", status_code=201)
    def add_scan(body: SecurityScanPayload, user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        scan = ctx.db.add_security_scan(
            user["id"], body.package_name, body.sha256, body.signing_status, body.permissions, body.findings, body.overall_status
        )
        return {"scan": scan}

    @app.get("/api/ai/repair-history")
    def repair_history(user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        return {"history": ctx.db.list_repair_history(user["id"])}

    @app.get("/api/github/status")
    def github_status(user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        conn = ctx.db.get_github_connection(user["id"])
        if not conn:
            return {"connected": False}
        return {"connected": True, "username": conn["github_username"], "auth_type": conn["auth_type"], "scopes": conn["scopes"]}

    @app.post("/api/github/connect")
    def github_connect(body: GithubConnectPayload, user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        try:
            gh_user = github_client.get_authenticated_user(body.token.strip())
        except github_client.GitHubApiError as exc:
            raise HTTPException(status_code=exc.status_code, detail=str(exc)) from exc
        enc = ctx.cipher.encrypt(body.token.strip())
        ctx.db.save_github_connection(user["id"], gh_user["login"], body.auth_type, enc, gh_user.get("scopes", ""))
        return {"connected": True, "username": gh_user["login"], "scopes": gh_user.get("scopes", "")}

    @app.delete("/api/github/disconnect")
    def github_disconnect(user: Dict[str, Any] = Depends(current_user)) -> Dict[str, bool]:
        ctx.db.delete_github_connection(user["id"])
        return {"disconnected": True}

    @app.get("/api/github/repos")
    def github_repos(page: int = 1, user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        conn = ctx.db.get_github_connection(user["id"])
        if not conn:
            raise HTTPException(status_code=400, detail="GitHub account is not connected.")
        token = ctx.cipher.decrypt(conn["encrypted_token"])
        try:
            return {"repositories": github_client.list_repositories(token, page=page)}
        except github_client.GitHubApiError as exc:
            raise HTTPException(status_code=exc.status_code, detail=str(exc)) from exc

    @app.get("/api/github/repos/{owner}/{repo}/branches")
    def github_branches(owner: str, repo: str, user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        conn = ctx.db.get_github_connection(user["id"])
        if not conn:
            raise HTTPException(status_code=400, detail="GitHub account is not connected.")
        token = ctx.cipher.decrypt(conn["encrypted_token"])
        try:
            return {"branches": github_client.list_branches(token, owner, repo)}
        except github_client.GitHubApiError as exc:
            raise HTTPException(status_code=exc.status_code, detail=str(exc)) from exc

    @app.post("/api/github/workflow/setup")
    def workflow_setup(body: WorkflowSetupPayload, user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        conn = ctx.db.get_github_connection(user["id"])
        if not conn:
            raise HTTPException(status_code=400, detail="GitHub account is not connected.")
        if "/" not in body.repo_full_name:
            raise HTTPException(status_code=400, detail="repo_full_name must be 'owner/repo'.")
        owner, repo = body.repo_full_name.split("/", 1)
        token = ctx.cipher.decrypt(conn["encrypted_token"])
        try:
            res = github_client.put_workflow_file(token, owner, repo, body.branch)
            return {"configured": True, **res}
        except github_client.GitHubApiError as exc:
            raise HTTPException(status_code=exc.status_code, detail=str(exc)) from exc

    def github_token_for(user_id: str) -> str:
        conn = ctx.db.get_github_connection(user_id)
        if not conn:
            raise HTTPException(status_code=400, detail="GitHub account is not connected.")
        try:
            return ctx.cipher.decrypt(conn["encrypted_token"])
        except Exception as exc:
            raise HTTPException(status_code=500, detail="Stored GitHub credential could not be decrypted. Reconnect GitHub.") from exc

    def split_repo(repo_full_name: str):
        parts = (repo_full_name or "").strip().split("/")
        if len(parts) != 2 or not all(parts):
            raise HTTPException(status_code=400, detail="github_repo must use owner/repo format.")
        return parts[0], parts[1]

    def refresh_build(build: Dict[str, Any], user: Dict[str, Any]) -> Dict[str, Any]:
        if not build:
            raise HTTPException(status_code=404, detail="Build job not found.")
        if build.get("status") in {"SUCCESS", "FAILURE", "CANCELLED", "SKIPPED", "success", "failure", "cancelled"}:
            return build
        token = github_token_for(user["id"])
        owner, repo = split_repo(build["github_repo"])
        run_id = int(build.get("github_run_id") or 0)
        try:
            if not run_id:
                runs = github_client.list_workflow_runs(token, owner, repo, "smfta-android-build.yml")
                # Never associate a build by time or branch alone: concurrent dispatches
                # may otherwise expose another build's APK to this user.
                candidates = [r for r in runs if r.get("event") == "workflow_dispatch"
                              and r.get("head_branch") == build.get("github_branch")
                              and r.get("display_title") == build["id"]]
                if len(candidates) == 1:
                    run_id = int(candidates[0]["id"])
                    ctx.db.update_build_job(build["id"], github_run_id=run_id)
                    build["github_run_id"] = run_id
            if run_id:
                details = github_client.get_workflow_run_details(token, owner, repo, run_id)
                status = details.get("workflow_status", "UNKNOWN")
                completed = int(time.time()) if status in {"SUCCESS", "FAILURE", "CANCELLED", "SKIPPED"} else 0
                logs = github_client.get_run_jobs_summary(token, owner, repo, run_id)
                if status == "FAILURE":
                    try:
                        failure_logs = github_client.get_failed_job_logs(token, owner, repo, run_id)
                        if failure_logs:
                            logs += "\n\n" + failure_logs
                    except github_client.GitHubApiError:
                        logs += "\nFailed job logs are unavailable from GitHub."
                ctx.db.update_build_job(
                    build["id"], status=status, github_run_id=run_id,
                    commit_sha=details.get("commit_sha", ""), steps=details.get("steps", []),
                    logs=logs, completed_at=completed
                )
                build.update({"status": status, "github_run_id": run_id, "commit_sha": details.get("commit_sha", ""),
                              "steps": details.get("steps", []), "logs": logs, "completed_at": completed})
        except github_client.GitHubApiError as exc:
            logger.warning("GitHub build refresh failed: %s", redact_secrets(str(exc)))
        return build

    @app.get("/api/projects")
    def list_projects(user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        return {"projects": ctx.db.list_projects(user["id"])}

    @app.post("/api/projects/web-to-apk", status_code=201)
    def create_web_to_apk(body: WebToApkPayload, user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        website_url = body.website_url.strip()
        if not website_url and not body.html_base64 and not body.html_zip_base64:
            raise HTTPException(status_code=400, detail="Provide an HTTPS website_url, html_base64, or html_zip_base64.")
        if website_url and not website_url.lower().startswith("https://"):
            raise HTTPException(status_code=400, detail="Website URL must use HTTPS.")
        try:
            html_bytes = base64.b64decode(body.html_base64, validate=True) if body.html_base64 else None
            zip_bytes = base64.b64decode(body.html_zip_base64, validate=True) if body.html_zip_base64 else None
            if zip_bytes:
                ok, reason = validate_upload("site.zip", zip_bytes, ctx.settings.max_upload_bytes)
                if not ok:
                    raise HTTPException(status_code=400, detail=reason)
            project_files = web_to_apk.generate_android_webview_project(
                app_name=body.app_name, package_name=body.package_name, version_name=body.version_name,
                version_code=body.version_code, website_url=website_url, html_content=html_bytes, html_zip_bytes=zip_bytes
            )
            archive = web_to_apk.package_project_as_zip(project_files)
        except HTTPException:
            raise
        except Exception as exc:
            raise HTTPException(status_code=400, detail=f"Could not generate WebView project: {redact_secrets(str(exc))}") from exc
        user_dir = os.path.join(ctx.uploads_dir, user["id"])
        os.makedirs(user_dir, exist_ok=True)
        dest = os.path.join(user_dir, f"{int(time.time())}_web_to_apk_project.zip")
        with open(dest, "wb") as output:
            output.write(archive)
        project = ctx.db.create_project(
            user_id=user["id"], name=body.app_name, source_type="web_to_apk", package_name=body.package_name,
            storage_path=dest, metadata={"size_bytes": len(archive), "generated_files": sorted(project_files), "website_url": website_url}
        )
        return {"project": project, "generated_files": sorted(project_files)}

    @app.get("/api/projects/{project_id}/download")
    def download_project(project_id: str, user: Dict[str, Any] = Depends(current_user)) -> Response:
        project = ctx.db.get_project(project_id, user["id"])
        if not project:
            raise HTTPException(status_code=404, detail="Project not found.")
        local_path = os.path.realpath(project.get("storage_path") or "")
        uploads_root = os.path.realpath(os.path.join(ctx.uploads_dir, user["id"]))
        if not local_path or os.path.commonpath([local_path, uploads_root]) != uploads_root or not os.path.isfile(local_path):
            raise HTTPException(status_code=404, detail="Generated project archive is unavailable.")
        with open(local_path, "rb") as source:
            payload = source.read()
        return Response(
            content=payload,
            media_type="application/zip",
            headers={"Content-Disposition": f'attachment; filename="{os.path.basename(local_path)}"', "Cache-Control": "no-store"},
        )

    @app.post("/api/builds/trigger", status_code=202)
    def trigger_build(body: TriggerBuildPayload, user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        if body.build_type not in {"debug_apk", "release_apk", "release_aab"}:
            raise HTTPException(status_code=400, detail="build_type must be debug_apk, release_apk, or release_aab.")
        owner, repo = split_repo(body.github_repo)
        token = github_token_for(user["id"])
        job = ctx.db.create_build_job(
            user_id=user["id"], project_id=body.project_id, project_name=body.project_name,
            build_type=body.build_type, github_repo=body.github_repo, github_branch=body.github_branch,
            github_run_id=0, status="QUEUED", package_name=body.package_name,
            version_name=body.version_name, version_code=body.version_code
        )
        inputs = {"dispatch_id": job["id"], "build_type": body.build_type, "app_name": body.app_name or "", "package_name": body.package_name or "", "version_name": body.version_name or "", "version_code": str(body.version_code or "")}
        try:
            github_client.dispatch_workflow(token, owner, repo, "smfta-android-build.yml", body.github_branch, inputs)
        except github_client.GitHubApiError as exc:
            ctx.db.update_build_job(job["id"], status="FAILURE", completed_at=int(time.time()))
            raise HTTPException(status_code=exc.status_code, detail=str(exc)) from exc
        return {"build": {**job, "logs": "", "error_summary": "", "steps": []}}

    @app.get("/api/builds")
    def list_builds(user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        builds = ctx.db.list_build_jobs(user["id"])
        return {"builds": [{**b, "steps": [], "logs": "", "error_summary": b.get("error_summary") or ""} for b in builds]}

    @app.get("/api/builds/{build_id}")
    def get_build(build_id: str, user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        build = ctx.db.get_build_job(build_id, user["id"])
        if not build:
            raise HTTPException(status_code=404, detail="Build job not found.")
        build = refresh_build(build, user)
        build.setdefault("logs", "")
        build.setdefault("error_summary", "")
        return {"build": build}

    @app.post("/api/builds/{build_id}/cancel")
    def cancel_build(build_id: str, user: Dict[str, Any] = Depends(current_user)) -> Dict[str, str]:
        build = ctx.db.get_build_job(build_id, user["id"])
        if not build:
            raise HTTPException(status_code=404, detail="Build job not found.")
        run_id = int(build.get("github_run_id") or 0)
        if not run_id:
            raise HTTPException(status_code=409, detail="GitHub has not assigned a workflow run ID yet; retry shortly.")
        token = github_token_for(user["id"])
        owner, repo = split_repo(build["github_repo"])
        try:
            github_client.cancel_workflow_run(token, owner, repo, run_id)
        except github_client.GitHubApiError as exc:
            raise HTTPException(status_code=exc.status_code, detail=str(exc)) from exc
        ctx.db.update_build_job(build_id, status="CANCELLED", completed_at=int(time.time()))
        return {"build_id": build_id, "status": "CANCELLED"}

    @app.get("/api/builds/{build_id}/logs")
    def get_build_logs(build_id: str, user: Dict[str, Any] = Depends(current_user)) -> Dict[str, str]:
        build = ctx.db.get_build_job(build_id, user["id"])
        if not build:
            raise HTTPException(status_code=404, detail="Build job not found.")
        build = refresh_build(build, user)
        logs = build.get("logs", "") or ""
        return {"build_id": build_id, "logs": logs}

    @app.get("/api/builds/{build_id}/artifacts")
    def get_build_artifacts(build_id: str, user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        build = ctx.db.get_build_job(build_id, user["id"])
        if not build:
            raise HTTPException(status_code=404, detail="Build job not found.")
        build = refresh_build(build, user)
        existing = ctx.db.list_artifacts(build_id, user["id"])
        if not existing and int(build.get("github_run_id") or 0):
            token = github_token_for(user["id"])
            owner, repo = split_repo(build["github_repo"])
            try:
                remote = github_client.list_run_artifacts(token, owner, repo, int(build["github_run_id"]))
                for item in remote:
                    ctx.db.add_artifact(
                        build_id=build_id, user_id=user["id"], name=item.get("name", "build-artifact"),
                        artifact_type="aab" if build["build_type"] == "release_aab" else "apk",
                        github_artifact_id=int(item.get("id") or 0), download_url="", size_bytes=int(item.get("size_in_bytes") or 0)
                    )
                existing = ctx.db.list_artifacts(build_id, user["id"])
            except github_client.GitHubApiError as exc:
                raise HTTPException(status_code=exc.status_code, detail=str(exc)) from exc
        return {"artifacts": existing}

    @app.post("/api/builds/{build_id}/verify")
    def verify_build(build_id: str, user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        build = ctx.db.get_build_job(build_id, user["id"])
        if not build:
            raise HTTPException(status_code=404, detail="Build job not found.")
        build = refresh_build(build, user)
        run_id = int(build.get("github_run_id") or 0)
        if not run_id:
            raise HTTPException(status_code=409, detail="GitHub workflow run is not available yet.")
        token = github_token_for(user["id"])
        owner, repo = split_repo(build["github_repo"])
        try:
            details = github_client.get_workflow_run_details(token, owner, repo, run_id)
            remote = github_client.list_run_artifacts(token, owner, repo, run_id)
            if not remote:
                raise HTTPException(status_code=422, detail="No GitHub Actions artifacts were produced.")
            target = remote[0]
            archive = github_client.download_artifact_bytes(token, target["archive_download_url"])
            with zipfile.ZipFile(io.BytesIO(archive), "r") as zf:
                candidate = next((n for n in zf.namelist() if n.lower().endswith(".aab" if build["build_type"] == "release_aab" else ".apk")), None)
                if not candidate:
                    raise HTTPException(status_code=422, detail="The workflow artifact ZIP does not contain the expected APK/AAB file.")
                raw = zf.read(candidate)
            verification = artifact_verifier.verify_artifact_bytes(
                raw, build["build_type"], details.get("workflow_conclusion", ""), details.get("job_conclusion", ""), build.get("package_name", "")
            )
            art_dir = os.path.join(ctx.uploads_dir, user["id"], "artifacts")
            os.makedirs(art_dir, exist_ok=True)
            name = os.path.basename(candidate)
            local_path = os.path.join(art_dir, f"{build_id}_{name}") if verification["verified"] else ""
            if local_path:
                with open(local_path, "wb") as output:
                    output.write(raw)
            existing = ctx.db.list_artifacts(build_id, user["id"])
            artifact = next((a for a in existing if int(a.get("github_artifact_id") or 0) == int(target.get("id") or 0)), None)
            if artifact is None:
                artifact = ctx.db.add_artifact(
                    build_id, user["id"], name, "aab" if name.lower().endswith(".aab") else "apk",
                    int(target.get("id") or 0), "", len(raw), local_path, verification.get("sha256", ""),
                    verification.get("signing_status", "UNVERIFIED"), bool(verification.get("verified"))
                )
            else:
                ctx.db.update_artifact_verification(artifact["id"], local_path, verification.get("sha256", ""), verification.get("signing_status", "UNVERIFIED"), bool(verification.get("verified")), len(raw), name)
                artifact.update({"name": name, "download_url": f"/api/artifacts/{artifact['id']}/download" if verification["verified"] else "", "sha256": verification.get("sha256", ""), "signing_status": verification.get("signing_status", "UNVERIFIED"), "verified": bool(verification.get("verified")), "size_bytes": len(raw)})
            ctx.db.update_build_job(build_id, verification_status=verification["verification_status"], verification_details=verification)
            return {"verification": verification, "artifact": artifact}
        except HTTPException:
            raise
        except github_client.GitHubApiError as exc:
            raise HTTPException(status_code=exc.status_code, detail=str(exc)) from exc
        except Exception as exc:
            logger.exception("Artifact verification failed")
            raise HTTPException(status_code=500, detail=redact_secrets(str(exc))) from exc

    @app.get("/api/queue")
    def list_queue(user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        return {"queue": ctx.db.list_queue(user["id"])}

    @app.post("/api/queue", status_code=201)
    def enqueue(body: QueuePayload, user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        if body.build_type not in {"debug_apk", "release_apk", "release_aab"}:
            raise HTTPException(status_code=400, detail="Unsupported build type.")
        item = ctx.db.enqueue_build(user["id"], body.project_id, body.project_name, body.build_type, body.github_repo, body.github_branch, {})
        return {"queue_item": item}

    @app.delete("/api/queue/{queue_id}")
    def delete_queue_item(queue_id: str, user: Dict[str, Any] = Depends(current_user)) -> Dict[str, bool]:
        removed = ctx.db.remove_from_queue(queue_id, user["id"])
        if not removed:
            raise HTTPException(status_code=404, detail="Queue item not found.")
        return {"removed": True}

    @app.post("/api/ai/config")
    def save_ai_config(body: AiConfigPayload, user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        if not body.api_key.strip():
            raise HTTPException(status_code=400, detail="api_key is required.")
        try:
            provider, endpoint, model = ai_proxy.resolve_configuration(body.provider, body.endpoint_url, body.model_name)
        except ai_proxy.AIProviderError as exc:
            raise HTTPException(status_code=exc.status_code, detail=str(exc)) from exc
        ctx.db.save_ai_config(user["id"], provider, endpoint, model, ctx.cipher.encrypt(body.api_key.strip()))
        return {"configured": True, "provider": provider, "model_name": model}

    @app.post("/api/ai/test")
    def test_ai(body: AiConfigPayload, user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        key = body.api_key.strip()
        if key:
            # A new key must never inherit an endpoint from a different saved provider.
            provider, endpoint, model = body.provider, body.endpoint_url, body.model_name
        else:
            cfg = ctx.db.get_ai_config(user["id"])
            if not cfg:
                raise HTTPException(status_code=400, detail="API key is required.")
            provider, endpoint, model = cfg["provider"], cfg["endpoint_url"], cfg["model_name"]
            key = ctx.cipher.decrypt(cfg["encrypted_api_key"])
        try:
            provider, endpoint, model = ai_proxy.resolve_configuration(provider, endpoint, model)
            result = ai_proxy.test_connection(provider, endpoint, model, key)
            return {"connected": True, "provider": result.get("provider", provider), "model_name": result.get("model", model), "sample_reply": result.get("sample_reply", "")}
        except ai_proxy.AIProviderError as exc:
            raise HTTPException(status_code=exc.status_code, detail=str(exc)) from exc

    @app.post("/api/ai/analyze")
    def analyze_ai(body: AiAnalyzePayload, user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        cfg = ctx.db.get_ai_config(user["id"])
        if not cfg:
            raise HTTPException(status_code=400, detail="AI provider is not configured.")
        if not body.build_logs.strip():
            raise HTTPException(status_code=400, detail="build_logs is required.")
        try:
            return ai_proxy.analyze_build_error(cfg["provider"], cfg["endpoint_url"], cfg["model_name"], ctx.cipher.decrypt(cfg["encrypted_api_key"]), body.build_logs, body.source_files)
        except ai_proxy.AIProviderError as exc:
            raise HTTPException(status_code=exc.status_code, detail=str(exc)) from exc

    @app.get("/api/ai/providers")
    def list_ai_providers(user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        return {"providers": ctx.db.list_ai_providers(user["id"])}

    @app.post("/api/ai/providers", status_code=201)
    def create_ai_provider(body: AiProviderCreatePayload, user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        if not body.name.strip() or not body.model_name.strip() or not body.api_key.strip():
            raise HTTPException(status_code=400, detail="name, model_name, and api_key are required.")
        provider = ctx.db.create_ai_provider(
            user["id"], body.name.strip(), body.provider_type.lower(), body.base_url.strip(), body.model_name.strip(),
            body.auth_type, {}, max(5, min(body.timeout_sec, 120)), body.enabled, ctx.cipher.encrypt(body.api_key.strip())
        )
        return {"provider": provider}

    @app.delete("/api/ai/providers/{provider_id}")
    def delete_ai_provider(provider_id: str, user: Dict[str, Any] = Depends(current_user)) -> Dict[str, bool]:
        removed = ctx.db.delete_ai_provider(provider_id, user["id"])
        if not removed:
            raise HTTPException(status_code=404, detail="AI provider not found.")
        return {"removed": True}

    @app.post("/api/ai/providers/{provider_id}/test")
    def test_ai_provider(provider_id: str, user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        provider = ctx.db.get_ai_provider(provider_id, user["id"])
        if not provider:
            raise HTTPException(status_code=404, detail="AI provider not found.")
        try:
            result = ai_proxy.test_connection(provider["provider_type"], provider["base_url"], provider["model_name"], ctx.cipher.decrypt(provider["encrypted_api_key"]))
            return {"connected": True, "provider": result.get("provider", provider["provider_type"]), "model_name": result.get("model", provider["model_name"]), "sample_reply": result.get("sample_reply", "")}
        except ai_proxy.AIProviderError as exc:
            raise HTTPException(status_code=exc.status_code, detail=str(exc)) from exc

    @app.post("/api/ai/apply-patch")
    def apply_ai_patch(body: ApplyPatchPayload, user: Dict[str, Any] = Depends(current_user)) -> Dict[str, Any]:
        owner, repo = split_repo(body.github_repo)
        if not body.file_path.strip() or not body.original_snippet or not body.fixed_snippet:
            raise HTTPException(status_code=400, detail="file_path, original_snippet, and fixed_snippet are required.")
        if body.original_snippet == body.fixed_snippet:
            raise HTTPException(status_code=400, detail="The proposed patch does not change the source snippet.")
        token = github_token_for(user["id"])
        branch = f"smfta-autoheal-{int(time.time())}-{secrets.token_hex(3)}"
        try:
            full_content = github_client.get_file_content(token, owner, repo, body.base_branch, body.file_path)
            occurrences = full_content.count(body.original_snippet)
            if occurrences != 1:
                raise HTTPException(status_code=409, detail=f"Safe patch aborted: original snippet matched {occurrences} times; exactly one match is required.")
            patched_content = full_content.replace(body.original_snippet, body.fixed_snippet, 1)
            result = github_client.create_autoheal_branch_and_commit(token, owner, repo, body.base_branch, branch, body.file_path, patched_content, f"SMFTA AI Auto-Repair: update {body.file_path}")
            return {"applied": True, "branch": result.get("branch", branch), "file_path": body.file_path, "commit_sha": result.get("commit_sha", "")}
        except HTTPException:
            raise
        except github_client.GitHubApiError as exc:
            raise HTTPException(status_code=exc.status_code, detail=str(exc)) from exc

    @app.get("/api/artifacts/{artifact_id}/download")
    def download_artifact(artifact_id: str, user: Dict[str, Any] = Depends(current_user)) -> Response:
        art = ctx.db.get_artifact(artifact_id, user["id"])
        if not art:
            raise HTTPException(status_code=404, detail="Artifact not found.")
        if not art["verified"]:
            raise HTTPException(status_code=403, detail="Artifact has not passed verification.")
        local_path = art.get("local_path", "")
        if not local_path or not os.path.exists(local_path):
            raise HTTPException(status_code=404, detail="Verified artifact file missing.")
        with open(local_path, "rb") as f:
            raw = f.read()
        return Response(
            content=raw,
            media_type="application/octet-stream",
            headers={
                "Content-Disposition": f'attachment; filename="{os.path.basename(local_path)}"',
                "X-Artifact-SHA256": art.get("sha256", ""),
            },
        )

    return app
