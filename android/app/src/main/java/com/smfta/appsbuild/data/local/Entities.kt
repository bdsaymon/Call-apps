package com.smfta.appsbuild.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val sourceType: String, // zip, html, apk, aab, github
    val packageName: String,
    val localPath: String,
    val githubRepo: String = "",
    val githubBranch: String = "main",
    val isGradleProject: Boolean = false,
    val isHtmlProject: Boolean = false,
    val sizeBytes: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "builds")
data class BuildEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val projectName: String,
    val buildType: String, // debug_apk, release_apk, release_aab
    val githubRepo: String,
    val githubBranch: String,
    val githubRunId: Long = 0L,
    val status: String, // queued, in_progress, success, failure, cancelled
    val logs: String = "",
    val errorSummary: String = "",
    val startedAt: Long = System.currentTimeMillis(),
    val completedAt: Long = 0L
)

@Entity(tableName = "artifacts")
data class ArtifactEntity(
    @PrimaryKey val id: String,
    val buildId: String,
    val name: String,
    val artifactType: String, // apk, aab
    val downloadUrl: String,
    val localPath: String = "",
    val sizeBytes: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "notifications")
data class NotificationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val message: String,
    val category: String, // build, import, ai, security
    val isRead: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)
