package com.livepixel.app.data

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class MediaKind {
    PIXELFX_LOOP,
    VIDEO,
    GIF,
}

@Serializable
data class MediaConfig(
    val kind: MediaKind = MediaKind.PIXELFX_LOOP,
    /** Catalog ID (e.g. "scenes/fool-trio") for PIXELFX_LOOP, or relative filename inside preset dir for VIDEO/GIF */
    val sourceRef: String = "scenes/fool-trio",
    /** Zoom factor >= 1.0f (1.0 = center-crop fit) */
    val zoom: Float = 1.0f,
    /** Normalized pan offset in [-0.5, 0.5] */
    val panX: Float = 0.0f,
    val panY: Float = 0.0f,
    /** Playback speed multiplier (0.25x .. 2.0x) */
    val speed: Float = 1.0f,
    /** Optional trim window in milliseconds for VIDEO (0 / -1 = full clip) */
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = -1L,
    val muted: Boolean = true,
    /** Brightness dim overlay [0.0 = original, 0.75 = heavily dimmed] for icon readability */
    val dimAmount: Float = 0.0f,
    /** Edge vignette strength [0.0 .. 1.0] */
    val vignetteAmount: Float = 0.0f,
)

@Serializable
data class AmbientConfig(
    val enabled: Boolean = false,
    /** Catalog ID in pixelfx ambient role (e.g. "weather/fireflies") */
    val effectId: String = "weather/fireflies",
    val opacity: Float = 0.85f,
    val speed: Float = 1.0f,
)

@Serializable
enum class IconSourceKind {
    PIXELFX_SPRITE,
    PIXELATED_APP_ICON,
    CUSTOM_IMAGE,
}

@Serializable
enum class ShortcutActionType {
    LAUNCH_APP,
    TOGGLE_FLASHLIGHT,
    OPEN_CAMERA,
    TOGGLE_MEDIA_PLAY_PAUSE,
    NONE,
}

@Serializable
data class ShortcutAction(
    val type: ShortcutActionType = ShortcutActionType.LAUNCH_APP,
    val packageName: String? = null,
    val displayLabel: String = "",
)

@Serializable
data class PixelIconBinding(
    val id: String = UUID.randomUUID().toString(),
    val label: String = "Gem",
    val sourceKind: IconSourceKind = IconSourceKind.PIXELFX_SPRITE,
    /** pixelfx catalog id (e.g. "" when no bundled icons) or relative filename in preset dir */
    val spriteRef: String = "",
    /** One-shot pixelfx tap burst effect id (e.g. "pickups/collect-burst") */
    val tapBurstId: String = "pickups/collect-burst",
    /** Normalized screen center position [0.05 .. 0.95] */
    val normX: Float = 0.5f,
    val normY: Float = 0.45f,
    /** Icon width as a fraction of viewport width [0.08 .. 0.30] */
    val sizeFraction: Float = 0.16f,
    val opacity: Float = 1.0f,
    val idleBob: Boolean = true,
    val showLabel: Boolean = false,
    val clickable: Boolean = true,
    val action: ShortcutAction = ShortcutAction(type = ShortcutActionType.OPEN_CAMERA, displayLabel = "Camera"),
)

@Serializable
data class LivePixelPreset(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "New Pixel Scene",
    val isBuiltIn: Boolean = false,
    val media: MediaConfig = MediaConfig(),
    val ambient: AmbientConfig = AmbientConfig(),
    val icons: List<PixelIconBinding> = emptyList(),
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
)

@Serializable
data class GlobalSettings(
    val activePresetId: String = "builtin_0",
    val lockScreenModeEnabled: Boolean = false,
    val lockScreenShowPixelClock: Boolean = true,
    val powerSaverAdaptiveThrottle: Boolean = true,
)
