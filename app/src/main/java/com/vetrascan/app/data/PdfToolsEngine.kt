package com.vetrascan.app.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.LruCache
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.rendering.ImageType
import com.tom_roush.pdfbox.rendering.PDFRenderer as PdfBoxRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.min
import kotlin.math.roundToInt

enum class CompressLevel(val label: String, val desc: String, val maxWidth: Int, val jpegQuality: Int) {
    LIGHT("Ringan (Tajam)", "Kualitas tetap tajam, ukuran turun sedang", 1450, 82),
    MEDIUM("Seimbang (Rekomendasi)", "Cocok untuk kirim WhatsApp & Email", 1050, 62),
    EXTREME("Ekstrem (Super Kecil)", "Ukuran sekecil mungkin, teks tetap terbaca", 760, 40)
}

enum class JpgQuality(val label: String, val desc: String, val maxWidth: Int, val jpegQuality: Int) {
    STANDARD("Standar (Ringan)", "Cepat & hemat ruang, cocok untuk WhatsApp", 1240, 82),
    HIGH("HD (Tajam)", "Detail teks jernih untuk dokumen & arsip", 1800, 92),
    ULTRA("Ultra HD (Cetak)", "Resolusi maksimal untuk keperluan cetak", 2400, 96)
}

enum class PdfPageSize(val label: String) {
    A4("A4 (Standar)"),
    AUTO("Otomatis (Sesuai Foto)"),
    LETTER("Letter")
}

enum class PdfImageMargin(val label: String, val marginPts: Float) {
    NONE("Penuh (0 mm)", 0f),
    SMALL("Tipis", 22f),
    NORMAL("Standar", 42f)
}

data class ImagesToPdfConfig(
    val outputBaseName: String,
    val pageSize: PdfPageSize = PdfPageSize.A4,
    val margin: PdfImageMargin = PdfImageMargin.SMALL,
    val jpegQuality: Int = 88,
    val maxDimension: Int = 2600,
    val directEmbedJpeg: Boolean = false,
    val folderName: String = ""
)

data class JpgExportResult(
    val savedCount: Int,
    val locationLabel: String,
    val shareableFiles: List<File>
)

data class PageEditSpec(
    val originalPageIndex: Int,
    val extraRotationDegrees: Int = 0
)

data class OcrLineBox(
    val id: String,
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class OcrPageResult(
    val pageIndex: Int,
    val fullText: String,
    val lines: List<OcrLineBox>
)

data class OcrDocumentResult(
    val fullText: String,
    val pages: List<OcrPageResult>
)

enum class WatermarkStyle(val label: String, val desc: String) {
    DIAGONAL_CENTER("Diagonal Tengah", "Teks miring besar di tengah halaman"),
    TILED("Pola Penuh (Anti-Crop)", "Berulang ke seluruh halaman, cocok untuk scan KTP"),
    BOTTOM_STAMP("Stempel Pojok", "Label stempel rapi di sudut kanan bawah")
}

data class WatermarkConfig(
    val text: String,
    val style: WatermarkStyle = WatermarkStyle.DIAGONAL_CENTER,
    val colorArgb: Int = Color.rgb(100, 116, 139),
    val opacity: Float = 0.28f,
    val sizeScale: Float = 1.0f
)

object PdfToolsEngine {


    private val firstPageThumbCache = object : LruCache<String, Bitmap>(28) {}

    /**
     * Render & cache pratinjau halaman 1 PDF untuk tampilan Grid / Detail / Ringkas di Beranda.
     * Wajib ARGB_8888 agar aman di semua versi Android PdfRenderer.
     */
    suspend fun loadFirstPageThumbnail(
        file: File,
        thumbWidth: Int = 280
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext null
        val key = "${file.absolutePath}_${file.lastModified()}_$thumbWidth"
        synchronized(firstPageThumbCache) {
            firstPageThumbCache.get(key)?.let { cached ->
                if (!cached.isRecycled) return@withContext cached
            }
        }
        try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (renderer.pageCount <= 0) return@withContext null
                    renderer.openPage(0).use { page ->
                        val scale = (thumbWidth.toFloat() / page.width.coerceAtLeast(1)).coerceAtMost(1.5f)
                        val w = (page.width * scale).toInt().coerceAtLeast(1)
                        val h = (page.height * scale).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        synchronized(firstPageThumbCache) {
                            firstPageThumbCache.put(key, bmp)
                        }
                        bmp
                    }
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun timestamp(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())

    /**
     * Pastikan file hasil olahan (TTD, Watermark, OCR, Kompres, dll.) selalu tersimpan ke arsip permanen,
     * bukan ke folder cache saat sumbernya adalah PDF eksternal dari WhatsApp/File Manager.
     */
    private fun resolveOutputDir(context: Context, source: File): File {
        val scansRoot = ScanRepository.getScansDir(context)
        val parent = source.parentFile ?: return scansRoot
        return try {
            val rootPath = scansRoot.canonicalPath
            val parentPath = parent.canonicalPath
            if (parentPath == rootPath || parentPath.startsWith("$rootPath${File.separator}")) {
                parent
            } else {
                scansRoot
            }
        } catch (_: Exception) {
            scansRoot
        }
    }

    suspend fun renderPdfPages(
        file: File,
        password: String? = null,
        maxWidth: Int = 1200
    ): Result<List<Bitmap>> = withContext(Dispatchers.IO) {
        try {
            if (password != null) {
                PDDocument.load(file, password).use { doc ->
                    val renderer = PdfBoxRenderer(doc)
                    val list = mutableListOf<Bitmap>()
                    for (i in 0 until doc.numberOfPages) {
                        val bmp = renderer.renderImageWithDPI(i, 120f, ImageType.RGB)
                        list.add(bmp)
                    }
                    return@withContext Result.success(list)
                }
            }

            val list = mutableListOf<Bitmap>()
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val effectiveMaxW = if (renderer.pageCount > 15) min(maxWidth, 1300) else maxWidth
                    for (i in 0 until renderer.pageCount) {
                        renderer.openPage(i).use { page ->
                            val scale = (effectiveMaxW.toFloat() / page.width.coerceAtLeast(1)).coerceAtMost(3.2f)
                            val w = (page.width * scale).toInt().coerceAtLeast(1)
                            val h = (page.height * scale).toInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            list.add(bmp)
                        }
                    }
                }
            }
            Result.success(list)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun renderPageThumbnails(
        file: File,
        thumbWidth: Int = 280
    ): Result<List<Bitmap>> = withContext(Dispatchers.IO) {
        try {
            val list = mutableListOf<Bitmap>()
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    for (i in 0 until renderer.pageCount) {
                        renderer.openPage(i).use { page ->
                            val scale = (thumbWidth.toFloat() / page.width.coerceAtLeast(1)).coerceAtMost(1.5f)
                            val w = (page.width * scale).toInt().coerceAtLeast(1)
                            val h = (page.height * scale).toInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            list.add(bmp)
                        }
                    }
                }
            }
            Result.success(list)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 0. UBAH GAMBAR KE PDF (MULTI-FOTO GALERI + AUTO ROTASI EXIF + PILIH UKURAN HALAMAN & MARGIN)
     */
    suspend fun createPdfFromImages(
        context: Context,
        imageUris: List<Uri>,
        config: ImagesToPdfConfig
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            if (imageUris.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Pilih minimal 1 gambar"))
            }
            val root = ScanRepository.getScansDir(context)
            val outDir = if (config.folderName.isBlank()) root else File(root, config.folderName).apply { mkdirs() }
            val name = config.outputBaseName.trim().ifBlank { "GambarPDF_${timestamp()}" }
            val outFile = ScanRepository.uniqueFile(outDir, name, "pdf")

            var pagesAdded = 0
            PDDocument().use { outDoc ->
                imageUris.forEachIndexed { idx, uri ->
                    var directBytes: ByteArray? = null
                    var directW = 0f
                    var directH = 0f
                    if (config.directEmbedJpeg) {
                        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        if (rawBytes != null && rawBytes.isNotEmpty()) {
                            val bOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bOpts)
                            if (bOpts.outWidth > 0 && bOpts.outHeight > 0) {
                                directBytes = rawBytes
                                directW = bOpts.outWidth.toFloat()
                                directH = bOpts.outHeight.toFloat()
                            }
                        }
                    }

                    val decoded = if (directBytes == null) {
                        decodeOrientedBitmap(context, uri, maxDimension = config.maxDimension.coerceIn(1200, 3600)) ?: return@forEachIndexed
                    } else null

                    try {
                        val imgW = if (directBytes != null) directW else decoded!!.width.toFloat().coerceAtLeast(1f)
                        val imgH = if (directBytes != null) directH else decoded!!.height.toFloat().coerceAtLeast(1f)

                        val jpegBytes: ByteArray = if (directBytes != null) {
                            directBytes
                        } else {
                            val bmp = decoded!!
                            val flatBmp = if (bmp.hasAlpha()) {
                                val bg = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
                                val c = Canvas(bg)
                                c.drawColor(Color.WHITE)
                                c.drawBitmap(bmp, 0f, 0f, null)
                                bg
                            } else {
                                bmp
                            }
                            val baos = ByteArrayOutputStream()
                            flatBmp.compress(Bitmap.CompressFormat.JPEG, config.jpegQuality.coerceIn(55, 96), baos)
                            if (flatBmp !== bmp) flatBmp.recycle()
                            baos.toByteArray()
                        }

                        val pdImage = PDImageXObject.createFromByteArray(
                            outDoc,
                            jpegBytes,
                            "img_$idx.jpg"
                        )

                        val isLandscape = imgW > imgH
                        val pageRect = when (config.pageSize) {
                            PdfPageSize.AUTO -> {
                                val targetW = 595f
                                val targetH = (targetW * (imgH / imgW)).coerceIn(220f, 1800f)
                                PDRectangle(targetW, targetH)
                            }
                            PdfPageSize.A4 -> {
                                if (isLandscape) PDRectangle(PDRectangle.A4.height, PDRectangle.A4.width)
                                else PDRectangle.A4
                            }
                            PdfPageSize.LETTER -> {
                                if (isLandscape) PDRectangle(PDRectangle.LETTER.height, PDRectangle.LETTER.width)
                                else PDRectangle.LETTER
                            }
                        }

                        val pdPage = PDPage(pageRect)
                        outDoc.addPage(pdPage)

                        val margin = if (config.pageSize == PdfPageSize.AUTO) 0f else config.margin.marginPts
                        val availW = (pageRect.width - margin * 2f).coerceAtLeast(20f)
                        val availH = (pageRect.height - margin * 2f).coerceAtLeast(20f)
                        val fitScale = min(availW / imgW, availH / imgH)
                        val drawW = imgW * fitScale
                        val drawH = imgH * fitScale
                        val drawX = (pageRect.width - drawW) / 2f
                        val drawY = (pageRect.height - drawH) / 2f

                        PDPageContentStream(outDoc, pdPage).use { cs ->
                            cs.drawImage(pdImage, drawX, drawY, drawW, drawH)
                        }
                        pagesAdded++
                    } finally {
                        if (decoded != null && !decoded.isRecycled) decoded.recycle()
                    }
                }

                if (pagesAdded == 0) {
                    return@withContext Result.failure(IllegalStateException("Gagal membaca file gambar yang dipilih"))
                }
                outDoc.save(outFile)
            }
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun loadSmallImageThumb(context: Context, uri: Uri, maxDim: Int = 140): Bitmap? =
        withContext(Dispatchers.IO) {
            decodeOrientedBitmap(context, uri, maxDimension = maxDim)
        }

    private fun decodeOrientedBitmap(context: Context, uri: Uri, maxDimension: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sample = 1
            while (bounds.outWidth / sample > maxDimension || bounds.outHeight / sample > maxDimension) {
                sample *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val raw = context.contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, decodeOpts)
            } ?: return null

            val rotationDeg = try {
                context.contentResolver.openInputStream(uri)?.use { exifStream ->
                    val exif = ExifInterface(exifStream)
                    when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                        else -> 0f
                    }
                } ?: 0f
            } catch (_: Exception) {
                0f
            }

            if (rotationDeg == 0f) {
                raw
            } else {
                val matrix = Matrix().apply { postRotate(rotationDeg) }
                val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
                if (rotated !== raw) raw.recycle()
                rotated
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * 1. UBAH PDF KE GAMBAR JPG (SIMPAN KE GALERI + SIAP BAGIKAN)
     */
    suspend fun exportPdfToJpg(
        context: Context,
        source: File,
        selectedZeroBasedPages: List<Int>,
        quality: JpgQuality,
        password: String? = null
    ): Result<JpgExportResult> = withContext(Dispatchers.IO) {
        try {
            val cacheExportDir = File(context.cacheDir, "jpg_exports").apply {
                if (exists()) listFiles()?.forEach { it.delete() }
                mkdirs()
            }
            val baseName = ScanRepository.sanitizeName(source.nameWithoutExtension).ifBlank { "VetraScan" }
            val stamp = timestamp()
            val shareFiles = mutableListOf<File>()
            var savedCount = 0

            val saveBitmapToOutputs: (Int, Bitmap) -> Unit = { pageNumOneBased, bmp ->
                val fileName = "${baseName}_Hal${pageNumOneBased}_${stamp}.jpg"

                val shareFile = File(cacheExportDir, fileName)
                shareFile.outputStream().use { out ->
                    bmp.compress(Bitmap.CompressFormat.JPEG, quality.jpegQuality, out)
                }
                shareFiles.add(shareFile)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/VetraScan")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    if (uri != null) {
                        resolver.openOutputStream(uri)?.use { out ->
                            bmp.compress(Bitmap.CompressFormat.JPEG, quality.jpegQuality, out)
                        }
                        values.clear()
                        values.put(MediaStore.Images.Media.IS_PENDING, 0)
                        resolver.update(uri, values, null, null)
                        savedCount++
                    }
                } else {
                    val extBase = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.filesDir
                    val outDir = File(extBase, "VetraScan").apply { mkdirs() }
                    val outFile = File(outDir, fileName)
                    outFile.outputStream().use { out ->
                        bmp.compress(Bitmap.CompressFormat.JPEG, quality.jpegQuality, out)
                    }
                    savedCount++
                }
            }

            if (password != null) {
                PDDocument.load(source, password).use { doc ->
                    val renderer = PdfBoxRenderer(doc)
                    val targets = if (selectedZeroBasedPages.isEmpty()) {
                        (0 until doc.numberOfPages).toList()
                    } else {
                        selectedZeroBasedPages.filter { it in 0 until doc.numberOfPages }.distinct().sorted()
                    }
                    val dpi = when (quality) {
                        JpgQuality.STANDARD -> 130f
                        JpgQuality.HIGH -> 185f
                        JpgQuality.ULTRA -> 240f
                    }
                    for (idx in targets) {
                        val bmp = renderer.renderImageWithDPI(idx, dpi, ImageType.RGB)
                        try {
                            saveBitmapToOutputs(idx + 1, bmp)
                        } finally {
                            bmp.recycle()
                        }
                    }
                }
            } else {
                ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        val targets = if (selectedZeroBasedPages.isEmpty()) {
                            (0 until renderer.pageCount).toList()
                        } else {
                            selectedZeroBasedPages.filter { it in 0 until renderer.pageCount }.distinct().sorted()
                        }
                        for (idx in targets) {
                            renderer.openPage(idx).use { page ->
                                val scale = (quality.maxWidth.toFloat() / page.width.coerceAtLeast(1)).coerceAtMost(3.0f)
                                val w = (page.width * scale).toInt().coerceAtLeast(1)
                                val h = (page.height * scale).toInt().coerceAtLeast(1)
                                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                bmp.eraseColor(Color.WHITE)
                                try {
                                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                    saveBitmapToOutputs(idx + 1, bmp)
                                } finally {
                                    bmp.recycle()
                                }
                            }
                        }
                    }
                }
            }

            if (savedCount == 0) {
                return@withContext Result.failure(IllegalStateException("Tidak ada halaman yang berhasil diekspor"))
            }

            val loc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                "Galeri → Pictures/VetraScan"
            } else {
                "Penyimpanan Aplikasi → Pictures/VetraScan"
            }
            Result.success(JpgExportResult(savedCount, loc, shareFiles))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 2. ATUR ULANG URUTAN, PUTAR, & HAPUS HALAMAN PDF
     */
    suspend fun reorderAndSavePdf(
        context: Context,
        source: File,
        pageSpecs: List<PageEditSpec>,
        outputBaseName: String
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            if (pageSpecs.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Minimal harus ada 1 halaman"))
            }
            val outDir = resolveOutputDir(context, source)
            val name = outputBaseName.trim().ifBlank { "${source.nameWithoutExtension}_Urut" }
            val outFile = ScanRepository.uniqueFile(outDir, name, "pdf")

            PDDocument.load(source).use { srcDoc ->
                PDDocument().use { dstDoc ->
                    pageSpecs.forEach { spec ->
                        if (spec.originalPageIndex in 0 until srcDoc.numberOfPages) {
                            val imported = dstDoc.importPage(srcDoc.getPage(spec.originalPageIndex))
                            if (spec.extraRotationDegrees != 0) {
                                val normalized = ((imported.rotation + spec.extraRotationDegrees) % 360 + 360) % 360
                                imported.rotation = normalized
                            }
                        }
                    }
                    dstDoc.save(outFile)
                }
            }
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 3. GABUNG PDF (MERGE)
     */
    suspend fun mergePdfs(
        context: Context,
        sources: List<File>,
        outputBaseName: String
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            if (sources.size < 2) {
                return@withContext Result.failure(IllegalArgumentException("Pilih minimal 2 file PDF"))
            }
            val outDir = ScanRepository.getScansDir(context)
            val name = outputBaseName.trim().ifBlank { "Gabungan_${timestamp()}" }
            val outFile = ScanRepository.uniqueFile(outDir, name, "pdf")

            val merger = PDFMergerUtility()
            sources.forEach { merger.addSource(it) }
            merger.destinationFileName = outFile.absolutePath
            merger.mergeDocuments(MemoryUsageSetting.setupTempFileOnly())

            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 4. PISAH / AMBIL HALAMAN TERTENTU (SPLIT)
     */
    suspend fun splitPdf(
        context: Context,
        source: File,
        selectedZeroBasedPages: List<Int>,
        outputBaseName: String
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            if (selectedZeroBasedPages.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Pilih minimal 1 halaman"))
            }
            val outDir = resolveOutputDir(context, source)
            val name = outputBaseName.trim().ifBlank { "${source.nameWithoutExtension}_Pisah" }
            val outFile = ScanRepository.uniqueFile(outDir, name, "pdf")

            PDDocument.load(source).use { srcDoc ->
                PDDocument().use { dstDoc ->
                    selectedZeroBasedPages.sorted().forEach { idx ->
                        if (idx in 0 until srcDoc.numberOfPages) {
                            dstDoc.importPage(srcDoc.getPage(idx))
                        }
                    }
                    dstDoc.save(outFile)
                }
            }
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun compressParamsForPercent(qualityPercent: Int): Pair<Int, Int> {
        val p = qualityPercent.coerceIn(10, 95)
        // Map 10%..95% -> maxWidth 620..1760 px & jpegQuality 22..92
        val t = (p - 10f) / 85f
        val maxWidth = (620f + t * 1140f).roundToInt().coerceIn(620, 1760)
        val jpegQuality = (22f + t * 70f).roundToInt().coerceIn(22, 92)
        return maxWidth to jpegQuality
    }

    /**
     * Estimasi cepat ukuran file PDF hasil kompresi berdasarkan persentase kualitas (10% - 95%).
     * Mengambil sampel hingga 2 halaman agar akurat namun tetap instan (<0.4 dtk).
     */
    suspend fun estimateCompressedPdfSize(
        source: File,
        qualityPercent: Int
    ): Long? = withContext(Dispatchers.IO) {
        if (!source.exists()) return@withContext null
        try {
            val (maxWidth, jpegQuality) = compressParamsForPercent(qualityPercent)
            ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val pageCount = renderer.pageCount
                    if (pageCount <= 0) return@withContext null

                    val sampleIndices = if (pageCount == 1) {
                        listOf(0)
                    } else {
                        listOf(0, pageCount / 2)
                    }

                    var sampledBytes = 0L
                    for (idx in sampleIndices) {
                        renderer.openPage(idx).use { page ->
                            val origW = page.width.toFloat().coerceAtLeast(1f)
                            val origH = page.height.toFloat().coerceAtLeast(1f)
                            val scale = (maxWidth.toFloat() / origW).coerceAtMost(2.2f)
                            val bmpW = (origW * scale).toInt().coerceAtLeast(1)
                            val bmpH = (origH * scale).toInt().coerceAtLeast(1)

                            val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            try {
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                val baos = ByteArrayOutputStream()
                                bmp.compress(Bitmap.CompressFormat.JPEG, jpegQuality, baos)
                                sampledBytes += baos.size().toLong()
                            } finally {
                                bmp.recycle()
                            }
                        }
                    }

                    val avgPageBytes = sampledBytes.toDouble() / sampleIndices.size.toDouble()
                    val estimatedTotal = (avgPageBytes * pageCount).toLong() + 4096L + (pageCount * 1536L)
                    estimatedTotal.coerceAtLeast(2048L)
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * 5B. KOMPRES UKURAN PDF BERDASARKAN PERSENTASE KUALITAS (10% - 95%)
     */
    suspend fun compressPdfByPercent(
        context: Context,
        source: File,
        qualityPercent: Int
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val safePct = qualityPercent.coerceIn(10, 95)
            val (maxWidth, jpegQuality) = compressParamsForPercent(safePct)
            val outDir = resolveOutputDir(context, source)
            val outFile = ScanRepository.uniqueFile(
                outDir,
                "${source.nameWithoutExtension}_Kompres${safePct}",
                "pdf"
            )

            PDDocument().use { outDoc ->
                ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        for (i in 0 until renderer.pageCount) {
                            renderer.openPage(i).use { page ->
                                val origW = page.width.toFloat().coerceAtLeast(1f)
                                val origH = page.height.toFloat().coerceAtLeast(1f)
                                val scale = (maxWidth.toFloat() / origW).coerceAtMost(2.2f)
                                val bmpW = (origW * scale).toInt().coerceAtLeast(1)
                                val bmpH = (origH * scale).toInt().coerceAtLeast(1)

                                val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                                bmp.eraseColor(Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                                val baos = ByteArrayOutputStream()
                                bmp.compress(Bitmap.CompressFormat.JPEG, jpegQuality, baos)
                                bmp.recycle()

                                val pdImage = PDImageXObject.createFromByteArray(
                                    outDoc,
                                    baos.toByteArray(),
                                    "page_$i.jpg"
                                )
                                val pdPage = PDPage(PDRectangle(origW, origH))
                                outDoc.addPage(pdPage)

                                PDPageContentStream(outDoc, pdPage).use { cs ->
                                    cs.drawImage(pdImage, 0f, 0f, origW, origH)
                                }
                            }
                        }
                    }
                }
                outDoc.save(outFile)
            }
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 5. KOMPRES UKURAN PDF
     */
    suspend fun compressPdf(
        context: Context,
        source: File,
        level: CompressLevel
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val outDir = resolveOutputDir(context, source)
            val outFile = ScanRepository.uniqueFile(outDir, "${source.nameWithoutExtension}_Kompres", "pdf")

            PDDocument().use { outDoc ->
                ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        for (i in 0 until renderer.pageCount) {
                            renderer.openPage(i).use { page ->
                                val origW = page.width.toFloat().coerceAtLeast(1f)
                                val origH = page.height.toFloat().coerceAtLeast(1f)
                                val scale = (level.maxWidth.toFloat() / origW).coerceAtMost(1.5f)
                                val bmpW = (origW * scale).toInt().coerceAtLeast(1)
                                val bmpH = (origH * scale).toInt().coerceAtLeast(1)

                                val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                                bmp.eraseColor(Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                                val baos = ByteArrayOutputStream()
                                bmp.compress(Bitmap.CompressFormat.JPEG, level.jpegQuality, baos)
                                bmp.recycle()

                                val pdImage = PDImageXObject.createFromByteArray(
                                    outDoc,
                                    baos.toByteArray(),
                                    "page_$i.jpg"
                                )
                                val pdPage = PDPage(PDRectangle(origW, origH))
                                outDoc.addPage(pdPage)

                                PDPageContentStream(outDoc, pdPage).use { cs ->
                                    cs.drawImage(pdImage, 0f, 0f, origW, origH)
                                }
                            }
                        }
                    }
                }
                outDoc.save(outFile)
            }
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 6. TANDA TANGAN DIGITAL (E-SIGN TRANSPARAN)
     */
    suspend fun stampSignatureOnPdf(
        context: Context,
        source: File,
        pageIndex: Int,
        signatureBitmap: Bitmap,
        centerNormX: Float,
        centerNormY: Float,
        widthFraction: Float
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val outDir = resolveOutputDir(context, source)
            val outFile = ScanRepository.uniqueFile(outDir, "${source.nameWithoutExtension}_TTD", "pdf")

            PDDocument.load(source).use { doc ->
                val safeIdx = pageIndex.coerceIn(0, (doc.numberOfPages - 1).coerceAtLeast(0))
                val page = doc.getPage(safeIdx)
                val box = page.cropBox ?: page.mediaBox
                val pageW = box.width
                val pageH = box.height

                val sigW = (pageW * widthFraction.coerceIn(0.10f, 0.85f))
                val aspect = signatureBitmap.height.toFloat() / signatureBitmap.width.coerceAtLeast(1).toFloat()
                val sigH = sigW * aspect

                val rawX = box.lowerLeftX + (centerNormX * pageW) - (sigW / 2f)
                val rawY = box.lowerLeftY + (pageH - (centerNormY * pageH)) - (sigH / 2f)

                val pdfX = rawX.coerceIn(box.lowerLeftX, (box.lowerLeftX + pageW - sigW).coerceAtLeast(box.lowerLeftX))
                val pdfY = rawY.coerceIn(box.lowerLeftY, (box.lowerLeftY + pageH - sigH).coerceAtLeast(box.lowerLeftY))

                val pdImg = LosslessFactory.createFromImage(doc, signatureBitmap)
                PDPageContentStream(
                    doc,
                    page,
                    PDPageContentStream.AppendMode.APPEND,
                    true,
                    true
                ).use { cs ->
                    cs.drawImage(pdImg, pdfX, pdfY, sigW, sigH)
                }

                doc.save(outFile)
            }
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 7. WATERMARK PDF TRANSPARAN
     */
    suspend fun applyWatermarkToPdf(
        context: Context,
        source: File,
        config: WatermarkConfig
    ): Result<File> = withContext(Dispatchers.IO) {
        val cleanText = config.text.trim()
        if (cleanText.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Teks watermark tidak boleh kosong"))
        }

        val cachedOverlays = mutableMapOf<String, PDImageXObject>()
        try {
            val outDir = resolveOutputDir(context, source)
            val outFile = ScanRepository.uniqueFile(outDir, "${source.nameWithoutExtension}_WM", "pdf")

            PDDocument.load(source).use { doc ->
                for (i in 0 until doc.numberOfPages) {
                    val page = doc.getPage(i)
                    val box = page.cropBox ?: page.mediaBox
                    val pageW = box.width.coerceAtLeast(1f)
                    val pageH = box.height.coerceAtLeast(1f)

                    val ratioKey = "${(pageW / pageH * 10).roundToInt()}"
                    val overlayImage = cachedOverlays.getOrPut(ratioKey) {
                        val bmp = createWatermarkBitmap(pageW, pageH, cleanText, config)
                        try {
                            LosslessFactory.createFromImage(doc, bmp)
                        } finally {
                            bmp.recycle()
                        }
                    }

                    PDPageContentStream(
                        doc,
                        page,
                        PDPageContentStream.AppendMode.APPEND,
                        true,
                        true
                    ).use { cs ->
                        cs.drawImage(overlayImage, box.lowerLeftX, box.lowerLeftY, pageW, pageH)
                    }
                }
                doc.save(outFile)
            }
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun createWatermarkBitmap(
        pageW: Float,
        pageH: Float,
        text: String,
        config: WatermarkConfig
    ): Bitmap {
        val targetW = 900
        val targetH = (targetW * (pageH / pageW)).roundToInt().coerceIn(500, 1600)
        val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val alphaInt = (config.opacity.coerceIn(0.08f, 0.75f) * 255f).roundToInt()
        val tintedColor = Color.argb(
            alphaInt,
            Color.red(config.colorArgb),
            Color.green(config.colorArgb),
            Color.blue(config.colorArgb)
        )

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tintedColor
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }

        val scale = config.sizeScale.coerceIn(0.65f, 1.45f)

        when (config.style) {
            WatermarkStyle.DIAGONAL_CENTER -> {
                var ts = (targetW * 0.135f * scale)
                paint.textSize = ts
                val maxTextW = targetW * 0.92f
                val measured = paint.measureText(text).coerceAtLeast(1f)
                if (measured > maxTextW) {
                    ts *= (maxTextW / measured)
                    paint.textSize = ts
                }
                canvas.save()
                canvas.rotate(-36f, targetW / 2f, targetH / 2f)
                val baselineY = (targetH / 2f) - ((paint.descent() + paint.ascent()) / 2f)
                canvas.drawText(text, targetW / 2f, baselineY, paint)
                canvas.restore()
            }

            WatermarkStyle.TILED -> {
                paint.textSize = (targetW * 0.052f * scale).coerceIn(22f, 84f)
                val textW = paint.measureText(text).coerceAtLeast(120f)
                val stepX = (textW + targetW * 0.14f).coerceAtLeast(220f)
                val stepY = (paint.textSize * 3.8f).coerceAtLeast(140f)

                canvas.save()
                canvas.rotate(-32f, targetW / 2f, targetH / 2f)
                var row = 0
                var y = -targetH * 0.45f
                while (y < targetH * 1.55f) {
                    val xOffset = if (row % 2 == 0) 0f else stepX / 2f
                    var x = -targetW * 0.45f + xOffset
                    while (x < targetW * 1.55f) {
                        canvas.drawText(text, x, y, paint)
                        x += stepX
                    }
                    y += stepY
                    row++
                }
                canvas.restore()
            }

            WatermarkStyle.BOTTOM_STAMP -> {
                paint.textSize = (targetW * 0.044f * scale).coerceIn(20f, 64f)
                paint.textAlign = Paint.Align.RIGHT
                val margin = targetW * 0.055f
                val padX = paint.textSize * 0.55f
                val padY = paint.textSize * 0.35f
                val textW = paint.measureText(text)
                val textH = paint.descent() - paint.ascent()

                val right = targetW - margin
                val bottom = targetH - margin
                val left = (right - textW - padX * 2f).coerceAtLeast(margin)
                val top = bottom - textH - padY * 2f

                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = tintedColor
                    style = Paint.Style.STROKE
                    strokeWidth = 4f
                }
                val rect = RectF(left, top, right, bottom)
                canvas.drawRoundRect(rect, 14f, 14f, borderPaint)

                val textX = right - padX
                val textY = bottom - padY - paint.descent()
                canvas.drawText(text, textX, textY, paint)
            }
        }

        return bmp
    }

    /**
     * 8. KUNCI PDF DENGAN PASSWORD (ENKRIPSI 128-BIT)
     */
    suspend fun lockPdfWithPassword(
        context: Context,
        source: File,
        password: String
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            if (password.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Password tidak boleh kosong"))
            }
            val outDir = resolveOutputDir(context, source)
            val outFile = ScanRepository.uniqueFile(outDir, "${source.nameWithoutExtension}_Terkunci", "pdf")

            PDDocument.load(source).use { doc ->
                val ap = AccessPermission()
                val spp = StandardProtectionPolicy(password, password, ap)
                spp.encryptionKeyLength = 128
                spp.permissions = ap
                doc.protect(spp)
                doc.save(outFile)
            }
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * BUKA KUNCI PERMANEN
     */
    suspend fun unlockPdf(
        context: Context,
        source: File,
        password: String
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val outDir = resolveOutputDir(context, source)
            val outFile = ScanRepository.uniqueFile(outDir, "${source.nameWithoutExtension}_Terbuka", "pdf")

            PDDocument.load(source, password).use { doc ->
                doc.isAllSecurityToBeRemoved = true
                doc.save(outFile)
            }
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 9. OCR TERSTRUKTUR (TEKS + KOORDINAT BOUNDING BOX PER BARIS)
     */
    suspend fun extractStructuredOcrFromPdf(
        file: File,
        password: String? = null
    ): Result<OcrDocumentResult> = withContext(Dispatchers.IO) {
        try {
            val pagesResult = renderPdfPages(file, password = password, maxWidth = 1400)
            val bitmaps = pagesResult.getOrElse { return@withContext Result.failure(it) }

            val pageResults = mutableListOf<OcrPageResult>()
            val sb = StringBuilder()

            bitmaps.forEachIndexed { idx, bmp ->
                val bmpW = bmp.width.toFloat().coerceAtLeast(1f)
                val bmpH = bmp.height.toFloat().coerceAtLeast(1f)
                val visionText = try {
                    recognizeBitmapVisionText(bmp)
                } finally {
                    if (!bmp.isRecycled) bmp.recycle()
                }

                val rawBoxes = mutableListOf<OcrLineBox>()
                var lineSeq = 0
                visionText.textBlocks.forEach { block ->
                    block.lines.forEach { line ->
                        val rect = line.boundingBox
                        val txt = line.text.trim()
                        if (rect != null && txt.isNotEmpty()) {
                            rawBoxes.add(
                                OcrLineBox(
                                    id = "p${idx}_l${lineSeq++}",
                                    text = txt,
                                    left = (rect.left.toFloat() / bmpW).coerceIn(0f, 1f),
                                    top = (rect.top.toFloat() / bmpH).coerceIn(0f, 1f),
                                    right = (rect.right.toFloat() / bmpW).coerceIn(0f, 1f),
                                    bottom = (rect.bottom.toFloat() / bmpH).coerceIn(0f, 1f)
                                )
                            )
                        }
                    }
                }

                val sortedLines = rawBoxes.sortedWith(
                    compareBy<OcrLineBox> { (it.top * 40f).roundToInt() }.thenBy { it.left }
                )

                val pageText = visionText.text.trim()
                pageResults.add(
                    OcrPageResult(
                        pageIndex = idx,
                        fullText = pageText,
                        lines = sortedLines
                    )
                )

                if (bitmaps.size > 1) {
                    sb.append("--- Halaman ${idx + 1} ---\n")
                }
                sb.append(pageText).append("\n\n")
            }

            val finalStr = sb.toString().trim().ifBlank {
                "(Tidak ada teks yang terdeteksi pada dokumen ini)"
            }
            Result.success(OcrDocumentResult(fullText = finalStr, pages = pageResults))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun extractTextFromPdf(
        file: File,
        password: String? = null
    ): Result<String> {
        return extractStructuredOcrFromPdf(file, password).map { it.fullText }
    }

    /**
     * 10. SIMPAN SEARCHABLE PDF (LAPISAN TEKS OCR TERTANAM)
     */
    suspend fun createSearchableOcrPdf(
        context: Context,
        source: File,
        ocrResult: OcrDocumentResult
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val outDir = resolveOutputDir(context, source)
            val outFile = ScanRepository.uniqueFile(outDir, "${source.nameWithoutExtension}_OCR", "pdf")

            PDDocument.load(source).use { doc ->
                val font = PDType1Font.HELVETICA
                ocrResult.pages.forEach { pageOcr ->
                    if (pageOcr.pageIndex in 0 until doc.numberOfPages && pageOcr.lines.isNotEmpty()) {
                        val page = doc.getPage(pageOcr.pageIndex)
                        val box = page.cropBox ?: page.mediaBox
                        val pageW = box.width.coerceAtLeast(1f)
                        val pageH = box.height.coerceAtLeast(1f)

                        PDPageContentStream(
                            doc,
                            page,
                            PDPageContentStream.AppendMode.APPEND,
                            true,
                            true
                        ).use { cs ->
                            pageOcr.lines.forEach { line ->
                                val safe = sanitizeForWinAnsi(line.text)
                                if (safe.isNotEmpty()) {
                                    val boxW = ((line.right - line.left) * pageW).coerceAtLeast(4f)
                                    val boxH = ((line.bottom - line.top) * pageH).coerceAtLeast(4f)
                                    val fontSize = (boxH * 0.85f).coerceIn(4f, 96f)
                                    val defaultWidth = try {
                                        (font.getStringWidth(safe) / 1000f * fontSize).coerceAtLeast(1f)
                                    } catch (_: Exception) {
                                        boxW
                                    }
                                    val hScale = ((boxW / defaultWidth) * 100f).coerceIn(25f, 350f)
                                    val pdfX = box.lowerLeftX + (line.left * pageW)
                                    val pdfY = box.lowerLeftY + (pageH - (line.bottom * pageH)) + (boxH * 0.15f)

                                    try {
                                        cs.beginText()
                                        cs.setRenderingMode(RenderingMode.NEITHER)
                                        cs.setFont(font, fontSize)
                                        cs.setHorizontalScaling(hScale)
                                        cs.newLineAtOffset(pdfX, pdfY)
                                        cs.showText(safe)
                                        cs.endText()
                                    } catch (_: Exception) {
                                        try {
                                            cs.endText()
                                        } catch (_: Exception) {
                                            // Abaikan jika state text sudah tertutup
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                doc.save(outFile)
            }
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun sanitizeForWinAnsi(raw: String): String {
        val mapped = raw
            .replace("\u201C", "\"")
            .replace("\u201D", "\"")
            .replace("\u2018", "'")
            .replace("\u2019", "'")
            .replace("\u2013", "-")
            .replace("\u2014", "-")
            .replace("\u2022", "*")
            .replace("\u00A0", " ")
        val sb = StringBuilder(mapped.length)
        for (ch in mapped) {
            if (ch.code in 32..126) {
                sb.append(ch)
            } else if (ch == '\t') {
                sb.append(' ')
            }
        }
        return sb.toString().trim()
    }

    private suspend fun recognizeBitmapVisionText(bitmap: Bitmap): Text =
        suspendCancellableCoroutine { cont ->
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val image = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(image)
                .addOnSuccessListener { result ->
                    recognizer.close()
                    if (cont.isActive) cont.resume(result)
                }
                .addOnFailureListener { e ->
                    recognizer.close()
                    if (cont.isActive) cont.resumeWithException(e)
                }
        }
}
