package com.awisogera.votingpostermaker

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.min
import kotlin.math.roundToInt

enum class ExportFormat(val extension: String, val mime: String, val format: Bitmap.CompressFormat) {
    PNG("png", "image/png", Bitmap.CompressFormat.PNG),
    JPEG("jpg", "image/jpeg", Bitmap.CompressFormat.JPEG),
    WEBP("webp", "image/webp", Bitmap.CompressFormat.WEBP),
    PDF("pdf", "application/pdf", Bitmap.CompressFormat.PNG)
}

class PosterExport(private val context: Context, private val renderer: PosterRenderer) {
    private companion object { const val MAX_EXPORT_PIXELS = 20_000_000L }

    suspend fun render(document: PosterDocument, edge: Int, format: ExportFormat, quality: Int = 94): File = withContext(Dispatchers.IO) {
        require(document.width > 0 && document.height > 0) { "The canvas size is invalid." }
        require(edge in 1..8192) { "Choose an export size between 1 and 8192 pixels." }
        val bitmaps = mutableMapOf<String, Bitmap>()
        val folder = File(context.cacheDir, "exports").apply { mkdirs() }
        cleanupExpiredExports(folder)
        val output = File(folder, "Voting-Poster-Maker-${UUID.randomUUID()}.${format.extension}")
        try {
            val ratio = edge.toFloat() / maxOf(document.width, document.height)
            val width = (document.width * ratio).roundToInt().coerceAtLeast(1)
            val height = (document.height * ratio).roundToInt().coerceAtLeast(1)
            val pixels = width.toLong() * height.toLong()
            require(pixels <= MAX_EXPORT_PIXELS) {
                "This export is larger than the safe 20-megapixel limit. Choose 3840px or a smaller size."
            }
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                val keys = renderer.keys(document)
                val decodeLimit = min(
                    edge,
                    kotlin.math.sqrt(12_000_000.0 / keys.size.coerceAtLeast(1)).toInt().coerceAtLeast(1),
                ).coerceAtLeast(1)
                keys.forEach { key ->
                    bitmaps[key] = requireNotNull(renderer.load(key, decodeLimit)) { "A poster asset is missing." }
                }

                val canvas = Canvas(bitmap)
                if (format == ExportFormat.JPEG || format == ExportFormat.PDF) canvas.drawColor(Color.WHITE)
                renderer.drawBackdrop(canvas, document.background, RectF(0f, 0f, width.toFloat(), height.toFloat()), bitmaps)

                // The design's logical 4:3 coordinate system is fitted uniformly into the
                // selected output aspect ratio. Extra canvas area uses the chosen backdrop;
                // circles, text and frames are never stretched when the canvas preset changes.
                val designScale = min(width / 1200f, height / 900f)
                val designWidth = 1200f * designScale
                val designHeight = 900f * designScale
                canvas.save()
                canvas.translate((width - designWidth) / 2f, (height - designHeight) / 2f)
                canvas.scale(designScale, designScale)
                renderer.draw(canvas, document, bitmaps, editing = false, drawBackground = false)
                canvas.restore()

                output.outputStream().use { stream ->
                    if (format == ExportFormat.PDF) {
                        val pdf = android.graphics.pdf.PdfDocument()
                        try {
                            val pageScale = 842f / maxOf(width, height)
                            val pageWidth = (width * pageScale).roundToInt().coerceAtLeast(1)
                            val pageHeight = (height * pageScale).roundToInt().coerceAtLeast(1)
                            val page = pdf.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create())
                            page.canvas.drawBitmap(bitmap, null, RectF(0f, 0f, pageWidth.toFloat(), pageHeight.toFloat()), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                            pdf.finishPage(page)
                            pdf.writeTo(stream)
                        } finally { pdf.close() }
                    } else {
                        check(bitmap.compress(format.format, quality.coerceIn(10, 100), stream))
                    }
                }
            } finally {
                bitmap.recycle()
            }
            output
        } catch (failure: Throwable) {
            output.delete()
            throw failure
        } finally {
            bitmaps.values.forEach { if (!it.isRecycled) it.recycle() }
        }
    }

    private fun cleanupExpiredExports(folder: File) {
        val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
        folder.listFiles()?.forEach { file ->
            if (file.isFile && file.lastModified() < cutoff) file.delete()
        }
    }

    fun shareUri(file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    suspend fun copyTo(file: File, uri: Uri) = withContext(Dispatchers.IO) {
        requireNotNull(context.contentResolver.openOutputStream(uri)).use { output ->
            file.inputStream().use { it.copyTo(output) }
        }
    }

    suspend fun saveToGallery(file: File, format: ExportFormat): Uri = withContext(Dispatchers.IO) {
        check(Build.VERSION.SDK_INT >= 29 && format != ExportFormat.PDF)
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
            put(MediaStore.Images.Media.MIME_TYPE, format.mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Voting Poster Maker")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
        try {
            copyTo(file, uri)
            check(resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null) == 1)
            uri
        } catch (failure: Throwable) {
            resolver.delete(uri, null, null)
            throw failure
        }
    }
}
