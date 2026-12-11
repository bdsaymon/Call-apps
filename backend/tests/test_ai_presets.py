"""Provider routing and credential-safety checks; no real provider calls are made."""
import io
import json
import unittest
import urllib.error
from unittest.mock import MagicMock, patch

from app import ai_proxy


class TestAiPresets(unittest.TestCase):
    def test_openai_compatible_presets_use_correct_endpoint_and_model(self):
        for name in ("groq", "openai", "deepseek", "mistral", "openrouter"):
            with self.subTest(provider=name), patch("app.ai_proxy._post_json", return_value={"choices": [{"message": {"content": "OK"}}]}) as post:
                result = ai_proxy.test_connection(name, "", "", "test-key")
                endpoint, model = ai_proxy.PROVIDER_DEFAULTS[name]
                self.assertEqual(post.call_args.args[0], endpoint + "/chat/completions")
                self.assertEqual(post.call_args.kwargs["headers"]["Authorization"], "Bearer test-key")
                self.assertEqual(post.call_args.kwargs["payload"]["model"], model)
                self.assertEqual(result["model"], model)

    def test_gemini_uses_header_not_query_and_anthropic_format(self):
        with patch("app.ai_proxy._post_json", return_value={"candidates": [{"content": {"parts": [{"text": "OK"}]}}]}) as post:
            ai_proxy.test_connection("gemini", "", "", "test-key")
            self.assertNotIn("test-key", post.call_args.args[0])
            self.assertEqual(post.call_args.kwargs["headers"]["x-goog-api-key"], "test-key")
        with patch("app.ai_proxy._post_json", return_value={"content": [{"type": "text", "text": "OK"}]}) as post:
            ai_proxy.test_connection("anthropic", "", "", "test-key")
            self.assertEqual(post.call_args.args[0], "https://api.anthropic.com/v1/messages")
            self.assertEqual(post.call_args.kwargs["headers"]["x-api-key"], "test-key")
            self.assertEqual(post.call_args.kwargs["payload"]["model"], ai_proxy.PROVIDER_DEFAULTS["anthropic"][1])

    def test_custom_requires_https_endpoint_and_model(self):
        for endpoint, model in (("http://example.com/v1", "m"), ("", "m"), ("https://example.com/v1", ""), ("https://example.com/v1?key=x", "m")):
            with self.subTest(endpoint=endpoint, model=model), self.assertRaises(ai_proxy.AIProviderError):
                ai_proxy.resolve_configuration("custom", endpoint, model)
        self.assertEqual(ai_proxy.resolve_configuration("custom", "https://example.com/v1", "m"), ("custom", "https://example.com/v1", "m"))

    def test_provider_error_does_not_echo_api_key(self):
        secret = "odd-secret-not-matching-redaction-pattern"
        err = urllib.error.HTTPError("https://example.com", 401, "Unauthorized", {}, io.BytesIO(json.dumps({"error": secret}).encode()))
        opener = MagicMock()
        opener.open.side_effect = err
        with patch("app.ai_proxy.urllib.request.build_opener", return_value=opener), self.assertRaises(ai_proxy.AIProviderError) as caught:
            ai_proxy._post_json("https://example.com", {"Authorization": f"Bearer {secret}"}, {})
        self.assertNotIn(secret, str(caught.exception))

    def test_redirect_does_not_forward_api_key(self):
        with self.assertRaises(ai_proxy.AIProviderError):
            ai_proxy._NoRedirect().redirect_request(None, None, 302, "", {}, "https://example.com")

    def test_sample_response_does_not_echo_api_key(self):
        with patch("app.ai_proxy._call_provider", return_value="key is test-secret"):
            result = ai_proxy.test_connection("groq", "", "", "test-secret")
        self.assertNotIn("test-secret", result["sample_reply"])
