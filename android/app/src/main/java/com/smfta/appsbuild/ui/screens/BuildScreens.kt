package com.smfta.appsbuild.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smfta.appsbuild.core.engine.BrandingConfig
import com.smfta.appsbuild.ui.theme.*
import com.smfta.appsbuild.ui.viewmodel.MainViewModel

@Composable
fun BuildConfigurationScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val ui by vm.ui.collectAsState()
    var appName by remember(ui.buildAppName) { mutableStateOf(ui.buildAppName) }
    var pkgName by remember(ui.buildPackageName) { mutableStateOf(ui.buildPackageName) }
    var verName by remember(ui.buildVersionName) { mutableStateOf(ui.buildVersionName) }
    var verCode by remember(ui.buildVersionCode) { mutableStateOf(ui.buildVersionCode) }
    var selectedType by remember(ui.buildType) { mutableStateOf(ui.buildType) }
    var validationError by remember { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.fillMaxSize().background(GraphiteBlack)) {
        SmftaTopBar("Build Studio", ui.selectedRepo?.full_name ?: ui.selectedProject?.name, onBack = onBack)
        LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                NeonGlowCard(glowColor = NeonOrange, modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(value = appName, onValueChange = { appName = it }, label = { Text("Application Name") }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(value = pkgName, onValueChange = { pkgName = it }, label = { Text("Package / Application ID") }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(value = verName, onValueChange = { verName = it }, label = { Text("Version Name") }, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = verCode, onValueChange = { verCode = it }, label = { Text("Version Code") }, modifier = Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("Output Target", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("debug_apk" to "Debug APK", "release_apk" to "Release APK", "release_aab" to "Play Store .AAB").forEach { (key, label) ->
                            FilterChip(
                                selected = selectedType == key,
                                onClick = { selectedType = key },
                                label = { Text(label, fontSize = 11.sp) }
                            )
                        }
                    }
                    if (!validationError.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(validationError!!, color = CrimsonError, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(14.dp))
                    GradientButton(
                        text = "Validate & Continue to Build",
                        icon = Icons.Default.RocketLaunch,
                        onClick = {
                            val err = vm.brandingEngine.validateConfig(
                                BrandingConfig(
                                    appName = appName,
                                    packageName = pkgName,
                                    versionName = verName,
                                    versionCode = verCode.toIntOrNull() ?: 0
                                )
                            )
                            if (err != null) {
                                validationError = err
                            } else {
                                validationError = null
                                vm.updateBuildConfig(appName, pkgName, verName, verCode, selectedType)
                                onNavigate("build_apk")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onNavigate("branding_studio") }, modifier = Modifier.weight(1f)) {
                            Text("Branding Studio", color = CyanBlue, fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = {
                            vm.updateBuildConfig(appName, pkgName, verName, verCode, selectedType)
                            vm.enqueueCurrentBuild()
                            onNavigate("build_queue")
                        }, modifier = Modifier.weight(1f)) {
                            Text("Add to Queue", color = ElectricPurple, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BuildApkScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val ui by vm.ui.collectAsState()
    var showAdvanced by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().background(GraphiteBlack)) {
        SmftaTopBar("Build Studio", "Debug • Release • Play Store AAB", onBack = onBack)
        LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                NeonGlowCard(glowColor = NeonOrange, modifier = Modifier.fillMaxWidth()) {
                    Text("Project: ${ui.buildAppName}", style = MaterialTheme.typography.titleMedium)
                    Text("Package: ${ui.buildPackageName} • v${ui.buildVersionName} (${ui.buildVersionCode})", style = MaterialTheme.typography.bodyMedium)
                    Text("Repo: ${ui.selectedRepo?.full_name ?: ui.selectedProject?.githubRepo ?: "Not selected"}", style = MaterialTheme.typography.bodyMedium)
                    Text("Branch: ${ui.selectedBranch} • Target: ${ui.buildType}", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text("AI Auto-Heal", style = MaterialTheme.typography.titleMedium)
                            Text("Auto-diagnose failed builds", fontSize = 11.sp, color = TextSecondary)
                        }
                        Switch(checked = ui.aiAutoHealEnabled, onCheckedChange = { vm.toggleAiAutoHeal(it) })
                    }
                    Spacer(Modifier.height(12.dp))
                    GradientButton(
                        text = if (ui.isBusy) "Dispatching Workflow..." else "Trigger Real Gradle Build",
                        icon = Icons.Default.PlayArrow,
                        enabled = !ui.isBusy,
                        onClick = {
                            vm.setupWorkflowAndTriggerBuild {
                                vm.startBuildPolling()
                                onNavigate("live_build_logs")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            if (ui.errorMessage.isNotBlank()) {
                item {
                    GlassCard(accentColor = CrimsonError, modifier = Modifier.fillMaxWidth()) {
                        Text(ui.errorMessage, color = CrimsonError)
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onNavigate("live_build_logs") }, modifier = Modifier.weight(1f)) {
                        Text("Live Logs", color = CyanBlue)
                    }
                    OutlinedButton(onClick = { onNavigate("build_results") }, modifier = Modifier.weight(1f)) {
                        Text("Results", color = EmeraldGreen)
                    }
                }
            }
            // Secondary expandable Build Studio sections when scrolling down
            item {
                NeonGlowCard(glowColor = ElectricPurple, onClick = { showAdvanced = !showAdvanced }, modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Advanced Build Sections", style = MaterialTheme.typography.titleMedium)
                        Text(if (showAdvanced) "Hide ▲" else "Expand ▼", fontSize = 12.sp, color = ElectricPurple)
                    }
                    if (showAdvanced) {
                        Spacer(Modifier.height(10.dp))
                        TextButton(onClick = { onNavigate("build_config") }) { Text("• Advanced Build Configuration", color = TextPrimary) }
                        TextButton(onClick = { onNavigate("build_queue") }) { Text("• Build Queue (${ui.buildQueue.size})", color = TextPrimary) }
                        TextButton(onClick = { onNavigate("github_connect") }) { Text("• Build Automation (GitHub Actions)", color = TextPrimary) }
                        TextButton(onClick = { onNavigate("cloud_build") }) { Text("• Build Environment & Quota", color = TextPrimary) }
                        TextButton(onClick = { onNavigate("system_diagnostics") }) { Text("• Build Diagnostics", color = TextPrimary) }
                        TextButton(onClick = { onNavigate("build_history") }) { Text("• Build Performance & History", color = TextPrimary) }
                    }
                }
            }
        }
    }
}

@Composable
fun CloudBuildScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val ui by vm.ui.collectAsState()
    LaunchedEffect(Unit) { vm.loadQuota() }
    Column(modifier = Modifier.fillMaxSize().background(GraphiteBlack)) {
        SmftaTopBar("Cloud Build", "Zero-Cost GitHub Actions Infrastructure", onBack = onBack)
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            NeonGlowCard(glowColor = CyanBlue, modifier = Modifier.fillMaxWidth()) {
                StatusBadge("Free Tier Only • No Paid APIs", EmeraldGreen)
                Spacer(Modifier.height(10.dp))
                Text("GitHub Actions Free Quota: ${ui.quotaInfo?.github_actions_free_minutes ?: 2000} mins/month (public repos unlimited).", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(6.dp))
                Text("Max Upload Size: ${ui.quotaInfo?.max_upload_mb ?: 50} MB", style = MaterialTheme.typography.bodyMedium)
            }
            GradientButton(
                text = "Configure & Run Build",
                onClick = { onNavigate("build_config") },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(onClick = { onNavigate("live_build_logs") }, modifier = Modifier.fillMaxWidth()) {
                Text("Open Active Build Logs", color = TextPrimary)
            }
        }
    }
}

@Composable
fun LiveBuildLogsScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val ui by vm.ui.collectAsState()
    val bld = ui.activeBuild
    val statusColor = when (bld?.status?.uppercase()) {
        "SUCCESS" -> EmeraldGreen
        "FAILURE" -> CrimsonError
        "CANCELLED" -> AmberWarning
        "IN_PROGRESS", "QUEUED" -> CyanBlue
        else -> TextSecondary
    }

    Column(modifier = Modifier.fillMaxSize().background(GraphiteBlack)) {
        SmftaTopBar("Live Build Engine", bld?.status ?: "Idle", onBack = onBack) {
            IconButton(onClick = { vm.refreshActiveBuild() }) {
                Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = NeonOrange)
            }
        }
        LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                NeonGlowCard(glowColor = statusColor, modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Build ID: ${bld?.id ?: "N/A"}", fontSize = 12.sp, color = TextSecondary)
                            Text("Run ID: ${bld?.github_run_id ?: 0} • ${bld?.github_branch ?: ""}", fontSize = 12.sp, color = TextSecondary)
                            if (!bld?.commit_sha.isNullOrBlank()) {
                                Text("Commit: ${bld?.commit_sha?.take(8)}", fontSize = 11.sp, color = CyanBlue)
                            }
                        }
                        StatusBadge(bld?.status ?: "UNKNOWN", statusColor)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GradientButton("Poll / Refresh", onClick = { vm.startBuildPolling() }, modifier = Modifier.weight(1f))
                        OutlinedButton(onClick = { vm.cancelActiveBuild() }, modifier = Modifier.weight(1f).height(48.dp)) {
                            Text("Cancel", color = CrimsonError)
                        }
                    }
                }
            }

            val steps = bld?.steps.orEmpty()
            if (ui.errorMessage.isNotBlank()) {
                item { Text(ui.errorMessage, color = CrimsonError) }
            }
            if (steps.isNotEmpty()) {
                item {
                    NeonGlowCard(glowColor = CyanBlue, modifier = Modifier.fillMaxWidth()) {
                        val completedSteps = steps.count { it.status in setOf("SUCCESS", "FAILURE", "SKIPPED", "CANCELLED") }
                        Text("Steps completed: $completedSteps / ${steps.size}", fontSize = 12.sp)
                        LinearProgressIndicator(progress = { completedSteps.toFloat() / steps.size }, modifier = Modifier.fillMaxWidth(), color = CyanBlue)
                        Spacer(Modifier.height(6.dp))
                        Text("GitHub Actions Steps", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        steps.forEach { st ->
                            val sc = when (st.status) {
                                "SUCCESS" -> EmeraldGreen
                                "FAILURE" -> CrimsonError
                                "IN_PROGRESS" -> CyanBlue
                                else -> TextSecondary
                            }
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${st.number}. ${st.name}", fontSize = 12.sp, color = TextPrimary, modifier = Modifier.weight(1f))
                                Text(st.status, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = sc)
                            }
                        }
                    }
                }
            }

            item {
                GlassCard(accentColor = CyanBlue, modifier = Modifier.fillMaxWidth()) {
                    Text("Job & Step Logs", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = ui.activeBuildLogs.ifBlank { "No logs fetched yet. Tap 'Poll / Refresh' after triggering a workflow." },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = TextPrimary
                    )
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onNavigate("ai_fixer") }, modifier = Modifier.weight(1f)) {
                        Text("AI Auto-Heal", color = ElectricPurple)
                    }
                    GradientButton("Verify & Download", onClick = {
                        vm.verifyActiveBuild()
                        onNavigate("build_results")
                    }, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
fun BuildResultsScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val ui by vm.ui.collectAsState()
    val ver = ui.verificationResult
    val isVerified = ver?.verified == true

    Column(modifier = Modifier.fillMaxSize().background(GraphiteBlack)) {
        SmftaTopBar("Build Results", ui.activeBuild?.project_name ?: "Verification", onBack = onBack)
        LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                NeonGlowCard(glowColor = if (isVerified) EmeraldGreen else CrimsonError, modifier = Modifier.fillMaxWidth()) {
                    if (isVerified) {
                        StatusBadge("BUILD SUCCESSFUL • VERIFIED APK READY", EmeraldGreen)
                        Spacer(Modifier.height(8.dp))
                        Text("SHA-256: ${ver?.sha256}", fontSize = 11.sp, color = CyanBlue)
                        Text("Signing: ${ver?.signing_status} • Size: ${(ver?.size_bytes ?: 0L) / 1024} KB", fontSize = 12.sp, color = TextSecondary)
                    } else {
                        StatusBadge(ver?.verification_status ?: "UNVERIFIED", CrimsonError)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            ver?.reason ?: "Artifact has not passed strict verification yet. Download is disabled.",
                            color = CrimsonError,
                            fontSize = 13.sp
                        )
                        Spacer(Modifier.height(10.dp))
                        GradientButton(
                            text = if (ui.isBusy) "Verifying..." else "Run Strict Verification",
                            enabled = !ui.isBusy,
                            onClick = { vm.verifyActiveBuild() },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            if (ui.errorMessage.isNotBlank()) {
                item {
                    GlassCard(accentColor = CrimsonError, modifier = Modifier.fillMaxWidth()) {
                        Text(ui.errorMessage, color = CrimsonError)
                    }
                }
            }

            if (isVerified) {
                items(ui.activeArtifacts.filter { it.verified }) { art ->
                    NeonGlowCard(glowColor = NeonOrange, modifier = Modifier.fillMaxWidth()) {
                        Text(art.name, style = MaterialTheme.typography.titleMedium)
                        Text("Type: ${art.artifact_type.uppercase()} • ${art.size_bytes / 1024} KB", style = MaterialTheme.typography.bodyMedium)
                        if (ui.downloadProgress > 0f && ui.downloadProgress < 1f) {
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(progress = { ui.downloadProgress }, modifier = Modifier.fillMaxWidth(), color = NeonOrange)
                        }
                        Spacer(Modifier.height(10.dp))
                        GradientButton(
                            text = if (art.artifact_type == "aab") "DOWNLOAD AAB" else "DOWNLOAD APK",
                            icon = Icons.Default.Download,
                            enabled = !ui.isBusy,
                            onClick = { vm.downloadVerifiedArtifact(art) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            ui.downloadedApkFile?.let { file ->
                item {
                    NeonGlowCard(glowColor = EmeraldGreen, modifier = Modifier.fillMaxWidth()) {
                        Text("Saved: ${file.absolutePath}", fontSize = 12.sp, color = EmeraldGreen)
                        if (file.extension.equals("apk", ignoreCase = true)) {
                            Spacer(Modifier.height(8.dp))
                            GradientButton(
                                text = "Install APK on Device",
                                icon = Icons.Default.InstallMobile,
                                accentStart = EmeraldGreen,
                                accentEnd = CyanBlue,
                                onClick = { vm.installDownloadedApk(file) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            item {
                OutlinedButton(onClick = { onNavigate("apk_library") }, modifier = Modifier.fillMaxWidth()) {
                    Text("Open APK Library", color = TextPrimary)
                }
            }
        }
    }
}
