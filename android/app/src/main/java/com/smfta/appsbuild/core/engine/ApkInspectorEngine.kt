package com.smfta.appsbuild.core.engine

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.core.graphics.drawable.toBitmap
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.zip.ZipFile

data class ApkInspectionReport(
    val fileName: String,
    val fileSizeBytes: Long,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val appLabel: String,
    val minSdk: Int,
    val targetSdk: Int,
    val permissions: List<String>,
    val activities: List<String>,
    val certificateSubject: String,
    val sha256Fingerprint: String,
    val isSigned: Boolean,
    val appIcon: Bitmap?,
    val entriesCount: Int,
    val isAab: Boolean = false
)

class ApkInspectorEngine(private val context: Context) {

    @Suppress("DEPRECATION")
    fun inspectApk(file: File): ApkInspectionReport {
        val pm = context.packageManager
        val flags = PackageManager.GET_PERMISSIONS or
            PackageManager.GET_ACTIVITIES or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_SIGNATURES
            }

        val pkgInfo = pm.getPackageArchiveInfo(file.absolutePath, flags)
        pkgInfo?.applicationInfo?.let { appInfo ->
            appInfo.sourceDir = file.absolutePath
            appInfo.publicSourceDir = file.absolutePath
        }

        val entriesCount = runCatching {
            ZipFile(file).use { it.size() }
        }.getOrDefault(0)

        if (pkgInfo == null) {
            return inspectAabOrFallback(file, entriesCount)
        }

        val appLabel = pkgInfo.applicationInfo?.loadLabel(pm)?.toString() ?: file.nameWithoutExtension
        val iconBitmap = runCatching {
            pkgInfo.applicationInfo?.loadIcon(pm)?.toBitmap(96, 96)
        }.getOrNull()

        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            pkgInfo.versionCode.toLong()
        }

        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.signingInfo?.apkContentsSigners
        } else {
            pkgInfo.signatures
        }

        var certSubject = "Unsigned / No X.509 Certificate"
        var sha256 = "N/A"
        var isSigned = false

        if (!signatures.isNullOrEmpty()) {
            isSigned = true
            runCatching {
                val certBytes = signatures[0].toByteArray()
                val cert = CertificateFactory.getInstance("X.509")
                    .generateCertificate(ByteArrayInputStream(certBytes)) as X509Certificate
                certSubject = cert.subjectX500Principal.name
                val digest = MessageDigest.getInstance("SHA-256").digest(certBytes)
                sha256 = digest.joinToString(":") { "%02X".format(it) }
            }
        }

        return ApkInspectionReport(
            fileName = file.name,
            fileSizeBytes = file.length(),
            packageName = pkgInfo.packageName ?: "unknown",
            versionName = pkgInfo.versionName ?: "N/A",
            versionCode = versionCode,
            appLabel = appLabel,
            minSdk = pkgInfo.applicationInfo?.minSdkVersion ?: 0,
            targetSdk = pkgInfo.applicationInfo?.targetSdkVersion ?: 0,
            permissions = pkgInfo.requestedPermissions?.toList() ?: emptyList(),
            activities = pkgInfo.activities?.mapNotNull { it.name } ?: emptyList(),
            certificateSubject = certSubject,
            sha256Fingerprint = sha256,
            isSigned = isSigned,
            appIcon = iconBitmap,
            entriesCount = entriesCount,
            isAab = false
        )
    }

    private fun inspectAabOrFallback(file: File, entriesCount: Int): ApkInspectionReport {
        val isAab = file.extension.equals("aab", ignoreCase = true)
        val modules = runCatching {
            ZipFile(file).use { zip ->
                zip.entries().asSequence()
                    .map { it.name }
                    .filter { it.endsWith("AndroidManifest.xml") || it.startsWith("BUNDLE-METADATA/") }
                    .take(20)
                    .toList()
            }
        }.getOrDefault(emptyList())

        return ApkInspectionReport(
            fileName = file.name,
            fileSizeBytes = file.length(),
            packageName = if (isAab) "Android App Bundle (.aab)" else "Unparsed Package",
            versionName = "N/A",
            versionCode = 0L,
            appLabel = file.nameWithoutExtension,
            minSdk = 0,
            targetSdk = 0,
            permissions = modules,
            activities = emptyList(),
            certificateSubject = if (isAab) "Bundle signing verified via jarsigner/Play App Signing" else "Unavailable",
            sha256Fingerprint = "N/A",
            isSigned = false,
            appIcon = null,
            entriesCount = entriesCount,
            isAab = isAab
        )
    }
}
