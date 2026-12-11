"""Multi-provider AI Fixer proxy for SMFTA Apps Build."""

import json
import urllib.error
import urllib.request
import urllib.parse
from typing import Any, Dict, List

from .security import redact_secrets


class AIProviderError(Exception):
    def __init__(self, status_code: int, message: str):
        super().__init__(redact_secrets(message))
        self.status_code = status_code


# Provider defaults are deliberately server-side too: API clients can send just
# provider and API key. Models can be overridden as providers retire versions.
PROVIDER_DEFAULTS = {
    "gemini": ("https://generativelanguage.googleapis.com/v1beta", "gemini-2.5-flash"),
    "groq": ("https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"),
    "openai": ("https://api.openai.com/v1", "gpt-4o-mini"),
    "anthropic": ("https://api.anthropic.com/v1", "claude-haiku-4-5-20251001"),
    "deepseek": ("https://api.deepseek.com/v1", "deepseek-chat"),
    "mistral": ("https://api.mistral.ai/v1", "mistral-small-latest"),
    "openrouter": ("https://openrouter.ai/api/v1", "openai/gpt-4o-mini"),
}
DEFAULT_ENDPOINTS = {name: config[0] for name, config in PROVIDER_DEFAULTS.items()}


def resolve_configuration(provider: str, endpoint_url: str, model_name: str):
    prov = provider.strip().lower()
    if prov not in PROVIDER_DEFAULTS and prov != "custom":
        raise AIProviderError(400, "Unsupported AI provider.")
    default_endpoint, default_model = PROVIDER_DEFAULTS.get(prov, ("", ""))
    base = (endpoint_url.strip() or default_endpoint).rstrip("/")
    model = model_name.strip() or default_model
    parsed = urllib.parse.urlsplit(base)
    if (parsed.scheme != "https" or not parsed.hostname or parsed.username or parsed.password
            or parsed.query or parsed.fragment):
        raise AIProviderError(400, "A valid HTTPS endpoint URL without credentials or query parameters is required.")
    if not model:
        raise AIProviderError(400, "Model name is required for a custom provider.")
    return prov, base, model


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        # Provider redirects must never carry a key to an unexpected destination.
        raise AIProviderError(502, "AI provider redirected the request; check the endpoint URL.")


def _post_json(url: str, headers: Dict[str, str], payload: Dict[str, Any]) -> Dict[str, Any]:
    req = urllib.request.Request(
        url,
        data=json.dumps(payload).encode("utf-8"),
        headers={"Content-Type": "application/json", **headers},
        method="POST",
    )
    try:
        with urllib.request.build_opener(_NoRedirect()).open(req, timeout=45) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as exc:
        body = exc.read(4096).decode("utf-8", errors="replace")
        # Providers may echo credentials even when a key does not match known patterns.
        for name, value in headers.items():
            if name.lower() in {"authorization", "x-api-key", "x-goog-api-key"}:
                body = body.replace(value, "[REDACTED]")
                if value.lower().startswith("bearer "):
                    body = body.replace(value[7:], "[REDACTED]")
        body = redact_secrets(body)
        if exc.code == 429:
            raise AIProviderError(429, "AI provider rate limit exceeded. Please wait and retry.") from exc
        raise AIProviderError(exc.code, f"AI provider error ({exc.code}): {body}") from exc
    except urllib.error.URLError as exc:
        raise AIProviderError(503, f"Network error reaching AI provider: {exc.reason}") from exc


def _call_provider(provider: str, endpoint_url: str, model_name: str, api_key: str, prompt: str) -> str:
    prov, base, model_name = resolve_configuration(provider, endpoint_url, model_name)

    if prov == "gemini":
        url = f"{base}/models/{urllib.parse.quote(model_name, safe='')}:generateContent"
        resp = _post_json(
            url,
            headers={"x-goog-api-key": api_key},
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
    provider, endpoint_url, model_name = resolve_configuration(provider, endpoint_url, model_name)
    reply = _call_provider(provider, endpoint_url, model_name, api_key, "Reply with OK.")
    if not reply or not reply.strip():
        raise AIProviderError(502, "AI provider returned an empty response.")
    return {"connected": True, "provider": provider, "model": model_name, "sample_reply": redact_secrets(reply.replace(api_key, "[REDACTED]")[:120])}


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
    raw = _call_provider(provider, endpoint_url, model_name, api_key, prompt).replace(api_key, "[REDACTED]")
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
