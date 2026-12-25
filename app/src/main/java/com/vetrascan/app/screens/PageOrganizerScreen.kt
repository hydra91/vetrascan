package com.vetrascan.app.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vetrascan.app.components.FloatingGlassBar
import com.vetrascan.app.components.VetraCard
import com.vetrascan.app.components.VetraMeshBackground
import com.vetrascan.app.data.PageEditSpec
import com.vetrascan.app.data.PdfToolsEngine
import com.vetrascan.app.data.ScannedDoc
import com.vetrascan.app.theme.LocalVetraColors
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
import kotlinx.coroutines.launch

private data class OrganizerPageItem(
    val uid: Int,
    val originalIndex: Int,
    val extraRotation: Int = 0
)

@Composable
fun PageOrganizerScreen(
    doc: ScannedDoc,
    wallpaperBitmap: ImageBitmap?,
    onBack: () -> Unit,
    onSaved: (String) -> Unit
) {
    BackHandler { onBack() }

    val colors = LocalVetraColors.current
    val hazeState = remember { HazeState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var thumbnails by remember(doc.file.absolutePath) { mutableStateOf<List<Bitmap>>(emptyList()) }
    var pageItems by remember(doc.file.absolutePath) { mutableStateOf<List<OrganizerPageItem>>(emptyList()) }
    var isLoading by remember(doc.file.absolutePath) { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    var showSaveDialog by remember { mutableStateOf(false) }
    var outputNameInput by remember(doc.file.absolutePath) {
        mutableStateOf("${doc.file.nameWithoutExtension}_Urut")
    }

    LaunchedEffect(doc.file.absolutePath) {
        isLoading = true
        errorMsg = null
        val res = PdfToolsEngine.renderPageThumbnails(doc.file, thumbWidth = 280)
        res.onSuccess { bmps ->
            thumbnails = bmps
            pageItems = bmps.indices.map { idx -> OrganizerPageItem(uid = idx, originalIndex = idx) }
        }.onFailure { err ->
            errorMsg = "Gagal memuat halaman PDF: ${err.localizedMessage}"
        }
        isLoading = false
    }

    DisposableEffect(doc.file.absolutePath) {
        onDispose {
            thumbnails.forEach { bmp ->
                if (!bmp.isRecycled) bmp.recycle()
            }
        }
    }

    fun moveItem(fromIdx: Int, toIdx: Int) {
        if (fromIdx !in pageItems.indices || toIdx !in pageItems.indices) return
        val mutable = pageItems.toMutableList()
        val item = mutable.removeAt(fromIdx)
        mutable.add(toIdx, item)
        pageItems = mutable
    }

    fun rotateItem(idx: Int) {
        if (idx !in pageItems.indices) return
        val mutable = pageItems.toMutableList()
        val cur = mutable[idx]
        mutable[idx] = cur.copy(extraRotation = (cur.extraRotation + 90) % 360)
        pageItems = mutable
    }

    fun deleteItem(idx: Int) {
        if (pageItems.size <= 1 || idx !in pageItems.indices) return
        val mutable = pageItems.toMutableList()
        mutable.removeAt(idx)
        pageItems = mutable
    }

    fun resetOrder() {
        pageItems = thumbnails.indices.map { idx -> OrganizerPageItem(uid = idx, originalIndex = idx) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .haze(state = hazeState)
        ) {
            VetraMeshBackground(wallpaperBitmap = wallpaperBitmap)

            if (isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.accent)
                }
            } else if (errorMsg != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    VetraCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = errorMsg ?: "",
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(20.dp)
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        top = 114.dp,
                        bottom = 118.dp,
                        start = 16.dp,
                        end = 16.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Text(
                            text = "Gunakan panah Naik/Turun untuk mengatur urutan, Putar 90°, atau Hapus halaman.",
                            color = colors.textSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }

                    itemsIndexed(pageItems, key = { _, item -> item.uid }) { index, item ->
                        val bmp = thumbnails.getOrNull(item.originalIndex)
                        VetraCard(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Thumbnail Halaman
                                Box(
                                    modifier = Modifier
                                        .size(width = 68.dp, height = 92.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color.White)
                                        .border(1.dp, colors.accent.copy(alpha = 0.25f), RoundedCornerShape(10.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (bmp != null && !bmp.isRecycled) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "Halaman ${item.originalIndex + 1}",
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(2.dp)
                                                .graphicsLayer {
                                                    rotationZ = item.extraRotation.toFloat()
                                                }
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.width(14.dp))

                                // Info Posisi & Halaman Asli
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Posisi #${index + 1}",
                                        color = colors.textPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.sp
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    val rotLabel = if (item.extraRotation != 0) " • Putar ${item.extraRotation}°" else ""
                                    Text(
                                        text = "Asli: Hal ${item.originalIndex + 1}$rotLabel",
                                        color = colors.textSecondary,
                                        fontSize = 12.sp
                                    )

                                    Spacer(modifier = Modifier.height(8.dp))

                                    // Baris Tombol Aksi
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        FilledTonalIconButton(
                                            onClick = { moveItem(index, index - 1) },
                                            enabled = index > 0,
                                            modifier = Modifier.size(36.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.KeyboardArrowUp,
                                                contentDescription = "Naik",
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        FilledTonalIconButton(
                                            onClick = { moveItem(index, index + 1) },
                                            enabled = index < pageItems.lastIndex,
                                            modifier = Modifier.size(36.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                                contentDescription = "Turun",
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        FilledTonalIconButton(
                                            onClick = { rotateItem(index) },
                                            modifier = Modifier.size(36.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.RotateRight,
                                                contentDescription = "Putar 90°",
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                        FilledTonalIconButton(
                                            onClick = { deleteItem(index) },
                                            enabled = pageItems.size > 1,
                                            modifier = Modifier.size(36.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Delete,
                                                contentDescription = "Hapus Halaman",
                                                tint = if (pageItems.size > 1) MaterialTheme.colorScheme.error else colors.textSecondary,
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Top Bar Kaca
        FloatingGlassBar(
            hazeState = hazeState,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(colors.surfaceCard)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Kembali",
                        tint = colors.textPrimary
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Atur Urutan Halaman",
                        color = colors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${doc.name} • ${pageItems.size} hal",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = { resetOrder() },
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(colors.accent.copy(alpha = 0.14f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Reset Urutan",
                        tint = colors.accent
                    )
                }
            }
        }

        // Bottom Floating Save Bar
        if (!isLoading && errorMsg == null && pageItems.isNotEmpty()) {
            FloatingGlassBar(
                hazeState = hazeState,
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp)
                    .fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "${pageItems.size} Halaman Siap",
                            color = colors.textPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "Kualitas PDF asli terjaga",
                            color = colors.textSecondary,
                            fontSize = 11.sp
                        )
                    }

                    Button(
                        onClick = { showSaveDialog = true },
                        enabled = !isSaving,
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                        } else {
                            Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Simpan PDF")
                        }
                    }
                }
            }
        }
    }

    // Dialog Konfirmasi Nama File Hasil
    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Simpan Urutan Baru") },
            text = {
                OutlinedTextField(
                    value = outputNameInput,
                    onValueChange = { outputNameInput = it },
                    singleLine = true,
                    label = { Text("Nama file PDF baru") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSaveDialog = false
                        isSaving = true
                        val specs = pageItems.map { PageEditSpec(it.originalIndex, it.extraRotation) }
                        scope.launch {
                            val res = PdfToolsEngine.reorderAndSavePdf(
                                context = context,
                                source = doc.file,
                                pageSpecs = specs,
                                outputBaseName = outputNameInput
                            )
                            isSaving = false
                            res.onSuccess { out ->
                                onSaved("Urutan disimpan: ${out.name}")
                            }.onFailure { err ->
                                errorMsg = "Gagal menyimpan urutan: ${err.localizedMessage}"
                            }
                        }
                    }
                ) { Text("Simpan") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("Batal") }
            }
        )
    }
}
