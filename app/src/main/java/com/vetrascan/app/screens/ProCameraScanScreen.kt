package com.vetrascan.app.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.PointF
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.vetrascan.app.components.VetraCard
import com.vetrascan.app.data.PdfToolsEngine
import com.vetrascan.app.theme.LocalVetraColors
import com.vetrascan.app.util.DocumentScanProcessor
import com.vetrascan.app.util.ProScanFilter
import com.vetrascan.app.util.QuadPoints
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private data class SensorMaxInfo(
    val width: Int,
    val height: Int,
    val label: String
)

private data class PendingShotReview(
    val file: File,
    val previewBitmap: Bitmap,
    val initialQuad: QuadPoints
)

private fun detectMaxRearCameraResolution(context: Context): SensorMaxInfo? {
    return try {
        val mgr = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        var bestW = 0
        var bestH = 0
        for (id in mgr.cameraIdList) {
            val chars = mgr.getCameraCharacteristics(id)
            val facing = chars.get(CameraCharacteristics.LENS_FACING)
            if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: continue
                val sizes = map.getOutputSizes(ImageFormat.JPEG) ?: continue
                for (s in sizes) {
                    if (s.width.toLong() * s.height.toLong() > bestW.toLong() * bestH.toLong()) {
                        bestW = s.width
                        bestH = s.height
                    }
                }
            }
        }
        if (bestW > 0 && bestH > 0) {
            val mp = (bestW.toDouble() * bestH.toDouble()) / 1_000_000.0
            val mpStr = if (mp >= 10.0) String.format(Locale.US, "%.0f MP", mp) else String.format(Locale.US, "%.1f MP", mp)
            SensorMaxInfo(bestW, bestH, "${bestW}x${bestH} ($mpStr)")
        } else {
            null
        }
    } catch (_: Exception) {
        null
    }
}

@OptIn(ExperimentalCamera2Interop::class)
@Composable
fun ProCameraScanScreen(
    onBack: () -> Unit,
    onFinishCapture: (List<Uri>) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = LocalVetraColors.current
    val scope = rememberCoroutineScope()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val sensorMax = remember { detectMaxRearCameraResolution(context) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    // CameraX state
    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var imageCaptureRef by remember { mutableStateOf<ImageCapture?>(null) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }

    // Mode Kamera Pro + Auto-Scan
    var autoScanEnabled by remember { mutableStateOf(true) }
    var reviewCropEnabled by remember { mutableStateOf(true) }
    var defaultFilter by remember { mutableStateOf(ProScanFilter.DOC_CLEAN) }
    var flashMode by remember { mutableIntStateOf(ImageCapture.FLASH_MODE_AUTO) }
    var torchEnabled by remember { mutableStateOf(false) }
    var showGrid by remember { mutableStateOf(true) }
    var currentZoom by remember { mutableFloatStateOf(1f) }
    var maxZoom by remember { mutableFloatStateOf(4f) }

    // Live Auto-Scan Detection state
    var liveQuad by remember { mutableStateOf<QuadPoints?>(null) }
    var liveFrameAspect by remember { mutableFloatStateOf(0.75f) }
    var stabilityProgress by remember { mutableFloatStateOf(0f) }

    // Capture & Review state
    var isCapturing by remember { mutableStateOf(false) }
    var isProcessingShot by remember { mutableStateOf(false) }
    var showShutterFlash by remember { mutableStateOf(false) }
    var focusRingPos by remember { mutableStateOf<Offset?>(null) }
    var lastShotResLabel by remember { mutableStateOf<String?>(null) }
    var pendingReview by remember { mutableStateOf<PendingShotReview?>(null) }

    // Mutable refs agar ImageAnalysis di background thread selalu membaca state terbaru
    val autoScanStateRef = rememberUpdatedState(autoScanEnabled)
    val isBusyStateRef = rememberUpdatedState(isCapturing || isProcessingShot || pendingReview != null)
    var lastAutoShotMs by remember { mutableLongStateOf(0L) }
    var stableAnchorQuad by remember { mutableStateOf<QuadPoints?>(null) }
    var stableSinceMs by remember { mutableLongStateOf(0L) }

    val capturedFiles = remember { mutableStateListOf<File>() }
    var lastThumb by remember { mutableStateOf<Bitmap?>(null) }

    val shotsDir = remember {
        File(context.cacheDir, "pro_scan_shots").apply {
            if (exists()) listFiles()?.forEach { it.delete() }
            mkdirs()
        }
    }

    BackHandler {
        if (pendingReview != null) {
            pendingReview?.file?.delete()
            pendingReview = null
            lastAutoShotMs = System.currentTimeMillis()
        } else {
            onBack()
        }
    }

    LaunchedEffect(focusRingPos) {
        if (focusRingPos != null) {
            delay(900)
            focusRingPos = null
        }
    }

    LaunchedEffect(showShutterFlash) {
        if (showShutterFlash) {
            delay(130)
            showShutterFlash = false
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            try {
                boundCamera?.cameraControl?.enableTorch(false)
                cameraProviderRef?.unbindAll()
                analysisExecutor.shutdown()
            } catch (_: Exception) {
                // Abaikan saat lepas kamera
            }
        }
    }

    fun applyZoom(ratio: Float) {
        val cam = boundCamera ?: return
        val state = cam.cameraInfo.zoomState.value
        val minZ = state?.minZoomRatio ?: 1f
        val maxZ = state?.maxZoomRatio ?: maxZoom
        val safe = ratio.coerceIn(minZ, maxZ)
        cam.cameraControl.setZoomRatio(safe)
        currentZoom = safe
    }

    fun finalizeShotIntoBatch(file: File) {
        capturedFiles.add(file)
        scope.launch {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                val mp = (bounds.outWidth.toDouble() * bounds.outHeight.toDouble()) / 1_000_000.0
                val mpTxt = if (mp >= 10.0) String.format(Locale.US, "%.0f MP", mp) else String.format(Locale.US, "%.1f MP", mp)
                lastShotResLabel = "${bounds.outWidth}x${bounds.outHeight} ($mpTxt)"
            }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            lastThumb = PdfToolsEngine.loadSmallImageThumb(context, uri, maxDim = 150)
        }
    }

    fun takeHighResPhoto(detectedQuadHint: QuadPoints? = null) {
        val capture = imageCaptureRef ?: return
        if (isCapturing || isProcessingShot || pendingReview != null) return
        isCapturing = true
        showShutterFlash = true
        stabilityProgress = 0f
        stableAnchorQuad = null
        stableSinceMs = 0L

        capture.flashMode = if (torchEnabled) ImageCapture.FLASH_MODE_OFF else flashMode
        val outFile = File(shotsDir, "pro_scan_${System.currentTimeMillis()}.jpg")
        val outputOptions = ImageCapture.OutputFileOptions.Builder(outFile).build()

        capture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    scope.launch {
                        try {
                            if (reviewCropEnabled) {
                                val previewBmp = DocumentScanProcessor.decodeOrientedHighResBitmap(
                                    outFile,
                                    maxDimension = 1100
                                )
                                if (previewBmp != null) {
                                    val initialQuad = detectedQuadHint
                                        ?: DocumentScanProcessor.detectDocumentQuadFromBitmap(previewBmp)
                                    pendingReview = PendingShotReview(
                                        file = outFile,
                                        previewBitmap = previewBmp,
                                        initialQuad = initialQuad
                                    )
                                } else {
                                    finalizeShotIntoBatch(outFile)
                                }
                            } else {
                                isProcessingShot = true
                                val quad = detectedQuadHint ?: run {
                                    val quickBmp = DocumentScanProcessor.decodeOrientedHighResBitmap(outFile, maxDimension = 800)
                                    val q = if (quickBmp != null) {
                                        val res = DocumentScanProcessor.detectDocumentQuadFromBitmap(quickBmp)
                                        quickBmp.recycle()
                                        res
                                    } else {
                                        QuadPoints.fullFrame()
                                    }
                                    q
                                }
                                DocumentScanProcessor.warpFilterAndSaveFile(
                                    sourceFile = outFile,
                                    quad = quad,
                                    filter = defaultFilter,
                                    maxOutputDim = 2600,
                                    jpegQuality = 95
                                )
                                isProcessingShot = false
                                finalizeShotIntoBatch(outFile)
                                lastAutoShotMs = System.currentTimeMillis()
                            }
                        } finally {
                            isCapturing = false
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    isCapturing = false
                    Toast.makeText(
                        context,
                        "Gagal memotret: ${exception.localizedMessage}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        )
    }

    val takePhotoCallbackRef = rememberUpdatedState(::takeHighResPhoto)

    fun undoLastShot() {
        if (capturedFiles.isEmpty()) return
        val removed = capturedFiles.removeAt(capturedFiles.lastIndex)
        removed.delete()
        val prev = capturedFiles.lastOrNull()
        if (prev == null) {
            lastThumb = null
            lastShotResLabel = null
        } else {
            scope.launch {
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    prev
                )
                lastThumb = PdfToolsEngine.loadSmallImageThumb(context, uri, maxDim = 150)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (!hasCameraPermission) {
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
                            imageVector = Icons.Rounded.CameraAlt,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(46.dp)
                        )
                        Text(
                            text = "Izin Kamera Diperlukan",
                            color = colors.textPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Izinkan akses kamera untuk menggunakan Scan Pro HD dengan Auto-Scan & resolusi maksimal HP.",
                            color = colors.textSecondary,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = onBack) { Text("Kembali") }
                            Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                                Text("Izinkan Kamera")
                            }
                        }
                    }
                }
            }
        } else {
            // LIVE CAMERAX PREVIEW + REAL-TIME AUTO-SCAN IMAGE ANALYSIS
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            if (pendingReview != null) return@detectTapGestures
                            focusRingPos = offset
                            val pv = previewViewRef ?: return@detectTapGestures
                            val cam = boundCamera ?: return@detectTapGestures
                            val point = pv.meteringPointFactory.createPoint(offset.x, offset.y)
                            val action = FocusMeteringAction.Builder(
                                point,
                                FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                            )
                                .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                .build()
                            cam.cameraControl.startFocusAndMetering(action)
                        }
                    },
                factory = { ctx ->
                    val pv = PreviewView(ctx).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        implementationMode = PreviewView.ImplementationMode.PERFORMANCE
                    }
                    previewViewRef = pv

                    val providerFuture = ProcessCameraProvider.getInstance(ctx)
                    providerFuture.addListener(
                        {
                            try {
                                val provider = providerFuture.get()
                                cameraProviderRef = provider

                                // Kunci rasio sensor penuh 4:3 + resolusi tertinggi yang didukung kamera HP
                                val highResSelector = ResolutionSelector.Builder()
                                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                                    .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                                    .build()

                                val previewBuilder = Preview.Builder()
                                    .setResolutionSelector(highResSelector)
                                Camera2Interop.Extender(previewBuilder).apply {
                                    setCaptureRequestOption(
                                        CaptureRequest.CONTROL_AF_MODE,
                                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                                    )
                                }

                                // Mode MINIMIZE_LATENCY = jepret instan (<0.25 dtk) tanpa blur goyang tangan
                                val captureBuilder = ImageCapture.Builder()
                                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                                    .setResolutionSelector(highResSelector)
                                    .setJpegQuality(95)
                                    .setFlashMode(flashMode)
                                Camera2Interop.Extender(captureBuilder).apply {
                                    setCaptureRequestOption(
                                        CaptureRequest.CONTROL_AF_MODE,
                                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                                    )
                                    setCaptureRequestOption(
                                        CaptureRequest.EDGE_MODE,
                                        CaptureRequest.EDGE_MODE_HIGH_QUALITY
                                    )
                                    setCaptureRequestOption(
                                        CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                                        CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
                                    )
                                }
                                val imageCapture = captureBuilder.build()

                                val preview = previewBuilder.build().also {
                                    it.surfaceProvider = pv.surfaceProvider
                                }

                                val imageAnalysis = ImageAnalysis.Builder()
                                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                    .build()

                                var lastAnalyzeMs = 0L
                                imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                    try {
                                        val now = System.currentTimeMillis()
                                        if (now - lastAnalyzeMs < 95L) {
                                            return@setAnalyzer
                                        }
                                        lastAnalyzeMs = now

                                        if (!autoScanStateRef.value || isBusyStateRef.value) {
                                            ContextCompat.getMainExecutor(ctx).execute {
                                                liveQuad = null
                                                stabilityProgress = 0f
                                            }
                                            return@setAnalyzer
                                        }

                                        val detected = DocumentScanProcessor.detectDocumentQuadFromYPlane(imageProxy)
                                        ContextCompat.getMainExecutor(ctx).execute {
                                            if (!autoScanStateRef.value || isBusyStateRef.value) {
                                                liveQuad = null
                                                stabilityProgress = 0f
                                                return@execute
                                            }
                                            if (detected == null) {
                                                liveQuad = null
                                                stabilityProgress = 0f
                                                stableAnchorQuad = null
                                                stableSinceMs = 0L
                                                return@execute
                                            }

                                            liveFrameAspect = detected.frameAspect
                                            val prevLive = liveQuad
                                            val smoothed = if (prevLive != null) {
                                                prevLive.lerpTo(detected.quad, 0.38f)
                                            } else {
                                                detected.quad
                                            }
                                            liveQuad = smoothed

                                            val tNow = System.currentTimeMillis()
                                            if (tNow - lastAutoShotMs < 2200L) {
                                                stabilityProgress = 0f
                                                stableAnchorQuad = smoothed
                                                stableSinceMs = tNow
                                                return@execute
                                            }

                                            val anchor = stableAnchorQuad
                                            if (anchor == null || anchor.maxCornerDelta(smoothed) > 0.042f) {
                                                stableAnchorQuad = smoothed
                                                stableSinceMs = tNow
                                                stabilityProgress = 0f
                                            } else {
                                                val elapsed = tNow - stableSinceMs
                                                val holdTargetMs = 1050f
                                                val prog = (elapsed / holdTargetMs).coerceIn(0f, 1f)
                                                stabilityProgress = prog
                                                if (prog >= 1f) {
                                                    lastAutoShotMs = tNow
                                                    takePhotoCallbackRef.value.invoke(smoothed)
                                                }
                                            }
                                        }
                                    } finally {
                                        imageProxy.close()
                                    }
                                }

                                imageCaptureRef = imageCapture
                                provider.unbindAll()

                                val cam = provider.bindToLifecycle(
                                    lifecycleOwner,
                                    CameraSelector.DEFAULT_BACK_CAMERA,
                                    preview,
                                    imageCapture,
                                    imageAnalysis
                                )
                                boundCamera = cam
                                cam.cameraInfo.zoomState.value?.let { z ->
                                    maxZoom = z.maxZoomRatio
                                }
                            } catch (e: Exception) {
                                Toast.makeText(
                                    ctx,
                                    "Gagal menginisialisasi kamera: ${e.localizedMessage}",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        ContextCompat.getMainExecutor(ctx)
                    )
                    pv
                }
            )

            // Panduan Grid 3x3 Dokumen
            if (showGrid && pendingReview == null) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val col = Color.White.copy(alpha = 0.24f)
                    val w = size.width
                    val h = size.height
                    drawLine(col, Offset(w / 3f, 0f), Offset(w / 3f, h), strokeWidth = 1.5f)
                    drawLine(col, Offset(w * 2f / 3f, 0f), Offset(w * 2f / 3f, h), strokeWidth = 1.5f)
                    drawLine(col, Offset(0f, h / 3f), Offset(w, h / 3f), strokeWidth = 1.5f)
                    drawLine(col, Offset(0f, h * 2f / 3f), Offset(w, h * 2f / 3f), strokeWidth = 1.5f)
                }
            }

            // LIVE NEON QUAD OVERLAY (Deteksi Kertas Otomatis)
            if (autoScanEnabled && pendingReview == null) {
                val activeQuad = liveQuad
                if (activeQuad != null) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val canvasAspect = size.width / size.height.coerceAtLeast(1f)
                        val dispW: Float
                        val dispH: Float
                        val offX: Float
                        val offY: Float
                        if (liveFrameAspect > canvasAspect) {
                            dispH = size.height
                            dispW = size.height * liveFrameAspect
                            offX = (size.width - dispW) / 2f
                            offY = 0f
                        } else {
                            dispW = size.width
                            dispH = size.width / liveFrameAspect.coerceAtLeast(0.1f)
                            offX = 0f
                            offY = (size.height - dispH) / 2f
                        }

                        fun mapPt(p: PointF): Offset = Offset(offX + p.x * dispW, offY + p.y * dispH)
                        val p0 = mapPt(activeQuad.topLeft)
                        val p1 = mapPt(activeQuad.topRight)
                        val p2 = mapPt(activeQuad.bottomRight)
                        val p3 = mapPt(activeQuad.bottomLeft)

                        val path = Path().apply {
                            moveTo(p0.x, p0.y)
                            lineTo(p1.x, p1.y)
                            lineTo(p2.x, p2.y)
                            lineTo(p3.x, p3.y)
                            close()
                        }

                        val readyGreen = Color(0xFF10B981)
                        val outlineCol = if (stabilityProgress > 0.35f) readyGreen else colors.accent
                        drawPath(path = path, color = outlineCol.copy(alpha = 0.18f))
                        drawPath(
                            path = path,
                            color = outlineCol,
                            style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                        listOf(p0, p1, p2, p3).forEach { pt ->
                            drawCircle(color = Color.White, radius = 9f, center = pt)
                            drawCircle(color = outlineCol, radius = 6f, center = pt)
                        }
                    }
                }
            }

            // Indikator Fokus Sentuh
            focusRingPos?.let { pos ->
                Box(
                    modifier = Modifier
                        .offset { IntOffset((pos.x - 36f).roundToInt(), (pos.y - 36f).roundToInt()) }
                        .size(72.dp)
                        .border(2.dp, colors.accent, CircleShape)
                )
            }

            // Efek Kedip Shutter
            AnimatedVisibility(
                visible = showShutterFlash,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.White.copy(alpha = 0.45f))
                )
            }

            // TOP HUD: Kembali + Toggle Auto-Scan / Review Crop + Flash / Senter / Grid
            if (pendingReview == null) {
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)
                            )
                        )
                        .statusBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.50f))
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Kembali",
                                tint = Color.White
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Toggle Auto-Scan / Manual
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(
                                        if (autoScanEnabled) colors.accent.copy(alpha = 0.30f)
                                        else Color.Black.copy(alpha = 0.52f)
                                    )
                                    .border(
                                        1.dp,
                                        if (autoScanEnabled) colors.accent else Color.White.copy(alpha = 0.35f),
                                        RoundedCornerShape(20.dp)
                                    )
                                    .clickable {
                                        autoScanEnabled = !autoScanEnabled
                                        if (!autoScanEnabled) {
                                            liveQuad = null
                                            stabilityProgress = 0f
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = "Mode Auto Scan",
                                    tint = if (autoScanEnabled) colors.accent else Color.White,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (autoScanEnabled) "Auto" else "Manual",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            // Toggle Review Crop (ON = Edit 4 sudut & filter, OFF = Langsung Auto-Crop cepat)
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(
                                        if (reviewCropEnabled) colors.accent.copy(alpha = 0.25f)
                                        else Color.Black.copy(alpha = 0.52f)
                                    )
                                    .border(
                                        1.dp,
                                        if (reviewCropEnabled) colors.accent.copy(alpha = 0.8f) else Color.White.copy(alpha = 0.35f),
                                        RoundedCornerShape(20.dp)
                                    )
                                    .clickable { reviewCropEnabled = !reviewCropEnabled }
                                    .padding(horizontal = 9.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CropFree,
                                    contentDescription = "Edit Crop",
                                    tint = if (reviewCropEnabled) colors.accent else Color.White,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (reviewCropEnabled) "Crop" else "Cepat",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            // Toggle Senter (Torch)
                            IconButton(
                                onClick = {
                                    val next = !torchEnabled
                                    torchEnabled = next
                                    boundCamera?.cameraControl?.enableTorch(next)
                                },
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (torchEnabled) colors.accent.copy(alpha = 0.35f)
                                        else Color.Black.copy(alpha = 0.50f)
                                    )
                            ) {
                                Icon(
                                    imageVector = if (torchEnabled) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff,
                                    contentDescription = "Senter",
                                    tint = if (torchEnabled) colors.accent else Color.White,
                                    modifier = Modifier.size(19.dp)
                                )
                            }

                            // Siklus Flash (Auto / On / Off)
                            val flashIcon = when (flashMode) {
                                ImageCapture.FLASH_MODE_ON -> Icons.Rounded.FlashOn
                                ImageCapture.FLASH_MODE_OFF -> Icons.Rounded.FlashOff
                                else -> Icons.Rounded.FlashAuto
                            }
                            IconButton(
                                onClick = {
                                    flashMode = when (flashMode) {
                                        ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                                        ImageCapture.FLASH_MODE_ON -> ImageCapture.FLASH_MODE_OFF
                                        else -> ImageCapture.FLASH_MODE_AUTO
                                    }
                                    imageCaptureRef?.flashMode = flashMode
                                },
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.50f))
                            ) {
                                Icon(
                                    imageVector = flashIcon,
                                    contentDescription = "Mode Flash",
                                    tint = Color.White,
                                    modifier = Modifier.size(19.dp)
                                )
                            }

                            // Toggle Grid
                            IconButton(
                                onClick = { showGrid = !showGrid },
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (showGrid) colors.accent.copy(alpha = 0.28f)
                                        else Color.Black.copy(alpha = 0.50f)
                                    )
                            ) {
                                Icon(
                                    imageVector = if (showGrid) Icons.Rounded.GridOn else Icons.Rounded.GridOff,
                                    contentDescription = "Grid",
                                    tint = if (showGrid) colors.accent else Color.White,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }

                    // Badge Status Auto-Scan & Resolusi Sensor Maksimal
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black.copy(alpha = 0.60f))
                            .border(
                                1.dp,
                                if (stabilityProgress > 0.35f) Color(0xFF10B981) else colors.accent.copy(alpha = 0.55f),
                                RoundedCornerShape(16.dp)
                            )
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        val infoTxt = when {
                            autoScanEnabled && stabilityProgress > 0.35f -> "Kertas terkunci! Tahan sebentar... ${(stabilityProgress * 100).roundToInt()}%"
                            autoScanEnabled && liveQuad != null -> "Dokumen terdeteksi — tahan stabil untuk jepret otomatis"
                            lastShotResLabel != null -> "Scan Pro HD • Hasil: $lastShotResLabel"
                            sensorMax != null -> "Scan Pro HD • Max Kamera: ${sensorMax.label}"
                            else -> "Scan Pro HD • Arahkan ke kertas dokumen"
                        }
                        Text(
                            text = infoTxt,
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                // BOTTOM HUD: Zoom + Thumbnail / Undo + Shutter + Tombol Buat PDF
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))
                            )
                        )
                        .navigationBarsPadding()
                        .padding(horizontal = 18.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Pil Zoom Cepat
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf(1f to "1x", 1.5f to "1.5x", 2f to "2x").forEach { (ratio, label) ->
                            val active = abs(currentZoom - ratio) < 0.2f
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(
                                        if (active) colors.accent else Color.Black.copy(alpha = 0.52f)
                                    )
                                    .border(
                                        1.dp,
                                        if (active) Color.White else Color.White.copy(alpha = 0.35f),
                                        CircleShape
                                    )
                                    .clickable { applyZoom(ratio) }
                                    .padding(horizontal = 12.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = label,
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    // Baris Tombol Utama
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Kiri: Thumbnail Terakhir + Undo
                        Box(
                            modifier = Modifier.width(104.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (capturedFiles.isNotEmpty()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(50.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .border(1.5.dp, Color.White, RoundedCornerShape(10.dp))
                                            .background(Color.DarkGray)
                                    ) {
                                        val bmp = lastThumb
                                        if (bmp != null && !bmp.isRecycled) {
                                            Image(
                                                bitmap = bmp.asImageBitmap(),
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(2.dp)
                                                .clip(CircleShape)
                                                .background(colors.accent)
                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                        ) {
                                            Text(
                                                text = "${capturedFiles.size}",
                                                color = Color.White,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { undoLastShot() },
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = 0.18f))
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Undo,
                                            contentDescription = "Hapus Foto Terakhir",
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    text = if (autoScanEnabled) "Auto-Scan\nAktif" else "Ketuk layar\nuntuk fokus",
                                    color = Color.White.copy(alpha = 0.72f),
                                    fontSize = 11.sp,
                                    lineHeight = 14.sp
                                )
                            }
                        }

                        // Tengah: Tombol Shutter Besar (dengan cincin progres stabilitas Auto-Scan)
                        Box(
                            modifier = Modifier.size(80.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (autoScanEnabled && stabilityProgress > 0.05f) {
                                CircularProgressIndicator(
                                    progress = { stabilityProgress },
                                    color = Color(0xFF10B981),
                                    trackColor = Color.White.copy(alpha = 0.25f),
                                    strokeWidth = 4.dp,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .border(3.5.dp, Color.White, CircleShape)
                                    .padding(6.dp)
                                    .clip(CircleShape)
                                    .background(if (isCapturing || isProcessingShot) colors.accent else Color.White)
                                    .clickable(enabled = !isCapturing && !isProcessingShot) {
                                        takeHighResPhoto(liveQuad)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (isCapturing || isProcessingShot) {
                                    CircularProgressIndicator(
                                        color = Color.White,
                                        strokeWidth = 2.5.dp,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            }
                        }

                        // Kanan: Tombol Selesai & Buat PDF HD
                        Box(
                            modifier = Modifier.width(104.dp),
                            contentAlignment = Alignment.CenterEnd
                        ) {
                            Button(
                                onClick = {
                                    val uris = capturedFiles.map { f ->
                                        FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.fileprovider",
                                            f
                                        )
                                    }
                                    onFinishCapture(uris)
                                },
                                enabled = capturedFiles.isNotEmpty() && !isCapturing && !isProcessingShot,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Text(
                                    text = if (capturedFiles.isEmpty()) "Selesai" else "PDF (${capturedFiles.size})",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // OVERLAY REVIEW: CROP 4 SUDUT INTERAKTIF + 5 FILTER DOKUMEN HD
            pendingReview?.let { review ->
                CropAndFilterReviewOverlay(
                    review = review,
                    initialFilter = defaultFilter,
                    onRetake = {
                        review.file.delete()
                        pendingReview = null
                        lastAutoShotMs = System.currentTimeMillis()
                    },
                    onConfirm = { finalQuad, chosenFilter, extraRot ->
                        defaultFilter = chosenFilter
                        scope.launch {
                            isProcessingShot = true
                            val targetFile = review.file
                            pendingReview = null
                            DocumentScanProcessor.warpFilterAndSaveFile(
                                sourceFile = targetFile,
                                quad = finalQuad,
                                filter = chosenFilter,
                                extraRotationDeg = extraRot,
                                maxOutputDim = 2600,
                                jpegQuality = 95
                            )
                            isProcessingShot = false
                            finalizeShotIntoBatch(targetFile)
                            lastAutoShotMs = System.currentTimeMillis()
                        }
                    }
                )
            }

            // Overlay Loading saat meluruskan perspektif Ultra-HD
            if (isProcessingShot) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.65f)),
                    contentAlignment = Alignment.Center
                ) {
                    Card(shape = RoundedCornerShape(20.dp)) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator()
                            Text("Memotong & memproses Ultra-HD...", fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CropAndFilterReviewOverlay(
    review: PendingShotReview,
    initialFilter: ProScanFilter,
    onRetake: () -> Unit,
    onConfirm: (quad: QuadPoints, filter: ProScanFilter, extraRotDeg: Int) -> Unit
) {
    val colors = LocalVetraColors.current
    var extraRotation by remember(review.file.absolutePath) { mutableIntStateOf(0) }
    var activeFilter by remember(review.file.absolutePath) { mutableStateOf(initialFilter) }
    var quad by remember(review.file.absolutePath) { mutableStateOf(review.initialQuad) }
    var draggingCorner by remember { mutableIntStateOf(-1) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    val rotatedBaseBitmap = remember(review.previewBitmap, extraRotation) {
        if (extraRotation % 360 == 0) {
            review.previewBitmap
        } else {
            val m = Matrix().apply { postRotate(extraRotation.toFloat()) }
            Bitmap.createBitmap(
                review.previewBitmap,
                0,
                0,
                review.previewBitmap.width,
                review.previewBitmap.height,
                m,
                true
            )
        }
    }

    var displayBitmap by remember(rotatedBaseBitmap) { mutableStateOf(rotatedBaseBitmap) }
    LaunchedEffect(rotatedBaseBitmap, activeFilter) {
        displayBitmap = DocumentScanProcessor.applyFilterPreviewAsync(rotatedBaseBitmap, activeFilter)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF070A12))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Header Editor Crop & Filter
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Atur 4 Sudut & Filter HD",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(
                    onClick = {
                        quad = DocumentScanProcessor.detectDocumentQuadFromBitmap(rotatedBaseBitmap)
                    }
                ) {
                    Text("Auto", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                TextButton(
                    onClick = { quad = QuadPoints.fullFrame() }
                ) {
                    Text("Penuh", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
                }
                IconButton(
                    onClick = {
                        extraRotation = (extraRotation + 90) % 360
                        quad = QuadPoints.defaultInset()
                    },
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RotateRight,
                        contentDescription = "Putar 90 Derajat",
                        tint = Color.White,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }

        // Area Foto + 4 Titik Sudut yang Bisa Digeser Bebas
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .onSizeChanged { boxSize = it },
            contentAlignment = Alignment.Center
        ) {
            val bmpW = displayBitmap.width.toFloat().coerceAtLeast(1f)
            val bmpH = displayBitmap.height.toFloat().coerceAtLeast(1f)
            val boxW = boxSize.width.toFloat().coerceAtLeast(1f)
            val boxH = boxSize.height.toFloat().coerceAtLeast(1f)

            val scale = kotlin.math.min(boxW / bmpW, boxH / bmpH)
            val imgW = bmpW * scale
            val imgH = bmpH * scale
            val offX = (boxW - imgW) / 2f
            val offY = (boxH - imgH) / 2f

            Image(
                bitmap = displayBitmap.asImageBitmap(),
                contentDescription = "Pratinjau Scan",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(boxSize, imgW, imgH) {
                        detectDragGestures(
                            onDragStart = { start ->
                                val corners = listOf(
                                    Offset(offX + quad.topLeft.x * imgW, offY + quad.topLeft.y * imgH),
                                    Offset(offX + quad.topRight.x * imgW, offY + quad.topRight.y * imgH),
                                    Offset(offX + quad.bottomRight.x * imgW, offY + quad.bottomRight.y * imgH),
                                    Offset(offX + quad.bottomLeft.x * imgW, offY + quad.bottomLeft.y * imgH)
                                )
                                var bestIdx = -1
                                var bestDist = 110f
                                corners.forEachIndexed { idx, c ->
                                    val d = hypot((start.x - c.x).toDouble(), (start.y - c.y).toDouble()).toFloat()
                                    if (d < bestDist) {
                                        bestDist = d
                                        bestIdx = idx
                                    }
                                }
                                draggingCorner = bestIdx
                            },
                            onDragEnd = { draggingCorner = -1 },
                            onDragCancel = { draggingCorner = -1 },
                            onDrag = { change, _ ->
                                if (draggingCorner < 0) return@detectDragGestures
                                change.consume()
                                val nx = ((change.position.x - offX) / imgW).coerceIn(0.01f, 0.99f)
                                val ny = ((change.position.y - offY) / imgH).coerceIn(0.01f, 0.99f)
                                val pt = PointF(nx, ny)
                                quad = when (draggingCorner) {
                                    0 -> quad.copy(topLeft = pt)
                                    1 -> quad.copy(topRight = pt)
                                    2 -> quad.copy(bottomRight = pt)
                                    else -> quad.copy(bottomLeft = pt)
                                }
                            }
                        )
                    }
            ) {
                fun toScreen(p: PointF) = Offset(offX + p.x * imgW, offY + p.y * imgH)
                val p0 = toScreen(quad.topLeft)
                val p1 = toScreen(quad.topRight)
                val p2 = toScreen(quad.bottomRight)
                val p3 = toScreen(quad.bottomLeft)

                val path = Path().apply {
                    moveTo(p0.x, p0.y)
                    lineTo(p1.x, p1.y)
                    lineTo(p2.x, p2.y)
                    lineTo(p3.x, p3.y)
                    close()
                }
                drawPath(path = path, color = colors.accent.copy(alpha = 0.14f))
                drawPath(
                    path = path,
                    color = colors.accent,
                    style = Stroke(width = 4.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                listOf(p0, p1, p2, p3).forEachIndexed { idx, pt ->
                    val isDragging = idx == draggingCorner
                    drawCircle(
                        color = colors.accent.copy(alpha = if (isDragging) 0.45f else 0.25f),
                        radius = if (isDragging) 34f else 24f,
                        center = pt
                    )
                    drawCircle(color = Color.White, radius = 14f, center = pt)
                    drawCircle(color = colors.accent, radius = 9f, center = pt)
                }
            }
        }

        // Baris 5 Pilihan Filter Dokumen HD
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(ProScanFilter.entries) { flt ->
                val selected = flt == activeFilter
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (selected) colors.accent else Color.White.copy(alpha = 0.10f)
                        )
                        .border(
                            1.dp,
                            if (selected) Color.White else Color.White.copy(alpha = 0.22f),
                            RoundedCornerShape(14.dp)
                        )
                        .clickable { activeFilter = flt }
                        .padding(horizontal = 13.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = flt.label,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        // Tombol Ulangi & Simpan Halaman
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = onRetake,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Foto Ulang")
            }
            Button(
                onClick = { onConfirm(quad, activeFilter, extraRotation) },
                modifier = Modifier.weight(1.4f),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Simpan Halaman HD")
            }
        }
    }
}
