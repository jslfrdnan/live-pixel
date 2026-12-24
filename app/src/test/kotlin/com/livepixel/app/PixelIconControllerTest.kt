package com.livepixel.app

import com.livepixel.app.data.PixelIconBinding
import com.livepixel.app.data.ShortcutActionType
import com.livepixel.app.interactive.PixelIconController
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PixelIconControllerTest {

    @Test
    fun hitTestSelectsTopMostMatchingIconAndMissesEmptyArea() {
        val controller = PixelIconController()
        val bottom = PixelIconBinding(id = "a", normX = 0.5f, normY = 0.5f, sizeFraction = 0.2f)
        val top = PixelIconBinding(id = "b", normX = 0.52f, normY = 0.5f, sizeFraction = 0.2f)

        val hit = controller.hitTest(540f, 960f, 1080, 1920, listOf(bottom, top))
        assertEquals("b", hit?.id)

        val miss = controller.hitTest(50f, 50f, 1080, 1920, listOf(bottom, top))
        assertNull(miss)
    }

    @Test
    fun hitTestClickableOnlySkipsDecorativeIconsAndFallsThrough() {
        val controller = PixelIconController()
        val bottomClickable = PixelIconBinding(
            id = "clickable",
            normX = 0.5f,
            normY = 0.5f,
            sizeFraction = 0.2f,
            clickable = true,
        )
        val topDecorative = PixelIconBinding(
            id = "decorative",
            normX = 0.5f,
            normY = 0.5f,
            sizeFraction = 0.2f,
            clickable = false,
        )

        val wallpaperHit = controller.hitTest(
            540f,
            960f,
            1080,
            1920,
            listOf(bottomClickable, topDecorative),
            clickableOnly = true,
        )
        assertEquals("clickable", wallpaperHit?.id)

        val onlyDecorativeHit = controller.hitTest(
            540f,
            960f,
            1080,
            1920,
            listOf(topDecorative),
            clickableOnly = true,
        )
        assertNull(onlyDecorativeHit)
    }

    @Test
    fun hitTestDefaultIncludesDecorativeIconsForEditorSelection() {
        val controller = PixelIconController()
        val decorative = PixelIconBinding(
            id = "decorative",
            normX = 0.5f,
            normY = 0.5f,
            sizeFraction = 0.2f,
            clickable = false,
        )

        val editorHit = controller.hitTest(540f, 960f, 1080, 1920, listOf(decorative))
        assertEquals("decorative", editorHit?.id)
    }

    @Test
    fun legacyJsonWithoutClickableDefaultsToTrue() {
        val json = Json { ignoreUnknownKeys = true }
        val legacyPayload = """
            {
              "id": "legacy_1",
              "label": "Old Icon",
              "sourceKind": "CUSTOM_IMAGE",
              "spriteRef": "old.png",
              "tapBurstId": "",
              "normX": 0.5,
              "normY": 0.45,
              "sizeFraction": 0.16,
              "opacity": 1.0,
              "idleBob": true,
              "showLabel": false,
              "action": {
                "type": "NONE",
                "displayLabel": "None"
              }
            }
        """.trimIndent()

        val parsed = json.decodeFromString(PixelIconBinding.serializer(), legacyPayload)
        assertTrue(parsed.clickable)
        assertEquals("", parsed.tapBurstId)
        assertEquals(ShortcutActionType.NONE, parsed.action.type)
    }
}
