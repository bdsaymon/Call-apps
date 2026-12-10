# Environment Variables

| Variable | Required | Purpose |
|---|---:|---|
| `SMFTA_HOST` | No | Bind address; Render Blueprint sets `0.0.0.0`. |
| `SMFTA_PORT` | No | Local server port; Render injects `$PORT`. |
| `SMFTA_MASTER_SECRET` | Yes for credential storage | Stable secret used to derive encryption keys for stored GitHub PATs and AI API keys. Set in Render Environment and do not rotate without re-encrypting stored values. |
| `SMFTA_DB_PATH` | Optional | SQLite file path. Default is under `backend/data/`. |
| `GITHUB_CLIENT_ID` | Optional | GitHub OAuth client ID; current app PAT flow does not require it. |
| `GITHUB_CLIENT_SECRET` | Optional | GitHub OAuth client secret. |
| `SMFTA_MAX_UPLOAD_BYTES` | No | Maximum accepted project upload size; default 50 MiB. |
| `SMFTA_TOKEN_TTL_SECONDS` | No | Backend session lifetime; default seven days. |

## Storage warning

Render Free uses an ephemeral filesystem. SQLite, generated Web-to-APK ZIP files, and verified APK/AAB files written to local disk can be lost after a redeploy/restart. The current version does not yet implement a managed PostgreSQL or object-storage adapter. Treat Free deployment as an integration/demo environment, not durable production hosting.
