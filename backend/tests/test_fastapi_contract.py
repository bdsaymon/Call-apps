"""FastAPI contract tests for the routes consumed by the Android Retrofit client."""
import os
import tempfile
import unittest
from datetime import datetime, timezone
from unittest.mock import patch

from fastapi.testclient import TestClient

from app.config import Settings
from app.fastapi_app import create_fastapi_app


class TestFastApiContract(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.settings = Settings(
            host="127.0.0.1",
            port=8000,
            db_path=os.path.join(self.temp.name, "smfta.db"),
            master_secret="test-only-secret-do-not-use-in-production",
        )
        with patch("app.fastapi_app.get_settings", return_value=self.settings):
            self.app = create_fastapi_app()
        self.client = TestClient(self.app)
        response = self.client.post(
            "/api/auth/register",
            json={"email": "dev@example.test", "password": "correct-horse", "display_name": "Test Developer"},
        )
        self.assertEqual(response.status_code, 201, response.text)
        self.token = response.json()["access_token"]
        self.auth = {"Authorization": f"Bearer {self.token}"}

    def tearDown(self):
        self.client.close()
        self.temp.cleanup()

    def test_health_and_auth_me(self):
        self.assertEqual(self.client.get("/health").json()["status"], "ok")
        response = self.client.get("/api/auth/me", headers=self.auth)
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.json()["user"]["email"], "dev@example.test")

    def test_github_workflow_setup_uses_canonical_repository_workflow(self):
        import base64
        from app.github_client import GitHubApiError, put_workflow_file

        with patch("app.github_client._request", side_effect=[
            GitHubApiError(404, "not found"),
            (201, {"commit": {"sha": "workflow-sha"}}, {})
        ]) as request:
            result = put_workflow_file("token", "owner", "repo", "main")
        self.assertEqual(result["commit_sha"], "workflow-sha")
        encoded = request.call_args_list[1].kwargs["body"]["content"]
        workflow = base64.b64decode(encoded).decode("utf-8")
        self.assertIn("APP_PACKAGE_NAME", workflow)
        self.assertIn("Detect Android Gradle root", workflow)
        self.assertIn("Validate release signing secrets", workflow)

    def test_android_retrofit_route_contract(self):
        paths = self.app.openapi()["paths"]
        required = {
            ("get", "/health"), ("get", "/api/quota"),
            ("post", "/api/auth/register"), ("post", "/api/auth/login"), ("post", "/api/auth/logout"),
            ("get", "/api/github/status"), ("post", "/api/github/connect"), ("delete", "/api/github/disconnect"),
            ("get", "/api/github/repos"), ("get", "/api/github/repos/{owner}/{repo}/branches"),
            ("post", "/api/github/workflow/setup"), ("post", "/api/builds/trigger"), ("get", "/api/builds"),
            ("get", "/api/builds/{build_id}"), ("post", "/api/builds/{build_id}/cancel"),
            ("get", "/api/builds/{build_id}/logs"), ("get", "/api/builds/{build_id}/artifacts"),
            ("post", "/api/ai/config"), ("post", "/api/ai/test"), ("post", "/api/ai/analyze"),
            ("post", "/api/projects/web-to-apk"), ("get", "/api/projects/{project_id}/download"), ("get", "/api/diagnostics"),
            ("get", "/api/queue"), ("post", "/api/queue"), ("delete", "/api/queue/{queue_id}"),
            ("get", "/api/ai/providers"), ("post", "/api/ai/providers"),
            ("delete", "/api/ai/providers/{provider_id}"), ("post", "/api/ai/providers/{provider_id}/test"),
            ("post", "/api/ai/apply-patch"), ("post", "/api/builds/{build_id}/verify"),
            ("get", "/api/artifacts/{artifact_id}/download"),
        }
        actual = {(method, path) for path, methods in paths.items() for method in methods}
        missing = required - actual
        self.assertFalse(missing, f"Missing Android API routes: {sorted(missing)}")

    def test_queue_crud(self):
        created = self.client.post("/api/queue", headers=self.auth, json={
            "project_id": "p1", "project_name": "Demo", "build_type": "debug_apk",
            "github_repo": "owner/repo", "github_branch": "main"
        })
        self.assertEqual(created.status_code, 201, created.text)
        queue_id = created.json()["queue_item"]["id"]
        self.assertEqual(len(self.client.get("/api/queue", headers=self.auth).json()["queue"]), 1)
        deleted = self.client.delete(f"/api/queue/{queue_id}", headers=self.auth)
        self.assertEqual(deleted.status_code, 200)

    def test_ai_provider_crud_and_secret_not_returned(self):
        created = self.client.post("/api/ai/providers", headers=self.auth, json={
            "name": "Test OpenAI Compatible", "provider_type": "openai", "base_url": "https://api.example.test/v1/chat/completions",
            "model_name": "test-model", "api_key": "test-secret-key"
        })
        self.assertEqual(created.status_code, 201, created.text)
        provider_id = created.json()["provider"]["id"]
        listed = self.client.get("/api/ai/providers", headers=self.auth).json()["providers"]
        self.assertEqual(listed[0]["id"], provider_id)
        self.assertNotIn("encrypted_api_key", listed[0])
        deleted = self.client.delete(f"/api/ai/providers/{provider_id}", headers=self.auth)
        self.assertEqual(deleted.status_code, 200)

    def test_ai_config_and_test_response_contract(self):
        payload = {"provider": "openai", "endpoint_url": "https://api.example.test/v1/chat/completions", "model_name": "test-model", "api_key": "test-secret"}
        saved = self.client.post("/api/ai/config", headers=self.auth, json=payload)
        self.assertEqual(saved.status_code, 200, saved.text)
        with patch("app.fastapi_app.ai_proxy.test_connection", return_value={"connected": True, "provider": "openai", "model": "test-model", "sample_reply": "OK"}):
            tested = self.client.post("/api/ai/test", headers=self.auth, json=payload)
        self.assertEqual(tested.status_code, 200, tested.text)
        self.assertEqual(tested.json()["model_name"], "test-model")

    def test_api_key_only_uses_preset_and_does_not_reuse_other_endpoint(self):
        saved = self.client.post("/api/ai/config", headers=self.auth, json={
            "provider": "custom", "endpoint_url": "https://old.example.test/v1", "model_name": "old-model", "api_key": "old-key"
        })
        self.assertEqual(saved.status_code, 200, saved.text)
        with patch("app.fastapi_app.ai_proxy.test_connection", return_value={"provider": "groq", "model": "llama-3.3-70b-versatile", "sample_reply": "OK"}) as test:
            response = self.client.post("/api/ai/test", headers=self.auth, json={"provider": "groq", "api_key": "new-key"})
        self.assertEqual(response.status_code, 200, response.text)
        self.assertEqual(test.call_args.args, ("groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile", "new-key"))
        configured = self.client.post("/api/ai/config", headers=self.auth, json={"provider": "groq", "api_key": "new-key"})
        self.assertEqual(configured.status_code, 200, configured.text)
        self.assertEqual(configured.json()["model_name"], "llama-3.3-70b-versatile")
        self.assertNotIn("new-key", configured.text)
        with patch("app.fastapi_app.ai_proxy.test_connection", return_value={"provider": "groq", "model": "llama-3.3-70b-versatile", "sample_reply": "OK"}) as test:
            self.client.post("/api/ai/test", headers=self.auth, json={"provider": "custom", "endpoint_url": "https://attacker.example.test/v1", "model_name": "m"})
        self.assertEqual(test.call_args.args, ("groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile", "new-key"))

    def test_github_connect_and_cloud_build_dispatch(self):
        with patch("app.fastapi_app.github_client.get_authenticated_user", return_value={"login": "test-user", "scopes": "repo,workflow"}), \
             patch("app.fastapi_app.github_client.put_workflow_file", return_value={"path": ".github/workflows/smfta-android-build.yml", "commit_sha": "abc123"}), \
             patch("app.fastapi_app.github_client.dispatch_workflow") as dispatch:
            connected = self.client.post("/api/github/connect", headers=self.auth, json={"token": "fake-github-token"})
            self.assertEqual(connected.status_code, 200, connected.text)
            setup = self.client.post("/api/github/workflow/setup", headers=self.auth, json={"repo_full_name": "owner/repo", "branch": "main"})
            self.assertEqual(setup.status_code, 200, setup.text)
            build = self.client.post("/api/builds/trigger", headers=self.auth, json={
                "project_id": "p1", "project_name": "Demo", "github_repo": "owner/repo", "github_branch": "main", "build_type": "debug_apk",
                "package_name": "com.example.demo", "version_code": "7"
            })
            self.assertEqual(build.status_code, 202, build.text)
            self.assertEqual(build.json()["build"]["status"], "QUEUED")
            self.assertEqual(build.json()["build"]["package_name"], "com.example.demo")
            self.assertEqual(build.json()["build"]["version_code"], 7)
            dispatch.assert_called_once()
            self.assertEqual(dispatch.call_args.args[5]["package_name"], "com.example.demo")
            self.assertEqual(dispatch.call_args.args[5]["version_code"], "7")
            self.assertEqual(dispatch.call_args.args[5]["dispatch_id"], build.json()["build"]["id"])

    def test_build_status_and_logs_are_refreshed_from_github(self):
        with patch("app.fastapi_app.github_client.get_authenticated_user", return_value={"login": "test-user", "scopes": "repo,workflow"}), \
             patch("app.fastapi_app.github_client.dispatch_workflow"):
            self.client.post("/api/github/connect", headers=self.auth, json={"token": "fake-github-token"})
            triggered = self.client.post("/api/builds/trigger", headers=self.auth, json={
                "project_id": "p2", "project_name": "Status Demo", "github_repo": "owner/repo", "github_branch": "main", "build_type": "debug_apk"
            })
        self.assertEqual(triggered.status_code, 202, triggered.text)
        build_id = triggered.json()["build"]["id"]
        created_at = datetime.now(timezone.utc).isoformat()
        with patch("app.fastapi_app.github_client.list_workflow_runs", return_value=[{
            "id": 98765, "event": "workflow_dispatch", "head_branch": "main", "created_at": created_at, "display_title": build_id
        }]), patch("app.fastapi_app.github_client.get_workflow_run_details", return_value={
            "workflow_status": "IN_PROGRESS", "workflow_conclusion": "", "job_conclusion": "", "commit_sha": "deadbeef",
            "steps": [{"number": 1, "name": "Checkout", "status": "SUCCESS"}]
        }), patch("app.fastapi_app.github_client.get_run_jobs_summary", return_value="Checkout: SUCCESS"):
            status = self.client.get(f"/api/builds/{build_id}", headers=self.auth)
            logs = self.client.get(f"/api/builds/{build_id}/logs", headers=self.auth)
        self.assertEqual(status.status_code, 200, status.text)
        self.assertEqual(status.json()["build"]["github_run_id"], 98765)
        self.assertEqual(status.json()["build"]["status"], "IN_PROGRESS")
        self.assertEqual(logs.json()["logs"], "Checkout: SUCCESS")

    def test_unrelated_dispatch_is_not_attached_to_build(self):
        with patch("app.fastapi_app.github_client.get_authenticated_user", return_value={"login": "test-user"}), \
             patch("app.fastapi_app.github_client.dispatch_workflow"):
            self.client.post("/api/github/connect", headers=self.auth, json={"token": "test-token"})
            result = self.client.post("/api/builds/trigger", headers=self.auth, json={
                "github_repo": "owner/repo", "github_branch": "main", "build_type": "debug_apk"
            })
        build_id = result.json()["build"]["id"]
        with patch("app.fastapi_app.github_client.list_workflow_runs", return_value=[{
            "id": 123, "event": "workflow_dispatch", "head_branch": "main", "display_title": "another-build"
        }]), patch("app.fastapi_app.github_client.get_workflow_run_details") as details:
            status = self.client.get(f"/api/builds/{build_id}", headers=self.auth)
        self.assertEqual(status.json()["build"]["github_run_id"], 0)
        details.assert_not_called()

    def test_verified_artifact_uses_actual_apk_filename_and_bytes(self):
        import io
        import zipfile
        archive = io.BytesIO()
        apk_bytes = b"unit-test-apk-bytes"
        with zipfile.ZipFile(archive, "w") as zf:
            zf.writestr("outputs/app-debug.apk", apk_bytes)
        remote = [{"id": 12, "name": "github-artifact-name", "archive_download_url": "https://api.github.com/test", "size_in_bytes": 100}]
        with patch("app.fastapi_app.github_client.get_authenticated_user", return_value={"login": "test-user"}), \
             patch("app.fastapi_app.github_client.dispatch_workflow"):
            self.client.post("/api/github/connect", headers=self.auth, json={"token": "test-token"})
            result = self.client.post("/api/builds/trigger", headers=self.auth, json={
                "github_repo": "owner/repo", "github_branch": "main", "build_type": "debug_apk"
            })
        build_id = result.json()["build"]["id"]
        verification = {"verified": True, "verification_status": "VERIFIED", "sha256": "abc", "signing_status": "SIGNED", "reason": "ok"}
        with patch("app.fastapi_app.github_client.list_workflow_runs", return_value=[{
            "id": 123, "event": "workflow_dispatch", "head_branch": "main", "display_title": build_id
        }]), patch("app.fastapi_app.github_client.get_workflow_run_details", return_value={
            "workflow_status": "SUCCESS", "workflow_conclusion": "success", "job_conclusion": "success", "steps": []
        }), patch("app.fastapi_app.github_client.get_run_jobs_summary", return_value="ok"), \
             patch("app.fastapi_app.github_client.list_run_artifacts", return_value=remote), \
             patch("app.fastapi_app.github_client.download_artifact_bytes", return_value=archive.getvalue()), \
             patch("app.fastapi_app.artifact_verifier.verify_artifact_bytes", return_value=verification):
            listing = self.client.get(f"/api/builds/{build_id}/artifacts", headers=self.auth)
            self.assertEqual(listing.json()["artifacts"][0]["name"], "github-artifact-name")
            result = self.client.post(f"/api/builds/{build_id}/verify", headers=self.auth)
        self.assertEqual(result.status_code, 200, result.text)
        artifact = result.json()["artifact"]
        self.assertEqual(artifact["name"], "app-debug.apk")
        self.assertEqual(self.client.get(artifact["download_url"], headers=self.auth).content, apk_bytes)
        listing = self.client.get(f"/api/builds/{build_id}/artifacts", headers=self.auth)
        self.assertEqual(listing.json()["artifacts"][0]["name"], "app-debug.apk")

    def test_ai_patch_replaces_one_exact_snippet_without_truncating_file(self):
        with patch("app.fastapi_app.github_client.get_authenticated_user", return_value={"login": "test-user", "scopes": "repo,workflow"}), \
             patch("app.fastapi_app.github_client.get_file_content", return_value="line one\nold_value\nline three\n") as get_file, \
             patch("app.fastapi_app.github_client.create_autoheal_branch_and_commit", return_value={"branch": "smfta-autoheal-test", "file_path": "app/src/Main.kt", "commit_sha": "abc123"}) as commit:
            self.client.post("/api/github/connect", headers=self.auth, json={"token": "fake-github-token"})
            response = self.client.post("/api/ai/apply-patch", headers=self.auth, json={
                "github_repo": "owner/repo", "base_branch": "main", "file_path": "app/src/Main.kt",
                "original_snippet": "old_value", "fixed_snippet": "new_value"
            })
        self.assertEqual(response.status_code, 200, response.text)
        committed_content = commit.call_args.args[6]
        self.assertEqual(committed_content, "line one\nnew_value\nline three\n")
        get_file.assert_called_once()

    def test_ai_patch_refuses_ambiguous_snippet(self):
        with patch("app.fastapi_app.github_client.get_authenticated_user", return_value={"login": "test-user", "scopes": "repo,workflow"}), \
             patch("app.fastapi_app.github_client.get_file_content", return_value="same same") as get_file, \
             patch("app.fastapi_app.github_client.create_autoheal_branch_and_commit") as commit:
            self.client.post("/api/github/connect", headers=self.auth, json={"token": "fake-github-token"})
            response = self.client.post("/api/ai/apply-patch", headers=self.auth, json={
                "github_repo": "owner/repo", "base_branch": "main", "file_path": "app/src/Main.kt",
                "original_snippet": "same", "fixed_snippet": "changed"
            })
        self.assertEqual(response.status_code, 409)
        commit.assert_not_called()

    def test_web_to_apk_rejects_unsafe_zip_paths(self):
        import base64
        import io
        import zipfile

        archive = io.BytesIO()
        with zipfile.ZipFile(archive, "w") as zf:
            zf.writestr("../outside.txt", "bad")
        response = self.client.post("/api/projects/web-to-apk", headers=self.auth, json={
            "app_name": "Unsafe", "package_name": "com.example.unsafe", "html_zip_base64": base64.b64encode(archive.getvalue()).decode("ascii")
        })
        self.assertEqual(response.status_code, 400)

    def test_web_to_apk_requires_https(self):
        bad = self.client.post("/api/projects/web-to-apk", headers=self.auth, json={
            "app_name": "Demo", "package_name": "com.example.demo", "website_url": "http://example.com"
        })
        self.assertEqual(bad.status_code, 400)
        good = self.client.post("/api/projects/web-to-apk", headers=self.auth, json={
            "app_name": "Demo", "package_name": "com.example.demo", "website_url": "https://example.com"
        })
        self.assertEqual(good.status_code, 201, good.text)
        self.assertTrue(good.json()["generated_files"])
        project_id = good.json()["project"]["id"]
        archive = self.client.get(f"/api/projects/{project_id}/download", headers=self.auth)
        self.assertEqual(archive.status_code, 200, archive.text)
        self.assertTrue(archive.content.startswith(b"PK"))


if __name__ == "__main__":
    unittest.main()
