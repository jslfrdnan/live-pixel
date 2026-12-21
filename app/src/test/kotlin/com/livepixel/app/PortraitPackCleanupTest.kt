package com.livepixel.app

import com.livepixel.app.data.MediaConfig
import com.livepixel.app.data.PixelIconBinding
import com.livepixel.app.pixelfx.PixelFxCatalog
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PortraitPackCleanupTest {

    @Serializable
    private data class ManifestEntry(
        val id: String,
    )

    @Serializable
    private data class PackManifest(
        val backgrounds: List<ManifestEntry> = emptyList(),
        val icons: List<ManifestEntry> = emptyList(),
    )

    private val json = Json { ignoreUnknownKeys = true }

    private fun resolveLivePixelFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("..", relativePath),
            File("LivePixel", relativePath),
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate '$relativePath' from working directory '${File(".").absolutePath}'")
    }

    @Test
    fun catalogContainsOnlyPortraitFoolTrioAndZeroIcons() {
        val catalogFile = resolveLivePixelFile("app/src/main/assets/pixelfx/catalog.json")
        val catalog = json.decodeFromString(PixelFxCatalog.serializer(), catalogFile.readText())

        assertEquals(1, catalog.backgrounds.size)
        val bg = catalog.backgrounds.single()
        assertEquals("scenes/fool-trio", bg.id)
        assertEquals(216, bg.frameWidth)
        assertEquals(468, bg.frameHeight)
        // Exact 19.5:9 portrait aspect ratio (216 / 468 == 19.5 / 9 == 13 / 6 inverted -> 216 * 18 == 468 * 39 -> 216 * 13 == 468 * 6)
        assertEquals(bg.frameWidth * 13, bg.frameHeight * 6)

        assertTrue("Expected zero bundled icons in catalog.json", catalog.icons.isEmpty())

        val iconsDir = resolveLivePixelFile("app/src/main/assets/pixelfx/icons")
        val iconFiles = iconsDir.listFiles()?.toList().orEmpty()
        assertTrue("Expected zero files in assets/pixelfx/icons/, found: ${iconFiles.map { it.name }}", iconFiles.isEmpty())
    }

    @Test
    fun packManifestContainsOnlyPortraitFoolTrioAndEmptyIcons() {
        val manifestFile = resolveLivePixelFile("tools/pack-manifest.json")
        val manifest = json.decodeFromString(PackManifest.serializer(), manifestFile.readText())

        assertEquals(1, manifest.backgrounds.size)
        assertEquals("scenes/fool-trio", manifest.backgrounds.single().id)
        assertTrue("Expected empty icons list in pack-manifest.json", manifest.icons.isEmpty())
    }

    @Test
    fun presetSchemaDefaultsUsePortraitSceneAndEmptyIconSpriteRef() {
        val media = MediaConfig()
        assertEquals("scenes/fool-trio", media.sourceRef)

        val binding = PixelIconBinding(
            id = "x",
            normX = 0.5f,
            normY = 0.5f,
            sizeFraction = 0.1f,
        )
        assertEquals("", binding.spriteRef)
    }
}
