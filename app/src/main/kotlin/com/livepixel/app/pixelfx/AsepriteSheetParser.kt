package com.livepixel.app.pixelfx

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class AsepriteRect(
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int,
)

@Serializable
data class AsepriteFrameEntry(
    val filename: String = "",
    val frame: AsepriteRect,
    val duration: Int = 67,
)

@Serializable
data class AsepriteSize(
    val w: Int,
    val h: Int,
)

@Serializable
data class PixelFxMeta(
    val id: String = "",
    val name: String = "",
    val fps: Int = 15,
    val loop: Boolean = true,
    val frames: Int = 1,
    val frameSize: List<Int> = emptyList(),
    val pivot: List<Int> = emptyList(),
    val columns: Int = 1,
)

@Serializable
data class AsepriteMeta(
    val image: String = "",
    val size: AsepriteSize,
    val pixelfx: PixelFxMeta? = null,
)

@Serializable
data class AsepriteSheetJson(
    val frames: List<AsepriteFrameEntry>,
    val meta: AsepriteMeta,
)

/**
 * Precomputed GPU-ready UV coordinates for a single animation frame inside an atlas.
 */
data class NormalizedFrame(
    val u: Float,
    val v: Float,
    val uWidth: Float,
    val vHeight: Float,
    val durationMs: Int,
)

data class ParsedSpriteSheet(
    val id: String,
    val atlasWidth: Int,
    val atlasHeight: Int,
    val frameWidth: Int,
    val frameHeight: Int,
    val fps: Int,
    val loop: Boolean,
    val totalDurationMs: Int,
    val frames: List<NormalizedFrame>,
) {
    /**
     * Resolves the frame index for an elapsed time in milliseconds.
     * Returns -1 when a one-shot animation has completed.
     */
    fun frameIndexAt(elapsedMs: Long): Int {
        if (frames.isEmpty()) return -1
        if (totalDurationMs <= 0) return 0
        if (!loop && elapsedMs >= totalDurationMs) return -1

        val target = if (loop) {
            ((elapsedMs % totalDurationMs) + totalDurationMs) % totalDurationMs
        } else {
            elapsedMs.coerceAtLeast(0L)
        }

        var acc = 0L
        for (i in frames.indices) {
            acc += frames[i].durationMs.coerceAtLeast(16)
            if (target < acc) return i
        }
        return frames.lastIndex
    }
}

object AsepriteSheetParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parse(rawJson: String, fallbackId: String = "custom"): ParsedSpriteSheet {
        val doc = json.decodeFromString(AsepriteSheetJson.serializer(), rawJson)
        val aw = doc.meta.size.w.coerceAtLeast(1).toFloat()
        val ah = doc.meta.size.h.coerceAtLeast(1).toFloat()

        val normalized = doc.frames.map { entry ->
            NormalizedFrame(
                u = entry.frame.x / aw,
                v = entry.frame.y / ah,
                uWidth = entry.frame.w / aw,
                vHeight = entry.frame.h / ah,
                durationMs = entry.duration.coerceAtLeast(16),
            )
        }

        val firstFrame = doc.frames.firstOrNull()?.frame
        val pfx = doc.meta.pixelfx
        val frameW = pfx?.frameSize?.getOrNull(0) ?: firstFrame?.w ?: doc.meta.size.w
        val frameH = pfx?.frameSize?.getOrNull(1) ?: firstFrame?.h ?: doc.meta.size.h
        val totalMs = normalized.sumOf { it.durationMs }.coerceAtLeast(16)

        return ParsedSpriteSheet(
            id = pfx?.id?.ifBlank { fallbackId } ?: fallbackId,
            atlasWidth = doc.meta.size.w,
            atlasHeight = doc.meta.size.h,
            frameWidth = frameW,
            frameHeight = frameH,
            fps = pfx?.fps ?: 15,
            loop = pfx?.loop ?: true,
            totalDurationMs = totalMs,
            frames = normalized,
        )
    }
}
