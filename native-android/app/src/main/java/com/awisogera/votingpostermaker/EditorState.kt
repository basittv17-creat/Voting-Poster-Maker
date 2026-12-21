package com.awisogera.votingpostermaker

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class Side { A, B }
enum class Align { LEFT, CENTER, RIGHT }
enum class Font { SYSTEM, SERIF, BOLD, CONDENSED }

data class Lettering(
    val text: String = "",
    val color: Int? = null,
    val size: Float = 1f,
    val font: Font = Font.BOLD,
    val align: Align = Align.CENTER,
    val outline: Boolean = false,
    val shadow: Boolean = true,
)

data class Candidate(
    val original: String? = null,
    val cutout: String? = null,
    val useCutout: Boolean = true,
    val x: Float = 0f,
    val y: Float = 0f,
    val zoom: Float = 1f,
    val name: Lettering = Lettering(),
) {
    val visible: String? get() = cutout?.takeIf { useCutout } ?: original
    fun move(dx: Float, dy: Float, scale: Float) = copy(
        x = (x + dx).coerceIn(-.48f, .48f),
        y = (y + dy).coerceIn(-.48f, .48f),
        zoom = (zoom * scale).coerceIn(.5f, 4f),
    )
}

data class TextLayer(
    val id: String = UUID.randomUUID().toString(),
    val style: Lettering = Lettering(),
    val x: Float = .5f,
    val y: Float = .89f,
)

data class EditorState(
    val template: String = "election-battle",
    val a: Candidate = Candidate(),
    val b: Candidate = Candidate(),
    val text: List<TextLayer> = emptyList(),
    val activeSide: Side = Side.A,
    val autoRemove: Boolean = false,
    val namePanel: Side? = null,
    val stack: String = "[]",
) {
    operator fun get(side: Side) = if (side == Side.A) a else b

    fun update(side: Side, candidate: Candidate) =
        if (side == Side.A) copy(a = candidate, activeSide = side)
        else copy(b = candidate, activeSide = side)

    /** Swap photo assets and their editing settings, leaving each candidate name on its side. */
    fun swapPhotos(): EditorState {
        val nextA = a.copy(
            original = b.original, cutout = b.cutout, useCutout = b.useCutout,
            x = b.x, y = b.y, zoom = b.zoom,
        )
        val nextB = b.copy(
            original = a.original, cutout = a.cutout, useCutout = a.useCutout,
            x = a.x, y = a.y, zoom = a.zoom,
        )
        return copy(a = nextA, b = nextB)
    }

    /** Exchange only the candidate names; photos and all photo settings stay in place. */
    fun swapNames(): EditorState = copy(
        a = a.copy(name = b.name),
        b = b.copy(name = a.name),
    )
}

internal object StateCodec {
    fun encode(state: EditorState): String = JSONObject()
        .put("schema", 1).put("stack", state.stack)
        .put("template", state.template)
        .put("a", candidate(state.a))
        .put("b", candidate(state.b))
        .put("activeSide", state.activeSide.name)
        .put("autoRemove", state.autoRemove)
        .putOpt("namePanel", state.namePanel?.name)
        .put("text", JSONArray(state.text.map {
            JSONObject().put("id", it.id).put("style", style(it.style))
                .put("x", it.x.toDouble()).put("y", it.y.toDouble())
        })).toString()

    fun decode(data: String): EditorState {
        val root = JSONObject(data)
        require(root.optInt("schema", 1) == 1)
        val layers = root.optJSONArray("text") ?: JSONArray()
        return EditorState(
            stack = root.optString("stack","[]"),
            template = root.optString("template", "election-battle"),
            a = candidate(root.optJSONObject("a") ?: JSONObject()),
            b = candidate(root.optJSONObject("b") ?: JSONObject()),
            text = (0 until minOf(layers.length(), 24)).mapNotNull { index ->
                layers.optJSONObject(index)?.let {
                    TextLayer(it.optString("id", UUID.randomUUID().toString()),
                        style(it.optJSONObject("style") ?: JSONObject()),
                        it.number("x", .5f, .12f, .88f), it.number("y", .89f, .06f, .94f))
                }
            }.distinctBy { it.id },
            activeSide = root.enum("activeSide", Side.A),
            autoRemove = root.optBoolean("autoRemove"),
            namePanel = Side.entries.firstOrNull { it.name == root.optString("namePanel") },
        )
    }

    private fun candidate(value: Candidate) = JSONObject()
        .putOpt("original", value.original).putOpt("cutout", value.cutout)
        .put("useCutout", value.useCutout).put("x", value.x.toDouble())
        .put("y", value.y.toDouble()).put("zoom", value.zoom.toDouble())
        .put("name", style(value.name))

    private fun candidate(value: JSONObject) = Candidate(
        value.asset("original"), value.asset("cutout"), value.optBoolean("useCutout", true),
        value.number("x", 0f, -.48f, .48f), value.number("y", 0f, -.48f, .48f),
        value.number("zoom", 1f, .5f, 4f),
        style(value.optJSONObject("name") ?: JSONObject()),
    )

    private fun style(value: Lettering) = JSONObject().put("text", value.text)
        .putOpt("color", value.color).put("size", value.size.toDouble()).put("font", value.font.name)
        .put("align", value.align.name).put("outline", value.outline).put("shadow", value.shadow)

    private fun style(value: JSONObject) = Lettering(
        value.optString("text").take(480), value.optInt("color").takeIf { value.has("color") },
        value.number("size", 1f, .5f, 2f), value.enum("font", Font.BOLD),
        value.enum("align", Align.CENTER), value.optBoolean("outline"), value.optBoolean("shadow", true),
    )

    private inline fun <reified E : Enum<E>> JSONObject.enum(name: String, fallback: E) =
        enumValues<E>().firstOrNull { it.name == optString(name) } ?: fallback

    private fun JSONObject.asset(name: String) = optString(name).takeIf { it.matches(ASSET_KEY) }

    private fun JSONObject.number(name: String, fallback: Float, min: Float, max: Float) =
        optDouble(name, fallback.toDouble()).toFloat().takeIf(Float::isFinite)?.coerceIn(min, max) ?: fallback

    val ASSET_KEY = Regex("[A-Za-z0-9_-]{1,128}")
}

internal fun EditorState.layers(): List<JSONObject> {
    val list = JSONArray(stack)
    val saved = (0 until list.length()).map { list.getJSONObject(it) }
    val ids = listOf("Background","Frame A","Photo A","Name A","Frame B","Photo B","Name B","VS") + text.map { it.id }
    return saved.filter { it.getString("source") in ids || it.has("logo") } +
        ids.filter { id -> saved.none { it.getString("id")==id } }.map {
            JSONObject().put("source",it).put("id",it)
        }
}
internal fun EditorState.withLayers(items: List<JSONObject>) = copy(stack=JSONArray(items).toString())
internal fun EditorState.logos() = layers().mapNotNull { it.optString("logo").takeIf(StateCodec.ASSET_KEY::matches) }
