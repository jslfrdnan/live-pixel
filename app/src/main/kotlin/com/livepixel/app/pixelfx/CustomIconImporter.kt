package com.livepixel.app.pixelfx

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipInputStream

data class ImportedCustomIcon(
    val spriteFileName: String,
    val label: String,
    val frameCount: Int,
    val fps: Int,
    val isAnimated: Boolean,
)

sealed class CustomIconImportResult {
    data class Success(val icon: ImportedCustomIcon) : CustomIconImportResult()
    data class Failure(val reason: String) : CustomIconImportResult()
}

/**
 * Handles importing custom icons from phone storage without rebuilding the APK:
 * 1. Static PNG / WebP / JPG or animated GIF (GIFs are decoded & baked into a GPU-safe PNG+JSON atlas)
 * 2. Paired Aseprite-style sprite sheet PNG + JSON
 * 3. One-tap .zip bundle containing one .png + one .json
 */
class CustomIconImporter(private val context: Context) {

    private val json = Json { prettyPrint = true }

    fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    suspend fun importImageOrGif(uri: Uri, presetDir: File): CustomIconImportResult = withContext(Dispatchers.IO) {
        val bytes = readUriBytes(uri, MAX_INPUT_BYTES)
            ?: return@withContext CustomIconImportResult.Failure("Could not read file (or exceeds 25 MB limit).")
        val displayName = queryDisplayName(uri)
        val mime = context.contentResolver.getType(uri)
        val label = prettifyLabel(displayName)
        val stem = "icon_${UUID.randomUUID().toString().take(8)}"

        val looksLikeGif = GifFrameDecoder.isGifHeader(bytes) ||
            mime.equals("image/gif", ignoreCase = true) ||
            displayName.orEmpty().endsWith(".gif", ignoreCase = true)

        if (looksLikeGif) {
            val decoded = GifFrameDecoder.decode(bytes)
                ?: return@withContext CustomIconImportResult.Failure("Failed to decode GIF file.")
            if (decoded.frames.size > 1) {
                return@withContext bakeGifToAtlas(decoded, stem, label, presetDir)
            }
            // Single-frame GIF: write as transparent PNG
            val bmp = Bitmap.createBitmap(decoded.width, decoded.height, Bitmap.Config.ARGB_8888)
            return@withContext try {
                bmp.setPixels(decoded.frames[0].pixels, 0, decoded.width, 0, 0, decoded.width, decoded.height)
                val outFile = File(presetDir, "$stem.png")
                FileOutputStream(outFile).use { fos ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
                }
                CustomIconImportResult.Success(
                    ImportedCustomIcon(
                        spriteFileName = outFile.name,
                        label = label,
                        frameCount = 1,
                        fps = 1,
                        isAnimated = false,
                    )
                )
            } finally {
                bmp.recycle()
            }
        }

        // Static PNG / WebP / JPG
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return@withContext CustomIconImportResult.Failure("Selected file is not a valid image.")
        }
        if (bounds.outWidth > MAX_TEX_DIM || bounds.outHeight > MAX_TEX_DIM) {
            return@withContext CustomIconImportResult.Failure(
                "Image is too large (${bounds.outWidth}x${bounds.outHeight}). Max size is ${MAX_TEX_DIM}x${MAX_TEX_DIM}."
            )
        }

        val ext = resolveStaticExtension(displayName, mime)
        val outFile = File(presetDir, "$stem.$ext")
        runCatching { outFile.writeBytes(bytes) }.getOrElse {
            return@withContext CustomIconImportResult.Failure("Failed to save image: ${it.message ?: "I/O error"}")
        }
        CustomIconImportResult.Success(
            ImportedCustomIcon(
                spriteFileName = outFile.name,
                label = label,
                frameCount = 1,
                fps = 1,
                isAnimated = false,
            )
        )
    }

    suspend fun importSpriteSheetPair(
        pngUri: Uri,
        jsonUri: Uri,
        presetDir: File,
    ): CustomIconImportResult = withContext(Dispatchers.IO) {
        val pngBytes = readUriBytes(pngUri, MAX_INPUT_BYTES)
            ?: return@withContext CustomIconImportResult.Failure("Could not read sprite PNG (or exceeds 25 MB).")
        val jsonBytes = readUriBytes(jsonUri, MAX_JSON_BYTES)
            ?: return@withContext CustomIconImportResult.Failure("Could not read metadata JSON (or exceeds 2 MB).")
        val jsonText = jsonBytes.toString(Charsets.UTF_8)
        val pngName = queryDisplayName(pngUri)
        saveValidatedSheetPair(pngBytes, jsonText, pngName, presetDir)
    }

    suspend fun importSpriteSheetZip(zipUri: Uri, presetDir: File): CustomIconImportResult = withContext(Dispatchers.IO) {
        var pngBytes: ByteArray? = null
        var pngName: String? = null
        var jsonText: String? = null
        var totalUnpacked = 0L

        val readOk = runCatching {
            context.contentResolver.openInputStream(zipUri)?.use { rawIn ->
                ZipInputStream(BufferedInputStream(rawIn)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val rawName = entry.name.replace('\\', '/')
                        val leaf = rawName.substringAfterLast('/')
                        val isJunk = entry.isDirectory || rawName.contains("__MACOSX/") || leaf.startsWith(".")
                        if (!isJunk) {
                            val lower = leaf.lowercase()
                            if (lower.endsWith(".png") && pngBytes == null) {
                                val data = readBoundedStream(zis, MAX_INPUT_BYTES - totalUnpacked)
                                    ?: throw IllegalStateException("Zip contents exceed 25 MB limit.")
                                totalUnpacked += data.size
                                pngBytes = data
                                pngName = leaf
                            } else if (lower.endsWith(".json") && jsonText == null) {
                                val data = readBoundedStream(zis, MAX_JSON_BYTES.coerceAtMost(MAX_INPUT_BYTES - totalUnpacked))
                                    ?: throw IllegalStateException("Metadata JSON inside zip is too large.")
                                totalUnpacked += data.size
                                jsonText = data.toString(Charsets.UTF_8)
                            }
                        }
                        zis.closeEntry()
                        if (pngBytes != null && jsonText != null) break
                        entry = zis.nextEntry
                    }
                }
            } != null
        }.getOrElse {
            return@withContext CustomIconImportResult.Failure(it.message ?: "Failed to read zip archive.")
        }

        if (!readOk) {
            return@withContext CustomIconImportResult.Failure("Could not open selected zip file.")
        }
        val finalPng = pngBytes
        val finalJson = jsonText
        if (finalPng == null || finalJson == null) {
            return@withContext CustomIconImportResult.Failure("Zip must contain both a .png sprite sheet and a .json metadata file.")
        }
        saveValidatedSheetPair(finalPng, finalJson, pngName, presetDir)
    }

    private fun saveValidatedSheetPair(
        pngBytes: ByteArray,
        jsonText: String,
        displayNameHint: String?,
        presetDir: File,
    ): CustomIconImportResult {
        val parsed = runCatching { AsepriteSheetParser.parse(jsonText) }.getOrElse { err ->
            return CustomIconImportResult.Failure("Invalid sprite sheet JSON: ${err.message ?: "parse error"}")
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return CustomIconImportResult.Failure("Selected sprite sheet is not a valid PNG image.")
        }
        if (bounds.outWidth > MAX_TEX_DIM || bounds.outHeight > MAX_TEX_DIM) {
            return CustomIconImportResult.Failure(
                "Sprite sheet PNG is too large (${bounds.outWidth}x${bounds.outHeight}). Max texture size is ${MAX_TEX_DIM}x${MAX_TEX_DIM}."
            )
        }

        presetDir.mkdirs()
        val stem = "icon_${UUID.randomUUID().toString().take(8)}"
        val pngOut = File(presetDir, "$stem.png")
        val jsonOut = File(presetDir, "$stem.json")
        runCatching {
            pngOut.writeBytes(pngBytes)
            jsonOut.writeText(jsonText, Charsets.UTF_8)
        }.getOrElse { err ->
            pngOut.delete()
            jsonOut.delete()
            return CustomIconImportResult.Failure("Failed to save sprite sheet: ${err.message ?: "I/O error"}")
        }

        val label = parsed.name.ifBlank { prettifyLabel(displayNameHint) }
        return CustomIconImportResult.Success(
            ImportedCustomIcon(
                spriteFileName = pngOut.name,
                label = label,
                frameCount = parsed.frames.size,
                fps = parsed.fps,
                isAnimated = parsed.frames.size > 1,
            )
        )
    }

    private fun bakeGifToAtlas(
        decoded: DecodedGif,
        stem: String,
        label: String,
        presetDir: File,
    ): CustomIconImportResult {
        val grid = GifFrameDecoder.computeAtlasGrid(
            frameWidth = decoded.width,
            frameHeight = decoded.height,
            frameCount = decoded.frames.size,
            maxAtlasDim = MAX_TEX_DIM,
        ) ?: return CustomIconImportResult.Failure(
            "GIF dimensions (${decoded.width}x${decoded.height}) exceed max texture size ${MAX_TEX_DIM}x${MAX_TEX_DIM}."
        )

        val keptFrames = ArrayList<DecodedGifFrame>()
        val stride = grid.stride
        var idx = 0
        while (idx < decoded.frames.size) {
            val end = (idx + stride).coerceAtMost(decoded.frames.size)
            var durationSum = 0
            for (j in idx until end) durationSum += decoded.frames[j].durationMs
            keptFrames.add(DecodedGifFrame(decoded.frames[idx].pixels, durationSum.coerceAtLeast(16)))
            idx = end
        }

        val atlasBitmap = Bitmap.createBitmap(grid.atlasWidth, grid.atlasHeight, Bitmap.Config.ARGB_8888)
        val pngOut = File(presetDir, "$stem.png")
        val jsonOut = File(presetDir, "$stem.json")
        return try {
            presetDir.mkdirs()
            val fw = decoded.width
            val fh = decoded.height
            for (i in keptFrames.indices) {
                val col = i % grid.cols
                val row = i / grid.cols
                atlasBitmap.setPixels(keptFrames[i].pixels, 0, fw, col * fw, row * fh, fw, fh)
            }
            FileOutputStream(pngOut).use { fos ->
                if (!atlasBitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)) {
                    throw IllegalStateException("Failed to encode GIF atlas PNG.")
                }
            }

            val totalMs = keptFrames.sumOf { it.durationMs }.coerceAtLeast(16)
            val fps = ((keptFrames.size * 1000f) / totalMs).toInt().coerceIn(1, 60)
            val jsonObj = buildJsonObject {
                put("frames", buildJsonArray {
                    for (i in keptFrames.indices) {
                        val col = i % grid.cols
                        val row = i / grid.cols
                        add(buildJsonObject {
                            put("filename", "$stem $i")
                            put("frame", buildJsonObject {
                                put("x", col * fw)
                                put("y", row * fh)
                                put("w", fw)
                                put("h", fh)
                            })
                            put("duration", keptFrames[i].durationMs)
                        })
                    }
                })
                put("meta", buildJsonObject {
                    put("app", "LivePixel")
                    put("version", "1")
                    put("image", pngOut.name)
                    put("format", "RGBA8888")
                    put("size", buildJsonObject {
                        put("w", grid.atlasWidth)
                        put("h", grid.atlasHeight)
                    })
                    put("pixelfx", buildJsonObject {
                        put("id", stem)
                        put("name", label)
                        put("fps", fps)
                        put("loop", true)
                        put("frames", keptFrames.size)
                        put("frameSize", buildJsonArray {
                            add(kotlinx.serialization.json.JsonPrimitive(fw))
                            add(kotlinx.serialization.json.JsonPrimitive(fh))
                        })
                        put("columns", grid.cols)
                    })
                })
            }
            jsonOut.writeText(json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), jsonObj), Charsets.UTF_8)

            CustomIconImportResult.Success(
                ImportedCustomIcon(
                    spriteFileName = pngOut.name,
                    label = label,
                    frameCount = keptFrames.size,
                    fps = fps,
                    isAnimated = keptFrames.size > 1,
                )
            )
        } catch (err: Exception) {
            pngOut.delete()
            jsonOut.delete()
            CustomIconImportResult.Failure("Failed to bake animated GIF: ${err.message ?: "error"}")
        } finally {
            atlasBitmap.recycle()
        }
    }

    private fun readUriBytes(uri: Uri, maxBytes: Long): ByteArray? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            readBoundedStream(input, maxBytes)
        }
    }.getOrNull()

    private fun readBoundedStream(input: java.io.InputStream, maxBytes: Long): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun resolveStaticExtension(displayName: String?, mime: String?): String {
        val fromMime = when {
            mime == null -> null
            mime.contains("webp", ignoreCase = true) -> "webp"
            mime.contains("jpeg", ignoreCase = true) || mime.contains("jpg", ignoreCase = true) -> "jpg"
            mime.contains("png", ignoreCase = true) -> "png"
            else -> null
        }
        if (fromMime != null) return fromMime
        val lower = displayName.orEmpty().lowercase()
        return when {
            lower.endsWith(".webp") -> "webp"
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "jpg"
            else -> "png"
        }
    }

    private fun prettifyLabel(raw: String?): String {
        if (raw.isNullOrBlank()) return "Custom"
        val stem = raw.substringAfterLast('/').substringBeforeLast('.')
            .replace(Regex("[-_]+"), " ")
            .trim()
        if (stem.isBlank()) return "Custom"
        return stem.split(Regex("\\s+"))
            .joinToString(" ") { word ->
                word.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            }
            .take(28)
    }

    companion object {
        private const val MAX_INPUT_BYTES = 25L * 1024L * 1024L
        private const val MAX_JSON_BYTES = 2L * 1024L * 1024L
        private const val MAX_TEX_DIM = GifFrameDecoder.MAX_DIMENSION
    }
}
