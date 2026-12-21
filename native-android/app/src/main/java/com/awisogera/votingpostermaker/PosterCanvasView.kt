package com.awisogera.votingpostermaker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.abs

internal class PosterCanvasView(
    context: Context,
    private val captions: Captions,
    private val change: (EditorState) -> Unit,
    private val openName: (Side) -> Unit,
    private val openText: (TextLayer) -> Unit,
    private val pickPhoto: (Side) -> Unit,
) : View(context) {
    private val renderer = PosterRenderer(context.assets)
    private var backdrop: Bitmap? = null
    private var backdropKey: Triple<String, Int, Int>? = null
    var state = EditorState()
    var photos: Map<String, Bitmap> = emptyMap()
    var tutorialHighlightSide: Side? = null
    private val tutorialHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xffffc83d.toInt()
        strokeWidth = 10f
    }
    private var side: Side? = null
    private var layerId: String? = null
    private var lastX = 0f
    private var lastY = 0f
    private var suppressDrag = false
    private val artWidth get() = minOf(
        width.toFloat(),
        height * PosterDimensions.WIDTH.toFloat() / PosterDimensions.HEIGHT,
    ).coerceAtLeast(1f)
    private val artHeight get() = artWidth * PosterDimensions.HEIGHT / PosterDimensions.WIDTH
    private val left get() = (width - artWidth) / 2f
    private val top get() = ((height - artHeight) / 2f - 5f * resources.displayMetrics.density).coerceAtLeast(0f)
    private fun artX(x: Float) = (x - left) * PosterDimensions.ART_UNITS / artWidth
    private fun artY(y: Float) = (y - top) * PosterDimensions.ART_UNITS / artHeight

    private val scale = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            val focusX = artX(detector.focusX)
            val focusY = artY(detector.focusY)
            val focusedSide = Side.entries.firstOrNull { candidate ->
                Templates[state.template].slot(candidate).contains(focusX, focusY) &&
                    state[candidate].original != null
            }
            if (focusedSide != null) side = focusedSide
            val selected = side
            return (selected != null && state[selected].original != null) || layerId != null
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val selected = side
            if (selected != null && state[selected].original != null) {
                val slot = Templates[state.template].slot(selected)
                val current = state[selected]
                val nextZoom = (current.zoom * detector.scaleFactor).coerceIn(.5f, 4f)
                val effectiveScale = nextZoom / current.zoom
                val focusX = (artX(detector.focusX) - slot.centerX()) / slot.width()
                val focusY = (artY(detector.focusY) - slot.centerY()) / slot.height()
                change(state.update(selected, current.move(
                    (focusX - current.x) * (1f - effectiveScale),
                    (focusY - current.y) * (1f - effectiveScale), effectiveScale,
                )))
                return true
            }
            val id = layerId ?: return false
            change(state.copy(text = state.text.map {
                if (it.id == id) it.copy(style = it.style.copy(
                    size = (it.style.size * detector.scaleFactor).coerceIn(.5f, 2f))) else it
            }))
            return true
        }
    }).apply { isQuickScaleEnabled = false }

    private val tap = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (suppressDrag) return true
            val x = artX(e.x)
            val y = artY(e.y)
            findText(x, y)?.let { openText(it); return true }
            val template = Templates[state.template]
            for (candidate in Side.entries) {
                if (template.plate(candidate).contains(x, y)) {
                    openName(candidate)
                    return true
                }
                if (template.slot(candidate).contains(x, y) && state[candidate].original == null) {
                    pickPhoto(candidate)
                    return true
                }
            }
            return performClick()
        }
    })

    private fun findText(x: Float, y: Float) = state.text.lastOrNull {
        val bounds = PosterRenderer.textBox(it)
        bounds.contains(x, y) && abs(it.x * 1000 - x) < 260f && abs(it.y * 1000 - y) < 52f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val save = canvas.save()
        canvas.translate(left, top)
        val pixelsWidth = artWidth.toInt().coerceIn(1, 1200)
        val pixelsHeight = artHeight.toInt().coerceIn(1, 1200)
        val key = Triple(state.template, pixelsWidth, pixelsHeight)
        if (backdropKey != key) {
            backdrop = runCatching {
                renderer.backdrop(Templates[state.template], captions, pixelsWidth, pixelsHeight)
            }.getOrNull()
            backdropKey = key
        }
        renderer.draw(canvas, artWidth, artHeight, state, photos, captions, editor = true, backdrop = backdrop)
        tutorialHighlightSide?.let { side ->
            val hintSave = canvas.save()
            canvas.scale(artWidth / PosterDimensions.ART_UNITS, artHeight / PosterDimensions.ART_UNITS)
            val plate = Templates[state.template].plate(side)
            val outline = RectF(plate.left - 9f, plate.top - 8f, plate.right + 9f, plate.bottom + 8f)
            tutorialHighlightPaint.setShadowLayer(13f, 0f, 0f, 0xffffb72b.toInt())
            canvas.drawRoundRect(outline, 24f, 24f, tutorialHighlightPaint)
            tutorialHighlightPaint.clearShadowLayer()
            canvas.restoreToCount(hintSave)
        }
        canvas.restoreToCount(save)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    var moving:String?=null
    private var px=0f
    private var py=0f
    override fun onTouchEvent(event: MotionEvent): Boolean {
        moving?.let { key->
            val xx=artX(event.x)
            val yy=artY(event.y)
            if(event.actionMasked==MotionEvent.ACTION_MOVE){
                val items=state.layers()
                val g=items.find{it.optString("id")==key}?.optString("group").orEmpty()
                items.filter{it.optString("id")==key || g.isNotEmpty() && it.optString("group")==g}.forEach{
                    it.put("dx",it.optInt("dx")+(xx-px).toInt()).put("dy",it.optInt("dy")+(yy-py).toInt())
                }
                change(state.withLayers(items))
            }
            px=xx
            py=yy
            if(event.actionMasked==MotionEvent.ACTION_UP || event.actionMasked==MotionEvent.ACTION_CANCEL) moving=null
            return true
        }
        val x = artX(event.x)
        val y = artY(event.y)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            layerId = findText(x, y)?.id
            side = if (layerId == null) Side.entries.firstOrNull {
                Templates[state.template].slot(it).contains(x, y) && state[it].original != null
            } else null
            lastX = x
            lastY = y
            suppressDrag = false
            parent.requestDisallowInterceptTouchEvent(true)
        }
        if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) suppressDrag = true
        scale.onTouchEvent(event)
        tap.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (!suppressDrag && event.pointerCount == 1) {
                val dx = x - lastX
                val dy = y - lastY
                val candidateSide = side
                if (candidateSide != null && state[candidateSide].original != null) {
                    val slot = Templates[state.template].slot(candidateSide)
                    change(state.update(candidateSide, state[candidateSide].move(
                        dx / slot.width(), dy / slot.height(), 1f)))
                } else if (layerId != null) {
                    change(state.copy(text = state.text.map {
                        if (it.id == layerId) it.copy(x = (it.x + dx / 1000).coerceIn(.12f, .88f),
                            y = (it.y + dy / 1000).coerceIn(.06f, .94f)) else it
                    }))
                }
                lastX = x
                lastY = y
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> parent.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }
}

internal class ToolIcon(context: Context, private val tool: Int) : View(context) {
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val path = android.graphics.Path()

    private val palette = when (tool) {
        0 -> intArrayOf(0xffb12cff.toInt(), 0xff7110d5.toInt())
        1 -> intArrayOf(0xff16c9ff.toInt(), 0xff0872e7.toInt())
        2 -> intArrayOf(0xffffca45.toInt(), 0xfff27a00.toInt())
        3 -> intArrayOf(0xff27e6a0.toInt(), 0xff008b60.toInt())
        4 -> intArrayOf(0xffff68c7.toInt(), 0xffdf087f.toInt())
        else -> intArrayOf(0xff24c6dc.toInt(), 0xff514a9d.toInt())
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val save = canvas.save()
        canvas.scale(width / 32f, height / 32f)

        // Glossy gradient tile with a fine highlight rim.
        paint.style = android.graphics.Paint.Style.FILL
        paint.shader = android.graphics.LinearGradient(0f, 0f, 32f, 32f,
            palette[0], palette[1], android.graphics.Shader.TileMode.CLAMP)
        canvas.drawRoundRect(1f, 1f, 31f, 31f, 8f, 8f, paint)
        paint.shader = null
        paint.color = 0x75ffffff
        paint.style = android.graphics.Paint.Style.STROKE
        paint.strokeWidth = 1f
        canvas.drawRoundRect(1.5f, 1.5f, 30.5f, 30.5f, 8f, 8f, paint)

        paint.color = Color.WHITE
        paint.strokeWidth = 2.15f
        paint.strokeCap = android.graphics.Paint.Cap.ROUND
        paint.strokeJoin = android.graphics.Paint.Join.ROUND
        paint.style = android.graphics.Paint.Style.STROKE
        when (tool) {
            0, 1 -> {
                canvas.drawRoundRect(6f, 7f, 26f, 25f, 3f, 3f, paint)
                canvas.drawCircle(21f, 12f, 2f, paint)
                path.reset()
                path.moveTo(7f, 22f)
                path.lineTo(13f, 15f)
                path.lineTo(18f, 20f)
                path.lineTo(22f, 16f)
                path.lineTo(25f, 20f)
                canvas.drawPath(path, paint)
                if (tool == 1) {
                    canvas.drawLine(24f, 5f, 24f, 12f, paint)
                    canvas.drawLine(20.5f, 8.5f, 27.5f, 8.5f, paint)
                }
            }
            2 -> {
                canvas.drawRoundRect(8f, 4.5f, 25f, 25f, 3f, 3f, paint)
                canvas.drawLine(12f, 10f, 21f, 10f, paint)
                canvas.drawLine(12f, 15f, 21f, 15f, paint)
                canvas.drawLine(12f, 20f, 19f, 20f, paint)
                canvas.drawLine(5f, 9f, 5f, 27f, paint)
                canvas.drawLine(5f, 27f, 22f, 27f, paint)
            }
            3 -> {
                canvas.drawLine(8f, 25f, 24f, 8f, paint)
                canvas.drawLine(18f, 11f, 22f, 15f, paint)
                canvas.drawLine(7f, 7f, 11f, 7f, paint)
                canvas.drawLine(9f, 5f, 9f, 9f, paint)
                canvas.drawLine(23f, 23f, 27f, 23f, paint)
                canvas.drawLine(25f, 21f, 25f, 25f, paint)
                canvas.drawLine(20f, 5f, 20f, 8f, paint)
                canvas.drawLine(18.5f, 6.5f, 21.5f, 6.5f, paint)
            }
            4 -> {
                paint.textSize = 23f
                paint.typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
                paint.style = android.graphics.Paint.Style.FILL
                canvas.drawText("T", 8f, 25f, paint)
            }
            else -> {
                // Exchange arrows for the A/B photo switch action.
                paint.strokeWidth = 2.8f
                canvas.drawArc(7f, 6f, 25f, 24f, 205f, 145f, false, paint)
                canvas.drawLine(7.5f, 7.5f, 7f, 14f, paint)
                canvas.drawLine(7.5f, 7.5f, 14f, 8f, paint)
                canvas.drawArc(7f, 9f, 25f, 27f, 25f, 145f, false, paint)
                canvas.drawLine(24.5f, 24.5f, 25f, 18f, paint)
                canvas.drawLine(24.5f, 24.5f, 18f, 24f, paint)
            }
        }
        canvas.restoreToCount(save)
    }
}
