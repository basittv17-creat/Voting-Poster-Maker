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
        val estimate = pixels.toLong() * height(pixels) * 4 + 22 * 1048576L
        return pixels in 128..4096 && (!manager.isLowRamDevice || pixels <= 2160) && freeHeap > estimate
    }

    fun render(state: EditorState, pixels: Int, captions: Captions, stop: AtomicBoolean, ext:String="png", quality:Int=95, isolated:String?=null): File {
        require(supports(pixels))
        val images = mutableMapOf<String, Bitmap>()
        val folder = File(context.cacheDir, "exports").apply { mkdirs() }
        val keepAfter = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        folder.listFiles()?.filter { it.isFile && it.lastModified() < keepAfter }?.forEach(File::delete)
        val target = File.createTempFile("VotingPoster-", ".$ext", folder)
        val bitmap = try {
            Bitmap.createBitmap(pixels, height(pixels), Bitmap.Config.ARGB_8888)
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
            state.logos().distinct().forEach { images[it]=requireNotNull(files.load(it,minOf(2000,pixels))) }
            PosterRenderer(context.assets).draw(
                Canvas(bitmap), pixels.toFloat(), height(pixels).toFloat(),
                state, images, captions, editor = false,
            )
            checkActive(stop)
            val out=if(isolated!=null) requireNotNull(files.load(isolated,4096)) else bitmap
            target.outputStream().use { check(out.compress(when(ext){"jpg"->Bitmap.CompressFormat.JPEG;"webp"->Bitmap.CompressFormat.WEBP;else->Bitmap.CompressFormat.PNG},quality,it)) }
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
            put(MediaStore.Images.Media.MIME_TYPE, mime(source))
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
        fun mime(file:File)=if(file.extension=="jpg") "image/jpeg" else "image/${file.extension}"
        fun height(w:Int)=(w*961+515)/1030
        val RESOLUTIONS = listOf(1030,1280,1920,2048,3840)
    }
}
