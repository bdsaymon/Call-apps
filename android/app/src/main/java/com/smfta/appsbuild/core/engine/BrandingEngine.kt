package com.smfta.appsbuild.core.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream

data class BrandingConfig(
    val appName: String = "SMFTA Generated App",
    val packageName: String = "com.smfta.generated",
    val versionName: String = "1.0.0",
    val versionCode: Int = 1,
    val description: String = "",
    val splashBgHex: String = "#0B0D12",
    val splashBrandingText: String = "Powered by SMFTA Apps Build",
    val iconUri: String = "",
    val splashLogoUri: String = ""
)

class BrandingEngine(private val context: Context) {

    companion object {
        private val PACKAGE_REGEX = Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$")
    }

    fun validateConfig(cfg: BrandingConfig): String? {
        if (cfg.appName.isBlank()) return "Application display name cannot be empty."
        if (!PACKAGE_REGEX.matches(cfg.packageName.trim())) {
            return "Invalid package name '${cfg.packageName}'. Example: com.company.appname"
        }
        if (cfg.versionName.isBlank()) return "Version name cannot be empty."
        if (cfg.versionCode < 1) return "Version code must be >= 1."
        if (!cfg.splashBgHex.matches(Regex("^#[0-9A-Fa-f]{6}$"))) {
            return "Splash background color must be a 6-digit hex (e.g. #0B0D12)."
        }
        return null
    }

    fun loadValidatedIconBitmap(uri: Uri): Result<Bitmap> = runCatching {
        var name = ""
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) name = c.getString(idx) ?: ""
        }
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext.isNotBlank() && ext !in setOf("png", "webp")) {
            error("Icon format '.$ext' is not supported. Please select a PNG or WEBP image.")
        }
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Unable to read selected image.")
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: error("Failed to decode image as PNG/WEBP.")
        require(bmp.width >= 96 && bmp.height >= 96) {
            "Image dimensions (${bmp.width}x${bmp.height}) are too small. Minimum 96x96 px required."
        }
        bmp
    }

    fun applyBrandingToProject(projectRoot: File, cfg: BrandingConfig): Result<List<String>> = runCatching {
        val err = validateConfig(cfg)
        require(err == null) { err ?: "Invalid branding configuration." }

        val modified = mutableListOf<String>()
        val resDir = File(projectRoot, "app/src/main/res").apply { mkdirs() }
        val valuesDir = File(resDir, "values").apply { mkdirs() }

        // 1. Update strings.xml
        val stringsFile = File(valuesDir, "strings.xml")
        val safeName = cfg.appName.replace("&", "&amp;").replace("<", "&lt;")
        val safeBrand = cfg.splashBrandingText.replace("&", "&amp;").replace("<", "&lt;")
        stringsFile.writeText(
            """
            <resources>
                <string name="app_name">$safeName</string>
                <string name="splash_branding">$safeBrand</string>
            </resources>
            """.trimIndent()
        )
        modified.add("app/src/main/res/values/strings.xml")

        // 2. Write splash colors
        val colorsFile = File(valuesDir, "splash_colors.xml")
        colorsFile.writeText(
            """
            <resources>
                <color name="smfta_splash_bg">${cfg.splashBgHex}</color>
            </resources>
            """.trimIndent()
        )
        modified.add("app/src/main/res/values/splash_colors.xml")

        // 3. Generate adaptive + legacy launcher icons if iconUri is set
        if (cfg.iconUri.isNotBlank()) {
            val bmp = loadValidatedIconBitmap(Uri.parse(cfg.iconUri)).getOrThrow()
            val densities = mapOf(
                "mipmap-mdpi" to 48,
                "mipmap-hdpi" to 72,
                "mipmap-xhdpi" to 96,
                "mipmap-xxhdpi" to 144,
                "mipmap-xxxhdpi" to 192
            )
            densities.forEach { (folder, px) ->
                val dir = File(resDir, folder).apply { mkdirs() }
                val scaled = Bitmap.createScaledBitmap(bmp, px, px, true)
                val outPng = File(dir, "ic_launcher.png")
                FileOutputStream(outPng).use { fos ->
                    scaled.compress(Bitmap.CompressFormat.PNG, 100, fos)
                }
                modified.add("app/src/main/res/$folder/ic_launcher.png")
            }

            // Adaptive icon foreground + XML
            val anyDpi = File(resDir, "mipmap-anydpi-v26").apply { mkdirs() }
            val fgDir = File(resDir, "drawable-nodpi").apply { mkdirs() }
            val fgScaled = Bitmap.createScaledBitmap(bmp, 432, 432, true)
            FileOutputStream(File(fgDir, "ic_launcher_foreground.png")).use { fos ->
                fgScaled.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            File(anyDpi, "ic_launcher.xml").writeText(
                """
                <?xml version="1.0" encoding="utf-8"?>
                <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
                    <background android:drawable="@color/smfta_splash_bg" />
                    <foreground android:drawable="@drawable/ic_launcher_foreground" />
                </adaptive-icon>
                """.trimIndent()
            )
            modified.add("app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml")
        }

        // 4. Save splash logo if provided
        if (cfg.splashLogoUri.isNotBlank()) {
            val splashBmp = loadValidatedIconBitmap(Uri.parse(cfg.splashLogoUri)).getOrThrow()
            val drawDir = File(resDir, "drawable-nodpi").apply { mkdirs() }
            FileOutputStream(File(drawDir, "smfta_splash_logo.png")).use { fos ->
                splashBmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            modified.add("app/src/main/res/drawable-nodpi/smfta_splash_logo.png")
        }

        modified
    }
}
