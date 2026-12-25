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
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.vetrascan.app.data.ScanRepository
import com.vetrascan.app.theme.LocalVetraColors
import com.vetrascan.app.update.AppReleaseInfo
import com.vetrascan.app.update.UpdateManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

private sealed class UpdateUiState {
    object Ready : UpdateUiState()
    data class Downloading(val downloaded: Long, val total: Long) : UpdateUiState()
    data class NeedInstallPermission(val apkFile: File) : UpdateUiState()
    data class ReadyToInstall(val apkFile: File) : UpdateUiState()
    data class Failed(val message: String) : UpdateUiState()
}

@Composable
fun UpdateDialog(
    release: AppReleaseInfo,
    onDismiss: () -> Unit,
    onBeforeExternalIntent: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = LocalVetraColors.current
    val scope = rememberCoroutineScope()

    var uiState by remember(release.tagName) { mutableStateOf<UpdateUiState>(UpdateUiState.Ready) }
    var downloadJob by remember(release.tagName) { mutableStateOf<Job?>(null) }

    fun proceedInstall(apkFile: File) {
        if (!UpdateManager.canRequestPackageInstalls(context)) {
            uiState = UpdateUiState.NeedInstallPermission(apkFile)
            return
        }
        onBeforeExternalIntent()
        val res = UpdateManager.launchApkInstaller(context, apkFile)
        res.onSuccess {
            uiState = UpdateUiState.ReadyToInstall(apkFile)
        }.onFailure { err ->
            uiState = UpdateUiState.Failed(
                err.localizedMessage ?: "Gagal membuka installer Android"
            )
        }
    }

    fun startDownload() {
        downloadJob?.cancel()
        uiState = UpdateUiState.Downloading(0L, release.apkSizeBytes)
        downloadJob = scope.launch {
            try {
                val res = UpdateManager.downloadApk(
                    context = context,
                    release = release,
                    onProgress = { dl, tot ->
                        uiState = UpdateUiState.Downloading(dl, tot)
                    }
                )
                res.onSuccess { apkFile ->
                    proceedInstall(apkFile)
                }.onFailure { err ->
                    if (err !is CancellationException) {
                        uiState = UpdateUiState.Failed(
                            err.localizedMessage ?: "Gagal mengunduh file pembaruan"
                        )
                    }
                }
            } catch (_: CancellationException) {
                uiState = UpdateUiState.Ready
            }
        }
    }

    // Jika pengguna baru pulang dari layar "Izinkan instal aplikasi tak dikenal", langsung lanjut install
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val st = uiState
                if (st is UpdateUiState.NeedInstallPermission &&
                    UpdateManager.canRequestPackageInstalls(context)
                ) {
                    proceedInstall(st.apkFile)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            downloadJob?.cancel()
        }
    }

    val isDownloading = uiState is UpdateUiState.Downloading

    AlertDialog(
        onDismissRequest = {
            if (!isDownloading) onDismiss()
        },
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
                Text("Pembaruan Tersedia", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Kartu Versi
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.accent.copy(alpha = 0.12f))
                        .border(1.dp, colors.accent.copy(alpha = 0.30f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Versi Saat Ini", fontSize = 10.sp, color = colors.textSecondary)
                        Text(
                            text = "v${UpdateManager.currentVersionName()}",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary
                        )
                    }
                    Text("→", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.accent)
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Versi Terbaru", fontSize = 10.sp, color = colors.textSecondary)
                        Text(
                            text = "v${release.versionName}",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = colors.accent
                        )
                    }
                }

                if (release.apkSizeBytes > 0L) {
                    Text(
                        text = "Ukuran file APK: ${ScanRepository.formatSize(release.apkSizeBytes)}",
                        fontSize = 11.sp,
                        color = colors.textSecondary
                    )
                }

                // Catatan Perubahan (Changelog)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Yang Baru:",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp, max = 160.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.surfaceCard.copy(alpha = 0.7f))
                            .border(1.dp, colors.borderBottom, RoundedCornerShape(10.dp))
                            .padding(10.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = release.releaseNotes,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = colors.textPrimary
                        )
                    }
                }

                // Status Unduhan / Izin / Error
                when (val st = uiState) {
                    is UpdateUiState.Downloading -> {
                        val hasTotal = st.total > 0L
                        val progress = if (hasTotal) {
                            (st.downloaded.toFloat() / st.total.toFloat()).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        val pctText = if (hasTotal) "${(progress * 100f).roundToInt()}%" else "..."
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Mengunduh pembaruan...",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.accent
                                )
                                Text(
                                    text = pctText,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.accent
                                )
                            }
                            if (hasTotal) {
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    text = "${ScanRepository.formatSize(st.downloaded)} / ${ScanRepository.formatSize(st.total)}",
                                    fontSize = 11.sp,
                                    color = colors.textSecondary
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                Text(
                                    text = "Terunduh: ${ScanRepository.formatSize(st.downloaded)}",
                                    fontSize = 11.sp,
                                    color = colors.textSecondary
                                )
                            }
                        }
                    }

                    is UpdateUiState.NeedInstallPermission -> {
                        Text(
                            text = "APK sudah selesai diunduh. Aktifkan izin 'Instal aplikasi tidak dikenal' untuk VetraScan di Setelan HP agar pemasangan bisa lanjut otomatis.",
                            fontSize = 12.sp,
                            color = Color(0xFFF59E0B),
                            fontWeight = FontWeight.Medium
                        )
                    }

                    is UpdateUiState.ReadyToInstall -> {
                        Text(
                            text = "Installer Android telah dibuka. Ketuk 'Pasang Sekarang' jika jendela instalasi belum muncul.",
                            fontSize = 12.sp,
                            color = Color(0xFF10B981),
                            fontWeight = FontWeight.Medium
                        )
                    }

                    is UpdateUiState.Failed -> {
                        Text(
                            text = "Gagal: ${st.message}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    UpdateUiState.Ready -> Unit
                }
            }
        },
        confirmButton = {
            when (val st = uiState) {
                UpdateUiState.Ready -> {
                    if (release.apkUrl.isNotBlank()) {
                        Button(onClick = { startDownload() }) {
                            Text("Update Sekarang")
                        }
                    } else {
                        Button(
                            onClick = {
                                onBeforeExternalIntent()
                                UpdateManager.openReleaseInBrowser(context, release.htmlUrl)
                                onDismiss()
                            }
                        ) {
                            Text("Buka GitHub")
                        }
                    }
                }

                is UpdateUiState.Downloading -> {
                    OutlinedButton(
                        onClick = {
                            downloadJob?.cancel()
                            uiState = UpdateUiState.Ready
                        }
                    ) {
                        Text("Batal Unduh")
                    }
                }

                is UpdateUiState.NeedInstallPermission -> {
                    Button(
                        onClick = {
                            onBeforeExternalIntent()
                            UpdateManager.openUnknownSourcesSettings(context)
                        }
                    ) {
                        Text("Buka Setelan Izin")
                    }
                }

                is UpdateUiState.ReadyToInstall -> {
                    Button(onClick = { proceedInstall(st.apkFile) }) {
                        Text("Pasang Sekarang")
                    }
                }

                is UpdateUiState.Failed -> {
                    Button(onClick = { startDownload() }) {
                        Text("Coba Lagi")
                    }
                }
            }
        },
        dismissButton = {
            if (!isDownloading) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (uiState is UpdateUiState.Failed) {
                        TextButton(
                            onClick = {
                                onBeforeExternalIntent()
                                UpdateManager.openReleaseInBrowser(context, release.htmlUrl)
                            }
                        ) {
                            Text("Browser")
                        }
                    }
                    TextButton(onClick = onDismiss) {
                        Text("Nanti")
                    }
                }
            }
        }
    )
}
