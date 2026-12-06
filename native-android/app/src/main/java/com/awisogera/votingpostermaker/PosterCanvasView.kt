package com.awisogera.votingpostermaker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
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
    private val top get() = (height - artHeight) / 2f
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
        canvas.restoreToCount(save)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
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

    override fun onDraw(canvas: Canvas) {
        val save = canvas.save()
        canvas.scale(width / 32f, height / 32f)
        paint.color = Color.rgb(101, 26, 187)
        paint.strokeWidth = 2f
        paint.strokeCap = android.graphics.Paint.Cap.ROUND
        paint.style = android.graphics.Paint.Style.STROKE
        when (tool) {
            0, 1 -> {
                canvas.drawRoundRect(4f, 6f, 28f, 26f, 3f, 3f, paint)
                canvas.drawCircle(21f, 12f, 2f, paint)
                path.reset()
                path.moveTo(5f, 23f)
                path.lineTo(12f, 15f)
                path.lineTo(19f, 22f)
                path.lineTo(23f, 18f)
                path.lineTo(27f, 22f)
                canvas.drawPath(path, paint)
            }
            2 -> {
                canvas.drawRoundRect(6f, 4f, 27f, 23f, 3f, 3f, paint)
                canvas.drawLine(3f, 9f, 3f, 27f, paint)
                canvas.drawLine(3f, 27f, 24f, 27f, paint)
                canvas.drawLine(11f, 10f, 22f, 10f, paint)
                canvas.drawLine(11f, 16f, 22f, 16f, paint)
            }
            3 -> {
                canvas.drawLine(7f, 26f, 25f, 8f, paint)
                canvas.drawLine(17f, 12f, 21f, 16f, paint)
                for ((x, y) in listOf(8f to 8f, 25f to 24f)) {
                    canvas.drawLine(x - 3, y, x + 3, y, paint)
                    canvas.drawLine(x, y - 3, x, y + 3, paint)
                }
            }
            else -> {
                canvas.drawLine(7f, 7f, 25f, 7f, paint)
                canvas.drawLine(16f, 7f, 16f, 26f, paint)
                canvas.drawLine(12f, 26f, 20f, 26f, paint)
            }
        }
        canvas.restoreToCount(save)
    }
}
