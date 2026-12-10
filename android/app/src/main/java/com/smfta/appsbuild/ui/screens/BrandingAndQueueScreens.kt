package com.smfta.appsbuild.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smfta.appsbuild.ui.theme.*
import com.smfta.appsbuild.ui.viewmodel.MainViewModel

@Composable
fun AppBrandingStudioScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val ui by vm.ui.collectAsState()
    val cfg = ui.brandingConfig
    val iconPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.pickBrandingIcon(uri)
    }
    val splashPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.pickSplashLogo(uri)
    }

    Column(modifier = Modifier.fillMaxSize().background(GraphiteBlack)) {
        SmftaTopBar("APP BRANDING STUDIO", "Identity, Icon & Splash Editor", onBack = onBack)
        LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                NeonGlowCard(glowColor = NeonOrange, modifier = Modifier.fillMaxWidth()) {
                    Text("A. Application Identity", style = MaterialTheme.typography.titleMedium, color = NeonOrange)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = cfg.appName,
                        onValueChange = { vm.updateBrandingConfig(cfg.copy(appName = it)) },
                        label = { Text("Application Display Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = cfg.packageName,
                        onValueChange = { vm.updateBrandingConfig(cfg.copy(packageName = it)) },
                        label = { Text("Package / Application ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = cfg.versionName,
                            onValueChange = { vm.updateBrandingConfig(cfg.copy(versionName = it)) },
                            label = { Text("Version Name") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = cfg.versionCode.toString(),
                            onValueChange = { vm.updateBrandingConfig(cfg.copy(versionCode = it.toIntOrNull() ?: 1)) },
                            label = { Text("Version Code") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = cfg.description,
                        onValueChange = { vm.updateBrandingConfig(cfg.copy(description = it)) },
                        label = { Text("App Description") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            item {
                NeonGlowCard(glowColor = CyanBlue, modifier = Modifier.fillMaxWidth()) {
                    Text("B. App Icon Studio (PNG / WEBP)", style = MaterialTheme.typography.titleMedium, color = CyanBlue)
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(CardDark)
                                .border(1.dp, CyanBlue.copy(alpha = 0.5f), RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            val bmp = ui.iconPreviewBitmap
                            if (bmp != null) {
                                Image(bmp.asImageBitmap(), contentDescription = "Icon Preview", modifier = Modifier.fillMaxSize())
                            } else {
                                Icon(Icons.Default.Android, contentDescription = null, tint = CyanBlue, modifier = Modifier.size(32.dp))
                            }
                        }
                        GradientButton(
                            text = "Upload Icon from Gallery",
                            icon = Icons.Default.Image,
                            accentStart = CyanBlue,
                            accentEnd = ElectricPurple,
                            onClick = { iconPicker.launch(arrayOf("image/png", "image/webp")) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Generates adaptive foreground/background & mdpi–xxxhdpi launcher icons.", fontSize = 11.sp, color = TextSecondary)
                }
            }

            item {
                NeonGlowCard(glowColor = ElectricPurple, modifier = Modifier.fillMaxWidth()) {
                    Text("C. Splash Screen Editor", style = MaterialTheme.typography.titleMedium, color = ElectricPurple)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = cfg.splashBgHex,
                        onValueChange = { vm.updateBrandingConfig(cfg.copy(splashBgHex = it)) },
                        label = { Text("Background Color Hex (e.g. #0B0D12)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = cfg.splashBrandingText,
                        onValueChange = { vm.updateBrandingConfig(cfg.copy(splashBrandingText = it)) },
                        label = { Text("Splash Branding Text") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { splashPicker.launch(arrayOf("image/png", "image/webp")) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Upload Splash Logo (PNG / WEBP)", color = TextPrimary)
                    }
                }
            }

            item {
                val parsedBg = runCatching { Color(android.graphics.Color.parseColor(cfg.splashBgHex)) }.getOrDefault(GraphiteBlack)
                NeonGlowCard(glowColor = EmeraldGreen, modifier = Modifier.fillMaxWidth()) {
                    Text("D. Live Branding Preview", style = MaterialTheme.typography.titleMedium, color = EmeraldGreen)
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(130.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(parsedBg)
                            .border(1.dp, BorderSubtle, RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            val splashBmp = ui.splashPreviewBitmap ?: ui.iconPreviewBitmap
                            if (splashBmp != null) {
                                Image(splashBmp.asImageBitmap(), contentDescription = null, modifier = Modifier.size(48.dp))
                                Spacer(Modifier.height(6.dp))
                            }
                            Text(cfg.appName, fontWeight = FontWeight.Bold, color = TextPrimary, fontSize = 15.sp)
                            Text(cfg.packageName, color = TextSecondary, fontSize = 11.sp)
                            Text(cfg.splashBrandingText, color = NeonOrange, fontSize = 10.sp)
                        }
                    }
                    if (ui.errorMessage.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(ui.errorMessage, color = CrimsonError, fontSize = 12.sp)
                    }
                    if (ui.statusMessage.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(ui.statusMessage, color = EmeraldGreen, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GradientButton(
                            text = "Apply to Project",
                            onClick = { vm.applyBrandingToSelectedProject() },
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = { onNavigate("build_apk") },
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text("Build Studio", color = TextPrimary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BuildQueueScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val ui by vm.ui.collectAsState()
    LaunchedEffect(Unit) { vm.loadQueue() }

    Column(modifier = Modifier.fillMaxSize().background(GraphiteBlack)) {
        SmftaTopBar("Build Queue", "${ui.buildQueue.size} Pending • Manual Dispatch", onBack = onBack) {
            IconButton(onClick = { vm.enqueueCurrentBuild() }) {
                Icon(Icons.Default.Add, contentDescription = "Enqueue Current", tint = NeonOrange)
            }
        }
        LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (ui.buildQueue.isEmpty()) {
                item {
                    NeonGlowCard(glowColor = CyanBlue, modifier = Modifier.fillMaxWidth()) {
                        Text("Build Queue is empty. Tap + to queue your current project configuration.")
                        Text("Queued items are stored for later selection; this version does not auto-dispatch the queue.", fontSize = 12.sp, color = TextSecondary)
                    }
                }
            }
            items(ui.buildQueue) { item ->
                NeonGlowCard(glowColor = NeonOrange, modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("#${item.position} • ${item.project_name}", style = MaterialTheme.typography.titleMedium)
                            Text("${item.build_type} • ${item.github_repo} (${item.github_branch})", fontSize = 12.sp, color = TextSecondary)
                        }
                        StatusBadge(item.status, AmberWarning)
                        IconButton(onClick = { vm.removeQueueItem(item.id) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Remove", tint = CrimsonError)
                        }
                    }
                }
            }
            item {
                Text("Queue entries are not running builds. Open Build Studio and trigger a selected GitHub Actions build manually.", fontSize = 12.sp, color = TextSecondary)
                GradientButton(
                    text = "Go to Build Studio",
                    onClick = { onNavigate("build_apk") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
fun SystemDiagnosticsScreen(vm: MainViewModel, onBack: () -> Unit) {
    val ui by vm.ui.collectAsState()
    LaunchedEffect(Unit) { vm.loadDiagnostics() }

    Column(modifier = Modifier.fillMaxSize().background(GraphiteBlack)) {
        SmftaTopBar("System Diagnostics", "Real Health & Readiness Checks", onBack = onBack) {
            IconButton(onClick = { vm.loadDiagnostics() }) {
                Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = CyanBlue)
            }
        }
        LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(ui.diagnosticChecks) { check ->
                val color = when (check.status) {
                    "PASS" -> EmeraldGreen
                    "FAIL" -> CrimsonError
                    "WARNING" -> AmberWarning
                    else -> TextSecondary
                }
                NeonGlowCard(glowColor = color, modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(check.name, style = MaterialTheme.typography.titleMedium)
                            Text(check.detail, fontSize = 12.sp, color = TextSecondary)
                        }
                        StatusBadge(check.status, color)
                    }
                }
            }
        }
    }
}

@Composable
fun SigningManagerScreen(vm: MainViewModel, onBack: () -> Unit) {
    var keyAlias by remember { mutableStateOf("smfta_release_key") }
    var orgName by remember { mutableStateOf("SMFTA Apps Build") }
    var validityYears by remember { mutableStateOf("25") }
    var importedKeystoreName by remember { mutableStateOf("No external keystore imported") }
    val keystorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importedKeystoreName = uri.lastPathSegment ?: "release-keystore.jks"
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(GraphiteBlack)) {
        SmftaTopBar("Signing Manager", "Keystore & Certificate Protection", onBack = onBack)
        LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                NeonGlowCard(glowColor = EmeraldGreen, modifier = Modifier.fillMaxWidth()) {
                    StatusBadge("FLAG_SECURE + Keystore Protected", EmeraldGreen)
                    Spacer(Modifier.height(8.dp))
                    Text("Signing Configuration", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = keyAlias, onValueChange = { keyAlias = it }, label = { Text("Key Alias") }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = orgName, onValueChange = { orgName = it }, label = { Text("Certificate Organization (O)") }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = validityYears, onValueChange = { validityYears = it }, label = { Text("Validity (Years)") }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                    Text("Imported Keystore: $importedKeystoreName", fontSize = 12.sp, color = CyanBlue)
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = { keystorePicker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Import .JKS / .Keystore File", color = TextPrimary)
                    }
                }
            }
            item {
                NeonGlowCard(glowColor = AmberWarning, modifier = Modifier.fillMaxWidth()) {
                    Text("Secure Backup & GitHub Secrets", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Release signing credentials are never committed to source code or sent to AI providers. Configure ANDROID_KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS, and KEY_PASSWORD in GitHub Repository Secrets.",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
            }
        }
    }
}
