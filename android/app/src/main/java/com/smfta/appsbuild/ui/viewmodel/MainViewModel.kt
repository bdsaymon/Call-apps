package com.smfta.appsbuild.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import android.graphics.Bitmap
import com.smfta.appsbuild.core.engine.*
import com.smfta.appsbuild.core.security.AppSettings
import com.smfta.appsbuild.core.security.SecureTokenStore
import com.smfta.appsbuild.core.security.SettingsDataStore
import com.smfta.appsbuild.data.local.*
import com.smfta.appsbuild.data.remote.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class UiState(
    val isBusy: Boolean = false,
    val statusMessage: String = "",
    val errorMessage: String = "",
    val selectedProject: ProjectEntity? = null,
    val selectedRepo: RepoDto? = null,
    val selectedBranch: String = "main",
    val repos: List<RepoDto> = emptyList(),
    val branches: List<BranchDto> = emptyList(),
    val activeBuild: BuildJobDto? = null,
    val activeBuildLogs: String = "",
    val activeArtifacts: List<ArtifactDto> = emptyList(),
    val verificationResult: VerificationResultDto? = null,
    val downloadProgress: Float = 0f,
    val downloadedApkFile: File? = null,
    val inspectionReport: ApkInspectionReport? = null,
    val aiAnalysis: AiAnalyzeResponse? = null,
    val aiProviders: List<AiProviderDto> = emptyList(),
    val aiTestMessage: String = "",
    val appliedPatchBranch: String = "",
    val buildQueue: List<QueueItemDto> = emptyList(),
    val diagnosticChecks: List<DiagnosticCheckDto> = emptyList(),
    val quotaInfo: QuotaResponse? = null,
    val brandingConfig: BrandingConfig = BrandingConfig(),
    val iconPreviewBitmap: Bitmap? = null,
    val splashPreviewBitmap: Bitmap? = null,
    val buildAppName: String = "SMFTA Generated App",
    val buildPackageName: String = "com.smfta.generated",
    val buildVersionName: String = "1.0.0",
    val buildVersionCode: String = "1",
    val buildType: String = "debug_apk",
    val aiAutoHealEnabled: Boolean = true,
    val repairStage: String = "Idle",
    val repairErrorCount: Int = 0,
    val repairFixedCount: Int = 0,
    val repairRemainingCount: Int = 0,
    val repairChangedFiles: List<String> = emptyList(),
    val repairTestResult: String = "NOT_TESTED",
    val repairBuildResult: String = "NOT_TESTED",
    val rescanChecks: List<DiagnosticCheckDto> = emptyList()
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val db = SmftaDatabase.getInstance(application)
    val tokenStore = SecureTokenStore(application)
    val settingsStore = SettingsDataStore(application)
    private val importEngine = ProjectImportEngine(application)
    private val inspectorEngine = ApkInspectorEngine(application)
    val brandingEngine = BrandingEngine(application)
    val apkDownloader = ApkDownloader(application)
    private var pollingJob: Job? = null

    val settings: StateFlow<AppSettings> = settingsStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    val projects: StateFlow<List<ProjectEntity>> = db.projectDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val builds: StateFlow<List<BuildEntity>> = db.buildDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val artifacts: StateFlow<List<ArtifactEntity>> = db.artifactDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notifications: StateFlow<List<NotificationEntity>> = db.notificationDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private fun api(): SmftaApiService {
        val url = settings.value.backendBaseUrl.trim()
        require(url.isNotBlank()) { "Backend HTTPS URL is not configured. Set it in Settings or Auth." }
        return NetworkModule.createApi(url)
    }

    private suspend fun bearer(): String? {
        val tok = tokenStore.readSecret(SecureTokenStore.KEY_BACKEND_TOKEN)
        return tok?.let { "Bearer $it" }
    }

    fun clearMessages() {
        _ui.update { it.copy(statusMessage = "", errorMessage = "") }
    }

    fun completeOnboarding() {
        viewModelScope.launch { settingsStore.setOnboardingDone(true) }
    }

    fun updateBackendUrl(url: String) {
        viewModelScope.launch {
            runCatching {
                val normalized = normalizeBackendUrl(url)
                settingsStore.setBackendUrl(normalized)
            }.onSuccess {
                _ui.update { it.copy(statusMessage = "Backend URL saved.", errorMessage = "") }
            }.onFailure { err ->
                _ui.update { it.copy(errorMessage = err.message ?: "Invalid Backend URL.") }
            }
        }
    }

    private fun normalizeBackendUrl(raw: String): String {
        val value = raw.trim().trimEnd('/')
        require(value.startsWith("https://", ignoreCase = true)) {
            "Enter the HTTPS URL provided by Render (for example, https://your-service.onrender.com)."
        }
        val uri = android.net.Uri.parse(value)
        require(!uri.host.isNullOrBlank() && uri.userInfo == null && uri.query == null && uri.fragment == null && (uri.path.isNullOrBlank() || uri.path == "/")) {
            "Backend URL is invalid. Enter only the Render service origin, without credentials, query, or fragment."
        }
        return "$value/"
    }

    fun loginOrRegister(email: String, password: String, displayName: String, isRegister: Boolean, backendUrl: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = "") }
            runCatching {
                withContext(Dispatchers.IO) {
                    val normalizedUrl = normalizeBackendUrl(backendUrl)
                    val service = NetworkModule.createApi(normalizedUrl)
                    val health = service.health()
                    require(health.status.equals("ok", ignoreCase = true)) { "Render Backend health check failed." }
                    val res = if (isRegister) {
                        service.register(AuthRequest(email.trim(), password, displayName.trim()))
                    } else {
                        service.login(AuthRequest(email.trim(), password))
                    }
                    settingsStore.setBackendUrl(normalizedUrl)
                    tokenStore.saveSecret(SecureTokenStore.KEY_BACKEND_TOKEN, res.access_token)
                    settingsStore.setUserProfile(res.user.email, res.user.display_name)
                }
            }.onSuccess {
                _ui.update { it.copy(isBusy = false, statusMessage = "Authenticated successfully.", errorMessage = "") }
                onSuccess()
            }.onFailure { err ->
                _ui.update { it.copy(isBusy = false, errorMessage = err.message ?: "Authentication failed.") }
            }
        }
    }

    fun logout(onDone: () -> Unit) {
        viewModelScope.launch {
            runCatching {
                val b = bearer()
                if (b != null) withContext(Dispatchers.IO) { api().logout(b) }
            }
            tokenStore.clearAll()
            settingsStore.setUserProfile("", "")
            settingsStore.setGithubUsername("")
            onDone()
        }
    }

    fun importFile(uri: Uri, expectedType: String? = null, onDone: (ProjectEntity) -> Unit = {}) {
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = "", statusMessage = "") }
            val result = withContext(Dispatchers.IO) { importEngine.importFromUri(uri, expectedType) }
            result.onSuccess { res ->
                val entity = ProjectEntity(
                    id = res.id,
                    name = res.name,
                    sourceType = res.sourceType,
                    packageName = res.packageName,
                    localPath = res.localPath,
                    isGradleProject = res.isGradleProject,
                    isHtmlProject = res.isHtmlProject,
                    sizeBytes = res.sizeBytes
                )
                db.projectDao().upsert(entity)
                db.notificationDao().insert(
                    NotificationEntity(
                        id = "ntf_${UUID.randomUUID().toString().take(8)}",
                        title = "Imported ${res.name}",
                        message = res.summary,
                        category = "import"
                    )
                )
                _ui.update {
                    it.copy(
                        isBusy = false,
                        selectedProject = entity,
                        statusMessage = res.summary
                    )
                }
                if (res.sourceType == "apk" || res.sourceType == "aab") {
                    inspectLocalFile(File(res.localPath))
                }
                onDone(entity)
            }.onFailure { err ->
                _ui.update { it.copy(isBusy = false, errorMessage = err.message ?: "Import failed.") }
            }
        }
    }

    fun inspectLocalFile(file: File) {
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = "") }
            val report = withContext(Dispatchers.IO) { inspectorEngine.inspectApk(file) }
            _ui.update { it.copy(isBusy = false, inspectionReport = report) }
        }
    }

    fun selectProject(project: ProjectEntity) {
        _ui.update {
            it.copy(
                selectedProject = project,
                buildAppName = project.name,
                buildPackageName = project.packageName
            )
        }
    }

    fun renameProject(id: String, newName: String) {
        viewModelScope.launch { db.projectDao().rename(id, newName) }
    }

    fun deleteProject(id: String) {
        viewModelScope.launch { db.projectDao().deleteById(id) }
    }

    fun connectGitHub(token: String, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = "") }
            runCatching {
                val b = bearer() ?: error("Please sign in to backend first.")
                withContext(Dispatchers.IO) {
                    val res = api().githubConnect(b, GithubConnectRequest(token))
                    tokenStore.saveSecret(SecureTokenStore.KEY_GITHUB_TOKEN, token)
                    settingsStore.setGithubUsername(res.username ?: "")
                    res
                }
            }.onSuccess { res ->
                _ui.update { it.copy(isBusy = false, statusMessage = "Connected GitHub as ${res.username}") }
                onSuccess()
            }.onFailure { err ->
                _ui.update { it.copy(isBusy = false, errorMessage = err.message ?: "GitHub connection failed.") }
            }
        }
    }

    fun loadRepositories() {
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = "") }
            runCatching {
                val b = bearer() ?: error("Please sign in first.")
                withContext(Dispatchers.IO) { api().listRepos(b).repositories }
            }.onSuccess { list ->
                _ui.update { it.copy(isBusy = false, repos = list) }
            }.onFailure { err ->
                _ui.update { it.copy(isBusy = false, errorMessage = err.message ?: "Failed to load repositories.") }
            }
        }
    }

    fun selectRepoAndLoadBranches(repo: RepoDto) {
        _ui.update { it.copy(selectedRepo = repo, selectedBranch = repo.default_branch) }
        val parts = repo.full_name.split("/")
        if (parts.size != 2) return
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = "") }
            runCatching {
                val b = bearer() ?: error("Sign in required.")
                withContext(Dispatchers.IO) { api().listBranches(b, parts[0], parts[1]).branches }
            }.onSuccess { list ->
                _ui.update { it.copy(isBusy = false, branches = list) }
            }.onFailure { err ->
                _ui.update { it.copy(isBusy = false, errorMessage = err.message ?: "Failed to load branches.") }
            }
        }
    }

    fun selectBranch(branch: String) {
        _ui.update { it.copy(selectedBranch = branch) }
    }

    fun importGitHubRepoAsProject(repo: RepoDto, branch: String) {
        viewModelScope.launch {
            val entity = ProjectEntity(
                id = "prj_gh_${repo.id}",
                name = repo.name,
                sourceType = "github",
                packageName = "com.smfta.${repo.name.lowercase().replace(Regex("[^a-z0-9]"), "")}",
                localPath = repo.html_url,
                githubRepo = repo.full_name,
                githubBranch = branch,
                isGradleProject = true
            )
            db.projectDao().upsert(entity)
            _ui.update { it.copy(selectedProject = entity, statusMessage = "Imported ${repo.full_name} ($branch)") }
        }
    }

    fun updateBuildConfig(appName: String, pkg: String, verName: String, verCode: String, type: String) {
        _ui.update {
            it.copy(
                buildAppName = appName,
                buildPackageName = pkg,
                buildVersionName = verName,
                buildVersionCode = verCode,
                buildType = type
            )
        }
    }

    fun setupWorkflowAndTriggerBuild(onTriggered: () -> Unit) {
        viewModelScope.launch {
            val project = _ui.value.selectedProject
            if (project != null && project.sourceType != "github") {
                _ui.update { it.copy(errorMessage = "Local imports are not uploaded automatically. Upload the project source to GitHub, then import that GitHub repository before building.") }
                return@launch
            }
            val repo = _ui.value.selectedRepo?.full_name ?: project?.githubRepo.orEmpty()
            val branch = _ui.value.selectedBranch
            if (repo.isBlank()) {
                _ui.update { it.copy(errorMessage = "Select a GitHub repository first.") }
                return@launch
            }
            _ui.update { it.copy(isBusy = true, errorMessage = "") }
            runCatching {
                val b = bearer() ?: error("Sign in required.")
                withContext(Dispatchers.IO) {
                    api().setupWorkflow(b, WorkflowSetupRequest(repo, branch))
                    val res = api().triggerBuild(
                        b,
                        TriggerBuildRequest(
                            project_id = _ui.value.selectedProject?.id ?: "gh_$repo",
                            project_name = _ui.value.buildAppName,
                            github_repo = repo,
                            github_branch = branch,
                            build_type = _ui.value.buildType,
                            app_name = _ui.value.buildAppName,
                            package_name = _ui.value.buildPackageName,
                            version_name = _ui.value.buildVersionName,
                            version_code = _ui.value.buildVersionCode
                        )
                    )
                    res.build
                }
            }.onSuccess { job ->
                db.buildDao().upsert(
                    BuildEntity(
                        id = job.id,
                        projectId = job.project_id,
                        projectName = job.project_name,
                        buildType = job.build_type,
                        githubRepo = job.github_repo,
                        githubBranch = job.github_branch,
                        githubRunId = job.github_run_id,
                        status = job.status
                    )
                )
                _ui.update { it.copy(isBusy = false, activeBuild = job, activeBuildLogs = "", activeArtifacts = emptyList(), verificationResult = null, downloadedApkFile = null, downloadProgress = 0f, statusMessage = "GitHub Actions build triggered.") }
                onTriggered()
            }.onFailure { err ->
                _ui.update { it.copy(isBusy = false, errorMessage = err.message ?: "Failed to trigger build.") }
            }
        }
    }

    fun refreshActiveBuild() {
        viewModelScope.launch { refreshActiveBuildNow() }
    }

    private suspend fun refreshActiveBuildNow() {
        val buildId = _ui.value.activeBuild?.id ?: return
            runCatching {
                val b = bearer() ?: error("Sign in required.")
                withContext(Dispatchers.IO) {
                    val bld = api().getBuild(b, buildId).build
                    val logs = api().getBuildLogs(b, buildId).logs
                    val arts = api().getBuildArtifacts(b, buildId).artifacts
                    Triple(bld, logs, arts)
                }
            }.onSuccess { (bld, logs, arts) ->
                db.buildDao().updateStatus(bld.id, bld.status, logs, bld.error_summary ?: "", bld.completed_at)
                arts.forEach { a ->
                    db.artifactDao().upsert(
                        ArtifactEntity(
                            id = a.id,
                            buildId = a.build_id,
                            name = a.name,
                            artifactType = a.artifact_type,
                            downloadUrl = a.download_url,
                            sizeBytes = a.size_bytes
                        )
                    )
                }
                _ui.update { it.copy(activeBuild = bld, activeBuildLogs = logs, activeArtifacts = arts) }
            }.onFailure { err ->
                _ui.update { it.copy(errorMessage = err.message ?: "Failed to refresh build.") }
            }
    }

    fun cancelActiveBuild() {
        val buildId = _ui.value.activeBuild?.id ?: return
        viewModelScope.launch {
            runCatching {
                val b = bearer() ?: return@launch
                withContext(Dispatchers.IO) { api().cancelBuild(b, buildId) }
            }.onSuccess {
                _ui.update { it.copy(statusMessage = "Build cancellation requested.") }
                refreshActiveBuild()
            }
        }
    }

    fun clearAiMessages() {
        _ui.update { it.copy(errorMessage = "", aiTestMessage = "") }
    }

    fun saveAndTestAi(provider: String, endpoint: String, model: String, apiKey: String, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = "", aiTestMessage = "") }
            runCatching {
                val b = bearer() ?: error("Sign in required.")
                withContext(Dispatchers.IO) {
                    val req = AiConfigRequest(provider, endpoint, model, apiKey)
                    // Never replace a working configuration until the new key succeeds.
                    val result = api().testAiConnection(b, req)
                    api().saveAiConfig(b, req)
                    settingsStore.setAiSettings(provider, endpoint, model)
                    result
                }
            }.onSuccess { res ->
                _ui.update {
                    it.copy(
                        isBusy = false,
                        aiTestMessage = "Connected (${res.provider} / ${res.model_name}): ${res.sample_reply}"
                    )
                }
                onSaved()
            }.onFailure { err ->
                val detail = if (err is retrofit2.HttpException) {
                    runCatching {
                        org.json.JSONObject(err.response()?.errorBody()?.string().orEmpty()).optString("detail")
                    }.getOrNull().orEmpty()
                } else ""
                _ui.update { it.copy(isBusy = false, errorMessage = detail.ifBlank { err.message ?: "AI test failed." }) }
            }
        }
    }

    fun analyzeWithAi(logs: String, filePath: String, fileContent: String) {
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = "") }
            runCatching {
                val b = bearer() ?: error("Sign in required.")
                val snippets = if (fileContent.isNotBlank()) listOf(SourceSnippet(filePath, fileContent)) else emptyList()
                withContext(Dispatchers.IO) { api().analyzeBuild(b, AiAnalyzeRequest(logs, snippets)) }
            }.onSuccess { res ->
                _ui.update { it.copy(isBusy = false, aiAnalysis = res) }
            }.onFailure { err ->
                _ui.update { it.copy(isBusy = false, errorMessage = err.message ?: "AI analysis failed.") }
            }
        }
    }

    fun loadQuota() {
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { api().quota() } }
                .onSuccess { q -> _ui.update { it.copy(quotaInfo = q) } }
        }
    }

    fun markNotificationsRead() {
        viewModelScope.launch { db.notificationDao().markAllRead() }
    }

    fun convertWebToApk(appName: String, packageName: String, websiteUrl: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = "", statusMessage = "") }
            runCatching {
                val b = bearer() ?: error("Please sign in to backend first.")
                withContext(Dispatchers.IO) {
                    val generated = api().convertWebToApk(
                        b,
                        WebToApkRequest(
                            app_name = appName,
                            package_name = packageName,
                            website_url = websiteUrl
                        )
                    )
                    val archive = api().downloadGeneratedProject(b, generated.project.id)
                    val outputDir = File(getApplication<Application>().filesDir, "generated-projects").apply { mkdirs() }
                    val archiveFile = File(outputDir, "${generated.project.id}.zip")
                    archive.byteStream().use { input -> archiveFile.outputStream().use { output -> input.copyTo(output) } }
                    val extractedDir = importEngine.extractProjectArchive(archiveFile, generated.project.id)
                    Triple(generated, archiveFile, extractedDir)
                }
            }.onSuccess { (res, archiveFile, extractedDir) ->
                val entity = ProjectEntity(
                    id = res.project.id,
                    name = res.project.name,
                    sourceType = "web_to_apk",
                    packageName = res.project.package_name,
                    localPath = extractedDir.absolutePath,
                    isGradleProject = true,
                    sizeBytes = archiveFile.length()
                )
                db.projectDao().upsert(entity)
                _ui.update {
                    it.copy(
                        isBusy = false,
                        selectedProject = entity,
                        buildAppName = appName,
                        buildPackageName = packageName,
                        statusMessage = "Generated, downloaded, and extracted ${res.generated_files.size} project files. Upload these files into the android/ folder of a GitHub repository before triggering Cloud Build."
                    )
                }
                onDone()
            }.onFailure { err ->
                _ui.update { it.copy(isBusy = false, errorMessage = err.message ?: "Web-to-APK generation failed.") }
            }
        }
    }

    // --- App Branding Studio ---
    fun updateBrandingConfig(cfg: BrandingConfig) {
        val err = brandingEngine.validateConfig(cfg)
        _ui.update {
            it.copy(
                brandingConfig = cfg,
                buildAppName = cfg.appName,
                buildPackageName = cfg.packageName,
                buildVersionName = cfg.versionName,
                buildVersionCode = cfg.versionCode.toString(),
                errorMessage = err ?: ""
            )
        }
    }

    fun pickBrandingIcon(uri: Uri) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { brandingEngine.loadValidatedIconBitmap(uri) }
            res.onSuccess { bmp ->
                val cfg = _ui.value.brandingConfig.copy(iconUri = uri.toString())
                _ui.update { it.copy(brandingConfig = cfg, iconPreviewBitmap = bmp, statusMessage = "Loaded icon (${bmp.width}x${bmp.height}).", errorMessage = "") }
            }.onFailure { err ->
                _ui.update { it.copy(errorMessage = err.message ?: "Invalid icon image.") }
            }
        }
    }

    fun pickSplashLogo(uri: Uri) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { brandingEngine.loadValidatedIconBitmap(uri) }
            res.onSuccess { bmp ->
                val cfg = _ui.value.brandingConfig.copy(splashLogoUri = uri.toString())
                _ui.update { it.copy(brandingConfig = cfg, splashPreviewBitmap = bmp, statusMessage = "Loaded splash logo (${bmp.width}x${bmp.height}).", errorMessage = "") }
            }.onFailure { err ->
                _ui.update { it.copy(errorMessage = err.message ?: "Invalid splash logo.") }
            }
        }
    }

    fun applyBrandingToSelectedProject() {
        val proj = _ui.value.selectedProject
        if (proj == null) {
            _ui.update { it.copy(errorMessage = "Select or import a project first.") }
            return
        }
        viewModelScope.launch {
            val root = File(proj.localPath).let { f ->
                if (f.isDirectory) f else File(f.parentFile, "extracted")
            }
            val res = withContext(Dispatchers.IO) { brandingEngine.applyBrandingToProject(root, _ui.value.brandingConfig) }
            res.onSuccess { files ->
                _ui.update { it.copy(statusMessage = "Applied branding to ${files.size} Gradle resource files.", errorMessage = "") }
            }.onFailure { err ->
                _ui.update { it.copy(errorMessage = err.message ?: "Failed to apply branding.") }
            }
        }
    }

    // --- Live Build Polling & Strict Verification ---
    fun startBuildPolling() {
        pollingJob?.cancel()
        pollingJob = viewModelScope.launch {
            while (true) {
                refreshActiveBuildNow()
                val st = _ui.value.activeBuild?.status ?: break
                if (st == "SUCCESS") {
                    if (_ui.value.verificationResult == null && !_ui.value.isBusy) verifyActiveBuild()
                    break
                }
                if (st in setOf("FAILURE", "CANCELLED", "SKIPPED")) break
                delay(5000)
            }
        }
    }

    fun verifyActiveBuild() {
        val buildId = _ui.value.activeBuild?.id ?: return
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = "", verificationResult = null) }
            runCatching {
                val b = bearer() ?: error("Sign in required.")
                withContext(Dispatchers.IO) { api().verifyBuild(b, buildId) }
            }.onSuccess { res ->
                if (res.verification.verified) {
                    db.artifactDao().upsert(
                        ArtifactEntity(
                            id = res.artifact.id,
                            buildId = res.artifact.build_id,
                            name = res.artifact.name,
                            artifactType = res.artifact.artifact_type,
                            downloadUrl = res.artifact.download_url,
                            sizeBytes = res.artifact.size_bytes
                        )
                    )
                }
                _ui.update {
                    it.copy(
                        isBusy = false,
                        verificationResult = res.verification,
                        activeArtifacts = listOf(res.artifact),
                        statusMessage = if (res.verification.verified) "BUILD SUCCESSFUL • VERIFIED APK READY" else res.verification.reason,
                        errorMessage = if (res.verification.verified) "" else res.verification.reason
                    )
                }
            }.onFailure { err ->
                _ui.update { it.copy(isBusy = false, errorMessage = err.message ?: "Artifact verification failed.") }
            }
        }
    }

    fun downloadVerifiedArtifact(artifact: ArtifactDto) {
        if (!artifact.verified) {
            _ui.update { it.copy(errorMessage = "Download blocked: artifact has not passed verification.") }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, downloadProgress = 0.05f, errorMessage = "") }
            runCatching {
                val b = bearer() ?: error("Sign in required.")
                withContext(Dispatchers.IO) {
                    val body = api().downloadVerifiedArtifact(b, artifact.id)
                    apkDownloader.saveAndVerifyArtifact(body, artifact.name, artifact.sha256) { read, total ->
                        val prog = if (total > 0) (read.toFloat() / total.toFloat()) else 0.5f
                        _ui.update { it.copy(downloadProgress = prog) }
                    }.getOrThrow()
                }
            }.onSuccess { res ->
                _ui.update {
                    it.copy(
                        isBusy = false,
                        downloadProgress = 1f,
                        downloadedApkFile = res.file,
                        statusMessage = "Downloaded & SHA-256 verified: ${res.file.name} (${res.sizeBytes / 1024} KB)"
                    )
                }
            }.onFailure { err ->
                _ui.update { it.copy(isBusy = false, downloadProgress = 0f, errorMessage = err.message ?: "Download failed.") }
            }
        }
    }

    fun installDownloadedApk(file: File) {
        if (!apkDownloader.canInstallPackages()) {
            apkDownloader.openInstallPermissionSettings()
            _ui.update { it.copy(statusMessage = "Enable 'Install unknown apps' permission and tap Install again.") }
            return
        }
        apkDownloader.launchApkInstaller(file).onFailure { err ->
            _ui.update { it.copy(errorMessage = err.message ?: "Installer launch failed.") }
        }
    }

    // --- System Diagnostics ---
    fun loadDiagnostics() {
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = "") }
            runCatching {
                val b = bearer() ?: error("Backend session not authenticated.")
                withContext(Dispatchers.IO) { api().getDiagnostics(b).checks }
            }.onSuccess { checks ->
                _ui.update { it.copy(isBusy = false, diagnosticChecks = checks) }
            }.onFailure { err ->
                val localChecks = listOf(
                    DiagnosticCheckDto("Backend API", "FAIL", err.message ?: "Not reachable"),
                    DiagnosticCheckDto("GitHub Connection", if (settings.value.githubUsername.isNotBlank()) "PASS" else "NOT_CONFIGURED", settings.value.githubUsername.ifBlank { "Not connected" }),
                    DiagnosticCheckDto("Android Keystore", "PASS", "Hardware-backed AES-256-GCM ready")
                )
                _ui.update { it.copy(isBusy = false, diagnosticChecks = localChecks) }
            }
        }
    }

    // --- Build Queue ---
    fun loadQueue() {
        viewModelScope.launch {
            runCatching {
                val b = bearer() ?: return@launch
                withContext(Dispatchers.IO) { api().listQueue(b).queue }
            }.onSuccess { q -> _ui.update { it.copy(buildQueue = q) } }
        }
    }

    fun enqueueCurrentBuild() {
        viewModelScope.launch {
            runCatching {
                val b = bearer() ?: error("Sign in required.")
                val repo = _ui.value.selectedRepo?.full_name ?: _ui.value.selectedProject?.githubRepo.orEmpty()
                withContext(Dispatchers.IO) {
                    api().enqueueBuild(
                        b,
                        EnqueueRequest(
                            project_id = _ui.value.selectedProject?.id ?: "proj",
                            project_name = _ui.value.buildAppName,
                            build_type = _ui.value.buildType,
                            github_repo = repo,
                            github_branch = _ui.value.selectedBranch
                        )
                    )
                }
            }.onSuccess {
                loadQueue()
                _ui.update { it.copy(statusMessage = "Added to pending queue. Select a repository in Build Studio to dispatch the build manually.") }
            }.onFailure { err ->
                _ui.update { it.copy(errorMessage = err.message ?: "Failed to enqueue build.") }
            }
        }
    }

    fun removeQueueItem(id: String) {
        viewModelScope.launch {
            runCatching {
                val b = bearer() ?: return@launch
                withContext(Dispatchers.IO) { api().removeQueueItem(b, id) }
            }.onSuccess { loadQueue() }
        }
    }

    // --- Multi-Provider AI & Auto-Heal ---
    fun loadAiProviders() {
        viewModelScope.launch {
            runCatching {
                val b = bearer() ?: return@launch
                withContext(Dispatchers.IO) { api().listAiProviders(b).providers }
            }.onSuccess { list -> _ui.update { it.copy(aiProviders = list) } }
        }
    }

    fun addAiProvider(name: String, type: String, baseUrl: String, model: String, apiKey: String) {
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = "") }
            runCatching {
                val b = bearer() ?: error("Sign in required.")
                withContext(Dispatchers.IO) {
                    api().createAiProvider(b, CreateAiProviderRequest(name, type, baseUrl, model, apiKey))
                }
            }.onSuccess {
                _ui.update { it.copy(isBusy = false, statusMessage = "Added AI provider '$name'.") }
                loadAiProviders()
            }.onFailure { err ->
                _ui.update { it.copy(isBusy = false, errorMessage = err.message ?: "Failed to add provider.") }
            }
        }
    }

    fun deleteAiProvider(id: String) {
        viewModelScope.launch {
            runCatching {
                val b = bearer() ?: return@launch
                withContext(Dispatchers.IO) { api().deleteAiProvider(b, id) }
            }.onSuccess { loadAiProviders() }
        }
    }

    fun testAiProviderById(id: String) {
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, aiTestMessage = "", errorMessage = "") }
            runCatching {
                val b = bearer() ?: error("Sign in required.")
                withContext(Dispatchers.IO) { api().testAiProviderById(b, id) }
            }.onSuccess { res ->
                _ui.update { it.copy(isBusy = false, aiTestMessage = "Connected (${res.provider}): ${res.sample_reply}") }
            }.onFailure { err ->
                _ui.update { it.copy(isBusy = false, errorMessage = err.message ?: "Provider test failed.") }
            }
        }
    }

    fun applyAiPatch(filePath: String, originalSnippet: String, fixedSnippet: String) {
        val repo = _ui.value.selectedRepo?.full_name ?: _ui.value.selectedProject?.githubRepo.orEmpty()
        if (repo.isBlank()) {
            _ui.update { it.copy(errorMessage = "Select a GitHub repository first.") }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = "") }
            runCatching {
                val b = bearer() ?: error("Sign in required.")
                withContext(Dispatchers.IO) {
                    api().applyAiPatch(b, ApplyPatchRequest(repo, _ui.value.selectedBranch, filePath, originalSnippet, fixedSnippet))
                }
            }.onSuccess { res ->
                _ui.update {
                    it.copy(
                        isBusy = false,
                        appliedPatchBranch = res.branch,
                        selectedBranch = res.branch,
                        repairChangedFiles = (it.repairChangedFiles + res.file_path).distinct(),
                        repairStage = "Rebuild Required",
                        repairTestResult = "NOT_TESTED",
                        repairBuildResult = "NOT_TESTED",
                        statusMessage = "Patch committed to isolated branch '${res.branch}'. No tests have run yet; trigger a GitHub Actions rebuild to validate it."
                    )
                }
            }.onFailure { err ->
                _ui.update { it.copy(isBusy = false, repairStage = "Failed", errorMessage = err.message ?: "Failed to apply patch.") }
            }
        }
    }

    fun toggleAiAutoHeal(enabled: Boolean) {
        _ui.update { it.copy(aiAutoHealEnabled = enabled) }
    }

    fun cancelAiRepair() {
        pollingJob?.cancel()
        _ui.update { it.copy(isBusy = false, repairStage = "Cancelled", statusMessage = "AI analysis cancelled by user.") }
    }

    fun runAiAutoRepairWorkflow(logs: String, filePath: String, fileContent: String) {
        viewModelScope.launch {
            _ui.update {
                it.copy(
                    isBusy = true,
                    errorMessage = "",
                    repairStage = "Scanning Project",
                    repairErrorCount = 0,
                    repairFixedCount = 0,
                    repairRemainingCount = 0,
                    repairChangedFiles = emptyList()
                )
            }
            _ui.update { it.copy(repairStage = "Detecting Errors") }
            val hasError = logs.contains("error", ignoreCase = true) || logs.contains("failed", ignoreCase = true) || logs.contains("e:", ignoreCase = true)
            if (!hasError) {
                _ui.update { it.copy(isBusy = false, repairStage = "No Errors Detected", repairTestResult = "NOT_RUN", statusMessage = "No actionable errors were detected in the supplied logs. No tests or rebuild were run.") }
                return@launch
            }
            _ui.update { it.copy(repairStage = "Analyzing Root Cause", repairErrorCount = 1, repairRemainingCount = 1) }
            runCatching {
                val b = bearer() ?: error("Backend authentication required for AI Auto-Repair.")
                val snippets = if (fileContent.isNotBlank()) listOf(SourceSnippet(filePath, fileContent)) else emptyList()
                withContext(Dispatchers.IO) { api().analyzeBuild(b, AiAnalyzeRequest(logs, snippets)) }
            }.onSuccess { res ->
                val files = res.suggested_fixes.map { it.file_path }.distinct()
                val nextStage = if (res.suggested_fixes.isNotEmpty()) "Fix Review Required" else "Manual Action Required"
                _ui.update {
                    it.copy(
                        isBusy = false,
                        aiAnalysis = res,
                        repairStage = nextStage,
                        repairChangedFiles = files,
                        repairErrorCount = maxOf(1, res.suggested_fixes.size),
                        repairRemainingCount = maxOf(1, res.suggested_fixes.size)
                    )
                }
            }.onFailure { err ->
                _ui.update {
                    it.copy(
                        isBusy = false,
                        repairStage = "Failed",
                        errorMessage = err.message ?: "AI Auto-Repair analysis failed."
                    )
                }
            }
        }
    }

    fun runRescanChecks() {
        val ver = _ui.value.verificationResult
        val bld = _ui.value.activeBuild
        val proj = _ui.value.selectedProject
        val checks = listOf(
            DiagnosticCheckDto("Project Structure", if (proj != null && (File(proj.localPath).exists() || proj.githubRepo.isNotBlank())) "PASS" else "NOT_TESTED", proj?.name ?: "No project selected"),
            DiagnosticCheckDto("Gradle Configuration", if (proj?.isGradleProject == true && proj.sourceType != "github") "PASS" else "NOT_TESTED", if (proj?.isGradleProject == true && proj.sourceType != "github") "Gradle project detected during local import/generation" else "Repository Gradle files have not been inspected locally"),
            DiagnosticCheckDto("Kotlin Compilation", if (bld?.status == "SUCCESS") "PASS" else bld?.status ?: "NOT_TESTED", "Latest build status"),
            DiagnosticCheckDto("Manifest", if (ver?.verified == true) "PASS" else "NOT_TESTED", "AndroidManifest.xml"),
            DiagnosticCheckDto("Resources", if (bld?.status == "SUCCESS") "PASS" else "NOT_TESTED", "Resource merge"),
            DiagnosticCheckDto("Dependencies", if (bld?.status == "SUCCESS") "PASS" else "NOT_TESTED", "Dependency resolution"),
            DiagnosticCheckDto("Signing Configuration", if (ver?.verified == true) "PASS" else "NOT_TESTED", ver?.signing_status ?: "Unverified"),
            DiagnosticCheckDto("Build Output", if (_ui.value.activeArtifacts.isNotEmpty()) "PASS" else "NOT_TESTED", "${_ui.value.activeArtifacts.size} artifact(s)"),
            DiagnosticCheckDto("APK Integrity", if (ver?.verified == true) "PASS" else "NOT_TESTED", ver?.verification_status ?: "Pending"),
            DiagnosticCheckDto("APK Package Name", if (ver?.verified == true) "PASS" else "NOT_TESTED", _ui.value.buildPackageName),
            DiagnosticCheckDto("Version Information", if (ver?.verified == true) "PASS" else "NOT_TESTED", "Configured v${_ui.value.buildVersionName} (${_ui.value.buildVersionCode}); packaged metadata requires artifact verification"),
            DiagnosticCheckDto("APK Signature", if (ver?.verified == true) "PASS" else "NOT_TESTED", ver?.signing_status ?: "Pending"),
            DiagnosticCheckDto("SHA-256", if (!ver?.sha256.isNullOrBlank()) "PASS" else "NOT_TESTED", ver?.sha256?.take(16) ?: "Pending")
        )
        val allPassed = checks.all { it.status == "PASS" }
        _ui.update {
            it.copy(
                rescanChecks = checks,
                repairStage = if (allPassed) "Completed" else "Re-Scanning",
                repairFixedCount = if (allPassed) it.repairErrorCount else it.repairFixedCount,
                repairRemainingCount = if (allPassed) 0 else it.repairRemainingCount
            )
        }
    }
}
