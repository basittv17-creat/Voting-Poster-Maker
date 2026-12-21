package com.awisogera.votingpostermaker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EditorStateTest {
    @Test fun restoresBothCandidatesAndMultilingualLayers() {
        val a = Candidate("a-photo", "a-cutout", false, .12f, -.3f, 1.6f,
            Lettering("محمد علی", 0xffdd6212.toInt(), .9f, Font.SERIF, Align.RIGHT, true, false))
        val b = Candidate("b-photo", "b-cutout", true, -.12f, .09f, 2f, Lettering("अंजली शर्मा"))
        val original = EditorState(template = "royal-crown", a = a, b = b, autoRemove = true,
            activeSide = Side.B, namePanel = Side.B,
            text = listOf(TextLayer("text-one", Lettering("Vote\nووٹ\nमतदान"), .4f, .9f)))
        val restored = StateCodec.decode(StateCodec.encode(original))
        assertEquals(original, restored)
        assertEquals("a-photo", restored.a.visible)
        assertEquals("b-cutout", restored.b.visible)
        assertEquals(b, restored.update(Side.A, a.move(.1f, -.05f, 1.1f)).b)
        assertEquals(original.text, restored.copy(template = "neon-face-off").text)
    }

    @Test fun clampsLegacyAndOutOfBoundsState() {
        val state = StateCodec.decode("""{"a":{"original":"../file","zoom":41,"x":-9},
            "b":{"name":{"font":"MISSING","align":"MISSING"}}}""")
        assertNull(state.a.original)
        assertEquals(4f, state.a.zoom, 0f)
        assertEquals(-.48f, state.a.x, 0f)
        assertEquals(Font.BOLD, state.b.name.font)
        assertEquals(Align.CENTER, state.b.name.align)
        assertEquals(EditorState(), StateCodec.decode("{}"))
    }

    @Test fun candidatePhotoZoomIsIndependentAndClamped() {
        val initial = EditorState(
            a = Candidate(original = "photo-a"),
            b = Candidate(original = "photo-b"),
        )
        val zoomedA = initial.update(Side.A, initial.a.move(0f, 0f, 1.15f))
        assertEquals(1.15f, zoomedA.a.zoom, 0.001f)
        assertEquals(1f, zoomedA.b.zoom, 0f)

        val zoomedB = zoomedA.update(Side.B, zoomedA.b.move(0f, 0f, 1f / 1.15f))
        assertEquals(1.15f, zoomedA.a.zoom, 0.001f)
        assertEquals(1f / 1.15f, zoomedB.b.zoom, 0.001f)
        assertEquals(zoomedA.a, zoomedB.a)

        assertEquals(4f, initial.a.move(0f, 0f, 100f).zoom, 0f)
        assertEquals(.5f, initial.b.move(0f, 0f, .01f).zoom, 0f)
    }

    @Test fun everyTemplateHasAnIndependentStableId() {
        assertEquals(51, Templates.all.size)
        assertEquals(51, Templates.all.map { it.id }.toSet().size)
        assertEquals(11, Templates.all.map { it.family }.toSet().size)
        assertEquals("election-battle", Templates["missing"].id)
        assertEquals("royal-signature", Templates["royal-signature"].id)
    }

    @Test fun layerCopiesRetainOrderAndSettings() {
        val first = EditorState()
        val layers = first.layers().reversed()
        layers.first().put("alpha", 80).put("locked", true)
        val logo = org.json.JSONObject().put("id", "logo-id").put("source", "Logo").put("logo", "sq-image")
        val edited = first.withLayers(layers + logo)
        val restored = StateCodec.decode(StateCodec.encode(edited))
        assertEquals(edited, restored)
        assertEquals("VS", restored.layers().first().getString("id"))
        assertEquals(80, restored.layers().first().getInt("alpha"))
        assertEquals(listOf("sq-image"), restored.logos())
        assertEquals("Background", first.layers().first().getString("id"))
    }
}
