package com.smfta.appsbuild.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.smfta.appsbuild.ui.theme.*
import com.smfta.appsbuild.ui.viewmodel.MainViewModel

@Composable
fun ImportProjectScreen(onBack: () -> Unit, onNavigate: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxSize().background(GraphiteBlack)) {
        SmftaTopBar("Import Project", "Choose source format", onBack = onBack)
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ImportOptionCard("ZIP Archive", "Android Studio / Gradle project or HTML bundle (.zip)", Icons.Default.FolderZip, NeonOrange) {
                    onNavigate("import_zip")
                }
            }
            item {
                ImportOptionCard("HTML Project", "Single HTML file or web bundle for Live Preview (.html)", Icons.Default.Html, EmeraldGreen) {
                    onNavigate("import_html")
                }
            }
            item {
                ImportOptionCard("APK Package", "Inspect manifest, permissions & certificates (.apk)", Icons.Default.Android, CyanBlue) {
                    onNavigate("import_apk")
                }
            }
            item {
                ImportOptionCard("AAB Bundle", "Inspect Android App Bundle structure (.aab)", Icons.Default.Inventory2, ElectricPurple) {
                    onNavigate("import_aab")
                }
            }
            item {
                ImportOptionCard("GitHub Repository", "Import public or private repository directly from GitHub", Icons.Default.Code, NeonOrange) {
                    onNavigate("repo_browser")
                }
            }
            item {
                ImportOptionCard("Website to APK", "Generate a downloadable Android WebView Gradle project from an HTTPS website", Icons.Default.Language, EmeraldGreen) {
                    onNavigate("website_to_apk")
                }
            }
        }
    }
}

@Composable
private fun ImportOptionCard(title: String, desc: String, icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color, onClick: () -> Unit) {
    GlassCard(accentColor = color, onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(30.dp))
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(desc, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
fun ZipImportScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    SingleFormatImportScreen(
        vm = vm,
        title = "ZIP Import",
        subtitle = "Extracts & detects Gradle or HTML projects",
        expectedExt = "zip",
        mimeTypes = arrayOf("application/zip", "application/x-zip-compressed", "*/*"),
        accent = NeonOrange,
        note = "Select a .zip archive (max 50 MB). SMFTA validates PK headers, prevents path traversal, and detects build.gradle / index.html.",
        onBack = onBack,
        onNext = { onNavigate("build_config") }
    )
}

@Composable
fun HtmlImportScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    SingleFormatImportScreen(
        vm = vm,
        title = "HTML Import",
        subtitle = "Import .html for Live Preview",
        expectedExt = "html",
        mimeTypes = arrayOf("text/html", "*/*"),
        accent = EmeraldGreen,
        note = "HTML projects are rendered in an isolated WebView inside Live Preview. Note: HTML preview is not a compiled Android APK.",
        onBack = onBack,
        onNext = { onNavigate("live_preview") }
    )
}

@Composable
fun ApkImportScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    SingleFormatImportScreen(
        vm = vm,
        title = "APK Import",
        subtitle = "Binary package inspection",
        expectedExt = "apk",
        mimeTypes = arrayOf("application/vnd.android.package-archive", "*/*"),
        accent = CyanBlue,
        note = "Important: APK files are compiled binaries, not source projects. Importing an APK does not recover original Kotlin/Java source code.",
        onBack = onBack,
        onNext = { onNavigate("apk_inspector") }
    )
}

@Composable
fun AabImportScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    SingleFormatImportScreen(
        vm = vm,
        title = "AAB Import",
        subtitle = "Android App Bundle inspection",
        expectedExt = "aab",
        mimeTypes = arrayOf("*/*"),
        accent = ElectricPurple,
        note = "Important: AAB files are compiled distribution bundles, not source projects. Use APK Inspector to examine bundle modules and metadata.",
        onBack = onBack,
        onNext = { onNavigate("apk_inspector") }
    )
}

@Composable
private fun SingleFormatImportScreen(
    vm: MainViewModel,
    title: String,
    subtitle: String,
    expectedExt: String,
    mimeTypes: Array<String>,
    accent: Color,
    note: String,
    onBack: () -> Unit,
    onNext: () -> Unit
) {
    val ui by vm.ui.collectAsState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            vm.importFile(uri, expectedExt)
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(GraphiteBlack)) {
        SmftaTopBar(title, subtitle, onBack = onBack)
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            GlassCard(accentColor = accent, modifier = Modifier.fillMaxWidth()) {
                Text(note, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(14.dp))
                GradientButton(
                    text = if (ui.isBusy) "Importing..." else "Select .$expectedExt File",
                    icon = Icons.Default.FileOpen,
                    enabled = !ui.isBusy,
                    accentStart = accent,
                    accentEnd = accent,
                    onClick = { picker.launch(mimeTypes) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (ui.errorMessage.isNotBlank()) {
                GlassCard(accentColor = CrimsonError, modifier = Modifier.fillMaxWidth()) {
                    Text(ui.errorMessage, color = CrimsonError)
                }
            }
            if (ui.statusMessage.isNotBlank()) {
                GlassCard(accentColor = EmeraldGreen, modifier = Modifier.fillMaxWidth()) {
                    Text(ui.statusMessage, color = EmeraldGreen)
                    Spacer(Modifier.height(10.dp))
                    GradientButton(text = "Open Next Step", onClick = onNext, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
fun WebsiteToApkScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val ui by vm.ui.collectAsState()
    var websiteUrl by remember { mutableStateOf("https://") }
    var appName by remember { mutableStateOf("My Web App") }
    var packageName by remember { mutableStateOf("com.smfta.webapp") }

    Column(modifier = Modifier.fillMaxSize().background(GraphiteBlack)) {
        SmftaTopBar("Website to APK", "Generate Android Gradle WebView Project", onBack = onBack)
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            NeonGlowCard(glowColor = EmeraldGreen, modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = websiteUrl,
                    onValueChange = { websiteUrl = it },
                    label = { Text("Website URL (https://...)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = appName,
                    onValueChange = { appName = it },
                    label = { Text("App Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = packageName,
                    onValueChange = { packageName = it },
                    label = { Text("Package Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (ui.errorMessage.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(ui.errorMessage, color = CrimsonError)
                }
                if (ui.statusMessage.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(ui.statusMessage, color = EmeraldGreen)
                }
                Spacer(Modifier.height(14.dp))
                GradientButton(
                    text = if (ui.isBusy) "Generating Gradle Project..." else "Generate Android Project",
                    icon = Icons.Default.Language,
                    enabled = !ui.isBusy && websiteUrl.isNotBlank() && appName.isNotBlank(),
                    accentStart = EmeraldGreen,
                    accentEnd = CyanBlue,
                    onClick = { vm.convertWebToApk(appName, packageName, websiteUrl) { onNavigate("build_config") } },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            OutlinedButton(onClick = { onNavigate("import_html") }, modifier = Modifier.fillMaxWidth()) {
                Text("Or Import Local index.html / HTML ZIP", color = TextPrimary)
            }
        }
    }
}
