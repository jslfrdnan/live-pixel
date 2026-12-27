package com.livepixel.app

import android.Manifest
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.livepixel.app.data.IconSourceKind
import com.livepixel.app.data.LivePixelPreset
import com.livepixel.app.data.MediaKind
import com.livepixel.app.data.PixelIconBinding
import com.livepixel.app.data.SceneEditSession
import com.livepixel.app.data.ShortcutAction
import com.livepixel.app.data.ShortcutActionType
import com.livepixel.app.interactive.IconPlacementHelper
import com.livepixel.app.lockscreen.ScreenWakeMonitorService
import com.livepixel.app.pixelfx.AppIconPixelator
import com.livepixel.app.pixelfx.CustomIconImportResult
import com.livepixel.app.pixelfx.CustomIconImporter
import com.livepixel.app.pixelfx.ImportedCustomIcon
import com.livepixel.app.service.LivePixelWallpaperService
import com.livepixel.app.ui.editor.StudioEditorScreen
import com.livepixel.app.ui.gallery.GalleryScreen
import com.livepixel.app.ui.lockscreen.LockScreenSetupSheet
import com.livepixel.app.ui.theme.LivePixelTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as LivePixelApp

        setContent {
            LivePixelTheme {
                val scope = rememberCoroutineScope()
                val presets by app.repository.presets.collectAsState()
                val settings by app.repository.settings.collectAsState()

                var editSession by remember { mutableStateOf<SceneEditSession?>(null) }
                var showSaveConfirmDialog by remember { mutableStateOf(false) }
                var pendingExportPreset by remember { mutableStateOf<LivePixelPreset?>(null) }
                var showLockScreenSheet by remember { mutableStateOf(false) }

                fun updateDraft(presetId: String, updated: LivePixelPreset, addedFiles: Collection<String> = emptyList()) {
                    val current = editSession ?: return
                    if (current.draftPreset.id == presetId) {
                        editSession = current.withDraft(updated, addedFiles)
                    }
                }

                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) { _ ->
                    // Start wake monitor regardless; notification displays cleanly when granted on API 33+
                    ScreenWakeMonitorService.start(this@MainActivity)
                }

                // Pick Video (MP4/WebM) or Animated GIF for currently edited preset
                val mediaPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                ) { uri ->
                    val current = editSession?.draftPreset ?: return@rememberLauncherForActivityResult
                    if (uri == null) return@rememberLauncherForActivityResult
                    scope.launch {
                        val copied = app.repository.copyUriToPresetDir(current.id, uri, prefix = "bg")
                        if (copied != null) {
                            val (filename, mime) = copied
                            val isGif = filename.endsWith(".gif", ignoreCase = true) ||
                                mime?.contains("gif", ignoreCase = true) == true
                            val latest = editSession?.draftPreset?.takeIf { it.id == current.id } ?: current
                            val next = latest.copy(
                                media = latest.media.copy(
                                    kind = if (isGif) MediaKind.GIF else MediaKind.VIDEO,
                                    sourceRef = filename,
                                    trimStartMs = 0L,
                                    trimEndMs = -1L,
                                )
                            )
                            updateDraft(latest.id, next, listOf(filename))
                        } else {
                            Toast.makeText(this@MainActivity, "Failed to import media", Toast.LENGTH_SHORT).show()
                        }
                    }
                }

                // Custom animated/static icon import helpers & pending 2-step PNG+JSON state
                val customIconImporter = remember { CustomIconImporter(this@MainActivity) }
                var pendingSheetPngUri by remember { mutableStateOf<Uri?>(null) }
                var pendingSheetPngName by remember { mutableStateOf<String?>(null) }
                var pendingSheetJsonUri by remember { mutableStateOf<Uri?>(null) }
                var pendingSheetJsonName by remember { mutableStateOf<String?>(null) }

                fun clearPendingSheetPair() {
                    pendingSheetPngUri = null
                    pendingSheetPngName = null
                    pendingSheetJsonUri = null
                    pendingSheetJsonName = null
                }

                fun saveAndCloseSession(session: SceneEditSession, showToast: Boolean = true) {
                    showSaveConfirmDialog = false
                    editSession = null
                    clearPendingSheetPair()
                    scope.launch {
                        app.repository.savePreset(session.draftPreset)
                        app.repository.setActivePreset(session.draftPreset.id)
                        if (showToast) {
                            Toast.makeText(this@MainActivity, "Scene saved", Toast.LENGTH_SHORT).show()
                        }
                    }
                }

                fun discardAndCloseSession(session: SceneEditSession) {
                    showSaveConfirmDialog = false
                    editSession = null
                    clearPendingSheetPair()
                    scope.launch(Dispatchers.IO) {
                        val dir = app.repository.presetDirectory(session.originalPreset.id)
                        if (session.isNewScene) {
                            dir.deleteRecursively()
                        } else {
                            for (fileName in session.orphanFilesToDeleteOnDiscard()) {
                                val file = File(dir, fileName)
                                if (file.exists()) file.delete()
                            }
                        }
                    }
                }

                fun handleRequestBack() {
                    val session = editSession ?: return
                    if (session.hasUnsavedChanges) {
                        showSaveConfirmDialog = true
                    } else {
                        discardAndCloseSession(session)
                    }
                }

                fun handleRequestDone() {
                    val session = editSession ?: return
                    when {
                        session.hasUnsavedChanges -> showSaveConfirmDialog = true
                        session.isNewScene -> saveAndCloseSession(session, showToast = true)
                        else -> {
                            showSaveConfirmDialog = false
                            editSession = null
                            clearPendingSheetPair()
                        }
                    }
                }

                fun applyCustomIconResult(current: LivePixelPreset, result: CustomIconImportResult) {
                    when (result) {
                        is CustomIconImportResult.Success -> {
                            val imported: ImportedCustomIcon = result.icon
                            val latest = editSession?.draftPreset?.takeIf { it.id == current.id } ?: current
                            val (spawnX, spawnY) = IconPlacementHelper.nextSpawnPosition(latest.icons)
                            val icon = PixelIconBinding(
                                label = imported.label,
                                sourceKind = IconSourceKind.CUSTOM_IMAGE,
                                spriteRef = imported.spriteFileName,
                                normX = spawnX,
                                normY = spawnY,
                                clickable = false,
                                action = ShortcutAction(ShortcutActionType.NONE, displayLabel = "None"),
                            )
                            val addedFiles = buildList {
                                add(imported.spriteFileName)
                                if (imported.isAnimated) {
                                    val dot = imported.spriteFileName.lastIndexOf('.')
                                    if (dot > 0) add("${imported.spriteFileName.substring(0, dot)}.json")
                                }
                            }
                            val next = latest.copy(icons = latest.icons + icon)
                            updateDraft(latest.id, next, addedFiles)
                            val msg = if (imported.isAnimated) {
                                "Imported ${imported.label} (${imported.frameCount}f @ ${imported.fps}fps)"
                            } else {
                                "Imported ${imported.label}"
                            }
                            Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                        }
                        is CustomIconImportResult.Failure -> {
                            Toast.makeText(this@MainActivity, result.reason, Toast.LENGTH_LONG).show()
                        }
                    }
                }

                // Pick static image (PNG/WebP/JPG) or animated GIF for clickable icon
                val spritePicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                ) { uri ->
                    val current = editSession?.draftPreset ?: return@rememberLauncherForActivityResult
                    if (uri == null) return@rememberLauncherForActivityResult
                    scope.launch {
                        val result = customIconImporter.importImageOrGif(uri, app.repository.presetDirectory(current.id))
                        applyCustomIconResult(current, result)
                    }
                }

                // 2-step sprite sheet picker: PNG + JSON
                val sheetPngPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                ) { uri ->
                    if (uri != null) {
                        pendingSheetPngUri = uri
                        pendingSheetPngName = customIconImporter.queryDisplayName(uri) ?: "sprite.png"
                    }
                }

                val sheetJsonPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                ) { uri ->
                    if (uri != null) {
                        pendingSheetJsonUri = uri
                        pendingSheetJsonName = customIconImporter.queryDisplayName(uri) ?: "sprite.json"
                    }
                }

                // 1-tap sprite sheet .zip bundle picker
                val sheetZipPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                ) { uri ->
                    val current = editSession?.draftPreset ?: return@rememberLauncherForActivityResult
                    if (uri == null) return@rememberLauncherForActivityResult
                    scope.launch {
                        val result = customIconImporter.importSpriteSheetZip(uri, app.repository.presetDirectory(current.id))
                        applyCustomIconResult(current, result)
                    }
                }

                // Export .livepixel zip bundle
                val exportLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("application/zip"),
                ) { uri ->
                    val presetToExport = pendingExportPreset ?: return@rememberLauncherForActivityResult
                    pendingExportPreset = null
                    if (uri == null) return@rememberLauncherForActivityResult
                    scope.launch {
                        val ok = app.archiver.exportToUri(presetToExport, uri)
                        val msg = if (ok) "Exported ${presetToExport.name}.livepixel" else "Export failed"
                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                    }
                }

                // Import .livepixel zip bundle
                val importBundleLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                ) { uri ->
                    if (uri == null) return@rememberLauncherForActivityResult
                    scope.launch {
                        val imported = app.archiver.importFromUri(uri)
                        val msg = if (imported != null) "Imported '${imported.name}'" else "Invalid .livepixel bundle"
                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                    }
                }

                val activeSession = editSession
                BackHandler(enabled = activeSession != null) {
                    handleRequestBack()
                }
                if (activeSession == null) {
                    GalleryScreen(
                        presets = presets,
                        settings = settings,
                        onCreatePreset = {
                            val fresh = LivePixelPreset(
                                id = "user_${UUID.randomUUID().toString().take(8)}",
                                name = "Custom Pixel Scene",
                                isBuiltIn = false,
                            )
                            editSession = SceneEditSession(
                                originalPreset = fresh,
                                draftPreset = fresh,
                                isNewScene = true,
                            )
                        },
                        onEditPreset = { preset ->
                            editSession = SceneEditSession(
                                originalPreset = preset,
                                draftPreset = preset,
                                isNewScene = false,
                            )
                        },
                        onActivateAndApplyWallpaper = { preset ->
                            scope.launch {
                                app.repository.setActivePreset(preset.id)
                                openSystemLiveWallpaperChooser()
                            }
                        },
                        onDeletePreset = { preset ->
                            scope.launch { app.repository.deletePreset(preset.id) }
                        },
                        onExportPreset = { preset ->
                            pendingExportPreset = preset
                            val safeName = preset.name.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                            exportLauncher.launch("$safeName.livepixel")
                        },
                        onImportBundle = {
                            importBundleLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                        },
                        onOpenLockScreenSettings = {
                            showLockScreenSheet = true
                        },
                    )
                } else {
                    val activeEdit = activeSession.draftPreset
                    StudioEditorScreen(
                        preset = activeEdit,
                        hasUnsavedChanges = activeSession.hasUnsavedChanges,
                        pendingSheetPngName = pendingSheetPngName,
                        pendingSheetJsonName = pendingSheetJsonName,
                        onPresetChanged = { updated ->
                            updateDraft(activeEdit.id, updated)
                        },
                        onRequestBack = { handleRequestBack() },
                        onRequestDone = { handleRequestDone() },
                        onImportVideoOrGif = {
                            mediaPicker.launch(arrayOf("video/*", "image/gif"))
                        },
                        onAddPixelatedAppIcon = { appInfo ->
                            scope.launch {
                                val fileName = "app_${appInfo.packageName.replace('.', '_')}.png"
                                val dest = File(app.repository.presetDirectory(activeEdit.id), fileName)
                                val created = withContext(Dispatchers.IO) {
                                    AppIconPixelator.exportPixelatedAppIcon(this@MainActivity, appInfo.packageName, dest)
                                }
                                if (created != null) {
                                    val latest = editSession?.draftPreset?.takeIf { it.id == activeEdit.id } ?: activeEdit
                                    val (spawnX, spawnY) = IconPlacementHelper.nextSpawnPosition(latest.icons)
                                    val newIcon = PixelIconBinding(
                                        label = appInfo.label,
                                        sourceKind = IconSourceKind.PIXELATED_APP_ICON,
                                        spriteRef = fileName,
                                        normX = spawnX,
                                        normY = spawnY,
                                        action = ShortcutAction(
                                            type = ShortcutActionType.LAUNCH_APP,
                                            packageName = appInfo.packageName,
                                            displayLabel = appInfo.label,
                                        ),
                                    )
                                    val updated = latest.copy(icons = latest.icons + newIcon)
                                    updateDraft(latest.id, updated, listOf(fileName))
                                }
                            }
                        },
                        onImportCustomSprite = {
                            spritePicker.launch(arrayOf("image/*"))
                        },
                        onPickSheetPng = {
                            sheetPngPicker.launch(arrayOf("image/png"))
                        },
                        onPickSheetJson = {
                            sheetJsonPicker.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*"))
                        },
                        onConfirmSheetPair = {
                            val pngUri = pendingSheetPngUri
                            val jsonUri = pendingSheetJsonUri
                            clearPendingSheetPair()
                            if (pngUri != null && jsonUri != null) {
                                scope.launch {
                                    val result = customIconImporter.importSpriteSheetPair(
                                        pngUri = pngUri,
                                        jsonUri = jsonUri,
                                        presetDir = app.repository.presetDirectory(activeEdit.id),
                                    )
                                    applyCustomIconResult(activeEdit, result)
                                }
                            }
                        },
                        onImportSpriteZip = {
                            sheetZipPicker.launch(
                                arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*")
                            )
                        },
                        onDismissIconPicker = {
                            clearPendingSheetPair()
                        },
                    )
                }

                val pendingSession = editSession
                if (showSaveConfirmDialog && pendingSession != null) {
                    AlertDialog(
                        onDismissRequest = { showSaveConfirmDialog = false },
                        title = { Text("Save changes?") },
                        text = {
                            Text("You made edits to \"${pendingSession.draftPreset.name}\". Do you want to save and apply them to this scene?")
                        },
                        confirmButton = {
                            Button(onClick = { saveAndCloseSession(pendingSession, showToast = true) }) {
                                Text("Save")
                            }
                        },
                        dismissButton = {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { discardAndCloseSession(pendingSession) }) {
                                    Text("Discard", color = MaterialTheme.colorScheme.error)
                                }
                                TextButton(onClick = { showSaveConfirmDialog = false }) {
                                    Text("Cancel")
                                }
                            }
                        },
                    )
                }

                if (showLockScreenSheet) {
                    LockScreenSetupSheet(
                        settings = settings,
                        onDismiss = { showLockScreenSheet = false },
                        onToggleLockScreenMode = { enabled ->
                            scope.launch {
                                app.repository.updateSettings { it.copy(lockScreenModeEnabled = enabled) }
                                if (enabled) {
                                    val needsNotifPerm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                        ContextCompat.checkSelfPermission(
                                            this@MainActivity,
                                            Manifest.permission.POST_NOTIFICATIONS,
                                        ) != PackageManager.PERMISSION_GRANTED
                                    if (needsNotifPerm) {
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        ScreenWakeMonitorService.start(this@MainActivity)
                                    }
                                } else {
                                    ScreenWakeMonitorService.stop(this@MainActivity)
                                }
                            }
                        },
                        onTogglePixelClock = { showClock ->
                            scope.launch {
                                app.repository.updateSettings { it.copy(lockScreenShowPixelClock = showClock) }
                            }
                        },
                        onTogglePowerSaverThrottle = { throttle ->
                            scope.launch {
                                app.repository.updateSettings { it.copy(powerSaverAdaptiveThrottle = throttle) }
                            }
                        },
                    )
                }
            }
        }
    }

    private fun openSystemLiveWallpaperChooser() {
        val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
            putExtra(
                WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                ComponentName(this@MainActivity, LivePixelWallpaperService::class.java),
            )
        }
        runCatching { startActivity(intent) }.onFailure {
            runCatching { startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)) }
        }
    }
}
