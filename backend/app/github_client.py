"""GitHub REST API v3 client for SMFTA Apps Build."""

import base64
import json
from pathlib import Path
import urllib.error
import urllib.parse
import urllib.request
from typing import Any, Dict, List, Optional, Tuple

from .security import redact_secrets


GITHUB_API_BASE = "https://api.github.com"


class GitHubApiError(Exception):
    def __init__(self, status_code: int, message: str, rate_limit: Optional[Dict[str, Any]] = None):
        super().__init__(redact_secrets(message))
        self.status_code = status_code
        self.rate_limit = rate_limit or {}


def _request(
    method: str,
    url: str,
    token: str = "",
    body: Optional[Dict[str, Any]] = None,
    extra_headers: Optional[Dict[str, str]] = None,
) -> Tuple[int, Any, Dict[str, Any]]:
    headers = {
        "Accept": "application/vnd.github+json",
        "User-Agent": "SMFTA-Apps-Build/1.0",
        "X-GitHub-Api-Version": "2022-11-28",
    }
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if extra_headers:
        headers.update(extra_headers)
    data = None
    if body is not None:
        data = json.dumps(body).encode("utf-8")
        headers["Content-Type"] = "application/json"

    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=25) as resp:
            raw = resp.read()
            rate_info = {
                "limit": resp.headers.get("X-RateLimit-Limit"),
                "remaining": resp.headers.get("X-RateLimit-Remaining"),
                "reset": resp.headers.get("X-RateLimit-Reset"),
                "scopes": resp.headers.get("X-OAuth-Scopes", ""),
            }
            if not raw:
                return resp.status, {}, rate_info
            ctype = resp.headers.get("Content-Type", "")
            if "application/json" in ctype or raw.lstrip().startswith((b"{", b"[")):
                return resp.status, json.loads(raw.decode("utf-8")), rate_info
            return resp.status, raw.decode("utf-8", errors="replace"), rate_info
    except urllib.error.HTTPError as exc:
        err_body = exc.read().decode("utf-8", errors="replace")
        rate_info = {
            "limit": exc.headers.get("X-RateLimit-Limit") if exc.headers else None,
            "remaining": exc.headers.get("X-RateLimit-Remaining") if exc.headers else None,
            "reset": exc.headers.get("X-RateLimit-Reset") if exc.headers else None,
        }
        try:
            parsed = json.loads(err_body)
            msg = parsed.get("message", err_body)
        except Exception:
            msg = err_body
        raise GitHubApiError(exc.code, msg, rate_info) from exc
    except urllib.error.URLError as exc:
        raise GitHubApiError(503, f"Network error contacting GitHub: {exc.reason}") from exc


def get_authenticated_user(token: str) -> Dict[str, Any]:
    _, data, meta = _request("GET", f"{GITHUB_API_BASE}/user", token=token)
    return {
        "login": data.get("login", ""),
        "name": data.get("name") or data.get("login", ""),
        "avatar_url": data.get("avatar_url", ""),
        "scopes": meta.get("scopes", ""),
        "rate_limit": meta,
    }


def exchange_oauth_code(client_id: str, client_secret: str, code: str, redirect_uri: str = "") -> Dict[str, Any]:
    payload = {"client_id": client_id, "client_secret": client_secret, "code": code}
    if redirect_uri:
        payload["redirect_uri"] = redirect_uri
    _, data, _ = _request(
        "POST",
        "https://github.com/login/oauth/access_token",
        body=payload,
        extra_headers={"Accept": "application/json"},
    )
    if "error" in data:
        raise GitHubApiError(400, data.get("error_description") or data["error"])
    return data


def list_repositories(token: str, page: int = 1, per_page: int = 30) -> List[Dict[str, Any]]:
    url = f"{GITHUB_API_BASE}/user/repos?sort=updated&per_page={per_page}&page={page}&affiliation=owner,collaborator"
    _, data, _ = _request("GET", url, token=token)
    return [
        {
            "id": r.get("id"),
            "name": r.get("name"),
            "full_name": r.get("full_name"),
            "private": bool(r.get("private", False)),
            "default_branch": r.get("default_branch", "main"),
            "html_url": r.get("html_url", ""),
            "updated_at": r.get("updated_at", ""),
        }
        for r in data
    ]


def list_branches(token: str, owner: str, repo: str) -> List[Dict[str, Any]]:
    url = f"{GITHUB_API_BASE}/repos/{owner}/{repo}/branches?per_page=100"
    _, data, _ = _request("GET", url, token=token)
    return [{"name": b.get("name"), "protected": bool(b.get("protected", False))} for b in data]


def put_workflow_file(
    token: str,
    owner: str,
    repo: str,
    branch: str,
    workflow_path: str = ".github/workflows/smfta-android-build.yml",
    workflow_yaml: Optional[str] = None,
) -> Dict[str, Any]:
    if workflow_yaml is None:
        canonical_workflow = Path(__file__).resolve().parents[2] / ".github" / "workflows" / "smfta-android-build.yml"
        if not canonical_workflow.is_file():
            raise RuntimeError("Canonical .github/workflows/smfta-android-build.yml is missing from the backend source repository.")
        workflow_yaml = canonical_workflow.read_text(encoding="utf-8")
    encoded_path = urllib.parse.quote(workflow_path, safe="/")
    url = f"{GITHUB_API_BASE}/repos/{owner}/{repo}/contents/{encoded_path}?ref={urllib.parse.quote(branch)}"
    existing_sha = None
    try:
        _, existing, _ = _request("GET", url, token=token)
        existing_sha = existing.get("sha")
    except GitHubApiError as exc:
        if exc.status_code != 404:
            raise

    payload: Dict[str, Any] = {
        "message": "Configure SMFTA Android Build workflow",
        "content": base64.b64encode(workflow_yaml.encode("utf-8")).decode("ascii"),
        "branch": branch,
    }
    if existing_sha:
        payload["sha"] = existing_sha

    put_url = f"{GITHUB_API_BASE}/repos/{owner}/{repo}/contents/{encoded_path}"
    _, resp, _ = _request("PUT", put_url, token=token, body=payload)
    return {"path": workflow_path, "commit_sha": resp.get("commit", {}).get("sha", "")}


def dispatch_workflow(
    token: str,
    owner: str,
    repo: str,
    workflow_file: str,
    ref: str,
    inputs: Dict[str, str],
) -> None:
    url = f"{GITHUB_API_BASE}/repos/{owner}/{repo}/actions/workflows/{workflow_file}/dispatches"
    _request("POST", url, token=token, body={"ref": ref, "inputs": inputs})


def list_workflow_runs(token: str, owner: str, repo: str, workflow_file: str) -> List[Dict[str, Any]]:
    url = f"{GITHUB_API_BASE}/repos/{owner}/{repo}/actions/workflows/{workflow_file}/runs?per_page=100"
    _, data, _ = _request("GET", url, token=token)
    return data.get("workflow_runs", [])


def get_workflow_run(token: str, owner: str, repo: str, run_id: int) -> Dict[str, Any]:
    url = f"{GITHUB_API_BASE}/repos/{owner}/{repo}/actions/runs/{run_id}"
    _, data, _ = _request("GET", url, token=token)
    return data


def cancel_workflow_run(token: str, owner: str, repo: str, run_id: int) -> None:
    url = f"{GITHUB_API_BASE}/repos/{owner}/{repo}/actions/runs/{run_id}/cancel"
    _request("POST", url, token=token)


def list_run_artifacts(token: str, owner: str, repo: str, run_id: int) -> List[Dict[str, Any]]:
    url = f"{GITHUB_API_BASE}/repos/{owner}/{repo}/actions/runs/{run_id}/artifacts"
    _, data, _ = _request("GET", url, token=token)
    return [
        {
            "id": a.get("id"),
            "name": a.get("name"),
            "size_in_bytes": a.get("size_in_bytes", 0),
            "archive_download_url": a.get("archive_download_url", ""),
            "expired": bool(a.get("expired", False)),
        }
        for a in data.get("artifacts", [])
    ]


def get_run_jobs_summary(token: str, owner: str, repo: str, run_id: int) -> str:
    url = f"{GITHUB_API_BASE}/repos/{owner}/{repo}/actions/runs/{run_id}/jobs"
    _, data, _ = _request("GET", url, token=token)
    lines = []
    for job in data.get("jobs", []):
        lines.append(f"Job: {job.get('name')} [{job.get('status')} / {job.get('conclusion')}]")
        for step in job.get("steps", []):
            lines.append(f"  - Step {step.get('number')}: {step.get('name')} -> {step.get('conclusion') or step.get('status')}")
    return redact_secrets("\n".join(lines))


class _NoCrossOriginAuthorization(urllib.request.HTTPRedirectHandler):
    """GitHub log/artifact URLs redirect to storage; don't forward the GitHub token."""
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        target = urllib.parse.urlsplit(newurl)
        original = urllib.parse.urlsplit(req.full_url)
        if target.scheme != "https":
            raise urllib.error.URLError("Refusing an insecure GitHub download redirect")
        redirected = super().redirect_request(req, fp, code, msg, headers, newurl)
        if redirected and (target.scheme, target.netloc) != (original.scheme, original.netloc):
            redirected.remove_header("Authorization")
        return redirected


def get_failed_job_logs(token: str, owner: str, repo: str, run_id: int) -> str:
    """Fetch a bounded tail of completed failed jobs; live job logs are not exposed by GitHub."""
    _, data, _ = _request("GET", f"{GITHUB_API_BASE}/repos/{owner}/{repo}/actions/runs/{run_id}/jobs", token=token)
    opener = urllib.request.build_opener(_NoCrossOriginAuthorization())
    tails = []
    for job in data.get("jobs", []):
        if job.get("conclusion") not in {"failure", "timed_out", "startup_failure"}:
            continue
        job_id = int(job["id"])
        req = urllib.request.Request(
            f"{GITHUB_API_BASE}/repos/{owner}/{repo}/actions/jobs/{job_id}/logs",
            headers={"Authorization": f"Bearer {token}", "Accept": "application/vnd.github+json", "User-Agent": "SMFTA-Apps-Build/1.0"},
        )
        try:
            with opener.open(req, timeout=30) as resp:
                tail = bytearray()
                total = 0
                while True:
                    chunk = resp.read(65536)
                    if not chunk:
                        break
                    total += len(chunk)
                    tail.extend(chunk)
                    if len(tail) > 131072:
                        del tail[:-131072]
                    if total > 20 * 1024 * 1024:
                        break
            tails.append("Failed job: " + str(job.get("name", job_id)) + "\n" + bytes(tail).decode("utf-8", "replace"))
        except (urllib.error.URLError, OSError):
            tails.append("Failed job logs are unavailable from GitHub; open the Actions run for details.")
    return redact_secrets("\n".join(tails))


def normalize_gh_state(status: Optional[str], conclusion: Optional[str]) -> str:
    """Strictly normalize GitHub status/conclusion; never turn null/unknown into SUCCESS."""
    c = (conclusion or "").strip().lower()
    s = (status or "").strip().lower()
    if c == "success":
        return "SUCCESS"
    if c in {"failure", "timed_out", "action_required", "startup_failure"}:
        return "FAILURE"
    if c == "cancelled":
        return "CANCELLED"
    if c == "skipped":
        return "SKIPPED"
    if s in {"queued", "waiting", "pending", "requested"}:
        return "QUEUED"
    if s == "in_progress":
        return "IN_PROGRESS"
    if s == "completed" and not c:
        return "UNKNOWN"
    return "UNKNOWN"


def list_workflows(token: str, owner: str, repo: str) -> List[Dict[str, Any]]:
    url = f"{GITHUB_API_BASE}/repos/{owner}/{repo}/actions/workflows"
    _, data, _ = _request("GET", url, token=token)
    return [
        {"id": w.get("id"), "name": w.get("name"), "path": w.get("path"), "state": w.get("state")}
        for w in data.get("workflows", [])
    ]


def get_workflow_run_details(token: str, owner: str, repo: str, run_id: int) -> Dict[str, Any]:
    run = get_workflow_run(token, owner, repo, run_id)
    jobs_url = f"{GITHUB_API_BASE}/repos/{owner}/{repo}/actions/runs/{run_id}/jobs"
    _, jobs_data, _ = _request("GET", jobs_url, token=token)
    jobs = jobs_data.get("jobs", [])
    steps_out: List[Dict[str, Any]] = []
    job_state = "UNKNOWN"
    current_step = ""
    if jobs:
        j = jobs[0]
        job_state = normalize_gh_state(j.get("status"), j.get("conclusion"))
        for st in j.get("steps", []):
            st_state = normalize_gh_state(st.get("status"), st.get("conclusion"))
            if st_state == "IN_PROGRESS":
                current_step = st.get("name", "")
            steps_out.append(
                {
                    "number": st.get("number", 0),
                    "name": st.get("name", ""),
                    "status": st_state,
                }
            )
    wf_state = normalize_gh_state(run.get("status"), run.get("conclusion"))
    return {
        "run_id": run_id,
        "commit_sha": run.get("head_sha", ""),
        "workflow_status": wf_state,
        "workflow_conclusion": run.get("conclusion") or "",
        "job_status": job_state,
        "job_conclusion": (jobs[0].get("conclusion") or "") if jobs else "",
        "current_step": current_step or (steps_out[-1]["name"] if steps_out else ""),
        "steps": steps_out,
    }


def download_artifact_bytes(token: str, archive_download_url: str) -> bytes:
    """Download a GitHub Actions artifact ZIP using Bearer authentication."""
    req = urllib.request.Request(
        archive_download_url,
        headers={
            "Authorization": f"Bearer {token}",
            "Accept": "application/vnd.github+json",
            "User-Agent": "SMFTA-Apps-Build/1.0",
        },
        method="GET",
    )
    try:
        with urllib.request.urlopen(req, timeout=60) as resp:
            return resp.read()
    except urllib.error.HTTPError as exc:
        raise GitHubApiError(exc.code, f"Artifact download failed ({exc.code}).") from exc
    except urllib.error.URLError as exc:
        raise GitHubApiError(503, f"Network error downloading artifact: {exc.reason}") from exc


def get_file_content(token: str, owner: str, repo: str, branch: str, file_path: str) -> str:
    """Fetch and decode a text file from a GitHub branch."""
    encoded_path = urllib.parse.quote(file_path.lstrip("/"), safe="/")
    url = f"{GITHUB_API_BASE}/repos/{owner}/{repo}/contents/{encoded_path}?ref={urllib.parse.quote(branch)}"
    _, payload, _ = _request("GET", url, token=token)
    if payload.get("encoding") != "base64" or not payload.get("content"):
        raise GitHubApiError(422, "GitHub did not return a base64 file payload; binary files cannot be patched by AI Fixer.")
    try:
        return base64.b64decode(payload["content"]).decode("utf-8")
    except Exception as exc:
        raise GitHubApiError(422, "The selected GitHub file is not valid UTF-8 text.") from exc


def create_autoheal_branch_and_commit(
    token: str,
    owner: str,
    repo: str,
    base_branch: str,
    new_branch: str,
    file_path: str,
    new_content: str,
    commit_message: str,
) -> Dict[str, Any]:
    """Create an isolated working branch from base_branch and commit a validated patch."""
    ref_url = f"{GITHUB_API_BASE}/repos/{owner}/{repo}/git/ref/heads/{urllib.parse.quote(base_branch)}"
    _, ref_data, _ = _request("GET", ref_url, token=token)
    base_sha = ref_data["object"]["sha"]

    create_ref_url = f"{GITHUB_API_BASE}/repos/{owner}/{repo}/git/refs"
    _request("POST", create_ref_url, token=token, body={"ref": f"refs/heads/{new_branch}", "sha": base_sha})

    encoded_path = urllib.parse.quote(file_path.lstrip("/"), safe="/")
    get_url = f"{GITHUB_API_BASE}/repos/{owner}/{repo}/contents/{encoded_path}?ref={urllib.parse.quote(new_branch)}"
    existing_sha = None
    try:
        _, existing, _ = _request("GET", get_url, token=token)
        existing_sha = existing.get("sha")
    except GitHubApiError as exc:
        if exc.status_code != 404:
            raise

    payload: Dict[str, Any] = {
        "message": commit_message,
        "content": base64.b64encode(new_content.encode("utf-8")).decode("ascii"),
        "branch": new_branch,
    }
    if existing_sha:
        payload["sha"] = existing_sha

    put_url = f"{GITHUB_API_BASE}/repos/{owner}/{repo}/contents/{encoded_path}"
    _, resp, _ = _request("PUT", put_url, token=token, body=payload)
    return {
        "branch": new_branch,
        "file_path": file_path,
        "commit_sha": resp.get("commit", {}).get("sha", ""),
    }

