package com.livepixel.app.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.livepixel.app.pixelfx.SpriteSheetCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class PresetRepository(
    private val context: Context,
    private val dao: PresetDao,
    private val catalog: SpriteSheetCatalog,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    val presets: StateFlow<List<LivePixelPreset>> = dao.observeAll()
        .map { rows ->
            rows.mapNotNull { row ->
                runCatching { json.decodeFromString(LivePixelPreset.serializer(), row.payloadJson) }.getOrNull()
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    val settings: StateFlow<GlobalSettings> = dao.observeSettings()
        .map { row ->
            row?.let {
                runCatching { json.decodeFromString(GlobalSettings.serializer(), it.payloadJson) }.getOrNull()
            } ?: GlobalSettings()
        }
        .stateIn(scope, SharingStarted.Eagerly, GlobalSettings())

    val activePreset: Flow<LivePixelPreset> = combine(presets, settings) { list, cfg ->
        list.firstOrNull { it.id == cfg.activePresetId }
            ?: list.firstOrNull()
            ?: buildFallbackPreset()
    }

    init {
        scope.launch {
            reconcileBuiltInPresets()
        }
    }

    fun presetDirectory(presetId: String): File {
        return File(File(context.filesDir, "presets"), presetId).apply { mkdirs() }
    }

    suspend fun getActivePresetSync(): LivePixelPreset = withContext(Dispatchers.IO) {
        val cfg = dao.getSettings()?.let {
            runCatching { json.decodeFromString(GlobalSettings.serializer(), it.payloadJson) }.getOrNull()
        } ?: GlobalSettings()
        val all = dao.getAll().mapNotNull {
            runCatching { json.decodeFromString(LivePixelPreset.serializer(), it.payloadJson) }.getOrNull()
        }
        all.firstOrNull { it.id == cfg.activePresetId }
            ?: all.firstOrNull()
            ?: buildFallbackPreset()
    }

    suspend fun savePreset(preset: LivePixelPreset) = withContext(Dispatchers.IO) {
        val stamped = preset.copy(updatedAtEpochMs = System.currentTimeMillis())
        dao.upsert(
            PresetEntity(
                id = stamped.id,
                name = stamped.name,
                isBuiltIn = stamped.isBuiltIn,
                payloadJson = json.encodeToString(LivePixelPreset.serializer(), stamped),
                updatedAtEpochMs = stamped.updatedAtEpochMs,
            )
        )
    }

    suspend fun deletePreset(presetId: String) = withContext(Dispatchers.IO) {
        dao.deleteById(presetId)
        presetDirectory(presetId).deleteRecursively()
    }

    suspend fun updateSettings(transform: (GlobalSettings) -> GlobalSettings) = withContext(Dispatchers.IO) {
        val current = dao.getSettings()?.let {
            runCatching { json.decodeFromString(GlobalSettings.serializer(), it.payloadJson) }.getOrNull()
        } ?: GlobalSettings()
        val updated = transform(current)
        dao.upsertSettings(
            GlobalSettingsEntity(
                id = 1,
                payloadJson = json.encodeToString(GlobalSettings.serializer(), updated),
            )
        )
    }

    suspend fun setActivePreset(presetId: String) {
        updateSettings { it.copy(activePresetId = presetId) }
    }

    /**
     * Copies a user-picked video, GIF, or custom icon image into the preset's local
     * internal storage directory and returns the safe relative filename.
     */
    suspend fun copyUriToPresetDir(presetId: String, uri: Uri, prefix: String): Pair<String, String?>? =
        withContext(Dispatchers.IO) {
            val mime = context.contentResolver.getType(uri)
            val ext = guessExtension(uri, mime)
            val filename = "${prefix}_${UUID.randomUUID().toString().take(8)}.$ext"
            val dest = File(presetDirectory(presetId), filename)
            val ok = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dest).use { output ->
                        input.copyTo(output)
                    }
                } != null
            }.getOrDefault(false)
            if (ok) filename to mime else null
        }

    private fun guessExtension(uri: Uri, mime: String?): String {
        val fromMime = when {
            mime == null -> null
            mime.contains("gif", ignoreCase = true) -> "gif"
            mime.contains("webm", ignoreCase = true) -> "webm"
            mime.contains("mp4", ignoreCase = true) -> "mp4"
            mime.contains("png", ignoreCase = true) -> "png"
            mime.contains("webp", ignoreCase = true) -> "webp"
            mime.contains("jpeg", ignoreCase = true) || mime.contains("jpg", ignoreCase = true) -> "jpg"
            else -> null
        }
        if (fromMime != null) return fromMime

        val name = queryDisplayName(uri) ?: uri.lastPathSegment.orEmpty()
        val dot = name.lastIndexOf('.')
        return if (dot in 1 until name.lastIndex) name.substring(dot + 1).lowercase() else "bin"
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private suspend fun reconcileBuiltInPresets() {
        val existingRows = dao.getAll()
        for (row in existingRows) {
            if (!row.isBuiltIn) continue
            val parsed = runCatching {
                json.decodeFromString(LivePixelPreset.serializer(), row.payloadJson)
            }.getOrNull()
            val isStale = parsed == null ||
                row.id != "builtin_0" ||
                parsed.media.kind != MediaKind.PIXELFX_LOOP ||
                parsed.media.sourceRef != "scenes/fool-trio" ||
                parsed.icons.isNotEmpty()
            if (isStale) {
                deletePreset(row.id)
            }
        }

        val afterPruneRows = dao.getAll()
        if (afterPruneRows.none { it.id == "builtin_0" }) {
            val bg = catalog.getCatalog().backgrounds.firstOrNull()
            val solePreset = if (bg != null) {
                LivePixelPreset(
                    id = "builtin_0",
                    name = bg.label,
                    isBuiltIn = true,
                    media = MediaConfig(
                        kind = MediaKind.PIXELFX_LOOP,
                        sourceRef = bg.id,
                        dimAmount = 0.0f,
                        vignetteAmount = 0.0f,
                    ),
                    ambient = AmbientConfig(enabled = false),
                    icons = emptyList(),
                )
            } else {
                buildFallbackPreset()
            }
            savePreset(solePreset)
        }

        val remainingIds = dao.getAll().map { it.id }.toSet()
        val existingSettingsRow = dao.getSettings()
        val parsedSettings = existingSettingsRow?.let {
            runCatching { json.decodeFromString(GlobalSettings.serializer(), it.payloadJson) }.getOrNull()
        }
        if (existingSettingsRow == null ||
            parsedSettings == null ||
            parsedSettings.activePresetId !in remainingIds
        ) {
            val nextSettings = (parsedSettings ?: GlobalSettings()).copy(activePresetId = "builtin_0")
            dao.upsertSettings(
                GlobalSettingsEntity(
                    id = 1,
                    payloadJson = json.encodeToString(GlobalSettings.serializer(), nextSettings),
                )
            )
        }
    }

    private fun buildFallbackPreset(): LivePixelPreset {
        return LivePixelPreset(
            id = "builtin_0",
            name = "The Fool Trio",
            isBuiltIn = true,
            media = MediaConfig(
                kind = MediaKind.PIXELFX_LOOP,
                sourceRef = "scenes/fool-trio",
                dimAmount = 0.0f,
                vignetteAmount = 0.0f,
            ),
            ambient = AmbientConfig(enabled = false),
            icons = emptyList(),
        )
    }
}
