package com.awisogera.votingpostermaker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.util.AtomicFile
import androidx.exifinterface.media.ExifInterface
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal class PosterFiles(private val context: Context) {
    private val assets = File(context.filesDir, "poster-assets").apply { mkdirs() }
    val prefs=context.getSharedPreferences("projects",0)
    val active=prefs.getString("active",null) ?: "square-editor-v1"
    val project=AtomicFile(File(context.filesDir,"$active.json"))

    fun read(): EditorState {
        runCatching { StateCodec.decode(project.readFully().toString(Charsets.UTF_8)) }.getOrNull()
            ?.let { return it }
        return if(active=="square-editor-v1") migrateNativeDraft() ?: EditorState() else EditorState()
    }

    // Preserve the old project database and import the newest compatible two-photo draft.
    private fun migrateNativeDraft(): EditorState? {
        val database = context.getDatabasePath("posters.db")
        if (!database.isFile) return null
        return runCatching {
            android.database.sqlite.SQLiteDatabase.openDatabase(
                database.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY,
            ).use { db ->
                db.rawQuery("SELECT data FROM SavedPoster ORDER BY updated DESC", null).use { rows ->
                    var draft: EditorState? = null
                    while (draft == null && rows.moveToNext()) {
                        draft = runCatching { readLegacyDocument(rows.getString(0)) }.getOrNull()
                    }
                    draft
                }
            }
        }.getOrNull()
    }

    private fun readLegacyDocument(raw: String): EditorState? {
        val layers = JSONObject(raw).optJSONArray("layers") ?: return null
        val entries = (0 until layers.length()).mapNotNull(layers::optJSONObject)
        val photos = entries.filter { it.optString("kind") == "PHOTO" }
            .sortedBy { it.optDouble("x", 0.0) }
        if (photos.size != 2) return null
        val labels = entries.filter { it.optString("kind") == "TEXT" }
        val plates = Side.entries.associateWith { side ->
            labels.firstOrNull {
                it.optString("name").equals("${side.name} nameplate", ignoreCase = true) ||
                    it.optString("slot").equals("${side.name}_NAME", ignoreCase = true)
            }
        }
        fun style(node: JSONObject, defaultSize: Float) = Lettering(
            text = node.optString("text").take(480),
            color = node.optLong("color").toInt().takeIf { node.has("color") },
            size = (node.optDouble("fontSize", defaultSize.toDouble()).toFloat() / defaultSize).coerceIn(.5f, 2f),
            font = when {
                node.optString("font").contains("serif") && !node.optString("font").contains("sans") -> Font.SERIF
                node.optBoolean("bold") -> Font.BOLD
                else -> Font.SYSTEM
            },
            align = when (node.optString("textAlign")) {
                "left", "start" -> Align.LEFT
                "right", "end" -> Align.RIGHT
                else -> Align.CENTER
            },
            outline = node.optDouble("stroke", 0.0) > 0,
            shadow = node.optDouble("shadow", 0.0) > 0,
        )
        fun candidate(side: Side): Candidate {
            val photo = photos.firstOrNull { it.optString("slot").equals(side.name, ignoreCase = true) }
                ?: photos[side.ordinal]
            fun reference(key: String) = photo.optString(key).takeIf {
                it.matches(StateCodec.ASSET_KEY) && asset(it).isFile
            }
            val width = photo.optDouble("width", 390.0).coerceAtLeast(1.0)
            val height = photo.optDouble("height", 415.0).coerceAtLeast(1.0)
            val rawX = photo.optDouble("x", 600.0)
            val rawY = photo.optDouble("y", 450.0)
            return Candidate(original = reference("asset"), cutout = reference("cutout"),
                x = ((rawX - photo.optDouble("slotHomeX", rawX) + photo.optDouble("cropX", 0.0)) / width)
                    .toFloat().coerceIn(-.48f, .48f),
                y = ((rawY - photo.optDouble("slotHomeY", rawY) + photo.optDouble("cropY", 0.0)) / height)
                    .toFloat().coerceIn(-.48f, .48f),
                zoom = (photo.optDouble("scale", 1.0) * photo.optDouble("cropZoom", 1.0)).toFloat().coerceIn(.5f, 4f),
                name = plates[side]?.let { style(it, 44f) } ?: Lettering())
        }
        val custom = labels.filter { label ->
            label !in plates.values && label.optString("text") !in listOf("", "A", "B", "VS")
        }.take(24).map { label ->
            TextLayer(style = style(label, 64f),
                x = (label.optDouble("x", 600.0).toFloat() / 1200f).coerceIn(.12f, .88f),
                y = (label.optDouble("y", 805.0).toFloat() / 900f).coerceIn(.06f, .94f))
        }
        return EditorState(a = candidate(Side.A), b = candidate(Side.B), text = custom)
    }

    fun save(state: EditorState) {
        val output = project.startWrite()
        try {
            output.write(StateCodec.encode(state).toByteArray(Charsets.UTF_8))
            project.finishWrite(output)
        } catch (failure: Exception) {
            project.failWrite(output)
            throw failure
        }
    }

    private fun asset(key: String): File {
        require(key.matches(StateCodec.ASSET_KEY))
        return File(assets, key)
    }

    fun discard(key: String?) {
        // Assets from earlier builds have no ownership prefix and may belong to archived projects.
        if (key != null && key.startsWith("sq-")) asset(key).delete()
    }

    fun import(uri: Uri): String {
        val key = "sq-${UUID.randomUUID()}"
        val destination = asset(key)
        try {
            requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                destination.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    var total = 0L
                    while (true) {
                        val length = input.read(buffer)
                        if (length < 0) break
                        total += length
                        require(total <= 80L * 1024 * 1024)
                        output.write(buffer, 0, length)
                    }
                    require(total > 0)
                }
            }
            return key
        } catch (failure: Throwable) {
            destination.delete()
            throw failure
        }
    }

    fun writeCutout(bitmap: Bitmap): String {
        val key = "sq-${UUID.randomUUID()}"
        try {
            asset(key).outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            return key
        } catch (failure: Throwable) {
            discard(key)
            throw failure
        }
    }

    fun load(key: String, maxEdge: Int): Bitmap? {
        val file = asset(key)
        if (!file.isFile) return null
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                val edge = maxOf(info.size.width, info.size.height)
                if (edge > maxEdge) {
                    val ratio = maxEdge.toFloat() / edge
                    decoder.setTargetSize(maxOf(1, (info.size.width * ratio).toInt()),
                        maxOf(1, (info.size.height * ratio).toInt()))
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val edge = maxOf(bounds.outWidth, bounds.outHeight)
        if (edge <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = 1
            while (edge / inSampleSize >= maxEdge * 2) inSampleSize *= 2
        }
        val decoded = BitmapFactory.decodeFile(file.path, options) ?: return null
        val exif = runCatching { ExifInterface(file) }.getOrNull()
        val matrix = Matrix().apply {
            if (exif?.isFlipped == true) postScale(-1f, 1f)
            postRotate((exif?.rotationDegrees ?: 0).toFloat())
            if (maxOf(decoded.width, decoded.height) > maxEdge) {
                val factor = maxEdge.toFloat() / maxOf(decoded.width, decoded.height)
                postScale(factor, factor)
            }
        }
        if (matrix.isIdentity) return decoded
        return Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            .also { if (it !== decoded) decoded.recycle() }
    }
}
