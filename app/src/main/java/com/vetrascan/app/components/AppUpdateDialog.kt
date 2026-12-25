package com.vetrascan.app.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vetrascan.app.data.ScanRepository
import com.vetrascan.app.theme.LocalVetraColors
import com.vetrascan.app.update.ApkInstallLaunchStatus
import com.vetrascan.app.update.AppUpdater
import com.vetrascan.app.update.UpdateReleaseInfo
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

@Composable
fun AppUpdateDialog(
    currentVersion: String,
    release: UpdateReleaseInfo,
    onDismiss: () -> Unit,
    onBeforeExternalIntent: () -> Unit,
    onOpenBrowser: (String) -> Unit
) {
    val context = LocalContext.current
    val colors = LocalVetraColors.current
    val scope = rememberCoroutineScope()

    var isDownloading by remember(release.versionName) { mutableStateOf(false) }
    var downloadedBytes by remember(release.versionName) { mutableLongStateOf(0L) }
    var totalBytes by remember(release.versionName) { mutableLongStateOf(release.apkSizeBytes) }
    var downloadedApk by remember(release.versionName) { mutableStateOf<File?>(null) }
    var needsInstallPermission by remember(release.versionName) { mutableStateOf(false) }
    var errorMessage by remember(release.versionName) { mutableStateOf<String?>(null) }

    fun triggerInstall(apkFile: File) {
        onBeforeExternalIntent()
        when (AppUpdater.launchApkInstall(context, apkFile)) {
            ApkInstallLaunchStatus.LAUNCHED -> {
                needsInstallPermission = false
                errorMessage = null
            }
            ApkInstallLaunchStatus.NEEDS_UNKNOWN_SOURCES_PERMISSION -> {
                needsInstallPermission = true
                errorMessage = null
            }
            ApkInstallLaunchStatus.FAILED -> {
                errorMessage = "Tidak bisa membuka installer Android. Coba unduh lewat browser."
            }
        }
    }

    fun startDownload() {
        if (isDownloading) return
        isDownloading = true
        errorMessage = null
        needsInstallPermission = false
        downloadedBytes = 0L
        totalBytes = release.apkSizeBytes

        scope.launch {
            val res = AppUpdater.downloadApk(
                context = context,
                release = release,
                onProgress = { dl, total ->
                    downloadedBytes = dl
                    if (total > 0L) totalBytes = total
                }
            )
            isDownloading = false
            res.onSuccess { apkFile ->
                downloadedApk = apkFile
                triggerInstall(apkFile)
            }.onFailure { err ->
                errorMessage = err.localizedMessage ?: "Gagal mengunduh file APK."
            }
        }
    }

    val progressFraction = if (totalBytes > 0L) {
        (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val progressPct = (progressFraction * 100f).roundToInt()

    AlertDialog(
        onDismissRequest = { if (!isDownloading) onDismiss() },
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = colors.accent
                )
                Text("Update Tersedia!", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Badge Versi & Ukuran APK
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.accent.copy(alpha = 0.12f))
                        .border(1.dp, colors.accent.copy(alpha = 0.30f), RoundedCornerShape(12.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = release.releaseTitle,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = colors.textPrimary
                    )
                    val sizeText = if (release.apkSizeBytes > 0L) {
                        " • ${ScanRepository.formatSize(release.apkSizeBytes)}"
                    } else {
                        ""
                    }
                    Text(
                        text = "v$currentVersion → v${release.versionName}$sizeText",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.accent
                    )
                }

                // Catatan Perubahan (Changelog)
                Text(
                    text = "Apa yang baru:",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textSecondary
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp, max = 160.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.surfaceCard.copy(alpha = 0.65f))
                        .border(1.dp, colors.borderBottom, RoundedCornerShape(10.dp))
                        .padding(10.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = release.changelog,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = colors.textPrimary
                    )
                }

                // Progress bar saat sedang mengunduh
                if (isDownloading) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Mengunduh APK...",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary
                            )
                            Text(
                                text = if (totalBytes > 0L) "$progressPct%" else ScanRepository.formatSize(downloadedBytes),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.accent
                            )
                        }
                        if (totalBytes > 0L) {
                            LinearProgressIndicator(
                                progress = { progressFraction },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = "${ScanRepository.formatSize(downloadedBytes)} / ${ScanRepository.formatSize(totalBytes)}",
                                fontSize = 11.sp,
                                color = colors.textSecondary
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }

                // Panduan izin Install Unknown Apps jika belum diizinkan
                if (needsInstallPermission) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0x22F59E0B))
                            .border(1.dp, Color(0x88F59E0B), RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "APK sudah selesai diunduh! Aktifkan izin \"Izinkan dari sumber ini\" untuk VetraScan, lalu kembali dan tekan Pasang Sekarang.",
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                            color = colors.textPrimary
                        )
                        OutlinedButton(
                            onClick = {
                                onBeforeExternalIntent()
                                AppUpdater.openUnknownSourcesSettings(context)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Buka Pengaturan Izin Install", fontSize = 12.sp)
                        }
                    }
                }

                // Pesan error jika unduhan/install gagal
                errorMessage?.let { err ->
                    Text(
                        text = err,
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        },
        confirmButton = {
            val readyApk = downloadedApk
            when {
                isDownloading -> {
                    Button(onClick = {}, enabled = false) {
                        Text("Mengunduh...")
                    }
                }
                readyApk != null && readyApk.exists() -> {
                    Button(onClick = { triggerInstall(readyApk) }) {
                        Text("Pasang Sekarang")
                    }
                }
                else -> {
                    Button(onClick = { startDownload() }) {
                        Text("Update Sekarang")
                    }
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (!isDownloading && errorMessage != null) {
                    TextButton(
                        onClick = {
                            onBeforeExternalIntent()
                            onOpenBrowser(release.releasePageUrl)
                        }
                    ) {
                        Text("Browser")
                    }
                }
                TextButton(
                    onClick = onDismiss,
                    enabled = !isDownloading
                ) {
                    Text("Nanti")
                }
            }
        }
    )
}
