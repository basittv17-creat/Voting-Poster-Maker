package com.awisogera.votingpostermaker

import kotlin.math.roundToInt

internal data class CanvasPreset(val title: String, val width: Int, val height: Int)

internal val legacyCanvasPresets = listOf(
    CanvasPreset("1280 × 1100", 1280, 1100),
    CanvasPreset("1:1 Square", 1080, 1080),
    CanvasPreset("4:3 Landscape", 1200, 900),
    CanvasPreset("3:4 Portrait", 900, 1200),
    CanvasPreset("16:9 Landscape", 1280, 720),
    CanvasPreset("9:16 Story / Reel", 720, 1280),
    CanvasPreset("3:2 Landscape", 1200, 800),
    CanvasPreset("2:3 Portrait", 800, 1200),
    CanvasPreset("5:4 Landscape", 1250, 1000),
    CanvasPreset("4:5 Portrait", 960, 1200),
    CanvasPreset("21:9 Wide", 1260, 540),
)

internal data class LegacyTextPreset(
    val title: String,
    val background: Backdrop,
    val fill: Long,
    val outline: Long,
    val glow: Long,
    val font: String,
) {
    fun applyTo(layer: PosterLayer): PosterLayer = layer.copy(
        backdrop = background,
        color = fill,
        accent = 0,
        strokeColor = outline,
        stroke = (layer.fontSize * .065f).roundToInt().coerceAtLeast(3) / 2f,
        shadow = 9f,
        shadowColor = glow,
        font = font,
        fontAsset = null,
        bold = true,
    )
}

internal val legacyTextPresets = listOf(
    LegacyTextPreset("Royal Gold", Backdrop(0xff3b2100, 0xfff8d35a), 0xfffff5bd, 0xff4b1600, 0xff120800, "serif"),
    LegacyTextPreset("Neon Purple", Backdrop(0xff16002e, 0xffa100ff), 0xffffffff, 0xff28004b, 0xffed5cff, "sans-serif-black"),
    LegacyTextPreset("Fire Red", Backdrop(0xff380000, 0xffff3b12), 0xfffff3d6, 0xff520000, 0xffff8a00, "sans-serif-condensed"),
    LegacyTextPreset("Ice Blue", Backdrop(0xff001b3b, 0xff00b9ff), 0xffffffff, 0xff002447, 0xff76eaff, "sans-serif-black"),
    LegacyTextPreset("Emerald", Backdrop(0xff002e1b, 0xff00a86b), 0xfffff4b8, 0xff003522, 0xff72ffbd, "serif"),
    LegacyTextPreset("Carbon Gold", Backdrop(0xff080808, 0xffb8860b), 0xffffe9a0, 0xff151515, 0xffffce42, "sans-serif-condensed"),
    LegacyTextPreset("Royal Red", Backdrop(0xff35000d, 0xffc40035), 0xffffffff, 0xff37000a, 0xffff4668, "serif"),
    LegacyTextPreset("Cyber", Backdrop(0xff001b21, 0xff00b8b8), 0xffe8ffff, 0xff00282d, 0xff00ffff, "sans-serif-black"),
)


/** HTML Text Style's seven dedicated outline swatches. */
internal val legacyTextStrokeColors: List<Long> = listOf(
    0xffffffff, 0xff000000, 0xffef4444, 0xfffacc15,
    0xff22c55e, 0xff3b82f6, 0xffec4899,
)

/** Keep all legacy font labels. Android maps unavailable WebView family names
 * to the closest platform typefaces; an imported font remains selectable. */
/** Native Android typeface families; these are platform family names, not Web-font aliases. */
internal val nativeTextFonts: List<Pair<String, String>> = listOf(
    "System Sans" to "sans-serif",
    "Sans Light" to "sans-serif-light",
    "Sans Medium" to "sans-serif-medium",
    "Sans Black" to "sans-serif-black",
    "Sans Condensed" to "sans-serif-condensed",
    "Serif" to "serif",
    "Monospace" to "monospace",
    "Casual" to "casual",
    "Small Caps" to "sans-serif-smallcaps",
)

internal val legacyTextFonts: List<Pair<String, String>> = listOf(
    "Arial" to "sans-serif",
    "Georgia" to "serif",
    "Verdana" to "sans-serif",
    "Tahoma" to "sans-serif",
    "Courier New" to "monospace",
    "Times New Roman" to "serif",
    "Impact" to "sans-serif-condensed",
    "Trebuchet MS" to "sans-serif",
    "Comic Sans MS" to "casual",
)

internal data class ModernTextPreset(
    val title: String,
    val background: Backdrop,
    val fill: Long,
    val accent: Long,
    val outline: Long,
    val glow: Long,
    val font: String,
) {
    fun applyTo(layer: PosterLayer): PosterLayer = layer.copy(
        backdrop = background,
        color = fill,
        accent = accent,
        strokeColor = outline,
        stroke = (layer.fontSize * .075f).coerceIn(3f, 16f),
        shadow = 12f,
        shadowColor = glow,
        font = font,
        fontAsset = null,
        bold = true,
        letterSpacing = .015f,
    )
}

internal val modernTextPresets = listOf(
    ModernTextPreset("Silver Chrome", Backdrop(0xff101820, 0xff46515d), 0xfff5f7fa, 0xffb9c8d6, 0xff1a2632, 0xffe0f4ff, "sans-serif-black"),
    ModernTextPreset("Rose Gold", Backdrop(0xff2c0f20, 0xffa75b60), 0xfffff0d8, 0xfff3b6a2, 0xff5a1f2a, 0xffffc8a8, "serif"),
    ModernTextPreset("Sapphire", Backdrop(0xff051c42, 0xff1165c0), 0xffe8f5ff, 0xff55d6ff, 0xff06244c, 0xff5cc8ff, "sans-serif-black"),
    ModernTextPreset("Emerald Glow", Backdrop(0xff032f28, 0xff0c8b64), 0xfff0fff4, 0xff6bffb1, 0xff034c37, 0xff5bffb2, "sans-serif-black"),
    ModernTextPreset("Violet Luxe", Backdrop(0xff170b35, 0xff6d35a5), 0xfff5eaff, 0xffd2a8ff, 0xff31105b, 0xffe1aaff, "serif"),
    ModernTextPreset("Crimson Fire", Backdrop(0xff3a0813, 0xffc52c3f), 0xfffff0e8, 0xffffa078, 0xff590c19, 0xffff7048, "sans-serif-condensed"),
)

internal data class DecorativeFramePreset(
    val title: String,
    val style: String,
    val primary: Long,
    val secondary: Long,
)

internal val decorativeFramePresets = listOf(
    DecorativeFramePreset("Royal Gold", "royal_gold", 0xffffd777, 0xff7b4b12),
    DecorativeFramePreset("Neon Cyan", "neon_cyan", 0xff58edff, 0xff233c9a),
    DecorativeFramePreset("Emerald", "emerald", 0xffa8f0c6, 0xff0e6046),
    DecorativeFramePreset("Royal Violet", "royal_violet", 0xffd1b2ff, 0xff452080),
    DecorativeFramePreset("Crimson", "crimson", 0xffffa1ad, 0xff71152d),
    DecorativeFramePreset("Silver", "silver", 0xffeef4ff, 0xff4d5c70),
    DecorativeFramePreset("Tagda #2: Royal Clash", "tagda_royal_clash", 0xffffd45f, 0xffa65b10),
    DecorativeFramePreset("Tagda #3: Neon Battle", "tagda_neon_battle", 0xff40cfff, 0xffa155ff),
)

internal data class BadgeStickerPreset(
    val title: String,
    val background: Backdrop,
    val fill: Long,
    val accent: Long,
    val outline: Long,
    val glow: Long,
) {
    fun create(): PosterLayer = PosterLayer(
        kind = LayerKind.STICKER,
        name = title,
        text = title,
        x = 600f,
        y = 330f,
        width = if (title.length > 12) 560f else 460f,
        height = 170f,
        style = "badge",
        backdrop = background,
        color = fill,
        accent = accent,
        stroke = 5f,
        strokeColor = outline,
        shadow = 12f,
        shadowColor = glow,
        fontSize = 56f,
        bold = true,
        letterSpacing = .02f,
    )
}

internal val modernBadgeStickers = listOf(
    BadgeStickerPreset("VOTE NOW", Backdrop(0xff092b54, 0xff176bc5), 0xffffffff, 0xffa5f3fc, 0xffffd166, 0xff38bdf8),
    BadgeStickerPreset("TEAM A", Backdrop(0xff521019, 0xffc43b4b), 0xffffffff, 0xffffc2c8, 0xffffe0a3, 0xffff5268),
    BadgeStickerPreset("TEAM B", Backdrop(0xff102b61, 0xff2676cf), 0xffffffff, 0xffa5ddff, 0xffffd166, 0xff52a8ff),
    BadgeStickerPreset("WINNER", Backdrop(0xff54320a, 0xffd39b2d), 0xfffff8df, 0xffffe28a, 0xff6a3f0a, 0xffffc84a),
    BadgeStickerPreset("SUPPORT", Backdrop(0xff064c42, 0xff0f9a72), 0xffffffff, 0xffa7f3d0, 0xffd1fae5, 0xff34d399),
    BadgeStickerPreset("LEADER", Backdrop(0xff27134f, 0xff7542b5), 0xffffffff, 0xffe9d5ff, 0xfff5d0fe, 0xffc084fc),
    BadgeStickerPreset("PEOPLE'S CHOICE", Backdrop(0xff282d3b, 0xff697386), 0xffffffff, 0xffffe0a3, 0xfff8fafc, 0xff94a3b8),
    BadgeStickerPreset("TOP CANDIDATE", Backdrop(0xff40152a, 0xffa52c5d), 0xffffffff, 0xffffc5df, 0xffffe4a8, 0xfffb7185),
)

/** The dedicated fifteen text-color swatches from main's Text Color toolbar. */
internal val legacyTextColors: List<Long> = listOf(
    0xffffffff, 0xff000000, 0xffef4444, 0xfff97316, 0xfffacc15,
    0xff22c55e, 0xff06b6d4, 0xff3b82f6, 0xff8b5cf6, 0xffec4899,
    0xff7dd3fc, 0xffa3e635, 0xff78350f, 0xff64748b, 0xfffda4af,
)

/** Exact ten CSS 135-degree text background color pairs from the shipped HTML editor. */
internal data class LegacyTextBackground(val title: String, val backdrop: Backdrop)

internal val legacyTextBackgrounds = listOf(
    LegacyTextBackground("Style 1", Backdrop(0xffff416c, 0xffff4b2b)),
    LegacyTextBackground("Style 2", Backdrop(0xff141e30, 0xff243b55)),
    LegacyTextBackground("Style 3", Backdrop(0xff11998e, 0xff38ef7d)),
    LegacyTextBackground("Style 4", Backdrop(0xff7f00ff, 0xffe100ff)),
    LegacyTextBackground("Style 5", Backdrop(0xfff7971e, 0xffffd200)),
    LegacyTextBackground("Style 6", Backdrop(0xff232526, 0xff414345)),
    LegacyTextBackground("Style 7", Backdrop(0xffee0979, 0xffff6a00)),
    LegacyTextBackground("Style 8", Backdrop(0xff396afc, 0xff2948ff)),
    LegacyTextBackground("Style 9", Backdrop(0xff42275a, 0xff734b6d)),
    LegacyTextBackground("Style 10", Backdrop(0xffc31432, 0xff240b36)),
)

internal fun legacyGlyph(glyph: String, sticker: Boolean): PosterLayer {
    val size = if (sticker) 230f else 72f
    return PosterLayer(
        kind = LayerKind.STICKER,
        name = glyph,
        text = glyph,
        x = 600f,
        y = if (sticker) 330f else 250f,
        width = size * if (glyph == "🍼💧") 2.5f else 1.56f,
        height = size * 1.56f,
        fontSize = size,
    )
}
