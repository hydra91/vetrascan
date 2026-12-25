package com.vetrascan.app.screens

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vetrascan.app.components.FloatingGlassBar
import com.vetrascan.app.components.VetraCard
import com.vetrascan.app.components.VetraMeshBackground
import com.vetrascan.app.data.PdfToolsEngine
import com.vetrascan.app.data.ScannedDoc
import com.vetrascan.app.theme.LocalVetraColors
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private data class SigStroke(
    val points: List<Offset>,
    val color: Color,
    val width: Float
)

@Composable
fun SignatureScreen(
    doc: ScannedDoc,
    wallpaperBitmap: ImageBitmap?,
    onBack: () -> Unit,
    onSignedSaved: (String) -> Unit
) {
    BackHandler { onBack() }

    val colors = LocalVetraColors.current
    val hazeState = remember { HazeState() }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    // Step 0: Gambar TTD | Step 1: Posisikan di atas halaman PDF
    var step by remember { mutableIntStateOf(0) }

    // State Kanvas Gambar
    val strokes = remember { mutableStateListOf<SigStroke>() }
    val activePoints = remember { mutableStateListOf<Offset>() }
    var drawTick by remember { mutableIntStateOf(0) }
    var inkColor by remember { mutableStateOf(Color(0xFF0F172A)) }
    var strokeWidth by remember { mutableFloatStateOf(9f) }

    // State Placement di PDF
    var signatureBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var pdfPages by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
    var selectedPageIdx by remember { mutableIntStateOf(0) }
    var normX by remember { mutableFloatStateOf(0.68f) }
    var normY by remember { mutableFloatStateOf(0.80f) }
    var sigWidthFraction by remember { mutableFloatStateOf(0.32f) }
    var previewSize by remember { mutableStateOf(IntSize.Zero) }
    var isSaving by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val context = androidx.compose.ui.platform.LocalContext.current

    LaunchedEffect(doc.file.absolutePath) {
        val res = PdfToolsEngine.renderPdfPages(doc.file, maxWidth = 1000)
        res.onSuccess { pdfPages = it }
            .onFailure { errorMsg = "Dokumen terkunci atau gagal dimuat." }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .haze(state = hazeState)
        ) {
            VetraMeshBackground(wallpaperBitmap = wallpaperBitmap)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(top = 84.dp, bottom = 16.dp, start = 16.dp, end = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (errorMsg != null) {
                    VetraCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = errorMsg ?: "",
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                } else if (step == 0) {
                    // STEP 1: KANVAS TANDA TANGAN
                    Text(
                        text = "1. Gambar Tanda Tangan Anda",
                        color = colors.textPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )

                    // Pilih warna tinta & ketebalan
                    VetraCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                listOf(
                                    Color(0xFF0F172A),
                                    Color(0xFF1D4ED8),
                                    Color(0xFFDC2626)
                                ).forEach { c ->
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .background(c)
                                            .border(
                                                width = if (inkColor == c) 3.dp else 1.dp,
                                                color = if (inkColor == c) colors.accent else Color.White,
                                                shape = CircleShape
                                            )
                                            .clickable { inkColor = c }
                                    )
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex) },
                                    enabled = strokes.isNotEmpty()
                                ) {
                                    Icon(Icons.Rounded.Undo, contentDescription = "Undo", tint = colors.textPrimary)
                                }
                                IconButton(
                                    onClick = { strokes.clear() },
                                    enabled = strokes.isNotEmpty()
                                ) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Hapus", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }

                    // Area Kanvas Putih
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(22.dp))
                            .background(Color.White)
                            .border(1.5.dp, colors.accent.copy(alpha = 0.4f), RoundedCornerShape(22.dp))
                            .pointerInput(inkColor, strokeWidth) {
                                detectDragGestures(
                                    onDragStart = { offset ->
                                        activePoints.clear()
                                        activePoints.add(offset)
                                        drawTick++
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        activePoints.add(change.position)
                                        drawTick++
                                    },
                                    onDragEnd = {
                                        if (activePoints.isNotEmpty()) {
                                            strokes.add(SigStroke(activePoints.toList(), inkColor, strokeWidth))
                                            activePoints.clear()
                                            drawTick++
                                        }
                                    }
                                )
                            }
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            // Trigger recompose
                            val ignoredTick = drawTick
                            if (ignoredTick >= 0) {
                                fun drawStroke(pts: List<Offset>, c: Color, w: Float) {
                                    if (pts.size == 1) {
                                        drawCircle(color = c, radius = w / 2f, center = pts.first())
                                    } else if (pts.size > 1) {
                                        val p = Path().apply {
                                            moveTo(pts.first().x, pts.first().y)
                                            for (i in 1 until pts.size) {
                                                lineTo(pts[i].x, pts[i].y)
                                            }
                                        }
                                        drawPath(
                                            path = p,
                                            color = c,
                                            style = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                        )
                                    }
                                }
                                strokes.forEach { drawStroke(it.points, it.color, it.width) }
                                if (activePoints.isNotEmpty()) {
                                    drawStroke(activePoints, inkColor, strokeWidth)
                                }
                            }
                        }

                        if (strokes.isEmpty() && activePoints.isEmpty()) {
                            Text(
                                text = "Tulis tanda tangan di sini...",
                                color = Color(0xFF94A3B8),
                                modifier = Modifier.align(Alignment.Center)
                            )
                        }
                    }

                    // Slider Ketebalan + Tombol Lanjut
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Tebal", color = colors.textSecondary, fontSize = 12.sp)
                        Slider(
                            value = strokeWidth,
                            onValueChange = { strokeWidth = it },
                            valueRange = 4f..18f,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                val bmp = renderStrokesToBitmap(strokes)
                                if (bmp != null) {
                                    signatureBitmap = bmp
                                    step = 1
                                }
                            },
                            enabled = strokes.isNotEmpty() && pdfPages.isNotEmpty(),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text("Pasang ke PDF")
                        }
                    }
                } else {
                    // STEP 2: GESER & ATUR UKURAN DI HALAMAN PDF
                    val currentBmp = pdfPages.getOrNull(selectedPageIdx)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "2. Geser Tanda Tangan",
                            color = colors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (pdfPages.size > 1) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    onClick = { if (selectedPageIdx > 0) selectedPageIdx-- },
                                    enabled = selectedPageIdx > 0
                                ) { Text("<") }
                                Text(
                                    text = "Hal ${selectedPageIdx + 1}/${pdfPages.size}",
                                    color = colors.textPrimary,
                                    fontSize = 13.sp
                                )
                                TextButton(
                                    onClick = { if (selectedPageIdx < pdfPages.lastIndex) selectedPageIdx++ },
                                    enabled = selectedPageIdx < pdfPages.lastIndex
                                ) { Text(">") }
                            }
                        }
                    }

                    // Area Preview Halaman PDF
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        if (currentBmp != null) {
                            val pageAspect = currentBmp.width.toFloat() / currentBmp.height.coerceAtLeast(1).toFloat()
                            val boxAspect = if (maxHeight > 0.dp) maxWidth / maxHeight else pageAspect
                            val fitMod = if (pageAspect > boxAspect) {
                                Modifier.fillMaxWidth().aspectRatio(pageAspect)
                            } else {
                                Modifier.fillMaxHeight().aspectRatio(pageAspect)
                            }
                            Box(
                                modifier = fitMod
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White)
                                    .onSizeChanged { previewSize = it }
                            ) {
                                Image(
                                    bitmap = currentBmp.asImageBitmap(),
                                    contentDescription = "Preview Halaman",
                                    contentScale = ContentScale.FillBounds,
                                    modifier = Modifier.fillMaxSize()
                                )

                                signatureBitmap?.let { sigBmp ->
                                    if (previewSize.width > 0 && previewSize.height > 0) {
                                        val sigPxW = previewSize.width * sigWidthFraction
                                        val sigAspect = sigBmp.height.toFloat() / sigBmp.width.coerceAtLeast(1).toFloat()
                                        val sigPxH = sigPxW * sigAspect

                                        val offsetX = (normX * previewSize.width - sigPxW / 2f)
                                            .coerceIn(0f, (previewSize.width - sigPxW).coerceAtLeast(0f))
                                        val offsetY = (normY * previewSize.height - sigPxH / 2f)
                                            .coerceIn(0f, (previewSize.height - sigPxH).coerceAtLeast(0f))

                                        val wDp = with(density) { sigPxW.toDp() }
                                        val hDp = with(density) { sigPxH.toDp() }

                                        Box(
                                            modifier = Modifier
                                                .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                                                .size(wDp, hDp)
                                                .border(1.5.dp, colors.accent, RoundedCornerShape(6.dp))
                                                .background(colors.accent.copy(alpha = 0.08f))
                                                .pointerInput(previewSize) {
                                                    detectDragGestures { change, dragAmount ->
                                                        change.consume()
                                                        if (previewSize.width > 0 && previewSize.height > 0) {
                                                            normX = (normX + dragAmount.x / previewSize.width).coerceIn(0.05f, 0.95f)
                                                            normY = (normY + dragAmount.y / previewSize.height).coerceIn(0.05f, 0.95f)
                                                        }
                                                    }
                                                }
                                        ) {
                                            Image(
                                                bitmap = sigBmp.asImageBitmap(),
                                                contentDescription = "Tanda Tangan",
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            CircularProgressIndicator(color = colors.accent)
                        }
                    }

                    // Kontrol Ukuran & Tombol Simpan
                    VetraCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Ukuran", color = colors.textSecondary, fontSize = 12.sp)
                                Spacer(modifier = Modifier.width(10.dp))
                                Slider(
                                    value = sigWidthFraction,
                                    onValueChange = { sigWidthFraction = it },
                                    valueRange = 0.14f..0.68f,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { step = 0 },
                                    modifier = Modifier.weight(1f),
                                    enabled = !isSaving
                                ) {
                                    Text("Gambar Ulang")
                                }
                                Button(
                                    onClick = {
                                        val sig = signatureBitmap ?: return@Button
                                        isSaving = true
                                        scope.launch {
                                            val result = PdfToolsEngine.stampSignatureOnPdf(
                                                context = context,
                                                source = doc.file,
                                                pageIndex = selectedPageIdx,
                                                signatureBitmap = sig,
                                                centerNormX = normX,
                                                centerNormY = normY,
                                                widthFraction = sigWidthFraction
                                            )
                                            isSaving = false
                                            result.onSuccess { outFile ->
                                                onSignedSaved("Berhasil disimpan: ${outFile.name}")
                                            }.onFailure { err ->
                                                errorMsg = "Gagal menempelkan TTD: ${err.localizedMessage}"
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    enabled = !isSaving
                                ) {
                                    if (isSaving) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = Color.White
                                        )
                                    } else {
                                        Text("Simpan PDF")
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
                Column {
                    Text(
                        text = "Tanda Tangan Digital",
                        color = colors.textPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = doc.name,
                        color = colors.textSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

private fun renderStrokesToBitmap(strokes: List<SigStroke>): Bitmap? {
    val allPts = strokes.flatMap { it.points }
    if (allPts.isEmpty()) return null

    var minX = Float.MAX_VALUE
    var minY = Float.MAX_VALUE
    var maxX = Float.MIN_VALUE
    var maxY = Float.MIN_VALUE
    allPts.forEach { p ->
        minX = min(minX, p.x)
        minY = min(minY, p.y)
        maxX = max(maxX, p.x)
        maxY = max(maxY, p.y)
    }

    val pad = 28f
    val width = ((maxX - minX) + pad * 2).toInt().coerceAtLeast(100)
    val height = ((maxY - minY) + pad * 2).toInt().coerceAtLeast(60)

    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)

    strokes.forEach { s ->
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = s.color.toArgb()
            strokeWidth = s.width
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        if (s.points.size == 1) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(s.points[0].x - minX + pad, s.points[0].y - minY + pad, s.width / 2f, paint)
        } else {
            val path = AndroidPath().apply {
                moveTo(s.points[0].x - minX + pad, s.points[0].y - minY + pad)
                for (i in 1 until s.points.size) {
                    lineTo(s.points[i].x - minX + pad, s.points[i].y - minY + pad)
                }
            }
            canvas.drawPath(path, paint)
        }
    }
    return bmp
}
