package com.vetrascan.app.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vetrascan.app.ads.AdMobBannerSlot
import com.vetrascan.app.components.FloatingGlassBar
import com.vetrascan.app.components.PdfCompressDialog
import com.vetrascan.app.components.PdfToJpgDialog
import com.vetrascan.app.components.VetraCard
import com.vetrascan.app.components.VetraMeshBackground
import com.vetrascan.app.components.WatermarkConfigDialog
import com.vetrascan.app.data.CompressLevel
import com.vetrascan.app.data.JpgQuality
import com.vetrascan.app.data.PdfToolsEngine
import com.vetrascan.app.data.ScanRepository
import com.vetrascan.app.data.ScannedDoc
import com.vetrascan.app.data.WatermarkConfig
import com.vetrascan.app.theme.AppThemeType
import com.vetrascan.app.theme.DocSortMode
import com.vetrascan.app.theme.DocViewMode
import com.vetrascan.app.theme.LocalVetraColors
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
import java.util.Locale

enum class PdfToolAction {
    PDF_TO_JPG, ORGANIZE_PAGES, MERGE, SPLIT, COMPRESS, SIGN, WATERMARK, OCR, LOCK
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    docs: List<ScannedDoc>,
    folders: List<String>,
    currentTheme: AppThemeType,
    docViewMode: DocViewMode,
    wallpaperBitmap: ImageBitmap?,
    isAppLockEnabled: Boolean,
    isMaxRefreshRateEnabled: Boolean,
    refreshRateBadge: String,
    onToggleAppLock: (Boolean) -> Unit,
    onToggleMaxRefreshRate: (Boolean) -> Unit,
    onSelectTheme: (AppThemeType) -> Unit,
    onSelectDocViewMode: (DocViewMode) -> Unit,
    onPickWallpaper: () -> Unit,
    onResetWallpaper: () -> Unit,
    onStartScan: (prefix: String, pageLimit: Int, folderName: String) -> Unit,
    onStartProCameraScan: (folderName: String) -> Unit,
    onPickImagesToPdf: (folderName: String) -> Unit,
    onOpenExternalPdfPicker: () -> Unit,
    onOpenDoc: (ScannedDoc) -> Unit,
    onShareDoc: (ScannedDoc) -> Unit,
    onRenameDoc: (ScannedDoc, String) -> Unit,
    onDeleteDoc: (ScannedDoc) -> Unit,
    onDeleteDocs: (List<ScannedDoc>) -> Unit,
    onShareDocs: (List<ScannedDoc>) -> Unit,
    onMoveDocToFolder: (ScannedDoc, String) -> Unit,
    onMoveDocsToFolder: (List<ScannedDoc>, String) -> Unit,
    onCreateFolder: (String) -> Unit,
    onDeleteFolder: (String) -> Unit,
    onExportPdfToJpg: (ScannedDoc, List<Int>, JpgQuality) -> Unit,
    onOpenPageOrganizer: (ScannedDoc) -> Unit,
    onMergePdfs: (List<ScannedDoc>, String) -> Unit,
    onSplitPdf: (ScannedDoc, List<Int>, String) -> Unit,
    onCompressPdf: (ScannedDoc, Int) -> Unit,
    onOpenSignScreen: (ScannedDoc) -> Unit,
    onApplyWatermark: (ScannedDoc, WatermarkConfig) -> Unit,
    onRunOcr: (ScannedDoc) -> Unit,
    onLockPdf: (ScannedDoc, String) -> Unit,
    onOpenSaweria: () -> Unit,
    isAutoCheckUpdateEnabled: Boolean,
    defaultCompressQuality: Int,
    defaultScanPrefix: String,
    onToggleAutoCheckUpdate: (Boolean) -> Unit,
    onSaveDefaultCompressQuality: (Int) -> Unit,
    onSaveDefaultScanPrefix: (String) -> Unit,
    appVersionName: String,
    isCheckingUpdate: Boolean,
    hasAvailableUpdate: Boolean,
    onCheckForUpdate: () -> Unit,
    onOpenGitHubReleases: () -> Unit,
    onNotifyMessage: (String) -> Unit
) {
    val colors = LocalVetraColors.current
    val hazeState = remember { HazeState() }

    // Tab: 0 = Beranda, 1 = Folder, 2 = Alat PDF, 3 = Setelan
    var selectedTab by remember { mutableIntStateOf(0) }
    var activeFolderFilter by remember { mutableStateOf<String?>(null) }

    // Mode urutkan & menu pilihan tampilan
    var sortMode by remember { mutableStateOf(DocSortMode.NEWEST) }
    var showViewModeMenu by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }

    // State Multi-Select langsung dari Beranda (tekan lama atau tombol Pilih)
    var selectedDocPaths by remember { mutableStateOf<List<String>>(emptyList()) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var showBatchMoveDialog by remember { mutableStateOf(false) }
    var showBatchMergeDialog by remember { mutableStateOf(false) }
    var batchMergeName by remember { mutableStateOf("") }

    val isSelectionMode = selectedDocPaths.isNotEmpty()

    LaunchedEffect(docs) {
        val valid = docs.map { it.file.absolutePath }.toSet()
        if (selectedDocPaths.any { it !in valid }) {
            selectedDocPaths = selectedDocPaths.filter { it in valid }
        }
    }

    BackHandler(enabled = isSelectionMode) {
        selectedDocPaths = emptyList()
    }

    fun toggleSelectDoc(doc: ScannedDoc) {
        val path = doc.file.absolutePath
        selectedDocPaths = if (path in selectedDocPaths) {
            selectedDocPaths - path
        } else {
            selectedDocPaths + path
        }
    }

    var showThemeSheet by remember { mutableStateOf(false) }
    var isSearching by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    // Dialog manajemen dokumen & folder
    var renameTarget by remember { mutableStateOf<ScannedDoc?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var moveTarget by remember { mutableStateOf<ScannedDoc?>(null) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var newFolderInput by remember { mutableStateOf("") }

    // Dialog PDF Toolkit
    var activeToolDialog by remember { mutableStateOf<PdfToolAction?>(null) }
    var selectedForMerge by remember { mutableStateOf<List<ScannedDoc>>(emptyList()) }
    var mergeNameInput by remember { mutableStateOf("") }

    var pickedDocForTool by remember { mutableStateOf<ScannedDoc?>(null) }
    var selectedSplitPages by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var splitNameInput by remember { mutableStateOf("") }
    var lockPasswordInput by remember { mutableStateOf("") }

    val unlockedDocs = remember(docs) { docs.filter { !it.isLocked } }

    val filteredDocs = remember(docs, searchQuery, activeFolderFilter, sortMode) {
        val base = docs.filter { d ->
            val matchFolder = activeFolderFilter == null || d.folderName == activeFolderFilter
            val matchSearch = searchQuery.isBlank() || d.name.contains(searchQuery.trim(), ignoreCase = true)
            matchFolder && matchSearch
        }
        when (sortMode) {
            DocSortMode.NEWEST -> base.sortedByDescending { it.lastModified }
            DocSortMode.NAME_ASC -> base.sortedBy { it.name.lowercase(Locale.getDefault()) }
            DocSortMode.SIZE_DESC -> base.sortedByDescending { it.sizeBytes }
        }
    }

    val selectedDocsList = remember(docs, selectedDocPaths) {
        val map = docs.associateBy { it.file.absolutePath }
        selectedDocPaths.mapNotNull { map[it] }
    }
    val selectedUnlockedDocs = remember(selectedDocsList) {
        selectedDocsList.filter { !it.isLocked }
    }

    val currentViewIcon = when (docViewMode) {
        DocViewMode.DETAILS -> Icons.Rounded.ViewAgenda
        DocViewMode.COMPACT -> Icons.Rounded.ViewHeadline
        DocViewMode.GRID_2 -> Icons.Rounded.GridView
        DocViewMode.GRID_3 -> Icons.Rounded.Apps
    }

    Box(modifier = Modifier.fillMaxSize()) {

        // LAYER 1: Konten Scroll & Background (Sumber Efek Kaca)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .haze(state = hazeState)
        ) {
            VetraMeshBackground(wallpaperBitmap = wallpaperBitmap)

            when (selectedTab) {
                0 -> {
                    // TAB BERANDA
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            top = 126.dp,
                            bottom = 132.dp,
                            start = 16.dp,
                            end = 16.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(
                            when (docViewMode) {
                                DocViewMode.COMPACT -> 7.dp
                                DocViewMode.GRID_3 -> 8.dp
                                DocViewMode.GRID_2 -> 10.dp
                                DocViewMode.DETAILS -> 12.dp
                            }
                        )
                    ) {
                        item {
                            QuickToolsRow(
                                onScanQuick = { onStartScan(defaultScanPrefix, 50, activeFolderFilter ?: "") },
                                onScanProHd = { onStartProCameraScan(activeFolderFilter ?: "") },
                                onImagesToPdf = { onPickImagesToPdf(activeFolderFilter ?: "") },
                                onOpenExternalPdf = onOpenExternalPdfPicker,
                                onScanKtp = { onStartScan("KTP", 2, activeFolderFilter ?: "") },
                                onPdfToJpg = {
                                    pickedDocForTool = null
                                    activeToolDialog = PdfToolAction.PDF_TO_JPG
                                },
                                onOrganizePages = {
                                    pickedDocForTool = null
                                    activeToolDialog = PdfToolAction.ORGANIZE_PAGES
                                },
                                onWatermark = {
                                    pickedDocForTool = null
                                    activeToolDialog = PdfToolAction.WATERMARK
                                },
                                onMerge = {
                                    selectedForMerge = emptyList()
                                    mergeNameInput = ""
                                    activeToolDialog = PdfToolAction.MERGE
                                },
                                onSign = {
                                    pickedDocForTool = null
                                    activeToolDialog = PdfToolAction.SIGN
                                },
                                onOcr = {
                                    pickedDocForTool = null
                                    activeToolDialog = PdfToolAction.OCR
                                },
                                onLock = {
                                    pickedDocForTool = null
                                    lockPasswordInput = ""
                                    activeToolDialog = PdfToolAction.LOCK
                                }
                            )

                            Spacer(modifier = Modifier.height(10.dp))
                            AdMobBannerSlot()

                            if (folders.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(12.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    item {
                                        FilterChip(
                                            selected = activeFolderFilter == null,
                                            onClick = { activeFolderFilter = null },
                                            label = { Text("Semua") }
                                        )
                                    }
                                    item {
                                        FilterChip(
                                            selected = activeFolderFilter == "",
                                            onClick = { activeFolderFilter = "" },
                                            label = { Text("Utama") }
                                        )
                                    }
                                    items(folders) { folder ->
                                        FilterChip(
                                            selected = activeFolderFilter == folder,
                                            onClick = { activeFolderFilter = folder },
                                            label = { Text(folder) }
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            // HEADER DOKUMEN + TOMBOL GANTI TAMPILAN (DETAIL / RINGKAS / GRID 2 / GRID 3) + URUTKAN
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (activeFolderFilter.isNullOrBlank()) "Dokumen Saya" else "Folder: $activeFolderFilter",
                                        color = colors.textPrimary,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${filteredDocs.size} file • ${sortMode.label}",
                                        color = colors.textSecondary,
                                        fontSize = 12.sp
                                    )
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // Tombol Masuk Mode Multi-Pilih
                                    if (filteredDocs.isNotEmpty()) {
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(
                                                    if (isSelectionMode) colors.accent.copy(alpha = 0.22f)
                                                    else colors.surfaceCard
                                                )
                                                .border(
                                                    1.dp,
                                                    if (isSelectionMode) colors.accent else colors.borderTop.copy(alpha = 0.45f),
                                                    RoundedCornerShape(12.dp)
                                                )
                                                .clickable {
                                                    selectedDocPaths = if (isSelectionMode) {
                                                        emptyList()
                                                    } else {
                                                        listOf(filteredDocs.first().file.absolutePath)
                                                    }
                                                }
                                                .padding(horizontal = 9.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Checklist,
                                                contentDescription = "Pilih Banyak",
                                                tint = if (isSelectionMode) colors.accent else colors.textPrimary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }

                                    // Tombol Urutkan
                                    Box {
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(colors.surfaceCard)
                                                .border(1.dp, colors.borderTop.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                                .clickable { showSortMenu = true }
                                                .padding(horizontal = 9.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Sort,
                                                contentDescription = "Urutkan",
                                                tint = colors.textPrimary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = showSortMenu,
                                            onDismissRequest = { showSortMenu = false }
                                        ) {
                                            DocSortMode.entries.forEach { sm ->
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            text = sm.label,
                                                            fontWeight = if (sm == sortMode) FontWeight.Bold else FontWeight.Normal,
                                                            color = if (sm == sortMode) colors.accent else colors.textPrimary
                                                        )
                                                    },
                                                    trailingIcon = if (sm == sortMode) {
                                                        { Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.accent) }
                                                    } else null,
                                                    onClick = {
                                                        sortMode = sm
                                                        showSortMenu = false
                                                    }
                                                )
                                            }
                                        }
                                    }

                                    // Tombol Pilih Jenis Tampilan (Detail / Ringkas / Grid 2 / Grid 3)
                                    Box {
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(colors.accent.copy(alpha = 0.16f))
                                                .border(1.dp, colors.accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                                .clickable { showViewModeMenu = true }
                                                .padding(horizontal = 10.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = currentViewIcon,
                                                contentDescription = "Jenis Tampilan",
                                                tint = colors.accent,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(5.dp))
                                            Text(
                                                text = when (docViewMode) {
                                                    DocViewMode.DETAILS -> "Detail"
                                                    DocViewMode.COMPACT -> "Ringkas"
                                                    DocViewMode.GRID_2 -> "Grid 2"
                                                    DocViewMode.GRID_3 -> "Grid 3"
                                                },
                                                color = colors.accent,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = showViewModeMenu,
                                            onDismissRequest = { showViewModeMenu = false }
                                        ) {
                                            DocViewMode.entries.forEach { vm ->
                                                val isActive = vm == docViewMode
                                                val vmIcon = when (vm) {
                                                    DocViewMode.DETAILS -> Icons.Rounded.ViewAgenda
                                                    DocViewMode.COMPACT -> Icons.Rounded.ViewHeadline
                                                    DocViewMode.GRID_2 -> Icons.Rounded.GridView
                                                    DocViewMode.GRID_3 -> Icons.Rounded.Apps
                                                }
                                                DropdownMenuItem(
                                                    text = {
                                                        Column {
                                                            Text(
                                                                text = vm.label,
                                                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                                                color = if (isActive) colors.accent else colors.textPrimary,
                                                                fontSize = 14.sp
                                                            )
                                                            Text(
                                                                text = vm.desc,
                                                                color = colors.textSecondary,
                                                                fontSize = 11.sp
                                                            )
                                                        }
                                                    },
                                                    leadingIcon = {
                                                        Icon(
                                                            imageVector = vmIcon,
                                                            contentDescription = null,
                                                            tint = if (isActive) colors.accent else colors.textSecondary
                                                        )
                                                    },
                                                    trailingIcon = if (isActive) {
                                                        { Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.accent) }
                                                    } else null,
                                                    onClick = {
                                                        onSelectDocViewMode(vm)
                                                        showViewModeMenu = false
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (filteredDocs.isEmpty()) {
                            item {
                                EmptyDocumentsCard(
                                    isFiltered = searchQuery.isNotBlank() || activeFolderFilter != null,
                                    onScanNow = { onStartScan(defaultScanPrefix, 50, activeFolderFilter ?: "") },
                                    onOpenPdfFromPhone = onOpenExternalPdfPicker
                                )
                            }
                        } else {
                            when (docViewMode) {
                                DocViewMode.DETAILS -> {
                                    items(filteredDocs, key = { "d_${it.file.absolutePath}" }) { doc ->
                                        DocumentCardItem(
                                            doc = doc,
                                            isSelectionMode = isSelectionMode,
                                            isSelected = doc.file.absolutePath in selectedDocPaths,
                                            onClick = {
                                                if (isSelectionMode) toggleSelectDoc(doc) else onOpenDoc(doc)
                                            },
                                            onLongClick = { toggleSelectDoc(doc) },
                                            onShare = { onShareDoc(doc) },
                                            onExportJpg = {
                                                pickedDocForTool = doc
                                                activeToolDialog = PdfToolAction.PDF_TO_JPG
                                            },
                                            onOrganizePages = { onOpenPageOrganizer(doc) },
                                            onOcr = { onRunOcr(doc) },
                                            onSign = { onOpenSignScreen(doc) },
                                            onWatermark = {
                                                pickedDocForTool = doc
                                                activeToolDialog = PdfToolAction.WATERMARK
                                            },
                                            onMoveFolder = { moveTarget = doc },
                                            onRename = {
                                                renameTarget = doc
                                                renameInput = doc.name.removeSuffix(".pdf")
                                            },
                                            onDelete = { onDeleteDoc(doc) }
                                        )
                                    }
                                }

                                DocViewMode.COMPACT -> {
                                    items(filteredDocs, key = { "c_${it.file.absolutePath}" }) { doc ->
                                        CompactDocumentRowItem(
                                            doc = doc,
                                            isSelectionMode = isSelectionMode,
                                            isSelected = doc.file.absolutePath in selectedDocPaths,
                                            onClick = {
                                                if (isSelectionMode) toggleSelectDoc(doc) else onOpenDoc(doc)
                                            },
                                            onLongClick = { toggleSelectDoc(doc) },
                                            onShare = { onShareDoc(doc) },
                                            onExportJpg = {
                                                pickedDocForTool = doc
                                                activeToolDialog = PdfToolAction.PDF_TO_JPG
                                            },
                                            onOrganizePages = { onOpenPageOrganizer(doc) },
                                            onOcr = { onRunOcr(doc) },
                                            onSign = { onOpenSignScreen(doc) },
                                            onWatermark = {
                                                pickedDocForTool = doc
                                                activeToolDialog = PdfToolAction.WATERMARK
                                            },
                                            onMoveFolder = { moveTarget = doc },
                                            onRename = {
                                                renameTarget = doc
                                                renameInput = doc.name.removeSuffix(".pdf")
                                            },
                                            onDelete = { onDeleteDoc(doc) }
                                        )
                                    }
                                }

                                DocViewMode.GRID_2 -> {
                                    val rows = filteredDocs.chunked(2)
                                    items(rows, key = { row -> "g2_${row.joinToString("|") { it.file.absolutePath }}" }) { rowDocs ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            rowDocs.forEach { doc ->
                                                GridDocumentCardItem(
                                                    doc = doc,
                                                    compactGrid = false,
                                                    isSelectionMode = isSelectionMode,
                                                    isSelected = doc.file.absolutePath in selectedDocPaths,
                                                    modifier = Modifier.weight(1f),
                                                    onClick = {
                                                        if (isSelectionMode) toggleSelectDoc(doc) else onOpenDoc(doc)
                                                    },
                                                    onLongClick = { toggleSelectDoc(doc) },
                                                    onShare = { onShareDoc(doc) },
                                                    onExportJpg = {
                                                        pickedDocForTool = doc
                                                        activeToolDialog = PdfToolAction.PDF_TO_JPG
                                                    },
                                                    onOrganizePages = { onOpenPageOrganizer(doc) },
                                                    onOcr = { onRunOcr(doc) },
                                                    onSign = { onOpenSignScreen(doc) },
                                                    onWatermark = {
                                                        pickedDocForTool = doc
                                                        activeToolDialog = PdfToolAction.WATERMARK
                                                    },
                                                    onMoveFolder = { moveTarget = doc },
                                                    onRename = {
                                                        renameTarget = doc
                                                        renameInput = doc.name.removeSuffix(".pdf")
                                                    },
                                                    onDelete = { onDeleteDoc(doc) }
                                                )
                                            }
                                            if (rowDocs.size < 2) {
                                                Spacer(modifier = Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }

                                DocViewMode.GRID_3 -> {
                                    val rows = filteredDocs.chunked(3)
                                    items(rows, key = { row -> "g3_${row.joinToString("|") { it.file.absolutePath }}" }) { rowDocs ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            rowDocs.forEach { doc ->
                                                GridDocumentCardItem(
                                                    doc = doc,
                                                    compactGrid = true,
                                                    isSelectionMode = isSelectionMode,
                                                    isSelected = doc.file.absolutePath in selectedDocPaths,
                                                    modifier = Modifier.weight(1f),
                                                    onClick = {
                                                        if (isSelectionMode) toggleSelectDoc(doc) else onOpenDoc(doc)
                                                    },
                                                    onLongClick = { toggleSelectDoc(doc) },
                                                    onShare = { onShareDoc(doc) },
                                                    onExportJpg = {
                                                        pickedDocForTool = doc
                                                        activeToolDialog = PdfToolAction.PDF_TO_JPG
                                                    },
                                                    onOrganizePages = { onOpenPageOrganizer(doc) },
                                                    onOcr = { onRunOcr(doc) },
                                                    onSign = { onOpenSignScreen(doc) },
                                                    onWatermark = {
                                                        pickedDocForTool = doc
                                                        activeToolDialog = PdfToolAction.WATERMARK
                                                    },
                                                    onMoveFolder = { moveTarget = doc },
                                                    onRename = {
                                                        renameTarget = doc
                                                        renameInput = doc.name.removeSuffix(".pdf")
                                                    },
                                                    onDelete = { onDeleteDoc(doc) }
                                                )
                                            }
                                            repeat(3 - rowDocs.size) {
                                                Spacer(modifier = Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> {
                    // TAB FOLDER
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
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Folder Kategori",
                                    color = colors.textPrimary,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                FilledTonalButton(
                                    onClick = {
                                        newFolderInput = ""
                                        showCreateFolderDialog = true
                                    }
                                ) {
                                    Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Folder Baru")
                                }
                            }
                        }

                        // Folder Utama (Root)
                        item {
                            val rootCount = docs.count { it.folderName.isBlank() }
                            VetraCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        activeFolderFilter = ""
                                        selectedTab = 0
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(46.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(colors.accent.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = colors.accent)
                                    }
                                    Spacer(modifier = Modifier.width(14.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Dokumen Utama",
                                            color = colors.textPrimary,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 15.sp
                                        )
                                        Text(
                                            text = "$rootCount dokumen",
                                            color = colors.textSecondary,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                        }

                        if (folders.isEmpty()) {
                            item {
                                VetraCard(modifier = Modifier.fillMaxWidth()) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(28.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Icon(
                                            Icons.Rounded.Folder,
                                            contentDescription = null,
                                            tint = colors.textSecondary,
                                            modifier = Modifier.size(36.dp)
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = "Belum ada folder tambahan",
                                            color = colors.textPrimary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "Buat folder seperti 'Kerja', 'KTP', atau 'Kwitansi' agar arsip rapi.",
                                            color = colors.textSecondary,
                                            fontSize = 12.sp,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }
                        } else {
                            items(folders, key = { it }) { folderName ->
                                val count = docs.count { it.folderName == folderName }
                                VetraCard(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            activeFolderFilter = folderName
                                            selectedTab = 0
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(46.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(colors.accentSecondary.copy(alpha = 0.16f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Rounded.Folder, contentDescription = null, tint = colors.accentSecondary)
                                        }
                                        Spacer(modifier = Modifier.width(14.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = folderName,
                                                color = colors.textPrimary,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 15.sp
                                            )
                                            Text(
                                                text = "$count dokumen",
                                                color = colors.textSecondary,
                                                fontSize = 12.sp
                                            )
                                        }
                                        IconButton(onClick = { onDeleteFolder(folderName) }) {
                                            Icon(
                                                Icons.Rounded.Delete,
                                                contentDescription = "Hapus Folder",
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                2 -> {
                    // TAB ALAT PDF LENGKAP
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
                                    text = "Alat PDF Lengkap",
                                    color = colors.textPrimary,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Text(
                                    text = "Semua proses berjalan 100% offline langsung di HP.",
                                    color = colors.textSecondary,
                                    fontSize = 12.sp
                                )
                            }
                        }

                        item {
                            ToolkitBigCard(
                                icon = Icons.Rounded.CameraEnhance,
                                title = "Scan Kamera Pro (Max Res HD)",
                                subtitle = "Pakai resolusi tertinggi kamera utama HP + fokus sentuh, zoom & flash",
                                onClick = { onStartProCameraScan(activeFolderFilter ?: "") }
                            )
                        }

                        item {
                            ToolkitBigCard(
                                icon = Icons.Rounded.AddPhotoAlternate,
                                title = "Ubah Gambar ke PDF",
                                subtitle = "Pilih 1 atau banyak foto galeri, atur urutan & ukuran A4/Otomatis",
                                onClick = { onPickImagesToPdf(activeFolderFilter ?: "") }
                            )
                        }
                        item {
                            ToolkitBigCard(
                                icon = Icons.Rounded.FileOpen,
                                title = "Buka File PDF dari HP",
                                subtitle = "Baca & olah file PDF dari penyimpanan HP, Downloads, atau WhatsApp",
                                onClick = onOpenExternalPdfPicker
                            )
                        }
                        item {
                            ToolkitBigCard(
                                icon = Icons.Rounded.PhotoLibrary,
                                title = "Ubah PDF ke Gambar (JPG)",
                                subtitle = "Simpan halaman PDF jadi foto tajam ke Galeri HP (Standar / HD / Ultra)",
                                onClick = {
                                    pickedDocForTool = null
                                    activeToolDialog = PdfToolAction.PDF_TO_JPG
                                }
                            )
                        }
                        item {
                            ToolkitBigCard(
                                icon = Icons.Rounded.SwapVert,
                                title = "Atur Urutan Halaman PDF",
                                subtitle = "Geser urutan naik/turun, putar 90°, dan hapus halaman yang tidak perlu",
                                onClick = {
                                    pickedDocForTool = null
                                    activeToolDialog = PdfToolAction.ORGANIZE_PAGES
                                }
                            )
                        }
                        item {
                            ToolkitBigCard(
                                icon = Icons.Rounded.BrandingWatermark,
                                title = "Watermark PDF (Stempel Teks)",
                                subtitle = "Tambahkan cap transparan Diagonal, Pola Penuh (KTP), atau Pojok",
                                onClick = {
                                    pickedDocForTool = null
                                    activeToolDialog = PdfToolAction.WATERMARK
                                }
                            )
                        }
                        item {
                            ToolkitBigCard(
                                icon = Icons.Rounded.Draw,
                                title = "Tanda Tangan Digital (E-Sign)",
                                subtitle = "Gambar tanda tangan transparan, geser & tempel ke halaman PDF",
                                onClick = {
                                    pickedDocForTool = null
                                    activeToolDialog = PdfToolAction.SIGN
                                }
                            )
                        }
                        item {
                            ToolkitBigCard(
                                icon = Icons.Rounded.MergeType,
                                title = "Gabung PDF (Merge)",
                                subtitle = "Satukan beberapa file PDF menjadi satu dokumen rapi",
                                onClick = {
                                    selectedForMerge = emptyList()
                                    mergeNameInput = ""
                                    activeToolDialog = PdfToolAction.MERGE
                                }
                            )
                        }
                        item {
                            ToolkitBigCard(
                                icon = Icons.Rounded.CallSplit,
                                title = "Pisah / Ambil Halaman (Split)",
                                subtitle = "Pilih halaman tertentu dari PDF dan simpan jadi file baru",
                                onClick = {
                                    pickedDocForTool = null
                                    selectedSplitPages = emptySet()
                                    splitNameInput = ""
                                    activeToolDialog = PdfToolAction.SPLIT
                                }
                            )
                        }
                        item {
                            ToolkitBigCard(
                                icon = Icons.Rounded.Compress,
                                title = "Kompres Ukuran PDF",
                                subtitle = "Perkecil ukuran MB agar cepat dikirim lewat WhatsApp/Email",
                                onClick = {
                                    pickedDocForTool = null
                                    activeToolDialog = PdfToolAction.COMPRESS
                                }
                            )
                        }
                        item {
                            ToolkitBigCard(
                                icon = Icons.Rounded.TextFields,
                                title = "OCR (Scan ke Teks)",
                                subtitle = "Ekstrak teks dari hasil foto/scan agar bisa di-copy paste",
                                onClick = {
                                    pickedDocForTool = null
                                    activeToolDialog = PdfToolAction.OCR
                                }
                            )
                        }
                        item {
                            ToolkitBigCard(
                                icon = Icons.Rounded.Lock,
                                title = "Kunci PDF dengan Password",
                                subtitle = "Amankan dokumen penting dengan enkripsi 128-bit",
                                onClick = {
                                    pickedDocForTool = null
                                    lockPasswordInput = ""
                                    activeToolDialog = PdfToolAction.LOCK
                                }
                            )
                        }
                        item {
                            Spacer(modifier = Modifier.height(4.dp))
                            AdMobBannerSlot()
                        }
                    }
                }

                3 -> {
                    // TAB SETELAN (PENGATURAN LENGKAP)
                    SettingsTabContent(
                        docs = docs,
                        currentTheme = currentTheme,
                        docViewMode = docViewMode,
                        hasWallpaper = wallpaperBitmap != null,
                        isAppLockEnabled = isAppLockEnabled,
                        isMaxRefreshRateEnabled = isMaxRefreshRateEnabled,
                        refreshRateBadge = refreshRateBadge,
                        isAutoCheckUpdateEnabled = isAutoCheckUpdateEnabled,
                        defaultCompressQuality = defaultCompressQuality,
                        defaultScanPrefix = defaultScanPrefix,
                        appVersionName = appVersionName,
                        isCheckingUpdate = isCheckingUpdate,
                        hasAvailableUpdate = hasAvailableUpdate,
                        onOpenThemeSheet = { showThemeSheet = true },
                        onSelectDocViewMode = onSelectDocViewMode,
                        onPickWallpaper = onPickWallpaper,
                        onResetWallpaper = onResetWallpaper,
                        onToggleAppLock = onToggleAppLock,
                        onToggleMaxRefreshRate = onToggleMaxRefreshRate,
                        onToggleAutoCheckUpdate = onToggleAutoCheckUpdate,
                        onSaveDefaultCompressQuality = onSaveDefaultCompressQuality,
                        onSaveDefaultScanPrefix = onSaveDefaultScanPrefix,
                        onCheckForUpdate = onCheckForUpdate,
                        onOpenSaweria = onOpenSaweria,
                        onOpenGitHubReleases = onOpenGitHubReleases,
                        onNotifyMessage = onNotifyMessage
                    )
                }
            }
        }

        // LAYER 2: Floating Glass Top Bar
        FloatingGlassBar(
            hazeState = hazeState,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .fillMaxWidth()
        ) {
            if (isSelectionMode) {
                val allVisibleSelected = filteredDocs.isNotEmpty() &&
                    filteredDocs.all { it.file.absolutePath in selectedDocPaths }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { selectedDocPaths = emptyList() },
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(colors.surfaceCard)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Batal Pilih",
                                tint = colors.textPrimary
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "${selectedDocsList.size} dokumen dipilih",
                                color = colors.textPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Ketuk dokumen lain untuk tambah/kurangi",
                                color = colors.textSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }

                    TextButton(
                        onClick = {
                            selectedDocPaths = if (allVisibleSelected) {
                                emptyList()
                            } else {
                                filteredDocs.map { it.file.absolutePath }
                            }
                        }
                    ) {
                        Text(
                            text = if (allVisibleSelected) "Batal Semua" else "Pilih Semua",
                            color = colors.accent,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                }
            } else if (isSearching) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = colors.accent
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    TextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Cari nama dokumen...", fontSize = 14.sp) },
                        singleLine = true,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            focusedTextColor = colors.textPrimary,
                            unfocusedTextColor = colors.textPrimary
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = {
                        searchQuery = ""
                        isSearching = false
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Tutup Pencarian",
                            tint = colors.textPrimary
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 6.dp)
                    ) {
                        Text(
                            text = "VetraScan Pro",
                            color = colors.textPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                append(currentTheme.displayName)
                                if (refreshRateBadge.isNotBlank()) append(" • $refreshRateBadge")
                                if (isAppLockEnabled) append(" • Kunci")
                            },
                            color = colors.textSecondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Tombol ringkas Saweria "Buy me a coffe" tepat di samping Sidik Jari
                        val warmGold = Color(0xFFF59E0B)
                        val warmAmber = Color(0xFFEA580C)
                        Row(
                            modifier = Modifier
                                .height(36.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(warmGold.copy(alpha = 0.24f), warmAmber.copy(alpha = 0.18f))
                                    )
                                )
                                .border(
                                    width = 1.dp,
                                    color = warmGold.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(18.dp)
                                )
                                .clickable { onOpenSaweria() }
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LocalCafe,
                                contentDescription = "Buy me a coffe",
                                tint = warmGold,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Buy me\na coffe",
                                color = colors.textPrimary,
                                fontSize = 8.5.sp,
                                lineHeight = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2
                            )
                        }

                        IconButton(
                            onClick = { onToggleAppLock(!isAppLockEnabled) },
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isAppLockEnabled) colors.accent.copy(alpha = 0.22f)
                                    else colors.surfaceCard
                                )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Fingerprint,
                                contentDescription = "Kunci Sidik Jari",
                                tint = if (isAppLockEnabled) colors.accent else colors.textSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(
                            onClick = { showThemeSheet = true },
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(colors.accent.copy(alpha = 0.14f))
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Palette,
                                contentDescription = "Ganti Tema",
                                tint = colors.accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                selectedTab = 0
                                isSearching = true
                            },
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(colors.surfaceCard)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = "Cari",
                                tint = colors.textPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }

        // LAYER 3: Floating Glass Bottom Dock (Berubah jadi Action Bar saat Multi-Select)
        if (isSelectionMode) {
            FloatingGlassBar(
                hazeState = hazeState,
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MultiActionDockButton(
                        icon = Icons.Rounded.MergeType,
                        label = "Gabung",
                        enabled = selectedUnlockedDocs.size >= 2,
                        tint = colors.accent,
                        onClick = {
                            batchMergeName = ""
                            showBatchMergeDialog = true
                        }
                    )
                    MultiActionDockButton(
                        icon = Icons.Rounded.Share,
                        label = "Bagikan",
                        enabled = selectedDocsList.isNotEmpty(),
                        tint = colors.accent,
                        onClick = {
                            val listToShare = selectedDocsList
                            selectedDocPaths = emptyList()
                            onShareDocs(listToShare)
                        }
                    )
                    MultiActionDockButton(
                        icon = Icons.Rounded.DriveFileMove,
                        label = "Pindah",
                        enabled = selectedDocsList.isNotEmpty(),
                        tint = colors.accent,
                        onClick = { showBatchMoveDialog = true }
                    )
                    MultiActionDockButton(
                        icon = Icons.Rounded.Delete,
                        label = "Hapus",
                        enabled = selectedDocsList.isNotEmpty(),
                        tint = MaterialTheme.colorScheme.error,
                        onClick = { showBatchDeleteConfirm = true }
                    )
                }
            }
        } else Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 14.dp)
                .fillMaxWidth()
        ) {
            FloatingGlassBar(
                hazeState = hazeState,
                shape = RoundedCornerShape(32.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(66.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    DockItem(
                        icon = Icons.Rounded.Home,
                        label = "Beranda",
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 }
                    )
                    DockItem(
                        icon = Icons.Rounded.Folder,
                        label = "Folder",
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 }
                    )

                    Spacer(modifier = Modifier.width(62.dp))

                    DockItem(
                        icon = Icons.Rounded.Build,
                        label = "Alat PDF",
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 }
                    )
                    DockItem(
                        icon = Icons.Rounded.Settings,
                        label = "Setelan",
                        selected = selectedTab == 3,
                        showDot = hasAvailableUpdate,
                        onClick = { selectedTab = 3 }
                    )
                }
            }

            // Tombol Scan Kamera Utama
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = (-14).dp)
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(listOf(colors.accent, colors.accentSecondary))
                    )
                    .clickable { onStartScan(defaultScanPrefix, 50, activeFolderFilter ?: "") },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.DocumentScanner,
                    contentDescription = "Scan Dokumen",
                    tint = Color.White,
                    modifier = Modifier.size(30.dp)
                )
            }
        }
    }

    // ==================== SHEET TEMA (6 TEMA + WALLPAPER + KUNCI SIDIK JARI) ====================
    if (showThemeSheet) {
        ModalBottomSheet(
            onDismissRequest = { showThemeSheet = false },
            containerColor = colors.bgPrimary,
            contentColor = colors.textPrimary
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                contentPadding = PaddingValues(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Text(
                        text = "Tampilan & Keamanan",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                    Text(
                        text = "Ganti tema seketika tanpa memuat ulang aplikasi.",
                        fontSize = 13.sp,
                        color = colors.textSecondary
                    )
                }

                item {
                    VetraCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Fingerprint,
                                    contentDescription = null,
                                    tint = colors.accent
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "Kunci Aplikasi (Sidik Jari)",
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textPrimary,
                                        fontSize = 14.sp
                                    )
                                    Text(
                                        text = if (isAppLockEnabled) "Aktif" else "Nonaktif",
                                        color = colors.textSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                            Switch(
                                checked = isAppLockEnabled,
                                onCheckedChange = {
                                    showThemeSheet = false
                                    onToggleAppLock(it)
                                }
                            )
                        }
                    }
                }

                item {
                    VetraCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Speed,
                                    contentDescription = null,
                                    tint = colors.accent
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "Framerate Maksimal ($refreshRateBadge)",
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textPrimary,
                                        fontSize = 14.sp
                                    )
                                    Text(
                                        text = if (isMaxRefreshRateEnabled) "Aktif (Smooth Maksimal)" else "Mengikuti Sistem",
                                        color = colors.textSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                            Switch(
                                checked = isMaxRefreshRateEnabled,
                                onCheckedChange = { onToggleMaxRefreshRate(it) }
                            )
                        }
                    }
                }

                items(AppThemeType.entries) { theme ->
                    val isSelected = theme == currentTheme
                    VetraCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelectTheme(theme)
                                showThemeSheet = false
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = theme.displayName,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isSelected) colors.accent else colors.textPrimary,
                                    fontSize = 15.sp
                                )
                                Text(
                                    text = theme.tagline,
                                    color = colors.textSecondary,
                                    fontSize = 12.sp
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Aktif",
                                    tint = colors.accent
                                )
                            }
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                showThemeSheet = false
                                onPickWallpaper()
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Wallpaper Galeri")
                        }
                        if (wallpaperBitmap != null) {
                            TextButton(
                                onClick = {
                                    onResetWallpaper()
                                    showThemeSheet = false
                                }
                            ) {
                                Text("Reset Latar")
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            showThemeSheet = false
                            onCheckForUpdate()
                        },
                        enabled = !isCheckingUpdate,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (hasAvailableUpdate) {
                                "Update Tersedia! (Saat ini v$appVersionName)"
                            } else {
                                "Cek Pembaruan Aplikasi (v$appVersionName)"
                            }
                        )
                    }
                }
            }
        }
    }

    // ==================== DIALOG MULTI-SELECT (HAPUS / PINDAH / GABUNG MASSAL) ====================
    if (showBatchDeleteConfirm && selectedDocsList.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            title = { Text("Hapus ${selectedDocsList.size} Dokumen?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "Dokumen yang dipilih akan dihapus permanen dari penyimpanan HP. Lanjutkan?",
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val targets = selectedDocsList
                        showBatchDeleteConfirm = false
                        selectedDocPaths = emptyList()
                        onDeleteDocs(targets)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Hapus Semua") }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteConfirm = false }) { Text("Batal") }
            }
        )
    }

    if (showBatchMoveDialog && selectedDocsList.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showBatchMoveDialog = false },
            title = { Text("Pindahkan ${selectedDocsList.size} Dokumen") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Pilih folder tujuan:", fontSize = 12.sp, color = colors.textSecondary)
                    Spacer(modifier = Modifier.height(4.dp))
                    TextButton(
                        onClick = {
                            val targets = selectedDocsList
                            showBatchMoveDialog = false
                            selectedDocPaths = emptyList()
                            onMoveDocsToFolder(targets, "")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Dokumen Utama (Root)", modifier = Modifier.fillMaxWidth())
                    }
                    folders.forEach { f ->
                        TextButton(
                            onClick = {
                                val targets = selectedDocsList
                                showBatchMoveDialog = false
                                selectedDocPaths = emptyList()
                                onMoveDocsToFolder(targets, f)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(f, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showBatchMoveDialog = false }) { Text("Batal") }
            }
        )
    }

    if (showBatchMergeDialog && selectedUnlockedDocs.size >= 2) {
        AlertDialog(
            onDismissRequest = { showBatchMergeDialog = false },
            title = { Text("Gabung ${selectedUnlockedDocs.size} PDF Terpilih") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = batchMergeName,
                        onValueChange = { batchMergeName = it },
                        singleLine = true,
                        label = { Text("Nama file gabungan (opsional)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Urutan gabung mengikuti urutan saat dipilih:",
                        fontSize = 11.sp,
                        color = colors.textSecondary
                    )
                    selectedUnlockedDocs.take(6).forEachIndexed { idx, d ->
                        Text(
                            text = "${idx + 1}. ${d.name}",
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (selectedUnlockedDocs.size > 6) {
                        Text(
                            text = "...dan ${selectedUnlockedDocs.size - 6} file lainnya",
                            fontSize = 11.sp,
                            color = colors.textSecondary
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val targets = selectedUnlockedDocs
                        val name = batchMergeName
                        showBatchMergeDialog = false
                        selectedDocPaths = emptyList()
                        onMergePdfs(targets, name)
                    }
                ) { Text("Gabungkan") }
            },
            dismissButton = {
                TextButton(onClick = { showBatchMergeDialog = false }) { Text("Batal") }
            }
        )
    }

    // ==================== DIALOG BUAT FOLDER BARU ====================
    if (showCreateFolderDialog) {
        AlertDialog(
            onDismissRequest = { showCreateFolderDialog = false },
            title = { Text("Buat Folder Baru") },
            text = {
                OutlinedTextField(
                    value = newFolderInput,
                    onValueChange = { newFolderInput = it },
                    singleLine = true,
                    label = { Text("Nama folder (misal: Kerja, KTP)") }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onCreateFolder(newFolderInput)
                        showCreateFolderDialog = false
                    },
                    enabled = newFolderInput.isNotBlank()
                ) { Text("Buat") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateFolderDialog = false }) { Text("Batal") }
            }
        )
    }

    // ==================== DIALOG PINDAH FOLDER ====================
    moveTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { moveTarget = null },
            title = { Text("Pindahkan ke Folder") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(target.name, fontSize = 12.sp, color = colors.textSecondary)
                    Spacer(modifier = Modifier.height(4.dp))
                    TextButton(
                        onClick = {
                            onMoveDocToFolder(target, "")
                            moveTarget = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Dokumen Utama (Root)", modifier = Modifier.fillMaxWidth())
                    }
                    folders.forEach { f ->
                        TextButton(
                            onClick = {
                                onMoveDocToFolder(target, f)
                                moveTarget = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(f, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { moveTarget = null }) { Text("Batal") }
            }
        )
    }

    // ==================== DIALOG RENAME ====================
    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Ubah Nama Dokumen") },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    singleLine = true,
                    label = { Text("Nama file baru") }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameDoc(target, renameInput)
                        renameTarget = null
                    }
                ) { Text("Simpan") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Batal") }
            }
        )
    }

    // ==================== DIALOG PDF TOOLKIT ====================
    activeToolDialog?.let { tool ->
        when (tool) {
            PdfToolAction.PDF_TO_JPG -> {
                val target = pickedDocForTool
                if (target == null) {
                    AlertDialog(
                        onDismissRequest = { activeToolDialog = null },
                        title = { Text("PDF ke JPG — Pilih Dokumen") },
                        text = {
                            DocPickerList(
                                list = unlockedDocs,
                                emptyMessage = "Belum ada dokumen PDF tidak terkunci untuk diubah ke JPG.",
                                onSelect = { pickedDocForTool = it }
                            )
                        },
                        confirmButton = {},
                        dismissButton = {
                            TextButton(onClick = { activeToolDialog = null }) { Text("Batal") }
                        }
                    )
                } else {
                    PdfToJpgDialog(
                        doc = target,
                        onDismiss = { activeToolDialog = null },
                        onExport = { pages, quality ->
                            activeToolDialog = null
                            onExportPdfToJpg(target, pages, quality)
                        }
                    )
                }
            }

            PdfToolAction.ORGANIZE_PAGES -> {
                AlertDialog(
                    onDismissRequest = { activeToolDialog = null },
                    title = { Text("Atur Urutan Halaman — Pilih PDF") },
                    text = {
                        DocPickerList(
                            list = unlockedDocs,
                            emptyMessage = "Belum ada dokumen PDF tidak terkunci untuk diatur halamannya.",
                            onSelect = {
                                activeToolDialog = null
                                onOpenPageOrganizer(it)
                            }
                        )
                    },
                    confirmButton = {},
                    dismissButton = {
                        TextButton(onClick = { activeToolDialog = null }) { Text("Batal") }
                    }
                )
            }

            PdfToolAction.WATERMARK -> {
                val target = pickedDocForTool
                if (target == null) {
                    AlertDialog(
                        onDismissRequest = { activeToolDialog = null },
                        title = { Text("Watermark PDF — Pilih File") },
                        text = {
                            DocPickerList(
                                list = unlockedDocs,
                                emptyMessage = "Belum ada dokumen PDF tidak terkunci untuk diberi watermark.",
                                onSelect = { pickedDocForTool = it }
                            )
                        },
                        confirmButton = {},
                        dismissButton = {
                            TextButton(onClick = { activeToolDialog = null }) { Text("Batal") }
                        }
                    )
                } else {
                    WatermarkConfigDialog(
                        doc = target,
                        onDismiss = { activeToolDialog = null },
                        onApply = { cfg ->
                            activeToolDialog = null
                            onApplyWatermark(target, cfg)
                        }
                    )
                }
            }

            PdfToolAction.MERGE -> {
                AlertDialog(
                    onDismissRequest = { activeToolDialog = null },
                    title = { Text("Gabung PDF (Pilih >= 2)") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (unlockedDocs.size < 2) {
                                Text("Perlu minimal 2 dokumen PDF tidak terkunci untuk digabung.")
                            } else {
                                OutlinedTextField(
                                    value = mergeNameInput,
                                    onValueChange = { mergeNameInput = it },
                                    singleLine = true,
                                    label = { Text("Nama hasil gabungan (opsional)") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                                    items(unlockedDocs) { d ->
                                        val orderIdx = selectedForMerge.indexOf(d)
                                        val checked = orderIdx >= 0
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    selectedForMerge = if (checked) {
                                                        selectedForMerge - d
                                                    } else {
                                                        selectedForMerge + d
                                                    }
                                                }
                                                .padding(vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Checkbox(checked = checked, onCheckedChange = null)
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(d.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
                                                if (checked) {
                                                    Text("Urutan #${orderIdx + 1}", fontSize = 11.sp, color = colors.accent)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                onMergePdfs(selectedForMerge, mergeNameInput)
                                activeToolDialog = null
                            },
                            enabled = selectedForMerge.size >= 2
                        ) { Text("Gabungkan") }
                    },
                    dismissButton = {
                        TextButton(onClick = { activeToolDialog = null }) { Text("Batal") }
                    }
                )
            }

            PdfToolAction.SPLIT -> {
                val target = pickedDocForTool
                AlertDialog(
                    onDismissRequest = { activeToolDialog = null },
                    title = { Text(if (target == null) "Pisah PDF — Pilih Dokumen" else "Pilih Halaman: ${target.name}") },
                    text = {
                        if (target == null) {
                            DocPickerList(
                                list = unlockedDocs.filter { it.pageCount > 1 },
                                emptyMessage = "Belum ada dokumen multi-halaman (>1 hal) untuk dipisah.",
                                onSelect = {
                                    pickedDocForTool = it
                                    selectedSplitPages = setOf(0)
                                    splitNameInput = "${it.file.nameWithoutExtension}_Pisah"
                                }
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = splitNameInput,
                                    onValueChange = { splitNameInput = it },
                                    singleLine = true,
                                    label = { Text("Nama file baru") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text("Centang halaman yang ingin diambil:", fontSize = 12.sp)
                                LazyColumn(modifier = Modifier.heightIn(max = 220.dp)) {
                                    items(target.pageCount) { idx ->
                                        val isChecked = selectedSplitPages.contains(idx)
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    selectedSplitPages = if (isChecked) selectedSplitPages - idx else selectedSplitPages + idx
                                                }
                                                .padding(vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Checkbox(checked = isChecked, onCheckedChange = null)
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Halaman ${idx + 1}")
                                        }
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        if (target != null) {
                            Button(
                                onClick = {
                                    onSplitPdf(target, selectedSplitPages.toList(), splitNameInput)
                                    activeToolDialog = null
                                },
                                enabled = selectedSplitPages.isNotEmpty()
                            ) { Text("Simpan Halaman") }
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { activeToolDialog = null }) { Text("Batal") }
                    }
                )
            }

            PdfToolAction.COMPRESS -> {
                val target = pickedDocForTool
                if (target == null) {
                    AlertDialog(
                        onDismissRequest = { activeToolDialog = null },
                        title = { Text("Kompres PDF — Pilih File") },
                        text = {
                            DocPickerList(
                                list = unlockedDocs,
                                emptyMessage = "Belum ada dokumen untuk dikompres.",
                                onSelect = { pickedDocForTool = it }
                            )
                        },
                        confirmButton = {},
                        dismissButton = {
                            TextButton(onClick = { activeToolDialog = null }) { Text("Batal") }
                        }
                    )
                } else {
                    PdfCompressDialog(
                        doc = target,
                        initialQualityPercent = defaultCompressQuality,
                        onDismiss = { activeToolDialog = null },
                        onConfirmCompress = { qualityPct ->
                            activeToolDialog = null
                            onCompressPdf(target, qualityPct)
                        }
                    )
                }
            }

            PdfToolAction.SIGN -> {
                AlertDialog(
                    onDismissRequest = { activeToolDialog = null },
                    title = { Text("Tanda Tangan — Pilih PDF") },
                    text = {
                        DocPickerList(
                            list = unlockedDocs,
                            emptyMessage = "Belum ada dokumen PDF untuk ditandatangani.",
                            onSelect = {
                                activeToolDialog = null
                                onOpenSignScreen(it)
                            }
                        )
                    },
                    confirmButton = {},
                    dismissButton = {
                        TextButton(onClick = { activeToolDialog = null }) { Text("Batal") }
                    }
                )
            }

            PdfToolAction.OCR -> {
                AlertDialog(
                    onDismissRequest = { activeToolDialog = null },
                    title = { Text("OCR Teks — Pilih PDF") },
                    text = {
                        DocPickerList(
                            list = unlockedDocs,
                            emptyMessage = "Belum ada dokumen PDF untuk diekstrak teksnya.",
                            onSelect = {
                                activeToolDialog = null
                                onRunOcr(it)
                            }
                        )
                    },
                    confirmButton = {},
                    dismissButton = {
                        TextButton(onClick = { activeToolDialog = null }) { Text("Batal") }
                    }
                )
            }

            PdfToolAction.LOCK -> {
                val target = pickedDocForTool
                AlertDialog(
                    onDismissRequest = { activeToolDialog = null },
                    title = { Text(if (target == null) "Kunci PDF — Pilih File" else "Pasang Password") },
                    text = {
                        if (target == null) {
                            DocPickerList(
                                list = unlockedDocs,
                                emptyMessage = "Belum ada dokumen tidak terkunci.",
                                onSelect = { pickedDocForTool = it }
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(target.name, fontSize = 12.sp, color = colors.textSecondary)
                                OutlinedTextField(
                                    value = lockPasswordInput,
                                    onValueChange = { lockPasswordInput = it },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    label = { Text("Masukkan password baru") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    },
                    confirmButton = {
                        if (target != null) {
                            Button(
                                onClick = {
                                    onLockPdf(target, lockPasswordInput)
                                    activeToolDialog = null
                                },
                                enabled = lockPasswordInput.isNotBlank()
                            ) { Text("Kunci File") }
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { activeToolDialog = null }) { Text("Batal") }
                    }
                )
            }
        }
    }
}

@Composable
private fun PdfPageThumbnailBox(
    doc: ScannedDoc,
    thumbWidth: Int,
    modifier: Modifier = Modifier,
    iconSizeDp: Int = 26
) {
    val colors = LocalVetraColors.current
    var thumb by remember(doc.file.absolutePath, doc.lastModified) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(doc.file.absolutePath, doc.lastModified, doc.isLocked) {
        if (!doc.isLocked) {
            thumb = PdfToolsEngine.loadFirstPageThumbnail(doc.file, thumbWidth = thumbWidth)
        } else {
            thumb = null
        }
    }

    Box(
        modifier = modifier.background(
            if (doc.isLocked) MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
            else if (thumb != null) Color.White
            else colors.accent.copy(alpha = 0.15f)
        ),
        contentAlignment = Alignment.Center
    ) {
        val bmp = thumb
        if (!doc.isLocked && bmp != null && !bmp.isRecycled) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = doc.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = if (doc.isLocked) Icons.Rounded.Lock else Icons.Rounded.Description,
                contentDescription = null,
                tint = if (doc.isLocked) MaterialTheme.colorScheme.error else colors.accent,
                modifier = Modifier.size(iconSizeDp.dp)
            )
        }
    }
}

@Composable
private fun DocumentContextMenu(
    doc: ScannedDoc,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onShare: () -> Unit,
    onExportJpg: () -> Unit,
    onOrganizePages: () -> Unit,
    onOcr: () -> Unit,
    onSign: () -> Unit,
    onWatermark: () -> Unit,
    onMoveFolder: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss
    ) {
        DropdownMenuItem(
            text = { Text("Bagikan PDF") },
            leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
            onClick = { onDismiss(); onShare() }
        )
        if (!doc.isLocked) {
            DropdownMenuItem(
                text = { Text("Ubah ke Gambar (JPG)") },
                leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, contentDescription = null) },
                onClick = { onDismiss(); onExportJpg() }
            )
            DropdownMenuItem(
                text = { Text("Atur Urutan Halaman") },
                leadingIcon = { Icon(Icons.Rounded.SwapVert, contentDescription = null) },
                onClick = { onDismiss(); onOrganizePages() }
            )
            DropdownMenuItem(
                text = { Text("Pasang Watermark") },
                leadingIcon = { Icon(Icons.Rounded.BrandingWatermark, contentDescription = null) },
                onClick = { onDismiss(); onWatermark() }
            )
            DropdownMenuItem(
                text = { Text("Tanda Tangan (E-Sign)") },
                leadingIcon = { Icon(Icons.Rounded.Draw, contentDescription = null) },
                onClick = { onDismiss(); onSign() }
            )
            DropdownMenuItem(
                text = { Text("Ekstrak Teks (OCR)") },
                leadingIcon = { Icon(Icons.Rounded.TextFields, contentDescription = null) },
                onClick = { onDismiss(); onOcr() }
            )
        }
        DropdownMenuItem(
            text = { Text("Pindah ke Folder") },
            leadingIcon = { Icon(Icons.Rounded.DriveFileMove, contentDescription = null) },
            onClick = { onDismiss(); onMoveFolder() }
        )
        DropdownMenuItem(
            text = { Text("Ubah Nama") },
            leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
            onClick = { onDismiss(); onRename() }
        )
        DropdownMenuItem(
            text = { Text("Hapus", color = MaterialTheme.colorScheme.error) },
            leadingIcon = {
                Icon(
                    Icons.Rounded.Delete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            onClick = { onDismiss(); onDelete() }
        )
    }
}

/**
 * MODE 1: DETAIL (Kartu Lengkap + Pratinjau Thumbnail Halaman 1 + Multi-Select Tekan Lama)
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DocumentCardItem(
    doc: ScannedDoc,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onShare: () -> Unit,
    onExportJpg: () -> Unit,
    onOrganizePages: () -> Unit,
    onOcr: () -> Unit,
    onSign: () -> Unit,
    onWatermark: () -> Unit,
    onMoveFolder: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = LocalVetraColors.current
    var menuExpanded by remember { mutableStateOf(false) }

    VetraCard(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) Modifier.border(2.dp, colors.accent, RoundedCornerShape(colors.cornerRadius))
                else Modifier
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (isSelected) colors.accent.copy(alpha = 0.10f) else Color.Transparent)
                .padding(13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSelectionMode) {
                SelectionBadgeCircle(isSelected = isSelected)
                Spacer(modifier = Modifier.width(10.dp))
            }

            PdfPageThumbnailBox(
                doc = doc,
                thumbWidth = 140,
                iconSizeDp = 24,
                modifier = Modifier
                    .width(44.dp)
                    .height(54.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .border(1.dp, colors.borderBottom, RoundedCornerShape(10.dp))
            )

            Spacer(modifier = Modifier.width(13.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = doc.name,
                    color = colors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                val pageInfo = if (doc.isLocked) "Terkunci" else "${doc.pageCount} hal"
                val folderBadge = if (doc.folderName.isNotBlank()) " • [${doc.folderName}]" else ""
                Text(
                    text = "${ScanRepository.formatDate(doc.lastModified)} • $pageInfo • ${ScanRepository.formatSize(doc.sizeBytes)}$folderBadge",
                    color = colors.textSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!isSelectionMode) {
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Opsi",
                            tint = colors.textSecondary
                        )
                    }
                    DocumentContextMenu(
                        doc = doc,
                        expanded = menuExpanded,
                        onDismiss = { menuExpanded = false },
                        onShare = onShare,
                        onExportJpg = onExportJpg,
                        onOrganizePages = onOrganizePages,
                        onOcr = onOcr,
                        onSign = onSign,
                        onWatermark = onWatermark,
                        onMoveFolder = onMoveFolder,
                        onRename = onRename,
                        onDelete = onDelete
                    )
                }
            }
        }
    }
}

/**
 * MODE 2: RINGKAS / PADAT (Baris Ramping + Multi-Select Tekan Lama)
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompactDocumentRowItem(
    doc: ScannedDoc,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onShare: () -> Unit,
    onExportJpg: () -> Unit,
    onOrganizePages: () -> Unit,
    onOcr: () -> Unit,
    onSign: () -> Unit,
    onWatermark: () -> Unit,
    onMoveFolder: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = LocalVetraColors.current
    var menuExpanded by remember { mutableStateOf(false) }

    VetraCard(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) Modifier.border(2.dp, colors.accent, RoundedCornerShape(14.dp))
                else Modifier
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (isSelected) colors.accent.copy(alpha = 0.10f) else Color.Transparent)
                .padding(start = 10.dp, end = if (isSelectionMode) 10.dp else 4.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSelectionMode) {
                SelectionBadgeCircle(isSelected = isSelected, sizeDp = 22)
                Spacer(modifier = Modifier.width(8.dp))
            }

            PdfPageThumbnailBox(
                doc = doc,
                thumbWidth = 96,
                iconSizeDp = 17,
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
            )

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = doc.name,
                    color = colors.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val pageInfo = if (doc.isLocked) "Terkunci" else "${doc.pageCount} hal"
                val folderTag = if (doc.folderName.isNotBlank()) " • ${doc.folderName}" else ""
                Text(
                    text = "$pageInfo • ${ScanRepository.formatSize(doc.sizeBytes)}$folderTag",
                    color = colors.textSecondary,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!isSelectionMode) {
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Opsi",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    DocumentContextMenu(
                        doc = doc,
                        expanded = menuExpanded,
                        onDismiss = { menuExpanded = false },
                        onShare = onShare,
                        onExportJpg = onExportJpg,
                        onOrganizePages = onOrganizePages,
                        onOcr = onOcr,
                        onSign = onSign,
                        onWatermark = onWatermark,
                        onMoveFolder = onMoveFolder,
                        onRename = onRename,
                        onDelete = onDelete
                    )
                }
            }
        }
    }
}

/**
 * MODE 3 & 4: GRID 2 KOLOM & GRID 3 KOLOM (Pratinjau Halaman 1 + Multi-Select Tekan Lama)
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridDocumentCardItem(
    doc: ScannedDoc,
    compactGrid: Boolean,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onShare: () -> Unit,
    onExportJpg: () -> Unit,
    onOrganizePages: () -> Unit,
    onOcr: () -> Unit,
    onSign: () -> Unit,
    onWatermark: () -> Unit,
    onMoveFolder: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = LocalVetraColors.current
    var menuExpanded by remember { mutableStateOf(false) }
    val cardRadius = if (compactGrid) 14.dp else 18.dp

    VetraCard(
        modifier = modifier
            .then(
                if (isSelected) Modifier.border(2.dp, colors.accent, RoundedCornerShape(cardRadius))
                else Modifier
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        shape = RoundedCornerShape(cardRadius)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (isSelected) colors.accent.copy(alpha = 0.12f) else Color.Transparent)
                .padding(if (compactGrid) 7.dp else 10.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(if (compactGrid) 0.78f else 0.86f)
                    .clip(RoundedCornerShape(if (compactGrid) 10.dp else 12.dp))
                    .border(1.dp, colors.borderBottom, RoundedCornerShape(if (compactGrid) 10.dp else 12.dp))
            ) {
                PdfPageThumbnailBox(
                    doc = doc,
                    thumbWidth = if (compactGrid) 200 else 300,
                    iconSizeDp = if (compactGrid) 26 else 34,
                    modifier = Modifier.fillMaxSize()
                )

                // Badge jumlah halaman / terkunci di pojok kiri atas
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(if (compactGrid) 4.dp else 6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = if (compactGrid) 5.dp else 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = if (doc.isLocked) "Kunci" else "${doc.pageCount} hal",
                        color = Color.White,
                        fontSize = if (compactGrid) 9.sp else 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                // Pojok kanan atas: Badge Centang (saat Multi-Select) atau Tombol Opsi (⋮)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(if (compactGrid) 3.dp else 5.dp)
                ) {
                    if (isSelectionMode) {
                        SelectionBadgeCircle(
                            isSelected = isSelected,
                            sizeDp = if (compactGrid) 22 else 26
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(if (compactGrid) 24.dp else 28.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.58f))
                                .clickable { menuExpanded = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "Opsi",
                                tint = Color.White,
                                modifier = Modifier.size(if (compactGrid) 15.dp else 17.dp)
                            )
                        }
                        DocumentContextMenu(
                            doc = doc,
                            expanded = menuExpanded,
                            onDismiss = { menuExpanded = false },
                            onShare = onShare,
                            onExportJpg = onExportJpg,
                            onOrganizePages = onOrganizePages,
                            onOcr = onOcr,
                            onSign = onSign,
                            onWatermark = onWatermark,
                            onMoveFolder = onMoveFolder,
                            onRename = onRename,
                            onDelete = onDelete
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(if (compactGrid) 6.dp else 8.dp))

            Text(
                text = doc.name.removeSuffix(".pdf"),
                color = colors.textPrimary,
                fontSize = if (compactGrid) 11.sp else 13.sp,
                lineHeight = if (compactGrid) 14.sp else 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = if (compactGrid) 1 else 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = if (compactGrid) {
                    ScanRepository.formatSize(doc.sizeBytes)
                } else {
                    "${ScanRepository.formatSize(doc.sizeBytes)} • ${ScanRepository.formatDate(doc.lastModified).substringBefore(" •")}"
                },
                color = colors.textSecondary,
                fontSize = if (compactGrid) 9.5.sp else 10.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SelectionBadgeCircle(
    isSelected: Boolean,
    sizeDp: Int = 24
) {
    val colors = LocalVetraColors.current
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(if (isSelected) colors.accent else Color.Black.copy(alpha = 0.45f))
            .border(
                width = 1.6.dp,
                color = if (isSelected) Color.White else Color.White.copy(alpha = 0.75f),
                shape = CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        if (isSelected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "Terpilih",
                tint = Color.White,
                modifier = Modifier.size((sizeDp - 8).dp)
            )
        }
    }
}

@Composable
private fun MultiActionDockButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    tint: Color,
    onClick: () -> Unit
) {
    val colors = LocalVetraColors.current
    val effectiveTint = if (enabled) tint else colors.textSecondary.copy(alpha = 0.42f)
    Column(
        modifier = Modifier
            .widthIn(min = 66.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = effectiveTint,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            color = effectiveTint,
            fontSize = 11.sp,
            fontWeight = if (enabled) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

@Composable
private fun DocPickerList(
    list: List<ScannedDoc>,
    emptyMessage: String,
    onSelect: (ScannedDoc) -> Unit
) {
    val colors = LocalVetraColors.current
    if (list.isEmpty()) {
        Text(emptyMessage, fontSize = 13.sp)
    } else {
        LazyColumn(modifier = Modifier.heightIn(max = 280.dp)) {
            items(list) { d ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(d) }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Description, contentDescription = null, tint = colors.accent, modifier = Modifier.size(22.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(d.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                        Text("${d.pageCount} hal • ${ScanRepository.formatSize(d.sizeBytes)}", fontSize = 11.sp, color = colors.textSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolkitBigCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val colors = LocalVetraColors.current
    VetraCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.accent.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = colors.accent, modifier = Modifier.size(26.dp))
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Spacer(modifier = Modifier.height(2.dp))
                Text(subtitle, color = colors.textSecondary, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun QuickToolsRow(
    onScanQuick: () -> Unit,
    onScanProHd: () -> Unit,
    onImagesToPdf: () -> Unit,
    onOpenExternalPdf: () -> Unit,
    onScanKtp: () -> Unit,
    onPdfToJpg: () -> Unit,
    onOrganizePages: () -> Unit,
    onWatermark: () -> Unit,
    onMerge: () -> Unit,
    onSign: () -> Unit,
    onOcr: () -> Unit,
    onLock: () -> Unit
) {
    val colors = LocalVetraColors.current
    val tools = listOf(
        Triple("Scan Cepat", Icons.Rounded.DocumentScanner, onScanQuick),
        Triple("Scan Pro HD", Icons.Rounded.CameraEnhance, onScanProHd),
        Triple("Gambar→PDF", Icons.Rounded.AddPhotoAlternate, onImagesToPdf),
        Triple("Buka PDF", Icons.Rounded.FileOpen, onOpenExternalPdf),
        Triple("PDF ke JPG", Icons.Rounded.PhotoLibrary, onPdfToJpg),
        Triple("Scan KTP", Icons.Rounded.Badge, onScanKtp),
        Triple("Atur Hal", Icons.Rounded.SwapVert, onOrganizePages),
        Triple("Watermark", Icons.Rounded.BrandingWatermark, onWatermark),
        Triple("Tanda Tangan", Icons.Rounded.Draw, onSign),
        Triple("Gabung PDF", Icons.Rounded.MergeType, onMerge),
        Triple("OCR Teks", Icons.Rounded.TextFields, onOcr),
        Triple("Kunci PDF", Icons.Rounded.Lock, onLock)
    )

    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(tools) { (label, icon, action) ->
            VetraCard(
                modifier = Modifier
                    .width(96.dp)
                    .clickable { action() }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 14.dp, horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(colors.accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = label,
                            tint = colors.accent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Text(
                        text = label,
                        color = colors.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyDocumentsCard(
    isFiltered: Boolean,
    onScanNow: () -> Unit,
    onOpenPdfFromPhone: () -> Unit
) {
    val colors = LocalVetraColors.current
    VetraCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 36.dp, horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(colors.accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PictureAsPdf,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(34.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = if (isFiltered) "Dokumen tidak ditemukan" else "Belum ada hasil scan",
                color = colors.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (isFiltered) {
                    "Belum ada dokumen di kategori atau pencarian ini."
                } else {
                    "Scan dokumen kertas, ubah foto galeri jadi PDF, atau buka file PDF dari HP Anda."
                },
                color = colors.textSecondary,
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onScanNow,
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Rounded.DocumentScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Mulai Scan")
                }
                OutlinedButton(
                    onClick = onOpenPdfFromPhone,
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Buka PDF")
                }
            }
        }
    }
}

@Composable
private fun DockItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    showDot: Boolean = false,
    onClick: () -> Unit
) {
    val colors = LocalVetraColors.current
    val tint = if (selected) colors.accent else colors.textSecondary

    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(22.dp)
            )
            if (showDot) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFEF4444))
                )
            }
        }
        Text(
            text = label,
            color = tint,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
        )
    }
}
