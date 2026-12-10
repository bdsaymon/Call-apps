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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smfta.appsbuild.ui.theme.*
import com.smfta.appsbuild.ui.viewmodel.MainViewModel

@Composable
fun GitHubConnectionScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val ui by vm.ui.collectAsState()
    val settings by vm.settings.collectAsState()
    var tokenInput by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize().background(GraphiteBlack)) {
        SmftaTopBar("GitHub Connection", "OAuth / Minimal-Scope Authorization", onBack = onBack)
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            GlassCard(accentColor = NeonOrange, modifier = Modifier.fillMaxWidth()) {
                StatusBadge(
                    label = if (settings.githubUsername.isNotBlank()) "Connected: @${settings.githubUsername}" else "Not Connected",
                    color = if (settings.githubUsername.isNotBlank()) EmeraldGreen else AmberWarning
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "Tokens are encrypted via Android Keystore & stored encrypted on the backend. Request only 'repo' and 'workflow' scopes.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = { tokenInput = it },
                    label = { Text("GitHub Token (repo + workflow scope)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (ui.errorMessage.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(ui.errorMessage, color = CrimsonError)
                }
                Spacer(Modifier.height(12.dp))
                GradientButton(
                    text = if (ui.isBusy) "Validating..." else if (settings.githubUsername.isNotBlank()) "Replace / Validate Token" else "Connect GitHub Account",
                    icon = Icons.Default.Link,
                    enabled = !ui.isBusy && tokenInput.isNotBlank(),
                    onClick = {
                        vm.connectGitHub(tokenInput) {
                            tokenInput = ""
                            vm.loadRepositories()
                            onNavigate("repo_browser")
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { uriHandler.openUri("https://github.com/settings/personal-access-tokens/new") },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Fine-Grained PAT", fontSize = 11.sp, color = CyanBlue)
                    }
                    OutlinedButton(
                        onClick = { uriHandler.openUri("https://github.com/settings/tokens/new") },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Classic PAT", fontSize = 11.sp, color = ElectricPurple)
                    }
                }
            }
            if (settings.githubUsername.isNotBlank()) {
                GradientButton(
                    text = "Browse Repositories",
                    icon = Icons.Default.FolderShared,
                    accentStart = CyanBlue,
                    accentEnd = ElectricPurple,
                    onClick = {
                        vm.loadRepositories()
                        onNavigate("repo_browser")
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = { vm.logout {} },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Disconnect GitHub", color = CrimsonError)
                }
            }
        }
    }
}

@Composable
fun RepositoryBrowserScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val ui by vm.ui.collectAsState()
    LaunchedEffect(Unit) {
        if (ui.repos.isEmpty()) vm.loadRepositories()
    }

    Column(modifier = Modifier.fillMaxSize().background(GraphiteBlack)) {
        SmftaTopBar("Repository Browser", "Public & Private GitHub Repos", onBack = onBack) {
            IconButton(onClick = { vm.loadRepositories() }) {
                Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = TextPrimary)
            }
        }
        if (ui.isBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = NeonOrange)
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (ui.repos.isEmpty() && !ui.isBusy) {
                item {
                    GlassCard(accentColor = AmberWarning, modifier = Modifier.fillMaxWidth()) {
                        Text("No repositories loaded. Connect GitHub first or tap refresh.")
                        if (ui.errorMessage.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(ui.errorMessage, color = CrimsonError)
                        }
                    }
                }
            }
            items(ui.repos) { repo ->
                GlassCard(
                    accentColor = if (repo.isPrivate) ElectricPurple else CyanBlue,
                    onClick = {
                        vm.selectRepoAndLoadBranches(repo)
                        onNavigate("branch_select")
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(repo.full_name, style = MaterialTheme.typography.titleMedium)
                        StatusBadge(
                            label = if (repo.isPrivate) "Private" else "Public",
                            color = if (repo.isPrivate) ElectricPurple else EmeraldGreen
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("Default branch: ${repo.default_branch}", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
fun BranchSelectionScreen(vm: MainViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val ui by vm.ui.collectAsState()
    val repo = ui.selectedRepo

    Column(modifier = Modifier.fillMaxSize().background(GraphiteBlack)) {
        SmftaTopBar("Branch Selection", repo?.full_name ?: "Select Repository", onBack = onBack)
        if (ui.isBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = CyanBlue)
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(ui.branches) { branch ->
                GlassCard(
                    accentColor = if (branch.name == ui.selectedBranch) NeonOrange else BorderSubtle,
                    onClick = {
                        vm.selectBranch(branch.name)
                        if (repo != null) {
                            vm.importGitHubRepoAsProject(repo, branch.name)
                        }
                        onNavigate("build_config")
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(branch.name, style = MaterialTheme.typography.titleMedium)
                        if (branch.protected) StatusBadge("Protected", AmberWarning)
                    }
                }
            }
        }
    }
}
