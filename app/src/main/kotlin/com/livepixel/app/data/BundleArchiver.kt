package com.livepixel.app.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Exports and imports single-file portable .livepixel zip bundles containing
 * preset.json plus any user-imported videos, GIFs, or custom pixel sprites.
 */
class BundleArchiver(
    private val context: Context,
    private val repository: PresetRepository,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    suspend fun exportToUri(preset: LivePixelPreset, destUri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val presetDir = repository.presetDirectory(preset.id)
            context.contentResolver.openOutputStream(destUri)?.use { rawOut ->
                ZipOutputStream(BufferedOutputStream(rawOut)).use { zos ->
                    // Write preset.json
                    val metaBytes = json.encodeToString(LivePixelPreset.serializer(), preset).toByteArray(Charsets.UTF_8)
                    zos.putNextEntry(ZipEntry("preset.json"))
                    zos.write(metaBytes)
                    zos.closeEntry()

                    // Pack referenced local files inside presetDir
                    val filesToPack = presetDir.listFiles().orEmpty().filter { it.isFile }
                    for (file in filesToPack) {
                        zos.putNextEntry(ZipEntry("files/${file.name}"))
                        FileInputStream(file).use { fis -> fis.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
            } != null
        }.getOrDefault(false)
    }

    suspend fun importFromUri(sourceUri: Uri): LivePixelPreset? = withContext(Dispatchers.IO) {
        runCatching {
            val newId = "imp_${UUID.randomUUID().toString().take(8)}"
            val destDir = repository.presetDirectory(newId)
            val canonicalDest = destDir.canonicalFile
            var parsedPreset: LivePixelPreset? = null

            context.contentResolver.openInputStream(sourceUri)?.use { rawIn ->
                ZipInputStream(BufferedInputStream(rawIn)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val name = entry.name
                        if (!entry.isDirectory) {
                            when {
                                name == "preset.json" -> {
                                    val text = zis.bufferedReader(Charsets.UTF_8).readText()
                                    parsedPreset = json.decodeFromString(LivePixelPreset.serializer(), text)
                                }
                                name.startsWith("files/") -> {
                                    val relName = name.removePrefix("files/")
                                    val outFile = File(destDir, relName).canonicalFile
                                    // Zip-slip guard
                                    if (outFile.path.startsWith(canonicalDest.path + File.separator)) {
                                        outFile.parentFile?.mkdirs()
                                        FileOutputStream(outFile).use { fos -> zis.copyTo(fos) }
                                    }
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }

            val imported = parsedPreset?.copy(
                id = newId,
                isBuiltIn = false,
                updatedAtEpochMs = System.currentTimeMillis(),
            ) ?: run {
                destDir.deleteRecursively()
                return@withContext null
            }

            repository.savePreset(imported)
            imported
        }.getOrNull()
    }
}
