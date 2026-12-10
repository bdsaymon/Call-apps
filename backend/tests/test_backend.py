"""Automated unit and integration tests for SMFTA Apps Build backend."""

import base64
import json
import os
import tempfile
import threading
import unittest
import urllib.error
import urllib.request

from app.config import Settings
from app.security import TokenCipher, hash_password, redact_secrets, validate_upload, verify_password
from app.server import create_server


class TestSecurity(unittest.TestCase):
    def test_password_hash_and_verify(self):
        pw_hash = hash_password("strongPass123")
        self.assertTrue(verify_password("strongPass123", pw_hash))
        self.assertFalse(verify_password("wrongPass", pw_hash))

    def test_token_cipher_roundtrip_and_tamper(self):
        cipher = TokenCipher(b"0" * 32)
        encrypted = cipher.encrypt("ghp_exampleSecretToken1234567890")
        self.assertNotIn("ghp_", encrypted)
        self.assertEqual(cipher.decrypt(encrypted), "ghp_exampleSecretToken1234567890")
        tampered = encrypted[:-2] + ("AA" if not encrypted.endswith("AA") else "BB")
        with self.assertRaises(ValueError):
            cipher.decrypt(tampered)

    def test_redact_secrets(self):
        sample = (
            "Authorization: Bearer abc123token== "
            "ghp_1234567890abcdefghijklmnop "
            "AIzaSyDummyGoogleKey123456789012345 "
            "sk-1234567890abcdefghijklmnop "
            "-storepass MySecretPass123"
        )
        redacted = redact_secrets(sample)
        self.assertNotIn("ghp_1234567890", redacted)
        self.assertNotIn("AIzaSyDummy", redacted)
        self.assertNotIn("sk-1234567890", redacted)
        self.assertNotIn("MySecretPass123", redacted)
        self.assertNotIn("abc123token", redacted)

    def test_upload_validation(self):
        ok, _ = validate_upload("demo.zip", b"PK\x03\x04demo", 1024)
        self.assertTrue(ok)
        ok_bad_magic, msg = validate_upload("fake.apk", b"notazip", 1024)
        self.assertFalse(ok_bad_magic)
        self.assertIn("PK", msg)
        ok_ext, _ = validate_upload("malware.exe", b"MZ", 1024)
        self.assertFalse(ok_ext)
        ok_size, _ = validate_upload("big.html", b"<html>" * 500, 100)
        self.assertFalse(ok_size)


class TestBackendAPI(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmpdir = tempfile.TemporaryDirectory()
        settings = Settings(
            host="127.0.0.1",
            port=0,
            db_path=os.path.join(cls.tmpdir.name, "test.db"),
            master_secret="unit-test-secret",
            max_upload_bytes=1024 * 1024,
        )
        cls.server = create_server(settings)
        cls.port = cls.server.server_address[1]
        cls.base_url = f"http://127.0.0.1:{cls.port}"
        cls.thread = threading.Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()
        cls.tmpdir.cleanup()

    def _req(self, method: str, path: str, body=None, token: str = ""):
        headers = {"Content-Type": "application/json"}
        if token:
            headers["Authorization"] = f"Bearer {token}"
        data = json.dumps(body).encode("utf-8") if body is not None else None
        req = urllib.request.Request(f"{self.base_url}{path}", data=data, headers=headers, method=method)
        try:
            with urllib.request.urlopen(req, timeout=5) as resp:
                return resp.status, json.loads(resp.read().decode("utf-8"))
        except urllib.error.HTTPError as exc:
            return exc.code, json.loads(exc.read().decode("utf-8"))

    def test_full_user_project_and_ai_config_flow(self):
        status, health = self._req("GET", "/health")
        self.assertEqual(status, 200)
        self.assertEqual(health["status"], "ok")

        status, quota = self._req("GET", "/api/quota")
        self.assertEqual(status, 200)
        self.assertFalse(quota["paid_services_enabled"])

        # Unauthenticated request must fail
        status, _ = self._req("GET", "/api/projects")
        self.assertEqual(status, 401)

        # Register
        status, reg = self._req(
            "POST",
            "/api/auth/register",
            {"email": "dev@smfta.local", "display_name": "SMFTA Dev", "password": "secret123"},
        )
        self.assertEqual(status, 201)
        token = reg["access_token"]

        # Me
        status, me = self._req("GET", "/api/auth/me", token=token)
        self.assertEqual(status, 200)
        self.assertEqual(me["user"]["email"], "dev@smfta.local")

        # Upload valid ZIP
        zip_b64 = base64.b64encode(b"PK\x03\x04dummyzip").decode("ascii")
        status, up = self._req(
            "POST",
            "/api/projects/upload",
            {"filename": "sample.zip", "content_base64": zip_b64, "source_type": "zip", "package_name": "com.smfta.sample"},
            token=token,
        )
        self.assertEqual(status, 201)
        self.assertEqual(up["project"]["name"], "sample")

        # List projects
        status, plist = self._req("GET", "/api/projects", token=token)
        self.assertEqual(status, 200)
        self.assertEqual(len(plist["projects"]), 1)

        # Save AI config and ensure key is never returned
        status, ai_res = self._req(
            "POST",
            "/api/ai/config",
            {"provider": "gemini", "model_name": "gemini-2.5-flash", "api_key": "AIzaSecretTestKey12345678901234"},
            token=token,
        )
        self.assertEqual(status, 200)
        status, ai_get = self._req("GET", "/api/ai/config", token=token)
        self.assertEqual(status, 200)
        self.assertTrue(ai_get["configured"])
        self.assertNotIn("api_key", ai_get)
        self.assertNotIn("AIza", json.dumps(ai_get))

        # Convert Website URL / HTML to Android Gradle Project
        status, w2a = self._req(
            "POST",
            "/api/projects/web-to-apk",
            {
                "app_name": "SMFTA Demo Web",
                "package_name": "com.smfta.demoweb",
                "website_url": "https://example.com",
            },
            token=token,
        )
        self.assertEqual(status, 201)
        self.assertIn("app/build.gradle.kts", w2a["generated_files"])
        self.assertIn("app/src/main/java/com/smfta/demoweb/MainActivity.kt", w2a["generated_files"])

        # Diagnostics
        status, diag = self._req("GET", "/api/diagnostics", token=token)
        self.assertEqual(status, 200)
        self.assertTrue(any(c["name"] == "Backend API" and c["status"] == "PASS" for c in diag["checks"]))

        # Build Queue CRUD
        status, qadd = self._req(
            "POST",
            "/api/queue",
            {
                "project_id": up["project"]["id"],
                "project_name": "Queued App",
                "build_type": "debug_apk",
                "github_repo": "owner/repo",
                "github_branch": "main",
            },
            token=token,
        )
        self.assertEqual(status, 201)
        qid = qadd["queue_item"]["id"]
        status, qlist = self._req("GET", "/api/queue", token=token)
        self.assertEqual(status, 200)
        self.assertEqual(len(qlist["queue"]), 1)
        status, _ = self._req("DELETE", f"/api/queue/{qid}", token=token)
        self.assertEqual(status, 200)

        # Multi-Provider AI Manager CRUD
        status, padd = self._req(
            "POST",
            "/api/ai/providers",
            {
                "name": "Primary Gemini",
                "provider_type": "gemini",
                "base_url": "https://generativelanguage.googleapis.com/v1beta",
                "model_name": "gemini-2.5-flash",
                "api_key": "AIzaTestProviderKey12345678901234",
            },
            token=token,
        )
        self.assertEqual(status, 201)
        pid = padd["provider"]["id"]
        status, plist_ai = self._req("GET", "/api/ai/providers", token=token)
        self.assertEqual(status, 200)
        self.assertEqual(len(plist_ai["providers"]), 1)
        self.assertNotIn("AIza", json.dumps(plist_ai))
        status, _ = self._req("DELETE", f"/api/ai/providers/{pid}", token=token)
        self.assertEqual(status, 200)

        # Logout invalidates token
        status, _ = self._req("POST", "/api/auth/logout", {}, token=token)
        self.assertEqual(status, 200)
        status, _ = self._req("GET", "/api/auth/me", token=token)
        self.assertEqual(status, 401)


class TestVerificationAndStates(unittest.TestCase):
    def test_artifact_verifier_rejects_unsigned_aab(self):
        import io
        import zipfile
        from app.artifact_verifier import verify_artifact_bytes

        buf = io.BytesIO()
        with zipfile.ZipFile(buf, "w") as zf:
            zf.writestr("base/manifest/AndroidManifest.xml", b"manifest")
            zf.writestr("BundleConfig.pb", b"config")
        result = verify_artifact_bytes(buf.getvalue(), "release_aab", "success", "success")
        self.assertFalse(result["verified"])
        self.assertEqual(result["verification_status"], "VERIFICATION_FAILED")
        self.assertEqual(result["signing_status"], "UNVERIFIED")

    def test_github_state_normalization_never_fakes_success(self):
        from app.github_client import normalize_gh_state
        self.assertEqual(normalize_gh_state("completed", None), "UNKNOWN")
        self.assertEqual(normalize_gh_state(None, None), "UNKNOWN")
        self.assertEqual(normalize_gh_state("queued", None), "QUEUED")
        self.assertEqual(normalize_gh_state("in_progress", None), "IN_PROGRESS")
        self.assertEqual(normalize_gh_state("completed", "failure"), "FAILURE")
        self.assertEqual(normalize_gh_state("completed", "cancelled"), "CANCELLED")
        self.assertEqual(normalize_gh_state("completed", "success"), "SUCCESS")

    def test_artifact_verifier_rejects_unsigned_and_accepts_signed(self):
        import io, zipfile
        from app.artifact_verifier import verify_artifact_bytes

        # Build unsigned APK zip
        buf_unsigned = io.BytesIO()
        with zipfile.ZipFile(buf_unsigned, "w") as zf:
            zf.writestr("AndroidManifest.xml", b"manifest")
        res_fail = verify_artifact_bytes(buf_unsigned.getvalue(), "debug_apk", "success", "success")
        self.assertEqual(res_fail["verification_status"], "VERIFICATION_FAILED")
        self.assertFalse(res_fail["verified"])

        # Build signed APK zip
        buf_signed = io.BytesIO()
        with zipfile.ZipFile(buf_signed, "w") as zf:
            zf.writestr("AndroidManifest.xml", b"manifest")
            zf.writestr("META-INF/CERT.RSA", b"certbytes")
        res_ok = verify_artifact_bytes(buf_signed.getvalue(), "debug_apk", "success", "success")
        self.assertEqual(res_ok["verification_status"], "VERIFIED")
        self.assertTrue(res_ok["verified"])
        self.assertEqual(len(res_ok["sha256"]), 64)

        # Reject if workflow conclusion is failure
        res_wf_fail = verify_artifact_bytes(buf_signed.getvalue(), "debug_apk", "failure", "success")
        self.assertEqual(res_wf_fail["verification_status"], "VERIFICATION_FAILED")


if __name__ == "__main__":
    unittest.main()

class TestGitHubRedirectSecurity(unittest.TestCase):
    def test_cross_origin_redirect_drops_authorization(self):
        from app.github_client import _NoCrossOriginAuthorization
        from urllib.request import Request
        req = Request("https://api.github.com/logs", headers={"Authorization": "Bearer test-secret"})
        redirected = _NoCrossOriginAuthorization().redirect_request(
            req, None, 302, "Found", {}, "https://storage.example.test/logs"
        )
        self.assertIsNone(redirected.get_header("Authorization"))

    def test_http_redirect_is_rejected(self):
        from app.github_client import _NoCrossOriginAuthorization
        from urllib.request import Request
        with self.assertRaises(urllib.error.URLError):
            _NoCrossOriginAuthorization().redirect_request(
                Request("https://api.github.com/logs"), None, 302, "Found", {}, "http://storage.example.test/logs"
            )
