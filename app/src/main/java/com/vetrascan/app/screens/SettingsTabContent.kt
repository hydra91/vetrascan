package com.vetrascan.app.screens

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vetrascan.app.BuildConfig
import com.vetrascan.app.ads.AdMobBannerSlot
import com.vetrascan.app.components.VetraCard
import com.vetrascan.app.data.ScanRepository
import com.vetrascan.app.data.ScannedDoc
import com.vetrascan.app.theme.AppThemeType
import com.vetrascan.app.theme.DocViewMode
import com.vetrascan.app.theme.LocalVetraColors
import com.vetrascan.app.update.UpdateManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val CACHE_FOLDERS = listOf("jpg_exports", "external_pdfs", "pro_scan_shots", "apk_updates")

private suspend fun computeTempCacheBytes(context: Context): Long = withContext(Dispatchers.IO) {
    var total = 0L
    for (folder in CACHE_FOLDERS) {
        val dir = File(context.cacheDir, folder)
        if (dir.exists()) {
            dir.walkTopDown().filter { it.isFile }.forEach { total += it.length() }
        }
    }
    total
}

private suspend fun clearTempCache(context: Context): Long = withContext(Dispatchers.IO) {
    var freed = 0L
    for (folder in CACHE_FOLDERS) {
        val dir = File(context.cacheDir, folder)
        if (dir.exists()) {
            dir.walkBottomUp().forEach { f ->
                if (f.isFile) {
                    freed += f.length()
                    f.delete()
                }
            }
        }
    }
    freed
}

@Composable
fun SettingsTabContent(
    docs: List<ScannedDoc>,
    currentTheme: AppThemeType,
    docViewMode: DocViewMode,
    hasWallpaper: Boolean,
    isAppLockEnabled: Boolean,
    isMaxRefreshRateEnabled: Boolean,
    refreshRateBadge: String,
    isAutoCheckUpdateEnabled: Boolean,
    defaultCompressQuality: Int,
    defaultScanPrefix: String,
    appVersionName: String,
    isCheckingUpdate: Boolean,
    hasAvailableUpdate: Boolean,
    onOpenThemeSheet: () -> Unit,
    onSelectDocViewMode: (DocViewMode) -> Unit,
    onPickWallpaper: () -> Unit,
    onResetWallpaper: () -> Unit,
    onToggleAppLock: (Boolean) -> Unit,
    onToggleMaxRefreshRate: (Boolean) -> Unit,
    onToggleAutoCheckUpdate: (Boolean) -> Unit,
    onSaveDefaultCompressQuality: (Int) -> Unit,
    onSaveDefaultScanPrefix: (String) -> Unit,
    onCheckForUpdate: () -> Unit,
    onOpenSaweria: () -> Unit,
    onOpenGitHubReleases: () -> Unit,
    onNotifyMessage: (String) -> Unit
) {
    val colors = LocalVetraColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var tempCacheBytes by remember { mutableLongStateOf(0L) }
    var isClearingCache by remember { mutableStateOf(false) }
    var showPrefixDialog by remember { mutableStateOf(false) }
    var prefixInput by remember(defaultScanPrefix) { mutableStateOf(defaultScanPrefix) }

    val totalDocsBytes = remember(docs) { docs.sumOf { it.sizeBytes } }

    LaunchedEffect(Unit) {
        tempCacheBytes = computeTempCacheBytes(context)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = 126.dp,
            bottom = 132.dp,
            start = 16.dp,
            end = 16.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Setelan",
                    color = colors.textPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "Atur tampilan, preferensi scan, keamanan, penyimpanan, dan pembaruan aplikasi.",
                    color = colors.textSecondary,
                    fontSize = 12.sp
                )
            }
        }

        // ==================== 1. TAMPILAN & PERFORMA ====================
        item {
            SettingsSectionHeader("Tampilan & Performa")
        }

        item {
            VetraCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    SettingsActionRow(
                        icon = Icons.Rounded.Palette,
                        title = "Tema Aplikasi",
                        subtitle = "${currentTheme.displayName} — ${currentTheme.tagline}",
                        trailing = {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = colors.textSecondary
                            )
                        },
                        onClick = onOpenThemeSheet
                    )

                    HorizontalDivider(
                        color = colors.borderBottom.copy(alpha = 0.55f),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    SettingsActionRow(
                        icon = Icons.Rounded.Image,
                        title = "Wallpaper Latar",
                        subtitle = if (hasWallpaper) {
                            "Wallpaper galeri aktif — ketuk untuk ganti"
                        } else {
                            "Menggunakan gradasi latar bawaan tema"
                        },
                        trailing = {
                            if (hasWallpaper) {
                                TextButton(
                                    onClick = onResetWallpaper,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text("Reset", fontSize = 12.sp)
                                }
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = null,
                                    tint = colors.textSecondary
                                )
                            }
                        },
                        onClick = onPickWallpaper
                    )

                    HorizontalDivider(
                        color = colors.borderBottom.copy(alpha = 0.55f),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    // Tampilan Daftar Dokumen
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            SettingsIconBadge(Icons.Rounded.GridView)
                            Column {
                                Text(
                                    text = "Tampilan Daftar Dokumen",
                                    color = colors.textPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = docViewMode.desc,
                                    color = colors.textSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                DocViewMode.DETAILS to "Detail",
                                DocViewMode.COMPACT to "Ringkas",
                                DocViewMode.GRID_2 to "Grid 2",
                                DocViewMode.GRID_3 to "Grid 3"
                            ).forEach { (mode, lbl) ->
                                val active = docViewMode == mode
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (active) colors.accent else colors.bgPrimary.copy(alpha = 0.45f)
                                        )
                                        .border(
                                            1.dp,
                                            if (active) colors.accent else colors.borderBottom,
                                            RoundedCornerShape(10.dp)
                                        )
                                        .clickable { onSelectDocViewMode(mode) }
                                        .padding(vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = lbl,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (active) Color.White else colors.textPrimary,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(
                        color = colors.borderBottom.copy(alpha = 0.55f),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    SettingsSwitchRow(
                        icon = Icons.Rounded.Speed,
                        title = "Framerate Maksimal ($refreshRateBadge)",
                        subtitle = if (isMaxRefreshRateEnabled) {
                            "Aktif — animasi & scroll memakai Hz tertinggi layar HP"
                        } else {
                            "Standar sistem — aktifkan agar scroll lebih halus"
                        },
                        checked = isMaxRefreshRateEnabled,
                        onCheckedChange = onToggleMaxRefreshRate
                    )
                }
            }
        }

        // ==================== 2. PREFERENSI SCAN & PDF ====================
        item {
            SettingsSectionHeader("Preferensi Scan & PDF")
        }

        item {
            VetraCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    SettingsActionRow(
                        icon = Icons.Rounded.DocumentScanner,
                        title = "Awalan Nama File Scan",
                        subtitle = "Saat ini: ${defaultScanPrefix}_20261220_...pdf",
                        trailing = {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(colors.accent.copy(alpha = 0.14f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "Ubah",
                                    color = colors.accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        },
                        onClick = {
                            prefixInput = defaultScanPrefix
                            showPrefixDialog = true
                        }
                    )

                    HorizontalDivider(
                        color = colors.borderBottom.copy(alpha = 0.55f),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            SettingsIconBadge(Icons.Rounded.Compress)
                            Column {
                                Text(
                                    text = "Kualitas Kompres Default ($defaultCompressQuality%)",
                                    color = colors.textPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = "Nilai awal slider saat membuka dialog Kompres PDF",
                                    color = colors.textSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(25, 50, 60, 75, 85).forEach { pct ->
                                val active = defaultCompressQuality == pct
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (active) colors.accent else colors.bgPrimary.copy(alpha = 0.45f)
                                        )
                                        .border(
                                            1.dp,
                                            if (active) colors.accent else colors.borderBottom,
                                            RoundedCornerShape(10.dp)
                                        )
                                        .clickable { onSaveDefaultCompressQuality(pct) }
                                        .padding(vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "$pct%",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (active) Color.White else colors.textPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // ==================== 3. KEAMANAN & PRIVASI ====================
        item {
            SettingsSectionHeader("Keamanan & Privasi")
        }

        item {
            VetraCard(modifier = Modifier.fillMaxWidth()) {
                SettingsSwitchRow(
                    icon = Icons.Rounded.Fingerprint,
                    title = "Kunci Aplikasi (Sidik Jari / PIN)",
                    subtitle = if (isAppLockEnabled) {
                        "Aktif — minta Sidik Jari/PIN setiap kali aplikasi dibuka"
                    } else {
                        "Lindungi seluruh arsip dokumen dengan sidik jari atau PIN HP"
                    },
                    checked = isAppLockEnabled,
                    onCheckedChange = onToggleAppLock
                )
            }
        }

        // ==================== 4. PENYIMPANAN & CACHE ====================
        item {
            SettingsSectionHeader("Penyimpanan & Cache")
        }

        item {
            VetraCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SettingsIconBadge(Icons.Rounded.Storage)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Arsip Dokumen Tersimpan",
                                color = colors.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = "${docs.size} file PDF • ${ScanRepository.formatSize(totalDocsBytes)} (100% lokal di HP)",
                                color = colors.textSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }

                    HorizontalDivider(
                        color = colors.borderBottom.copy(alpha = 0.55f),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    SettingsActionRow(
                        icon = Icons.Rounded.CleaningServices,
                        title = "Bersihkan Cache Sementara",
                        subtitle = if (tempCacheBytes > 0L) {
                            "Sisa file sementara: ${ScanRepository.formatSize(tempCacheBytes)} (aman, arsip PDF tidak terhapus)"
                        } else {
                            "Cache bersih (0 B) — arsip PDF Anda tetap aman"
                        },
                        trailing = {
                            if (isClearingCache) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.accent
                                )
                            } else {
                                Text(
                                    text = "Bersihkan",
                                    color = if (tempCacheBytes > 0L) colors.accent else colors.textSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        },
                        onClick = {
                            if (!isClearingCache) {
                                scope.launch {
                                    isClearingCache = true
                                    val freed = clearTempCache(context)
                                    tempCacheBytes = computeTempCacheBytes(context)
                                    isClearingCache = false
                                    if (freed > 0L) {
                                        onNotifyMessage("Cache dibersihkan (${ScanRepository.formatSize(freed)})")
                                    } else {
                                        onNotifyMessage("Cache sudah bersih!")
                                    }
                                }
                            }
                        }
                    )
                }
            }
        }

        // ==================== 5. PEMBARUAN & TENTANG ====================
        item {
            SettingsSectionHeader("Pembaruan & Tentang Aplikasi")
        }

        item {
            VetraCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    SettingsSwitchRow(
                        icon = Icons.Rounded.Autorenew,
                        title = "Cek Update Otomatis",
                        subtitle = "Periksa rilis terbaru GitHub saat aplikasi dibuka",
                        checked = isAutoCheckUpdateEnabled,
                        onCheckedChange = onToggleAutoCheckUpdate
                    )

                    HorizontalDivider(
                        color = colors.borderBottom.copy(alpha = 0.55f),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    SettingsActionRow(
                        icon = Icons.Rounded.SystemUpdate,
                        title = "Cek Pembaruan Sekarang",
                        subtitle = when {
                            isCheckingUpdate -> "Memeriksa rilis terbaru di GitHub..."
                            hasAvailableUpdate -> "Versi baru tersedia! Ketuk untuk unduh & pasang APK"
                            else -> "Versi terpasang: v$appVersionName (Build ${BuildConfig.VERSION_CODE})"
                        },
                        trailing = {
                            when {
                                isCheckingUpdate -> {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = colors.accent
                                    )
                                }
                                hasAvailableUpdate -> {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(colors.accent)
                                            .padding(horizontal = 9.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = "BARU",
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                else -> {
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = colors.textSecondary
                                    )
                                }
                            }
                        },
                        onClick = { if (!isCheckingUpdate) onCheckForUpdate() }
                    )

                    HorizontalDivider(
                        color = colors.borderBottom.copy(alpha = 0.55f),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    SettingsActionRow(
                        icon = Icons.Rounded.LocalCafe,
                        iconTint = Color(0xFFF59E0B),
                        title = "Dukung Developer (Buy me a coffee)",
                        subtitle = "Traktir kopi via Saweria untuk mendukung pengembangan VetraScan",
                        trailing = {
                            Icon(
                                imageVector = Icons.Rounded.OpenInNew,
                                contentDescription = null,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = onOpenSaweria
                    )

                    HorizontalDivider(
                        color = colors.borderBottom.copy(alpha = 0.55f),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    SettingsActionRow(
                        icon = Icons.Rounded.Info,
                        title = "Tentang VetraScan Pro",
                        subtitle = "v$appVersionName (Build ${BuildConfig.VERSION_CODE}) • ${UpdateManager.repoSlug}",
                        trailing = {
                            Icon(
                                imageVector = Icons.Rounded.OpenInNew,
                                contentDescription = null,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = onOpenGitHubReleases
                    )
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(4.dp))
            AdMobBannerSlot()
        }
    }

    // Dialog ubah awalan nama file scan default
    if (showPrefixDialog) {
        AlertDialog(
            onDismissRequest = { showPrefixDialog = false },
            title = { Text("Awalan Nama File Scan", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Digunakan otomatis saat Anda menekan tombol Scan Cepat atau Kamera Utama.",
                        fontSize = 12.sp,
                        color = colors.textSecondary
                    )
                    OutlinedTextField(
                        value = prefixInput,
                        onValueChange = { prefixInput = it.take(24) },
                        singleLine = true,
                        label = { Text("Awalan nama (misal: VetraScan, Dokumen)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("VetraScan", "Dokumen", "Scan", "Arsip").forEach { preset ->
                            FilterChip(
                                selected = prefixInput.equals(preset, ignoreCase = true),
                                onClick = { prefixInput = preset },
                                label = { Text(preset, fontSize = 11.sp) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveDefaultScanPrefix(prefixInput)
                        showPrefixDialog = false
                    }
                ) {
                    Text("Simpan")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPrefixDialog = false }) {
                    Text("Batal")
                }
            }
        )
    }
}

@Composable
private fun SettingsSectionHeader(title: String) {
    val colors = LocalVetraColors.current
    Text(
        text = title,
        color = colors.accent,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
    )
}

@Composable
private fun SettingsIconBadge(
    icon: ImageVector,
    tint: Color? = null
) {
    val colors = LocalVetraColors.current
    val resolvedTint = tint ?: colors.accent
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(resolvedTint.copy(alpha = 0.15f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = resolvedTint,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    iconTint: Color? = null,
    trailing: @Composable (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val colors = LocalVetraColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SettingsIconBadge(icon = icon, tint = iconTint)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = colors.textSecondary,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (trailing != null) {
            Spacer(modifier = Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = LocalVetraColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SettingsIconBadge(icon = icon)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = colors.textSecondary,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}
