package com.awisogera.votingpostermaker

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.net.Uri
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class OfflinePosterTest {
    @Test
    fun localImportCutoutBackgroundAndExportInAirplaneMode() {
        runBlocking {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val context = instrumentation.targetContext
            assertEquals("Enable airplane mode before this scenario", 1,
                Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0))

            val original = File(context.cacheDir, "offline-test-portrait.jpg")
            instrumentation.context.assets.open("astronaut.jpg").use { input ->
                original.outputStream().use { input.copyTo(it) }
            }
            val store = ProjectStore(context)
            val renderer = PosterRenderer(context, store)
            val segmenter = BackgroundCutout(store, renderer)
            val exporter = PosterExport(context, renderer)

            for (mode in PosterMode.entries) {
                var document = templates(mode).first().create(mode)
                val originalKeys = mutableListOf<String>()
                try {
                    for (slot in document.layers.filter { it.slot != null }) {
                        val imported = store.import(Uri.fromFile(original))
                        originalKeys += imported
                        document = document.updateLayer(slot.id) { it.copy(asset = imported) }
                    }
                    for (slot in document.layers.filter { it.slot != null }) {
                        val others = document.layers.filter { it.id != slot.id }
                        val cutout = segmenter.create(requireNotNull(slot.asset))
                        originalKeys += cutout
                        val bitmap = requireNotNull(renderer.load(cutout, 360))
                        assertMask(bitmap)
                        val replacement = Backdrop(if (slot.slot == "B") 0xff551511 else 0xff184b86)
                        document = document.updateLayer(slot.id) { it.copy(cutout = cutout, backdrop = replacement) }
                        assertEquals(others, document.layers.filter { it.id != slot.id })
                        assertTrue(store.asset(requireNotNull(slot.asset)).isFile)
                    }
                    store.save(document)
                    val saved = requireNotNull(store.projects.first().find { it.id == document.id })
                    val reopened = store.read(saved)
                    assertEquals(document, reopened)
                    for (format in ExportFormat.entries) {
                        val file = exporter.render(reopened, 1280, format)
                        try {
                            val share = exporter.shareUri(file)
                            assertEquals(format.mime, context.contentResolver.getType(share))
                            if (format == ExportFormat.PDF) {
                                context.contentResolver.openFileDescriptor(share, "r")!!.use { descriptor ->
                                    android.graphics.pdf.PdfRenderer(descriptor).use { pdf ->
                                        assertEquals(1, pdf.pageCount)
                                        pdf.openPage(0).use { page ->
                                            assertTrue(page.width > 0 && page.height > 0)
                                        }
                                    }
                                }
                                continue
                            }
                            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            requireNotNull(context.contentResolver.openInputStream(share)).use {
                                BitmapFactory.decodeStream(it, null, bounds)
                            }
                            assertEquals(1280, bounds.outWidth)
                            assertEquals(960, bounds.outHeight)
                            assertEquals(format.mime, bounds.outMimeType)
                            if (Build.VERSION.SDK_INT >= 29) {
                                val gallery = exporter.saveToGallery(file, format)
                                try {
                                    assertEquals(format.mime, context.contentResolver.getType(gallery))
                                    requireNotNull(context.contentResolver.openInputStream(gallery)).use {
                                        assertTrue(it.read() >= 0)
                                    }
                                } finally {
                                    context.contentResolver.delete(gallery, null, null)
                                }
                            }
                        } finally {
                            file.delete()
                        }
                    }
                } finally {
                    PosterDatabase.get(context).posters().delete(document.id)
                    originalKeys.forEach { store.asset(it).delete() }
                }
            }
            original.delete()
        }
    }

    @Test
    fun deletingSavedDesignCleansOnlyUnreferencedImportedAssets() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = ProjectStore(context)
        val firstOnly = store.newAsset().apply { writeText("first-only") }
        val shared = store.newAsset().apply { writeText("shared") }
        val secondOnly = store.newAsset().apply { writeText("second-only") }
        val first = PosterDocument(
            PosterMode.SINGLE,
            layers = listOf(PosterLayer(kind = LayerKind.PHOTO, name = "First", asset = firstOnly.name, cutout = shared.name)),
        )
        val second = PosterDocument(
            PosterMode.SINGLE,
            background = Backdrop(image = shared.name),
            layers = listOf(PosterLayer(kind = LayerKind.PHOTO, name = "Second", asset = secondOnly.name)),
        )
        try {
            store.save(first)
            store.save(second)
            store.delete(first.id)
            assertFalse(firstOnly.exists())
            assertTrue(shared.exists())
            assertTrue(secondOnly.exists())
            store.delete(second.id)
            assertFalse(shared.exists())
            assertFalse(secondOnly.exists())
        } finally {
            runCatching { store.delete(first.id) }
            runCatching { store.delete(second.id) }
            firstOnly.delete()
            shared.delete()
            secondOnly.delete()
        }
    }

    @Test
    fun exportsMultilineUrduAndMixedText() {
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val store = ProjectStore(context)
            val export = PosterExport(context, PosterRenderer(context, store))
            val text = PosterLayer(
                kind = LayerKind.TEXT, name = "Urdu headline", width = 1080f, height = 350f,
                text = "اپنا ووٹ ضرور ڈالیں\nپاکستان · Vote 2026", fontSize = 85f,
            )
            val document = PosterDocument(PosterMode.SINGLE, background = Backdrop(), layers = listOf(text))
            val rendered = export.render(document, 1200, ExportFormat.PNG)
            try {
                val bitmap = requireNotNull(BitmapFactory.decodeFile(rendered.path))
                try {
                    val row = IntArray(bitmap.width)
                    var inkRows = 0
                    for (y in 0 until bitmap.height) {
                        bitmap.getPixels(row, 0, row.size, 0, y, row.size, 1)
                        if (row.count { it ushr 24 > 100 } > 10) inkRows++
                    }
                    assertTrue("Text has substantial ink in the export", inkRows > 60)
                    assertEquals(0, bitmap.getPixel(0, 0) ushr 24)
                } finally {
                    bitmap.recycle()
                }
                rendered.copyTo(File(context.cacheDir, "urdu-export.png"), overwrite = true)
            } finally {
                rendered.delete()
            }
        }
    }

    @Test
    fun exportsRtlTextWithAutoFitAndVerticalAlignment() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val exporter = PosterExport(context, PosterRenderer(context, ProjectStore(context)))
        val top = PosterLayer(
            kind = LayerKind.TEXT,
            name = "Top Urdu",
            x = 600f,
            y = 280f,
            width = 1000f,
            height = 180f,
            text = "اپنا ووٹ ضرور ڈالیں\\nپاکستان · Vote 2026",
            fontSize = 130f,
            textDirection = "rtl",
            verticalTextAlign = "top",
            autoFitText = true,
            color = 0xffffffff,
        )
        val bottom = PosterLayer(
            kind = LayerKind.TEXT,
            name = "Bottom Urdu",
            x = 600f,
            y = 650f,
            width = 1000f,
            height = 180f,
            text = "پاکستان زندہ باد",
            fontSize = 76f,
            textDirection = "rtl",
            verticalTextAlign = "bottom",
            color = 0xffffffff,
        )
        val file = exporter.render(
            PosterDocument(PosterMode.SINGLE, background = Backdrop(), layers = listOf(top, bottom)),
            1200,
            ExportFormat.PNG,
        )
        try {
            val bitmap = requireNotNull(BitmapFactory.decodeFile(file.path))
            try {
                fun inkBounds(layer: PosterLayer): Pair<Int, Int> {
                    var first = Int.MAX_VALUE
                    var last = Int.MIN_VALUE
                    val left = (layer.x - layer.width / 2).toInt().coerceAtLeast(0)
                    val right = (layer.x + layer.width / 2).toInt().coerceAtMost(bitmap.width)
                    val topEdge = (layer.y - layer.height / 2).toInt().coerceAtLeast(0)
                    val bottomEdge = (layer.y + layer.height / 2).toInt().coerceAtMost(bitmap.height)
                    for (y in topEdge until bottomEdge) for (x in left until right) {
                        if (bitmap.getPixel(x, y) ushr 24 > 24) {
                            first = minOf(first, y)
                            last = maxOf(last, y)
                        }
                    }
                    assertTrue("Text ink exists for " + layer.name, first != Int.MAX_VALUE)
                    return first to last
                }
                val topInk = inkBounds(top)
                val bottomInk = inkBounds(bottom)
                assertTrue("Top-aligned RTL text starts above its layer centre", topInk.first < top.y)
                assertTrue("Top-aligned text stays inside its box", topInk.second < top.y + top.height / 2f)
                assertTrue("Bottom-aligned RTL text extends into the lower half", bottomInk.second > bottom.y)
                assertTrue("Bottom-aligned text stays inside its box", bottomInk.second < bottom.y + bottom.height / 2f)
            } finally {
                bitmap.recycle()
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun textBackdropAndOutlineRenderWithoutFillingCanvas() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val renderer = PosterRenderer(context, ProjectStore(context))
        val export = PosterExport(context, renderer)
        val plate = 0xff101c46
        val outline = 0xfffb7185
        val layer = PosterLayer(
            kind = LayerKind.TEXT, name = "Headline", text = "Vote",
            backdrop = Backdrop(plate), stroke = 12f, strokeColor = outline,
        )
        val document = PosterDocument(PosterMode.SINGLE, background = Backdrop(), layers = listOf(layer))
        val file = export.render(document, 1200, ExportFormat.PNG)
        try {
            val bitmap = requireNotNull(BitmapFactory.decodeFile(file.path))
            try {
                assertEquals(0, bitmap.getPixel(0, 0))
                assertEquals(plate.toInt(), bitmap.getPixel(410, 360))
                assertTrue("Custom outline is present", (390..520).any { y ->
                    (480..720).any { x -> bitmap.getPixel(x, y) == outline.toInt() }
                })
            } finally {
                bitmap.recycle()
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun brushErasesAndRestoresOriginalPixelsWithFeathering() {
        val original = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        original.eraseColor(android.graphics.Color.RED)
        val edited = requireNotNull(original.copy(Bitmap.Config.ARGB_8888, true))
        try {
            val brush = MaskBrush(original, edited)
            brush.beginStroke()
            brush.dab(32.5f, 32.5f, 20f, .5f, restore = false)
            brush.finishStroke()
            assertEquals(0, edited.getPixel(32, 32) ushr 24)
            brush.undoStroke()
            assertEquals(android.graphics.Color.RED, edited.getPixel(32, 32))
            brush.redoStroke()
            assertEquals(0, edited.getPixel(32, 32) ushr 24)
            assertTrue(edited.getPixel(47, 32) ushr 24 in 1..254)
            assertEquals(android.graphics.Color.RED, edited.getPixel(0, 0))
            brush.dab(32.5f, 32.5f, 10f, .5f, restore = true)
            assertEquals(android.graphics.Color.RED, edited.getPixel(32, 32))
            assertEquals(android.graphics.Color.RED, original.getPixel(32, 32))
            brush.stroke(53.5f, 10.5f, 10.5f, 10.5f, 4f, 0f, restore = false)
            assertEquals(0, edited.getPixel(30, 10) ushr 24)
        } finally {
            original.recycle()
            edited.recycle()
        }
    }

    @Test
    fun exportsLayeredPortraitAt3840Pixels() {
        runBlocking {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val context = instrumentation.targetContext
            val store = ProjectStore(context)
            val source = store.newAsset()
            try {
                instrumentation.context.assets.open("astronaut.jpg").use { input ->
                    source.outputStream().use { input.copyTo(it) }
                }
                val document = templates(PosterMode.VOTING).first().create(PosterMode.VOTING)
                val layered = document.copy(layers = document.layers.map { it.copy(asset = source.name) })
                val exporter = PosterExport(context, PosterRenderer(context, store))
                val file = exporter.render(layered, 3840, ExportFormat.PNG)
                try {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.path, bounds)
                    assertEquals(3840, bounds.outWidth)
                    assertEquals(2880, bounds.outHeight)
                    assertEquals("image/png", bounds.outMimeType)
                } finally {
                    file.delete()
                }
            } finally {
                source.delete()
            }
        }
    }

    @Test
    fun deletingOneProjectDoesNotSweepUnrelatedOrSharedAssets() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = ProjectStore(context)
        val sharedAsset = store.newAsset().apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val transientAsset = store.newAsset().apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val first = PosterDocument(
            PosterMode.SINGLE,
            layers = listOf(PosterLayer(kind = LayerKind.PHOTO, name = "Shared photo", asset = sharedAsset.name)),
        )
        val second = first.copy(id = "shared-copy-${System.nanoTime()}", title = "Shared copy")
        try {
            store.save(first)
            store.save(second)
            store.delete(first.id)
            assertTrue("Asset shared by another project must remain", sharedAsset.exists())
            assertTrue("Unrelated temporary asset must remain", transientAsset.exists())

            store.delete(second.id)
            assertFalse("Asset can be removed after its final project is deleted", sharedAsset.exists())
            assertTrue("Deleting a project must not sweep unrelated temporary assets", transientAsset.exists())
        } finally {
            store.delete(first.id)
            store.delete(second.id)
            sharedAsset.delete()
            transientAsset.delete()
        }
    }

    @Test
    fun oversizedExportIsRejectedBeforeAllocatingTheOutputBitmap() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val exporter = PosterExport(context, PosterRenderer(context, ProjectStore(context)))
        val document = templates(PosterMode.SINGLE).first().create(PosterMode.SINGLE)
        val failure = runCatching { exporter.render(document, 8192, ExportFormat.PNG) }.exceptionOrNull()
        assertTrue("Unsafe output size must be rejected before allocation", failure is IllegalArgumentException)
        assertTrue(failure?.message.orEmpty().contains("20-megapixel"))
    }

    @Test
    fun squareCanvasExportDoesNotStretchCircularArtwork() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val renderer = PosterRenderer(context, ProjectStore(context))
        val exporter = PosterExport(context, renderer)
        val circle = PosterLayer(
            kind = LayerKind.SHAPE,
            name = "Circle",
            x = 600f,
            y = 450f,
            width = 300f,
            height = 300f,
            style = "Circle",
            color = 0xffff0000,
        )
        val document = PosterDocument(
            PosterMode.SINGLE,
            width = 1200,
            height = 1200,
            background = Backdrop(),
            layers = listOf(circle),
        )
        val file = exporter.render(document, 1200, ExportFormat.PNG)
        try {
            val bitmap = requireNotNull(BitmapFactory.decodeFile(file.path))
            try {
                assertEquals(1200, bitmap.width)
                assertEquals(1200, bitmap.height)
                assertEquals(android.graphics.Color.RED, bitmap.getPixel(600, 600))
                var minX = bitmap.width
                var maxX = -1
                var minY = bitmap.height
                var maxY = -1
                for (y in 0 until bitmap.height) {
                    for (x in 0 until bitmap.width) {
                        val pixel = bitmap.getPixel(x, y)
                        if (pixel ushr 24 > 220 && android.graphics.Color.red(pixel) > 220 &&
                            android.graphics.Color.green(pixel) < 40 && android.graphics.Color.blue(pixel) < 40
                        ) {
                            minX = minOf(minX, x); maxX = maxOf(maxX, x)
                            minY = minOf(minY, y); maxY = maxOf(maxY, y)
                        }
                    }
                }
                val shapeWidth = maxX - minX + 1
                val shapeHeight = maxY - minY + 1
                assertTrue("Circle width should remain about 300 px: $shapeWidth", shapeWidth in 298..302)
                assertTrue("Circle height should remain about 300 px: $shapeHeight", shapeHeight in 298..302)
            } finally {
                bitmap.recycle()
            }
        } finally {
            file.delete()
        }
    }

    private fun assertMask(bitmap: Bitmap) {
        try {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            assertTrue("The model removed visible background", pixels.count { it ushr 24 < 20 } > pixels.size / 20)
            assertTrue("The model retained visible foreground", pixels.count { it ushr 24 > 230 } > pixels.size / 20)
        } finally {
            bitmap.recycle()
        }
    }
}
