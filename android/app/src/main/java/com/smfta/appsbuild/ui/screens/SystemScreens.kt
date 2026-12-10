package com.smfta.appsbuild.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smfta.appsbuild.ui.theme.*
import com.smfta.appsbuild.ui.viewmodel.MainViewModel

@Composable
fun NotificationsScreen(vm: MainViewModel, onBack: () -> Unit) {
    val items by vm.notifications.collectAsState()
    Column(modifier = Modifier.fillMaxSize().background(GraphiteBlack)) {
        SmftaTopBar("Notifications", "${items.size} Alerts", onBack = onBack) {
            TextButton(onClick = { vm.markNotificationsRead() }) {
                Text("Mark Read", color = NeonOrange)
            }
        }
        LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(items) { n ->
                GlassCard(accentColor = if (n.isRead) BorderSubtle else NeonOrange, modifier = Modifier.fillMaxWidth()) {
                    Text(n.title, style = MaterialTheme.typography.titleMedium)
                    Text(n.message, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
fun UserProfileScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val settings by vm.settings.collectAsState()
    Column(modifier = Modifier.fillMaxSize().background(GraphiteBlack)) {
        SmftaTopBar("User Profile", settings.userEmail.ifBlank { "Local Mode" }, onBack = onBack)
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassCard(accentColor = NeonOrange, modifier = Modifier.fillMaxWidth()) {
                Text(settings.userDisplayName.ifBlank { "SMFTA Developer" }, style = MaterialTheme.typography.titleLarge)
                Text("Email: ${settings.userEmail.ifBlank { "Not signed in" }}", style = MaterialTheme.typography.bodyMedium)
                Text("GitHub: ${settings.githubUsername.ifBlank { "Not connected" }}", style = MaterialTheme.typography.bodyMedium)
            }
            GradientButton(
                text = if (settings.userEmail.isBlank()) "Sign In / Register" else "Sign Out",
                onClick = {
                    if (settings.userEmail.isBlank()) {
                        onNavigate("auth")
                    } else {
                        vm.logout { onNavigate("auth") }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun SettingsScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val settings by vm.settings.collectAsState()
    var backendUrl by remember(settings.backendBaseUrl) { mutableStateOf(settings.backendBaseUrl) }

    Column(modifier = Modifier.fillMaxSize().background(GraphiteBlack)) {
        SmftaTopBar("Settings", "SMFTA Platform Configuration", onBack = onBack)
        LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                GlassCard(accentColor = NeonOrange, modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = backendUrl,
                        onValueChange = { backendUrl = it },
                        label = { Text("Backend REST API URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    GradientButton("Save Backend URL", onClick = { vm.updateBackendUrl(backendUrl) }, modifier = Modifier.fillMaxWidth())
                }
            }
            item {
                GlassCard(accentColor = CyanBlue, onClick = { onNavigate("system_diagnostics") }, modifier = Modifier.fillMaxWidth()) {
                    Text("System Diagnostics", style = MaterialTheme.typography.titleMedium)
                    Text("Verify backend, GitHub, AI, and storage health", style = MaterialTheme.typography.bodyMedium)
                }
            }
            item {
                GlassCard(accentColor = NeonOrange, onClick = { onNavigate("branding_studio") }, modifier = Modifier.fillMaxWidth()) {
                    Text("App Branding Studio", style = MaterialTheme.typography.titleMedium)
                    Text("Customize app identity, PNG/WEBP icon & splash screen", style = MaterialTheme.typography.bodyMedium)
                }
            }
            item {
                GlassCard(accentColor = ElectricPurple, onClick = { onNavigate("build_queue") }, modifier = Modifier.fillMaxWidth()) {
                    Text("Build Queue", style = MaterialTheme.typography.titleMedium)
                    Text("Manage pending and queued cloud builds", style = MaterialTheme.typography.bodyMedium)
                }
            }
            item {
                GlassCard(accentColor = ElectricPurple, onClick = { onNavigate("ai_provider_settings") }, modifier = Modifier.fillMaxWidth()) {
                    Text("AI Provider Settings", style = MaterialTheme.typography.titleMedium)
                    Text("Provider: ${settings.aiProvider} • Model: ${settings.aiModelName}", style = MaterialTheme.typography.bodyMedium)
                }
            }
            item {
                GlassCard(accentColor = CyanBlue, onClick = { onNavigate("user_profile") }, modifier = Modifier.fillMaxWidth()) {
                    Text("User Profile", style = MaterialTheme.typography.titleMedium)
                    Text("Manage account & GitHub session", style = MaterialTheme.typography.bodyMedium)
                }
            }
            item {
                GlassCard(accentColor = EmeraldGreen, onClick = { onNavigate("security_privacy") }, modifier = Modifier.fillMaxWidth()) {
                    Text("Security & Privacy", style = MaterialTheme.typography.titleMedium)
                    Text("Android Keystore encryption & secret redaction", style = MaterialTheme.typography.bodyMedium)
                }
            }
            item {
                GlassCard(accentColor = BorderSubtle, onClick = { onNavigate("about") }, modifier = Modifier.fillMaxWidth()) {
                    Text("About SMFTA Apps Build", style = MaterialTheme.typography.titleMedium)
                    Text("Version 1.0.0 • Zero-Cost Architecture", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
fun SecurityPrivacyScreen(vm: MainViewModel, onBack: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().background(GraphiteBlack)) {
        SmftaTopBar("Security & Privacy", "Hardware-Backed Protection", onBack = onBack)
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassCard(accentColor = EmeraldGreen, modifier = Modifier.fillMaxWidth()) {
                Text("Protection Guarantees", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text("• Tokens & AI API keys encrypted with Android Keystore AES-256-GCM.", fontSize = 13.sp, color = TextSecondary)
                Text("• Backend redacts GitHub PATs, AI keys, Bearer tokens & keystore passwords from logs.", fontSize = 13.sp, color = TextSecondary)
                Text("• ZIP extraction blocks path traversal (Zip-Slip).", fontSize = 13.sp, color = TextSecondary)
                Text("• File uploads validate extension, PK header, and 50 MB size cap.", fontSize = 13.sp, color = TextSecondary)
            }
            OutlinedButton(onClick = { vm.logout {} }, modifier = Modifier.fillMaxWidth()) {
                Text("Wipe Stored Encrypted Credentials", color = CrimsonError)
            }
        }
    }
}

@Composable
fun AboutScreen(onBack: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().background(GraphiteBlack)) {
        SmftaTopBar("About SMFTA Apps Build", "v1.0.0", onBack = onBack)
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassCard(accentColor = NeonOrange, modifier = Modifier.fillMaxWidth()) {
                Text("SMFTA Apps Build", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Complete Android Application Builder Platform powered by Kotlin, Jetpack Compose, Material 3, Room, Android Keystore, a secure Python REST backend, and GitHub Actions free-tier Gradle builds.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}
