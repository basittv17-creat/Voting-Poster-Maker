package com.awisogera.votingpostermaker

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal fun String.takeCodePoints(maxCodePoints: Int): String {
    require(maxCodePoints >= 0)
    val count = codePointCount(0, length)
    return if (count <= maxCodePoints) this else substring(0, offsetByCodePoints(0, maxCodePoints))
}

private val swatches = listOf(
    0xffef67d2, 0xff111827, 0xffffffff, 0xff7dd3fc, 0xfffda4af, 0xfffde68a, 0xff86efac,
    0xffc4b5fd, 0xfffb7185, 0xff38bdf8, 0xfff5f5f5, 0xff222222, 0xfff97316, 0xff22c55e, 0xff8b5cf6,
)

@Composable
fun BackgroundTools(apply: (Backdrop) -> Unit) {
    ToolRow {
        Tool("Transparent") { apply(Backdrop()) }
        listOf(
            Triple("Blue Neon", 0xff101c46, 0xff126eae), Triple("Red Fire", 0xff340919, 0xffbd3c14),
            Triple("Purple Neon", 0xff1d0845, 0xff7925bf), Triple("Premium Gold", 0xff211511, 0xffa3752d),
            Triple("Green and Gold", 0xff052e26, 0xff906e19), Triple("Dark Premium", 0xff080d1b, 0xff2b3e68),
        ).forEach { (name, start, end) ->
            FilledTonalButton(onClick = { apply(Backdrop(start, end)) }) { Text(name) }
        }
    }
    Swatches { apply(Backdrop(it)) }
}

@Composable
private fun Swatches(colors: List<Long> = swatches, apply: (Long) -> Unit) = ToolRow {
    colors.forEach { color ->
        val hex = color.toString(16).takeLast(6).uppercase()
        val red = ((color shr 16) and 0xff).toFloat() / 255f
        val green = ((color shr 8) and 0xff).toFloat() / 255f
        val blue = (color and 0xff).toFloat() / 255f
        val luminance = .2126f * red + .7152f * green + .0722f * blue
        val foreground = if (luminance < .45f) Color.White else Color.Black
        Button(onClick = { apply(color) }, colors = ButtonDefaults.buttonColors(
            containerColor = Color(color), contentColor = foreground,
        ), contentPadding = PaddingValues(horizontal = 12.dp)) { Text("#$hex") }
    }
}

@Composable
fun LayerTools(layer: PosterLayer, vm: EditorViewModel, pick: (String) -> Unit, panel: (String) -> Unit) {
    fun update(change: (PosterLayer) -> PosterLayer) = vm.layer(layer.id, change)
    if (layer.locked) {
        Tool("Unlock") { update { it.copy(locked = false) } }
        return
    }
    var name by remember(layer.id, layer.name) { mutableStateOf(layer.name) }
    if (layer.kind == LayerKind.PHOTO) {
        ToolRow {
            Tool(if (layer.asset == null) "Add photo" else "Replace photo") { pick(layer.id) }
            if (layer.asset != null) Tool("Remove BG") { panel("Remove BG") }
            if (layer.cutout != null) Tool("Restore Original") { update { it.copy(cutout = null) } }
            Tool("Change Background") { panel("Photo Background") }
            Tool("Flip H") { update { it.copy(flipX = !it.flipX) } }
            Tool("Flip V") { update { it.copy(flipY = !it.flipY) } }
        }
        Text("Photo mask")
        ToolRow {
            listOf("Rectangle", "Oval", "Rounded", "Shield", "Heart").forEach { mask ->
                FilterChip(layer.photoMask == mask, { update { it.copy(photoMask = mask) } }, label = { Text(mask) })
            }
        }
        Text("Photo border color")
        Swatches { color -> update { it.copy(strokeColor = color, stroke = it.stroke.coerceAtLeast(4f)) } }
        if (layer.asset != null) ToolRow {
            Tool("Crop") { panel("Crop") }
            Tool("Adjust") { panel("Adjust") }
        }
    }
    if (layer.kind == LayerKind.TEXT || layer.kind == LayerKind.VS) {
        var text by remember(layer.id, layer.text) { mutableStateOf(layer.text) }
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.takeCodePoints(800) },
            label = { Text("Text") },
            supportingText = { Text(text.codePointCount(0, text.length).toString() + "/800 characters") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            minLines = 2,
            maxLines = 5,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = { update { it.copy(text = text) } }, enabled = text != layer.text) { Text("Apply text") }

        Text("Text formatting")
        ToolRow {
            FilterChip(layer.bold, { update { it.copy(bold = !it.bold) } }, label = { Text("Bold") })
            FilterChip(layer.italic, { update { it.copy(italic = !it.italic) } }, label = { Text("Italic") })
            FilterChip(layer.underline, { update { it.copy(underline = !it.underline) } }, label = { Text("Underline") })
            FilterChip(layer.strikethrough, { update { it.copy(strikethrough = !it.strikethrough) } },
                label = { Text("Strikethrough") })
        }
        Text("Horizontal alignment")
        ToolRow {
            listOf("Start" to "start", "Center" to "center", "End" to "end").forEach { (label, value) ->
                FilterChip(layer.textAlign == value, { update { it.copy(textAlign = value) } }, label = { Text(label) })
            }
        }
        Text("Text direction")
        ToolRow {
            listOf("Auto" to "auto", "Left to right" to "ltr", "Right to left" to "rtl").forEach { (label, value) ->
                FilterChip(layer.textDirection == value, { update { it.copy(textDirection = value) } }, label = { Text(label) })
            }
        }
        Text("Vertical alignment")
        ToolRow {
            listOf("Top" to "top", "Center" to "center", "Bottom" to "bottom").forEach { (label, value) ->
                FilterChip(layer.verticalTextAlign == value, { update { it.copy(verticalTextAlign = value) } }, label = { Text(label) })
            }
        }
        Text("Text case")
        ToolRow {
            listOf("Original" to "original", "UPPERCASE" to "uppercase", "lowercase" to "lowercase", "Title case" to "title").forEach { (label, value) ->
                FilterChip(layer.textCase == value, { update { it.copy(textCase = value) } }, label = { Text(label) })
            }
        }

        Text("Android font families")
        ToolRow {
            nativeTextFonts.forEach { (title, font) ->
                FilterChip(
                    selected = layer.fontAsset == null && layer.font == font,
                    onClick = { update { it.copy(font = font, fontAsset = null) } },
                    label = { Text(title) },
                )
            }
        }
        Text(if (layer.fontAsset == null) "Legacy-compatible fonts" else "Imported font active")
        ToolRow {
            // These older labels map to a smaller set of Android families; keep them as
            // one-tap compatibility aliases instead of showing several chips as selected.
            legacyTextFonts.forEach { (title, font) ->
                Tool(title) { update { it.copy(font = font, fontAsset = null) } }
            }
            Tool("Import font") { pick("font:${layer.id}") }
            if (layer.fontAsset != null) Tool("Use system font") {
                update { it.copy(font = "sans-serif", fontAsset = null) }
            }
        }

        Adjustment("Font size", layer.fontSize, 12f..260f) { value -> update { it.copy(fontSize = value) } }
        Adjustment("Text box width", layer.width, 120f..1200f) { value -> update { it.copy(width = value) } }
        Adjustment("Text box height", layer.height, 80f..900f) { value -> update { it.copy(height = value) } }
        Adjustment("Line spacing", layer.lineSpacing, .5f..2.5f) { value -> update { it.copy(lineSpacing = value) } }
        ToolRow {
            FilterChip(layer.autoFitText, { update { it.copy(autoFitText = !it.autoFitText) } },
                label = { Text("Fit text to box") })
        }
        ToolRow {
            legacyTextPresets.forEach { preset -> Tool(preset.title) { update(preset::applyTo) } }
        }
        Text("Modern text styles")
        ToolRow {
            modernTextPresets.forEach { preset -> Tool(preset.title) { update(preset::applyTo) } }
        }

        if (layer.kind == LayerKind.TEXT) {
            Adjustment("Letter spacing", layer.letterSpacing, -.08f..0.20f) { value ->
                update { it.copy(letterSpacing = value) }
            }
            Adjustment("Text padding", layer.textPadding, 0f..60f) { value ->
                update { it.copy(textPadding = value) }
            }
            Text("3D depth and double outline")
            Adjustment("Extrusion depth", layer.extrusion, 0f..24f) { v -> update { it.copy(extrusion = v) } }
            ColorHexEditor("Extrusion color", layer.extrusionColor) { v -> update { it.copy(extrusionColor = v) } }
            Adjustment("Outer outline", layer.outerStroke, 0f..16f) { v -> update { it.copy(outerStroke = v) } }
            ColorHexEditor("Outer outline color", layer.outerStrokeColor) { v -> update { it.copy(outerStrokeColor = v) } }
            Text("Text background")
            BackgroundTools { backdrop -> update { it.copy(backdrop = backdrop) } }
            Adjustment("Background roundness", layer.textBackgroundRadius, 0f..140f) { value ->
                update { it.copy(textBackgroundRadius = value) }
            }
            Text("Original text background styles")
            ToolRow {
                legacyTextBackgrounds.forEach { original ->
                    Tool(original.title) { update { it.copy(backdrop = original.backdrop) } }
                }
                Tool("Remove background") { update { it.copy(backdrop = Backdrop(), textBackgroundRadius = 0f) } }
            }
            Text("Text fill color")
            Swatches(legacyTextColors) { color -> update { it.copy(color = color) } }
            ColorHexEditor("Custom text color", layer.color) { color -> update { it.copy(color = color) } }
            Text("Gradient text accent")
            Swatches { color -> update { it.copy(accent = color) } }
            Tool("Use solid text fill") { update { it.copy(accent = 0L) } }
            ColorHexEditor("Gradient accent color", layer.accent.takeIf { it != 0L } ?: 0xff64e5fb) { color ->
                update { it.copy(accent = color) }
            }
            Text("Outline color")
            Swatches(legacyTextStrokeColors + swatches.filterNot(legacyTextStrokeColors::contains)) { color ->
                update { it.copy(strokeColor = color) }
            }
            ColorHexEditor("Custom outline color", layer.strokeColor) { color ->
                update { it.copy(strokeColor = color) }
            }
        }
        Text("Shadow color")
        Swatches { color -> update { it.copy(shadowColor = color) } }
        ColorHexEditor("Custom shadow color", layer.shadowColor ?: layer.strokeColor) { color ->
            update { it.copy(shadowColor = color) }
        }
        Adjustment("Shadow horizontal offset", layer.shadowOffsetX, -30f..30f) { value ->
            update { it.copy(shadowOffsetX = value) }
        }
        Adjustment("Shadow vertical offset", layer.shadowOffsetY, -30f..30f) { value ->
            update { it.copy(shadowOffsetY = value) }
        }
        if (layer.kind == LayerKind.TEXT) Tool("Reset text style") { update { it.resetTextStyle() } }
    }
    if (layer.kind in listOf(LayerKind.SHAPE, LayerKind.VS)) {
        Text("Fill")
        Swatches { color -> update { it.copy(color = color) } }
    }
    Adjustment("Resize", layer.scale, .15f..6f) { value -> update { it.copy(scale = value) } }
    Adjustment("Rotation", layer.rotation, -360f..360f) { value -> update { it.copy(rotation = value) } }
    Adjustment("Opacity", layer.opacity, 0f..1f) { value -> update { it.copy(opacity = value) } }
    Adjustment(if (layer.kind == LayerKind.TEXT || layer.kind == LayerKind.VS) "Text outline width" else "Stroke",
        layer.stroke, 0f..22f) { value -> update { it.copy(stroke = value) } }
    Adjustment(if (layer.kind == LayerKind.TEXT || layer.kind == LayerKind.VS) "Text shadow blur" else "Shadow",
        layer.shadow, 0f..22f) { value -> update { it.copy(shadow = value) } }
    Adjustment("Position X", layer.x, 0f..1200f) { v -> update { it.copy(x = v) } }
    Adjustment("Position Y", layer.y, 0f..900f) { v -> update { it.copy(y = v) } }
    Text("Smart canvas alignment")
    ToolRow {
        Tool("Left") { update { it.alignToCanvas(horizontal = "left") } }
        Tool("Center H") { update { it.alignToCanvas(horizontal = "center") } }
        Tool("Right") { update { it.alignToCanvas(horizontal = "right") } }
        Tool("Top") { update { it.alignToCanvas(vertical = "top") } }
        Tool("Center V") { update { it.alignToCanvas(vertical = "center") } }
        Tool("Bottom") { update { it.alignToCanvas(vertical = "bottom") } }
    }
    ToolRow {
        Tool("Center on canvas") { update { it.alignToCanvas(horizontal = "center", vertical = "center") } }
    }
    ToolRow {
        Tool("Reset transform") {
            if (layer.kind == LayerKind.PHOTO) {
                vm.edit { it.resetPhotoToSlot(layer.id) }
            } else {
                update {
                    it.copy(x = 600f, y = 450f, rotation = 0f, scale = 1f, cropZoom = 1f,
                        cropX = 0f, cropY = 0f, flipX = false, flipY = false)
                }
            }
        }
        Tool("Duplicate") { vm.add(layer.duplicate()) }
        Tool("Copy layer") { vm.copyLayer(layer) }
        Tool("Forward") { vm.reorder(layer.id, 1) }
        Tool("Backward") { vm.reorder(layer.id, -1) }
        Tool("Lock") { update { it.copy(locked = true) } }
        Tool("Delete") { vm.remove(layer) }
    }
    OutlinedTextField(name, { name = it.take(80) }, label = { Text("Layer name") }, modifier = Modifier.fillMaxWidth())
    if (name.isNotBlank() && name.trim() != layer.name) Tool("Rename") { update { it.copy(name = name.trim()) } }
}

@Composable
private fun ColorHexEditor(label: String, current: Long, apply: (Long) -> Unit) {
    var value by remember(current) {
        mutableStateOf(current.toString(16).padStart(8, '0').takeLast(8).uppercase())
    }
    val parsed = remember(value) {
        val digits = value.trim().removePrefix("#")
        val valid = digits.length == 6 || digits.length == 8
        if (!valid || !digits.all { it.digitToIntOrNull(16) != null }) null
        else digits.toLongOrNull(16)?.let { if (digits.length == 6) 0xff000000L or it else it }
    }
    OutlinedTextField(
        value = value,
        onValueChange = { value = it.filter { char -> char == '#' || char.digitToIntOrNull(16) != null }.take(9).uppercase() },
        label = { Text(label) },
        supportingText = { Text("Enter #RRGGBB or #AARRGGBB") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Button(onClick = { parsed?.let(apply) }, enabled = parsed != null) { Text("Apply color") }
}

@Composable
internal fun CropTools(layer: PosterLayer, vm: EditorViewModel) {
    fun update(change: (PosterLayer) -> PosterLayer) = vm.layer(layer.id, change)
    Adjustment("Crop zoom", layer.cropZoom, .2f..4f) { value -> update { it.copy(cropZoom = value) } }
    Adjustment("Crop left / right", layer.cropX, -1f..1f) { value -> update { it.copy(cropX = value) } }
    Adjustment("Crop up / down", layer.cropY, -1f..1f) { value -> update { it.copy(cropY = value) } }
    Tool("Center crop") { update { it.copy(cropX = 0f, cropY = 0f, cropZoom = 1f) } }
}

@Composable
internal fun PhotoAdjustments(layer: PosterLayer, vm: EditorViewModel) {
    fun update(change: (PosterLayer) -> PosterLayer) = vm.layer(layer.id, change)
    ToolRow {
        Tool("B&W") { update { it.copy(saturation = 0f) } }
        Tool("Warm") { update { it.copy(warmth = 30f) } }
        Tool("Vignette") { update { it.copy(vignette = !it.vignette) } }
        Tool("Reset filters") { update { it.copy(saturation = 1f, contrast = 1f, warmth = 0f, brightness = 0f, vignette = false) } }
    }
    Adjustment("Brightness", layer.brightness, -90f..90f) { value -> update { it.copy(brightness = value) } }
    Adjustment("Contrast", layer.contrast, .2f..2f) { value -> update { it.copy(contrast = value) } }
    Adjustment("Saturation", layer.saturation, 0f..2f) { value -> update { it.copy(saturation = value) } }
    Adjustment("Warmth", layer.warmth, -55f..55f) { value -> update { it.copy(warmth = value) } }
}

@Composable
private fun Adjustment(label: String, current: Float, limits: ClosedFloatingPointRange<Float>, change: (Float) -> Unit) {
    var value by remember(current) { mutableFloatStateOf(current) }
    Text("$label  ${(value * 100).roundToInt() / 100f}", style = MaterialTheme.typography.bodySmall)
    Slider(value = value, onValueChange = { value = it }, valueRange = limits, onValueChangeFinished = { change(value) })
}

@Composable
fun LayersPanel(document: PosterDocument, vm: EditorViewModel, select: () -> Unit) {
    document.layers.asReversed().forEach { layer ->
        ToolRow {
            FilterChip(document.selectedId == layer.id, { vm.select(layer.id); select() }, { Text(layer.name) })
            Tool(if (layer.visible) "Hide" else "Show") { vm.layer(layer.id) { it.copy(visible = !it.visible) } }
            Tool(if (layer.locked) "Unlock" else "Lock") { vm.layer(layer.id) { it.copy(locked = !it.locked) } }
            Tool("Front") { vm.reorder(layer.id, document.layers.size) }
            Tool("Back") { vm.reorder(layer.id, -document.layers.size) }
        }
    }
}

private val stickers = listOf("⭐","❤️","🔥","👍","🎉","🏆","✨","🌹","💯","👑","🎈","☀️","🍼","🍼💧","🤱")
private val emoji = listOf(
    "😀","😂","😍","😎","🥰","😢","😡","🤍","❤️","💙","💚","💛","🤣","😇",
    "🗳️","📣","🏅","🥇","🎯","⚡","💫","🌟","🎖️","🤝","🙌","💪","👏","🇵🇰","📢","🎊",
)

@Composable
fun ElementTools(vm: EditorViewModel, section: String = "") {
    fun show(name: String) = section.isEmpty() || section == name
    if (show("Shapes")) ToolRow {
        listOf("Circle", "Rectangle", "Rounded", "Triangle", "Star", "Line", "Hexagon").forEach { shape ->
            Tool(shape) { vm.add(PosterLayer(kind = LayerKind.SHAPE, name = shape, width = 220f, height = 220f,
                style = shape, color = 0xff64e5fb)) }
        }
    }
    if (show("Stickers")) {
        Text("Stickers")
        GlyphTools(vm, stickers, sticker = true)
    }
    if (show("Campaign Badges")) {
    Text("Campaign badge stickers")
    ToolRow {
        modernBadgeStickers.forEach { preset -> Tool(preset.title) { vm.add(preset.create()) } }
    }
    }
    if (show("Emoji")) {
        Text("Emoji")
        GlyphTools(vm, emoji, sticker = false)
    }
    if (section.isEmpty()) ToolRow {
        listOf("Green & Gold" to "green_gold", "Tagda Muqabla #1" to "tagda_muqabla").forEach { (name, asset) ->
            Tool(name) { vm.add(PosterLayer(kind = LayerKind.FRAME, name = name, style = asset,
                width = 1200f, height = 900f, locked = true)) }
        }
    }
}

@Composable
private fun GlyphTools(vm: EditorViewModel, glyphs: List<String>, sticker: Boolean) = ToolRow {
    glyphs.forEach { glyph ->
        Tool(glyph) { vm.add(legacyGlyph(glyph, sticker)) }
    }
}

private val vsStyles = listOf(
    Triple("Fire", 0xffff651f, 0xff60050f), Triple("Neon", 0xff6c38ff, 0xff190a54),
    Triple("Electric", 0xff36d5fa, 0xff12327d), Triple("Gold", 0xfff7cc67, 0xff81521c),
    Triple("Black & Gold", 0xff624820, 0xff07080d), Triple("Premium Shield", 0xff8e6c42, 0xff17244b),
    Triple("Lightning", 0xff6295ff, 0xff520e89), Triple("Red vs Blue", 0xffd11f43, 0xff1462da),
    Triple("Purple Neon", 0xffa93eee, 0xff5c136e), Triple("Classic Competition", 0xffc93964, 0xff421642),
    Triple("Modern Election", 0xff0a936d, 0xff12302c), Triple("Metallic Gold", 0xffb17834, 0xff412a18),
)

@Composable
fun VsTools(document: PosterDocument, vm: EditorViewModel) = ToolRow {
    vsStyles.forEach { (label, accent, shadow) ->
        OutlinedButton(onClick = {
            val existing = document.layers.lastOrNull { it.kind == LayerKind.VS }
            if (existing == null) vm.add(PosterLayer(kind = LayerKind.VS, name = "$label VS", text = "VS",
                style = label, width = 190f, height = 130f, bold = true, accent = accent, strokeColor = shadow))
            else {
                vm.layer(existing.id) { it.copy(name = "$label VS", style = label, accent = accent, strokeColor = shadow) }
                vm.select(existing.id)
            }
        }, contentPadding = PaddingValues(0.dp)) {
            Column(Modifier.background(Brush.linearGradient(listOf(Color(accent), Color(shadow))), RoundedCornerShape(18.dp)).padding(12.dp)) {
                Text("VS", color = Color.White, style = MaterialTheme.typography.titleLarge)
                Text(label, color = Color.White)
            }
        }
    }
}

@Composable
fun CanvasTools(document: PosterDocument, vm: EditorViewModel) {
    var title by remember(document.id, document.title) { mutableStateOf(document.title) }
    OutlinedTextField(title, { title = it.take(100) }, label = { Text("Design name") }, modifier = Modifier.fillMaxWidth())
    Tool("Save name") { if (title.isNotBlank()) vm.edit { it.copy(title = title.trim()) } }
    var customWidth by remember(document.id, document.width) { mutableStateOf(document.width.toString()) }
    var customHeight by remember(document.id, document.height) { mutableStateOf(document.height.toString()) }
    OutlinedTextField(customWidth, { customWidth = it.filter(Char::isDigit).take(4) }, label = { Text("Custom width (px)") })
    OutlinedTextField(customHeight, { customHeight = it.filter(Char::isDigit).take(4) }, label = { Text("Custom height (px)") })
    val w = customWidth.toIntOrNull()
    val h = customHeight.toIntOrNull()
    Button(onClick = { if (w != null && h != null) vm.edit { it.copy(width = w, height = h) } },
        enabled = w != null && h != null && w in 128..8192 && h in 128..8192) { Text("Apply custom size") }
    ToolRow {
        legacyCanvasPresets.forEach { preset ->
            FilterChip(
                selected = document.width == preset.width && document.height == preset.height,
                onClick = { vm.edit { it.copy(width = preset.width, height = preset.height) } },
                label = { Text(preset.title) },
            )
        }
    }
}

@Composable
internal fun GradientStudio(current: Backdrop, apply: (Backdrop) -> Unit) {
    var control by remember { mutableStateOf("Start Color") }
    ToolRow {
        listOf("Start Color", "End Color", "Middle Color", "Gradient Angle").forEach { name ->
            FilterChip(control == name, { control = name }, label = { Text(name) })
        }
    }
    ToolRow {
        FilterChip(!current.radial, { apply(current.copy(radial = false, image = null)) }, label = { Text("Linear") })
        FilterChip(current.radial, { apply(current.copy(radial = true, image = null)) }, label = { Text("Radial") })
    }
    when (control) {
        "Start Color" -> ColorHexEditor("Start color", current.top) { apply(current.copy(top = it, image = null)) }
        "End Color" -> ColorHexEditor("End color", current.bottom) { apply(current.copy(bottom = it, image = null)) }
        "Middle Color" -> {
            Tool(if (current.middle == null) "Add middle color" else "Remove middle color") {
                apply(current.copy(middle = if (current.middle == null) 0xffd4af37 else null, image = null))
            }
            current.middle?.let { color -> ColorHexEditor("Middle color", color) { apply(current.copy(middle = it, image = null)) } }
        }
        "Gradient Angle" -> if (!current.radial) Adjustment("Gradient angle", current.angle, 0f..360f) { apply(current.copy(angle = it, image = null)) }
            else Text("Choose Linear to adjust the angle.")
    }
}


internal val textToolSections = listOf("Edit Text", "Fonts", "Font Size", "Text Color", "Text Gradient", "Text Background", "Text Styles", "3D Extrusion", "Extrusion Color", "Double Outline", "Outer Outline Color", "Outline Width", "Outline Color", "Shadow Blur", "Shadow Color", "Shadow X", "Shadow Y", "Text Alignment", "Vertical Alignment", "Text Direction", "Text Case", "Text Width", "Text Height", "Letter Spacing", "Line Spacing", "Text Padding")
internal val photoToolSections = listOf("Photo Mask", "Photo Border", "Brightness", "Contrast", "Saturation", "Warmth", "Crop Zoom", "Crop X", "Crop Y", "Shadow Blur")
internal val commonToolSections = listOf("Resize", "Rotation", "Opacity", "Position X", "Position Y", "Canvas Alignment", "Rename Layer")

@Composable
internal fun NamedLayerTool(section: String, layer: PosterLayer, vm: EditorViewModel, pick: (String) -> Unit) {
    if (layer.locked) return
    fun update(change: (PosterLayer) -> PosterLayer) = vm.layer(layer.id, change)
    when (section) {
        "Edit Text" -> {
var text by remember(layer.id, layer.text) { mutableStateOf(layer.text) }
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.takeCodePoints(800) },
            label = { Text("Text") },
            supportingText = { Text(text.codePointCount(0, text.length).toString() + "/800 characters") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            minLines = 2,
            maxLines = 5,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = { update { it.copy(text = text) } }, enabled = text != layer.text) { Text("Apply text") }
        }
        "Fonts" -> {
Text("Android font families")
        ToolRow {
            nativeTextFonts.forEach { (title, font) ->
                FilterChip(
                    selected = layer.fontAsset == null && layer.font == font,
                    onClick = { update { it.copy(font = font, fontAsset = null) } },
                    label = { Text(title) },
                )
            }
        }
        Text(if (layer.fontAsset == null) "Legacy-compatible fonts" else "Imported font active")
        ToolRow {
            // These older labels map to a smaller set of Android families; keep them as
            // one-tap compatibility aliases instead of showing several chips as selected.
            legacyTextFonts.forEach { (title, font) ->
                Tool(title) { update { it.copy(font = font, fontAsset = null) } }
            }
            Tool("Import font") { pick("font:${layer.id}") }
            if (layer.fontAsset != null) Tool("Use system font") {
                update { it.copy(font = "sans-serif", fontAsset = null) }
            }
        }
        }
        "Text Alignment" -> {
Text("Horizontal alignment")
        ToolRow {
            listOf("Start" to "start", "Center" to "center", "End" to "end").forEach { (label, value) ->
                FilterChip(layer.textAlign == value, { update { it.copy(textAlign = value) } }, label = { Text(label) })
            }
        }
        }
        "Text Direction" -> {
Text("Text direction")
        ToolRow {
            listOf("Auto" to "auto", "Left to right" to "ltr", "Right to left" to "rtl").forEach { (label, value) ->
                FilterChip(layer.textDirection == value, { update { it.copy(textDirection = value) } }, label = { Text(label) })
            }
        }
        }
        "Vertical Alignment" -> {
Text("Vertical alignment")
        ToolRow {
            listOf("Top" to "top", "Center" to "center", "Bottom" to "bottom").forEach { (label, value) ->
                FilterChip(layer.verticalTextAlign == value, { update { it.copy(verticalTextAlign = value) } }, label = { Text(label) })
            }
        }
        }
        "Text Case" -> {
Text("Text case")
        ToolRow {
            listOf("Original" to "original", "UPPERCASE" to "uppercase", "lowercase" to "lowercase", "Title case" to "title").forEach { (label, value) ->
                FilterChip(layer.textCase == value, { update { it.copy(textCase = value) } }, label = { Text(label) })
            }
        }
        }
        "Text Styles" -> {
ToolRow {
            legacyTextPresets.forEach { preset -> Tool(preset.title) { update(preset::applyTo) } }
        }
        Text("Modern text styles")
        ToolRow {
            modernTextPresets.forEach { preset -> Tool(preset.title) { update(preset::applyTo) } }
        }
        }
        "Text Background" -> {
Text("Text background")
            BackgroundTools { backdrop -> update { it.copy(backdrop = backdrop) } }
            Adjustment("Background roundness", layer.textBackgroundRadius, 0f..140f) { value ->
                update { it.copy(textBackgroundRadius = value) }
            }
            Text("Original text background styles")
            ToolRow {
                legacyTextBackgrounds.forEach { original ->
                    Tool(original.title) { update { it.copy(backdrop = original.backdrop) } }
                }
                Tool("Remove background") { update { it.copy(backdrop = Backdrop(), textBackgroundRadius = 0f) } }
            }
        }
        "Text Color" -> {
Text("Text fill color")
            Swatches(legacyTextColors) { color -> update { it.copy(color = color) } }
            ColorHexEditor("Custom text color", layer.color) { color -> update { it.copy(color = color) } }
        }
        "Text Gradient" -> {
Text("Gradient text accent")
            Swatches { color -> update { it.copy(accent = color) } }
            Tool("Use solid text fill") { update { it.copy(accent = 0L) } }
            ColorHexEditor("Gradient accent color", layer.accent.takeIf { it != 0L } ?: 0xff64e5fb) { color ->
                update { it.copy(accent = color) }
            }
        }
        "Outline Color" -> {
Text("Outline color")
            Swatches(legacyTextStrokeColors + swatches.filterNot(legacyTextStrokeColors::contains)) { color ->
                update { it.copy(strokeColor = color) }
            }
            ColorHexEditor("Custom outline color", layer.strokeColor) { color ->
                update { it.copy(strokeColor = color) }
            }
        }
        "Shadow Color" -> {
Text("Shadow color")
        Swatches { color -> update { it.copy(shadowColor = color) } }
        ColorHexEditor("Custom shadow color", layer.shadowColor ?: layer.strokeColor) { color ->
            update { it.copy(shadowColor = color) }
        }
        }
        "Photo Mask" -> {
Text("Photo mask")
        ToolRow {
            listOf("Rectangle", "Oval", "Rounded", "Shield", "Heart").forEach { mask ->
                FilterChip(layer.photoMask == mask, { update { it.copy(photoMask = mask) } }, label = { Text(mask) })
            }
        }
        }
        "Canvas Alignment" -> {
Text("Smart canvas alignment")
    ToolRow {
        Tool("Left") { update { it.alignToCanvas(horizontal = "left") } }
        Tool("Center H") { update { it.alignToCanvas(horizontal = "center") } }
        Tool("Right") { update { it.alignToCanvas(horizontal = "right") } }
        Tool("Top") { update { it.alignToCanvas(vertical = "top") } }
        Tool("Center V") { update { it.alignToCanvas(vertical = "center") } }
        Tool("Bottom") { update { it.alignToCanvas(vertical = "bottom") } }
    }
    ToolRow {
        Tool("Center on canvas") { update { it.alignToCanvas(horizontal = "center", vertical = "center") } }
    }
        }
        "Font Size" -> Adjustment("Font Size", layer.fontSize, 12f..260f) { v -> update { it.copy(fontSize = v) } }
        "Text Width" -> Adjustment("Text Width", layer.width, 120f..1200f) { v -> update { it.copy(width = v) } }
        "Text Height" -> Adjustment("Text Height", layer.height, 80f..900f) { v -> update { it.copy(height = v) } }
        "Line Spacing" -> Adjustment("Line Spacing", layer.lineSpacing, .5f..2.5f) { v -> update { it.copy(lineSpacing = v) } }
        "Letter Spacing" -> Adjustment("Letter Spacing", layer.letterSpacing, -.08f..0.20f) { v -> update { it.copy(letterSpacing = v) } }
        "Text Padding" -> Adjustment("Text Padding", layer.textPadding, 0f..60f) { v -> update { it.copy(textPadding = v) } }
        "3D Extrusion" -> Adjustment("3D Extrusion", layer.extrusion, 0f..24f) { v -> update { it.copy(extrusion = v) } }
        "Double Outline" -> Adjustment("Double Outline", layer.outerStroke, 0f..16f) { v -> update { it.copy(outerStroke = v) } }
        "Outline Width" -> Adjustment("Outline Width", layer.stroke, 0f..22f) { v -> update { it.copy(stroke = v) } }
        "Shadow Blur" -> Adjustment("Shadow Blur", layer.shadow, 0f..22f) { v -> update { it.copy(shadow = v) } }
        "Shadow X" -> Adjustment("Shadow X", layer.shadowOffsetX, -30f..30f) { v -> update { it.copy(shadowOffsetX = v) } }
        "Shadow Y" -> Adjustment("Shadow Y", layer.shadowOffsetY, -30f..30f) { v -> update { it.copy(shadowOffsetY = v) } }
        "Resize" -> Adjustment("Resize", layer.scale, .15f..6f) { v -> update { it.copy(scale = v) } }
        "Rotation" -> Adjustment("Rotation", layer.rotation, -360f..360f) { v -> update { it.copy(rotation = v) } }
        "Opacity" -> Adjustment("Opacity", layer.opacity, 0f..1f) { v -> update { it.copy(opacity = v) } }
        "Position X" -> Adjustment("Position X", layer.x, 0f..1200f) { v -> update { it.copy(x = v) } }
        "Position Y" -> Adjustment("Position Y", layer.y, 0f..900f) { v -> update { it.copy(y = v) } }
        "Brightness" -> Adjustment("Brightness", layer.brightness, -90f..90f) { v -> update { it.copy(brightness = v) } }
        "Contrast" -> Adjustment("Contrast", layer.contrast, .2f..2f) { v -> update { it.copy(contrast = v) } }
        "Saturation" -> Adjustment("Saturation", layer.saturation, 0f..2f) { v -> update { it.copy(saturation = v) } }
        "Warmth" -> Adjustment("Warmth", layer.warmth, -55f..55f) { v -> update { it.copy(warmth = v) } }
        "Crop Zoom" -> Adjustment("Crop Zoom", layer.cropZoom, .2f..4f) { v -> update { it.copy(cropZoom = v) } }
        "Crop X" -> Adjustment("Crop X", layer.cropX, -1f..1f) { v -> update { it.copy(cropX = v) } }
        "Crop Y" -> Adjustment("Crop Y", layer.cropY, -1f..1f) { v -> update { it.copy(cropY = v) } }
        "Extrusion Color" -> ColorHexEditor("Extrusion Color", layer.extrusionColor) { v -> update { it.copy(extrusionColor = v) } }
        "Outer Outline Color" -> ColorHexEditor("Outer Outline Color", layer.outerStrokeColor) { v -> update { it.copy(outerStrokeColor = v) } }
        "Photo Border" -> {
            Swatches { v -> update { it.copy(strokeColor = v, stroke = it.stroke.coerceAtLeast(4f)) } }
            ColorHexEditor("Border color", layer.strokeColor) { v -> update { it.copy(strokeColor = v, stroke = it.stroke.coerceAtLeast(4f)) } }
            Adjustment("Border width", layer.stroke, 0f..22f) { v -> update { it.copy(stroke = v) } }
        }
        "Rename Layer" -> {
            var name by remember(layer.id, layer.name) { mutableStateOf(layer.name) }
            OutlinedTextField(name, { name = it.take(80) }, label = { Text("Layer name") })
            Tool("Rename") { if (name.isNotBlank()) update { it.copy(name = name.trim()) } }
        }
    }
}
