package com.vetrascan.app.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.media.ExifInterface
import androidx.camera.core.ImageProxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 4 sudut dokumen dalam koordinat normalisasi [0f..1f] pada orientasi tegak (portrait/layar).
 */
data class QuadPoints(
    val topLeft: PointF,
    val topRight: PointF,
    val bottomRight: PointF,
    val bottomLeft: PointF
) {
    fun asList(): List<PointF> = listOf(topLeft, topRight, bottomRight, bottomLeft)

    fun areaFraction(): Float {
        val pts = asList()
        var sum = 0f
        for (i in 0 until 4) {
            val a = pts[i]
            val b = pts[(i + 1) % 4]
            sum += (a.x * b.y) - (b.x * a.y)
        }
        return abs(sum) * 0.5f
    }

    fun isConvexAndValid(): Boolean {
        val pts = asList()
        var sign = 0f
        for (i in 0 until 4) {
            val a = pts[i]
            val b = pts[(i + 1) % 4]
            val c = pts[(i + 2) % 4]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            if (abs(cross) < 1e-4f) return false
            if (sign == 0f) {
                sign = cross
            } else if (sign * cross < 0f) {
                return false
            }
        }
        val area = areaFraction()
        return area in 0.12f..0.96f
    }

    fun maxCornerDelta(other: QuadPoints): Float {
        val d0 = hypot((topLeft.x - other.topLeft.x).toDouble(), (topLeft.y - other.topLeft.y).toDouble()).toFloat()
        val d1 = hypot((topRight.x - other.topRight.x).toDouble(), (topRight.y - other.topRight.y).toDouble()).toFloat()
        val d2 = hypot((bottomRight.x - other.bottomRight.x).toDouble(), (bottomRight.y - other.bottomRight.y).toDouble()).toFloat()
        val d3 = hypot((bottomLeft.x - other.bottomLeft.x).toDouble(), (bottomLeft.y - other.bottomLeft.y).toDouble()).toFloat()
        return max(max(d0, d1), max(d2, d3))
    }

    fun lerpTo(target: QuadPoints, factor: Float): QuadPoints {
        val f = factor.coerceIn(0f, 1f)
        fun mix(a: PointF, b: PointF) = PointF(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f)
        return QuadPoints(
            topLeft = mix(topLeft, target.topLeft),
            topRight = mix(topRight, target.topRight),
            bottomRight = mix(bottomRight, target.bottomRight),
            bottomLeft = mix(bottomLeft, target.bottomLeft)
        )
    }

    companion object {
        fun fullFrame(): QuadPoints = QuadPoints(
            PointF(0.02f, 0.02f),
            PointF(0.98f, 0.02f),
            PointF(0.98f, 0.98f),
            PointF(0.02f, 0.98f)
        )

        fun defaultInset(): QuadPoints = QuadPoints(
            PointF(0.10f, 0.12f),
            PointF(0.90f, 0.12f),
            PointF(0.90f, 0.88f),
            PointF(0.10f, 0.88f)
        )
    }
}

enum class ProScanFilter(val label: String) {
    DOC_CLEAN("Dokumen Tajam"),
    MAGIC_COLOR("Warna Tajam"),
    ORIGINAL("Asli HD"),
    GRAYSCALE("Abu-abu"),
    BW_CRISP("Hitam Putih")
}

data class LiveScanDetection(
    val quad: QuadPoints,
    val frameAspect: Float
)

object DocumentScanProcessor {

    /**
     * Deteksi cepat 4 sudut dokumen dari frame kamera YUV_420_888 (Y-plane) secara real-time.
     */
    fun detectDocumentQuadFromYPlane(imageProxy: ImageProxy): LiveScanDetection? {
        return try {
            val plane = imageProxy.planes.firstOrNull() ?: return null
            val buffer = plane.buffer
            val rowStride = plane.rowStride
            val pixelStride = plane.pixelStride
            val rawW = imageProxy.width
            val rawH = imageProxy.height
            if (rawW <= 0 || rawH <= 0) return null

            val rot = ((imageProxy.imageInfo.rotationDegrees % 360) + 360) % 360
            val rotW = if (rot == 90 || rot == 270) rawH else rawW
            val rotH = if (rot == 90 || rot == 270) rawW else rawH
            val frameAspect = rotW.toFloat() / rotH.toFloat().coerceAtLeast(1f)

            val targetMax = 128
            val scale = targetMax.toFloat() / max(rotW, rotH).coerceAtLeast(1)
            val gw = (rotW * scale).roundToInt().coerceIn(32, 128)
            val gh = (rotH * scale).roundToInt().coerceIn(32, 128)
            val luma = IntArray(gw * gh)
            val bufCap = buffer.limit()

            for (gy in 0 until gh) {
                val ry = ((gy + 0.5f) * rotH / gh).toInt().coerceIn(0, rotH - 1)
                for (gx in 0 until gw) {
                    val rx = ((gx + 0.5f) * rotW / gw).toInt().coerceIn(0, rotW - 1)
                    val sx: Int
                    val sy: Int
                    when (rot) {
                        90 -> {
                            sx = ry
                            sy = rawH - 1 - rx
                        }
                        180 -> {
                            sx = rawW - 1 - rx
                            sy = rawH - 1 - ry
                        }
                        270 -> {
                            sx = rawW - 1 - ry
                            sy = rx
                        }
                        else -> {
                            sx = rx
                            sy = ry
                        }
                    }
                    val idx = sy * rowStride + sx * pixelStride
                    luma[gy * gw + gx] = if (idx in 0 until bufCap) (buffer.get(idx).toInt() and 0xFF) else 0
                }
            }

            val quad = findDocumentQuadInLumaGrid(luma, gw, gh) ?: return null
            LiveScanDetection(quad = quad, frameAspect = frameAspect)
        } catch (_: Exception) {
            null
        }
    }

    fun detectDocumentQuadFromBitmap(bitmap: Bitmap): QuadPoints {
        return try {
            val scale = 140f / max(bitmap.width, bitmap.height).coerceAtLeast(1)
            val gw = (bitmap.width * scale).roundToInt().coerceIn(36, 140)
            val gh = (bitmap.height * scale).roundToInt().coerceIn(36, 140)
            val small = Bitmap.createScaledBitmap(bitmap, gw, gh, true)
            val pixels = IntArray(gw * gh)
            small.getPixels(pixels, 0, gw, 0, 0, gw, gh)
            if (small !== bitmap) small.recycle()

            val luma = IntArray(gw * gh) { i ->
                val p = pixels[i]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                (r * 77 + g * 150 + b * 29) shr 8
            }
            findDocumentQuadInLumaGrid(luma, gw, gh) ?: QuadPoints.defaultInset()
        } catch (_: Exception) {
            QuadPoints.defaultInset()
        }
    }

    private fun findDocumentQuadInLumaGrid(luma: IntArray, gw: Int, gh: Int): QuadPoints? {
        val total = gw * gh
        if (total < 400) return null

        var borderSum = 0L
        var borderCount = 0
        var centerSum = 0L
        var centerCount = 0
        val marginX = (gw * 0.08f).toInt().coerceAtLeast(2)
        val marginY = (gh * 0.08f).toInt().coerceAtLeast(2)

        for (y in 0 until gh) {
            for (x in 0 until gw) {
                val v = luma[y * gw + x]
                val isBorder = x < marginX || x >= gw - marginX || y < marginY || y >= gh - marginY
                val isCenter = x in (gw / 4)..(gw * 3 / 4) && y in (gh / 4)..(gh * 3 / 4)
                if (isBorder) {
                    borderSum += v
                    borderCount++
                } else if (isCenter) {
                    centerSum += v
                    centerCount++
                }
            }
        }
        val borderMean = if (borderCount > 0) (borderSum / borderCount).toInt() else 80
        val centerMean = if (centerCount > 0) (centerSum / centerCount).toInt() else 160

        val contrastDiff = centerMean - borderMean
        if (contrastDiff < 16) return null

        val hist = IntArray(256)
        for (v in luma) hist[v.coerceIn(0, 255)]++
        var sumAll = 0L
        for (i in 0..255) sumAll += i.toLong() * hist[i]

        var sumB = 0L
        var wB = 0
        var maxVar = -1.0
        var otsuThresh = (borderMean + centerMean) / 2
        for (t in 0..255) {
            wB += hist[t]
            if (wB == 0) continue
            val wF = total - wB
            if (wF == 0) break
            sumB += t.toLong() * hist[t]
            val mB = sumB.toDouble() / wB
            val mF = (sumAll - sumB).toDouble() / wF
            val diff = mB - mF
            val between = wB.toDouble() * wF.toDouble() * diff * diff
            if (between > maxVar) {
                maxVar = between
                otsuThresh = t
            }
        }

        val midThresh = borderMean + (contrastDiff * 0.45f).roundToInt()
        val thresh = ((otsuThresh + midThresh) / 2).coerceIn(borderMean + 12, 235)

        val rawMask = BooleanArray(total) { luma[it] >= thresh }
        val cleanMask = BooleanArray(total)
        for (y in 1 until gh - 1) {
            val row = y * gw
            for (x in 1 until gw - 1) {
                val i = row + x
                if (rawMask[i]) {
                    var neighbors = 0
                    if (rawMask[i - 1]) neighbors++
                    if (rawMask[i + 1]) neighbors++
                    if (rawMask[i - gw]) neighbors++
                    if (rawMask[i + gw]) neighbors++
                    if (neighbors >= 3) cleanMask[i] = true
                }
            }
        }

        val visited = BooleanArray(total)
        val queue = IntArray(total)
        var bestComponent: IntArray? = null
        var bestCount = 0

        for (i in 0 until total) {
            if (!cleanMask[i] || visited[i]) continue
            var head = 0
            var tail = 0
            queue[tail++] = i
            visited[i] = true
            while (head < tail) {
                val cur = queue[head++]
                val cx = cur % gw
                val cy = cur / gw
                if (cx > 0) {
                    val n = cur - 1
                    if (cleanMask[n] && !visited[n]) { visited[n] = true; queue[tail++] = n }
                }
                if (cx < gw - 1) {
                    val n = cur + 1
                    if (cleanMask[n] && !visited[n]) { visited[n] = true; queue[tail++] = n }
                }
                if (cy > 0) {
                    val n = cur - gw
                    if (cleanMask[n] && !visited[n]) { visited[n] = true; queue[tail++] = n }
                }
                if (cy < gh - 1) {
                    val n = cur + gw
                    if (cleanMask[n] && !visited[n]) { visited[n] = true; queue[tail++] = n }
                }
            }
            if (tail > bestCount) {
                bestCount = tail
                bestComponent = queue.copyOf(tail)
            }
        }

        val comp = bestComponent ?: return null
        val compArea = bestCount.toFloat() / total.toFloat()
        if (compArea < 0.13f || compArea > 0.90f) return null

        val compSet = BooleanArray(total)
        for (idx in comp) compSet[idx] = true

        var minSum = Int.MAX_VALUE
        var maxSum = Int.MIN_VALUE
        var maxDiff = Int.MIN_VALUE
        var minDiff = Int.MAX_VALUE

        var tlX = 0; var tlY = 0
        var trX = 0; var trY = 0
        var brX = 0; var brY = 0
        var blX = 0; var blY = 0

        var touchesAllFourEdges = 0
        var touchL = false; var touchR = false; var touchT = false; var touchB = false

        for (idx in comp) {
            val x = idx % gw
            val y = idx / gw
            if (x <= 1) touchL = true
            if (x >= gw - 2) touchR = true
            if (y <= 1) touchT = true
            if (y >= gh - 2) touchB = true

            val isEdge = x == 0 || x == gw - 1 || y == 0 || y == gh - 1 ||
                !compSet[idx - 1] || !compSet[idx + 1] || !compSet[idx - gw] || !compSet[idx + gw]
            if (!isEdge) continue

            val s = x + y
            val d = x - y
            if (s < minSum) { minSum = s; tlX = x; tlY = y }
            if (s > maxSum) { maxSum = s; brX = x; brY = y }
            if (d > maxDiff) { maxDiff = d; trX = x; trY = y }
            if (d < minDiff) { minDiff = d; blX = x; blY = y }
        }

        if (touchL) touchesAllFourEdges++
        if (touchR) touchesAllFourEdges++
        if (touchT) touchesAllFourEdges++
        if (touchB) touchesAllFourEdges++
        if (touchesAllFourEdges >= 4) return null

        val invW = 1f / (gw - 1).coerceAtLeast(1)
        val invH = 1f / (gh - 1).coerceAtLeast(1)

        val quad = QuadPoints(
            topLeft = PointF((tlX * invW).coerceIn(0.01f, 0.99f), (tlY * invH).coerceIn(0.01f, 0.99f)),
            topRight = PointF((trX * invW).coerceIn(0.01f, 0.99f), (trY * invH).coerceIn(0.01f, 0.99f)),
            bottomRight = PointF((brX * invW).coerceIn(0.01f, 0.99f), (brY * invH).coerceIn(0.01f, 0.99f)),
            bottomLeft = PointF((blX * invW).coerceIn(0.01f, 0.99f), (blY * invH).coerceIn(0.01f, 0.99f))
        )

        if (!quad.isConvexAndValid()) return null

        val topW = hypot((quad.topRight.x - quad.topLeft.x).toDouble(), (quad.topRight.y - quad.topLeft.y).toDouble())
        val botW = hypot((quad.bottomRight.x - quad.bottomLeft.x).toDouble(), (quad.bottomRight.y - quad.bottomLeft.y).toDouble())
        val leftH = hypot((quad.bottomLeft.x - quad.topLeft.x).toDouble(), (quad.bottomLeft.y - quad.topLeft.y).toDouble())
        val rightH = hypot((quad.bottomRight.x - quad.topRight.x).toDouble(), (quad.bottomRight.y - quad.topRight.y).toDouble())
        val minSide = min(min(topW, botW), min(leftH, rightH))
        if (minSide < 0.20) return null

        val fillRatio = compArea / quad.areaFraction().coerceAtLeast(0.01f)
        if (fillRatio < 0.58f) return null

        return quad
    }

    /**
     * Decode JPEG hasil jepretan pada resolusi native 1:1 (tanpa menurunkan resolusi kamera 12MP 4000x3000!).
     */
    suspend fun decodeOrientedHighResBitmap(
        file: File,
        maxDimension: Int = 4600
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext null
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

            var sample = 1
            while (bounds.outWidth / sample > maxDimension || bounds.outHeight / sample > maxDimension) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val raw = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return@withContext null

            val rotDeg = try {
                val exif = ExifInterface(file.absolutePath)
                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } catch (_: Exception) {
                0f
            }

            if (rotDeg == 0f) {
                raw
            } else {
                val m = Matrix().apply { postRotate(rotDeg) }
                val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
                if (rotated !== raw) raw.recycle()
                rotated
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Luruskan perspektif dokumen 4 sudut + hilangkan bayangan + penajaman teks (Unsharp Mask) lalu simpan JPEG tajam.
     */
    suspend fun warpFilterAndSaveFile(
        sourceFile: File,
        quad: QuadPoints,
        filter: ProScanFilter,
        extraRotationDeg: Int = 0,
        maxOutputDim: Int = 2600,
        jpegQuality: Int = 95
    ): Boolean = withContext(Dispatchers.Default) {
        val fullBmp = decodeOrientedHighResBitmap(sourceFile, maxDimension = 4600) ?: return@withContext false
        try {
            val rotatedSrc = if (extraRotationDeg % 360 != 0) {
                val m = Matrix().apply { postRotate(extraRotationDeg.toFloat()) }
                val r = Bitmap.createBitmap(fullBmp, 0, 0, fullBmp.width, fullBmp.height, m, true)
                if (r !== fullBmp) fullBmp.recycle()
                r
            } else {
                fullBmp
            }
            val processed = warpPerspectiveAndFilter(rotatedSrc, quad, filter, maxOutputDim)
            if (rotatedSrc !== processed) rotatedSrc.recycle()
            try {
                withContext(Dispatchers.IO) {
                    FileOutputStream(sourceFile).use { out ->
                        processed.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(82, 98), out)
                    }
                }
                true
            } finally {
                if (!processed.isRecycled) processed.recycle()
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Homografi 4 sudut native Android + Pipeline Penajaman Teks & Penghilang Bayangan.
     */
    fun warpPerspectiveAndFilter(
        source: Bitmap,
        quad: QuadPoints,
        filter: ProScanFilter,
        maxOutputDim: Int = 2600
    ): Bitmap {
        val sw = source.width.toFloat()
        val sh = source.height.toFloat()

        val tlX = quad.topLeft.x * sw; val tlY = quad.topLeft.y * sh
        val trX = quad.topRight.x * sw; val trY = quad.topRight.y * sh
        val brX = quad.bottomRight.x * sw; val brY = quad.bottomRight.y * sh
        val blX = quad.bottomLeft.x * sw; val blY = quad.bottomLeft.y * sh

        val topW = hypot((trX - tlX).toDouble(), (trY - tlY).toDouble())
        val botW = hypot((brX - blX).toDouble(), (brY - blY).toDouble())
        val leftH = hypot((blX - tlX).toDouble(), (blY - tlY).toDouble())
        val rightH = hypot((brX - trX).toDouble(), (brY - trY).toDouble())

        var outW = max(topW, botW).roundToInt().coerceAtLeast(360)
        var outH = max(leftH, rightH).roundToInt().coerceAtLeast(360)

        val maxSide = max(outW, outH)
        if (maxSide > maxOutputDim) {
            val ratio = maxOutputDim.toFloat() / maxSide.toFloat()
            outW = (outW * ratio).roundToInt().coerceAtLeast(360)
            outH = (outH * ratio).roundToInt().coerceAtLeast(360)
        }

        val src = floatArrayOf(tlX, tlY, trX, trY, brX, brY, blX, blY)
        val dst = floatArrayOf(
            0f, 0f,
            outW.toFloat(), 0f,
            outW.toFloat(), outH.toFloat(),
            0f, outH.toFloat()
        )

        val matrix = Matrix()
        val mapped = matrix.setPolyToPoly(src, 0, dst, 0, 4)

        val warped = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(warped)
        canvas.drawColor(Color.WHITE)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (mapped) {
            canvas.drawBitmap(source, matrix, paint)
        } else {
            val fallback = Bitmap.createScaledBitmap(source, outW, outH, true)
            canvas.drawBitmap(fallback, 0f, 0f, paint)
            if (fallback !== source) fallback.recycle()
        }

        enhanceDocumentBitmapInPlace(warped, filter)
        return warped
    }

    /**
     * Pratinjau filter instan di layar Crop (menggunakan algoritma yang sama persis dengan hasil final).
     */
    suspend fun applyFilterPreviewAsync(source: Bitmap, filter: ProScanFilter): Bitmap =
        withContext(Dispatchers.Default) {
            val copy = source.copy(Bitmap.Config.ARGB_8888, true)
            enhanceDocumentBitmapInPlace(copy, filter)
            copy
        }

    /**
     * Pipeline Scanner-Grade super cepat (~150-280ms):
     * 1. Estimasi peta pencahayaan lokal (dilasi 5x5 pada grid kecil 56px) -> hilangkan bayangan & buat kertas putih merata.
     * 2. Kurva kontras dokumen -> teks jadi hitam pekat tajam, stempel/tanda tangan warna tetap jernih.
     * 3. 3x3 Unsharp Mask Sharpening -> tepi huruf kecil tajam seperti hasil mesin scanner.
     */
    private fun enhanceDocumentBitmapInPlace(bitmap: Bitmap, filter: ProScanFilter) {
        val w = bitmap.width
        val h = bitmap.height
        val total = w * h
        if (total <= 0) return

        val pixels = IntArray(total)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val needsShadowRemoval = filter == ProScanFilter.DOC_CLEAN ||
            filter == ProScanFilter.GRAYSCALE ||
            filter == ProScanFilter.BW_CRISP ||
            filter == ProScanFilter.MAGIC_COLOR

        // Langkah 1: Estimasi background putih lokal pada resolusi mikro (super cepat <3ms)
        var bgR = IntArray(0)
        var bgG = IntArray(0)
        var bgB = IntArray(0)
        var bw = 0
        var bh = 0

        if (needsShadowRemoval) {
            val bgScale = 56f / max(w, h).coerceAtLeast(1)
            bw = (w * bgScale).roundToInt().coerceIn(20, 64)
            bh = (h * bgScale).roundToInt().coerceIn(20, 64)
            val tmpR = IntArray(bw * bh)
            val tmpG = IntArray(bw * bh)
            val tmpB = IntArray(bw * bh)

            // Ambil nilai maksimum lokal per blok (piksel kertas paling terang di area tersebut)
            for (by in 0 until bh) {
                val y0 = (by * h) / bh
                val y1 = (((by + 1) * h) / bh).coerceAtMost(h)
                val stepY = ((y1 - y0) / 4).coerceAtLeast(1)
                for (bx in 0 until bw) {
                    val x0 = (bx * w) / bw
                    val x1 = (((bx + 1) * w) / bw).coerceAtMost(w)
                    val stepX = ((x1 - x0) / 4).coerceAtLeast(1)
                    var maxR = 110
                    var maxG = 110
                    var maxB = 110
                    var yy = y0
                    while (yy < y1) {
                        val rowOff = yy * w
                        var xx = x0
                        while (xx < x1) {
                            val p = pixels[rowOff + xx]
                            val r = (p shr 16) and 0xFF
                            val g = (p shr 8) and 0xFF
                            val b = p and 0xFF
                            if (r > maxR) maxR = r
                            if (g > maxG) maxG = g
                            if (b > maxB) maxB = b
                            xx += stepX
                        }
                        yy += stepY
                    }
                    val bi = by * bw + bx
                    tmpR[bi] = maxR
                    tmpG[bi] = maxG
                    tmpB[bi] = maxB
                }
            }

            // Haluskan peta background (3x3 dilation + box smooth) agar tidak ada halo di sekitar huruf tebal
            val dilR = IntArray(bw * bh)
            val dilG = IntArray(bw * bh)
            val dilB = IntArray(bw * bh)
            for (by in 0 until bh) {
                for (bx in 0 until bw) {
                    var mr = 110; var mg = 110; var mb = 110
                    for (dy in -2..2) {
                        val ny = (by + dy).coerceIn(0, bh - 1)
                        val rOff = ny * bw
                        for (dx in -2..2) {
                            val nx = (bx + dx).coerceIn(0, bw - 1)
                            val ni = rOff + nx
                            if (tmpR[ni] > mr) mr = tmpR[ni]
                            if (tmpG[ni] > mg) mg = tmpG[ni]
                            if (tmpB[ni] > mb) mb = tmpB[ni]
                        }
                    }
                    val bi = by * bw + bx
                    dilR[bi] = mr
                    dilG[bi] = mg
                    dilB[bi] = mb
                }
            }

            bgR = IntArray(bw * bh)
            bgG = IntArray(bw * bh)
            bgB = IntArray(bw * bh)
            for (by in 0 until bh) {
                for (bx in 0 until bw) {
                    var sr = 0; var sg = 0; var sb = 0; var cnt = 0
                    for (dy in -1..1) {
                        val ny = (by + dy).coerceIn(0, bh - 1)
                        val rOff = ny * bw
                        for (dx in -1..1) {
                            val nx = (bx + dx).coerceIn(0, bw - 1)
                            val ni = rOff + nx
                            sr += dilR[ni]; sg += dilG[ni]; sb += dilB[ni]; cnt++
                        }
                    }
                    val bi = by * bw + bx
                    bgR[bi] = (sr / cnt).coerceIn(115, 255)
                    bgG[bi] = (sg / cnt).coerceIn(115, 255)
                    bgB[bi] = (sb / cnt).coerceIn(115, 255)
                }
            }
        }

        // Langkah 2: Normalisasi pencahayaan + kurva kontras warna/dokumen per piksel
        if (needsShadowRemoval) {
            val scaleX = (bw - 1).toFloat() / (w - 1).coerceAtLeast(1)
            val scaleY = (bh - 1).toFloat() / (h - 1).coerceAtLeast(1)
            val isMagic = filter == ProScanFilter.MAGIC_COLOR
            val isGray = filter == ProScanFilter.GRAYSCALE
            val isBw = filter == ProScanFilter.BW_CRISP

            for (y in 0 until h) {
                val fy = y * scaleY
                val y0 = fy.toInt().coerceIn(0, bh - 1)
                val y1 = (y0 + 1).coerceAtMost(bh - 1)
                val wy = fy - y0
                val invWy = 1f - wy
                val row0 = y0 * bw
                val row1 = y1 * bw
                val pixRow = y * w

                for (x in 0 until w) {
                    val fx = x * scaleX
                    val x0 = fx.toInt().coerceIn(0, bw - 1)
                    val x1 = (x0 + 1).coerceAtMost(bw - 1)
                    val wx = fx - x0
                    val invWx = 1f - wx

                    val i00 = row0 + x0
                    val i10 = row0 + x1
                    val i01 = row1 + x0
                    val i11 = row1 + x1

                    val w00 = invWx * invWy
                    val w10 = wx * invWy
                    val w01 = invWx * wy
                    val w11 = wx * wy

                    val lr = bgR[i00] * w00 + bgR[i10] * w10 + bgR[i01] * w01 + bgR[i11] * w11
                    val lg = bgG[i00] * w00 + bgG[i10] * w10 + bgG[i01] * w01 + bgG[i11] * w11
                    val lb = bgB[i00] * w00 + bgB[i10] * w10 + bgB[i01] * w01 + bgB[i11] * w11

                    val p = pixels[pixRow + x]
                    val r0 = (p shr 16) and 0xFF
                    val g0 = (p shr 8) and 0xFF
                    val b0 = p and 0xFF

                    // Normalisasi kertas putih: hilangkan bayangan & warna kuning lampu
                    var nr = ((r0 * 258f) / lr).toInt().coerceIn(0, 255)
                    var ng = ((g0 * 258f) / lg).toInt().coerceIn(0, 255)
                    var nb = ((b0 * 258f) / lb).toInt().coerceIn(0, 255)

                    if (isBw) {
                        val lum = (nr * 77 + ng * 150 + nb * 29) shr 8
                        val out = when {
                            lum >= 216 -> 255
                            lum <= 136 -> 0
                            else -> ((lum - 136) * 255) / 80
                        }
                        pixels[pixRow + x] = (0xFF shl 24) or (out shl 16) or (out shl 8) or out
                    } else if (isGray) {
                        val lum = (nr * 77 + ng * 150 + nb * 29) shr 8
                        val out = when {
                            lum >= 232 -> 255
                            lum <= 32 -> 0
                            else -> (((lum - 32) * 255) / 200).coerceIn(0, 255)
                        }
                        pixels[pixRow + x] = (0xFF shl 24) or (out shl 16) or (out shl 8) or out
                    } else if (isMagic) {
                        // Warna lebih hidup & kontras rapi
                        val lum = (nr * 77 + ng * 150 + nb * 29) shr 8
                        nr = (lum + ((nr - lum) * 1.25f).toInt()).coerceIn(0, 255)
                        ng = (lum + ((ng - lum) * 1.25f).toInt()).coerceIn(0, 255)
                        nb = (lum + ((nb - lum) * 1.25f).toInt()).coerceIn(0, 255)
                        // Dorong putih bersih di highlight tanpa merusak warna gambar
                        nr = (((nr - 18) * 255) / 224).coerceIn(0, 255)
                        ng = (((ng - 18) * 255) / 224).coerceIn(0, 255)
                        nb = (((nb - 18) * 255) / 224).coerceIn(0, 255)
                        pixels[pixRow + x] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
                    } else {
                        // DOC_CLEAN ("Dokumen Tajam"): Kertas putih bersih, tinta hitam pekat, cap/stempel warna tetap utuh
                        nr = (((nr - 24) * 255) / 208).coerceIn(0, 255)
                        ng = (((ng - 24) * 255) / 208).coerceIn(0, 255)
                        nb = (((nb - 24) * 255) / 208).coerceIn(0, 255)
                        pixels[pixRow + x] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
                    }
                }
            }
        }

        // Langkah 3: Crisp 3x3 Unsharp Mask Sharpening agar huruf kecil super tajam!
        val sharpAmount = when (filter) {
            ProScanFilter.ORIGINAL -> 0.45f
            ProScanFilter.DOC_CLEAN -> 0.95f
            ProScanFilter.MAGIC_COLOR -> 0.80f
            ProScanFilter.GRAYSCALE -> 1.00f
            ProScanFilter.BW_CRISP -> 0.65f
        }

        if (sharpAmount > 0f && w > 2 && h > 2) {
            val out = pixels.copyOf()
            val scaleInt = (sharpAmount * 256f).toInt()
            for (y in 1 until h - 1) {
                val row = y * w
                val rowUp = row - w
                val rowDn = row + w
                for (x in 1 until w - 1) {
                    val i = row + x
                    val c = pixels[i]
                    val u = pixels[rowUp + x]
                    val d = pixels[rowDn + x]
                    val l = pixels[i - 1]
                    val r = pixels[i + 1]

                    val cr = (c shr 16) and 0xFF
                    val cg = (c shr 8) and 0xFF
                    val cb = c and 0xFF

                    val avgR = (((u shr 16) and 0xFF) + ((d shr 16) and 0xFF) + ((l shr 16) and 0xFF) + ((r shr 16) and 0xFF)) shr 2
                    val avgG = (((u shr 8) and 0xFF) + ((d shr 8) and 0xFF) + ((l shr 8) and 0xFF) + ((r shr 8) and 0xFF)) shr 2
                    val avgB = ((u and 0xFF) + (d and 0xFF) + (l and 0xFF) + (r and 0xFF)) shr 2

                    val nr = (cr + (((cr - avgR) * scaleInt) shr 8)).coerceIn(0, 255)
                    val ng = (cg + (((cg - avgG) * scaleInt) shr 8)).coerceIn(0, 255)
                    val nb = (cb + (((cb - avgB) * scaleInt) shr 8)).coerceIn(0, 255)

                    out[i] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
                }
            }
            bitmap.setPixels(out, 0, w, 0, 0, w, h)
        } else {
            bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
        }
    }
}
