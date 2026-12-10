"""Generates a real Android Gradle WebView project from a Website URL or HTML/ZIP bundle."""

import io
import re
import json
import urllib.parse
import zipfile
from typing import Dict, Optional


def _sanitize_package(pkg: str) -> str:
    cleaned = re.sub(r"[^a-zA-Z0-9_.]", "", pkg).lower().strip(".")
    parts = [p for p in cleaned.split(".") if p and p[0].isalpha()]
    if len(parts) < 2:
        return "com.smfta.webapp"
    return ".".join(parts)


def generate_android_webview_project(
    app_name: str,
    package_name: str,
    version_name: str = "1.0.0",
    version_code: int = 1,
    website_url: str = "",
    html_content: Optional[bytes] = None,
    html_zip_bytes: Optional[bytes] = None,
) -> Dict[str, bytes]:
    """Return a mapping of relative_path -> file_bytes for a complete Gradle Android project."""
    pkg = _sanitize_package(package_name)
    safe_app_name = app_name.replace("&", "&amp;").replace("<", "&lt;").replace('"', '\\"').strip() or "SMFTA WebApp"
    pkg_path = pkg.replace(".", "/")

    if website_url:
        load_target = website_url.strip()
        parsed = urllib.parse.urlparse(load_target)
        if parsed.scheme.lower() != "https" or not parsed.hostname or parsed.username or parsed.password:
            raise ValueError("Website URL must be a valid HTTPS URL without embedded credentials.")
    else:
        load_target = "file:///android_asset/index.html"

    files: Dict[str, bytes] = {}

    files["settings.gradle.kts"] = (
        'pluginManagement {\n'
        '    repositories { google(); mavenCentral(); gradlePluginPortal() }\n'
        '}\n'
        'dependencyResolutionManagement {\n'
        '    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)\n'
        '    repositories { google(); mavenCentral() }\n'
        '}\n'
        f'rootProject.name = "{safe_app_name}"\n'
        'include(":app")\n'
    ).encode("utf-8")

    files["build.gradle.kts"] = (
        'plugins {\n'
        '    id("com.android.application") version "8.7.2" apply false\n'
        '    id("org.jetbrains.kotlin.android") version "2.0.21" apply false\n'
        '}\n'
    ).encode("utf-8")

    files["gradle.properties"] = (
        "org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8\n"
        "android.useAndroidX=true\n"
        "kotlin.code.style=official\n"
    ).encode("utf-8")

    files["app/build.gradle.kts"] = (
        'plugins {\n'
        '    id("com.android.application")\n'
        '    id("org.jetbrains.kotlin.android")\n'
        '}\n\n'
        'android {\n'
        f'    namespace = "{pkg}"\n'
        '    compileSdk = 35\n\n'
        '    defaultConfig {\n'
        f'        applicationId = "{pkg}"\n'
        '        minSdk = 24\n'
        '        targetSdk = 35\n'
        f'        versionCode = {max(1, int(version_code))}\n'
        f'        versionName = "{version_name}"\n'
        '    }\n\n'
        '    buildTypes {\n'
        '        release {\n'
        '            isMinifyEnabled = false\n'
        '        }\n'
        '    }\n'
        '    compileOptions {\n'
        '        sourceCompatibility = JavaVersion.VERSION_17\n'
        '        targetCompatibility = JavaVersion.VERSION_17\n'
        '    }\n'
        '    kotlinOptions { jvmTarget = "17" }\n'
        '}\n\n'
        'dependencies {\n'
        '    implementation("androidx.core:core-ktx:1.15.0")\n'
        '    implementation("androidx.appcompat:appcompat:1.7.0")\n'
        '}\n'
    ).encode("utf-8")

    files["app/src/main/AndroidManifest.xml"] = (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<manifest xmlns:android="http://schemas.android.com/apk/res/android">\n'
        '    <uses-permission android:name="android.permission.INTERNET" />\n'
        '    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />\n'
        '    <application\n'
        '        android:allowBackup="true"\n'
        '        android:label="@string/app_name"\n'
        '        android:supportsRtl="true"\n'
        '        android:usesCleartextTraffic="false"\n'
        '        android:theme="@style/Theme.AppCompat.DayNight.NoActionBar">\n'
        '        <activity\n'
        '            android:name=".MainActivity"\n'
        '            android:exported="true">\n'
        '            <intent-filter>\n'
        '                <action android:name="android.intent.action.MAIN" />\n'
        '                <category android:name="android.intent.category.LAUNCHER" />\n'
        '            </intent-filter>\n'
        '        </activity>\n'
        '    </application>\n'
        '</manifest>\n'
    ).encode("utf-8")

    files["app/src/main/res/values/strings.xml"] = (
        f'<resources>\n    <string name="app_name">{safe_app_name}</string>\n</resources>\n'
    ).encode("utf-8")

    files[f"app/src/main/java/{pkg_path}/MainActivity.kt"] = (
        f"package {pkg}\n\n"
        "import android.annotation.SuppressLint\n"
        "import android.os.Bundle\n"
        "import android.webkit.WebView\n"
        "import android.webkit.WebViewClient\n"
        "import androidx.activity.OnBackPressedCallback\n"
        "import androidx.appcompat.app.AppCompatActivity\n\n"
        "class MainActivity : AppCompatActivity() {\n"
        "    private lateinit var webView: WebView\n\n"
        "    @SuppressLint(\"SetJavaScriptEnabled\")\n"
        "    override fun onCreate(savedInstanceState: Bundle?) {\n"
        "        super.onCreate(savedInstanceState)\n"
        "        webView = WebView(this).apply {\n"
        "            settings.javaScriptEnabled = true\n"
        "            settings.domStorageEnabled = true\n"
        f"            settings.allowFileAccess = {str(not bool(website_url)).lower()}\n"
        "            settings.allowContentAccess = false\n"
        "            settings.allowFileAccessFromFileURLs = false\n"
        "            settings.allowUniversalAccessFromFileURLs = false\n"
        "            webViewClient = WebViewClient()\n"
        f"            loadUrl({json.dumps(load_target)})\n"
        "        }\n"
        "        setContentView(webView)\n"
        "        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {\n"
        "            override fun handleOnBackPressed() {\n"
        "                if (webView.canGoBack()) webView.goBack() else finish()\n"
        "            }\n"
        "        })\n"
        "    }\n"
        "}\n"
    ).encode("utf-8")

    if html_zip_bytes:
        with zipfile.ZipFile(io.BytesIO(html_zip_bytes), "r") as zf:
            entries = zf.infolist()
            if len(entries) > 2000:
                raise ValueError("HTML ZIP contains too many entries (maximum 2000).")
            total_uncompressed = 0
            for info in entries:
                if info.is_dir():
                    continue
                norm = info.filename.replace("\\", "/")
                parts = norm.split("/")
                if norm.startswith("/") or any(part in {"", ".", ".."} for part in parts):
                    raise ValueError("HTML ZIP contains an unsafe file path.")
                if (info.external_attr >> 16) & 0o170000 == 0o120000:
                    raise ValueError("HTML ZIP symbolic links are not allowed.")
                total_uncompressed += info.file_size
                if info.file_size > 20 * 1024 * 1024 or total_uncompressed > 100 * 1024 * 1024:
                    raise ValueError("HTML ZIP expands beyond the allowed 100 MB limit.")
                files[f"app/src/main/assets/{norm}"] = zf.read(info.filename)
    elif html_content is not None:
        if len(html_content) > 10 * 1024 * 1024:
            raise ValueError("HTML content exceeds the 10 MB limit.")
        files["app/src/main/assets/index.html"] = html_content

    return files


def package_project_as_zip(project_files: Dict[str, bytes]) -> bytes:
    """Bundle generated Gradle project files into an in-memory ZIP archive."""
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        for rel_path, data in project_files.items():
            zf.writestr(rel_path, data)
    return buf.getvalue()
