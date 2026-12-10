# Testing and Known Issues

## Automated tests

Run from `backend/` (current suite: 20 tests):

```bash
python -m pip install -r requirements.txt
python -m unittest discover -s tests -v
```

`test_backend.py` covers the legacy backend/security helpers. `test_fastapi_contract.py` covers FastAPI health/auth, Android API route parity, queue CRUD, AI provider CRUD, AI config/test response shape, mocked GitHub workflow dispatch, and HTTPS-only Web-to-APK generation. External GitHub and AI calls are mocked.

## Current verified status

- Backend Python syntax: expected to be checked by `compileall` in local verification.
- Backend unit and FastAPI contract tests: local test suite.
- Android route declarations: all 36 navigation destinations have a matching `NavHost` composable.
- Android API contract: FastAPI routes are tested against the Retrofit method/path list.
- Bottom navigation uses `navigationBarsPadding()` and top/bottom spacing; physical-device inset behavior is not verified.
- Login saves the Render URL only after HTTPS URL validation, a successful `/health` request, and successful authentication.

## Not verified / remaining production work

- No Android Gradle compile or APK/AAB packaging was performed in this environment because Gradle distribution download was unavailable.
- No live Render deployment or live GitHub Actions build was performed.
- No physical Android device test was performed.
- Render Free local SQLite and artifact storage are ephemeral. Durable database and object storage adapters are still required for production.
- Admin customer listing is backend-only; a full role-management/admin UI and secure admin bootstrap flow are not included.
- AI Repair diagnoses logs and safely applies a unique snippet patch to an isolated branch. A human must trigger the rebuild and review the result; a fully autonomous detect → patch → test → rebuild → rescan worker is not implemented.
- Build Queue stores jobs but does not autonomously dispatch queued jobs through a background worker.
- Local imported project files are not automatically pushed to GitHub. Cloud builds operate on the selected repository; Web-to-APK produces a ZIP that must be placed in a compatible GitHub repository before cloud building.
- Admin customer listing is backend-only; secure admin bootstrap and full role-management UI are not included.
- APK security checks do not bypass or disable Google Play Protect.
