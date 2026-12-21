package com.awisogera.votingpostermaker

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal data class Captions(val headings: List<String>, val a: String, val b: String) {
    operator fun get(side: Side) = if (side == Side.A) a else b
}

internal class PosterRenderer(assets: AssetManager? = null) {
    private val nastaliq = assets?.let {
        runCatching { Typeface.createFromAsset(it, "fonts/NotoNastaliqUrdu.ttf") }.getOrNull()
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path()
    private val box = RectF()
    private val lettering = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val fonts = arrayOf(Typeface.DEFAULT, Typeface.SERIF, Typeface.DEFAULT_BOLD,
        Typeface.create("sans-serif-condensed", Typeface.BOLD))

    fun draw(canvas: Canvas, width: Float, height: Float, state: EditorState, photos: Map<String, Bitmap>,
        captions: Captions, editor: Boolean, backdrop: Bitmap? = null) {
        if (width <= 0 || height <= 0) return
        val template = Templates[state.template]
        val save = canvas.save()
        canvas.scale(width / PosterDimensions.ART_UNITS, height / PosterDimensions.ART_UNITS)
        canvas.clipRect(0f, 0f, 1000f, 1000f)

        for (item in state.layers()) {
            if (item.optBoolean("hidden") || item.optBoolean("deleted")) continue
            val src=item.getString("source")
            val side=if(src.endsWith(" B")) Side.B else Side.A
            val opacity=item.optInt("alpha",255).coerceIn(0,255)
            val mark=if(opacity==255) canvas.save() else canvas.saveLayerAlpha(null,opacity)
            canvas.translate(item.optInt("dx").toFloat(),item.optInt("dy").toFloat())
            when(src) {
                "Background" -> if(backdrop==null) drawBackdrop(canvas,template,captions) else {
                    fill(Color.WHITE)
                    canvas.drawBitmap(backdrop,null,RectF(0f,0f,1000f,1000f),paint)
                }
                "VS" -> versus(canvas,template)
                "Name A","Name B" -> drawPlate(canvas,template,side,state[side].name,captions[side])
                "Frame A","Frame B","Photo A","Photo B" -> drawSlot(canvas,template,side,state[side],state[side].visible?.let(photos::get),editor,src.startsWith("Frame"))
                "Logo" -> photos[item.optString("logo")]?.let { image ->
                    canvas.translate(500f,500f)
                    canvas.rotate(item.optInt("angle").toFloat())
                    if(item.optBoolean("flip")) canvas.scale(-1f,1f)
                    val w=item.optInt("size",220)/2f
                    val h=w*image.height/image.width
                    val rect=RectF(-w,-h,w,h)
                    val p=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    if(item.optBoolean("shadow")) p.setShadowLayer(12f,6f,8f,Color.BLACK)
                    if(item.optBoolean("glow")) p.setShadowLayer(18f,0f,0f,Color.WHITE)
                    val f=item.optInt("crop").coerceIn(0,45)
                    val x=image.width*f/100
                    val y=image.height*f/100
                    canvas.drawBitmap(image,android.graphics.Rect(x,y,image.width-x,image.height-y),rect,p)
                    if(item.optBoolean("border")){
                        p.style=Paint.Style.STROKE
                        p.strokeWidth=5f
                        p.color=Color.WHITE
                        canvas.drawRect(rect,p)
                    }
                }
                else -> state.text.find { it.id==src }?.let { text(canvas,it.style,textBox(it),Color.WHITE,54f,3) }
            }
            canvas.restoreToCount(mark)
        }
        canvas.restoreToCount(save)
    }

    fun draw(canvas: Canvas, size: Float, state: EditorState, photos: Map<String, Bitmap>,
        captions: Captions, editor: Boolean, backdrop: Bitmap? = null) =
        draw(canvas, size, size, state, photos, captions, editor, backdrop)

    fun backdrop(template: Template, captions: Captions, size: Int): Bitmap =
        backdrop(template, captions, size, size)

    fun backdrop(template: Template, captions: Captions, width: Int, height: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            val canvas = Canvas(it)
            canvas.scale(width / PosterDimensions.ART_UNITS, height / PosterDimensions.ART_UNITS)
            drawBackdrop(canvas, template, captions)
        }

    private fun drawBackdrop(canvas: Canvas, template: Template, captions: Captions) {
        background(canvas, template)
        heading(canvas, template)
    }

    private fun background(c: Canvas, t: Template) {
        val light = t.light
        val base = if (light) 0xfff9f5ed.toInt() else 0xff090b20.toInt()
        // The previous frame may leave this shared paint in STROKE mode or with
        // translucent alpha. Start every poster with a fully opaque fill.
        fill(base)
        paint.shader = LinearGradient(0f, 0f, 1000f, 1000f, base,
            mix(base, t.left, if (light) .11f else .22f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, 1000f, 1000f, paint)
        paint.shader = null
        if (!light) {
            glow(c, 90f, 355f, 700f, t.left, .96f)
            glow(c, 963f, 477f, 730f, t.right, .90f)
        }
        val line = alpha(t.accent, if (light) 83 else 125)
        when (t.family) {
            Family.BATTLE -> {
                for (n in 0..12) {
                    val x = n * 91f - 94
                    line(c, 485f, 185f, x, -8f, alpha(t.left, 125), 12f - n % 6)
                    line(c, 548f, 759f, 1110f, x, alpha(t.right, 160), 9f - n % 6)
                }
                bolt(c, 462f, 248f, 588f, 803f, t.accent, t.edition)
                bolt(c, 134f, 38f, -50f, 735f, t.left, t.edition + 2)
                bolt(c, 934f, 193f, 1040f, 923f, t.right, t.edition + 1)
            }
            Family.LAUREL -> {
                repeat(4) { n -> border(c, 17f + n * 8f, 48f, line, if (n == 0) 5f else 1f) }
                laurel(c, 500f, 985f, 150f, 178f, t.accent)
            }
            Family.ROYAL -> {
                for (n in 0..10) {
                    val x = n * 126f - 165f
                    ellipse(c, RectF(x, -180f, x + 280f, 410f), line, 2f)
                }
                diamond(c, 500f, 939f, 78f, 38f, t.accent)
                border(c, 25f, 5f, line, 5f)
            }
            Family.STUDIO -> {
                polygon(c, mix(Color.WHITE, t.right, .15f), 505f, 0f, 1000f, 0f,
                    1000f, 1000f, 347f + t.edition * 34, 1000f)
                for (n in 0..7) line(c, 790f, 74f + n * 15, 960f, 74f + n * 15, line, 2f)
                border(c, 25f, 4f, line, 2f)
                line(c, 62f, 920f, 938f, 920f, line, 2f)
            }
            Family.SPLIT -> {
                polygon(c, alpha(t.right, 175), 620f - 25 * t.edition, 0f, 1000f, 0f,
                    1000f, 1000f, 400f + t.edition * 12, 1000f)
                for (n in -2..2) line(c, 618f - 25 * t.edition + n * 18, 0f,
                    400f + t.edition * 12 + n * 18, 1000f, alpha(t.accent, 75 - 19 * kotlin.math.abs(n)), 12f)
            }
            Family.MEDALS -> {
                repeat(6) { n -> ellipse(c, RectF(500f - n * 115, -40f - n * 31,
                    500f + n * 115, 250f + n * 31), line, if (n % 2 == 0) 4f else 1f) }
                fill(t.accent)
                c.drawCircle(500f, 943f, 28f, paint)
                fill(mix(t.accent, t.left, .5f))
                c.drawCircle(500f, 943f, 20f, paint)
            }
            Family.CIVIC -> {
                repeat(8) { n ->
                    val x = n * 164f - 150f
                    polygon(c, if (n % 2 == 0) alpha(t.left, 165) else alpha(t.right, 170),
                        x, 0f, x + 62, 0f, x + 313, 1000f, x + 235, 1000f)
                }
                for (n in 0..6) star(c, 300f + n * 66, 938f, if (n == 3) 20f else 11f, t.accent)
            }
            Family.MOSAIC -> repeat(12) { n ->
                val x = ((n * 241 + t.edition * 71) % 1230 - 110).toFloat()
                val y = ((n * 193 + t.edition * 53) % 1100 - 50).toFloat()
                polygon(c, alpha(if (n % 2 == 0) t.left else t.right, 100),
                    x, y, x + 285, y + 58, x + 60, y + 231)
                line(c, x, y, x + 285, y + 58, line, 2f)
            }
            Family.NEON -> {
                repeat(6) { n -> border(c, 22f + n * 8f, 58f, alpha(t.accent, 150 - n * 22), 2f) }
                for (n in 0..12) {
                    val x = n * 94f
                    line(c, 500f, 790f, x, 1000f, line, 2f)
                    line(c, 0f, 861f + n * (7f + n), 1000f, 861f + n * (7f + n), line, 2f)
                }
            }
            Family.EDITORIAL -> {
                val column = 111f + t.edition * 12f
                for (n in 1..7) line(c, n * column, 35f, n * column, 965f, alpha(t.accent, 23), 1f)
                for (y in listOf(45f, 52f, 250f, 904f, 959f, 966f)) line(c, 49f, y, 951f, y, line, 2f)
                diamond(c, 500f, 930f, 31f, 13f, t.accent)
            }
            Family.SIGNATURE -> {
                // Blue-to-violet energy rays radiate behind the two portrait windows.
                for (n in 0..18) {
                    val x = n * 56f - 4f
                    val hue = if (x < 500f) t.left else t.right
                    line(c, 500f, 166f, x, 1000f, alpha(hue, 48 + n % 4 * 15), 3f)
                }
                // Gold flourishes frame the sides without covering either photo window.
                polygon(c, alpha(t.accent, 220), 0f, 250f, 55f, 260f, 150f, 326f, 0f, 300f)
                polygon(c, alpha(t.accent, 220), 1000f, 250f, 945f, 260f, 850f, 326f, 1000f, 300f)
                polygon(c, alpha(t.accent, 175), 0f, 884f, 175f, 1000f, 0f, 1000f)
                polygon(c, alpha(t.accent, 175), 1000f, 884f, 825f, 1000f, 1000f, 1000f)
                for (n in 0..12) {
                    val y = 265f + n * 48f
                    star(c, 32f + n % 3 * 8f, y, 5f + n % 3 * 2f, alpha(t.accent, 150))
                    star(c, 968f - n % 3 * 8f, y, 5f + n % 3 * 2f, alpha(t.accent, 150))
                }
                border(c, 18f, 34f, alpha(t.accent, 150), 2.5f)
                line(c, 70f, 966f, 930f, 966f, alpha(t.accent, 190), 4f)
            }
        }
        if (!light) {
            for (n in 0..29) {
                val x = ((n * 191 + t.edition * 73) % 944 + 29).toFloat()
                val y = ((n * 137 + t.edition * 31) % 923 + 34).toFloat()
                fill(alpha(t.accent, 75 + n % 4 * 38))
                c.drawCircle(x, y, 2f + n % 4, paint)
            }
        }
    }

    private fun heading(c: Canvas, t: Template) {
        if (t.family == Family.SIGNATURE) {
            signatureHeading(c, t)
            return
        }
        val ink = if (t.light) t.accent else mix(t.accent, Color.WHITE, .48f)
        if (t.family in listOf(Family.BATTLE, Family.LAUREL, Family.ROYAL)) {
            laurel(c, 500f, 220f, 337f, 143f, t.accent)
        }
        if (t.family == Family.ROYAL || t.family == Family.MEDALS) {
            polygon(c, t.accent, 466f, 66f, 466f, 38f, 484f, 52f, 500f, 27f,
                515f, 52f, 534f, 38f, 534f, 66f)
        }
        val font = if (t.family == Family.EDITORIAL || t.family == Family.ROYAL) Font.SERIF else Font.BOLD
        text(c, Lettering("Voting Poster Maker", font = font, outline = !t.light, shadow = !t.light),
            RectF(145f, 78f, 855f, 154f), ink, 46f, 1)
        line(c, 340f, 177f, 660f, 177f, alpha(t.accent, 190), 3f)
    }

    private fun signatureHeading(c: Canvas, t: Template) {
        box.set(204f, 42f, 796f, 143f)
        fill(0xff071b50.toInt())
        paint.shader = LinearGradient(box.left, box.top, box.right, box.bottom,
            0xff103b91.toInt(), 0xff24115c.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(box, 35f, 35f, paint)
        paint.shader = null
        stroke(t.accent, 8f)
        c.drawRoundRect(box, 35f, 35f, paint)
        stroke(0x99ffffff.toInt(), 1.5f)
        box.inset(8f, 8f)
        c.drawRoundRect(box, 28f, 28f, paint)

        laurel(c, 128f, 170f, 78f, 82f, t.accent)
        laurel(c, 872f, 170f, 78f, 82f, t.accent)
        text(c, Lettering("Voting Poster Maker", font = Font.BOLD, outline = true, shadow = true),
            RectF(230f, 58f, 770f, 126f), Color.WHITE, 52f, 1)
        line(c, 375f, 171f, 625f, 171f, t.accent, 3f)
        star(c, 442f, 171f, 12f, t.accent)
        star(c, 500f, 171f, 19f, t.accent)
        star(c, 558f, 171f, 12f, t.accent)
    }

    private fun drawSlot(c: Canvas, t: Template, side: Side, candidate: Candidate, photo: Bitmap?, editor: Boolean, frameOnly:Boolean) {
        val slot = t.slot(side)
        val color = if (side == Side.A) t.left else t.right
        val surround = if (t.light) mix(Color.WHITE, color, .46f) else mix(color, t.accent, .26f)
        frame(slot, t.frame)
        if(frameOnly){
        fill(mix(color, Color.WHITE, if (t.light) .8f else .39f))
        paint.shader = LinearGradient(slot.left, slot.top, slot.right, slot.bottom, paint.color,
            mix(color, Color.BLACK, if (t.light) .16f else .63f), Shader.TileMode.CLAMP)
        c.drawPath(path, paint)
        paint.shader = null

        } else {
        val save = c.save()
        c.clipPath(path)
        if (photo != null) {
            val safeInset = when (t.frame) {
                Frame.OVAL -> .72f
                Frame.ARCH -> .79f
                Frame.ROUND, Frame.CUT -> .91f
                Frame.TICKET -> .96f
            }
            val scale = minOf(slot.width() / photo.width, slot.height() / photo.height) *
                candidate.zoom * safeInset
            val x = slot.centerX() + candidate.x * slot.width()
            val y = slot.centerY() + candidate.y * slot.height()
            val w = photo.width * scale / 2
            val h = photo.height * scale / 2
            box.set(x - w, y - h, x + w, y + h)
            fill(Color.WHITE)
            c.drawBitmap(photo, null, box, paint)
        } else if (editor) {
            fill(alpha(Color.WHITE, if (t.light) 197 else 226))
            val x = slot.centerX()
            val y = slot.centerY()
            c.drawCircle(x, y - 37f, 47f, paint)
            c.drawRoundRect(x - 96f, y + 27f, x + 96f, y + 163f, 65f, 65f, paint)
        }
        c.restoreToCount(save)
        return
        }
        stroke(surround, if (t.family == Family.NEON) 20f else 15f)
        c.drawPath(path, paint)
        val edge = t.accent
        stroke(edge, if (t.light) 4f else 7f)
        if (!t.light) paint.shader = LinearGradient(slot.left, slot.top, slot.right, slot.bottom,
            intArrayOf(Color.WHITE, edge, 0xff7d4b25.toInt(), edge, Color.WHITE), null, Shader.TileMode.CLAMP)
        c.drawPath(path, paint)
        paint.shader = null
    }

    private fun drawPlate(c: Canvas, t: Template, side: Side, style: Lettering, fallback: String) {
        val area = t.plate(side)
        val color = if (side == Side.A) t.left else t.right
        if (t.family == Family.SIGNATURE) {
            frame(area, Frame.CUT)
            fill(color)
            paint.shader = LinearGradient(area.left, area.top, area.right, area.bottom,
                mix(color, t.accent, .32f), mix(color, Color.BLACK, .54f), Shader.TileMode.CLAMP)
            c.drawPath(path, paint)
            paint.shader = null
            stroke(t.accent, 8f)
            c.drawPath(path, paint)
            star(c, area.left + 39f, area.centerY(), 13f, t.accent)
            star(c, area.right - 39f, area.centerY(), 13f, t.accent)
            area.inset(58f, 4f)
            text(c, if (style.text.isBlank()) style.copy(text = fallback) else style,
                area, Color.WHITE, 44f, 2)
            return
        }
        val edge = if (t.light) color else t.accent
        val tab = when (t.family) {
            Family.EDITORIAL, Family.STUDIO -> Frame.TICKET
            Family.MEDALS, Family.LAUREL -> Frame.OVAL
            Family.CIVIC, Family.MOSAIC -> Frame.CUT
            else -> if (t.edition % 2 == 0) Frame.ROUND else Frame.CUT
        }
        frame(area, tab)
        fill(color)
        paint.shader = LinearGradient(area.left, area.top, area.right, area.bottom,
            mix(color, if (t.light) Color.WHITE else t.accent, .28f), mix(color, Color.BLACK, .6f),
            Shader.TileMode.CLAMP)
        c.drawPath(path, paint)
        paint.shader = null
        stroke(edge, if (t.light) 3f else 5f)
        c.drawPath(path, paint)
        area.inset(19f, 3f)
        text(c, if (style.text.isBlank()) style.copy(text = fallback) else style, area, Color.WHITE, 40f, 2)
    }

    private fun versus(c: Canvas, t: Template) {
        val y = when (t.family) {
            Family.EDITORIAL -> 502f
            Family.SIGNATURE -> 526f
            else -> 550f
        }
        val accent = t.accent
        when (t.family) {
            Family.SIGNATURE -> {
                glow(c, 500f, y, 105f, accent, .78f)
                diamond(c, 500f, y, 55f, 65f, accent)
                diamond(c, 500f, y, 48f, 57f, 0xff081b4b.toInt())
            }
            Family.STUDIO, Family.EDITORIAL -> {
                fill(0xfffaf6ed.toInt())
                c.drawCircle(500f, y, 54f, paint)
                stroke(accent, 3f)
                c.drawCircle(500f, y, 51f, paint)
            }
            Family.LAUREL, Family.MEDALS -> {
                fill(mix(t.left, Color.BLACK, .65f))
                c.drawCircle(500f, y, 65f, paint)
                stroke(accent, 5f)
                c.drawCircle(500f, y, 64f, paint)
                c.drawCircle(500f, y, 56f, paint)
            }
            else -> {
                glow(c, 500f, y, 125f, accent, .68f)
                diamond(c, 500f, y, 76f, 89f, accent)
                diamond(c, 500f, y, 69f, 79f, mix(t.left, Color.BLACK, .86f))
            }
        }
        text(c, Lettering("VS", font = Font.CONDENSED, shadow = !t.light,
            outline = !t.light), RectF(435f, y - 51f, 565f, y + 51f), accent, 69f, 1)
    }

    private fun text(c: Canvas, s: Lettering, area: RectF, fallback: Int, nominal: Float, maxLines: Int) {
        if (s.text.isBlank()) return
        val width = area.width().toInt().coerceAtLeast(1)
        val count = s.text.length
        val rtl = TextDirectionHeuristics.FIRSTSTRONG_LTR.isRtl(s.text, 0, count)
        val alignment = when (s.align) {
            Align.CENTER -> Layout.Alignment.ALIGN_CENTER
            Align.LEFT -> if (rtl) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
            Align.RIGHT -> if (rtl) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_OPPOSITE
        }
        val useUrduFont = s.font != Font.SYSTEM && s.text.any { it in '\u0600'..'\u06ff' }
        lettering.typeface = if (useUrduFont) nastaliq ?: fonts[s.font.ordinal] else fonts[s.font.ordinal]
        lettering.style = Paint.Style.FILL
        lettering.clearShadowLayer()

        fun layout(size: Float): StaticLayout {
            lettering.textSize = size
            return StaticLayout.Builder.obtain(s.text, 0, count, lettering, width)
                .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR).setAlignment(alignment)
                .setIncludePad(true).build()
        }

        var candidate = layout(nominal * s.size)
        if (candidate.height > area.height() || candidate.lineCount > maxLines) {
            var low = 2f
            var high = lettering.textSize
            repeat(8) {
                val midpoint = (low + high) / 2
                val trial = layout(midpoint)
                if (trial.height <= area.height() && trial.lineCount <= maxLines) low = midpoint
                else high = midpoint
            }
            candidate = layout(low)
        }
        if (candidate.height > area.height() || candidate.lineCount > maxLines) {
            candidate = StaticLayout.Builder.obtain(s.text, 0, count, lettering, width)
                .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR).setAlignment(alignment)
                .setMaxLines(maxLines).setEllipsize(android.text.TextUtils.TruncateAt.END).build()
        }
        val save = c.save()
        var x = area.left
        if (candidate.lineCount == 1 && s.align != Align.CENTER) {
            val left = candidate.getLineLeft(0)
            val right = candidate.getLineRight(0)
            x += if (s.align == Align.LEFT) -left else width - right
        }
        c.translate(x, area.top + (area.height() - candidate.height) / 2)
        if (s.shadow) lettering.setShadowLayer(5f, 1f, 4f, 0xdc000000.toInt())
        if (s.outline) {
            lettering.style = Paint.Style.STROKE
            lettering.strokeWidth = (lettering.textSize * .11f).coerceAtLeast(1f)
            lettering.color = 0xff181125.toInt()
            candidate.draw(c)
            lettering.style = Paint.Style.FILL
        }
        lettering.color = s.color ?: fallback
        candidate.draw(c)
        lettering.clearShadowLayer()
        c.restoreToCount(save)
    }

    private fun frame(r: RectF, kind: Frame) {
        path.reset()
        when (kind) {
            Frame.ROUND -> path.addRoundRect(r, 31f, 31f, Path.Direction.CW)
            Frame.OVAL -> path.addRoundRect(r, r.width() * .43f, r.height() * .42f, Path.Direction.CW)
            Frame.ARCH -> path.addRoundRect(r, floatArrayOf(115f, 105f, 115f, 105f, 23f, 23f, 23f, 23f), Path.Direction.CW)
            Frame.CUT, Frame.TICKET -> {
                val k = if (kind == Frame.CUT) 28f else 13f
                path.moveTo(r.left + k, r.top)
                path.lineTo(r.right - k, r.top)
                path.lineTo(r.right, r.top + k)
                path.lineTo(r.right, r.bottom - k)
                path.lineTo(r.right - k, r.bottom)
                path.lineTo(r.left + k, r.bottom)
                path.lineTo(r.left, r.bottom - k)
                path.lineTo(r.left, r.top + k)
                path.close()
            }
        }
    }

    private fun glow(c: Canvas, x: Float, y: Float, radius: Float, color: Int, strength: Float) {
        fill(color)
        paint.shader = RadialGradient(x, y, radius, alpha(color, (strength * 255).toInt()),
            alpha(color, 0), Shader.TileMode.CLAMP)
        c.drawCircle(x, y, radius, paint)
        paint.shader = null
    }

    private fun bolt(c: Canvas, x: Float, y: Float, endX: Float, endY: Float, color: Int, seed: Int) {
        path.reset()
        path.moveTo(x, y)
        for (i in 1..10) {
            val fraction = i / 10f
            val kink = if (i == 10) 0 else (if (i % 2 == 0) 1 else -1) * (14 + (i * 13 + seed * 7) % 30)
            path.lineTo(x + fraction * (endX - x) + kink, y + fraction * (endY - y))
        }
        stroke(alpha(color, 75), 34f)
        c.drawPath(path, paint)
        stroke(color, 12f)
        c.drawPath(path, paint)
        stroke(mix(color, Color.WHITE, .83f), 3f)
        c.drawPath(path, paint)
    }

    private fun laurel(c: Canvas, x: Float, y: Float, width: Float, height: Float, color: Int) {
        for (direction in listOf(-1, 1)) {
            var lastX = x + direction * width * .66f
            var lastY = y
            for (n in 1..9) {
                val amount = n / 9f
                val cx = x + direction * width * (.66f + .34f * sin(amount * PI / 2).toFloat())
                val cy = y - height * amount
                line(c, lastX, lastY, cx, cy, color, 4f)
                c.save()
                c.rotate(direction * (31f - amount * 85), cx, cy)
                fill(mix(color, Color.WHITE, amount * .32f))
                c.drawOval(cx - 8f, cy - 31f, cx + 8f, cy - 1f, paint)
                c.restore()
                lastX = cx
                lastY = cy
            }
        }
    }

    private fun star(c: Canvas, x: Float, y: Float, r: Float, color: Int) {
        path.reset()
        repeat(10) { n ->
            val angle = n * PI / 5 - PI / 2
            val radius = if (n % 2 == 0) r else r * .44f
            val px = x + cos(angle).toFloat() * radius
            val py = y + sin(angle).toFloat() * radius
            if (n == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        fill(color)
        c.drawPath(path, paint)
    }

    private fun border(c: Canvas, inset: Float, radius: Float, color: Int, width: Float) {
        stroke(color, width)
        c.drawRoundRect(inset, inset, 1000f - inset, 1000f - inset, radius, radius, paint)
    }

    private fun ellipse(c: Canvas, bounds: RectF, color: Int, width: Float) {
        stroke(color, width)
        c.drawOval(bounds, paint)
    }

    private fun diamond(c: Canvas, x: Float, y: Float, w: Float, h: Float, color: Int) =
        polygon(c, color, x, y - h, x + w, y, x, y + h, x - w, y)

    private fun line(c: Canvas, x: Float, y: Float, x2: Float, y2: Float, color: Int, width: Float) {
        stroke(color, width)
        c.drawLine(x, y, x2, y2, paint)
    }

    private fun polygon(c: Canvas, color: Int, vararg points: Float) {
        path.reset()
        path.moveTo(points[0], points[1])
        for (i in 2 until points.size step 2) path.lineTo(points[i], points[i + 1])
        path.close()
        fill(color)
        c.drawPath(path, paint)
    }

    private fun fill(color: Int) {
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = color
    }

    private fun stroke(color: Int, width: Float) {
        paint.style = Paint.Style.STROKE
        paint.shader = null
        paint.color = color
        paint.strokeWidth = width
        paint.strokeJoin = Paint.Join.ROUND
    }

    companion object {
        fun textBox(layer: TextLayer) = RectF(
            (layer.x * 1000f - 350f).coerceAtLeast(25f), (layer.y * 1000f - 68f).coerceAtLeast(14f),
            (layer.x * 1000f + 350f).coerceAtMost(975f), (layer.y * 1000f + 68f).coerceAtMost(986f),
        )

        private fun alpha(color: Int, alpha: Int) = (color and 0xffffff) or (alpha.coerceIn(0, 255) shl 24)
        private fun mix(a: Int, b: Int, fraction: Float): Int {
            fun blend(left: Int, right: Int) = (left + (right - left) * fraction).toInt()
            return Color.rgb(blend(Color.red(a), Color.red(b)),
                blend(Color.green(a), Color.green(b)), blend(Color.blue(a), Color.blue(b)))
        }
    }
}
