package com.livepixel.app.interactive

import com.livepixel.app.data.PixelIconBinding
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Shared icon placement helpers for the Studio Editor:
 * - Widens drag bounds to 5%..95% of the viewport
 * - Snaps dragged icons cleanly to viewport center guides
 * - Picks visible, non-overlapping spawn coordinates for newly added icons
 */
object IconPlacementHelper {
    const val MIN_NORM_X = 0.05f
    const val MAX_NORM_X = 0.95f
    const val MIN_NORM_Y = 0.05f
    const val MAX_NORM_Y = 0.95f
    const val CENTER_SNAP_THRESHOLD = 0.025f

    private const val MIN_SPAWN_SPACING = 0.08f

    private val SPAWN_CANDIDATES = listOf(
        0.50f to 0.45f,
        0.30f to 0.45f,
        0.70f to 0.45f,
        0.50f to 0.33f,
        0.30f to 0.33f,
        0.70f to 0.33f,
        0.50f to 0.57f,
        0.30f to 0.57f,
        0.70f to 0.57f,
    )

    data class PlacementResult(
        val normX: Float,
        val normY: Float,
        val snappedCenterX: Boolean,
        val snappedCenterY: Boolean,
    )

    fun clampAndSnap(
        rawNormX: Float,
        rawNormY: Float,
        snapThreshold: Float = CENTER_SNAP_THRESHOLD,
    ): PlacementResult {
        val clampedX = rawNormX.coerceIn(MIN_NORM_X, MAX_NORM_X)
        val clampedY = rawNormY.coerceIn(MIN_NORM_Y, MAX_NORM_Y)
        val snapX = abs(clampedX - 0.5f) <= snapThreshold
        val snapY = abs(clampedY - 0.5f) <= snapThreshold
        return PlacementResult(
            normX = if (snapX) 0.5f else clampedX,
            normY = if (snapY) 0.5f else clampedY,
            snappedCenterX = snapX,
            snappedCenterY = snapY,
        )
    }

    fun nextSpawnPosition(existingIcons: List<PixelIconBinding>): Pair<Float, Float> {
        for ((cx, cy) in SPAWN_CANDIDATES) {
            val isClear = existingIcons.all { icon ->
                hypot(icon.normX - cx, icon.normY - cy) >= MIN_SPAWN_SPACING
            }
            if (isClear) return cx to cy
        }
        return SPAWN_CANDIDATES[existingIcons.size % SPAWN_CANDIDATES.size]
    }
}
