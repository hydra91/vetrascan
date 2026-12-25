package com.vetrascan.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

data class UpdateReleaseInfo(
    val versionName: String,
    val releaseTitle: String,
    val changelog: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val releasePageUrl: String
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(val release: UpdateReleaseInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersion: String) : UpdateCheckResult()
    data object NoReleaseYet : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

enum class ApkInstallLaunchStatus {
    LAUNCHED,
    NEEDS_UNKNOWN_SOURCES_PERMISSION,
    FAILED
}

object AppUpdater {
    // Ganti GITHUB_REPO jika nama repository di akun GitHub Anda berbeda
    const val GITHUB_OWNER = "hydra91"
    const val GITHUB_REPO = "vetrascan"

    private const val CONNECT_TIMEOUT_MS = 12_000
    private const val READ_TIMEOUT_MS = 20_000
    private const val USER_AGENT = "VetraScan-Android-Updater"

    val latestReleaseApiUrl: String
        get() = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"

    val releasesPageUrl: String
        get() = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases"

    suspend fun checkForUpdate(currentVersionName: String): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(latestReleaseApiUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", USER_AGENT)
                }

                val code = conn.responseCode
                if (code == 404) {
                    return@withContext UpdateCheckResult.NoReleaseYet
                }
                if (code !in 200..299) {
                    return@withContext UpdateCheckResult.Error("HTTP $code dari GitHub")
                }

                val bodyText = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(bodyText)

                val rawTag = json.optString("tag_name", "").trim()
                val remoteVersion = normalizeVersion(rawTag)
                if (remoteVersion.isBlank()) {
                    return@withContext UpdateCheckResult.NoReleaseYet
                }

                val releaseTitle = json.optString("name", "").trim().ifBlank { "VetraScan v$remoteVersion" }
                val changelog = json.optString("body", "").trim()
                    .ifBlank { "Perbaikan stabilitas dan peningkatan performa terbaru." }
                val htmlUrl = json.optString("html_url", releasesPageUrl).trim().ifBlank { releasesPageUrl }

                val assets = json.optJSONArray("assets")
                var apkUrl = ""
                var apkName = "VetraScan-v$remoteVersion.apk"
                var apkSize = 0L

                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkName = name
                            apkUrl = asset.optString("browser_download_url", "")
                            apkSize = asset.optLong("size", 0L)
                            break
                        }
                    }
                }

                if (apkUrl.isBlank()) {
                    return@withContext UpdateCheckResult.Error("Rilis v$remoteVersion belum melampirkan file .apk")
                }

                if (isNewerVersion(remoteVersion, normalizeVersion(currentVersionName))) {
                    UpdateCheckResult.UpdateAvailable(
                        UpdateReleaseInfo(
                            versionName = remoteVersion,
                            releaseTitle = releaseTitle,
                            changelog = changelog,
                            apkDownloadUrl = apkUrl,
                            apkFileName = apkName,
                            apkSizeBytes = apkSize,
                            releasePageUrl = htmlUrl
                        )
                    )
                } else {
                    UpdateCheckResult.UpToDate(normalizeVersion(currentVersionName))
                }
            } catch (e: Exception) {
                UpdateCheckResult.Error(e.localizedMessage ?: "Tidak dapat terhubung ke GitHub")
            } finally {
                conn?.disconnect()
            }
        }

    suspend fun downloadApk(
        context: Context,
        release: UpdateReleaseInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val updatesDir = File(context.cacheDir, "apk_updates").apply { mkdirs() }
            updatesDir.listFiles()?.forEach { old ->
                try {
                    old.delete()
                } catch (_: Exception) {
                    // Abaikan file lama yang sedang dipakai
                }
            }

            val safeName = release.apkFileName
                .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                .ifBlank { "VetraScan_update.apk" }
            val tempFile = File(updatesDir, "$safeName.part")
            val finalFile = File(updatesDir, safeName)

            conn = openFollowingRedirects(release.apkDownloadUrl)
            val responseCode = conn.responseCode
            if (responseCode !in 200..299) {
                return@withContext Result.failure(IllegalStateException("Gagal mengunduh APK (HTTP $responseCode)"))
            }

            val headerLen = conn.contentLengthLong
            val totalBytes = if (headerLen > 0L) headerLen else release.apkSizeBytes

            var downloaded = 0L
            var lastReported = 0L
            val buffer = ByteArray(16 * 1024)

            conn.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (downloaded - lastReported >= 64 * 1024 || (totalBytes > 0L && downloaded >= totalBytes)) {
                            lastReported = downloaded
                            onProgress(downloaded, totalBytes)
                        }
                    }
                    output.flush()
                }
            }

            onProgress(downloaded, if (totalBytes > 0L) totalBytes else downloaded)

            if (!isValidApkFile(tempFile)) {
                tempFile.delete()
                return@withContext Result.failure(IllegalStateException("File unduhan tidak valid (bukan APK utuh)"))
            }

            if (finalFile.exists()) finalFile.delete()
            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }

            Result.success(finalFile)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    fun canInstallPackages(context: Context): Boolean {
        return try {
            context.packageManager.canRequestPackageInstalls()
        } catch (_: Exception) {
            true
        }
    }

    fun openUnknownSourcesSettings(context: Context): Boolean {
        return try {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun launchApkInstall(context: Context, apkFile: File): ApkInstallLaunchStatus {
        if (!apkFile.exists()) return ApkInstallLaunchStatus.FAILED
        if (!canInstallPackages(context)) {
            return ApkInstallLaunchStatus.NEEDS_UNKNOWN_SOURCES_PERMISSION
        }
        return try {
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            ApkInstallLaunchStatus.LAUNCHED
        } catch (_: Exception) {
            ApkInstallLaunchStatus.FAILED
        }
    }

    private fun openFollowingRedirects(initialUrl: String, maxHops: Int = 5): HttpURLConnection {
        var currentUrl = initialUrl
        repeat(maxHops) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/octet-stream")
            }
            val code = conn.responseCode
            if (code in setOf(301, 302, 303, 307, 308)) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("Redirect URL kosong")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("Terlalu banyak redirect saat mengunduh APK")
    }

    private fun isValidApkFile(file: File): Boolean {
        if (!file.exists() || file.length() < 1024L) return false
        return try {
            file.inputStream().use { ins ->
                val b0 = ins.read()
                val b1 = ins.read()
                b0 == 0x50 && b1 == 0x4B // Signature ZIP/APK "PK"
            }
        } catch (_: Exception) {
            false
        }
    }

    fun normalizeVersion(raw: String): String {
        return raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .trim()
    }

    fun isNewerVersion(remote: String, current: String): Boolean {
        val rParts = parseVersionParts(remote)
        val cParts = parseVersionParts(current)
        val maxLen = maxOf(rParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val rv = rParts.getOrElse(i) { 0 }
            val cv = cParts.getOrElse(i) { 0 }
            if (rv != cv) return rv > cv
        }
        return false
    }

    private fun parseVersionParts(version: String): List<Int> {
        val core = version.substringBefore("-").substringBefore("+")
        return core.split(".").map { segment ->
            segment.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }
    }
}
