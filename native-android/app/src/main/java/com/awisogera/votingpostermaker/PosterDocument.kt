package com.awisogera.votingpostermaker

import kotlinx.serialization.Serializable
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@Serializable
enum class PosterMode(val title: String) { VOTING("Voting Poster"), SINGLE("Single Poster Design") }

@Serializable
enum class LayerKind { PHOTO, TEXT, SHAPE, STICKER, FRAME, VS }

@Serializable
data class Backdrop(
    val top: Long = 0, val bottom: Long = top, val image: String? = null,
    val angle: Float = 45f, val radial: Boolean = false, val middle: Long? = null,
)

@Serializable
data class DrawingPoint(val x: Float, val y: Float)

@Serializable
data class DrawingStroke(val points: List<DrawingPoint>, val color: Long, val width: Float)

@Serializable
data class PosterLayer(
    val id: String = UUID.randomUUID().toString(),
    val kind: LayerKind,
    val name: String,
    val x: Float = 600f,
    val y: Float = 450f,
    val width: Float = 400f,
    val height: Float = 200f,
    val scale: Float = 1f,
    val rotation: Float = 0f,
    val opacity: Float = 1f,
    val locked: Boolean = false,
    val visible: Boolean = true,
    val slot: String? = null,
    val asset: String? = null,
    val cutout: String? = null,
    val backdrop: Backdrop = Backdrop(),
    val text: String = "",
    val color: Long = 0xffffffff,
    val accent: Long = 0,
    val style: String = "",
    val font: String = "sans-serif",
    val fontAsset: String? = null,
    val fontSize: Float = 70f,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strikethrough: Boolean = false,
    val textAlign: String = "center",
    val lineSpacing: Float = 1f,
    val letterSpacing: Float = 0f,
    val stroke: Float = 0f,
    val strokeColor: Long = 0xff080d1b,
    val shadow: Float = 0f,
    val flipX: Boolean = false,
    val flipY: Boolean = false,
    val cropZoom: Float = 1f,
    val cropX: Float = 0f,
    val cropY: Float = 0f,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val warmth: Float = 0f,
    val vignette: Boolean = false,
    val shadowColor: Long? = null,
    // Defaults preserve compatibility with existing saved JSON designs.
    val textDirection: String = "auto",
    val verticalTextAlign: String = "center",
    val textCase: String = "original",
    val autoFitText: Boolean = false,
    val textPadding: Float = 6f,
    val textBackgroundRadius: Float = 0f,
    val shadowOffsetX: Float = 2f,
    val shadowOffsetY: Float = 3f,
    val outerStroke: Float = 0f,
    val outerStrokeColor: Long = 0xffffd166,
    val extrusion: Float = 0f,
    val extrusionColor: Long = 0xff4b3215,
    val photoMask: String = "Rectangle",
    val drawing: List<DrawingStroke> = emptyList(),
    val slotHomeX: Float? = null,
    val slotHomeY: Float? = null,
) {
    /** Render a case-transformed copy without changing the text saved by the user. */
    fun displayText(): String = when (textCase) {
        "uppercase" -> text.uppercase(Locale.ROOT)
        "lowercase" -> text.lowercase(Locale.ROOT)
        "title" -> {
            var wordStart = true
            buildString {
                text.forEach { character ->
                    if (character.isLetter()) {
                        append(if (wordStart) character.titlecase(Locale.ROOT) else character.toString())
                        wordStart = false
                    } else {
                        append(character)
                        if (character.isWhitespace()) wordStart = true
                    }
                }
            }
        }
        else -> text
    }

    /** Restore a photo's visible framing without deleting its original, mask or backdrop. */
    fun resetPhotoTransform(): PosterLayer = copy(
        scale = 1f, rotation = 0f, flipX = false, flipY = false,
        cropZoom = 1f, cropX = 0f, cropY = 0f,
    )

    /** Reset typography and text effects without changing the text or its placement. */
    fun resetTextStyle(): PosterLayer = copy(
        color = 0xffffffff,
        accent = 0L,
        backdrop = Backdrop(),
        font = "sans-serif",
        fontAsset = null,
        fontSize = 70f,
        bold = false,
        italic = false,
        underline = false,
        strikethrough = false,
        textAlign = "center",
        lineSpacing = 1f,
        letterSpacing = 0f,
        stroke = 0f,
        strokeColor = 0xff080d1b,
        shadow = 0f,
        shadowColor = null,
        textDirection = "auto",
        verticalTextAlign = "center",
        textCase = "original",
        autoFitText = false,
        textPadding = 6f,
        textBackgroundRadius = 0f,
        shadowOffsetX = 2f,
        shadowOffsetY = 3f,
        outerStroke = 0f, outerStrokeColor = 0xffffd166,
        extrusion = 0f, extrusionColor = 0xff4b3215,
    )

    fun duplicate(): PosterLayer = copy(
        id = UUID.randomUUID().toString(),
        slot = null,
        name = "$name copy",
        x = (x + 30f).coerceAtMost(1200f),
        y = (y + 30f).coerceAtMost(900f),
    )

    fun contains(px: Float, py: Float): Boolean {
        val angle = Math.toRadians(-rotation.toDouble())
        val dx = px - x
        val dy = py - y
        return kotlin.math.abs(dx * cos(angle) - dy * sin(angle)) <= width * scale / 2 &&
            kotlin.math.abs(dx * sin(angle) + dy * cos(angle)) <= height * scale / 2
    }
}

/** Align the rotated, scaled layer bounds to the native 1200 × 900 canvas. */
fun PosterLayer.alignToCanvas(horizontal: String? = null, vertical: String? = null): PosterLayer {
    val angle = Math.toRadians(rotation.toDouble())
    val halfWidth = ((abs(width * cos(angle)) + abs(height * sin(angle))) * scale / 2f).toFloat()
    val halfHeight = ((abs(width * sin(angle)) + abs(height * cos(angle))) * scale / 2f).toFloat()
    val alignedX = when (horizontal) {
        "left" -> halfWidth.coerceIn(0f, 600f)
        "center" -> 600f
        "right" -> (1200f - halfWidth).coerceIn(0f, 1200f)
        else -> x
    }
    val alignedY = when (vertical) {
        "top" -> halfHeight.coerceIn(0f, 450f)
        "center" -> 450f
        "bottom" -> (900f - halfHeight).coerceIn(0f, 900f)
        else -> y
    }
    return copy(x = alignedX, y = alignedY)
}

@Serializable
data class PosterDocument(
    val mode: PosterMode,
    val id: String = UUID.randomUUID().toString(),
    val title: String = mode.title,
    val width: Int = 1200,
    val height: Int = 900,
    val background: Backdrop = Backdrop(0xff101d42, 0xff29104d),
    val layers: List<PosterLayer> = emptyList(),
    val selectedId: String? = null,
) {
    val selected get() = layers.find { it.id == selectedId }
    fun hit(x: Float, y: Float): PosterLayer? =
        layers.asReversed().firstOrNull { it.visible && !it.locked && it.kind != LayerKind.FRAME && it.contains(x, y) }

    fun updateLayer(id: String, change: (PosterLayer) -> PosterLayer) =
        copy(layers = layers.map { if (it.id == id) change(it) else it })

    /** Duplicate a saved design while keeping its private media assets shared and safe. */
    fun swapVotingPhotos(): PosterDocument {
        val a = layers.firstOrNull { it.slot == "A" && it.kind == LayerKind.PHOTO } ?: return this
        val b = layers.firstOrNull { it.slot == "B" && it.kind == LayerKind.PHOTO } ?: return this
        if (a.locked || b.locked) return this
        fun transfer(target: PosterLayer, source: PosterLayer) = target.copy(
            asset = source.asset, cutout = source.cutout, cropZoom = source.cropZoom,
            cropX = source.cropX, cropY = source.cropY, flipX = source.flipX, flipY = source.flipY,
            brightness = source.brightness, contrast = source.contrast, saturation = source.saturation,
            warmth = source.warmth, vignette = source.vignette,
        )
        return copy(layers = layers.map { when (it.id) {
            a.id -> transfer(a, b)
            b.id -> transfer(b, a)
            else -> it
        } })
    }

    fun duplicateProject(): PosterDocument {
        val remappedIds = layers.associate { it.id to UUID.randomUUID().toString() }
        return copy(
            id = UUID.randomUUID().toString(),
            title = (title + " copy").take(100),
            layers = layers.map { layer -> layer.copy(id = remappedIds.getValue(layer.id)) },
            selectedId = selectedId?.let { remappedIds[it] },
        )
    }


    /** Change the exact legacy frame without deleting either portrait or its edits.
     *  Keeps layer IDs, masks, text, stickers and other user-created objects intact. */
    fun switchVotingFrame(style: String?): PosterDocument {
        if (mode != PosterMode.VOTING || style !in setOf(null, "green_gold", "tagda_muqabla") || layers.any { it.slot in listOf("C", "D") }) return this
        val previous = layers.firstOrNull { it.kind == LayerKind.FRAME &&
            it.style in setOf("green_gold", "tagda_muqabla") }?.style
        if (previous == style) return this
        val oldFramed = previous != null
        val newFramed = style != null
        val kept = layers.filterNot { layer ->
            (layer.kind == LayerKind.FRAME &&
                (layer.style in setOf("green_gold", "tagda_muqabla") ||
                    decorativeFramePresets.any { preset -> preset.style == layer.style })) ||
                (layer.kind == LayerKind.SHAPE && layer.name == "Legacy divider")
        }
        val slots = kept.filter { it.kind == LayerKind.PHOTO && it.slot in listOf("A", "B") }.map { photo ->
            val oldX = if (photo.slot == "A") (if (oldFramed) 320f else 310f) else (if (oldFramed) 880f else 890f)
            val newX = if (photo.slot == "A") (if (newFramed) 320f else 310f) else (if (newFramed) 880f else 890f)
            photo.copy(x = photo.x + newX - oldX, y = photo.y + (if (newFramed) 410f else 430f) -
                (if (oldFramed) 410f else 430f), height = if (newFramed) 680f else 610f)
        }
        val other = kept.filterNot { it.kind == LayerKind.PHOTO && it.slot in listOf("A", "B") }
        val divider = if (!newFramed) emptyList() else listOf(
            PosterLayer(kind = LayerKind.SHAPE, name = "Legacy divider",
                x = 590f, y = 410f, width = 7f, height = 680f, locked = true)
        )
        val frame = when (style) {
            "green_gold" -> listOf(PosterLayer(kind = LayerKind.FRAME, name = "Green & Gold",
                style = style, width = 1200f, height = 900f, locked = true))
            "tagda_muqabla" -> listOf(PosterLayer(kind = LayerKind.FRAME, name = "Tagda Muqabla #1",
                style = style, width = 1200f, height = 900f, locked = true))
            else -> emptyList()
        }
        val nextLayers = slots + divider + frame + other
        return copy(
            layers = nextLayers,
            selectedId = selectedId?.takeIf { id -> nextLayers.any { it.id == id } },
        )
    }

    /** Apply one of the additional vector-drawn frames without replacing photos or artwork. */
    fun applyDecorativeFrame(style: String): PosterDocument {
        if (mode != PosterMode.VOTING) return this
        val preset = decorativeFramePresets.firstOrNull { it.style == style } ?: return this
        val plain = switchVotingFrame(null)
        val kept = plain.layers.filterNot { layer ->
            layer.kind == LayerKind.FRAME && decorativeFramePresets.any { it.style == layer.style }
        }
        val frame = PosterLayer(
            kind = LayerKind.FRAME,
            name = preset.title,
            x = 600f,
            y = 450f,
            width = 1200f,
            height = 900f,
            style = preset.style,
            locked = true,
        )
        val nextLayers = kept + frame
        return plain.copy(
            layers = nextLayers,
            selectedId = plain.selectedId?.takeIf { id -> nextLayers.any { it.id == id } },
        )
    }

    fun removeDecorativeFrame(): PosterDocument {
        val nextLayers = layers.filterNot { layer ->
            layer.kind == LayerKind.FRAME && decorativeFramePresets.any { it.style == layer.style }
        }
        return copy(
            layers = nextLayers,
            selectedId = selectedId?.takeIf { id -> nextLayers.any { it.id == id } },
        )
    }

    /** Mirrors the original A/B Reset action: re-centre the photo in its slot,
     *  while keeping the imported original, cutout and backdrop intact.
     *  Advanced native flips/crop/rotation are reset as well. */
    fun resetPhotoToSlot(id: String): PosterDocument {
        val usesLegacyFrame = layers.any { it.kind == LayerKind.FRAME && it.style in setOf("green_gold", "tagda_muqabla") }
        return updateLayer(id) { layer ->
            if (layer.kind != LayerKind.PHOTO) layer else {
                val originalCenter = if (layer.slotHomeX != null && layer.slotHomeY != null) layer.slotHomeX to layer.slotHomeY else when (layer.slot) {
                    "A" -> (if (usesLegacyFrame) 320f else 310f) to (if (usesLegacyFrame) 410f else 430f)
                    "B" -> (if (usesLegacyFrame) 880f else 890f) to (if (usesLegacyFrame) 410f else 430f)
                    "Primary" -> 600f to 430f
                    else -> layer.x to layer.y
                }
                layer.resetPhotoTransform().copy(x = originalCenter.first, y = originalCenter.second)
            }
        }
    }
}

data class PosterTemplate(
    val name: String,
    val background: Backdrop,
    val frame: String? = null,
    val title: String? = null,
    val defaultCompetitionLayout: Boolean = false,
    val layout: String = "",
) {
    fun photoCount(mode: PosterMode): Int = when {
        mode == PosterMode.SINGLE -> 1
        layout == "triple" -> 3
        layout == "four" -> 4
        else -> 2
    }

    fun create(mode: PosterMode): PosterDocument {
        if (layout.isNotEmpty()) return createPremium(mode)
        val photos = if (mode == PosterMode.VOTING) listOf(
            photo("A", if (frame == null) 310f else 320f, 500f),
            photo("B", if (frame == null) 890f else 880f, 500f)
        ) else listOf(photo("Primary", 600f, 720f))
        val headline = title?.let {
            listOf(PosterLayer(kind = LayerKind.TEXT, name = "Headline", text = it, y = 805f,
                width = 1000f, height = 150f, bold = true))
        }.orEmpty()
        val frameLayer = frame?.let {
            listOf(PosterLayer(kind = LayerKind.FRAME, name = name, style = it,
                width = 1200f, height = 900f, locked = true))
        }.orEmpty()
        val divider = if (frame == null) emptyList() else listOf(
            PosterLayer(kind = LayerKind.SHAPE, name = "Legacy divider", x = 590f, y = 410f,
                width = 7f, height = 680f, locked = true)
        )
        val competitionLayers = if (mode == PosterMode.VOTING && defaultCompetitionLayout) listOf(
            PosterLayer(
                kind = LayerKind.SHAPE, name = "A badge", x = 130f, y = 180f,
                width = 108f, height = 108f, style = "Circle",
                color = 0xffd7263d, stroke = 5f, strokeColor = 0xffffd166,
            ),
            PosterLayer(
                kind = LayerKind.TEXT, name = "A label", text = "A", x = 130f, y = 180f,
                width = 100f, height = 100f, fontSize = 62f, bold = true,
                color = 0xffffffff, autoFitText = true,
            ),
            PosterLayer(
                kind = LayerKind.SHAPE, name = "B badge", x = 1070f, y = 180f,
                width = 108f, height = 108f, style = "Circle",
                color = 0xff2563eb, stroke = 5f, strokeColor = 0xffffd166,
            ),
            PosterLayer(
                kind = LayerKind.TEXT, name = "B label", text = "B", x = 1070f, y = 180f,
                width = 100f, height = 100f, fontSize = 62f, bold = true,
                color = 0xffffffff, autoFitText = true,
            ),
            PosterLayer(
                kind = LayerKind.VS, name = "VS", text = "VS", x = 600f, y = 430f,
                width = 180f, height = 126f, style = "Classic Competition",
                color = 0xffffffff, accent = 0xffffd166, strokeColor = 0xff4a154b,
                fontSize = 70f, bold = true,
            ),
            PosterLayer(
                kind = LayerKind.TEXT, name = "A nameplate", text = "Candidate A",
                x = 310f, y = 800f, width = 440f, height = 88f,
                backdrop = Backdrop(0xff173b73, 0xff0d1f42),
                color = 0xffffffff, fontSize = 44f, bold = true, autoFitText = true,
                textAlign = "center", verticalTextAlign = "center",
                textPadding = 10f, textBackgroundRadius = 20f,
            ),
            PosterLayer(
                kind = LayerKind.TEXT, name = "B nameplate", text = "Candidate B",
                x = 890f, y = 800f, width = 440f, height = 88f,
                backdrop = Backdrop(0xff6a1830, 0xffb42348),
                color = 0xffffffff, fontSize = 44f, bold = true, autoFitText = true,
                textAlign = "center", verticalTextAlign = "center",
                textPadding = 10f, textBackgroundRadius = 20f,
            ),
        ) else emptyList()
        return PosterDocument(
            mode,
            title = name,
            background = background,
            layers = photos + divider + frameLayer + headline + competitionLayers,
        )
    }

    private fun createPremium(mode: PosterMode): PosterDocument {
        val items = mutableListOf<PosterLayer>()
        val gold = 0xffffd166
        fun text(name: String, value: String, x: Float, y: Float, w: Float, h: Float, size: Float, plate: Boolean = false) =
            PosterLayer(kind = LayerKind.TEXT, name = name, text = value, x = x, y = y, width = w, height = h,
                fontSize = size, bold = true, autoFitText = true, color = 0xffffffff, stroke = 2f, strokeColor = 0xff101827,
                backdrop = if (plate) Backdrop(0xff1d2946, 0xff101827) else Backdrop(), textBackgroundRadius = 16f)
        fun portrait(slot: String, x: Float, y: Float, w: Float, h: Float, mask: String) =
            PosterLayer(kind = LayerKind.PHOTO, name = "$slot photo", slot = slot, x = x, y = y, width = w, height = h,
                slotHomeX = x, slotHomeY = y, photoMask = mask, stroke = 5f, strokeColor = gold)
        fun bar(x: Float, y: Float, w: Float, h: Float, color: Long) =
            PosterLayer(kind = LayerKind.SHAPE, name = "Decorative bar", x = x, y = y, width = w, height = h, style = "Rounded", color = color)
        items += text("Headline", title ?: name.uppercase(Locale.ROOT), 600f, 82f, 1080f, 125f, 72f)
        when (layout) {
            "triple", "four" -> {
                val count = if (layout == "triple") 3 else 4
                val cell = 1120f / count
                repeat(count) { index ->
                    val x = 40f + cell * (index + .5f)
                    val slot = ('A' + index).toString()
                    items += portrait(slot, x, 420f, cell - 22f, 450f, "Rounded")
                    items += text("$slot nameplate", "Candidate $slot", x, 705f, cell - 18f, 80f, 36f, true)
                }
                items += text("Footer", "COMPARE • CHOOSE", 600f, 825f, 1000f, 85f, 44f)
            }
            "result" -> {
                for ((index, slot) in listOf("A", "B").withIndex()) {
                    val y = 310f + 300f * index
                    items += portrait(slot, 245f, y, 320f, 245f, "Rounded")
                    items += text("$slot nameplate", "Candidate $slot", 775f, y - 68f, 650f, 75f, 48f, true)
                    items += text("$slot percentage", "— %", 775f, y + 35f, 650f, 110f, 76f)
                }
                items += text("Footer", "ENTER VERIFIED RESULTS", 600f, 830f, 1080f, 70f, 38f)
            }
            "winner" -> {
                items += portrait("Primary", 600f, 430f, 460f, 510f, "Oval")
                items += text("Award", "★ WINNER ★", 600f, 735f, 1000f, 100f, 72f, true)
                items += text("Name", "Name here", 600f, 840f, 1000f, 85f, 50f)
            }
            "spotlight" -> {
                items += portrait("Primary", 350f, 490f, 550f, 590f, "Shield")
                items += bar(850f, 340f, 360f, 15f, gold)
                items += text("Name", "YOUR NAME", 850f, 450f, 420f, 180f, 64f)
                items += text("Details", "Add details", 850f, 680f, 420f, 200f, 44f, true)
            }
            else -> {
                val mask = if (layout == "arena") "Shield" else if (layout == "diamond") "Oval" else "Rounded"
                items += portrait("A", 295f, 450f, 460f, 530f, mask)
                items += portrait("B", 905f, 450f, 460f, 530f, mask)
                items += PosterLayer(kind = LayerKind.VS, name = "VS", text = "VS", x = 600f, y = 450f,
                    width = 170f, height = 135f, color = 0xffffffff, accent = gold, strokeColor = 0xff292a55, bold = true)
                items += text("A nameplate", "Candidate A", 295f, 780f, 480f, 90f, 48f, true)
                items += text("B nameplate", "Candidate B", 905f, 780f, 480f, 90f, 48f, true)
                items += bar(600f, 860f, 650f, 10f, gold)
                frame?.let { style -> items += PosterLayer(kind = LayerKind.FRAME, name = name, style = style,
                    width = 1200f, height = 900f, locked = true) }
            }
        }
        return PosterDocument(mode, title = name, background = background, layers = items)
    }

    private fun photo(slot: String, x: Float, width: Float) =
        PosterLayer(kind = LayerKind.PHOTO, name = "$slot photo", x = x, y = if (frame == null) 430f else 410f,
            width = width, height = if (frame == null) 610f else 680f, slot = slot)
}

fun templates(mode: PosterMode): List<PosterTemplate> = if (mode == PosterMode.VOTING) listOf(
    PosterTemplate("Blue vs Purple", Backdrop(0xff101d42, 0xff29104d), defaultCompetitionLayout = true),
    PosterTemplate("Green & Gold", Backdrop(0xff092b20, 0xff726019), "green_gold"),
    PosterTemplate("Tagda Muqabla #1", Backdrop(0xffef67d2), "tagda_muqabla"),
    PosterTemplate("Red vs Blue", Backdrop(0xff521019, 0xff143d88), title = "CAST YOUR VOTE"),
    // Original offline color themes; the legacy frame and palettes remain available.
    PosterTemplate("Teal Community Vote", Backdrop(0xff064e4e, 0xff0f766e), title = "YOUR VOICE MATTERS"),
    PosterTemplate("Copper vs Navy", Backdrop(0xff9c5b27, 0xff152747), title = "THE CHOICE IS YOURS"),
    PosterTemplate("Royal Gold Faceoff", Backdrop(0xff121827, 0xff8a5a18), defaultCompetitionLayout = true),
    PosterTemplate("Crimson Showdown", Backdrop(0xff450a0a, 0xffb91c1c), defaultCompetitionLayout = true),
    PosterTemplate("Oceanic Rivalry", Backdrop(0xff082f49, 0xff0f766e), defaultCompetitionLayout = true),
    PosterTemplate("Purple Neon Vote", Backdrop(0xff1e1b4b, 0xff6b21a8), defaultCompetitionLayout = true),
    PosterTemplate("Tagda Muqabla #2 — Royal Clash", Backdrop(0xff101827, 0xff75511c, radial = true), frame = "tagda_royal_clash", layout = "diamond"),
    PosterTemplate("Tagda Muqabla #3 — Neon Battle", Backdrop(0xff101333, 0xff58259a, radial = true), frame = "tagda_neon_battle", layout = "arena"),
    PosterTemplate("Diamond Battle", Backdrop(0xff202b42, 0xff8492a6, middle = 0xff344766), layout = "diamond"),
    PosterTemplate("Electric Arena", Backdrop(0xff07192c, 0xff1258aa, radial = true), layout = "arena"),
    PosterTemplate("Triple Competition", Backdrop(0xff101827, 0xff12534d), layout = "triple"),
    PosterTemplate("Four-Way Competition", Backdrop(0xff191b35, 0xff634b92), layout = "four"),
    PosterTemplate("Result Announcement", Backdrop(0xff121b2e, 0xff385b79), title = "RESULTS", layout = "result"),
) else listOf(
    PosterTemplate("Midnight Portrait", Backdrop(0xff101d42, 0xff29104d)),
    PosterTemplate("Gold Campaign", Backdrop(0xff17101c, 0xff74541c), title = "YOUR CANDIDATE"),
    PosterTemplate("Electric Announcement", Backdrop(0xff13083a, 0xff1455a7), title = "COMING SOON"),
    PosterTemplate("Emerald Event", Backdrop(0xff063e37, 0xff24734b), title = "JOIN US"),
    PosterTemplate("Royal Gold Campaign", Backdrop(0xff17101c, 0xff74541c), title = "YOUR VOTE, YOUR FUTURE"),
    PosterTemplate("Crimson Spotlight", Backdrop(0xff3b0714, 0xffbe123c), title = "LEAD WITH PURPOSE"),
    PosterTemplate("Ocean Blue Announcement", Backdrop(0xff082f49, 0xff0369a1), title = "MAKE IT COUNT"),
    PosterTemplate("Violet Community Event", Backdrop(0xff1e1b4b, 0xff6d28d9), title = "TOGETHER WE RISE"),
    PosterTemplate("Winner Announcement", Backdrop(0xff14131b, 0xff94621e, radial = true), title = "CONGRATULATIONS", layout = "winner"),
    PosterTemplate("Cinematic Spotlight", Backdrop(0xff0d1a2a, 0xff194c74), title = "SPOTLIGHT", layout = "spotlight"),
)
