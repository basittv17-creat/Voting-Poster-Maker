package com.awisogera.votingpostermaker

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class PosterDocumentTest {
    @Test fun defaultVotingTemplateIncludesEditableABVSAndNameplates() {
        val document = templates(PosterMode.VOTING).first().create(PosterMode.VOTING)
        assertEquals(setOf("A", "B"), document.layers.filter { it.kind == LayerKind.PHOTO }.mapNotNull { it.slot }.toSet())
        assertEquals(1, document.layers.count { it.kind == LayerKind.VS && it.text == "VS" })
        assertEquals(setOf("A nameplate", "B nameplate"), document.layers
            .filter { it.kind == LayerKind.TEXT && it.name.endsWith("nameplate") }
            .map { it.name }.toSet())
        assertEquals("Candidate A", document.layers.first { it.name == "A nameplate" }.text)
        assertEquals("Candidate B", document.layers.first { it.name == "B nameplate" }.text)
    }

    @Test fun changingALeavesBIntact() {
        val document = templates(PosterMode.VOTING).first().create(PosterMode.VOTING)
        val (a, b) = document.layers
        val updated = document.updateLayer(a.id) {
            it.copy(asset = "a-original", cutout = "a-cutout", backdrop = Backdrop(0xffa00000))
        }
        assertEquals(b, updated.layers[1])
        assertEquals("a-cutout", updated.layers[0].cutout)
        assertNotEquals(document.background, updated.layers[0].backdrop)
    }

    @Test fun originalFramesSwitchInPlaceWithoutLosingPhotosTextOrStickers() {
        val initial = templates(PosterMode.VOTING).first().create(PosterMode.VOTING)
        val a = initial.layers.first { it.slot == "A" }
        val b = initial.layers.first { it.slot == "B" }
        val extra = PosterLayer(kind = LayerKind.TEXT, name = "Urdu", text = "اپنا ووٹ",
            x = 610f, y = 777f)
        val design = initial.copy(layers = initial.layers.map {
            when (it.id) { a.id -> it.copy(asset = "portrait-a", cutout = "mask-a", x = it.x + 20f)
                b.id -> it.copy(asset = "portrait-b")
                else -> it }
        } + extra)
        val framed = design.switchVotingFrame("tagda_muqabla")
        assertEquals("tagda_muqabla", framed.layers.first { it.kind == LayerKind.FRAME }.style)
        assertEquals(1, framed.layers.count { it.name == "Legacy divider" })
        assertEquals(extra, framed.layers.first { it.id == extra.id })
        assertEquals("portrait-a", framed.layers.first { it.id == a.id }.asset)
        assertEquals("mask-a", framed.layers.first { it.id == a.id }.cutout)
        assertEquals("portrait-b", framed.layers.first { it.id == b.id }.asset)
        val changed = framed.switchVotingFrame("green_gold")
        assertEquals("green_gold", changed.layers.first { it.kind == LayerKind.FRAME }.style)
        assertEquals(extra, changed.layers.first { it.id == extra.id })
        val plain = changed.switchVotingFrame(null)
        assertTrue(plain.layers.none { it.kind == LayerKind.FRAME || it.name == "Legacy divider" })
        assertEquals(design.layers, plain.layers)
        assertEquals(plain, plain.switchVotingFrame(null))
    }

    @Test fun originalFontNamesAndStrokePaletteHaveTheirOwnControls() {
        assertEquals(
            listOf("Arial", "Georgia", "Verdana", "Tahoma", "Courier New",
                "Times New Roman", "Impact", "Trebuchet MS", "Comic Sans MS"),
            legacyTextFonts.map { it.first },
        )
        assertTrue(legacyTextFonts.all { it.second.isNotBlank() })
        assertEquals(listOf(0xffffffff, 0xff000000, 0xffef4444, 0xfffacc15,
            0xff22c55e, 0xff3b82f6, 0xffec4899), legacyTextStrokeColors)
        assertEquals(7, legacyTextStrokeColors.distinct().size)
    }

    @Test fun allOriginalTextColorsAreAvailable() {
        assertEquals(15, legacyTextColors.size)
        assertEquals(0xffffffff, legacyTextColors.first())
        assertEquals(0xfffda4af, legacyTextColors.last())
        assertEquals(15, legacyTextColors.distinct().size)
    }

    @Test fun legacyPhotoResetRecentersOnlyItsOriginalABSlot() {
        for (template in templates(PosterMode.VOTING).take(3)) {
            val initial = template.create(PosterMode.VOTING)
            val a = initial.layers.first { it.slot == "A" }
            val b = initial.layers.first { it.slot == "B" }
            val moved = initial.updateLayer(a.id) {
                it.copy(x = 555f, y = 700f, scale = 2f, rotation = 45f,
                    flipX = true, cropZoom = 2f, asset = "a-photo")
            }
            val reset = moved.resetPhotoToSlot(a.id)
            val resetA = reset.layers.first { it.id == a.id }
            assertEquals(b, reset.layers.first { it.id == b.id })
            assertEquals(a.x, resetA.x, 0f)
            assertEquals(a.y, resetA.y, 0f)
            assertEquals(1f, resetA.scale, 0f)
            assertEquals(0f, resetA.rotation, 0f)
            assertEquals("a-photo", resetA.asset)
        }
    }

    @Test fun quickPhotoFlipAndResetAreReversibleWithoutChangingTheOtherSlot() {
        val initial = templates(PosterMode.VOTING).first().create(PosterMode.VOTING)
        val (a, b) = initial.layers
        val changed = initial.updateLayer(a.id) {
            it.copy(flipX = true, flipY = true, cropZoom = 2.5f,
                cropX = .4f, cropY = -.2f, rotation = 90f, scale = 1.6f)
        }
        assertEquals(b, changed.layers[1])
        val restored = changed.updateLayer(a.id) { it.resetPhotoTransform() }
        val fixed = restored.layers.first { it.id == a.id }
        assertEquals(b, restored.layers[1])
        assertEquals(a, fixed)
    }

    @Test fun extraOfflineTemplatesKeepExistingLegacyTemplates() {
        val voting = templates(PosterMode.VOTING)
        assertTrue(voting.any { it.name == "Green & Gold" && it.frame == "green_gold" })
        assertTrue(voting.any { it.name == "Tagda Muqabla #1" && it.frame == "tagda_muqabla" })
        assertTrue(voting.any { it.name == "Teal Community Vote" })
        assertTrue(voting.any { it.name == "Copper vs Navy" })
        assertTrue(templates(PosterMode.SINGLE).any { it.name == "Emerald Event" })
        val vote = voting.first { it.name == "Teal Community Vote" }.create(PosterMode.VOTING)
        assertEquals(listOf("A", "B"), vote.layers.filter { it.kind == LayerKind.PHOTO }.map { it.slot })
    }

    @Test fun copiedPhotoRetainsEditsWithoutTakingTheOriginalSlot() {
        val original = PosterLayer(
            kind = LayerKind.PHOTO, name = "A photo", slot = "A",
            asset = "portrait", cutout = "mask", rotation = 15f, x = 1195f, y = 895f,
        )
        val duplicate = original.duplicate()
        assertNotEquals(original.id, duplicate.id)
        assertNull(duplicate.slot)
        assertEquals(original.asset, duplicate.asset)
        assertEquals(original.cutout, duplicate.cutout)
        assertEquals(original.rotation, duplicate.rotation, 0f)
        assertEquals(1200f, duplicate.x, 0f)
        assertEquals(900f, duplicate.y, 0f)
        assertEquals("A", original.slot)
    }

    @Test fun rotationAndTopmostOrderAffectHitTesting() {
        val base = PosterLayer(kind = LayerKind.TEXT, name = "Rotated", width = 300f, height = 80f, rotation = 90f)
        val top = base.copy(id = "top")
        val document = PosterDocument(PosterMode.SINGLE, layers = listOf(base, top))
        assertEquals(top, document.hit(600f, 575f))
        assertNull(document.hit(725f, 450f))
        assertEquals(base, document.copy(layers = listOf(base, top.copy(locked = true))).hit(600f, 575f))
    }

    @Test fun persistedDocumentRetainsUrduAndSelection() {
        val layer = PosterLayer(kind = LayerKind.TEXT, name = "Headline",
            text = "اپنا ووٹ ضرور ڈالیں\nپاکستان زندہ باد", rotation = 15f)
        val document = PosterDocument(PosterMode.SINGLE, selectedId = layer.id, layers = listOf(layer))
        assertEquals(document, Json.decodeFromString<PosterDocument>(Json.encodeToString(document)))
    }

    @Test fun allTenOriginalTextBackgroundsAreRestoredAndSerializable() {
        assertEquals(10, legacyTextBackgrounds.size)
        assertEquals(10, legacyTextBackgrounds.map { it.backdrop }.distinct().size)
        assertEquals(0xffff416c, legacyTextBackgrounds.first().backdrop.top)
        assertEquals(0xffff4b2b, legacyTextBackgrounds.first().backdrop.bottom)
        assertEquals(0xffc31432, legacyTextBackgrounds.last().backdrop.top)
        assertEquals(0xff240b36, legacyTextBackgrounds.last().backdrop.bottom)
        val text = PosterLayer(kind = LayerKind.TEXT, name = "Urdu", text = "پاکستان")
        for (item in legacyTextBackgrounds) {
            val styled = text.copy(backdrop = item.backdrop)
            assertEquals(text.id, styled.id)
            assertEquals(styled, Json.decodeFromString<PosterLayer>(Json.encodeToString(styled)))
        }
    }

    @Test fun legacyPresetsRetainOriginalCanvasAndSeparateOutlineGlow() {
        assertEquals(11, legacyCanvasPresets.size)
        assertEquals(CanvasPreset("1280 × 1100", 1280, 1100), legacyCanvasPresets.first())
        assertEquals(11, legacyCanvasPresets.map { it.width to it.height }.distinct().size)
        assertEquals(8, legacyTextPresets.size)
        val neon = legacyTextPresets.first { it.title == "Neon Purple" }
        val layer = PosterLayer(kind = LayerKind.TEXT, name = "Urdu", text = "ووٹ", fontAsset = "custom")
        val styled = neon.applyTo(layer)
        assertEquals(layer.id, styled.id)
        assertEquals(layer.text, styled.text)
        assertEquals(0xff28004b, styled.strokeColor)
        assertEquals(0xffed5cff, styled.shadowColor)
        assertNull(styled.fontAsset)
        assertEquals(styled, Json.decodeFromString<PosterLayer>(Json.encodeToString(styled)))
    }


    @Test fun typographyDirectionAlignmentCaseAndFitSettingsRoundTrip() {
        val layer = PosterLayer(
            kind = LayerKind.TEXT,
            name = "Urdu headline",
            text = "vote now\nپاکستان",
            textDirection = "rtl",
            verticalTextAlign = "bottom",
            textCase = "uppercase",
            autoFitText = true,
            textPadding = 18f,
            textBackgroundRadius = 42f,
            shadowOffsetX = -5f,
            shadowOffsetY = 8f,
        )
        assertEquals("VOTE NOW\nپاکستان", layer.displayText())
        assertEquals("Vote Now\nپاکستان", layer.copy(textCase = "title").displayText())
        assertEquals("vote now\nپاکستان", layer.copy(textCase = "original").displayText())
        assertEquals(layer, Json.decodeFromString<PosterLayer>(Json.encodeToString(layer)))
    }

    @Test fun nativeFontFamiliesAreDistinctAndroidFamilies() {
        assertTrue(nativeTextFonts.size >= 8)
        assertEquals(nativeTextFonts.size, nativeTextFonts.map { it.second }.distinct().size)
        assertTrue(nativeTextFonts.any { it.second == "sans-serif-black" })
        assertTrue(nativeTextFonts.any { it.second == "monospace" })
    }

    @Test fun modernTextPresetsAndLetterSpacingAreSerializable() {
        assertEquals(6, modernTextPresets.size)
        assertEquals(6, modernTextPresets.map { it.title }.distinct().size)
        val original = PosterLayer(kind = LayerKind.TEXT, name = "Urdu", text = "پاکستان",
            fontSize = 92f, letterSpacing = .12f)
        val styled = modernTextPresets.first { it.title == "Silver Chrome" }.applyTo(original)
        assertEquals(original.id, styled.id)
        assertEquals(original.text, styled.text)
        assertEquals(.015f, styled.letterSpacing, 0f)
        assertEquals(styled, Json.decodeFromString<PosterLayer>(Json.encodeToString(styled)))
    }

    @Test fun advancedTextFormattingSerializesAndResetPreservesContentAndPlacement() {
        val original = PosterLayer(
            kind = LayerKind.TEXT,
            name = "Urdu headline",
            text = "پاکستان · Vote 2026",
            x = 420f,
            y = 370f,
            width = 920f,
            height = 260f,
            strikethrough = true,
            textDirection = "rtl",
            verticalTextAlign = "bottom",
            textCase = "uppercase",
            autoFitText = true,
            textPadding = 18f,
            textBackgroundRadius = 24f,
            shadowOffsetX = -6f,
            shadowOffsetY = 9f,
        )
        assertEquals(original, Json.decodeFromString<PosterLayer>(Json.encodeToString(original)))
        val reset = original.resetTextStyle()
        assertEquals(original.text, reset.text)
        assertEquals(original.x, reset.x, 0f)
        assertEquals(original.y, reset.y, 0f)
        assertEquals(original.width, reset.width, 0f)
        assertEquals(original.height, reset.height, 0f)
        assertFalse(reset.strikethrough)
        assertEquals("auto", reset.textDirection)
        assertEquals("center", reset.verticalTextAlign)
        assertEquals("original", reset.textCase)
        assertFalse(reset.autoFitText)
        assertEquals(6f, reset.textPadding, 0f)
    }

    @Test fun caseTransformDoesNotMutateOriginalUrduOrEnglishText() {
        val layer = PosterLayer(kind = LayerKind.TEXT, name = "Mixed", text = "پاکستان Vote 2026")
        assertEquals("پاکستان VOTE 2026", layer.copy(textCase = "uppercase").displayText())
        assertEquals("پاکستان vote 2026", layer.copy(textCase = "lowercase").displayText())
        assertEquals("پاکستان Vote 2026", layer.text)
    }

    @Test fun unicodeTextLimitNeverSplitsASurrogatePair() {
        assertEquals("A😀", "A😀B".takeCodePoints(2))
        assertEquals("Vote 😀", "Vote 😀 پاکستان".takeCodePoints(6))
        assertEquals("", "پاکستان".takeCodePoints(0))
    }

    @Test fun modernFramesReplaceEachOtherWithoutChangingPhotoAssetsOrLegacyGeometry() {
        val original = templates(PosterMode.VOTING).first().create(PosterMode.VOTING)
        val a = original.layers.first { it.slot == "A" }
        val b = original.layers.first { it.slot == "B" }
        val populated = original.updateLayer(a.id) { it.copy(asset = "a.png", cutout = "a-mask.png") }
            .updateLayer(b.id) { it.copy(asset = "b.png") }
        val gold = populated.applyDecorativeFrame("royal_gold")
        assertEquals(1, gold.layers.count { it.kind == LayerKind.FRAME && it.style == "royal_gold" })
        assertEquals("a.png", gold.layers.first { it.id == a.id }.asset)
        assertEquals("a-mask.png", gold.layers.first { it.id == a.id }.cutout)
        assertEquals("b.png", gold.layers.first { it.id == b.id }.asset)
        val cyan = gold.applyDecorativeFrame("neon_cyan")
        assertEquals(1, cyan.layers.count { it.kind == LayerKind.FRAME && it.style in decorativeFramePresets.map { preset -> preset.style } })
        assertEquals("neon_cyan", cyan.layers.last().style)
        val plain = cyan.removeDecorativeFrame()
        assertTrue(plain.layers.none { it.kind == LayerKind.FRAME && it.style in decorativeFramePresets.map { preset -> preset.style } })
        assertEquals(gold.layers.filterNot { it.kind == LayerKind.FRAME && it.style == "royal_gold" },
            plain.layers.filterNot { it.kind == LayerKind.FRAME && it.style in decorativeFramePresets.map { preset -> preset.style } })
    }

    @Test fun twoAdditionalTagdaMuqablaFramesKeepBothEditablePortraits() {
        assertTrue(decorativeFramePresets.any { it.title == "Tagda #2: Royal Clash" && it.style == "tagda_royal_clash" })
        assertTrue(decorativeFramePresets.any { it.title == "Tagda #3: Neon Battle" && it.style == "tagda_neon_battle" })
        val original = templates(PosterMode.VOTING).first().create(PosterMode.VOTING)
        val a = original.layers.first { it.slot == "A" }
        val b = original.layers.first { it.slot == "B" }
        val populated = original.updateLayer(a.id) { it.copy(asset = "a-photo", cutout = "a-mask") }
            .updateLayer(b.id) { it.copy(asset = "b-photo") }
        val royal = populated.applyDecorativeFrame("tagda_royal_clash")
        assertEquals("tagda_royal_clash", royal.layers.last { it.kind == LayerKind.FRAME }.style)
        val neon = royal.applyDecorativeFrame("tagda_neon_battle")
        assertEquals(1, neon.layers.count { it.kind == LayerKind.FRAME && it.style in decorativeFramePresets.map { item -> item.style } })
        assertEquals("tagda_neon_battle", neon.layers.last { it.kind == LayerKind.FRAME }.style)
        assertEquals("a-photo", neon.layers.first { it.id == a.id }.asset)
        assertEquals("a-mask", neon.layers.first { it.id == a.id }.cutout)
        assertEquals("b-photo", neon.layers.first { it.id == b.id }.asset)
    }

    @Test fun modernBadgeStickerPackHasDistinctEditableLayers() {
        assertTrue(modernBadgeStickers.size >= 8)
        assertEquals(modernBadgeStickers.size, modernBadgeStickers.map { it.title }.distinct().size)
        val sticker = modernBadgeStickers.first().create()
        assertEquals(LayerKind.STICKER, sticker.kind)
        assertEquals("badge", sticker.style)
        assertTrue(sticker.text.isNotBlank())
        assertTrue(sticker.backdrop.top != sticker.backdrop.bottom)
    }

    @Test fun stickerAndEmojiKeepSeparateLegacyPlacementAndSize() {
        val sticker = legacyGlyph("⭐", sticker = true)
        val emoji = legacyGlyph("😀", sticker = false)
        assertEquals(600f, sticker.x, 0f)
        assertEquals(600f, emoji.x, 0f)
        assertEquals(330f, sticker.y, 0f)
        assertEquals(250f, emoji.y, 0f)
        assertEquals(230f, sticker.fontSize, 0f)
        assertEquals(72f, emoji.fontSize, 0f)
        assertTrue(legacyGlyph("🍼💧", sticker = true).width > sticker.width)
    }


    @Test fun removingOrReplacingASelectedFrameClearsTheDanglingSelection() {
        val original = templates(PosterMode.VOTING).first().create(PosterMode.VOTING)
        val legacy = original.switchVotingFrame("green_gold")
        val legacyFrame = legacy.layers.first { it.kind == LayerKind.FRAME }
        assertNull(legacy.copy(selectedId = legacyFrame.id).switchVotingFrame(null).selectedId)

        val modern = original.applyDecorativeFrame("royal_gold")
        val modernFrame = modern.layers.first { it.kind == LayerKind.FRAME }
        assertNull(modern.copy(selectedId = modernFrame.id).removeDecorativeFrame().selectedId)
        assertNull(modern.copy(selectedId = modernFrame.id).applyDecorativeFrame("neon_cyan").selectedId)
    }

    @Test fun duplicatedProjectsRemapEveryLayerIdAndKeepSharedAssets() {
        val source = templates(PosterMode.VOTING).first().create(PosterMode.VOTING)
        val selectedSource = source.copy(selectedId = source.layers.first().id)
        val duplicate = selectedSource.duplicateProject()
        assertNotEquals(selectedSource.id, duplicate.id)
        assertEquals(selectedSource.title + " copy", duplicate.title)
        assertEquals(selectedSource.layers.size, duplicate.layers.size)
        assertEquals(0, selectedSource.layers.map { it.id }.toSet().intersect(duplicate.layers.map { it.id }.toSet()).size)
        assertEquals(selectedSource.layers.map { it.asset }, duplicate.layers.map { it.asset })
        assertEquals(selectedSource.layers.map { it.slot }, duplicate.layers.map { it.slot })
        assertEquals(duplicate.layers.first().id, duplicate.selectedId)
    }

    @Test fun smartAlignmentAccountsForRotationAndScale() {
        val layer = PosterLayer(
            kind = LayerKind.TEXT,
            name = "Rotated label",
            width = 300f,
            height = 100f,
            scale = 1.5f,
            rotation = 90f,
            x = 400f,
            y = 300f,
        )
        val aligned = layer.alignToCanvas(horizontal = "left", vertical = "bottom")
        assertEquals(75f, aligned.x, .01f)
        assertEquals(675f, aligned.y, .01f)
        assertEquals(600f, layer.alignToCanvas(horizontal = "center").x, .01f)
        assertEquals(450f, layer.alignToCanvas(vertical = "center").y, .01f)
    }

    @Test fun expandedNativeTemplateGalleryHasUniqueVotingAndSingleDesigns() {
        val voting = templates(PosterMode.VOTING)
        val single = templates(PosterMode.SINGLE)
        assertEquals(17, voting.size)
        assertEquals(10, single.size)
        assertEquals(voting.size, voting.map { it.name }.distinct().size)
        assertEquals(single.size, single.map { it.name }.distinct().size)
        assertTrue(voting.first { it.name == "Royal Gold Faceoff" }.defaultCompetitionLayout)
        assertEquals("MAKE IT COUNT", single.first { it.name == "Ocean Blue Announcement" }.title)
    }

    @Test fun premiumFieldsRoundTripAndTextResetClearsNewEffects() {
        val layer = PosterLayer(kind = LayerKind.TEXT, name = "Text", text = "اردو",
            outerStroke = 8f, extrusion = 12f, backdrop = Backdrop(0xff001122, 0xff334455, angle = 90f, radial = true, middle = 0xff445566))
        assertEquals(layer, Json.decodeFromString<PosterLayer>(Json.encodeToString(layer)))
        assertEquals(0f, layer.resetTextStyle().outerStroke, 0f)
        assertEquals(0f, layer.resetTextStyle().extrusion, 0f)
        val drawing = layer.copy(kind = LayerKind.SHAPE, style = "Freehand", drawing =
            listOf(DrawingStroke(listOf(DrawingPoint(1f, 2f), DrawingPoint(3f, 4f)), 0xffffffff, 10f)))
        assertEquals(drawing, Json.decodeFromString<PosterLayer>(Json.encodeToString(drawing)))
    }

    @Test fun swappingPhotosPreservesSlotsAndKeepsCutoutsWithTheirOriginal() {
        val original = templates(PosterMode.VOTING).first().create(PosterMode.VOTING)
        val a = original.layers.first { it.slot == "A" }
        val b = original.layers.first { it.slot == "B" }
        val populated = original.updateLayer(a.id) { it.copy(asset = "a", cutout = "a-mask") }
            .updateLayer(b.id) { it.copy(asset = "b", cropZoom = 2f) }
        val swapped = populated.swapVotingPhotos()
        assertEquals("b", swapped.layers.first { it.id == a.id }.asset)
        assertEquals("a-mask", swapped.layers.first { it.id == b.id }.cutout)
        assertEquals(a.x, swapped.layers.first { it.id == a.id }.x, 0f)
        assertEquals(populated, swapped.swapVotingPhotos())
    }

    @Test fun multiCandidateLayoutsHaveIndependentSlotsAndResetPositions() {
        for ((name, count) in listOf("Triple Competition" to 3, "Four-Way Competition" to 4)) {
            val document = templates(PosterMode.VOTING).first { it.name == name }.create(PosterMode.VOTING)
            val photos = document.layers.filter { it.kind == LayerKind.PHOTO }
            assertEquals(count, photos.size)
            assertEquals(count, photos.map { it.slot }.distinct().size)
            for (photo in photos) {
                val moved = document.updateLayer(photo.id) { it.copy(x = 600f, y = 200f) }
                assertEquals(photo, moved.resetPhotoToSlot(photo.id).layers.first { it.id == photo.id })
            }
        }
    }

    @Test fun votingGalleryCountsMatchIndependentPhotoSlots() {
        val voting = templates(PosterMode.VOTING)
        assertTrue(voting.any { it.photoCount(PosterMode.VOTING) == 2 })
        assertTrue(voting.any { it.photoCount(PosterMode.VOTING) == 4 })
        assertEquals(2, voting.first().photoCount(PosterMode.VOTING))
        for (template in voting) {
            assertEquals(template.photoCount(PosterMode.VOTING),
                template.create(PosterMode.VOTING).layers.count { it.kind == LayerKind.PHOTO && it.slot != null })
        }
    }
}
