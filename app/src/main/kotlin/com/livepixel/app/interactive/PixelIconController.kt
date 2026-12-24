package com.livepixel.app.interactive

import android.os.SystemClock
import com.livepixel.app.data.PixelIconBinding
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs

data class ActiveTapBurst(
    val burstEffectId: String,
    val normX: Float,
    val normY: Float,
    val sizeFraction: Float,
    val startedAtMs: Long,
)

/**
 * Thread-safe hit-testing and tap feedback tracker shared across
 * WallpaperService, LockScreenActivity, and StudioEditor preview.
 */
class PixelIconController {
    private val activeBursts = CopyOnWriteArrayList<ActiveTapBurst>()
    private val lastTapByIconId = HashMap<String, Long>()

    fun hitTest(
        touchX: Float,
        touchY: Float,
        viewWidth: Int,
        viewHeight: Int,
        icons: List<PixelIconBinding>,
        clickableOnly: Boolean = false,
    ): PixelIconBinding? {
        if (viewWidth <= 0 || viewHeight <= 0 || icons.isEmpty()) return null
        val nx = touchX / viewWidth.toFloat()
        val ny = touchY / viewHeight.toFloat()
        val aspect = viewWidth.toFloat() / viewHeight.toFloat()

        // Reverse order so top-most drawn icon wins overlapping taps
        for (icon in icons.asReversed()) {
            if (clickableOnly && !icon.clickable) continue
            val halfW = (icon.sizeFraction * 0.5f) * 1.25f
            val halfH = halfW * aspect
            if (abs(nx - icon.normX) <= halfW && abs(ny - icon.normY) <= halfH) {
                return icon
            }
        }
        return null
    }

    fun triggerTapVisual(icon: PixelIconBinding) {
        val now = SystemClock.uptimeMillis()
        synchronized(lastTapByIconId) {
            lastTapByIconId[icon.id] = now
        }
        if (icon.tapBurstId.isNotBlank()) {
            activeBursts.add(
                ActiveTapBurst(
                    burstEffectId = icon.tapBurstId,
                    normX = icon.normX,
                    normY = icon.normY,
                    sizeFraction = (icon.sizeFraction * 1.65f).coerceAtMost(0.45f),
                    startedAtMs = now,
                )
            )
        }
    }

    /** Returns a 0..1 flash/bounce envelope decaying over 260ms after tap. */
    fun tapFeedbackEnvelope(iconId: String, nowMs: Long): Float {
        val tappedAt = synchronized(lastTapByIconId) { lastTapByIconId[iconId] } ?: return 0f
        val dt = nowMs - tappedAt
        if (dt < 0L || dt > 260L) return 0f
        return 1f - (dt / 260f)
    }

    fun snapshotBursts(): List<ActiveTapBurst> = activeBursts.toList()

    fun pruneExpiredBurst(burst: ActiveTapBurst) {
        activeBursts.remove(burst)
    }

    fun clear() {
        activeBursts.clear()
        synchronized(lastTapByIconId) { lastTapByIconId.clear() }
    }
}
