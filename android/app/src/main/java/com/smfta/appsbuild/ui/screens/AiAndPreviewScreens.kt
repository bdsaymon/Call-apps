package com.smfta.appsbuild.ui.screens

import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.smfta.appsbuild.ui.theme.*
import com.smfta.appsbuild.ui.viewmodel.MainViewModel
import java.io.File

@Composable
fun AiFixerScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val ui by vm.ui.collectAsState()
    var logsInput by remember(ui.activeBuildLogs) { mutableStateOf(ui.activeBuildLogs) }
    var filePath by remember { mutableStateOf("app/build.gradle.kts") }
    var fileContent by remember { mutableStateOf("") }
    var showChangedFiles by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().background(GraphiteBlack)) {
        SmftaTopBar("AI Repair Dashboard", "AI Diagnosis • Safe Patch Review • Rebuild Verification", onBack = onBack) {
            IconButton(onClick = { onNavigate("ai_provider_settings") }) {
                Icon(Icons.Default.Tune, contentDescription = "AI Settings", tint = ElectricPurple)
            }
        }
        LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                val stageColor = when (ui.repairStage) {
                    "Completed", "No Errors Detected" -> EmeraldGreen
                    "Failed", "Manual Action Required" -> CrimsonError
                    "Idle" -> TextSecondary
                    else -> CyanBlue
                }
                NeonGlowCard(glowColor = ElectricPurple, modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Repair Status", style = MaterialTheme.typography.titleMedium)
                        StatusBadge(ui.repairStage, stageColor)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("${ui.repairErrorCount}", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = CrimsonError)
                            Text("Errors", fontSize = 11.sp, color = TextSecondary)
                        }
                        Column {
                            Text("${ui.repairFixedCount}", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = EmeraldGreen)
                            Text("Fixed", fontSize = 11.sp, color = TextSecondary)
                        }
                        Column {
                            Text("${ui.repairRemainingCount}", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = AmberWarning)
                            Text("Remaining", fontSize = 11.sp, color = TextSecondary)
                        }
                        Column {
                            Text("${ui.repairChangedFiles.size}", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = CyanBlue)
                            Text("Changed Files", fontSize = 11.sp, color = TextSecondary)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Tests: ${ui.repairTestResult} • Build: ${ui.activeBuild?.status ?: ui.repairBuildResult}", fontSize = 12.sp, color = TextSecondary)
                }
            }

            item {
                GlassCard(accentColor = ElectricPurple, modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = logsInput,
                        onValueChange = { logsInput = it },
                        label = { Text("Build Error Logs") },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = filePath,
                        onValueChange = { filePath = it },
                        label = { Text("Source File Path (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = fileContent,
                        onValueChange = { fileContent = it },
                        label = { Text("Source Snippet (optional)") },
                        minLines = 2,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (ui.errorMessage.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(ui.errorMessage, color = CrimsonError, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GradientButton(
                            text = if (ui.isBusy) "Analyzing..." else "Analyze Build Errors",
                            icon = Icons.Default.AutoFixHigh,
                            enabled = !ui.isBusy && logsInput.isNotBlank(),
                            accentStart = ElectricPurple,
                            accentEnd = CyanBlue,
                            onClick = { vm.runAiAutoRepairWorkflow(logsInput, filePath, fileContent) },
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = { vm.cancelAiRepair() }, modifier = Modifier.height(48.dp)) {
                            Text("Cancel", color = CrimsonError)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showChangedFiles = !showChangedFiles }, modifier = Modifier.weight(1f)) {
                            Text("Affected Files", fontSize = 11.sp, color = CyanBlue)
                        }
                        OutlinedButton(onClick = { onNavigate("live_build_logs") }, modifier = Modifier.weight(1f)) {
                            Text("View Logs", fontSize = 11.sp, color = TextPrimary)
                        }
                        OutlinedButton(onClick = { vm.runRescanChecks() }, modifier = Modifier.weight(1f)) {
                            Text("Re-Scan", fontSize = 11.sp, color = EmeraldGreen)
                        }
                    }
                }
            }

            if (showChangedFiles && ui.repairChangedFiles.isNotEmpty()) {
                item {
                    NeonGlowCard(glowColor = CyanBlue, modifier = Modifier.fillMaxWidth()) {
                        Text("Changed / Affected Files", style = MaterialTheme.typography.titleMedium)
                        ui.repairChangedFiles.forEach { f ->
                            Text("• $f", fontSize = 12.sp, color = CyanBlue)
                        }
                    }
                }
            }

            ui.aiAnalysis?.let { analysis ->
                item {
                    GlassCard(accentColor = CyanBlue, modifier = Modifier.fillMaxWidth()) {
                        Text("Root Cause & Error Detection", style = MaterialTheme.typography.titleMedium, color = CyanBlue)
                        Text(analysis.diagnosis, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(8.dp))
                        Text("Root Cause: ${analysis.root_cause}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                items(analysis.suggested_fixes) { fix ->
                    GlassCard(accentColor = EmeraldGreen, modifier = Modifier.fillMaxWidth()) {
                        Text("Fix Preview: ${fix.file_path}", style = MaterialTheme.typography.titleMedium)
                        Text(fix.explanation, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(6.dp))
                        Text("Before:\n${fix.original_snippet}", fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = CrimsonError)
                        Spacer(Modifier.height(4.dp))
                        Text("After:\n${fix.fixed_snippet}", fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = EmeraldGreen)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GradientButton(
                                text = "Apply Fix",
                                accentStart = EmeraldGreen,
                                accentEnd = CyanBlue,
                                onClick = { vm.applyAiPatch(fix.file_path, fix.original_snippet, fix.fixed_snippet) },
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(
                                onClick = { onNavigate("build_apk") },
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Text("Rebuild", color = NeonOrange)
                            }
                        }
                    }
                }
            }

            if (ui.rescanChecks.isNotEmpty()) {
                val allPassed = ui.rescanChecks.all { it.status == "PASS" }
                item {
                    NeonGlowCard(glowColor = if (allPassed) EmeraldGreen else AmberWarning, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            if (allPassed) "ALL CHECKS PASSED • BUILD VERIFIED • APK READY FOR DOWNLOAD"
                            else "Automatic Re-Scan Results",
                            style = MaterialTheme.typography.titleMedium,
                            color = if (allPassed) EmeraldGreen else AmberWarning
                        )
                        Spacer(Modifier.height(6.dp))
                        ui.rescanChecks.forEach { chk ->
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(chk.name, fontSize = 12.sp, color = TextPrimary)
                                Text(chk.status, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (chk.status == "PASS") EmeraldGreen else AmberWarning)
                            }
                        }
                    }
                }
            }

            if (ui.appliedPatchBranch.isNotBlank()) {
                item {
                    NeonGlowCard(glowColor = EmeraldGreen, modifier = Modifier.fillMaxWidth()) {
                        Text("Patch applied to isolated branch: ${ui.appliedPatchBranch}", color = EmeraldGreen)
                    }
                }
            }
        }
    }
}

private val aiProviderPresets = listOf(
    "gemini" to "gemini-2.5-flash",
    "groq" to "llama-3.3-70b-versatile",
    "openai" to "gpt-4o-mini",
    "anthropic" to "claude-haiku-4-5-20251001",
    "deepseek" to "deepseek-chat",
    "mistral" to "mistral-small-latest",
    "openrouter" to "openai/gpt-4o-mini",
    "custom" to ""
)

@Composable
fun AiProviderSettingsScreen(vm: MainViewModel, onBack: () -> Unit) {
    val settings by vm.settings.collectAsState()
    val ui by vm.ui.collectAsState()
    var provider by remember(settings.aiProvider) { mutableStateOf(settings.aiProvider) }
    var endpoint by remember(settings.aiEndpointUrl) { mutableStateOf(settings.aiEndpointUrl) }
    var model by remember(settings.aiModelName) { mutableStateOf(settings.aiModelName) }
    var apiKey by remember { mutableStateOf("") }
    var showAdvanced by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().background(GraphiteBlack)) {
        SmftaTopBar("AI Provider Settings", "Select provider • add API key", onBack = onBack)
        LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                GlassCard(accentColor = ElectricPurple, modifier = Modifier.fillMaxWidth()) {
                    Text("Provider", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(aiProviderPresets) { (name, defaultModel) ->
                            FilterChip(
                                selected = provider == name,
                                onClick = {
                                    provider = name
                                    endpoint = ""
                                    model = defaultModel
                                    apiKey = ""
                                    showAdvanced = name == "custom"
                                    vm.clearAiMessages()
                                },
                                label = { Text(name.replaceFirstChar { it.uppercase() }) }
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(if (provider == "custom") "Enter an OpenAI-compatible HTTPS endpoint and model." else "Default model: $model", fontSize = 12.sp, color = TextSecondary)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = { Text("API Key") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Your key is sent to your backend and stored encrypted there. Provider usage may incur charges.", fontSize = 11.sp, color = TextSecondary)
                    TextButton(onClick = { showAdvanced = !showAdvanced }) {
                        Text(if (showAdvanced) "Hide advanced settings" else "Advanced settings")
                    }
                    if (showAdvanced || provider == "custom") {
                        OutlinedTextField(value = endpoint, onValueChange = { endpoint = it }, label = { Text("HTTPS Endpoint URL (optional for presets)") }, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("Model Name") }, modifier = Modifier.fillMaxWidth())
                    }
                    if (ui.aiTestMessage.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(ui.aiTestMessage, color = EmeraldGreen, fontSize = 12.sp)
                    }
                    if (ui.errorMessage.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(ui.errorMessage, color = CrimsonError, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(12.dp))
                    GradientButton(
                        text = if (ui.isBusy) "Testing..." else "Save & Test Connection",
                        enabled = !ui.isBusy && apiKey.isNotBlank() && model.isNotBlank() && (provider != "custom" || endpoint.isNotBlank()),
                        accentStart = ElectricPurple,
                        accentEnd = NeonOrange,
                        onClick = { vm.saveAndTestAi(provider, endpoint, model, apiKey.trim()) { apiKey = "" } },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
fun LivePreviewScreen(vm: MainViewModel, onBack: () -> Unit) {
    val ui by vm.ui.collectAsState()
    val project = ui.selectedProject

    Column(modifier = Modifier.fillMaxSize().background(GraphiteBlack)) {
        SmftaTopBar("Live Preview", project?.name ?: "No Project Selected", onBack = onBack)
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (project == null) {
                GlassCard(accentColor = AmberWarning, modifier = Modifier.fillMaxWidth()) {
                    Text("Import an HTML project or APK first to preview it here.")
                }
            } else if (project.isHtmlProject) {
                StatusBadge("HTML WebView Preview (Not a Native Android App)", EmeraldGreen)
                val htmlFile = File(project.localPath).let { f ->
                    if (f.extension.equals("zip", true)) {
                        File(f.parentFile, "extracted/index.html")
                    } else f
                }
                if (htmlFile.exists()) {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = false
                                settings.allowFileAccess = true
                                loadUrl("file://${htmlFile.absolutePath}")
                            }
                        },
                        modifier = Modifier.fillMaxWidth().weight(1f)
                    )
                } else {
                    GlassCard(accentColor = AmberWarning, modifier = Modifier.fillMaxWidth()) {
                        Text("index.html not found at root of extracted archive.")
                    }
                }
            } else {
                StatusBadge("Project & Artifact Metadata Preview", CyanBlue)
                GlassCard(accentColor = CyanBlue, modifier = Modifier.fillMaxWidth()) {
                    Text("Name: ${project.name}", style = MaterialTheme.typography.titleMedium)
                    Text("Type: ${project.sourceType.uppercase()}", style = MaterialTheme.typography.bodyMedium)
                    Text("Package: ${project.packageName}", style = MaterialTheme.typography.bodyMedium)
                    Text("Size: ${project.sizeBytes / 1024} KB", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
