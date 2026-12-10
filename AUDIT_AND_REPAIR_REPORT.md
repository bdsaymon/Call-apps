# SMFTA Apps Build — Final Source Update Report

**Source:** `SMFTA_Apps_Build_Project_UPDATED.zip` supplied in this conversation.
**Package revision:** 1.1.0 / versionCode 2.
**Result:** Backend API coverage and several Android workflow/security gaps were repaired. This is an updated source package, not a claim of production readiness.

## Changes made

### Android navigation and UI
- Confirmed all 36 declared navigation destinations have matching `NavHost` composables.
- Added direct dashboard and Import screen entry points for Website to APK and APK Tools; these two screens previously had no direct navigation link.
- Kept the five-item bottom navigation and existing visual style. Bottom bar continues to apply `navigationBarsPadding()` plus top/bottom spacing.
- Changed bottom-tab navigation to preserve top-level state and avoid stacking duplicate tab destinations.
- Changed dashboard wording so a saved backend URL is not falsely presented as proof that the server is live.
- Login now validates the HTTPS Render URL, checks `/health`, then authenticates and saves the URL in the same coroutine; this removes a race where login could run before the URL was saved.
- Increased network read timeout to tolerate Render Free cold starts.

### Android build and artifact handling
- Added Gradle properties for app name, package name/application ID, version name, and version code; GitHub Actions inputs now reach the supplied Android build project.
- Removed the duplicate static `app_name` resource so Gradle can generate the configured app label.
- GitHub Actions now sets up Android SDK Platform 35 / Build Tools 35.0.0.
- Release APK/AAB builds stop if keystore or signing secrets are missing; no silent unsigned release build.
- Workflow inputs are passed through environment variables instead of direct shell interpolation.
- APK download now writes to app-specific Downloads storage, sanitizes the filename, verifies SHA-256 before finalizing, and removes incomplete temporary downloads.
- FileProvider exposes only the app-specific Downloads path needed for installer handoff.
- Expected package name is now sent with build requests so backend artifact verification can check it.

### Backend and API contract
- Implemented FastAPI routes consumed by the Android Retrofit client: build trigger/status/cancel/logs/artifacts/verification, AI config/test/analyze, AI provider CRUD/test, queue CRUD, Web-to-APK generation/download, and project download.
- Added GitHub workflow-run discovery when dispatch returns before GitHub assigns a run ID.
- Added status/log refresh from GitHub Actions; unknown or missing GitHub states are not converted into success.
- GitHub workflow setup now reads the canonical workflow from the repository root rather than silently writing an outdated embedded workflow.
- Added safe AI patch application: fetch full GitHub file, replace exactly one matching original snippet, then commit the complete updated file to an isolated branch. Zero or multiple matches are rejected.
- Added user-owned project archive download with path containment checks.
- Added SQLite connection close/rollback handling to avoid leaking per-request connections.
- Diagnostics warn that Render Free local DB and artifact storage are ephemeral.

### Security and validation
- Cleartext HTTP remains disabled in the main Android app.
- Website-to-APK generation accepts HTTPS URLs only.
- Generated WebView apps disable cleartext traffic and restrict file/content access for remote sites.
- WebView ZIP input rejects unsafe paths, symbolic links, excessive entries, and excessive uncompressed content.
- AAB verification now rejects unsigned bundles rather than marking them verified.
- Added `.gitignore` rules for keystores, `.env`, local DBs, runtime data, Gradle output, and Python cache.
- Hardened Android ZIP import against path traversal, excessive entry counts, and ZIP expansion beyond 100 MB.
- Generated Web-to-APK archives are downloaded and safely extracted into app-private storage so local Branding Studio edits can target the generated project.

## Automated verification performed

From `backend/`:

```bash
python -m compileall -q app main.py tests
python -m unittest discover -s tests -v
```

**Result: 20 tests passed.** Coverage includes legacy backend/security helpers, FastAPI route parity, auth, queue CRUD, AI provider CRUD, AI configuration response shape, mocked GitHub workflow dispatch/status/log refresh, safe exact-snippet patching, Web-to-APK HTTPS enforcement, ZIP path safety, and generated project archive download. GitHub and AI provider network calls are mocked in tests.

Static source checks also confirmed:
- 36/36 Android navigation destinations have matching composables.
- 33/33 Retrofit API methods have matching FastAPI routes.
- Android Manifest and FileProvider XML parse successfully.
- ZIP archive integrity passes.

## Still not complete / not verified

1. **Android compile and APK/AAB packaging were not run.** The environment could not download Gradle 8.9 because network DNS access to `services.gradle.org` was unavailable. Kotlin source syntax was inspected, but that is not a substitute for Gradle compilation.
2. **No live Render deployment** or live `/health` request was performed.
3. **No live GitHub Actions build** was dispatched against a real user repository.
4. **No physical Android device test** was performed for gesture navigation, screen layout, downloads, installer flow, or `FLAG_SECURE`.
5. **Render Free storage is ephemeral.** SQLite, generated project ZIPs, and verified artifacts on local disk can be lost on redeploy/restart. Durable PostgreSQL and object storage adapters are not implemented. The Free Render blueprint is for integration/demo use only.
6. **Build Queue is persistent data, not a background worker.** It stores and lists queued jobs but does not autonomously dispatch every queued item.
7. **AI Repair is supervised, not fully autonomous.** It diagnoses logs and prepares snippet patches; safe patch application commits to a separate branch. A human must trigger a rebuild and review verification. No autonomous loop claims tests passed before a real rebuild.
8. **Admin management is incomplete.** Backend customer listing is admin-protected, but there is no secure admin bootstrap flow or full Android admin role-management UI.
9. **Local imported project files are not automatically pushed to GitHub.** Cloud builds operate on the selected GitHub repository. Website-to-APK returns a generated ZIP; upload its contents into a compatible repository (`android/` project layout) before triggering GitHub Actions.

## Status vocabulary

- **Code Written:** source implementation exists.
- **Backend Tests:** 20 local automated tests passed.
- **Android Compiles:** NOT VERIFIED in this environment.
- **APK/AAB Built:** NOT TESTED.
- **Works on Device:** NOT TESTED.
- **Production Ready:** NO — durable storage and live/device verification remain.
