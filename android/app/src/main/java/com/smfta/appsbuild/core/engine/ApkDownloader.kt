package com.smfta.appsbuild.core.engine

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.FileProvider
import okhttp3.ResponseBody
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

data class DownloadedArtifactResult(
    val file: File,
    val sizeBytes: Long,
    val sha256: String,
    val sha256Matched: Boolean
)

class ApkDownloader(private val context: Context) {

    fun saveAndVerifyArtifact(
        body: ResponseBody,
        fileName: String,
        expectedSha256: String,
        onProgress: (Long, Long) -> Unit
    ): Result<DownloadedArtifactResult> = runCatching {
        val targetDir = (context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.filesDir, "artifacts")).apply { mkdirs() }
        val safeName = fileName.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "smfta-artifact.apk" }
        val destFile = File(targetDir, safeName)
        val tempFile = File(targetDir, ".$safeName.download")
        val total = body.contentLength()
        var written = 0L
        val digest = MessageDigest.getInstance("SHA-256")

        try {
            body.byteStream().use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buf = ByteArray(8192)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        digest.update(buf, 0, read)
                        written += read
                        onProgress(written, total)
                    }
                }
            }
            require(written > 0L) { "Downloaded artifact is empty (0 bytes)." }
            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            val matched = expectedSha256.isBlank() || expectedSha256.equals(actualSha, ignoreCase = true)
            require(matched) {
                "SHA-256 checksum mismatch! Expected $expectedSha256, got $actualSha."
            }
            if (destFile.exists()) destFile.delete()
            require(tempFile.renameTo(destFile)) { "Could not finalize downloaded artifact file." }
            DownloadedArtifactResult(destFile, written, actualSha, matched)
        } finally {
            if (tempFile.exists()) tempFile.delete()
        }
    }

    fun canInstallPackages(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else true
    }

    fun openInstallPermissionSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = android.net.Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun launchApkInstaller(apkFile: File): Result<Unit> = runCatching {
        require(apkFile.extension.equals("apk", ignoreCase = true)) {
            "Only .apk files can be installed directly. AAB bundles are for Google Play distribution."
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }
}
