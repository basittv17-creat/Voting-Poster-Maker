package com.awisogera.votingpostermaker

import android.util.Log
import android.graphics.Bitmap
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.min

@Composable
fun PosterCanvas(
    document: PosterDocument,
    renderer: PosterRenderer,
    modifier: Modifier,
    vm: EditorViewModel? = null,
    zoom: Float = 1f,
    pan: Offset = Offset.Zero,
    moveCanvas: Boolean = false,
    showGrid: Boolean = false,
    inputEnabled: Boolean = true,
    checkerboardLayer: String? = null,
    onViewport: (Float, Offset) -> Unit = { _, _ -> },
    onSelect: (PosterLayer?, Boolean) -> Unit = { _, _ -> },
) {
    val keys = renderer.keys(document)
    val images by produceState<Map<String, Bitmap>>(emptyMap(), keys, renderer) {
        val previous = value
        val loaded = linkedMapOf<String, Bitmap>()
        try {
            withContext(Dispatchers.IO) {
                val maxEdge = min(900, kotlin.math.sqrt(5_000_000.0 / keys.size.coerceAtLeast(1)).toInt())
                    .coerceAtLeast(1)
                keys.forEach { key ->
                    currentCoroutineContext().ensureActive()
                    val bitmap = previous[key] ?: runCatching { renderer.load(key, maxEdge) }.getOrNull()
                    if (bitmap != null) loaded[key] = bitmap
                }
            }
            val obsolete = previous.values.filter { old -> loaded.values.none { it === old } }.distinct()
            value = loaded
            obsolete.forEach { if (!it.isRecycled) it.recycle() }
        } catch (cancelled: CancellationException) {
            loaded.values
                .filter { candidate -> previous.values.none { it === candidate } }
                .distinct()
                .forEach { if (!it.isRecycled) it.recycle() }
            throw cancelled
        }
    }
    val currentImages by rememberUpdatedState(images)
    DisposableEffect(Unit) {
        onDispose {
            currentImages.values.distinct().forEach { if (!it.isRecycled) it.recycle() }
        }
    }

    val liveDocument by rememberUpdatedState(document)
    val notify by rememberUpdatedState(onSelect)
    val updateViewport by rememberUpdatedState(onViewport)
    val liveZoom by rememberUpdatedState(zoom)
    val livePan by rememberUpdatedState(pan)
    val gestures = if (vm == null || !inputEnabled) Modifier else Modifier.pointerInput(
        document.id, document.width, document.height, moveCanvas
    ) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val ratio = min(size.width / document.width, size.height / document.height)
            if (ratio <= 0f) return@awaitEachGesture

            val baseViewportWidth = document.width * ratio
            val baseViewportHeight = document.height * ratio
            val viewportWidth = baseViewportWidth * liveZoom
            val viewportHeight = baseViewportHeight * liveZoom
            val viewportLeft = (size.width - viewportWidth) / 2f + livePan.x
            val viewportTop = (size.height - viewportHeight) / 2f + livePan.y
            val designScale = min(viewportWidth / 1200f, viewportHeight / 900f)
            if (designScale <= 0f) return@awaitEachGesture
            val designWidth = 1200f * designScale
            val designHeight = 900f * designScale
            val designLeft = viewportLeft + (viewportWidth - designWidth) / 2f
            val designTop = viewportTop + (viewportHeight - designHeight) / 2f
            val point = Offset(
                (down.position.x - designLeft) * 1200f / designWidth,
                (down.position.y - designTop) * 900f / designHeight,
            )
            val onPoster = point.x in 0f..1200f && point.y in 0f..900f
            val layer = if (!moveCanvas && onPoster) liveDocument.hit(point.x, point.y) else null
            if (BuildConfig.DEBUG) Log.d("VPM_GESTURE", "down screen=${down.position} design=${point.x},${point.y} onPoster=$onPoster hit=${layer?.name} enabled=$inputEnabled moveCanvas=$moveCanvas")
            var moved = false
            var travel = Offset.Zero
            var gestureZoom = liveZoom
            var gesturePan = livePan
            var editingLayer = false
            try {
                do {
                    val event = awaitPointerEvent()
                    val gesturePanDelta = event.calculatePan()
                    val gestureZoomDelta = event.calculateZoom()
                    val rotation = event.calculateRotation()
                    travel += gesturePanDelta
                    if (BuildConfig.DEBUG) Log.d("VPM_GESTURE", "pan=$gesturePanDelta travel=$travel")
                    val startedMoving = !moved && (travel.getDistance() > viewConfiguration.touchSlop ||
                        kotlin.math.abs(1f - gestureZoomDelta) > .025f ||
                        kotlin.math.abs(rotation) > 3f)
                    if (startedMoving) {
                        moved = true
                        if (layer != null) {
                            vm.select(layer.id)
                            vm.startGesture()
                            editingLayer = true
                        }
                    }

                    if (moved && moveCanvas) {
                        gestureZoom = (gestureZoom * gestureZoomDelta).coerceIn(1f, 4f)
                        val nextPan = gesturePan + gesturePanDelta
                        // Only the zoomed-in overflow may travel beyond the centered viewport.
                        // At 1x zoom the canvas stays centered; at 2x, half its extra size is movable.
                        val maxPanX = (baseViewportWidth * (gestureZoom - 1f) / 2f).coerceAtLeast(0f)
                        val maxPanY = (baseViewportHeight * (gestureZoom - 1f) / 2f).coerceAtLeast(0f)
                        gesturePan = Offset(
                            nextPan.x.coerceIn(-maxPanX, maxPanX),
                            nextPan.y.coerceIn(-maxPanY, maxPanY),
                        )
                        updateViewport(gestureZoom, gesturePan)
                    } else if (moved && layer != null) {
                        val delta = if (startedMoving) travel else gesturePanDelta
                        vm.transform(
                            layer.id,
                            delta.x / designScale,
                            delta.y / designScale,
                            gestureZoomDelta,
                            rotation,
                        )
                    }
                    if (moved && (moveCanvas || layer != null)) {
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                } while (event.changes.any { it.pressed })
            } finally {
                if (editingLayer) vm.endGesture()
            }
            if (BuildConfig.DEBUG) Log.d("VPM_GESTURE", "end moved=$moved hit=${layer?.name} travel=$travel")
            if (!moveCanvas) {
                if (!moved) {
                    vm.select(layer?.id)
                    notify(layer, true)
                } else if (editingLayer) {
                    notify(layer, false)
                }
            }
        }
    }

    val accessibility = if (vm == null) Modifier else Modifier.semantics { contentDescription = "Poster canvas" }
    Box(modifier.then(gestures).then(accessibility)) {
        Canvas(Modifier.matchParentSize()) {
            val ratio = min(size.width / document.width, size.height / document.height)
            val viewportWidth = ratio * document.width * zoom
            val viewportHeight = ratio * document.height * zoom
            val viewportLeft = (size.width - viewportWidth) / 2f + pan.x
            val viewportTop = (size.height - viewportHeight) / 2f + pan.y
            drawRect(
                Color(0xff0e1528),
                Offset(viewportLeft, viewportTop),
                androidx.compose.ui.geometry.Size(viewportWidth, viewportHeight),
            )

            val designScale = min(viewportWidth / 1200f, viewportHeight / 900f)
            val designWidth = 1200f * designScale
            val designHeight = 900f * designScale
            val designLeft = viewportLeft + (viewportWidth - designWidth) / 2f
            val designTop = viewportTop + (viewportHeight - designHeight) / 2f

            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                val save = native.save()
                native.clipRect(0f, 0f, size.width, size.height)
                native.save()
                native.clipRect(viewportLeft, viewportTop, viewportLeft + viewportWidth, viewportTop + viewportHeight)
                renderer.drawBackdrop(
                    native,
                    document.background,
                    RectF(viewportLeft, viewportTop, viewportLeft + viewportWidth, viewportTop + viewportHeight),
                    images,
                )
                native.restore()

                native.save()
                native.translate(designLeft, designTop)
                native.scale(designScale, designScale)
                renderer.draw(
                    native,
                    document,
                    images,
                    editing = true,
                    checkerboardLayer = checkerboardLayer,
                    drawBackground = false,
                )
                if (showGrid) {
                    val paint = android.graphics.Paint().apply { color = 0x75ffffff; strokeWidth = 2f }
                    for (x in listOf(300f, 600f, 900f)) native.drawLine(x, 0f, x, 900f, paint)
                    for (y in listOf(225f, 450f, 675f)) native.drawLine(0f, y, 1200f, y, paint)
                }
                native.restore()
                native.restoreToCount(save)
            }
        }
    }
}
