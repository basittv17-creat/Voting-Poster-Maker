package com.awisogera.votingpostermaker

import android.graphics.RectF

internal object PosterDimensions {
    const val WIDTH = 1030
    const val HEIGHT = 961
    const val THUMBNAIL_WIDTH = 224
    const val THUMBNAIL_HEIGHT = 209
    const val ART_UNITS = 1000f
}

internal enum class Family { BATTLE, LAUREL, ROYAL, STUDIO, SPLIT, MEDALS, CIVIC, MOSAIC, NEON, EDITORIAL, SIGNATURE }
internal enum class Frame { ROUND, CUT, ARCH, OVAL, TICKET }

internal data class Template(
    val id: String,
    val label: String,
    val family: Family,
    val edition: Int,
    val left: Int,
    val right: Int,
    val accent: Int,
) {
    val light = family == Family.STUDIO || family == Family.EDITORIAL
    val frame = when (family) {
        Family.BATTLE, Family.SPLIT -> listOf(Frame.ROUND, Frame.CUT, Frame.ARCH, Frame.TICKET, Frame.OVAL)
        Family.LAUREL, Family.MEDALS -> listOf(Frame.OVAL, Frame.ARCH, Frame.ROUND, Frame.CUT, Frame.TICKET)
        Family.ROYAL, Family.CIVIC -> listOf(Frame.ARCH, Frame.CUT, Frame.TICKET, Frame.OVAL, Frame.ROUND)
        Family.SIGNATURE -> listOf(Frame.ROUND)[edition]
        else -> Frame.entries
    }[edition]

    fun slot(side: Side): RectF {
        if (family == Family.SIGNATURE) {
            return if (side == Side.A) RectF(54f, 205f, 451f, 828f)
            else RectF(549f, 205f, 946f, 828f)
        }
        val margin = when (family) {
            Family.MEDALS, Family.LAUREL -> 75f
            Family.STUDIO, Family.EDITORIAL -> 49f
            else -> 58f
        } + (edition % 3) * 6f
        val inner = if (family == Family.SPLIT || family == Family.NEON) 435f else 449f
        // Larger portrait windows use most of the available vertical space.
        val top = when (family) {
            Family.MEDALS, Family.LAUREL -> 226f
            Family.EDITORIAL, Family.MOSAIC -> 212f
            else -> 218f
        } + (edition / 2) * 4f
        val bottom = 835f
        return if (side == Side.A) RectF(margin, top, inner, bottom)
        else RectF(1000f - inner, top, 1000f - margin, bottom)
    }

    // Name plates sit close to the enlarged photo windows near the poster's lower edge.
    fun plate(side: Side): RectF {
        val photoSlot = slot(side)
        val top = if (family == Family.SIGNATURE) 846f else 847f
        return RectF(photoSlot.left, top, photoSlot.right, 950f)
    }
}

internal object Templates {
    private fun colors(hex: String) = hex.split(' ').map { 0xff000000.toInt() or it.toInt(16) }
    private fun group(family: Family, vararg entries: Pair<String, String>): List<Template> =
        entries.mapIndexed { index, (id, palette) ->
            val (a, b, c) = colors(palette)
            Template(id, id.split('-').joinToString(" ") { it.replaceFirstChar(Char::uppercaseChar) },
                family, index, a, b, c)
        }

    val all = group(Family.BATTLE,
        "election-battle" to "114fd7 c32322 ffac44",
        "thunder-clash" to "08698b a6283a ffdf97",
        "tagda-muqabla" to "182b91 941345 ffe286",
        "copper-arena" to "125365 942817 ffaa6a",
        "fire-and-ice" to "0666a4 b54112 ffdcaf",
    ) + group(Family.LAUREL,
        "emerald-laurel" to "075a41 0b312a f5ce73",
        "jasmine-honor" to "234e28 727027 e9db9e",
        "olive-council" to "394d1b 283628 cbbc7c",
        "teal-victory" to "006b62 154854 f8d955",
        "grand-wreath" to "254e3e 39371d e9b665",
    ) + group(Family.ROYAL,
        "royal-crown" to "3e1d75 742463 fbd16d",
        "amethyst-court" to "4f2086 263876 d7bbff",
        "velvet-chamber" to "662945 431836 f8c597",
        "sapphire-palace" to "1d3682 162659 f5d695",
        "royal-onyx" to "33313f 594133 f9cc8d",
    ) + group(Family.STUDIO,
        "white-studio" to "283042 aea3ac 252832",
        "porcelain-duel" to "496c85 b77755 253359",
        "linen-ballot" to "557c66 a18453 524d28",
        "ink-and-sand" to "20263b a79077 463b34",
        "rose-quartz" to "56384e a76579 7c355a",
    ) + group(Family.SPLIT,
        "split-light" to "1e57b9 ba2031 f9ebc8",
        "solar-eclipse" to "172344 b15e2b ffe673",
        "night-and-day" to "3f3b83 985e6a ffd9a7",
        "aurora-rift" to "07745d 4438ac 84ffdb",
        "crimson-horizon" to "204461 9f2247 ffafaa",
    ) + group(Family.MEDALS,
        "gold-medal" to "40532a 745424 ffde83",
        "silver-finals" to "4d597d 38495d dbeaff",
        "bronze-trophy" to "743e25 4d283c ffba75",
        "opal-championship" to "206d70 5f397c c8fff4",
        "platinum-award" to "414956 756998 f5edff",
    ) + group(Family.CIVIC,
        "civic-ballot" to "2d5890 bb4047 ffe4af",
        "public-voice" to "116873 374481 bcfce9",
        "town-hall" to "1f4c3b 9d5637 ffe1a2",
        "people-decide" to "3b376e 8c4368 ffecb7",
        "community-vote" to "2d6665 466943 d6ffac",
    ) + group(Family.MOSAIC,
        "prism-debate" to "2f47a3 893978 ffc86c",
        "triangular-assembly" to "156865 9f5438 b2ffda",
        "spectrum-duel" to "253d87 932558 ffd0e1",
        "midnight-facets" to "31478e 364571 9ff2fd",
        "desert-geometry" to "75452e 754954 ffe3ae",
    ) + group(Family.NEON,
        "neon-face-off" to "3053ec b121b2 92f2ff",
        "cyber-ballot" to "006b87 7c2ab2 a8fffa",
        "luminous-debate" to "1853b5 ca242e ff92c5",
        "acid-pulse" to "3e6922 533687 daff82",
        "electric-violet" to "803ee0 27549d e1bcff",
    ) + group(Family.EDITORIAL,
        "editorial-vote" to "1f4b68 9e4936 272a35",
        "ballot-broadsheet" to "293751 706656 273241",
        "assembly-journal" to "356048 996334 283a36",
        "council-edition" to "46375e 95445b 51354e",
        "public-record" to "36455c 77605a 392c37",
    ) + group(Family.SIGNATURE,
        "royal-signature" to "0b2d78 5b159b f6c85c")

    private val byId = all.associateBy(Template::id)
    operator fun get(id: String) = byId[id] ?: all.first()
}
