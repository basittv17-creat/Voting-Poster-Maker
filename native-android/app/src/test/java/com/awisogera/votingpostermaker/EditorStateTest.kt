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

    @Test fun everyTemplateHasAnIndependentStableId() {
        assertEquals(50, Templates.all.size)
        assertEquals(50, Templates.all.map { it.id }.toSet().size)
        assertEquals(10, Templates.all.map { it.family }.toSet().size)
        assertEquals("election-battle", Templates["missing"].id)
    }
}
