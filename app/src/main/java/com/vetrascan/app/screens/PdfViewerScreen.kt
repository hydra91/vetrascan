package com.vetrascan.app.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.vetrascan.app.components.FloatingGlassBar
import com.vetrascan.app.components.VetraCard
import com.vetrascan.app.components.VetraMeshBackground
import com.vetrascan.app.data.OcrDocumentResult
import com.vetrascan.app.data.PdfToolsEngine
import com.vetrascan.app.data.ScanRepository
import com.vetrascan.app.data.ScannedDoc
import com.vetrascan.app.theme.LocalVetraColors
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun PdfViewerScreen(
    doc: ScannedDoc,
    wallpaperBitmap: ImageBitmap?,
    ocrDocResult: OcrDocumentResult?,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onSaveExternalToArchive: (ScannedDoc) -> Unit,
    onRunOcr: (ScannedDoc, String?) -> Unit,
    onClearOcrOverlay: () -> Unit,
    onShowOcrDialog: (title: String, text: String) -> Unit,
    onCopyText: (String) -> Unit,
    onSaveSearchablePdf: (ScannedDoc, OcrDocumentResult) -> Unit,
    onExportJpg: (ScannedDoc, Int, String?) -> Unit,
    onOrganizePages: (ScannedDoc) -> Unit,
    onOpenSign: (ScannedDoc) -> Unit,
    onWatermarkDoc: (ScannedDoc) -> Unit,
    onCompressDoc: (ScannedDoc) -> Unit,
    onLockDoc: (ScannedDoc) -> Unit,
    onUnlockDoc: (ScannedDoc, String) -> Unit
) {
    BackHandler {
        if (ocrDocResult != null) {
            onClearOcrOverlay()
        } else {
            onBack()
        }
    }

    val colors = LocalVetraColors.current
    val hazeState = remember { HazeState() }
    val isExternal = ScanRepository.isExternalDoc(doc)

    var renderedPages by remember(doc.file.absolutePath) { mutableStateOf<List<Bitmap>>(emptyList()) }
    var isLoading by remember(doc.file.absolutePath) { mutableStateOf(true) }
    var needsPassword by remember(doc.file.absolutePath) { mutableStateOf(doc.isLocked) }
    var activePassword by remember(doc.file.absolutePath) { mutableStateOf<String?>(null) }
    var passwordAttempt by remember(doc.file.absolutePath) { mutableIntStateOf(0) }
    var passwordInput by remember { mutableStateOf("") }
    var passwordError by remember { mutableStateOf<String?>(null) }

    // State Pinch-to-Zoom & Pan (1x sampai 4x)
    var zoomScale by remember(doc.file.absolutePath) { mutableFloatStateOf(1f) }
    var panOffset by remember(doc.file.absolutePath) { mutableStateOf(Offset.Zero) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }

    fun clampPan(raw: Offset, scale: Float): Offset {
        if (scale <= 1.01f) return Offset.Zero
        val maxX = ((viewportSize.width * (scale - 1f)) / 2f).coerceAtLeast(0f)
        val maxY = ((viewportSize.height * (scale - 1f)) / 2f).coerceAtLeast(0f)
        return Offset(
            x = raw.x.coerceIn(-maxX, maxX),
            y = raw.y.coerceIn(-maxY, maxY)
        )
    }

    fun applyZoomStep(target: Float) {
        val next = target.coerceIn(1f, 4f)
        zoomScale = next
        panOffset = clampPan(panOffset, next)
    }

    // State Live OCR langsung di atas halaman PDF
    var showOcrTextLabels by remember { mutableStateOf(false) }
    var selectedLineIds by remember(doc.file.absolutePath, ocrDocResult) { mutableStateOf<Set<String>>(emptySet()) }

    // Mode Full Screen otomatis saat scroll, munculkan menu kembali saat layar ditekan setelah berhenti scroll
    val listState = remember(doc.file.absolutePath) { LazyListState() }
    var isFullScreen by remember(doc.file.absolutePath) { mutableStateOf(false) }
    var accumulatedScrollPx by remember(doc.file.absolutePath) { mutableFloatStateOf(0f) }
    var wasScrollingAtTouchDown by remember(doc.file.absolutePath) { mutableStateOf(false) }
    val latestOcrResult by rememberUpdatedState(ocrDocResult)

    val density = LocalDensity.current
    val scrollHideThresholdPx = remember(density) { with(density) { 12.dp.toPx() } }

    val nestedScrollConnection = remember(doc.file.absolutePath, scrollHideThresholdPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && !isFullScreen && !isLoading && !needsPassword) {
                    val deltaY = abs(available.y)
                    if (deltaY > 0.5f) {
                        accumulatedScrollPx += deltaY
                        if (accumulatedScrollPx >= scrollHideThresholdPx) {
                            isFullScreen = true
                            accumulatedScrollPx = 0f
                        }
                    }
                }
                return Offset.Zero
            }
        }
    }

    LaunchedEffect(listState.isScrollInProgress) {
        if (!listState.isScrollInProgress) {
            accumulatedScrollPx = 0f
        }
    }

    LaunchedEffect(ocrDocResult) {
        if (ocrDocResult != null) {
            isFullScreen = false
        }
    }

    LaunchedEffect(selectedLineIds.size) {
        if (selectedLineIds.isNotEmpty()) {
            isFullScreen = false
        }
    }

    // Jaga padding bar tetap stabil saat status bar & navigation bar disembunyikan/dimunculkan
    val orientation = LocalConfiguration.current.orientation
    val currentStatusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val currentNavBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var stableStatusBarTop by remember(orientation) { mutableStateOf(currentStatusBarTop) }
    var stableNavBarBottom by remember(orientation) { mutableStateOf(currentNavBarBottom) }
    if (currentStatusBarTop > 0.dp) {
        stableStatusBarTop = currentStatusBarTop
    }
    if (currentNavBarBottom > 0.dp) {
        stableNavBarBottom = currentNavBarBottom
    }
    val topBarInset = if (currentStatusBarTop > 0.dp) currentStatusBarTop else stableStatusBarTop
    val bottomBarInset = if (currentNavBarBottom > 0.dp) currentNavBarBottom else stableNavBarBottom

    val view = LocalView.current
    val shouldHideSystemBars = isFullScreen && !isLoading && !needsPassword

    LaunchedEffect(shouldHideSystemBars) {
        val window = view.context.findActivity()?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (shouldHideSystemBars) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    DisposableEffect(view) {
        onDispose {
            val window = view.context.findActivity()?.window ?: return@onDispose
            WindowCompat.getInsetsController(window, view)
                .show(WindowInsetsCompat.Type.systemBars())
        }
    }

    val selectedText = remember(ocrDocResult, selectedLineIds) {
        if (ocrDocResult == null || selectedLineIds.isEmpty()) ""
        else {
            ocrDocResult.pages.flatMap { it.lines }
                .filter { it.id in selectedLineIds }
                .joinToString("\n") { it.text }
        }
    }

    val totalDetectedLines = remember(ocrDocResult) {
        ocrDocResult?.pages?.sumOf { it.lines.size } ?: 0
    }

    LaunchedEffect(doc.file.absolutePath, activePassword, passwordAttempt) {
        if (doc.isLocked && activePassword == null) {
            isLoading = false
            needsPassword = true
            return@LaunchedEffect
        }
        isLoading = true
        passwordError = null
        val res = PdfToolsEngine.renderPdfPages(doc.file, password = activePassword, maxWidth = 1800)
        res.onSuccess { pages ->
            renderedPages = pages
            needsPassword = false
        }.onFailure { err ->
            if (err is SecurityException || doc.isLocked) {
                needsPassword = true
                if (activePassword != null) {
                    passwordError = "Password salah, silakan coba lagi."
                }
            }
        }
        isLoading = false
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
            } else if (needsPassword) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    VetraCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(44.dp)
                            )
                            Text(
                                text = "Dokumen Terkunci",
                                color = colors.textPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Masukkan password untuk membuka ${doc.name}",
                                color = colors.textSecondary,
                                fontSize = 13.sp
                            )
                            OutlinedTextField(
                                value = passwordInput,
                                onValueChange = { passwordInput = it },
                                label = { Text("Password PDF") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (passwordError != null) {
                                Text(
                                    text = passwordError ?: "",
                                    color = MaterialTheme.colorScheme.error,
                                    fontSize = 12.sp
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = { activePassword = passwordInput; passwordAttempt++ },
                                    enabled = passwordInput.isNotBlank(),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Buka")
                                }
                            }
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clipToBounds()
                        .nestedScroll(nestedScrollConnection)
                        .onSizeChanged { viewportSize = it }
                        .pointerInput(doc.file.absolutePath) {
                            awaitEachGesture {
                                awaitFirstDown(
                                    requireUnconsumed = false,
                                    pass = PointerEventPass.Initial
                                )
                                wasScrollingAtTouchDown = listState.isScrollInProgress
                            }
                        }
                        .pointerInput(doc.file.absolutePath) {
                            detectTapGestures(
                                onTap = {
                                    if (!wasScrollingAtTouchDown && !listState.isScrollInProgress) {
                                        if (isFullScreen) {
                                            isFullScreen = false
                                            accumulatedScrollPx = 0f
                                        } else if (latestOcrResult == null) {
                                            isFullScreen = true
                                        }
                                    }
                                },
                                onDoubleTap = { tapPos ->
                                    if (zoomScale > 1.05f) {
                                        zoomScale = 1f
                                        panOffset = Offset.Zero
                                    } else {
                                        val target = 2.2f
                                        val cx = viewportSize.width / 2f
                                        val cy = viewportSize.height / 2f
                                        val desired = Offset(
                                            x = (cx - tapPos.x) * (target - 1f),
                                            y = (cy - tapPos.y) * (target - 1f)
                                        )
                                        zoomScale = target
                                        panOffset = clampPan(desired, target)
                                    }
                                }
                            )
                        }
                        .pointerInput(doc.file.absolutePath) {
                            val slop = viewConfiguration.touchSlop
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                var panAccumulated = Offset.Zero
                                var isPanning = false
                                do {
                                    val event = awaitPointerEvent()
                                    val pressedCount = event.changes.count { it.pressed }
                                    if (pressedCount >= 2) {
                                        isPanning = false
                                        val zoomChange = event.calculateZoom()
                                        val panChange = event.calculatePan()
                                        val newScale = (zoomScale * zoomChange).coerceIn(1f, 4f)
                                        zoomScale = newScale
                                        panOffset = clampPan(panOffset + panChange, newScale)
                                        event.changes.forEach { change ->
                                            if (change.positionChanged()) change.consume()
                                        }
                                    } else if (pressedCount == 1 && zoomScale > 1.02f) {
                                        val panChange = event.calculatePan()
                                        if (panChange != Offset.Zero) {
                                            if (!isPanning) {
                                                panAccumulated += panChange
                                                if (panAccumulated.getDistance() > slop) {
                                                    isPanning = true
                                                    if (!isFullScreen) {
                                                        isFullScreen = true
                                                    }
                                                    panOffset = clampPan(panOffset + panAccumulated, zoomScale)
                                                    event.changes.forEach { change ->
                                                        if (change.positionChanged()) change.consume()
                                                    }
                                                }
                                            } else {
                                                if (!isFullScreen) {
                                                    isFullScreen = true
                                                }
                                                panOffset = clampPan(panOffset + panChange, zoomScale)
                                                event.changes.forEach { change ->
                                                    if (change.positionChanged()) change.consume()
                                                }
                                            }
                                        }
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        }
                ) {
                LazyColumn(
                    state = listState,
                    userScrollEnabled = zoomScale <= 1.02f,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = zoomScale
                            scaleY = zoomScale
                            translationX = panOffset.x
                            translationY = panOffset.y
                        },
                    contentPadding = PaddingValues(
                        top = if (ocrDocResult != null) 212.dp else 112.dp,
                        bottom = if (selectedLineIds.isNotEmpty()) 176.dp else 118.dp,
                        start = 16.dp,
                        end = 16.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    itemsIndexed(renderedPages) { index, bitmap ->
                        val pageAspect = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1).toFloat()
                        val pageOcr = ocrDocResult?.pages?.firstOrNull { it.pageIndex == index }

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            BoxWithConstraints(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(pageAspect)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.White)
                            ) {
                                Image(
                                    bitmap = bitmap.asImageBitmap(),
                                    contentDescription = "Halaman ${index + 1}",
                                    contentScale = ContentScale.FillBounds,
                                    modifier = Modifier.fillMaxSize()
                                )

                                // LAYER LIVE OCR LANGSUNG DI ATAS HALAMAN PDF
                                if (pageOcr != null && pageOcr.lines.isNotEmpty()) {
                                    val pageW = maxWidth
                                    val pageH = maxHeight
                                    pageOcr.lines.forEach { lineBox ->
                                        val isSelected = selectedLineIds.contains(lineBox.id)
                                        val xDp = pageW * lineBox.left
                                        val yDp = pageH * lineBox.top
                                        val wDp = (pageW * (lineBox.right - lineBox.left)).coerceAtLeast(18.dp)
                                        val hDp = (pageH * (lineBox.bottom - lineBox.top)).coerceAtLeast(13.dp)

                                        val boxBg = if (showOcrTextLabels) {
                                            if (isSelected) colors.accent.copy(alpha = 0.92f)
                                            else Color.White.copy(alpha = 0.90f)
                                        } else {
                                            if (isSelected) colors.accent.copy(alpha = 0.36f)
                                            else colors.accent.copy(alpha = 0.13f)
                                        }

                                        val borderCol = if (isSelected) {
                                            colors.accent
                                        } else {
                                            colors.accent.copy(alpha = 0.55f)
                                        }

                                        Box(
                                            modifier = Modifier
                                                .offset(x = xDp, y = yDp)
                                                .size(width = wDp, height = hDp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(boxBg)
                                                .border(
                                                    width = if (isSelected) 1.5.dp else 0.75.dp,
                                                    color = borderCol,
                                                    shape = RoundedCornerShape(4.dp)
                                                )
                                                .clickable {
                                                    selectedLineIds = if (isSelected) {
                                                        selectedLineIds - lineBox.id
                                                    } else {
                                                        selectedLineIds + lineBox.id
                                                    }
                                                },
                                            contentAlignment = Alignment.CenterStart
                                        ) {
                                            if (showOcrTextLabels) {
                                                val fontSp = (hDp.value * 0.62f).coerceIn(7f, 15f)
                                                Text(
                                                    text = lineBox.text,
                                                    color = if (isSelected) Color.White else Color(0xFF0F172A),
                                                    fontSize = fontSp.sp,
                                                    lineHeight = (fontSp + 1.5f).sp,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.padding(horizontal = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))
                            val lineBadge = if (pageOcr != null) " • ${pageOcr.lines.size} baris teks" else ""
                            Text(
                                text = "Halaman ${index + 1} dari ${renderedPages.size}$lineBadge",
                                color = colors.textSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
                }
            }
        }

        // Top Bar Kaca + Panel Kontrol Live OCR (tersembunyi otomatis saat full screen)
        AnimatedVisibility(
            visible = !isFullScreen || isLoading || needsPassword,
            enter = slideInVertically(
                animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)
            ) { -it } + fadeIn(animationSpec = tween(durationMillis = 220)),
            exit = slideOutVertically(
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
            ) { -it } + fadeOut(animationSpec = tween(durationMillis = 180)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .padding(top = topBarInset)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FloatingGlassBar(
                    hazeState = hazeState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            onClearOcrOverlay()
                            onBack()
                        },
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
                            text = doc.name,
                            color = colors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val pageText = if (renderedPages.isNotEmpty()) "${renderedPages.size} halaman"
                        else if (doc.isLocked) "Terkunci Password" else "${doc.pageCount} halaman"
                        val sub = if (isExternal) "$pageText • File Eksternal" else pageText
                        Text(
                            text = sub,
                            color = colors.textSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (isExternal) {
                            IconButton(
                                onClick = { onSaveExternalToArchive(doc) },
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(colors.accent.copy(alpha = 0.22f))
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SaveAlt,
                                    contentDescription = "Simpan ke Arsip VetraScan",
                                    tint = colors.accent
                                )
                            }
                        }

                        IconButton(
                            onClick = onShare,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(colors.accent.copy(alpha = 0.16f))
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = "Bagikan PDF",
                                tint = colors.accent
                            )
                        }
                    }
                }
            }

            // BAR KONTROL LIVE OCR LANGSUNG DI ATAS HALAMAN
            if (ocrDocResult != null && !needsPassword && !isLoading) {
                FloatingGlassBar(
                    hazeState = hazeState,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (selectedLineIds.isNotEmpty()) {
                                        "${selectedLineIds.size} baris dipilih"
                                    } else {
                                        "Live OCR ($totalDetectedLines baris) • Ketuk teks"
                                    },
                                    color = colors.textPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            IconButton(
                                onClick = {
                                    selectedLineIds = emptySet()
                                    onClearOcrOverlay()
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Tutup Mode OCR",
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OcrMiniPill(
                                icon = if (showOcrTextLabels) Icons.Rounded.Visibility else Icons.Rounded.Highlight,
                                label = if (showOcrTextLabels) "Mode: Teks" else "Mode: Sorot",
                                active = true,
                                onClick = { showOcrTextLabels = !showOcrTextLabels }
                            )

                            OcrMiniPill(
                                icon = Icons.Rounded.ContentCopy,
                                label = if (selectedLineIds.isNotEmpty()) "Salin Pilihan" else "Salin Semua",
                                active = false,
                                onClick = {
                                    val txt = if (selectedText.isNotBlank()) selectedText else ocrDocResult.fullText
                                    onCopyText(txt)
                                }
                            )

                            OcrMiniPill(
                                icon = Icons.Rounded.Article,
                                label = "Popup Teks",
                                active = false,
                                onClick = {
                                    val txt = if (selectedText.isNotBlank()) selectedText else ocrDocResult.fullText
                                    onShowOcrDialog(doc.name, txt)
                                }
                            )

                            if (!doc.isLocked) {
                                OcrMiniPill(
                                    icon = Icons.Rounded.SaveAlt,
                                    label = "Simpan PDF OCR",
                                    active = false,
                                    onClick = { onSaveSearchablePdf(doc, ocrDocResult) }
                                )
                            }

                            if (selectedLineIds.isNotEmpty()) {
                                OcrMiniPill(
                                    icon = Icons.Rounded.Deselect,
                                    label = "Batal Pilih",
                                    active = false,
                                    onClick = { selectedLineIds = emptySet() }
                                )
                            }
                        }
                    }
                }
            }
        }
        }

        // Bottom Area: Live Preview Teks Terpilih + Floating Toolkit Bar (tersembunyi otomatis saat full screen)
        AnimatedVisibility(
            visible = !isFullScreen && !needsPassword && !isLoading,
            enter = slideInVertically(
                animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)
            ) { it } + fadeIn(animationSpec = tween(durationMillis = 220)),
            exit = slideOutVertically(
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
            ) { it } + fadeOut(animationSpec = tween(durationMillis = 180)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .padding(bottom = bottomBarInset)
                    .padding(horizontal = 14.dp, vertical = 14.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Kontrol Zoom Ringkas (- | 100% | +) untuk Zoom In / Zoom Out cepat
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    FloatingGlassBar(
                        hazeState = hazeState,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            IconButton(
                                onClick = { applyZoomStep(zoomScale - 0.5f) },
                                enabled = zoomScale > 1.01f,
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Remove,
                                    contentDescription = "Zoom Out",
                                    tint = if (zoomScale > 1.01f) colors.textPrimary else colors.textSecondary.copy(alpha = 0.4f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Text(
                                text = "${(zoomScale * 100f).roundToInt()}%",
                                color = if (zoomScale > 1.01f) colors.accent else colors.textPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        zoomScale = 1f
                                        panOffset = Offset.Zero
                                    }
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                            IconButton(
                                onClick = { applyZoomStep(zoomScale + 0.5f) },
                                enabled = zoomScale < 3.99f,
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "Zoom In",
                                    tint = if (zoomScale < 3.99f) colors.textPrimary else colors.textSecondary.copy(alpha = 0.4f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                if (selectedText.isNotBlank()) {
                    FloatingGlassBar(
                        hazeState = hazeState,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {}
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = selectedText.replace("\n", " "),
                                color = colors.textPrimary,
                                fontSize = 12.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            FilledTonalButton(
                                onClick = { onCopyText(selectedText) },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Salin", fontSize = 12.sp)
                            }
                        }
                    }
                }

                FloatingGlassBar(
                    hazeState = hazeState,
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ViewerToolButton(
                            icon = Icons.Rounded.TextFields,
                            label = if (ocrDocResult != null) "OCR Aktif" else "OCR",
                            highlighted = ocrDocResult != null,
                            onClick = {
                                if (ocrDocResult != null) {
                                    onShowOcrDialog(doc.name, ocrDocResult.fullText)
                                } else {
                                    onRunOcr(doc, activePassword)
                                }
                            }
                        )
                        ViewerToolButton(
                            icon = Icons.Rounded.PhotoLibrary,
                            label = "Ke JPG",
                            onClick = {
                                val total = if (renderedPages.isNotEmpty()) renderedPages.size else doc.pageCount
                                onExportJpg(doc, total, activePassword)
                            }
                        )
                        if (!doc.isLocked) {
                            ViewerToolButton(
                                icon = Icons.Rounded.SwapVert,
                                label = "Atur Hal",
                                onClick = { onOrganizePages(doc) }
                            )
                            ViewerToolButton(
                                icon = Icons.Rounded.Draw,
                                label = "TTD",
                                onClick = { onOpenSign(doc) }
                            )
                            ViewerToolButton(
                                icon = Icons.Rounded.BrandingWatermark,
                                label = "Watermark",
                                onClick = { onWatermarkDoc(doc) }
                            )
                            ViewerToolButton(
                                icon = Icons.Rounded.Compress,
                                label = "Kompres",
                                onClick = { onCompressDoc(doc) }
                            )
                            ViewerToolButton(
                                icon = Icons.Rounded.Lock,
                                label = "Kunci",
                                onClick = { onLockDoc(doc) }
                            )
                        } else if (activePassword != null) {
                            ViewerToolButton(
                                icon = Icons.Rounded.LockOpen,
                                label = "Buka Kunci",
                                onClick = { onUnlockDoc(doc, activePassword!!) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OcrMiniPill(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalVetraColors.current
    val bg = if (active) colors.accent.copy(alpha = 0.22f) else colors.surfaceCard
    val fg = if (active) colors.accent else colors.textPrimary

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .border(1.dp, if (active) colors.accent else colors.borderBottom, RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = fg,
            modifier = Modifier.size(14.dp)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            color = fg,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun ViewerToolButton(
    icon: ImageVector,
    label: String,
    highlighted: Boolean = false,
    onClick: () -> Unit
) {
    val colors = LocalVetraColors.current
    Column(
        modifier = Modifier
            .widthIn(min = 58.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (highlighted) colors.accent.copy(alpha = 0.18f) else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = colors.accent,
            modifier = Modifier.size(21.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            color = if (highlighted) colors.accent else colors.textPrimary,
            fontSize = 10.sp,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

