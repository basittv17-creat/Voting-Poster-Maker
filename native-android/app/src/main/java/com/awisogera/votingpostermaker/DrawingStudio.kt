package com.awisogera.votingpostermaker

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

@Composable
internal fun DrawingStudio(add: (PosterLayer) -> Unit) {
    val strokes = remember { mutableStateListOf<DrawingStroke>() }
    var active by remember { mutableStateOf<List<DrawingPoint>>(emptyList()) }
    var color by remember { mutableLongStateOf(0xffffffff) }
    var width by remember { mutableFloatStateOf(12f) }
    var alpha by remember { mutableFloatStateOf(1f) }
    var brushControl by remember { mutableStateOf("Brush Color") }
    val ink = (color and 0xffffffL) or ((alpha * 255).toLong() shl 24)
    ToolRow {
        listOf("Pencil" to 4f, "Brush" to 15f, "Marker" to 35f).forEach { (name, size) ->
            Tool(name) { width = size; alpha = if (name == "Marker") .55f else 1f }
        }
        Tool("Undo stroke") { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex) }
        Tool("Clear drawing") { strokes.clear(); active = emptyList() }
    }
    ToolRow {
        listOf("Brush Color", "Brush Width", "Brush Opacity").forEach { name ->
            FilterChip(brushControl == name, { brushControl = name }, label = { Text(name) })
        }
    }
    if (brushControl == "Brush Color") ToolRow {
        listOf("White" to 0xffffffff, "Black" to 0xff111111, "Gold" to 0xffffd166, "Red" to 0xffef4444, "Blue" to 0xff38bdf8).forEach { (name, value) ->
            FilterChip(color == value, { color = value }, label = { Text(name) })
        }
    }
    if (brushControl == "Brush Width") {
        Text("Brush width")
        Slider(width, { width = it }, valueRange = 2f..64f)
    }
    if (brushControl == "Brush Opacity") {
        Text("Brush opacity")
        Slider(alpha, { alpha = it }, valueRange = .1f..1f)
    }
    Canvas(Modifier.fillMaxWidth().aspectRatio(4f / 3f).background(Color(0xff27364b))
        .pointerInput(ink, width) {
            fun point(offset: Offset) = DrawingPoint(
                (offset.x / size.width * 1200f).coerceIn(0f, 1200f),
                (offset.y / size.height * 900f).coerceIn(0f, 900f),
            )
            detectDragGestures(
                onDragStart = { if (strokes.size < 100) active = listOf(point(it)) },
                onDragEnd = {
                    if (active.isNotEmpty() && strokes.size < 100) strokes.add(DrawingStroke(active, ink, width))
                    active = emptyList()
                },
                onDragCancel = { active = emptyList() },
            ) { change, _ ->
                change.consume()
                if (active.isNotEmpty() && active.size < 2000) active = active + point(change.position)
            }
        }) {
        fun screen(p: DrawingPoint) = Offset(p.x * size.width / 1200f, p.y * size.height / 900f)
        val visible = strokes.toList() + listOf(DrawingStroke(active, ink, width))
        visible.forEach { stroke ->
            val px = stroke.width * size.width / 1200f
            stroke.points.firstOrNull()?.let { drawCircle(Color(stroke.color), px / 2f, screen(it)) }
            stroke.points.zipWithNext().forEach { (a, b) ->
                drawLine(Color(stroke.color), screen(a), screen(b), px, StrokeCap.Round)
            }
        }
    }
    Button(onClick = {
        val all = strokes.flatMap { it.points }
        if (all.isNotEmpty()) {
            val pad = strokes.maxOf { it.width } / 2f
            val left = all.minOf { it.x } - pad
            val right = all.maxOf { it.x } + pad
            val top = all.minOf { it.y } - pad
            val bottom = all.maxOf { it.y } + pad
            val cx = (left + right) / 2
            val cy = (top + bottom) / 2
            add(PosterLayer(kind = LayerKind.SHAPE, name = "Drawing", style = "Freehand",
                x = cx, y = cy, width = right - left, height = bottom - top,
                drawing = strokes.map { stroke -> stroke.copy(points = stroke.points.map { DrawingPoint(it.x - cx, it.y - cy) }) }))
        }
    }, enabled = strokes.isNotEmpty()) { Text("Add drawing layer") }
}
