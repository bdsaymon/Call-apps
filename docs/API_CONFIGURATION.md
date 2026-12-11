# API Configuration Documentation

Base URL: `http://127.0.0.1:8000` (or your HTTPS deployment URL)

## Endpoints

### Health & Quota
- `GET /health` — Service health check.
- `GET /api/quota` — Zero-cost tier limits (`github_actions_free_minutes`, `max_upload_mb`, `paid_services_enabled: false`).

### Authentication
- `POST /api/auth/register` — `{ email, display_name, password }` -> `{ user, access_token }`
- `POST /api/auth/login` — `{ email, password }` -> `{ user, access_token }`
- `POST /api/auth/logout` — Revokes current Bearer session token.
- `GET /api/auth/me` — Returns current authenticated user.

### GitHub Integration (Bearer Auth Required)
- `POST /api/github/connect` — `{ token, auth_type }` (validates against `api.github.com/user`, stores encrypted).
- `POST /api/github/oauth/exchange` — `{ code, redirect_uri }` (exchanges OAuth code when client credentials are set).
- `GET /api/github/status` — Returns connection status & username (never returns token).
- `DELETE /api/github/disconnect` — Removes stored GitHub token.
- `GET /api/github/repos` — Lists public & private repositories.
- `GET /api/github/repos/{owner}/{repo}/branches` — Lists branches.
- `POST /api/github/workflow/setup` — Commits `.github/workflows/smfta-android-build.yml` to target repo/branch.

### Projects & Builds (Bearer Auth Required)
- `POST /api/projects/upload` — `{ filename, content_base64, source_type, package_name }` (validates extension, PK magic bytes, 50 MB cap).
- `GET /api/projects` — Lists uploaded projects.
- `POST /api/builds/trigger` — `{ project_id, project_name, github_repo, github_branch, build_type }`
- `GET /api/builds` — Lists build jobs.
- `GET /api/builds/{id}` — Syncs & returns build job status.
- `POST /api/builds/{id}/cancel` — Cancels GitHub Actions run.
- `GET /api/builds/{id}/logs` — Returns redacted job/step logs.
- `GET /api/builds/{id}/artifacts` — Syncs & lists GitHub Actions artifacts.

### AI Fixer Proxy (Bearer Auth Required)
- `POST /api/ai/config` — `{ provider, endpoint_url, model_name, api_key }`
- `GET /api/ai/config` — Returns configured provider/model (never returns `api_key`).
- `POST /api/ai/test` — Tests live AI provider connectivity.
- `POST /api/ai/analyze` — `{ build_logs, source_files }` -> `{ diagnosis, root_cause, suggested_fixes }`

## AI provider quick setup

In **AI Fixer → AI Provider Settings**, select Gemini, Groq, OpenAI, Anthropic,
DeepSeek, Mistral or OpenRouter, paste that provider's API key, then choose
**Save & Test Connection**. The endpoint and default model are selected for you;
**Advanced settings** lets you change the model or endpoint. Custom providers
must provide an HTTPS OpenAI-compatible endpoint and model. Testing makes a real
provider request and may use quota or incur charges. A failed test leaves the
previous configuration unchanged. Model availability, region, billing and API
key permissions depend on each provider; a saved preset cannot guarantee access.

AI calls go through the existing backend. Keys are encrypted in its database and
are not returned in API responses. Use HTTPS and keep `SMFTA_MASTER_SECRET`
stable. On Render's ephemeral filesystem, stored configuration may be lost after
restart or redeployment unless persistent storage is configured.

For API clients, `POST /api/ai/test` and `POST /api/ai/config` accept e.g.
`{"provider":"groq","api_key":"YOUR_KEY"}` and fill the preset model and
endpoint when omitted. Test first, then save; `POST /api/ai/analyze` uses the
saved active provider. Never commit a real key or include it in a URL. A test
with an empty key uses the saved provider and endpoint, not caller overrides.
