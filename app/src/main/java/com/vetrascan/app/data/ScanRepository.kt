package com.vetrascan.app.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ScannedDoc(
    val file: File,
    val name: String,
    val folderName: String,
    val lastModified: Long,
    val sizeBytes: Long,
    val pageCount: Int,
    val isLocked: Boolean
)

object ScanRepository {

    const val EXTERNAL_FOLDER_TAG = "__EXTERNAL__"

    fun isExternalDoc(doc: ScannedDoc): Boolean = doc.folderName == EXTERNAL_FOLDER_TAG

    fun getScansDir(context: Context): File {
        val dir = File(context.filesDir, "scans")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getDisplayName(context: Context, uri: Uri, fallback: String = "Dokumen"): String {
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        } catch (_: Exception) {
            // Fallback ke segmen path URI
        }
        val seg = uri.lastPathSegment?.substringAfterLast('/')?.trim()
        return if (!seg.isNullOrBlank()) seg else fallback
    }

    /**
     * Salin sementara PDF eksternal (dari WhatsApp, File Manager, Downloads, dll.) ke cache internal
     * agar bisa langsung dibuka & diolah oleh semua fitur VetraScan.
     */
    suspend fun openExternalPdfToCache(context: Context, uri: Uri): ScannedDoc? = withContext(Dispatchers.IO) {
        try {
            val cacheDir = File(context.cacheDir, "external_pdfs").apply { mkdirs() }
            // Jaga cache tetap ringan: sisakan maksimal 12 file terbaru
            cacheDir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(12)?.forEach { it.delete() }

            val rawName = getDisplayName(context, uri, fallback = "Dokumen_Eksternal.pdf")
            val base = sanitizeName(rawName.removeSuffix(".pdf").removeSuffix(".PDF")).ifBlank { "Dokumen_PDF" }
            val outFile = uniqueFile(cacheDir, base, "pdf")

            context.contentResolver.openInputStream(uri)?.use { input ->
                outFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: return@withContext null

            if (!outFile.exists() || outFile.length() <= 0L) {
                outFile.delete()
                return@withContext null
            }

            val (pages, locked) = inspectPdf(outFile)
            ScannedDoc(
                file = outFile,
                name = outFile.name,
                folderName = EXTERNAL_FOLDER_TAG,
                lastModified = outFile.lastModified(),
                sizeBytes = outFile.length(),
                pageCount = pages,
                isLocked = locked
            )
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Simpan PDF eksternal yang sedang dibuka ke arsip permanen VetraScan.
     */
    suspend fun importExternalPdfToArchive(
        context: Context,
        doc: ScannedDoc,
        targetFolder: String = ""
    ): ScannedDoc? = withContext(Dispatchers.IO) {
        try {
            if (!doc.file.exists()) return@withContext null
            val root = getScansDir(context)
            val destDir = if (targetFolder.isBlank()) root else File(root, targetFolder).apply { mkdirs() }
            val outFile = uniqueFile(destDir, doc.file.nameWithoutExtension, "pdf")
            doc.file.inputStream().use { input ->
                outFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            val (pages, locked) = inspectPdf(outFile)
            ScannedDoc(
                file = outFile,
                name = outFile.name,
                folderName = targetFolder,
                lastModified = outFile.lastModified(),
                sizeBytes = outFile.length(),
                pageCount = pages,
                isLocked = locked
            )
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    suspend fun listFolders(context: Context): List<String> = withContext(Dispatchers.IO) {
        val root = getScansDir(context)
        root.listFiles { f -> f.isDirectory }
            ?.map { it.name }
            ?.sortedBy { it.lowercase(Locale.getDefault()) }
            ?: emptyList()
    }

    suspend fun createFolder(context: Context, rawName: String): Boolean = withContext(Dispatchers.IO) {
        val clean = sanitizeName(rawName)
        if (clean.isBlank()) return@withContext false
        val dir = File(getScansDir(context), clean)
        if (dir.exists()) return@withContext false
        dir.mkdirs()
    }

    suspend fun deleteFolder(context: Context, folderName: String): Boolean = withContext(Dispatchers.IO) {
        val root = getScansDir(context)
        val dir = File(root, folderName)
        if (!dir.exists() || !dir.isDirectory) return@withContext false
        dir.listFiles()?.forEach { child ->
            if (child.isFile) {
                val dest = uniqueFile(root, child.nameWithoutExtension, child.extension)
                child.renameTo(dest)
            }
        }
        dir.delete()
    }

    suspend fun moveDocToFolder(context: Context, file: File, targetFolder: String): Boolean =
        withContext(Dispatchers.IO) {
            val root = getScansDir(context)
            val destDir = if (targetFolder.isBlank()) root else File(root, targetFolder)
            if (!destDir.exists()) destDir.mkdirs()
            if (file.parentFile?.absolutePath == destDir.absolutePath) return@withContext true
            val destFile = uniqueFile(destDir, file.nameWithoutExtension, "pdf")
            file.renameTo(destFile)
        }

    suspend fun listDocs(context: Context): List<ScannedDoc> = withContext(Dispatchers.IO) {
        val root = getScansDir(context)
        val all = mutableListOf<ScannedDoc>()

        fun scanDir(dir: File, folderName: String) {
            dir.listFiles()?.forEach { item ->
                if (item.isFile && item.extension.equals("pdf", ignoreCase = true)) {
                    val (pages, locked) = inspectPdf(item)
                    all.add(
                        ScannedDoc(
                            file = item,
                            name = item.name,
                            folderName = folderName,
                            lastModified = item.lastModified(),
                            sizeBytes = item.length(),
                            pageCount = pages,
                            isLocked = locked
                        )
                    )
                }
            }
        }

        scanDir(root, "")
        root.listFiles { f -> f.isDirectory }?.forEach { sub ->
            scanDir(sub, sub.name)
        }

        all.sortedByDescending { it.lastModified }
    }

    suspend fun saveScannedPdf(
        context: Context,
        sourceUri: Uri,
        prefix: String = "VetraScan",
        folderName: String = ""
    ): File? = withContext(Dispatchers.IO) {
        try {
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
            val dir = if (folderName.isBlank()) getScansDir(context) else File(getScansDir(context), folderName).apply { mkdirs() }
            val outFile = uniqueFile(dir, "${prefix}_${timestamp}", "pdf")
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                outFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            if (outFile.exists() && outFile.length() > 0) outFile else null
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    suspend fun renameDoc(file: File, newBaseName: String): Boolean = withContext(Dispatchers.IO) {
        val clean = sanitizeName(newBaseName.removeSuffix(".pdf"))
        if (clean.isBlank()) return@withContext false
        val target = File(file.parentFile, "$clean.pdf")
        if (target.exists()) return@withContext false
        file.renameTo(target)
    }

    suspend fun deleteDoc(file: File): Boolean = withContext(Dispatchers.IO) {
        file.exists() && file.delete()
    }

    suspend fun deleteDocs(files: List<File>): Int = withContext(Dispatchers.IO) {
        var count = 0
        files.forEach { f ->
            if (f.exists() && f.delete()) count++
        }
        count
    }

    suspend fun moveDocsToFolder(
        context: Context,
        files: List<File>,
        targetFolder: String
    ): Int = withContext(Dispatchers.IO) {
        val root = getScansDir(context)
        val destDir = if (targetFolder.isBlank()) root else File(root, targetFolder)
        if (!destDir.exists()) destDir.mkdirs()
        var moved = 0
        files.forEach { file ->
            if (file.exists()) {
                if (file.parentFile?.absolutePath == destDir.absolutePath) {
                    moved++
                } else {
                    val destFile = uniqueFile(destDir, file.nameWithoutExtension, "pdf")
                    if (file.renameTo(destFile)) moved++
                }
            }
        }
        moved
    }

    fun shareDocs(context: Context, files: List<File>) {
        val existing = files.filter { it.exists() }
        if (existing.isEmpty()) return
        if (existing.size == 1) {
            shareDoc(context, existing.first())
            return
        }
        val uris = ArrayList<Uri>(existing.size)
        existing.forEach { f ->
            uris.add(
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    f
                )
            )
        }
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "application/pdf"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Bagikan ${existing.size} Dokumen PDF"))
    }

    fun shareDoc(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Bagikan Dokumen PDF"))
    }

    fun shareImages(context: Context, files: List<File>) {
        if (files.isEmpty()) return
        val uris = ArrayList<Uri>(files.size)
        files.forEach { f ->
            if (f.exists()) {
                uris.add(
                    FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        f
                    )
                )
            }
        }
        if (uris.isEmpty()) return

        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = "image/jpeg"
                putExtra(Intent.EXTRA_STREAM, uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "image/jpeg"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        context.startActivity(Intent.createChooser(intent, "Bagikan Gambar JPG"))
    }

    fun shareText(context: Context, title: String, text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, "Bagikan Teks OCR"))
    }

    suspend fun saveWallpaperFromUri(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            val outFile = File(context.filesDir, "custom_wallpaper.jpg")
            context.contentResolver.openInputStream(uri)?.use { input ->
                outFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            if (outFile.exists()) outFile.absolutePath else null
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    suspend fun loadWallpaperBitmap(path: String?): Bitmap? = withContext(Dispatchers.IO) {
        if (path.isNullOrBlank()) return@withContext null
        val file = File(path)
        if (!file.exists()) return@withContext null
        try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            var sample = 1
            while (opts.outWidth / sample > 1200 || opts.outHeight / sample > 1800) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
        } catch (_: Exception) {
            null
        }
    }

    fun uniqueFile(dir: File, baseName: String, ext: String): File {
        val clean = sanitizeName(baseName).ifBlank { "Dokumen" }
        var candidate = File(dir, "$clean.$ext")
        var idx = 1
        while (candidate.exists()) {
            candidate = File(dir, "${clean}_$idx.$ext")
            idx++
        }
        return candidate
    }

    fun sanitizeName(input: String): String {
        return input.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
    }

    private fun inspectPdf(file: File): Pair<Int, Boolean> {
        return try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    Pair(renderer.pageCount, false)
                }
            }
        } catch (_: SecurityException) {
            Pair(0, true)
        } catch (_: Exception) {
            Pair(1, false)
        }
    }

    fun formatSize(bytes: Long): String {
        val kb = bytes / 1024.0
        return if (kb < 1024) {
            String.format(Locale.getDefault(), "%.0f KB", kb.coerceAtLeast(1.0))
        } else {
            String.format(Locale.getDefault(), "%.2f MB", kb / 1024.0)
        }
    }

    fun formatDate(millis: Long): String {
        return SimpleDateFormat("dd MMM yyyy • HH:mm", Locale.getDefault()).format(Date(millis))
    }
}
