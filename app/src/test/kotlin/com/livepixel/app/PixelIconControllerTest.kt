package com.livepixel.app

import com.livepixel.app.data.PixelIconBinding
import com.livepixel.app.interactive.PixelIconController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
