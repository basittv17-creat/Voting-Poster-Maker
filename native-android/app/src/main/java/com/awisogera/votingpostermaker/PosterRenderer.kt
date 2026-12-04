package com.awisogera.votingpostermaker

import android.content.Context
import android.graphics.*
import android.graphics.text.LineBreaker
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.util.LruCache
import androidx.exifinterface.media.ExifInterface
import kotlin.math.max
import kotlin.math.min

private val legacyFrameAssets = setOf("green_gold", "tagda_muqabla")

class PosterRenderer(private val context: Context, private val store: ProjectStore) {
    // Imported fonts are small, but a user can import many over a long editing session.
    // Keep only the most recently used faces instead of retaining them indefinitely.
    private val importedTypefaces = LruCache<String, Typeface>(24)

    fun load(key: String, maxEdge: Int): Bitmap? {
        val bundled = key.startsWith("frame:")
        val path = if (bundled) "frames/${key.removePrefix("frame:")}.png" else ""
        fun decode(options: BitmapFactory.Options) =
            if (bundled) context.assets.open(path).use { BitmapFactory.decodeStream(it, null, options) }
            else BitmapFactory.decodeFile(store.asset(key).path, options)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        decode(bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val safeMaxEdge = maxEdge.coerceAtLeast(1)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight).toLong() / sample > safeMaxEdge.toLong() &&
            sample < (1 shl 30)
        ) sample *= 2
        val bitmap = decode(BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        if (bundled) return bitmap
        val orientation = runCatching { ExifInterface(store.asset(key)).getAttributeInt(
            ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
        ) }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix()
        when (orientation) {
            2 -> matrix.setScale(-1f, 1f)
            3 -> matrix.setRotate(180f)
            4 -> matrix.setScale(1f, -1f)
            5 -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
            6 -> matrix.setRotate(90f)
            7 -> { matrix.setRotate(-90f); matrix.postScale(-1f, 1f) }
            8 -> matrix.setRotate(-90f)
        }
        if (matrix.isIdentity) return bitmap
        return try {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                .also { if (it !== bitmap) bitmap.recycle() }
        } catch (failure: Throwable) {
            if (!bitmap.isRecycled) bitmap.recycle()
            throw failure
        }
    }

    fun keys(document: PosterDocument): List<String> = buildList {
        document.background.image?.let(::add)
        document.layers.filter { it.visible }.forEach { layer ->
            (layer.cutout ?: layer.asset)?.let(::add)
            layer.backdrop.image?.let(::add)
            if (layer.kind == LayerKind.FRAME && layer.style in legacyFrameAssets) add("frame:${layer.style}")
        }
    }.distinct()

    fun drawBackdrop(canvas: Canvas, background: Backdrop, box: RectF, bitmaps: Map<String, Bitmap>) {
        backdrop(canvas, background, box, bitmaps)
    }

    fun draw(
        canvas: Canvas,
        document: PosterDocument,
        bitmaps: Map<String, Bitmap>,
        editing: Boolean,
        checkerboardLayer: String? = null,
        drawBackground: Boolean = true,
    ) {
        val outer = canvas.save()
        val area = RectF(0f, 0f, 1200f, 900f)
        canvas.clipRect(area)
        if (drawBackground) backdrop(canvas, document.background, area, bitmaps)
        document.layers.filter { it.visible }.forEach { layer ->
            val save = canvas.save()
            canvas.translate(layer.x, layer.y)
            canvas.rotate(layer.rotation)
            canvas.scale(layer.scale, layer.scale)
            val box = RectF(-layer.width / 2, -layer.height / 2, layer.width / 2, layer.height / 2)
            val contents = if (layer.opacity < 1f) canvas.saveLayerAlpha(null, (255 * layer.opacity).toInt()) else canvas.save()
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            when (layer.kind) {
                LayerKind.PHOTO -> {
                    val mask = photoMaskPath(layer.photoMask, box)
                    if (layer.shadow > 0) {
                        paint.color = 0x65000000
                        canvas.drawRoundRect(RectF(box).apply { offset(8f, 12f) }, 16f, 16f, paint)
                    }
                    val maskSave = canvas.save()
                    canvas.clipPath(mask)
                    if (editing && checkerboardLayer == layer.id) {
                        val cell = 32f
                        for (y in 0 until kotlin.math.ceil(box.height() / cell).toInt()) {
                            for (x in 0 until kotlin.math.ceil(box.width() / cell).toInt()) {
                                paint.color = if ((x + y) % 2 == 0) Color.LTGRAY else Color.GRAY
                                val left = box.left + x * cell
                                val top = box.top + y * cell
                                canvas.drawRect(left, top, minOf(box.right, left + cell), minOf(box.bottom, top + cell), paint)
                            }
                        }
                        paint.color = Color.WHITE
                    } else backdrop(canvas, layer.backdrop, box, bitmaps)
                    val bitmap = (layer.cutout ?: layer.asset)?.let { bitmaps[it] }
                    if (bitmap != null) {
                        val photo = canvas.save()
                        canvas.clipRect(box)
                        canvas.scale(if (layer.flipX) -1f else 1f, if (layer.flipY) -1f else 1f)
                        paint.color = Color.WHITE
                        paint.colorFilter = filter(layer)
                        cover(canvas, bitmap, box, paint, layer.cropZoom, contain = layer.cutout != null,
                            panX = layer.cropX, panY = layer.cropY)
                        paint.colorFilter = null
                        canvas.restoreToCount(photo)
                        if (layer.vignette) {
                            paint.shader = RadialGradient(0f, 0f, min(box.width(), box.height()) * .7f,
                                intArrayOf(0, 0, 0xa0000000.toInt()), floatArrayOf(0f, .4f, 1f), Shader.TileMode.CLAMP)
                            canvas.drawRect(box, paint)
                            paint.shader = null
                        }
                    } else if (editing) {
                        paint.color = 0x294abdfc
                        canvas.drawRoundRect(box, 24f, 24f, paint)
                        text(canvas, layer.copy(text = "Add ${layer.slot ?: "a"} photo", fontSize = 37f), box)
                    }
                    canvas.restoreToCount(maskSave)
                    if (layer.stroke > 0) canvas.drawPath(mask, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = layer.strokeColor.toInt(); style = Paint.Style.STROKE; strokeWidth = layer.stroke
                    })
                }
                LayerKind.TEXT -> {
                    textBackdrop(canvas, layer, box, bitmaps)
                    text(canvas, layer, box)
                }
                LayerKind.STICKER -> {
                    if (layer.style == "badge") drawBadgeSticker(canvas, layer, box)
                    else backdrop(canvas, layer.backdrop, box, bitmaps)
                    text(canvas, layer, box)
                }
                LayerKind.VS -> {
                    paint.shader = LinearGradient(box.left, box.top, box.right, box.bottom,
                        layer.accent.toInt(), layer.strokeColor.toInt(), Shader.TileMode.CLAMP)
                    canvas.drawRoundRect(box, 46f, 46f, paint)
                    outline(canvas, box, layer.accent.toInt(), 4f)
                    text(canvas, layer, box)
                }
                LayerKind.FRAME -> {
                    val frameBitmap = bitmaps["frame:${layer.style}"]
                    if (frameBitmap != null) canvas.drawBitmap(frameBitmap, null, box, paint)
                    else drawDecorativeFrame(canvas, layer.style, box)
                }
                LayerKind.SHAPE -> shape(canvas, layer, box, paint)
            }
            canvas.restoreToCount(contents)
            if (editing && layer.id == document.selectedId) {
                outline(canvas, box, 0xff64e5fb.toInt(), 5f)
                paint.color = 0xff64e5fb.toInt()
                for (x in listOf(box.left, box.right)) for (y in listOf(box.top, box.bottom)) {
                    canvas.drawCircle(x, y, 10f, paint)
                }
            }
            canvas.restoreToCount(save)
        }
        canvas.restoreToCount(outer)
    }

    private fun textBackdrop(canvas: Canvas, layer: PosterLayer, box: RectF, bitmaps: Map<String, Bitmap>) {
        val radius = layer.textBackgroundRadius.coerceIn(0f, min(box.width(), box.height()) / 2f)
        if (radius <= 0f) {
            backdrop(canvas, layer.backdrop, box, bitmaps)
            return
        }
        val save = canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(box, radius, radius, Path.Direction.CW) })
        backdrop(canvas, layer.backdrop, box, bitmaps)
        canvas.restoreToCount(save)
    }

    private fun text(canvas: Canvas, layer: PosterLayer, box: RectF) {
        val fontStyle = when {
            layer.bold && layer.italic -> Typeface.BOLD_ITALIC
            layer.bold -> Typeface.BOLD
            layer.italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        val font = layer.fontAsset?.let { key ->
            importedTypefaces.get(key) ?: runCatching { Typeface.createFromFile(store.asset(key)) }
                .getOrNull()?.also { importedTypefaces.put(key, it) }
        } ?: Typeface.create(layer.font, Typeface.NORMAL)
        val displayText = layer.displayText()
        val padding = layer.textPadding.coerceIn(0f, min(box.width(), box.height()) / 2f)
        val contentWidth = (box.width() - padding * 2f).toInt().coerceAtLeast(1)
        val contentHeight = (box.height() - padding * 2f).coerceAtLeast(1f)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(font, fontStyle)
            color = layer.color.toInt()
            isUnderlineText = layer.underline
            isStrikeThruText = layer.strikethrough
            letterSpacing = layer.letterSpacing.coerceIn(-0.2f, 0.5f)
        }
        val direction = when (layer.textDirection) {
            "ltr" -> TextDirectionHeuristics.LTR
            "rtl" -> TextDirectionHeuristics.RTL
            else -> TextDirectionHeuristics.FIRSTSTRONG_LTR
        }
        val alignment = when (layer.textAlign) {
            "start" -> Layout.Alignment.ALIGN_NORMAL
            "end" -> Layout.Alignment.ALIGN_OPPOSITE
            else -> Layout.Alignment.ALIGN_CENTER
        }
        fun buildLayout(size: Float): StaticLayout {
            paint.textSize = size
            val builder = StaticLayout.Builder.obtain(displayText, 0, displayText.length, paint, contentWidth)
                .setAlignment(alignment)
                .setTextDirection(direction)
                .setLineSpacing(0f, layer.lineSpacing.coerceIn(0.5f, 3f))
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
                .setIncludePad(true)
            // LineBreaker constants are available from API 29. Earlier Android versions
            // retain StaticLayout's compatible default break strategy.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setBreakStrategy(LineBreaker.BREAK_STRATEGY_HIGH_QUALITY)
            }
            if (Build.VERSION.SDK_INT >= 28) builder.setUseLineSpacingFromFallbacks(true)
            return builder.build()
        }

        val baseSize = layer.fontSize.coerceIn(8f, 320f)
        var layout = buildLayout(baseSize)
        if (layer.autoFitText && displayText.isNotBlank() && layout.height > contentHeight) {
            // Search down to a genuinely fitting size. Starting at 8sp could leave long
            // Urdu/Arabic text overflowing short boxes on devices with taller fallback fonts.
            var low = 1f
            var high = baseSize
            repeat(18) {
                val middle = (low + high) / 2f
                if (buildLayout(middle).height <= contentHeight) low = middle else high = middle
            }
            layout = buildLayout(low)
        }

        val top = when (layer.verticalTextAlign) {
            "top" -> box.top + padding
            "bottom" -> box.bottom - padding - layout.height
            else -> box.top + padding + (contentHeight - layout.height) / 2f
        }
        val save = canvas.save()
        canvas.clipRect(box)
        canvas.translate(box.left + padding, top)
        if (layer.extrusion > 0f) {
            paint.color = layer.extrusionColor.toInt()
            for (depth in layer.extrusion.coerceIn(0f, 24f).toInt() downTo 1) {
                canvas.save()
                canvas.translate(depth.toFloat(), depth.toFloat())
                layout.draw(canvas)
                canvas.restore()
            }
            paint.color = layer.color.toInt()
        }
        if (layer.outerStroke > 0f) {
            paint.style = Paint.Style.STROKE
            paint.strokeJoin = Paint.Join.ROUND
            paint.strokeWidth = (layer.stroke + layer.outerStroke) * 2f
            paint.color = layer.outerStrokeColor.toInt()
            layout.draw(canvas)
            paint.style = Paint.Style.FILL
            paint.color = layer.color.toInt()
        }
        if (layer.stroke > 0) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = layer.stroke * 2
            paint.color = layer.strokeColor.toInt()
            layout.draw(canvas)
            paint.style = Paint.Style.FILL
            paint.color = layer.color.toInt()
        }
        if (layer.shadow > 0) {
            paint.setShadowLayer(layer.shadow, layer.shadowOffsetX, layer.shadowOffsetY,
                (layer.shadowColor ?: layer.strokeColor).toInt())
        }
        if (layer.accent != 0L && layer.kind in listOf(LayerKind.TEXT, LayerKind.STICKER)) {
            paint.shader = LinearGradient(0f, 0f, 0f, layout.height.toFloat().coerceAtLeast(1f),
                layer.color.toInt(), layer.accent.toInt(), Shader.TileMode.CLAMP)
        }
        layout.draw(canvas)
        paint.clearShadowLayer()
        paint.shader = null
        canvas.restoreToCount(save)
    }

    private fun drawBadgeSticker(canvas: Canvas, layer: PosterLayer, box: RectF) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(
            box.left, box.top, box.right, box.bottom,
            layer.backdrop.top.toInt(), layer.backdrop.bottom.toInt(), Shader.TileMode.CLAMP,
        )
        val radius = (box.height() * .28f).coerceAtLeast(18f)
        canvas.drawRoundRect(box, radius, radius, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5f
        paint.color = layer.strokeColor.toInt()
        canvas.drawRoundRect(RectF(box).apply { inset(7f, 7f) }, radius * .82f, radius * .82f, paint)
        paint.style = Paint.Style.FILL
        paint.color = layer.accent.toInt()
        canvas.drawCircle(box.left + 26f, box.centerY(), 7f, paint)
        canvas.drawCircle(box.right - 26f, box.centerY(), 7f, paint)
    }

    private fun drawDecorativeFrame(canvas: Canvas, style: String, box: RectF) {
        when (style) {
            "tagda_royal_clash" -> {
                drawTagdaFrame(canvas, box, neon = false)
                return
            }
            "tagda_neon_battle" -> {
                drawTagdaFrame(canvas, box, neon = true)
                return
            }
        }
        val preset = decorativeFramePresets.firstOrNull { it.style == style } ?: return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val outer = RectF(box).apply { inset(18f, 18f) }
        paint.shader = LinearGradient(
            outer.left, outer.top, outer.right, outer.bottom,
            preset.primary.toInt(), preset.secondary.toInt(), Shader.TileMode.CLAMP,
        )
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 14f
        canvas.drawRoundRect(outer, 34f, 34f, paint)
        paint.shader = null
        paint.color = preset.secondary.toInt()
        paint.strokeWidth = 5f
        canvas.drawRoundRect(RectF(box).apply { inset(43f, 43f) }, 24f, 24f, paint)
        paint.style = Paint.Style.FILL
        val cornerX = listOf(outer.left + 34f, outer.right - 34f)
        val cornerY = listOf(outer.top + 34f, outer.bottom - 34f)
        cornerX.forEach { x ->
            cornerY.forEach { y ->
                paint.color = preset.primary.toInt()
                canvas.drawCircle(x, y, 19f, paint)
                paint.color = preset.secondary.toInt()
                canvas.drawCircle(x, y, 9f, paint)
            }
        }
        paint.color = preset.primary.toInt()
        canvas.drawRoundRect(RectF(-118f, outer.top - 4f, 118f, outer.top + 15f), 10f, 10f, paint)
        canvas.drawRoundRect(RectF(-118f, outer.bottom - 15f, 118f, outer.bottom + 4f), 10f, 10f, paint)
    }

    /** Two dedicated Tagda Muqabla vector frames. The portraits stay editable underneath. */
    private fun drawTagdaFrame(canvas: Canvas, box: RectF, neon: Boolean) {
        val width = box.width()
        val height = box.height()
        val left = box.left
        val top = box.top
        val gold = 0xffffd45f.toInt()
        val paleGold = 0xfffff0b8.toInt()
        val dark = 0xff160d20.toInt()
        val red = if (neon) 0xffc12887.toInt() else 0xffc9233c.toInt()
        val blue = if (neon) 0xff008c83.toInt() else 0xff175bc5.toInt()
        val cyan = if (neon) 0xff55eaff.toInt() else gold
        val violet = if (neon) 0xffa155ff.toInt() else 0xffa65b10.toInt()
        val metalColors = if (neon) {
            intArrayOf(0xff172450.toInt(), 0xff40cfff.toInt(), 0xfff0faff.toInt(), 0xffa155ff.toInt())
        } else {
            intArrayOf(0xff392000.toInt(), gold, paleGold, 0xffa65b10.toInt())
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND }
        fun path(points: List<Pair<Float, Float>>): Path = Path().apply {
            points.forEachIndexed { index, point ->
                if (index == 0) moveTo(point.first, point.second)
                else lineTo(point.first, point.second)
            }
            close()
        }
        fun cutRect(rect: RectF, cut: Float): Path = path(listOf(
            rect.left + cut to rect.top,
            rect.right - cut to rect.top,
            rect.right to rect.top + cut,
            rect.right to rect.bottom - cut,
            rect.right - cut to rect.bottom,
            rect.left + cut to rect.bottom,
            rect.left to rect.bottom - cut,
            rect.left to rect.top + cut,
        ))
        fun drawSpark(x: Float, y: Float, radius: Float, color: Int) {
            val spark = path(listOf(
                x to y - radius, x + radius * .18f to y - radius * .18f,
                x + radius to y, x + radius * .18f to y + radius * .18f,
                x to y + radius, x - radius * .18f to y + radius * .18f,
                x - radius to y, x - radius * .18f to y - radius * .18f,
            ))
            paint.style = Paint.Style.FILL
            paint.shader = null
            paint.color = color
            paint.setShadowLayer(radius * 1.4f, 0f, 0f, color)
            canvas.drawPath(spark, paint)
            paint.clearShadowLayer()
        }
        fun drawMedallion(x: Float, y: Float, label: String, accent: Int) {
            paint.shader = RadialGradient(x - 12f, y - 14f, 82f,
                intArrayOf(0xff46516a.toInt(), accent, dark), null, Shader.TileMode.CLAMP)
            paint.style = Paint.Style.FILL
            canvas.drawCircle(x, y, 72f, paint)
            paint.shader = null
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 11f
            paint.color = gold
            canvas.drawCircle(x, y, 72f, paint)
            paint.strokeWidth = 3f
            paint.color = paleGold
            canvas.drawCircle(x, y, 58f, paint)
            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textAlign = Paint.Align.CENTER
                textSize = 67f
                typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
                setShadowLayer(4f, 1f, 2f, Color.BLACK)
            }
            canvas.drawText(label, x, y + 23f, labelPaint)
            labelPaint.clearShadowLayer()
        }

        val outer = RectF(box).apply { inset(width * .018f, height * .022f) }
        paint.shader = LinearGradient(outer.left, outer.top, outer.right, outer.bottom,
            metalColors, null, Shader.TileMode.CLAMP)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = if (neon) 19f else 17f
        paint.setShadowLayer(if (neon) 24f else 16f, 0f, 0f, cyan)
        canvas.drawRoundRect(outer, 36f, 36f, paint)
        paint.clearShadowLayer()
        paint.shader = null
        paint.strokeWidth = 5f
        paint.color = dark
        canvas.drawRoundRect(RectF(box).apply { inset(width * .047f, height * .052f) }, 25f, 25f, paint)

        val panelTop = top + height * .075f
        val panelBottom = top + height * .815f
        val panels = listOf(
            RectF(left + width * .058f, panelTop, left + width * .475f, panelBottom),
            RectF(left + width * .525f, panelTop, left + width * .942f, panelBottom),
        )
        panels.forEachIndexed { index, panel ->
            val accent = if (index == 0) red else blue
            val outline = cutRect(panel, 36f)
            paint.shader = LinearGradient(panel.left, panel.top, panel.right, panel.bottom,
                intArrayOf(accent, dark, if (neon) cyan else gold), null, Shader.TileMode.CLAMP)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = if (neon) 24f else 20f
            paint.setShadowLayer(if (neon) 22f else 12f, 0f, 0f, accent)
            canvas.drawPath(outline, paint)
            paint.clearShadowLayer()
            paint.shader = null
            paint.strokeWidth = 5f
            paint.color = if (neon) cyan else paleGold
            canvas.drawPath(outline, paint)
            val inner = RectF(panel).apply { inset(20f, 20f) }
            paint.color = accent
            paint.strokeWidth = 3f
            canvas.drawRoundRect(inner, 18f, 18f, paint)
            paint.style = Paint.Style.FILL
            paint.color = accent
            val ribbon = path(listOf(
                panel.left + 18f to panel.top + 30f,
                panel.left + width * .13f to panel.top + 30f,
                panel.left + width * .16f to panel.top + 52f,
                panel.left + 18f to panel.top + 52f,
            ))
            canvas.drawPath(ribbon, paint)
            drawSpark(panel.left + 24f, panel.top + 23f, 13f, cyan)
            drawSpark(panel.right - 24f, panel.bottom - 24f, 13f, gold)
        }

        // Center divider and the VS shield between the two portrait slots.
        paint.shader = LinearGradient(0f, panelTop, 0f, panelBottom,
            intArrayOf(violet, cyan, violet), null, Shader.TileMode.CLAMP)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 10f
        canvas.drawLine(box.centerX(), panelTop + 20f, box.centerX(), panelBottom - 20f, paint)
        paint.shader = null
        val cx = box.centerX()
        val cy = top + height * .43f
        val shield = path(listOf(
            cx to cy - 74f, cx + 52f to cy - 43f, cx + 43f to cy + 37f,
            cx to cy + 75f, cx - 43f to cy + 37f, cx - 52f to cy - 43f,
        ))
        paint.shader = LinearGradient(cx - 50f, cy - 70f, cx + 50f, cy + 70f,
            metalColors, null, Shader.TileMode.CLAMP)
        paint.style = Paint.Style.FILL
        canvas.drawPath(shield, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 6f
        paint.color = dark
        canvas.drawPath(shield, paint)
        val vsPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = dark
            textAlign = Paint.Align.CENTER
            textSize = 48f
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        }
        canvas.drawText("VS", cx, cy + 17f, vsPaint)

        // Bottom nameplate, flanked by A/B medallions and a small crown/lightning motif.
        val plate = path(listOf(
            left + width * .27f to top + height * .795f,
            left + width * .73f to top + height * .795f,
            left + width * .80f to top + height * .865f,
            left + width * .73f to top + height * .965f,
            left + width * .27f to top + height * .965f,
            left + width * .20f to top + height * .865f,
        ))
        paint.shader = LinearGradient(0f, top + height * .80f, 0f, top + height * .97f,
            intArrayOf(dark, violet, dark), null, Shader.TileMode.CLAMP)
        paint.style = Paint.Style.FILL
        canvas.drawPath(plate, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 10f
        paint.color = cyan
        canvas.drawPath(plate, paint)
        paint.strokeWidth = 3f
        paint.color = paleGold
        canvas.drawPath(plate, paint)
        drawMedallion(left + width * .17f, top + height * .885f, "A", red)
        drawMedallion(left + width * .83f, top + height * .885f, "B", blue)

        val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            color = Color.WHITE
            setShadowLayer(5f, 0f, 2f, Color.BLACK)
        }
        title.textSize = 44f
        title.style = Paint.Style.STROKE
        title.strokeWidth = 8f
        title.color = dark
        canvas.drawText("TAGDA", cx, top + height * .865f, title)
        title.style = Paint.Style.FILL
        title.color = if (neon) cyan else paleGold
        canvas.drawText("TAGDA", cx, top + height * .865f, title)
        title.textSize = 26f
        title.style = Paint.Style.STROKE
        title.strokeWidth = 5f
        title.color = dark
        canvas.drawText("MUQABLA", cx, top + height * .932f, title)
        title.style = Paint.Style.FILL
        title.color = Color.WHITE
        canvas.drawText("MUQABLA", cx, top + height * .932f, title)
        title.clearShadowLayer()

        val topLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            textSize = 25f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            color = cyan
        }
        canvas.drawText(if (neon) "NEON BATTLE" else "ROYAL CLASH",
            cx, top + height * .045f, topLabel)
        drawSpark(left + width * .045f, top + height * .035f, 15f, cyan)
        drawSpark(left + width * .955f, top + height * .035f, 15f, gold)
        drawSpark(left + width * .045f, top + height * .965f, 15f, gold)
        drawSpark(left + width * .955f, top + height * .965f, 15f, cyan)
    }

    private fun filter(layer: PosterLayer): ColorMatrixColorFilter {
        val matrix = ColorMatrix().apply { setSaturation(layer.saturation) }
        val c = layer.contrast
        val offset = (1f - c) * 128f + layer.brightness
        matrix.postConcat(ColorMatrix(floatArrayOf(
            c, 0f, 0f, 0f, offset + layer.warmth,
            0f, c, 0f, 0f, offset,
            0f, 0f, c, 0f, offset - layer.warmth,
            0f, 0f, 0f, 1f, 0f,
        )))
        return ColorMatrixColorFilter(matrix)
    }

    private fun backdrop(canvas: Canvas, background: Backdrop, box: RectF, bitmaps: Map<String, Bitmap>) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (background.top != background.bottom || background.middle != null) {
            val colors = if (background.middle == null) intArrayOf(background.top.toInt(), background.bottom.toInt())
                else intArrayOf(background.top.toInt(), background.middle.toInt(), background.bottom.toInt())
            val radians = Math.toRadians(background.angle.toDouble())
            val dx = kotlin.math.cos(radians).toFloat()
            val dy = kotlin.math.sin(radians).toFloat()
            val reach = (kotlin.math.abs(dx) * box.width() + kotlin.math.abs(dy) * box.height()) / 2f
            paint.shader = if (background.radial) RadialGradient(box.centerX(), box.centerY(),
                (kotlin.math.hypot(box.width(), box.height()) / 2f).coerceAtLeast(1f), colors, null, Shader.TileMode.CLAMP)
            else LinearGradient(box.centerX() - dx * reach, box.centerY() - dy * reach,
                box.centerX() + dx * reach, box.centerY() + dy * reach, colors, null, Shader.TileMode.CLAMP)
        } else paint.color = background.top.toInt()
        canvas.drawRect(box, paint)
        paint.shader = null
        paint.color = Color.WHITE
        background.image?.let { bitmaps[it] }?.let { cover(canvas, it, box, paint) }
    }

    private fun cover(canvas: Canvas, bitmap: Bitmap, box: RectF, paint: Paint, zoom: Float = 1f,
        contain: Boolean = false, panX: Float = 0f, panY: Float = 0f,
    ) {
        val x = box.width() / bitmap.width
        val y = box.height() / bitmap.height
        val scale = (if (contain) min(x, y) else max(x, y)) * zoom
        val w = bitmap.width * scale / 2
        val h = bitmap.height * scale / 2
        val save = canvas.save()
        canvas.clipRect(box)
        val centerX = box.centerX() + panX * (w - box.width() / 2).coerceAtLeast(0f)
        val centerY = box.centerY() + panY * (h - box.height() / 2).coerceAtLeast(0f)
        canvas.drawBitmap(bitmap, null, RectF(centerX - w, centerY - h, centerX + w, centerY + h), paint)
        canvas.restoreToCount(save)
    }

    private fun outline(canvas: Canvas, box: RectF, color: Int, width: Float) {
        canvas.drawRect(box, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; strokeWidth = width; style = Paint.Style.STROKE
        })
    }

    private fun photoMaskPath(style: String, box: RectF): Path = Path().apply {
        when (style) {
            "Oval" -> addOval(box, Path.Direction.CW)
            "Rounded" -> addRoundRect(box, min(box.width(), box.height()) * .15f, min(box.width(), box.height()) * .15f, Path.Direction.CW)
            "Shield" -> { moveTo(box.left, box.top); lineTo(box.right, box.top); lineTo(box.right, box.centerY());
                quadTo(box.right, box.bottom * .65f, box.centerX(), box.bottom)
                quadTo(box.left, box.bottom * .65f, box.left, box.centerY()); close() }
            "Heart" -> { moveTo(box.centerX(), box.bottom); cubicTo(box.left, box.centerY(), box.left, box.top, box.centerX(), box.top + box.height() * .25f);
                cubicTo(box.right, box.top, box.right, box.centerY(), box.centerX(), box.bottom); close() }
            else -> addRect(box, Path.Direction.CW)
        }
    }

    private fun shape(canvas: Canvas, layer: PosterLayer, box: RectF, paint: Paint) {
        if (layer.style == "Freehand") {
            for (stroke in layer.drawing) {
                val points = stroke.points
                if (points.isEmpty()) continue
                paint.color = stroke.color.toInt()
                paint.strokeWidth = stroke.width
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeJoin = Paint.Join.ROUND
                if (points.size == 1) {
                    paint.style = Paint.Style.FILL
                    canvas.drawCircle(points.first().x, points.first().y, stroke.width / 2f, paint)
                } else {
                    paint.style = Paint.Style.STROKE
                    canvas.drawPath(Path().apply {
                        moveTo(points.first().x, points.first().y)
                        points.drop(1).forEach { lineTo(it.x, it.y) }
                    }, paint)
                }
            }
            return
        }
        fun draw() = when (layer.style) {
            "Circle" -> canvas.drawOval(box, paint)
            "Rounded" -> canvas.drawRoundRect(box, 42f, 42f, paint)
            "Line" -> canvas.drawRect(box.left, -4f, box.right, 4f, paint)
            "Triangle", "Star", "Hexagon" -> {
                val points = when (layer.style) { "Triangle" -> 3; "Star" -> 10; else -> 6 }
                val path = Path()
                repeat(points) { index ->
                    val angle = 2 * Math.PI * index / points - Math.PI / 2
                    val inset = if (layer.style == "Star" && index % 2 != 0) .44f else 1f
                    val x = kotlin.math.cos(angle).toFloat() * box.width() / 2 * inset
                    val y = kotlin.math.sin(angle).toFloat() * box.height() / 2 * inset
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                canvas.drawPath(path, paint)
            }
            else -> canvas.drawRect(box, paint)
        }
        paint.color = layer.color.toInt()
        draw()
        if (layer.stroke > 0) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = layer.stroke
            paint.color = layer.strokeColor.toInt()
            draw()
        }
    }
}
