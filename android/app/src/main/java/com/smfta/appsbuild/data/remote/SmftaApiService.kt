package com.smfta.appsbuild.data.remote

import retrofit2.http.*
import com.google.gson.annotations.SerializedName

data class HealthResponse(val status: String, val service: String, val version: String)
data class QuotaResponse(
    val tier: String,
    val github_actions_free_minutes: Int,
    val max_upload_mb: Int,
    val paid_services_enabled: Boolean
)

data class AuthRequest(val email: String, val password: String, val display_name: String? = null)
data class UserDto(val id: String, val email: String, val display_name: String)
data class AuthResponse(val user: UserDto, val access_token: String)

data class GithubConnectRequest(val token: String, val auth_type: String = "pat")
data class GithubStatusResponse(
    val connected: Boolean,
    val username: String? = null,
    val auth_type: String? = null,
    val scopes: String? = null
)

data class RepoDto(
    val id: Long,
    val name: String,
    val full_name: String,
    @SerializedName("private") val isPrivate: Boolean,
    val default_branch: String,
    val html_url: String
)
data class ReposResponse(val repositories: List<RepoDto>)

data class BranchDto(val name: String, val protected: Boolean)
data class BranchesResponse(val branches: List<BranchDto>)

data class WorkflowSetupRequest(val repo_full_name: String, val branch: String)
data class WorkflowSetupResponse(val configured: Boolean, val path: String, val commit_sha: String)

data class TriggerBuildRequest(
    val project_id: String,
    val project_name: String,
    val github_repo: String,
    val github_branch: String,
    val build_type: String,
    val app_name: String = "",
    val package_name: String = "",
    val version_name: String = "",
    val version_code: String = ""
)

data class BuildStepDto(
    val number: Int = 0,
    val name: String = "",
    val status: String = "UNKNOWN"
)

data class BuildJobDto(
    val id: String,
    val project_id: String,
    val project_name: String,
    val package_name: String? = "",
    val version_name: String? = "1.0.0",
    val version_code: Int? = 1,
    val build_type: String,
    val github_repo: String,
    val github_branch: String,
    val github_run_id: Long,
    val commit_sha: String? = "",
    val status: String,
    val verification_status: String? = "PENDING",
    val steps: List<BuildStepDto>? = emptyList(),
    val logs: String? = "",
    val error_summary: String? = "",
    val started_at: Long = 0L,
    val completed_at: Long = 0L
)
data class TriggerBuildResponse(val build: BuildJobDto)
data class BuildListResponse(val builds: List<BuildJobDto>)
data class BuildLogsResponse(val build_id: String, val logs: String)

data class ArtifactDto(
    val id: String,
    val build_id: String,
    val name: String,
    val artifact_type: String,
    val download_url: String = "",
    val sha256: String = "",
    val signing_status: String = "UNVERIFIED",
    val verified: Boolean = false,
    val size_bytes: Long
)
data class ArtifactsResponse(val artifacts: List<ArtifactDto>)

data class AiConfigRequest(
    val provider: String,
    val endpoint_url: String,
    val model_name: String,
    val api_key: String
)
data class AiTestResponse(val connected: Boolean, val provider: String, val model_name: String, val sample_reply: String)
data class SourceSnippet(val path: String, val content: String)
data class AiAnalyzeRequest(val build_logs: String, val source_files: List<SourceSnippet>)
data class SuggestedFixDto(
    val file_path: String,
    val original_snippet: String,
    val fixed_snippet: String,
    val explanation: String
)
data class AiAnalyzeResponse(
    val diagnosis: String,
    val root_cause: String,
    val suggested_fixes: List<SuggestedFixDto>
)

interface SmftaApiService {
    @GET("health")
    suspend fun health(): HealthResponse

    @GET("api/quota")
    suspend fun quota(): QuotaResponse

    @POST("api/auth/register")
    suspend fun register(@Body body: AuthRequest): AuthResponse

    @POST("api/auth/login")
    suspend fun login(@Body body: AuthRequest): AuthResponse

    @POST("api/auth/logout")
    suspend fun logout(@Header("Authorization") bearer: String): Map<String, Boolean>

    @GET("api/github/status")
    suspend fun githubStatus(@Header("Authorization") bearer: String): GithubStatusResponse

    @POST("api/github/connect")
    suspend fun githubConnect(@Header("Authorization") bearer: String, @Body body: GithubConnectRequest): GithubStatusResponse

    @DELETE("api/github/disconnect")
    suspend fun githubDisconnect(@Header("Authorization") bearer: String): Map<String, Boolean>

    @GET("api/github/repos")
    suspend fun listRepos(@Header("Authorization") bearer: String): ReposResponse

    @GET("api/github/repos/{owner}/{repo}/branches")
    suspend fun listBranches(
        @Header("Authorization") bearer: String,
        @Path("owner") owner: String,
        @Path("repo") repo: String
    ): BranchesResponse

    @POST("api/github/workflow/setup")
    suspend fun setupWorkflow(@Header("Authorization") bearer: String, @Body body: WorkflowSetupRequest): WorkflowSetupResponse

    @POST("api/builds/trigger")
    suspend fun triggerBuild(@Header("Authorization") bearer: String, @Body body: TriggerBuildRequest): TriggerBuildResponse

    @GET("api/builds")
    suspend fun listBuilds(@Header("Authorization") bearer: String): BuildListResponse

    @GET("api/builds/{id}")
    suspend fun getBuild(@Header("Authorization") bearer: String, @Path("id") id: String): TriggerBuildResponse

    @POST("api/builds/{id}/cancel")
    suspend fun cancelBuild(@Header("Authorization") bearer: String, @Path("id") id: String): Map<String, String>

    @GET("api/builds/{id}/logs")
    suspend fun getBuildLogs(@Header("Authorization") bearer: String, @Path("id") id: String): BuildLogsResponse

    @GET("api/builds/{id}/artifacts")
    suspend fun getBuildArtifacts(@Header("Authorization") bearer: String, @Path("id") id: String): ArtifactsResponse

    @POST("api/ai/config")
    suspend fun saveAiConfig(@Header("Authorization") bearer: String, @Body body: AiConfigRequest): Map<String, Any>

    @POST("api/ai/test")
    suspend fun testAiConnection(@Header("Authorization") bearer: String, @Body body: AiConfigRequest): AiTestResponse

    @POST("api/ai/analyze")
    suspend fun analyzeBuild(@Header("Authorization") bearer: String, @Body body: AiAnalyzeRequest): AiAnalyzeResponse

    @POST("api/projects/web-to-apk")
    suspend fun convertWebToApk(@Header("Authorization") bearer: String, @Body body: WebToApkRequest): WebToApkResponse

    @Streaming
    @GET("api/projects/{project_id}/download")
    suspend fun downloadGeneratedProject(@Header("Authorization") bearer: String, @Path("project_id") projectId: String): okhttp3.ResponseBody

    @GET("api/diagnostics")
    suspend fun getDiagnostics(@Header("Authorization") bearer: String): DiagnosticsResponse

    @GET("api/queue")
    suspend fun listQueue(@Header("Authorization") bearer: String): QueueListResponse

    @POST("api/queue")
    suspend fun enqueueBuild(@Header("Authorization") bearer: String, @Body body: EnqueueRequest): Map<String, Any>

    @DELETE("api/queue/{id}")
    suspend fun removeQueueItem(@Header("Authorization") bearer: String, @Path("id") id: String): Map<String, Boolean>

    @GET("api/ai/providers")
    suspend fun listAiProviders(@Header("Authorization") bearer: String): AiProvidersResponse

    @POST("api/ai/providers")
    suspend fun createAiProvider(@Header("Authorization") bearer: String, @Body body: CreateAiProviderRequest): Map<String, Any>

    @DELETE("api/ai/providers/{id}")
    suspend fun deleteAiProvider(@Header("Authorization") bearer: String, @Path("id") id: String): Map<String, Boolean>

    @POST("api/ai/providers/{id}/test")
    suspend fun testAiProviderById(@Header("Authorization") bearer: String, @Path("id") id: String): AiTestResponse

    @POST("api/ai/apply-patch")
    suspend fun applyAiPatch(@Header("Authorization") bearer: String, @Body body: ApplyPatchRequest): ApplyPatchResponse

    @POST("api/builds/{id}/verify")
    suspend fun verifyBuild(@Header("Authorization") bearer: String, @Path("id") id: String): VerifyBuildResponse

    @Streaming
    @GET("api/artifacts/{id}/download")
    suspend fun downloadVerifiedArtifact(@Header("Authorization") bearer: String, @Path("id") id: String): okhttp3.ResponseBody
}

data class DiagnosticCheckDto(val name: String, val status: String, val detail: String)
data class DiagnosticsResponse(val checks: List<DiagnosticCheckDto>)

data class QueueItemDto(
    val id: String,
    val project_id: String,
    val project_name: String,
    val build_type: String,
    val github_repo: String,
    val github_branch: String,
    val position: Int,
    val status: String
)
data class QueueListResponse(val queue: List<QueueItemDto>)
data class EnqueueRequest(
    val project_id: String,
    val project_name: String,
    val build_type: String,
    val github_repo: String,
    val github_branch: String
)

data class AiProviderDto(
    val id: String,
    val name: String,
    val provider_type: String,
    val base_url: String,
    val model_name: String,
    val enabled: Boolean
)
data class AiProvidersResponse(val providers: List<AiProviderDto>)
data class CreateAiProviderRequest(
    val name: String,
    val provider_type: String,
    val base_url: String,
    val model_name: String,
    val api_key: String
)

data class ApplyPatchRequest(
    val github_repo: String,
    val base_branch: String,
    val file_path: String,
    val original_snippet: String,
    val fixed_snippet: String
)
data class ApplyPatchResponse(val applied: Boolean, val branch: String, val file_path: String, val commit_sha: String)

data class VerificationResultDto(
    val verification_status: String,
    val verified: Boolean,
    val reason: String,
    val sha256: String,
    val signing_status: String,
    val size_bytes: Long
)
data class VerifyBuildResponse(val verification: VerificationResultDto, val artifact: ArtifactDto)

data class WebToApkRequest(
    val app_name: String,
    val package_name: String,
    val version_name: String = "1.0.0",
    val version_code: Int = 1,
    val website_url: String = "",
    val html_base64: String = ""
)

data class ProjectDto(
    val id: String,
    val name: String,
    val source_type: String,
    val package_name: String
)

data class WebToApkResponse(
    val project: ProjectDto,
    val generated_files: List<String>
)
