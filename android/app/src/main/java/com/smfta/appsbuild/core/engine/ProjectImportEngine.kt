package com.smfta.appsbuild.core.engine

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipInputStream

data class ImportResult(
    val id: String,
    val name: String,
    val sourceType: String,
    val packageName: String,
    val localPath: String,
    val isGradleProject: Boolean,
    val isHtmlProject: Boolean,
    val sizeBytes: Long,
    val summary: String
)

class ProjectImportEngine(private val context: Context) {

    companion object {
        private const val MAX_FILE_BYTES = 50L * 1024L * 1024L
    }

    fun getFileName(uri: Uri): String {
        var name = "imported_file"
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) {
                name = cursor.getString(idx) ?: name
            }
        }
        return name
    }

    fun extractProjectArchive(archiveFile: File, projectId: String): File {
        require(archiveFile.isFile && archiveFile.length() in 1..MAX_FILE_BYTES) {
            "Generated project archive is missing, empty, or exceeds 50 MB."
        }
        val root = File(context.filesDir, "projects/$projectId/generated").apply { mkdirs() }
        val canonicalPrefix = root.canonicalPath + File.separator
        var entryCount = 0
        var expandedBytes = 0L
        ZipInputStream(archiveFile.inputStream()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entryCount += 1
                require(entryCount <= 2000) { "Generated ZIP contains too many entries." }
                val normalized = entry.name.replace('\\', '/')
                val pathForCheck = normalized.trimEnd('/')
                require(pathForCheck.isNotBlank() && !normalized.startsWith("/") &&
                    pathForCheck.split('/').none { it == ".." || it.isBlank() }) {
                    "Generated ZIP contains an unsafe path."
                }
                val outputFile = File(root, normalized)
                require(outputFile.canonicalPath.startsWith(canonicalPrefix)) { "Generated ZIP path escaped the project directory." }
                if (entry.isDirectory) {
                    outputFile.mkdirs()
                } else {
                    outputFile.parentFile?.mkdirs()
                    FileOutputStream(outputFile).use { output ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val count = zis.read(buffer)
                            if (count <= 0) break
                            expandedBytes += count
                            require(expandedBytes <= 100L * 1024L * 1024L) { "Generated ZIP expands beyond 100 MB." }
                            output.write(buffer, 0, count)
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        require(File(root, "settings.gradle.kts").isFile && File(root, "app/build.gradle.kts").isFile) {
            "Generated archive is missing required Gradle project files."
        }
        return root
    }

    fun importFromUri(uri: Uri, expectedType: String? = null): Result<ImportResult> {
        return runCatching {
            val fileName = getFileName(uri)
            val safeFileName = fileName.substringAfterLast('/').substringAfterLast('\\')
                .replace(Regex("[^A-Za-z0-9._ -]"), "_")
                .ifBlank { "imported_file" }
            val ext = safeFileName.substringAfterLast('.', "").lowercase()
            val allowed = setOf("zip", "html", "htm", "apk", "aab")
            require(ext in allowed) { "Unsupported file type '.$ext'. Allowed: ${allowed.joinToString()}" }
            if (expectedType != null) {
                val matches = when (expectedType) {
                    "html" -> ext == "html" || ext == "htm" || ext == "zip"
                    else -> ext == expectedType
                }
                require(matches) { "Expected a .$expectedType file, but selected '$fileName'." }
            }

            val id = "prj_${UUID.randomUUID().toString().take(8)}"
            val projectsRoot = File(context.filesDir, "projects/$id").apply { mkdirs() }
            val destFile = File(projectsRoot, safeFileName)

            var totalBytes = 0L
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    val buf = ByteArray(8192)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        totalBytes += read
                        require(totalBytes <= MAX_FILE_BYTES) {
                            "File exceeds 50 MB import limit."
                        }
                        output.write(buf, 0, read)
                    }
                }
            } ?: error("Unable to open selected file.")

            require(totalBytes > 0L) { "Selected file is empty." }

            if (ext in setOf("zip", "apk", "aab")) {
                val header = destFile.inputStream().use { s ->
                    ByteArray(2).also { s.read(it) }
                }
                require(header.size == 2 && header[0] == 'P'.code.toByte() && header[1] == 'K'.code.toByte()) {
                    "Invalid archive: missing ZIP/APK/AAB PK header."
                }
            }

            var isGradle = false
            var isHtml = ext == "html" || ext == "htm"
            var detectedPackage = "com.smfta.${fileName.substringBeforeLast('.').lowercase().replace(Regex("[^a-z0-9]"), "")}"
            var summary = ""

            if (ext == "zip") {
                val extractedDir = File(projectsRoot, "extracted").apply { mkdirs() }
                val canonicalRoot = extractedDir.canonicalPath
                val canonicalPrefix = canonicalRoot + File.separator
                var entryCount = 0
                var expandedBytes = 0L
                ZipInputStream(destFile.inputStream()).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        entryCount += 1
                        require(entryCount <= 2000) { "ZIP contains too many entries (maximum 2000)." }
                        val normalizedName = entry.name.replace('\\', '/')
                        val pathForCheck = normalizedName.trimEnd('/')
                        require(pathForCheck.isNotBlank() && !normalizedName.startsWith("/") &&
                            pathForCheck.split('/').none { it == ".." || it.isBlank() }) {
                            "Blocked unsafe ZIP path traversal entry: ${entry.name}"
                        }
                        val out = File(extractedDir, normalizedName)
                        val canonicalOut = out.canonicalPath
                        require(canonicalOut.startsWith(canonicalPrefix)) {
                            "Blocked unsafe ZIP path traversal entry: ${entry.name}"
                        }
                        if (entry.isDirectory) {
                            out.mkdirs()
                        } else {
                            out.parentFile?.mkdirs()
                            FileOutputStream(out).use { fos ->
                                val buffer = ByteArray(8192)
                                while (true) {
                                    val count = zis.read(buffer)
                                    if (count <= 0) break
                                    expandedBytes += count
                                    require(expandedBytes <= 100L * 1024L * 1024L) {
                                        "ZIP expands beyond the allowed 100 MB extraction limit."
                                    }
                                    fos.write(buffer, 0, count)
                                }
                            }
                            val lower = normalizedName.lowercase()
                            if (lower.endsWith("build.gradle") || lower.endsWith("build.gradle.kts")) {
                                isGradle = true
                            }
                            if (lower.endsWith("index.html") || lower.endsWith(".html")) {
                                isHtml = true
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
                summary = when {
                    isGradle -> "Detected Android Gradle project."
                    isHtml -> "Detected HTML web project."
                    else -> "Extracted ZIP archive (no Gradle or index.html detected at root)."
                }
            } else if (ext == "apk" || ext == "aab") {
                summary = "Binary ${ext.uppercase()} package imported for inspection/tools. Note: APK/AAB files are compiled packages, not recoverable source projects."
                if (ext == "apk") {
                    val info = ApkInspectorEngine(context).inspectApk(destFile)
                    if (info.packageName.isNotBlank()) {
                        detectedPackage = info.packageName
                    }
                }
            } else {
                summary = "HTML file imported and ready for Live Preview."
            }

            ImportResult(
                id = id,
                name = safeFileName.substringBeforeLast('.'),
                sourceType = ext,
                packageName = detectedPackage,
                localPath = destFile.absolutePath,
                isGradleProject = isGradle,
                isHtmlProject = isHtml,
                sizeBytes = totalBytes,
                summary = summary
            )
        }
    }
}
