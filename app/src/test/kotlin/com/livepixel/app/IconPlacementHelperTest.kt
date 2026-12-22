package com.livepixel.app

import com.livepixel.app.data.PixelIconBinding
import com.livepixel.app.interactive.IconPlacementHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class IconPlacementHelperTest {

    @Test
    fun clampAndSnapClampsOutOfRangeCoordinatesToFiveToNinetyFivePercent() {
        val low = IconPlacementHelper.clampAndSnap(-0.2f, 0.0f)
        assertEquals(0.05f, low.normX, 1e-4f)
        assertEquals(0.05f, low.normY, 1e-4f)
        assertFalse(low.snappedCenterX)
        assertFalse(low.snappedCenterY)

        val high = IconPlacementHelper.clampAndSnap(1.5f, 0.99f)
        assertEquals(0.95f, high.normX, 1e-4f)
        assertEquals(0.95f, high.normY, 1e-4f)
        assertFalse(high.snappedCenterX)
        assertFalse(high.snappedCenterY)
    }

    @Test
    fun clampAndSnapLeavesInteriorNonCenterCoordinatesUnsnapped() {
        val result = IconPlacementHelper.clampAndSnap(0.27f, 0.68f)
        assertEquals(0.27f, result.normX, 1e-4f)
        assertEquals(0.68f, result.normY, 1e-4f)
        assertFalse(result.snappedCenterX)
        assertFalse(result.snappedCenterY)
    }

    @Test
    fun clampAndSnapSnapsXAndYIndependentlyNearCenter() {
        val onlyX = IconPlacementHelper.clampAndSnap(0.48f, 0.30f)
        assertEquals(0.50f, onlyX.normX, 1e-4f)
        assertEquals(0.30f, onlyX.normY, 1e-4f)
        assertTrue(onlyX.snappedCenterX)
        assertFalse(onlyX.snappedCenterY)

        val onlyY = IconPlacementHelper.clampAndSnap(0.22f, 0.525f)
        assertEquals(0.22f, onlyY.normX, 1e-4f)
        assertEquals(0.50f, onlyY.normY, 1e-4f)
        assertFalse(onlyY.snappedCenterX)
        assertTrue(onlyY.snappedCenterY)

        val both = IconPlacementHelper.clampAndSnap(0.51f, 0.49f)
        assertEquals(0.50f, both.normX, 1e-4f)
        assertEquals(0.50f, both.normY, 1e-4f)
        assertTrue(both.snappedCenterX)
        assertTrue(both.snappedCenterY)
    }

    @Test
    fun nextSpawnPositionPlacesFirstIconAtVisibleCenterAndStaggersSubsequentIcons() {
        val first = IconPlacementHelper.nextSpawnPosition(emptyList())
        assertEquals(0.50f, first.first, 1e-4f)
        assertEquals(0.45f, first.second, 1e-4f)

        val placed = mutableListOf<PixelIconBinding>()
        repeat(9) { idx ->
            val (x, y) = IconPlacementHelper.nextSpawnPosition(placed)
            assertTrue(x in IconPlacementHelper.MIN_NORM_X..IconPlacementHelper.MAX_NORM_X)
            assertTrue(y in IconPlacementHelper.MIN_NORM_Y..IconPlacementHelper.MAX_NORM_Y)
            for (existing in placed) {
                assertTrue(
                    "Spawn $idx ($x, $y) overlapped with (${existing.normX}, ${existing.normY})",
                    hypot(existing.normX - x, existing.normY - y) >= 0.08f,
                )
            }
            placed += PixelIconBinding(id = "icon_$idx", normX = x, normY = y)
        }
    }
}
