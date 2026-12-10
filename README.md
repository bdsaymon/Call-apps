# SMFTA Apps Build

SMFTA Apps Build contains an Android client, a FastAPI backend, and a GitHub Actions workflow that performs the actual Gradle build. The Android app does not compile APKs locally; it dispatches a workflow in the selected GitHub repository and tracks its run.

## Repository layout

- `android/` — Kotlin + Jetpack Compose application.
- `backend/` — FastAPI API, SQLite data layer, GitHub integration, AI provider proxy, artifact verification, and tests.
- `.github/workflows/` — Android cloud-build workflow and backend CI.
- `render.yaml` — Render Blueprint configuration (located at repository root so Render can discover it).
- `docs/` — setup, environment variables, and known limitations.

## 1. Upload to GitHub

1. Extract the complete ZIP.
2. Create or open the GitHub repository that will contain this project.
3. Upload the **contents** of the extracted `project/` directory to the repository root. Do not upload only `android/` or only `backend/`.
4. Confirm the repository root contains `android/`, `backend/`, `.github/`, `render.yaml`, and `README.md`.
5. Commit the files to the default branch.

The workflow detects a single Android Gradle root (a directory with `settings.gradle` or `settings.gradle.kts` and an Android manifest). For multiple Android projects, dispatch it manually with the `project_dir` input. The app does not upload local ZIP imports to GitHub: first upload the source to a repository, then select the GitHub project. The supplied Gradle project consumes the `appName`, `packageName`, `versionName`, and `versionCode` Gradle properties; other projects must implement those properties for overrides to take effect.

## 2. Deploy the backend to Render

### Blueprint method

1. Sign in to Render and choose **New → Blueprint**.
2. Connect the GitHub repository containing this project.
3. Render should detect the root `render.yaml`.
4. Review the service name `smfta-apps-build-api` and deploy.
5. Wait until the service reports **Live**.
6. Open `https://YOUR-SERVICE.onrender.com/health`. A working service returns JSON with `"status": "ok"`.

### Manual Web Service method

If creating a Web Service manually, use:

- Repository: the GitHub repository containing this project
- Root Directory: `backend`
- Runtime: Python 3
- Build Command: `pip install -r requirements.txt`
- Start Command: `uvicorn main:app --host 0.0.0.0 --port $PORT`
- Health Check Path: `/health`

Set `SMFTA_MASTER_SECRET` to a long, random, persistent secret in Render Environment. Do not change it after users have stored encrypted GitHub or AI credentials, or those credentials will no longer decrypt.

## 3. Connect the Android app to Render

1. Copy the HTTPS service URL shown by Render, for example `https://smfta-apps-build-api.onrender.com`. Do not add `/health` or an API path.
2. Install and open SMFTA Apps Build.
3. On the Login screen, paste the Render URL into **Backend API URL**.
4. Register or sign in. The app checks `/health` before submitting the authentication request and saves the URL for later sessions.
5. GitHub, Cloud Build, AI, and account features require a successful backend login.

You can change the saved URL later under **Settings → Backend REST API URL**. HTTPS is required.

## 4. GitHub Cloud Build setup

1. In the app, connect GitHub with a Personal Access Token that has the repository and workflow permissions needed to read the repository, create/update the workflow file, dispatch Actions, read run status/artifacts, and cancel runs.
2. Select the repository and branch containing the Android project source. The workflow will detect its Gradle root when there is exactly one.
3. Use the app's workflow setup action, then trigger Debug APK, Release APK, or Release AAB.
4. Monitor build status and logs. Artifacts are not downloadable until the backend verification endpoint accepts them.

### Release signing

Debug APK builds do not need signing secrets. Release APK/AAB builds intentionally fail unless all of these GitHub repository secrets are configured:

- `ANDROID_KEYSTORE_BASE64` — base64-encoded JKS/keystore file
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

Keep the keystore and passwords private. Never commit them to the repository or place them in the Android app.

## 5. Android build requirements

- JDK 17
- Android SDK Platform 35 and Build Tools 35.0.0
- Gradle 8.9

Open `android/` in Android Studio, or use the included `gradlew` launcher. The launcher uses an installed Gradle 8.9 executable when available; otherwise it downloads Gradle 8.9. GitHub Actions installs Gradle and Android SDK before building.

## Important hosting limitations

The included Render Blueprint uses the Free Web Service plan. Render Free services can sleep when idle, so the first request may be delayed. Their local filesystem is ephemeral: the SQLite database, uploaded project ZIPs, and verified artifacts stored on the service filesystem are **not durable across all redeploys/restarts**. This setup is suitable for initial integration testing only. Before production, migrate the database to a durable managed database and store artifacts in durable object storage, then update the backend storage adapters. Do not treat the current local SQLite/filesystem storage as production-persistent.

The Website-to-APK feature generates and downloads a standalone Gradle project ZIP. Upload its source to a GitHub repository before using the cloud-build workflow; local imports are not uploaded automatically. GitHub Actions re-downloads APK artifacts and checks their SHA-256 and signature. This does not replace an on-device app download and navigation test. Unit/contract tests use mocks for external GitHub and AI calls.

## Tests

From `backend/`:

```bash
python -m pip install -r requirements.txt
python -m unittest discover -s tests -v
```

The FastAPI contract tests exercise the API paths used by the Android Retrofit client. GitHub and AI external calls are mocked in those tests; live provider connectivity is not implied.
