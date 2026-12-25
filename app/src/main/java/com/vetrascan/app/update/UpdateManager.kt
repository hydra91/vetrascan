package com.vetrascan.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.vetrascan.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class AppReleaseInfo(
    val versionName: String,
    val tagName: String,
    val releaseNotes: String,
    val apkUrl: String,
    val apkSizeBytes: Long,
    val htmlUrl: String
)

sealed class UpdateCheckOutcome {
    data class Available(val info: AppReleaseInfo) : UpdateCheckOutcome()
    data class UpToDate(val currentVersion: String) : UpdateCheckOutcome()
    data class NoReleaseYet(val repoSlug: String) : UpdateCheckOutcome()
    data class Error(val message: String) : UpdateCheckOutcome()
}

object UpdateManager {
    // Ubah dua baris ini jika nama repository GitHub berbeda
    const val GITHUB_OWNER = "hydra91"
    const val GITHUB_REPO = "vetrascan"

    val repoSlug: String
        get() = "$GITHUB_OWNER/$GITHUB_REPO"

    private val latestReleaseApiUrl: String
        get() = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"

    private const val USER_AGENT = "VetraScan-Android/${BuildConfig.VERSION_NAME}"

    fun currentVersionName(): String = BuildConfig.VERSION_NAME

    fun normalizeVersion(raw: String): String {
        val trimmed = raw.trim().removePrefix("v").removePrefix("V")
        val beforeDash = trimmed.substringBefore("-").substringBefore("+")
        return beforeDash.trim().ifBlank { trimmed }
    }

    fun isRemoteNewer(remoteRaw: String, currentRaw: String = BuildConfig.VERSION_NAME): Boolean {
        val remoteParts = normalizeVersion(remoteRaw)
            .split(".")
            .mapNotNull { it.filter(Char::isDigit).toIntOrNull() }
        val currentParts = normalizeVersion(currentRaw)
            .split(".")
            .mapNotNull { it.filter(Char::isDigit).toIntOrNull() }

        if (remoteParts.isEmpty()) return false
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    fun cleanupOldApks(context: Context) {
        try {
            val dir = File(context.cacheDir, "apk_updates")
            if (dir.exists()) {
                dir.listFiles()?.forEach { it.delete() }
            }
        } catch (_: Exception) {
            // Abaikan error pembersihan cache
        }
    }

    suspend fun checkForUpdate(): UpdateCheckOutcome = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(latestReleaseApiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12_000
                readTimeout = 12_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", USER_AGENT)
            }

            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                return@withContext UpdateCheckOutcome.NoReleaseYet(repoSlug)
            }
            if (code !in 200..299) {
                return@withContext UpdateCheckOutcome.Error("Server GitHub merespons kode $code")
            }

            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)

            val tagName = json.optString("tag_name", "").trim()
            val releaseName = json.optString("name", "").trim()
            val rawVersion = tagName.ifBlank { releaseName }
            val cleanVersion = normalizeVersion(rawVersion).ifBlank { rawVersion }
            val notes = json.optString("body", "").trim()
                .ifBlank { "Pembaruan fitur dan peningkatan stabilitas aplikasi." }
            val htmlUrl = json.optString(
                "html_url",
                "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"
            )

            var apkUrl = ""
            var apkSize = 0L
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name", "")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url", "")
                        apkSize = asset.optLong("size", 0L)
                        break
                    }
                }
            }

            if (isRemoteNewer(cleanVersion, BuildConfig.VERSION_NAME)) {
                UpdateCheckOutcome.Available(
                    AppReleaseInfo(
                        versionName = cleanVersion,
                        tagName = tagName.ifBlank { "v$cleanVersion" },
                        releaseNotes = notes,
                        apkUrl = apkUrl,
                        apkSizeBytes = apkSize,
                        htmlUrl = htmlUrl
                    )
                )
            } else {
                UpdateCheckOutcome.UpToDate(BuildConfig.VERSION_NAME)
            }
        } catch (e: Exception) {
            UpdateCheckOutcome.Error(e.localizedMessage ?: "Gagal memeriksa pembaruan")
        } finally {
            conn?.disconnect()
        }
    }

    private fun openFollowedConnection(initialUrl: String): HttpURLConnection {
        var currentUrl = initialUrl
        var redirects = 0
        while (redirects < 6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", USER_AGENT)
            }
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 || code == 308
            ) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("Redirect URL kosong saat mengunduh APK")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
                redirects++
            } else {
                return conn
            }
        }
        throw IllegalStateException("Terlalu banyak pengalihan saat mengunduh APK")
    }

    suspend fun downloadApk(
        context: Context,
        release: AppReleaseInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            if (release.apkUrl.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException("File .apk tidak ditemukan di rilis GitHub ini")
                )
            }

            val updateDir = File(context.cacheDir, "apk_updates").apply {
                if (exists()) listFiles()?.forEach { it.delete() }
                mkdirs()
            }
            val safeVer = release.versionName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val tmpFile = File(updateDir, "VetraScan_v${safeVer}.apk.tmp")
            val finalFile = File(updateDir, "VetraScan_v${safeVer}.apk")

            conn = openFollowedConnection(release.apkUrl)
            val code = conn.responseCode
            if (code !in 200..299) {
                return@withContext Result.failure(
                    IllegalStateException("Gagal mengunduh APK (HTTP $code)")
                )
            }

            val contentLength = conn.contentLengthLong.takeIf { it > 0L } ?: release.apkSizeBytes
            var downloaded = 0L
            var lastEmit = 0L

            conn.inputStream.use { input ->
                FileOutputStream(tmpFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 100L || (contentLength > 0L && downloaded >= contentLength)) {
                            lastEmit = now
                            onProgress(downloaded, contentLength)
                        }
                    }
                    output.flush()
                }
            }

            if (finalFile.exists()) finalFile.delete()
            if (!tmpFile.renameTo(finalFile)) {
                tmpFile.copyTo(finalFile, overwrite = true)
                tmpFile.delete()
            }

            onProgress(finalFile.length(), finalFile.length())
            Result.success(finalFile)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openUnknownSourcesSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File): Result<Unit> {
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun openReleaseInBrowser(context: Context, url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
