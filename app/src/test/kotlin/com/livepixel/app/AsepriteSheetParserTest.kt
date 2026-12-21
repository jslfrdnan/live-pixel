package com.livepixel.app

import com.livepixel.app.pixelfx.AsepriteSheetParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AsepriteSheetParserTest {

    @Test
    fun parsesLoopingPixelFxSheetAndNormalizesUvs() {
        val sample = """
            {
              "frames": [
                { "filename": "gem 0", "frame": { "x": 0, "y": 0, "w": 64, "h": 64 }, "duration": 67 },
                { "filename": "gem 1", "frame": { "x": 64, "y": 0, "w": 64, "h": 64 }, "duration": 67 }
              ],
              "meta": {
                "size": { "w": 128, "h": 64 },
                "pixelfx": { "id": "pickups/gem-spin", "fps": 15, "loop": true, "frameSize": [64, 64] }
              }
            }
        """.trimIndent()

        val sheet = AsepriteSheetParser.parse(sample)
        assertEquals("pickups/gem-spin", sheet.id)
        assertTrue(sheet.loop)
        assertEquals(2, sheet.frames.size)
        assertEquals(0.0f, sheet.frames[0].u, 0.0001f)
        assertEquals(0.5f, sheet.frames[1].u, 0.0001f)
        assertEquals(0.5f, sheet.frames[1].uWidth, 0.0001f)
        assertEquals(1.0f, sheet.frames[1].vHeight, 0.0001f)

        // Wraps around cleanly on loop
        assertEquals(0, sheet.frameIndexAt(0L))
        assertEquals(1, sheet.frameIndexAt(70L))
        assertEquals(0, sheet.frameIndexAt(134L))
    }

    @Test
    fun oneShotBurstReturnsMinusOneAfterCompletion() {
        val sample = """
            {
              "frames": [
                { "filename": "b 0", "frame": { "x": 0, "y": 0, "w": 32, "h": 32 }, "duration": 50 },
                { "filename": "b 1", "frame": { "x": 32, "y": 0, "w": 32, "h": 32 }, "duration": 50 }
              ],
              "meta": {
                "size": { "w": 64, "h": 32 },
                "pixelfx": { "id": "pickups/collect-burst", "fps": 20, "loop": false, "frameSize": [32, 32] }
              }
            }
        """.trimIndent()

        val sheet = AsepriteSheetParser.parse(sample)
        assertFalse(sheet.loop)
        assertEquals(0, sheet.frameIndexAt(10L))
        assertEquals(1, sheet.frameIndexAt(60L))
        assertEquals(-1, sheet.frameIndexAt(100L))
    }
}
