package com.livepixel.app.pixelfx

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class CatalogEntry(
    val id: String,
    val slug: String,
    val label: String,
    val role: String,
    val imageAsset: String,
    val metaAsset: String,
    val frameWidth: Int,
    val frameHeight: Int,
    val atlasWidth: Int,
    val atlasHeight: Int,
    val frameCount: Int,
    val fps: Int,
    val loop: Boolean,
)

@Serializable
data class PixelFxCatalog(
    val version: Int = 1,
    val backgrounds: List<CatalogEntry> = emptyList(),
    val ambient: List<CatalogEntry> = emptyList(),
    val icons: List<CatalogEntry> = emptyList(),
    val bursts: List<CatalogEntry> = emptyList(),
)

data class LoadedSpriteSheet(
    val bitmap: Bitmap,
    val parsed: ParsedSpriteSheet,
)

class SpriteSheetCatalog(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var cachedCatalog: PixelFxCatalog? = null

    fun getCatalog(): PixelFxCatalog {
        cachedCatalog?.let { return it }
        return runCatching {
            val raw = context.assets.open("pixelfx/catalog.json").bufferedReader().use { it.readText() }
            json.decodeFromString(PixelFxCatalog.serializer(), raw)
        }.getOrElse { PixelFxCatalog() }.also {
            cachedCatalog = it
        }
    }

    fun findById(id: String, role: String? = null): CatalogEntry? {
        val cat = getCatalog()
        val pools = when (role) {
            "backgrounds" -> listOf(cat.backgrounds)
            "ambient" -> listOf(cat.ambient)
            "icons" -> listOf(cat.icons)
            "bursts" -> listOf(cat.bursts)
            else -> listOf(cat.icons, cat.backgrounds, cat.ambient, cat.bursts)
        }
        for (pool in pools) {
            pool.firstOrNull { it.id == id || it.slug == id }?.let { return it }
        }
        return null
    }

    fun loadFromAsset(entry: CatalogEntry): LoadedSpriteSheet? = runCatching {
        val metaRaw = context.assets.open(entry.metaAsset).bufferedReader().use { it.readText() }
        val parsed = AsepriteSheetParser.parse(metaRaw, fallbackId = entry.id)
        val opts = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = context.assets.open(entry.imageAsset).use { stream ->
            BitmapFactory.decodeStream(stream, null, opts)
        } ?: return null
        LoadedSpriteSheet(bitmap = bitmap, parsed = parsed)
    }.getOrNull()

    fun loadFromFilePair(pngFile: File, jsonFile: File, id: String = pngFile.nameWithoutExtension): LoadedSpriteSheet? =
        runCatching {
            if (!pngFile.exists() || !jsonFile.exists()) return null
            val parsed = AsepriteSheetParser.parse(jsonFile.readText(), fallbackId = id)
            val opts = BitmapFactory.Options().apply {
                inScaled = false
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bitmap = BitmapFactory.decodeFile(pngFile.absolutePath, opts) ?: return null
            LoadedSpriteSheet(bitmap = bitmap, parsed = parsed)
        }.getOrNull()

    fun loadSingleSpriteBitmap(file: File): LoadedSpriteSheet? = runCatching {
        if (!file.exists()) return null
        val opts = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        val parsed = ParsedSpriteSheet(
            id = file.nameWithoutExtension,
            atlasWidth = bitmap.width,
            atlasHeight = bitmap.height,
            frameWidth = bitmap.width,
            frameHeight = bitmap.height,
            fps = 1,
            loop = true,
            totalDurationMs = 1000,
            frames = listOf(NormalizedFrame(0f, 0f, 1f, 1f, 1000)),
        )
        LoadedSpriteSheet(bitmap = bitmap, parsed = parsed)
    }.getOrNull()
}
