package com.vetrascan.app

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.vetrascan.app.ads.AdManager
import com.vetrascan.app.components.ImagesToPdfDialog
import com.vetrascan.app.components.UpdateDialog
import com.vetrascan.app.update.AppReleaseInfo
import com.vetrascan.app.update.UpdateCheckOutcome
import com.vetrascan.app.update.UpdateManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import com.vetrascan.app.components.PdfCompressDialog
import com.vetrascan.app.components.PdfToJpgDialog
import com.vetrascan.app.components.WatermarkConfigDialog
import com.vetrascan.app.data.CompressLevel
import com.vetrascan.app.data.ImagesToPdfConfig
import com.vetrascan.app.data.PdfImageMargin
import com.vetrascan.app.data.PdfPageSize
import com.vetrascan.app.data.JpgExportResult
import com.vetrascan.app.data.JpgQuality
import com.vetrascan.app.data.OcrDocumentResult
import com.vetrascan.app.data.PdfToolsEngine
import com.vetrascan.app.data.ScanRepository
import com.vetrascan.app.data.ScannedDoc
import com.vetrascan.app.data.WatermarkConfig
import com.vetrascan.app.screens.AppLockOverlay
import com.vetrascan.app.screens.HomeScreen
import com.vetrascan.app.screens.PageOrganizerScreen
import com.vetrascan.app.screens.PdfViewerScreen
import com.vetrascan.app.screens.ProCameraScanScreen
import com.vetrascan.app.screens.SignatureScreen
import com.vetrascan.app.screens.SplashScreen
import com.vetrascan.app.security.BiometricHelper
import com.vetrascan.app.theme.AppThemeType
import com.vetrascan.app.theme.DocViewMode
import com.vetrascan.app.theme.ThemePreference
import com.vetrascan.app.theme.VetraScanTheme
import com.vetrascan.app.util.DisplayRefreshHelper
import com.vetrascan.app.util.RefreshRateInfo
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : FragmentActivity() {

    private val incomingIntentState = mutableStateOf<Intent?>(null)
    private var maxRefreshRatePrefFlag: Boolean = true

    override fun onResume() {
        super.onResume()
        DisplayRefreshHelper.applyRefreshRatePreference(this, maxRefreshRatePrefFlag)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            DisplayRefreshHelper.applyRefreshRatePreference(this, maxRefreshRatePrefFlag)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        incomingIntentState.value = intent
    }

    private fun extractSingleStreamUri(intent: Intent): Uri? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
    }

    private fun extractMultipleStreamUris(intent: Intent): List<Uri> {
        val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
        }
        return list?.toList() ?: emptyList()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)
        AdManager.initialize(applicationContext)
        enableEdgeToEdge()
        incomingIntentState.value = intent

        setContent {
            val scope = rememberCoroutineScope()
            val activeTheme by ThemePreference.getTheme(this)
                .collectAsState(initial = AppThemeType.LIQUID_GLASS)
            val docViewMode by ThemePreference.getDocViewMode(this)
                .collectAsState(initial = DocViewMode.DETAILS)
            val wallpaperPath by ThemePreference.getWallpaperPath(this)
                .collectAsState(initial = null)
            val appLockPref by ThemePreference.isAppLockEnabled(this)
                .collectAsState(initial = null)
            val maxRefreshRateEnabled by ThemePreference.isMaxRefreshRateEnabled(this)
                .collectAsState(initial = true)
            val autoCheckUpdateEnabled by ThemePreference.isAutoCheckUpdateEnabled(this)
                .collectAsState(initial = true)
            val defaultCompressQuality by ThemePreference.getDefaultCompressQuality(this)
                .collectAsState(initial = 60)
            val defaultScanPrefix by ThemePreference.getDefaultScanPrefix(this)
                .collectAsState(initial = "VetraScan")
            var refreshRateInfo by remember { mutableStateOf(RefreshRateInfo()) }

            // State Animated Splash Screen (lewati otomatis jika dibuka dari file PDF/Gambar eksternal)
            var showSplash by remember {
                val act = intent?.action
                val isExternalLaunch = act == Intent.ACTION_VIEW ||
                    act == Intent.ACTION_SEND ||
                    act == Intent.ACTION_SEND_MULTIPLE
                mutableStateOf(!isExternalLaunch)
            }

            // State Kunci Aplikasi Sidik Jari
            var isUnlocked by remember { mutableStateOf(false) }
            var suppressNextAutoLock by remember { mutableStateOf(false) }
            var autoPromptFired by remember { mutableStateOf(false) }

            var wallpaperBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
            var docs by remember { mutableStateOf<List<ScannedDoc>>(emptyList()) }
            var folders by remember { mutableStateOf<List<String>>(emptyList()) }

            // Navigasi layar
            var openedDoc by remember { mutableStateOf<ScannedDoc?>(null) }
            var signingDoc by remember { mutableStateOf<ScannedDoc?>(null) }
            var organizingDoc by remember { mutableStateOf<ScannedDoc?>(null) }
            var proScanFolder by remember { mutableStateOf<String?>(null) }

            // State Live OCR di dalam halaman PDF Viewer
            var activeViewerOcr by remember { mutableStateOf<OcrDocumentResult?>(null) }

            // State scan & Gambar ke PDF sementara
            var pendingPrefix by remember { mutableStateOf("VetraScan") }
            var pendingFolder by remember { mutableStateOf("") }
            var pendingImagesToPdf by remember { mutableStateOf<List<Uri>>(emptyList()) }
            var pendingImagesFolder by remember { mutableStateOf("") }

            // State Auto-Update GitHub Releases
            var availableUpdate by remember { mutableStateOf<AppReleaseInfo?>(null) }
            var showUpdateDialog by remember { mutableStateOf(false) }
            var isCheckingUpdate by remember { mutableStateOf(false) }

            // Overlay Loading, Hasil OCR Dialog, & Hasil Export JPG
            var busyMessage by remember { mutableStateOf<String?>(null) }
            var ocrResultTitle by remember { mutableStateOf<String?>(null) }
            var ocrResultText by remember { mutableStateOf("") }
            var ocrDialogDoc by remember { mutableStateOf<ScannedDoc?>(null) }
            var ocrDialogStructured by remember { mutableStateOf<OcrDocumentResult?>(null) }
            var jpgExportDone by remember { mutableStateOf<JpgExportResult?>(null) }

            // Quick dialog dari dalam PDF Viewer
            var viewerCompressTarget by remember { mutableStateOf<ScannedDoc?>(null) }
            var viewerLockTarget by remember { mutableStateOf<ScannedDoc?>(null) }
            var viewerLockPwd by remember { mutableStateOf("") }
            var viewerWatermarkTarget by remember { mutableStateOf<ScannedDoc?>(null) }
            var viewerJpgTarget by remember { mutableStateOf<Triple<ScannedDoc, Int, String?>?>(null) }

            fun toast(msg: String) {
                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
            }

            fun copyToClipboard(text: String) {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("OCR VetraScan", text))
                toast("Teks disalin ke clipboard!")
            }

            fun refreshAll() {
                scope.launch {
                    docs = ScanRepository.listDocs(this@MainActivity)
                    folders = ScanRepository.listFolders(this@MainActivity)
                }
            }

            fun triggerInterstitialAfterAction() {
                AdManager.showInterstitialIfReady(
                    activity = this@MainActivity,
                    onBeforeShow = { suppressNextAutoLock = true }
                )
            }

            fun runUpdateCheck(manual: Boolean) {
                if (isCheckingUpdate) return
                scope.launch {
                    isCheckingUpdate = true
                    val outcome = UpdateManager.checkForUpdate()
                    isCheckingUpdate = false
                    when (outcome) {
                        is UpdateCheckOutcome.Available -> {
                            availableUpdate = outcome.info
                            showUpdateDialog = true
                        }
                        is UpdateCheckOutcome.UpToDate -> {
                            availableUpdate = null
                            if (manual) {
                                toast("VetraScan v${outcome.currentVersion} sudah versi terbaru!")
                            }
                        }
                        is UpdateCheckOutcome.NoReleaseYet -> {
                            if (manual) {
                                toast("Belum ada rilis di GitHub (${outcome.repoSlug})")
                            }
                        }
                        is UpdateCheckOutcome.Error -> {
                            if (manual) {
                                toast("Gagal cek update: ${outcome.message}")
                            }
                        }
                    }
                }
            }

            fun openExternalPdfUri(uri: Uri) {
                scope.launch {
                    busyMessage = "Membuka dokumen PDF..."
                    val externalDoc = ScanRepository.openExternalPdfToCache(this@MainActivity, uri)
                    busyMessage = null
                    if (externalDoc != null) {
                        signingDoc = null
                        organizingDoc = null
                        activeViewerOcr = null
                        openedDoc = externalDoc
                    } else {
                        toast("Gagal membuka file PDF")
                    }
                }
            }

            // Tangani Intent eksternal (Buka PDF dari WhatsApp/File Manager, atau Bagikan Foto ke VetraScan)
            val currentIncoming = incomingIntentState.value
            LaunchedEffect(currentIncoming) {
                val inc = currentIncoming ?: return@LaunchedEffect
                when (inc.action) {
                    Intent.ACTION_VIEW -> {
                        val uri = inc.data
                        if (uri != null) {
                            openExternalPdfUri(uri)
                        }
                    }
                    Intent.ACTION_SEND -> {
                        val mime = inc.type.orEmpty()
                        val uri = extractSingleStreamUri(inc)
                        if (uri != null) {
                            if (mime.equals("application/pdf", ignoreCase = true)) {
                                openExternalPdfUri(uri)
                            } else if (mime.startsWith("image/", ignoreCase = true)) {
                                pendingImagesFolder = ""
                                pendingImagesToPdf = listOf(uri)
                            }
                        }
                    }
                    Intent.ACTION_SEND_MULTIPLE -> {
                        val mime = inc.type.orEmpty()
                        if (mime.startsWith("image/", ignoreCase = true)) {
                            val uris = extractMultipleStreamUris(inc)
                            if (uris.isNotEmpty()) {
                                pendingImagesFolder = ""
                                pendingImagesToPdf = uris
                            }
                        }
                    }
                }
                incomingIntentState.value = null
            }

            fun triggerAppUnlockPrompt() {
                BiometricHelper.authenticate(
                    activity = this@MainActivity,
                    title = "Buka VetraScan",
                    subtitle = "Gunakan Sidik Jari, Wajah, atau PIN perangkat",
                    onSuccess = { isUnlocked = true },
                    onError = { msg -> toast(msg) }
                )
            }

            // Kunci kembali saat aplikasi masuk background (kecuali saat buka kamera/galeri/share)
            DisposableEffect(this, appLockPref) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_STOP -> {
                            if (appLockPref == true && !suppressNextAutoLock) {
                                isUnlocked = false
                                autoPromptFired = false
                            }
                        }
                        Lifecycle.Event.ON_RESUME -> {
                            suppressNextAutoLock = false
                        }
                        else -> Unit
                    }
                }
                lifecycle.addObserver(observer)
                onDispose { lifecycle.removeObserver(observer) }
            }

            LaunchedEffect(appLockPref, isUnlocked) {
                if (appLockPref == false) {
                    isUnlocked = true
                } else if (appLockPref == true && !isUnlocked && !autoPromptFired) {
                    autoPromptFired = true
                    triggerAppUnlockPrompt()
                }
            }

            LaunchedEffect(Unit) {
                refreshAll()
                UpdateManager.cleanupOldApks(this@MainActivity)
                val shouldAutoCheck = try {
                    ThemePreference.isAutoCheckUpdateEnabled(this@MainActivity).first()
                } catch (_: Exception) {
                    true
                }
                if (shouldAutoCheck) {
                    delay(1800)
                    runUpdateCheck(manual = false)
                }
            }

            LaunchedEffect(maxRefreshRateEnabled) {
                maxRefreshRatePrefFlag = maxRefreshRateEnabled
                refreshRateInfo = DisplayRefreshHelper.applyRefreshRatePreference(
                    this@MainActivity,
                    maxRefreshRateEnabled
                )
            }

            LaunchedEffect(wallpaperPath) {
                wallpaperBitmap = ScanRepository.loadWallpaperBitmap(wallpaperPath)?.asImageBitmap()
            }

            LaunchedEffect(activeTheme) {
                val isDark = activeTheme == AppThemeType.DARK_GLASS ||
                    activeTheme == AppThemeType.PURE_AMOLED ||
                    activeTheme == AppThemeType.CYBER_NEON ||
                    activeTheme == AppThemeType.NOTHING_MATRIX
                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT
                        )
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT
                        )
                    }
                )
            }

            // Launcher Scanner ML Kit
            val scannerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartIntentSenderForResult()
            ) { result ->
                suppressNextAutoLock = false
                if (result.resultCode == Activity.RESULT_OK) {
                    val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
                    val pdfUri = scanResult?.pdf?.uri
                    if (pdfUri != null) {
                        scope.launch {
                            val saved = ScanRepository.saveScannedPdf(
                                context = this@MainActivity,
                                sourceUri = pdfUri,
                                prefix = pendingPrefix,
                                folderName = pendingFolder
                            )
                            if (saved != null) {
                                toast("PDF tersimpan: ${saved.name}")
                                refreshAll()
                                triggerInterstitialAfterAction()
                            } else {
                                toast("Gagal menyimpan PDF")
                            }
                        }
                    }
                }
            }

            // Launcher Pilih Banyak Gambar untuk Gambar -> PDF
            val imagesToPdfPicker = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.GetMultipleContents()
            ) { uris ->
                suppressNextAutoLock = false
                if (uris.isNotEmpty()) {
                    pendingImagesToPdf = pendingImagesToPdf + uris
                }
            }

            // Launcher Buka File PDF Eksternal dari Penyimpanan HP
            val externalPdfPicker = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri ->
                suppressNextAutoLock = false
                if (uri != null) {
                    openExternalPdfUri(uri)
                }
            }

            // Launcher Wallpaper Galeri
            val wallpaperLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.GetContent()
            ) { uri ->
                suppressNextAutoLock = false
                if (uri != null) {
                    scope.launch {
                        val savedPath = ScanRepository.saveWallpaperFromUri(this@MainActivity, uri)
                        if (savedPath != null) {
                            ThemePreference.saveWallpaperPath(this@MainActivity, savedPath)
                            toast("Wallpaper diterapkan!")
                        }
                    }
                }
            }

            fun launchDocumentScanner(prefix: String, pageLimit: Int, folderName: String) {
                pendingPrefix = prefix
                pendingFolder = folderName
                val options = GmsDocumentScannerOptions.Builder()
                    .setGalleryImportAllowed(true)
                    .setPageLimit(pageLimit)
                    .setResultFormats(
                        GmsDocumentScannerOptions.RESULT_FORMAT_PDF,
                        GmsDocumentScannerOptions.RESULT_FORMAT_JPEG
                    )
                    .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                    .build()

                GmsDocumentScanning.getClient(options)
                    .getStartScanIntent(this@MainActivity)
                    .addOnSuccessListener { intentSender ->
                        suppressNextAutoLock = true
                        scannerLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                    }
                    .addOnFailureListener { e ->
                        toast("Gagal membuka scanner: ${e.localizedMessage}")
                    }
            }

            fun handleToggleAppLock(wantEnable: Boolean) {
                if (wantEnable) {
                    val unavailable = BiometricHelper.availabilityMessage(this@MainActivity)
                    if (unavailable != null) {
                        toast(unavailable)
                        return
                    }
                    BiometricHelper.authenticate(
                        activity = this@MainActivity,
                        title = "Aktifkan Kunci Sidik Jari",
                        subtitle = "Verifikasi untuk mengunci VetraScan",
                        onSuccess = {
                            scope.launch {
                                ThemePreference.setAppLockEnabled(this@MainActivity, true)
                                isUnlocked = true
                                toast("Kunci Sidik Jari diaktifkan!")
                            }
                        },
                        onError = { msg -> toast(msg) }
                    )
                } else {
                    BiometricHelper.authenticate(
                        activity = this@MainActivity,
                        title = "Nonaktifkan Kunci Sidik Jari",
                        subtitle = "Verifikasi untuk melepas kunci aplikasi",
                        onSuccess = {
                            scope.launch {
                                ThemePreference.setAppLockEnabled(this@MainActivity, false)
                                isUnlocked = true
                                toast("Kunci Sidik Jari dinonaktifkan")
                            }
                        },
                        onError = { msg -> toast(msg) }
                    )
                }
            }

            fun runImagesToPdf(uris: List<Uri>, config: ImagesToPdfConfig) {
                scope.launch {
                    busyMessage = "Menggabungkan ${uris.size} gambar ke PDF..."
                    val finalCfg = config.copy(folderName = pendingImagesFolder)
                    val res = PdfToolsEngine.createPdfFromImages(this@MainActivity, uris, finalCfg)
                    busyMessage = null
                    res.onSuccess { outFile ->
                        toast("PDF dibuat: ${outFile.name}")
                        val updatedDocs = ScanRepository.listDocs(this@MainActivity)
                        docs = updatedDocs
                        folders = ScanRepository.listFolders(this@MainActivity)
                        val created = updatedDocs.firstOrNull { it.file.absolutePath == outFile.absolutePath }
                        if (created != null) {
                            activeViewerOcr = null
                            openedDoc = created
                        }
                        triggerInterstitialAfterAction()
                    }.onFailure { err ->
                        toast("Gagal membuat PDF: ${err.localizedMessage}")
                    }
                }
            }

            fun runExportToJpg(
                doc: ScannedDoc,
                pages: List<Int>,
                quality: JpgQuality,
                password: String? = null
            ) {
                scope.launch {
                    busyMessage = "Mengubah PDF ke gambar JPG..."
                    val res = PdfToolsEngine.exportPdfToJpg(
                        context = this@MainActivity,
                        source = doc.file,
                        selectedZeroBasedPages = pages,
                        quality = quality,
                        password = password
                    )
                    busyMessage = null
                    res.onSuccess { info ->
                        jpgExportDone = info
                    }.onFailure { err ->
                        toast("Gagal ekspor JPG: ${err.localizedMessage}")
                    }
                }
            }

            fun runOcrForDoc(
                doc: ScannedDoc,
                password: String? = null,
                openDirectlyOnPage: Boolean = false
            ) {
                scope.launch {
                    busyMessage = "Membaca teks & posisi (OCR Offline)..."
                    val res = PdfToolsEngine.extractStructuredOcrFromPdf(doc.file, password = password)
                    busyMessage = null
                    res.onSuccess { ocrDoc ->
                        if (openDirectlyOnPage) {
                            activeViewerOcr = ocrDoc
                            val count = ocrDoc.pages.sumOf { it.lines.size }
                            if (count > 0) {
                                toast("Live OCR aktif ($count baris)! Ketuk teks di halaman PDF.")
                            } else {
                                toast("Tidak ada teks yang terdeteksi di dokumen ini.")
                            }
                        } else {
                            ocrDialogDoc = doc
                            ocrDialogStructured = ocrDoc
                            ocrResultTitle = doc.name
                            ocrResultText = ocrDoc.fullText
                        }
                    }.onFailure { err ->
                        toast("OCR gagal: ${err.localizedMessage}")
                    }
                }
            }

            fun runSaveSearchablePdf(doc: ScannedDoc, ocrResult: OcrDocumentResult) {
                scope.launch {
                    busyMessage = "Menanam lapisan teks OCR ke PDF..."
                    val res = PdfToolsEngine.createSearchableOcrPdf(this@MainActivity, doc.file, ocrResult)
                    busyMessage = null
                    res.onSuccess { out ->
                        toast("PDF OCR tersimpan: ${out.name} (teks bisa diseleksi & dicari!)")
                        refreshAll()
                        triggerInterstitialAfterAction()
                    }.onFailure { err ->
                        toast("Gagal menyimpan PDF OCR: ${err.localizedMessage}")
                    }
                }
            }

            fun runCompressForDoc(doc: ScannedDoc, qualityPercent: Int) {
                scope.launch {
                    busyMessage = "Mengompres PDF ($qualityPercent%)..."
                    val oldSize = ScanRepository.formatSize(doc.sizeBytes)
                    val res = PdfToolsEngine.compressPdfByPercent(this@MainActivity, doc.file, qualityPercent)
                    busyMessage = null
                    res.onSuccess { out ->
                        val newSize = ScanRepository.formatSize(out.length())
                        toast("Berhasil! $oldSize -> $newSize (${out.name})")
                        refreshAll()
                        triggerInterstitialAfterAction()
                    }.onFailure { err ->
                        toast("Kompres gagal: ${err.localizedMessage}")
                    }
                }
            }

            fun runWatermarkForDoc(doc: ScannedDoc, config: WatermarkConfig) {
                scope.launch {
                    busyMessage = "Memasang watermark ke semua halaman..."
                    val res = PdfToolsEngine.applyWatermarkToPdf(this@MainActivity, doc.file, config)
                    busyMessage = null
                    res.onSuccess { out ->
                        toast("Watermark tersimpan: ${out.name}")
                        refreshAll()
                        triggerInterstitialAfterAction()
                    }.onFailure { err ->
                        toast("Gagal pasang watermark: ${err.localizedMessage}")
                    }
                }
            }

            fun runLockForDoc(doc: ScannedDoc, pwd: String) {
                scope.launch {
                    busyMessage = "Mengenkripsi PDF dengan password..."
                    val res = PdfToolsEngine.lockPdfWithPassword(this@MainActivity, doc.file, pwd)
                    busyMessage = null
                    res.onSuccess { out ->
                        toast("Terkunci: ${out.name}")
                        refreshAll()
                        triggerInterstitialAfterAction()
                    }.onFailure { err ->
                        toast("Gagal mengunci PDF: ${err.localizedMessage}")
                    }
                }
            }

            VetraScanTheme(themeType = activeTheme) {
                val lockEnabled = appLockPref
                if (showSplash) {
                    SplashScreen(
                        wallpaperBitmap = wallpaperBitmap,
                        onFinished = { showSplash = false }
                    )
                } else if (lockEnabled == null) {
                    Box(modifier = Modifier.fillMaxSize())
                } else if (lockEnabled && !isUnlocked) {
                    AppLockOverlay(
                        wallpaperBitmap = wallpaperBitmap,
                        onUnlockClick = { triggerAppUnlockPrompt() }
                    )
                } else {
                    Box(modifier = Modifier.fillMaxSize()) {
                        val activeSign = signingDoc
                        val activeOrganize = organizingDoc
                        val activeViewer = openedDoc
                        val activeProScanFolder = proScanFolder

                        when {
                            activeProScanFolder != null -> {
                                ProCameraScanScreen(
                                    onBack = { proScanFolder = null },
                                    onFinishCapture = { uris ->
                                        val targetFolder = activeProScanFolder
                                        proScanFolder = null
                                        if (uris.isNotEmpty()) {
                                            pendingImagesFolder = targetFolder
                                            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
                                            runImagesToPdf(
                                                uris = uris,
                                                config = ImagesToPdfConfig(
                                                    outputBaseName = "ScanProHD_$stamp",
                                                    pageSize = PdfPageSize.A4,
                                                    margin = PdfImageMargin.NONE,
                                                    jpegQuality = 95,
                                                    maxDimension = 2600,
                                                    directEmbedJpeg = true,
                                                    folderName = targetFolder
                                                )
                                            )
                                        }
                                    }
                                )
                            }
                            activeSign != null -> {
                                SignatureScreen(
                                    doc = activeSign,
                                    wallpaperBitmap = wallpaperBitmap,
                                    onBack = { signingDoc = null },
                                    onSignedSaved = { message ->
                                        signingDoc = null
                                        openedDoc = null
                                        activeViewerOcr = null
                                        toast(message)
                                        refreshAll()
                                        triggerInterstitialAfterAction()
                                    }
                                )
                            }

                            activeOrganize != null -> {
                                PageOrganizerScreen(
                                    doc = activeOrganize,
                                    wallpaperBitmap = wallpaperBitmap,
                                    onBack = { organizingDoc = null },
                                    onSaved = { message ->
                                        organizingDoc = null
                                        openedDoc = null
                                        activeViewerOcr = null
                                        toast(message)
                                        refreshAll()
                                        triggerInterstitialAfterAction()
                                    }
                                )
                            }

                            activeViewer != null -> {
                                PdfViewerScreen(
                                    doc = activeViewer,
                                    wallpaperBitmap = wallpaperBitmap,
                                    ocrDocResult = activeViewerOcr,
                                    onBack = {
                                        activeViewerOcr = null
                                        openedDoc = null
                                    },
                                    onShare = {
                                        suppressNextAutoLock = true
                                        ScanRepository.shareDoc(this@MainActivity, activeViewer.file)
                                    },
                                    onSaveExternalToArchive = { extDoc ->
                                        scope.launch {
                                            busyMessage = "Menyimpan ke arsip VetraScan..."
                                            val imported = ScanRepository.importExternalPdfToArchive(this@MainActivity, extDoc)
                                            busyMessage = null
                                            if (imported != null) {
                                                openedDoc = imported
                                                toast("Tersimpan di Arsip: ${imported.name}")
                                                refreshAll()
                                            } else {
                                                toast("Gagal menyimpan ke arsip")
                                            }
                                        }
                                    },
                                    onRunOcr = { doc, pwd ->
                                        runOcrForDoc(doc, password = pwd, openDirectlyOnPage = true)
                                    },
                                    onClearOcrOverlay = { activeViewerOcr = null },
                                    onShowOcrDialog = { title, text ->
                                        ocrDialogDoc = activeViewer
                                        ocrDialogStructured = activeViewerOcr
                                        ocrResultTitle = title
                                        ocrResultText = text
                                    },
                                    onCopyText = { text -> copyToClipboard(text) },
                                    onSaveSearchablePdf = { doc, ocrRes ->
                                        runSaveSearchablePdf(doc, ocrRes)
                                    },
                                    onExportJpg = { doc, total, pwd ->
                                        viewerJpgTarget = Triple(doc, total, pwd)
                                    },
                                    onOrganizePages = { doc -> organizingDoc = doc },
                                    onOpenSign = { doc -> signingDoc = doc },
                                    onWatermarkDoc = { doc -> viewerWatermarkTarget = doc },
                                    onCompressDoc = { doc -> viewerCompressTarget = doc },
                                    onLockDoc = { doc ->
                                        viewerLockPwd = ""
                                        viewerLockTarget = doc
                                    },
                                    onUnlockDoc = { doc, pwd ->
                                        scope.launch {
                                            busyMessage = "Menyimpan versi tanpa password..."
                                            val res = PdfToolsEngine.unlockPdf(this@MainActivity, doc.file, pwd)
                                            busyMessage = null
                                            res.onSuccess { out ->
                                                toast("Disimpan terbuka: ${out.name}")
                                                refreshAll()
                                            }.onFailure {
                                                toast("Gagal membuka kunci PDF")
                                            }
                                        }
                                    }
                                )
                            }

                            else -> {
                                HomeScreen(
                                    docs = docs,
                                    folders = folders,
                                    currentTheme = activeTheme,
                                    docViewMode = docViewMode,
                                    wallpaperBitmap = wallpaperBitmap,
                                    isAppLockEnabled = lockEnabled,
                                    isMaxRefreshRateEnabled = maxRefreshRateEnabled,
                                    refreshRateBadge = "${refreshRateInfo.activeHz} Hz",
                                    onToggleAppLock = { wantEnable -> handleToggleAppLock(wantEnable) },
                                    onToggleMaxRefreshRate = { wantMax ->
                                        scope.launch {
                                            ThemePreference.setMaxRefreshRateEnabled(this@MainActivity, wantMax)
                                            val info = DisplayRefreshHelper.applyRefreshRatePreference(this@MainActivity, wantMax)
                                            refreshRateInfo = info
                                            toast(
                                                if (wantMax) "Framerate maksimal aktif (${info.activeHz} Hz)"
                                                else "Framerate kembali mengikuti sistem"
                                            )
                                        }
                                    },
                                    onSelectTheme = { chosen ->
                                        scope.launch { ThemePreference.saveTheme(this@MainActivity, chosen) }
                                    },
                                    onSelectDocViewMode = { chosenMode ->
                                        scope.launch { ThemePreference.saveDocViewMode(this@MainActivity, chosenMode) }
                                    },
                                    onPickWallpaper = {
                                        suppressNextAutoLock = true
                                        wallpaperLauncher.launch("image/*")
                                    },
                                    onResetWallpaper = {
                                        scope.launch { ThemePreference.saveWallpaperPath(this@MainActivity, null) }
                                    },
                                    onStartScan = { prefix, limit, folder ->
                                        launchDocumentScanner(prefix, limit, folder)
                                    },
                                    onStartProCameraScan = { folder ->
                                        proScanFolder = folder
                                    },
                                    onPickImagesToPdf = { folder ->
                                        pendingImagesFolder = folder
                                        pendingImagesToPdf = emptyList()
                                        suppressNextAutoLock = true
                                        imagesToPdfPicker.launch("image/*")
                                    },
                                    onOpenExternalPdfPicker = {
                                        suppressNextAutoLock = true
                                        externalPdfPicker.launch(arrayOf("application/pdf"))
                                    },
                                    onOpenDoc = { doc ->
                                        activeViewerOcr = null
                                        openedDoc = doc
                                    },
                                    onShareDoc = { doc ->
                                        suppressNextAutoLock = true
                                        ScanRepository.shareDoc(this@MainActivity, doc.file)
                                    },
                                    onRenameDoc = { doc, newName ->
                                        scope.launch {
                                            if (ScanRepository.renameDoc(doc.file, newName)) refreshAll()
                                            else toast("Nama tidak valid atau sudah ada")
                                        }
                                    },
                                    onDeleteDoc = { doc ->
                                        scope.launch {
                                            if (ScanRepository.deleteDoc(doc.file)) {
                                                toast("Dokumen dihapus")
                                                refreshAll()
                                            }
                                        }
                                    },
                                    onDeleteDocs = { list ->
                                        scope.launch {
                                            val deleted = ScanRepository.deleteDocs(list.map { it.file })
                                            if (deleted > 0) {
                                                toast("$deleted dokumen dihapus")
                                                refreshAll()
                                            }
                                        }
                                    },
                                    onShareDocs = { list ->
                                        suppressNextAutoLock = true
                                        ScanRepository.shareDocs(this@MainActivity, list.map { it.file })
                                    },
                                    onMoveDocToFolder = { doc, targetFolder ->
                                        scope.launch {
                                            if (ScanRepository.moveDocToFolder(this@MainActivity, doc.file, targetFolder)) {
                                                toast("Dipindahkan ke ${targetFolder.ifBlank { "Utama" }}")
                                                refreshAll()
                                            }
                                        }
                                    },
                                    onMoveDocsToFolder = { list, targetFolder ->
                                        scope.launch {
                                            val moved = ScanRepository.moveDocsToFolder(
                                                this@MainActivity,
                                                list.map { it.file },
                                                targetFolder
                                            )
                                            if (moved > 0) {
                                                toast("$moved dokumen dipindahkan ke ${targetFolder.ifBlank { "Utama" }}")
                                                refreshAll()
                                            }
                                        }
                                    },
                                    onCreateFolder = { name ->
                                        scope.launch {
                                            if (ScanRepository.createFolder(this@MainActivity, name)) {
                                                toast("Folder '$name' dibuat")
                                                refreshAll()
                                            } else {
                                                toast("Nama folder tidak valid atau sudah ada")
                                            }
                                        }
                                    },
                                    onDeleteFolder = { name ->
                                        scope.launch {
                                            if (ScanRepository.deleteFolder(this@MainActivity, name)) {
                                                toast("Folder dihapus (file dipindah ke Utama)")
                                                refreshAll()
                                            }
                                        }
                                    },
                                    onExportPdfToJpg = { doc, pages, quality ->
                                        runExportToJpg(doc, pages, quality)
                                    },
                                    onOpenPageOrganizer = { doc -> organizingDoc = doc },
                                    onMergePdfs = { list, name ->
                                        scope.launch {
                                            busyMessage = "Menggabungkan ${list.size} file PDF..."
                                            val res = PdfToolsEngine.mergePdfs(
                                                this@MainActivity,
                                                list.map { it.file },
                                                name
                                            )
                                            busyMessage = null
                                            res.onSuccess { out ->
                                                toast("Berhasil digabung: ${out.name}")
                                                refreshAll()
                                                triggerInterstitialAfterAction()
                                            }.onFailure { err ->
                                                toast("Gagal menggabung: ${err.localizedMessage}")
                                            }
                                        }
                                    },
                                    onSplitPdf = { doc, pages, name ->
                                        scope.launch {
                                            busyMessage = "Memisahkan ${pages.size} halaman..."
                                            val res = PdfToolsEngine.splitPdf(this@MainActivity, doc.file, pages, name)
                                            busyMessage = null
                                            res.onSuccess { out ->
                                                toast("Disimpan: ${out.name}")
                                                refreshAll()
                                                triggerInterstitialAfterAction()
                                            }.onFailure { err ->
                                                toast("Gagal memisah: ${err.localizedMessage}")
                                            }
                                        }
                                    },
                                    onCompressPdf = { doc, lvl -> runCompressForDoc(doc, lvl) },
                                    onOpenSignScreen = { doc -> signingDoc = doc },
                                    onApplyWatermark = { doc, cfg -> runWatermarkForDoc(doc, cfg) },
                                    onRunOcr = { doc -> runOcrForDoc(doc, openDirectlyOnPage = false) },
                                    onLockPdf = { doc, pwd -> runLockForDoc(doc, pwd) },
                                    onOpenSaweria = {
                                        try {
                                            suppressNextAutoLock = true
                                            val intent = Intent(
                                                Intent.ACTION_VIEW,
                                                Uri.parse("https://saweria.co/hydra91")
                                            )
                                            startActivity(intent)
                                        } catch (_: Exception) {
                                            toast("Tidak dapat membuka browser untuk Saweria")
                                        }
                                    },
                                    isAutoCheckUpdateEnabled = autoCheckUpdateEnabled,
                                    defaultCompressQuality = defaultCompressQuality,
                                    defaultScanPrefix = defaultScanPrefix,
                                    onToggleAutoCheckUpdate = { enabled ->
                                        scope.launch {
                                            ThemePreference.setAutoCheckUpdateEnabled(this@MainActivity, enabled)
                                            toast(
                                                if (enabled) "Cek update otomatis diaktifkan"
                                                else "Cek update otomatis dimatikan"
                                            )
                                        }
                                    },
                                    onSaveDefaultCompressQuality = { pct ->
                                        scope.launch {
                                            ThemePreference.saveDefaultCompressQuality(this@MainActivity, pct)
                                            toast("Kualitas kompres default diset ke $pct%")
                                        }
                                    },
                                    onSaveDefaultScanPrefix = { prefix ->
                                        scope.launch {
                                            ThemePreference.saveDefaultScanPrefix(this@MainActivity, prefix)
                                            val clean = prefix.trim().ifBlank { "VetraScan" }
                                            toast("Awalan nama scan diset ke $clean")
                                        }
                                    },
                                    appVersionName = UpdateManager.currentVersionName(),
                                    isCheckingUpdate = isCheckingUpdate,
                                    hasAvailableUpdate = availableUpdate != null,
                                    onCheckForUpdate = {
                                        if (availableUpdate != null) {
                                            showUpdateDialog = true
                                        } else {
                                            runUpdateCheck(manual = true)
                                        }
                                    },
                                    onOpenGitHubReleases = {
                                        try {
                                            suppressNextAutoLock = true
                                            UpdateManager.openReleaseInBrowser(
                                                this@MainActivity,
                                                "https://github.com/${UpdateManager.repoSlug}/releases"
                                            )
                                        } catch (_: Exception) {
                                            toast("Tidak dapat membuka halaman GitHub")
                                        }
                                    },
                                    onNotifyMessage = { msg -> toast(msg) }
                                )
                            }
                        }

                        // Dialog Konfigurasi Gambar ke PDF
                        if (pendingImagesToPdf.isNotEmpty()) {
                            ImagesToPdfDialog(
                                imageUris = pendingImagesToPdf,
                                onUpdateUris = { updated -> pendingImagesToPdf = updated },
                                onAddMoreImages = {
                                    suppressNextAutoLock = true
                                    imagesToPdfPicker.launch("image/*")
                                },
                                onDismiss = { pendingImagesToPdf = emptyList() },
                                onConfirm = { uris, cfg ->
                                    pendingImagesToPdf = emptyList()
                                    runImagesToPdf(uris, cfg)
                                }
                            )
                        }

                        // Dialog Hasil Ekspor JPG
                        jpgExportDone?.let { info ->
                            AlertDialog(
                                onDismissRequest = { jpgExportDone = null },
                                title = { Text("Gambar JPG Tersimpan!", fontWeight = FontWeight.Bold) },
                                text = {
                                    Text(
                                        text = "${info.savedCount} gambar JPG berhasil disimpan ke:\n${info.locationLabel}",
                                        fontSize = 14.sp
                                    )
                                },
                                confirmButton = {
                                    Button(
                                        onClick = {
                                            val filesToShare = info.shareableFiles
                                            jpgExportDone = null
                                            suppressNextAutoLock = true
                                            ScanRepository.shareImages(this@MainActivity, filesToShare)
                                        }
                                    ) { Text("Bagikan Gambar") }
                                },
                                dismissButton = {
                                    TextButton(onClick = { jpgExportDone = null }) { Text("Selesai") }
                                }
                            )
                        }

                        // Dialog Hasil OCR (Klasik + Pintasan Tampilkan Langsung di Halaman PDF)
                        ocrResultTitle?.let { title ->
                            AlertDialog(
                                onDismissRequest = { ocrResultTitle = null },
                                title = { Text("Hasil OCR: $title", fontSize = 16.sp) },
                                text = {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = ocrResultText,
                                            onValueChange = { ocrResultText = it },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 180.dp, max = 300.dp)
                                                .verticalScroll(rememberScrollState()),
                                            label = { Text("Teks Terdeteksi (Bisa diedit)") }
                                        )
                                        val linkedDoc = ocrDialogDoc
                                        val linkedStruct = ocrDialogStructured
                                        if (linkedDoc != null && linkedStruct != null) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                if (openedDoc == null) {
                                                    OutlinedButton(
                                                        onClick = {
                                                            ocrResultTitle = null
                                                            openedDoc = linkedDoc
                                                            activeViewerOcr = linkedStruct
                                                        },
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Text("Lihat di PDF", fontSize = 12.sp)
                                                    }
                                                }
                                                if (!linkedDoc.isLocked) {
                                                    OutlinedButton(
                                                        onClick = {
                                                            ocrResultTitle = null
                                                            runSaveSearchablePdf(linkedDoc, linkedStruct)
                                                        },
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Text("Simpan PDF OCR", fontSize = 12.sp)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                },
                                confirmButton = {
                                    Button(onClick = { copyToClipboard(ocrResultText) }) {
                                        Text("Salin Semua")
                                    }
                                },
                                dismissButton = {
                                    Row {
                                        TextButton(
                                            onClick = {
                                                suppressNextAutoLock = true
                                                ScanRepository.shareText(this@MainActivity, title, ocrResultText)
                                            }
                                        ) { Text("Bagikan") }
                                        TextButton(onClick = { ocrResultTitle = null }) { Text("Tutup") }
                                    }
                                }
                            )
                        }

                        // Dialog PDF ke JPG dari Viewer
                        viewerJpgTarget?.let { (target, total, pwd) ->
                            PdfToJpgDialog(
                                doc = target,
                                totalPagesOverride = total,
                                onDismiss = { viewerJpgTarget = null },
                                onExport = { pages, quality ->
                                    viewerJpgTarget = null
                                    runExportToJpg(target, pages, quality, password = pwd)
                                }
                            )
                        }

                        // Dialog Watermark Cepat dari Viewer
                        viewerWatermarkTarget?.let { target ->
                            WatermarkConfigDialog(
                                doc = target,
                                onDismiss = { viewerWatermarkTarget = null },
                                onApply = { cfg ->
                                    viewerWatermarkTarget = null
                                    runWatermarkForDoc(target, cfg)
                                }
                            )
                        }

                        // Dialog Kompres Cepat dari Viewer (dengan Slider % + Perkiraan Ukuran)
                        viewerCompressTarget?.let { target ->
                            PdfCompressDialog(
                                doc = target,
                                initialQualityPercent = defaultCompressQuality,
                                onDismiss = { viewerCompressTarget = null },
                                onConfirmCompress = { qualityPct ->
                                    viewerCompressTarget = null
                                    runCompressForDoc(target, qualityPct)
                                }
                            )
                        }

                        // Dialog Kunci Cepat dari Viewer
                        viewerLockTarget?.let { target ->
                            AlertDialog(
                                onDismissRequest = { viewerLockTarget = null },
                                title = { Text("Kunci PDF dengan Password") },
                                text = {
                                    OutlinedTextField(
                                        value = viewerLockPwd,
                                        onValueChange = { viewerLockPwd = it },
                                        singleLine = true,
                                        visualTransformation = PasswordVisualTransformation(),
                                        label = { Text("Password baru") },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                },
                                confirmButton = {
                                    Button(
                                        onClick = {
                                            val pwd = viewerLockPwd
                                            viewerLockTarget = null
                                            runLockForDoc(target, pwd)
                                        },
                                        enabled = viewerLockPwd.isNotBlank()
                                    ) { Text("Kunci") }
                                },
                                dismissButton = {
                                    TextButton(onClick = { viewerLockTarget = null }) { Text("Batal") }
                                }
                            )
                        }

                        // Dialog Auto-Update APK dari GitHub Releases
                        val pendingUpdate = availableUpdate
                        if (showUpdateDialog && pendingUpdate != null) {
                            UpdateDialog(
                                release = pendingUpdate,
                                onDismiss = { showUpdateDialog = false },
                                onBeforeExternalIntent = { suppressNextAutoLock = true }
                            )
                        }

                        // Overlay Loading saat olah PDF/OCR/JPG/Gambar
                        busyMessage?.let { msg ->
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.55f))
                                    .clickable(enabled = false) {},
                                contentAlignment = Alignment.Center
                            ) {
                                Card(shape = MaterialTheme.shapes.large) {
                                    Column(
                                        modifier = Modifier.padding(24.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        CircularProgressIndicator()
                                        Text(msg, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
