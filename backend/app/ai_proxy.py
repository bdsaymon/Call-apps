"""Multi-provider AI Fixer proxy for SMFTA Apps Build."""

import json
import urllib.error
import urllib.request
from typing import Any, Dict, List

from .security import redact_secrets


class AIProviderError(Exception):
    def __init__(self, status_code: int, message: str):
        super().__init__(redact_secrets(message))
        self.status_code = status_code


DEFAULT_ENDPOINTS = {
    "gemini": "https://generativelanguage.googleapis.com/v1beta",
    "openai": "https://api.openai.com/v1",
    "anthropic": "https://api.anthropic.com/v1",
}


def _post_json(url: str, headers: Dict[str, str], payload: Dict[str, Any]) -> Dict[str, Any]:
    req = urllib.request.Request(
        url,
        data=json.dumps(payload).encode("utf-8"),
        headers={"Content-Type": "application/json", **headers},
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=45) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as exc:
        body = redact_secrets(exc.read().decode("utf-8", errors="replace"))
        if exc.code == 429:
            raise AIProviderError(429, "AI provider rate limit exceeded. Please wait and retry.") from exc
        raise AIProviderError(exc.code, f"AI provider error ({exc.code}): {body}") from exc
    except urllib.error.URLError as exc:
        raise AIProviderError(503, f"Network error reaching AI provider: {exc.reason}") from exc


def _call_provider(provider: str, endpoint_url: str, model_name: str, api_key: str, prompt: str) -> str:
    prov = provider.lower().strip()
    base = (endpoint_url or DEFAULT_ENDPOINTS.get(prov, "")).rstrip("/")
    if not base:
        raise AIProviderError(400, f"Endpoint URL is required for provider '{provider}'.")

    if prov == "gemini":
        url = f"{base}/models/{model_name}:generateContent?key={api_key}"
        resp = _post_json(
            url,
            headers={},
            payload={"contents": [{"parts": [{"text": prompt}]}]},
        )
        candidates = resp.get("candidates", [])
        if not candidates:
            raise AIProviderError(502, "Gemini returned no candidates.")
        parts = candidates[0].get("content", {}).get("parts", [])
        return "".join(p.get("text", "") for p in parts)

    if prov == "anthropic":
        url = f"{base}/messages"
        resp = _post_json(
            url,
            headers={"x-api-key": api_key, "anthropic-version": "2023-06-01"},
            payload={
                "model": model_name,
                "max_tokens": 2048,
                "messages": [{"role": "user", "content": prompt}],
            },
        )
        content = resp.get("content", [])
        return "".join(c.get("text", "") for c in content if c.get("type") == "text")

    # OpenAI or custom OpenAI-compatible endpoint
    url = base if base.endswith("/chat/completions") else f"{base}/chat/completions"
    resp = _post_json(
        url,
        headers={"Authorization": f"Bearer {api_key}"},
        payload={
            "model": model_name,
            "messages": [
                {"role": "system", "content": "You are an expert Android Gradle & Kotlin build engineer."},
                {"role": "user", "content": prompt},
            ],
            "temperature": 0.2,
        },
    )
    choices = resp.get("choices", [])
    if not choices:
        raise AIProviderError(502, "AI provider returned no choices.")
    return choices[0].get("message", {}).get("content", "")


def test_connection(provider: str, endpoint_url: str, model_name: str, api_key: str) -> Dict[str, Any]:
    if not api_key:
        raise AIProviderError(400, "API key is required.")
    reply = _call_provider(provider, endpoint_url, model_name, api_key, "Reply with OK.")
    return {"connected": True, "provider": provider, "model": model_name, "sample_reply": redact_secrets(reply[:120])}


def analyze_build_error(
    provider: str,
    endpoint_url: str,
    model_name: str,
    api_key: str,
    build_logs: str,
    source_files: List[Dict[str, str]],
) -> Dict[str, Any]:
    safe_logs = redact_secrets(build_logs)[-8000:]
    files_context = "\n\n".join(
        f"--- FILE: {f.get('path', 'unknown')} ---\n{redact_secrets(f.get('content', ''))[:4000]}"
        for f in source_files[:5]
    )
    prompt = (
        "Analyze the following Android Gradle build error and source snippets. "
        "Respond ONLY in valid JSON with keys: "
        '"diagnosis" (string), "root_cause" (string), "suggested_fixes" '
        '(array of {"file_path": string, "original_snippet": string, "fixed_snippet": string, "explanation": string}).\n\n'
        f"BUILD LOGS:\n{safe_logs}\n\nSOURCE CONTEXT:\n{files_context}"
    )
    raw = _call_provider(provider, endpoint_url, model_name, api_key, prompt)
    cleaned = raw.strip()
    if cleaned.startswith("```"):
        cleaned = cleaned.split("\n", 1)[-1].rsplit("```", 1)[0].strip()
    try:
        parsed = json.loads(cleaned)
        return {
            "diagnosis": redact_secrets(str(parsed.get("diagnosis", ""))),
            "root_cause": redact_secrets(str(parsed.get("root_cause", ""))),
            "suggested_fixes": parsed.get("suggested_fixes", []),
        }
    except Exception:
        return {
            "diagnosis": redact_secrets(raw),
            "root_cause": "Unstructured AI response; review diagnosis.",
            "suggested_fixes": [],
        }
