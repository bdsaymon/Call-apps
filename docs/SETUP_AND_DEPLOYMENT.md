# Setup and Deployment

## GitHub repository upload
Upload the complete extracted project contents to the GitHub repository root. The root must contain `android/`, `backend/`, `.github/workflows/`, `render.yaml`, and `README.md`. Do not upload only the Android directory.

## Render deployment
Use **New → Blueprint** and connect the repository. Render discovers the root-level `render.yaml`. The configured service uses `backend/` as its root directory, installs `requirements.txt`, runs `uvicorn main:app --host 0.0.0.0 --port $PORT`, and checks `/health`.

Manual alternative: create a Python Web Service with Root Directory `backend`, Build Command `pip install -r requirements.txt`, Start Command `uvicorn main:app --host 0.0.0.0 --port $PORT`, and Health Check Path `/health`.

Set `SMFTA_MASTER_SECRET` to a long random secret and keep it unchanged. `GITHUB_CLIENT_ID` and `GITHUB_CLIENT_SECRET` are optional and are only needed for OAuth flows; the current Android GitHub connection screen uses a PAT.

## Android login
Copy the Render HTTPS service URL only, such as `https://your-service.onrender.com`. Paste it into **Backend API URL** on the app Login screen. Do not append `/health`, `/api`, or a trailing endpoint. The app saves the URL after a successful health check and authentication.

## Render Free limitations
The Free service can spin down while idle and has ephemeral local storage. The included SQLite database and local artifact uploads are not production-persistent. Before real customer use, configure a durable database and object storage; the current code does not yet include a PostgreSQL or S3-compatible storage adapter.

## Release signing
Create GitHub Actions repository secrets `ANDROID_KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD`. Release APK/AAB workflow runs stop with a clear error if signing material is missing. Debug APK does not require these secrets.

## Website-to-APK output
The generated WebView Gradle project is downloaded and extracted into app-private storage. To cloud-build it with the supplied workflow, copy the generated Gradle project files into the `android/` directory of a GitHub repository, then select that repository in the app. The generated files are not automatically pushed to GitHub.
