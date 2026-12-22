package com.livepixel.app

import android.Manifest
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.livepixel.app.data.IconSourceKind
import com.livepixel.app.data.LivePixelPreset
import com.livepixel.app.data.MediaKind
import com.livepixel.app.data.PixelIconBinding
import com.livepixel.app.data.ShortcutAction
import com.livepixel.app.data.ShortcutActionType
import com.livepixel.app.interactive.IconPlacementHelper
import com.livepixel.app.lockscreen.ScreenWakeMonitorService
import com.livepixel.app.pixelfx.AppIconPixelator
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

                var editingPreset by remember { mutableStateOf<LivePixelPreset?>(null) }
                var pendingExportPreset by remember { mutableStateOf<LivePixelPreset?>(null) }
                var showLockScreenSheet by remember { mutableStateOf(false) }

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
                    val current = editingPreset ?: return@rememberLauncherForActivityResult
                    if (uri == null) return@rememberLauncherForActivityResult
                    scope.launch {
                        val copied = app.repository.copyUriToPresetDir(current.id, uri, prefix = "bg")
                        if (copied != null) {
                            val (filename, mime) = copied
                            val isGif = filename.endsWith(".gif", ignoreCase = true) ||
                                mime?.contains("gif", ignoreCase = true) == true
                            val next = current.copy(
                                media = current.media.copy(
                                    kind = if (isGif) MediaKind.GIF else MediaKind.VIDEO,
                                    sourceRef = filename,
                                    trimStartMs = 0L,
                                    trimEndMs = -1L,
                                )
                            )
                            editingPreset = next
                            app.repository.savePreset(next)
                        } else {
                            Toast.makeText(this@MainActivity, "Failed to import media", Toast.LENGTH_SHORT).show()
                        }
                    }
                }

                // Pick custom PNG sprite for clickable icon
                val spritePicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                ) { uri ->
                    val current = editingPreset ?: return@rememberLauncherForActivityResult
                    if (uri == null) return@rememberLauncherForActivityResult
                    scope.launch {
                        val copied = app.repository.copyUriToPresetDir(current.id, uri, prefix = "icon")
                        if (copied != null) {
                            val (filename, _) = copied
                            val latest = editingPreset?.takeIf { it.id == current.id } ?: current
                            val (spawnX, spawnY) = IconPlacementHelper.nextSpawnPosition(latest.icons)
                            val icon = PixelIconBinding(
                                label = "Custom",
                                sourceKind = IconSourceKind.CUSTOM_IMAGE,
                                spriteRef = filename,
                                normX = spawnX,
                                normY = spawnY,
                                action = ShortcutAction(ShortcutActionType.OPEN_CAMERA, displayLabel = "Camera"),
                            )
                            val next = latest.copy(icons = latest.icons + icon)
                            editingPreset = next
                            app.repository.savePreset(next)
                        }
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

                val activeEdit = editingPreset
                BackHandler(enabled = activeEdit != null) {
                    val finalPreset = editingPreset
                    editingPreset = null
                    if (finalPreset != null) {
                        scope.launch {
                            app.repository.savePreset(finalPreset)
                            app.repository.setActivePreset(finalPreset.id)
                        }
                    }
                }
                if (activeEdit == null) {
                    GalleryScreen(
                        presets = presets,
                        settings = settings,
                        onCreatePreset = {
                            val fresh = LivePixelPreset(
                                id = "user_${UUID.randomUUID().toString().take(8)}",
                                name = "Custom Pixel Scene",
                                isBuiltIn = false,
                            )
                            scope.launch {
                                app.repository.savePreset(fresh)
                                editingPreset = fresh
                            }
                        },
                        onEditPreset = { preset ->
                            editingPreset = preset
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
                    StudioEditorScreen(
                        preset = activeEdit,
                        onPresetChanged = { updated ->
                            editingPreset = updated
                            scope.launch { app.repository.savePreset(updated) }
                        },
                        onSaveAndClose = {
                            val finalPreset = editingPreset
                            editingPreset = null
                            if (finalPreset != null) {
                                scope.launch {
                                    app.repository.savePreset(finalPreset)
                                    app.repository.setActivePreset(finalPreset.id)
                                }
                            }
                        },
                        onImportVideoOrGif = {
                            mediaPicker.launch(arrayOf("video/*", "image/gif"))
                        },
                        onAddPixelFxIcon = { entry ->
                            val (spawnX, spawnY) = IconPlacementHelper.nextSpawnPosition(activeEdit.icons)
                            val newIcon = PixelIconBinding(
                                label = entry.label,
                                sourceKind = IconSourceKind.PIXELFX_SPRITE,
                                spriteRef = entry.id,
                                normX = spawnX,
                                normY = spawnY,
                                action = ShortcutAction(ShortcutActionType.OPEN_CAMERA, displayLabel = "Camera"),
                            )
                            val updated = activeEdit.copy(icons = activeEdit.icons + newIcon)
                            editingPreset = updated
                            scope.launch { app.repository.savePreset(updated) }
                        },
                        onAddPixelatedAppIcon = { appInfo ->
                            scope.launch {
                                val fileName = "app_${appInfo.packageName.replace('.', '_')}.png"
                                val dest = File(app.repository.presetDirectory(activeEdit.id), fileName)
                                val created = withContext(Dispatchers.IO) {
                                    AppIconPixelator.exportPixelatedAppIcon(this@MainActivity, appInfo.packageName, dest)
                                }
                                if (created != null) {
                                    val latest = editingPreset?.takeIf { it.id == activeEdit.id } ?: activeEdit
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
                                    editingPreset = updated
                                    app.repository.savePreset(updated)
                                }
                            }
                        },
                        onImportCustomSprite = {
                            spritePicker.launch(arrayOf("image/png", "image/webp", "image/jpeg"))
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
