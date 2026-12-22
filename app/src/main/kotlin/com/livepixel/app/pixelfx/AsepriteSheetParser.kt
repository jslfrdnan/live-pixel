package com.livepixel.app.pixelfx

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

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

/**
 * Supports both Aseprite JSON `frames` shapes:
 * - Array format (pixelfx / scripts/render.mjs)
 * - Hash/Object format (Aseprite Desktop default export)
 */
@Serializable
data class AsepriteRawSheetJson(
    val frames: JsonElement,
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
    val name: String = "",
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
        val doc = json.decodeFromString(AsepriteRawSheetJson.serializer(), rawJson)
        val metaW = doc.meta.size.w
        val metaH = doc.meta.size.h
        require(metaW > 0 && metaH > 0) { "Sprite sheet meta.size must be positive (got ${metaW}x${metaH})" }

        val entries: List<AsepriteFrameEntry> = when (val framesEl = doc.frames) {
            is JsonArray -> framesEl.map { elem ->
                json.decodeFromJsonElement(AsepriteFrameEntry.serializer(), elem)
            }
            is JsonObject -> framesEl.entries.map { (key, elem) ->
                val entry = json.decodeFromJsonElement(AsepriteFrameEntry.serializer(), elem)
                if (entry.filename.isBlank()) entry.copy(filename = key) else entry
            }
            else -> throw IllegalArgumentException("Sprite sheet 'frames' must be a JSON array or object")
        }

        require(entries.isNotEmpty()) { "Sprite sheet contains no frames" }
        for ((index, entry) in entries.withIndex()) {
            require(entry.frame.w > 0 && entry.frame.h > 0) {
                "Frame $index has invalid dimensions ${entry.frame.w}x${entry.frame.h}"
            }
        }

        val aw = metaW.toFloat()
        val ah = metaH.toFloat()
        val normalized = entries.map { entry ->
            NormalizedFrame(
                u = entry.frame.x / aw,
                v = entry.frame.y / ah,
                uWidth = entry.frame.w / aw,
                vHeight = entry.frame.h / ah,
                durationMs = entry.duration.coerceAtLeast(16),
            )
        }

        val firstFrame = entries.first().frame
        val pfx = doc.meta.pixelfx
        val frameW = (pfx?.frameSize?.getOrNull(0) ?: firstFrame.w).coerceAtLeast(1)
        val frameH = (pfx?.frameSize?.getOrNull(1) ?: firstFrame.h).coerceAtLeast(1)
        val totalMs = normalized.sumOf { it.durationMs }.coerceAtLeast(16)
        val computedFps = pfx?.fps ?: ((entries.size * 1000f) / totalMs).toInt().coerceIn(1, 60)

        return ParsedSpriteSheet(
            id = pfx?.id?.ifBlank { fallbackId } ?: fallbackId,
            atlasWidth = metaW,
            atlasHeight = metaH,
            frameWidth = frameW,
            frameHeight = frameH,
            fps = computedFps,
            loop = pfx?.loop ?: true,
            totalDurationMs = totalMs,
            frames = normalized,
            name = pfx?.name.orEmpty(),
        )
    }
}
