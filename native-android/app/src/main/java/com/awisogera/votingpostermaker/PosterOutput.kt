package com.awisogera.votingpostermaker

import android.app.ActivityManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

internal class PosterOutput(private val context: Context, private val files: PosterFiles) {
    fun supports(pixels: Int): Boolean {
        val manager = context.getSystemService(ActivityManager::class.java)
        val runtime = Runtime.getRuntime()
        val freeHeap = runtime.maxMemory() - runtime.totalMemory() + runtime.freeMemory()
        val estimate = pixels.toLong() * PosterDimensions.HEIGHT * 4 + 22 * 1048576L
        return pixels in RESOLUTIONS && (!manager.isLowRamDevice || pixels <= 2160) && freeHeap > estimate
    }

    fun render(state: EditorState, pixels: Int, captions: Captions, stop: AtomicBoolean): File {
        require(supports(pixels))
        val images = mutableMapOf<String, Bitmap>()
        val folder = File(context.cacheDir, "exports").apply { mkdirs() }
        val keepAfter = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        folder.listFiles()?.filter { it.isFile && it.lastModified() < keepAfter }?.forEach(File::delete)
        val target = File.createTempFile("VotingPoster-", ".png", folder)
        val bitmap = try {
            Bitmap.createBitmap(pixels, PosterDimensions.HEIGHT, Bitmap.Config.ARGB_8888)
        } catch (failure: Throwable) {
            target.delete()
            throw failure
        }
        try {
            for (side in Side.entries) {
                checkActive(stop)
                val candidate = state[side]
                val key = candidate.visible ?: continue
                if (key !in images) {
                    val edge = minOf(pixels, (pixels * .46f * candidate.zoom).toInt().coerceAtLeast(540))
                    val decodeLimit = minOf(edge, if (pixels > 2160) 2200 else 1600)
                    images[key] = requireNotNull(files.load(key, decodeLimit))
                }
            }
            PosterRenderer(context.assets).draw(
                Canvas(bitmap), pixels.toFloat(), PosterDimensions.HEIGHT.toFloat(),
                state, images, captions, editor = false,
            )
            checkActive(stop)
            target.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            checkActive(stop)
            return target
        } catch (failure: Throwable) {
            target.delete()
            throw failure
        } finally {
            bitmap.recycle()
            images.values.forEach(Bitmap::recycle)
        }
    }

    @androidx.annotation.RequiresApi(29)
    fun gallery(source: File, stop: AtomicBoolean): Uri {
        val resolver = context.contentResolver
        val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, source.name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Voting Poster Maker")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }))
        try {
            copy(source, uri, stop)
            checkActive(stop)
            check(resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null) == 1)
            return uri
        } catch (failure: Throwable) {
            resolver.delete(uri, null, null)
            throw failure
        }
    }

    fun copy(source: File, destination: Uri, stop: AtomicBoolean) {
        val resolver = context.contentResolver
        requireNotNull(resolver.openOutputStream(destination, "wt")).use { output ->
            source.inputStream().use { input ->
                val buffer = ByteArray(65536)
                while (true) {
                    checkActive(stop)
                    val size = input.read(buffer)
                    if (size < 0) break
                    output.write(buffer, 0, size)
                }
            }
        }
    }

    fun shareUri(file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    private fun checkActive(stop: AtomicBoolean) {
        if (stop.get()) throw CancellationException()
    }

    companion object {
        val RESOLUTIONS = listOf(PosterDimensions.WIDTH)
    }
}
