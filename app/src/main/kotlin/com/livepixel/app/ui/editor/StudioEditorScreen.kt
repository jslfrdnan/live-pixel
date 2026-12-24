package com.livepixel.app.ui.editor

import android.graphics.BitmapFactory
import android.opengl.GLSurfaceView
import android.view.MotionEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.livepixel.app.LivePixelApp
import com.livepixel.app.data.IconSourceKind
import com.livepixel.app.data.LivePixelPreset
import com.livepixel.app.data.MediaKind
import com.livepixel.app.data.PixelIconBinding
import com.livepixel.app.data.ShortcutAction
import com.livepixel.app.data.ShortcutActionType
import com.livepixel.app.interactive.IconPlacementHelper
import com.livepixel.app.interactive.PixelIconController
import com.livepixel.app.pixelfx.AsepriteSheetParser
import com.livepixel.app.pixelfx.CatalogEntry
import com.livepixel.app.pixelfx.InstalledAppInfo
import com.livepixel.app.render.LivePixelRenderer
import java.io.File
import kotlin.math.hypot
import kotlin.math.roundToInt

@Composable
fun StudioEditorScreen(
    preset: LivePixelPreset,
    pendingSheetPngName: String? = null,
    pendingSheetJsonName: String? = null,
    onPresetChanged: (LivePixelPreset) -> Unit,
    onSaveAndClose: () -> Unit,
    onImportVideoOrGif: () -> Unit,
    onAddPixelFxIcon: (CatalogEntry) -> Unit,
    onAddPixelatedAppIcon: (InstalledAppInfo) -> Unit,
    onImportCustomSprite: () -> Unit,
    onPickSheetPng: () -> Unit = {},
    onPickSheetJson: () -> Unit = {},
    onConfirmSheetPair: () -> Unit = {},
    onImportSpriteZip: () -> Unit = {},
    onDismissIconPicker: () -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.applicationContext as LivePixelApp
    val catalog = remember { app.catalog.getCatalog() }
    val iconController = remember { PixelIconController() }

    var renderer by remember { mutableStateOf<LivePixelRenderer?>(null) }
    var glView by remember { mutableStateOf<GLSurfaceView?>(null) }

    var activeTab by remember { mutableIntStateOf(0) }
    var isDockExpanded by remember { mutableStateOf(true) }
    var selectedIconId by remember { mutableStateOf(preset.icons.firstOrNull()?.id) }
    var draggingIconId by remember { mutableStateOf<String?>(null) }
    var snappedCenterX by remember { mutableStateOf(false) }
    var snappedCenterY by remember { mutableStateOf(false) }
    var knownIconIds by remember(preset.id) { mutableStateOf(preset.icons.map { it.id }.toSet()) }
    var showIconPicker by remember { mutableStateOf(false) }
    var showActionPickerForIconId by remember { mutableStateOf<String?>(null) }
    val latestOnPresetChanged by rememberUpdatedState(onPresetChanged)
    val latestIsDockExpanded by rememberUpdatedState(isDockExpanded)
    val isDragging = draggingIconId != null

    val iconIds = preset.icons.map { it.id }
    LaunchedEffect(iconIds) {
        val addedId = iconIds.lastOrNull { it !in knownIconIds }
        knownIconIds = iconIds.toSet()
        if (addedId != null) {
            selectedIconId = addedId
            isDockExpanded = false
        } else if (selectedIconId != null && selectedIconId !in knownIconIds) {
            selectedIconId = iconIds.firstOrNull()
        }
    }

    val selectedIcon = preset.icons.firstOrNull { it.id == selectedIconId }
    val selectedSpriteAspect = remember(
        preset.id,
        selectedIcon?.id,
        selectedIcon?.sourceKind,
        selectedIcon?.spriteRef,
    ) {
        selectedIcon?.let { icon ->
            when (icon.sourceKind) {
                IconSourceKind.PIXELFX_SPRITE -> {
                    val entry = app.catalog.findById(icon.spriteRef, role = "icons")
                    if (entry != null && entry.frameWidth > 0) {
                        entry.frameHeight.toFloat() / entry.frameWidth.toFloat()
                    } else {
                        1f
                    }
                }
                IconSourceKind.PIXELATED_APP_ICON,
                IconSourceKind.CUSTOM_IMAGE -> {
                    val presetDir = app.repository.presetDirectory(preset.id)
                    val direct = File(icon.spriteRef)
                    val file = when {
                        direct.isAbsolute && direct.exists() -> direct
                        File(presetDir, icon.spriteRef).exists() -> File(presetDir, icon.spriteRef)
                        File(context.filesDir, icon.spriteRef).exists() -> File(context.filesDir, icon.spriteRef)
                        else -> null
                    }
                    if (file != null) {
                        val jsonSibling = File(file.parentFile, "${file.nameWithoutExtension}.json")
                        val fromJson = if (jsonSibling.exists()) {
                            runCatching {
                                val parsed = AsepriteSheetParser.parse(jsonSibling.readText())
                                if (parsed.frameWidth > 0 && parsed.frameHeight > 0) {
                                    parsed.frameHeight.toFloat() / parsed.frameWidth.toFloat()
                                } else {
                                    null
                                }
                            }.getOrNull()
                        } else {
                            null
                        }
                        if (fromJson != null) {
                            fromJson
                        } else {
                            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeFile(file.absolutePath, opts)
                            if (opts.outWidth > 0 && opts.outHeight > 0) {
                                opts.outHeight.toFloat() / opts.outWidth.toFloat()
                            } else {
                                1f
                            }
                        }
                    } else {
                        1f
                    }
                }
            }
        } ?: 1f
    }

    DisposableEffect(Unit) {
        onDispose {
            val r = renderer
            glView?.queueEvent { r?.releaseGl() }
            iconController.clear()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Full-bleed live OpenGL ES 3.0 preview (identical to WallpaperService & LockScreenActivity)
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                GLSurfaceView(ctx).apply {
                    setEGLContextClientVersion(3)
                    preserveEGLContextOnPause = true
                    val r = LivePixelRenderer(
                        context = ctx,
                        catalog = app.catalog,
                        iconController = iconController,
                        presetDirResolver = { id -> app.repository.presetDirectory(id) },
                        onRequestRender = { requestRender() },
                    )
                    setRenderer(r)
                    renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY

                    var downX = 0f
                    var downY = 0f
                    var downHitIcon = false
                    var maxMoveDist = 0f

                    setOnTouchListener { view, event ->
                        val current = r.getCurrentPreset()
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> {
                                downX = event.x
                                downY = event.y
                                maxMoveDist = 0f
                                val hit = iconController.hitTest(
                                    event.x,
                                    event.y,
                                    r.viewportWidth,
                                    r.viewportHeight,
                                    current.icons,
                                )
                                downHitIcon = hit != null
                                if (hit != null) {
                                    selectedIconId = hit.id
                                    draggingIconId = hit.id
                                    val snapState = IconPlacementHelper.clampAndSnap(hit.normX, hit.normY)
                                    snappedCenterX = snapState.snappedCenterX
                                    snappedCenterY = snapState.snappedCenterY
                                    if (hit.clickable) {
                                        iconController.triggerTapVisual(hit)
                                    }
                                    view.parent?.requestDisallowInterceptTouchEvent(true)
                                }
                            }

                            MotionEvent.ACTION_MOVE -> {
                                val dist = hypot((event.x - downX).toDouble(), (event.y - downY).toDouble()).toFloat()
                                if (dist > maxMoveDist) maxMoveDist = dist
                                val dragId = draggingIconId
                                if (dragId != null && r.viewportWidth > 0 && r.viewportHeight > 0) {
                                    val rawX = event.x / r.viewportWidth.toFloat()
                                    val rawY = event.y / r.viewportHeight.toFloat()
                                    val placed = IconPlacementHelper.clampAndSnap(rawX, rawY)
                                    snappedCenterX = placed.snappedCenterX
                                    snappedCenterY = placed.snappedCenterY
                                    val updatedIcons = current.icons.map { icon ->
                                        if (icon.id == dragId) {
                                            icon.copy(normX = placed.normX, normY = placed.normY)
                                        } else {
                                            icon
                                        }
                                    }
                                    val updatedPreset = current.copy(icons = updatedIcons)
                                    r.updatePreset(updatedPreset, powerSaverThrottle = false)
                                    latestOnPresetChanged(updatedPreset)
                                }
                            }

                            MotionEvent.ACTION_UP -> {
                                val dist = hypot((event.x - downX).toDouble(), (event.y - downY).toDouble()).toFloat()
                                if (dist > maxMoveDist) maxMoveDist = dist
                                if (!downHitIcon && maxMoveDist < 24f && latestIsDockExpanded) {
                                    isDockExpanded = false
                                }
                                draggingIconId = null
                                snappedCenterX = false
                                snappedCenterY = false
                                downHitIcon = false
                                view.parent?.requestDisallowInterceptTouchEvent(false)
                            }

                            MotionEvent.ACTION_CANCEL -> {
                                draggingIconId = null
                                snappedCenterX = false
                                snappedCenterY = false
                                downHitIcon = false
                                view.parent?.requestDisallowInterceptTouchEvent(false)
                            }
                        }
                        true
                    }

                    renderer = r
                    glView = this
                }
            },
            update = {
                renderer?.updatePreset(preset, powerSaverThrottle = false)
            },
        )

        // Non-interactive alignment guides & selection frame overlay (no touch/pointer modifiers)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val snapAccent = Color(0xFF7DD3FC)
            if (isDragging) {
                val centerX = size.width * 0.5f
                val centerY = size.height * 0.5f
                val guideDash = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))
                drawLine(
                    color = if (snappedCenterX) snapAccent else Color.White.copy(alpha = 0.22f),
                    start = Offset(centerX, 0f),
                    end = Offset(centerX, size.height),
                    strokeWidth = if (snappedCenterX) 2.dp.toPx() else 1.dp.toPx(),
                    pathEffect = if (snappedCenterX) null else guideDash,
                )
                drawLine(
                    color = if (snappedCenterY) snapAccent else Color.White.copy(alpha = 0.22f),
                    start = Offset(0f, centerY),
                    end = Offset(size.width, centerY),
                    strokeWidth = if (snappedCenterY) 2.dp.toPx() else 1.dp.toPx(),
                    pathEffect = if (snappedCenterY) null else guideDash,
                )
            }

            if (selectedIcon != null) {
                val cx = selectedIcon.normX * size.width
                val cy = selectedIcon.normY * size.height
                val halfW = selectedIcon.sizeFraction * size.width * 0.5f
                val halfH = halfW * selectedSpriteAspect
                val pad = 6.dp.toPx()
                val frameColor = when {
                    isDragging && (snappedCenterX || snappedCenterY) -> snapAccent
                    isDragging -> Color.White.copy(alpha = 0.90f)
                    else -> Color.White.copy(alpha = 0.55f)
                }
                drawRoundRect(
                    color = frameColor,
                    topLeft = Offset(cx - halfW - pad, cy - halfH - pad),
                    size = Size((halfW + pad) * 2f, (halfH + pad) * 2f),
                    cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
                    style = Stroke(
                        width = if (isDragging) 2.dp.toPx() else 1.5.dp.toPx(),
                        pathEffect = if (isDragging) null else PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
                    ),
                )
            }
        }

        // Non-interactive floating coordinate pill while dragging
        val draggingIcon = preset.icons.firstOrNull { it.id == draggingIconId }
        AnimatedVisibility(
            visible = isDragging && draggingIcon != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 12.dp),
        ) {
            val icon = draggingIcon ?: return@AnimatedVisibility
            val xPct = (icon.normX * 100f).roundToInt()
            val yPct = (icon.normY * 100f).roundToInt()
            val snapped = snappedCenterX || snappedCenterY
            val coordText = buildString {
                append("X $xPct% • Y $yPct%")
                if (snapped) append(" • CENTER")
            }
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                contentColor = if (snapped) Color(0xFF7DD3FC) else Color.White,
                shape = RoundedCornerShape(999.dp),
            ) {
                Text(
                    text = coordText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }

        // Top Studio Header Bar (auto-hides while dragging)
        AnimatedVisibility(
            visible = !isDragging,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onSaveAndClose) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = preset.name,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (isDockExpanded) {
                            "Drag icons on preview • Tap preview to hide menu"
                        } else {
                            "Drag pixel icons anywhere on screen"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.72f),
                    )
                }
                IconButton(onClick = onSaveAndClose) {
                    Icon(Icons.Default.Check, contentDescription = "Done", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }

        // Collapsible Bottom Studio Control Dock (auto-hides while dragging)
        AnimatedVisibility(
            visible = isDockExpanded && !isDragging,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { isDockExpanded = false }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Spacer(modifier = Modifier.width(48.dp))
                        Box(
                            modifier = Modifier
                                .width(36.dp)
                                .height(4.dp)
                                .background(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                    shape = RoundedCornerShape(999.dp),
                                ),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Hide",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = "Hide controls",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    TabRow(selectedTabIndex = activeTab) {
                        Tab(selected = activeTab == 0, onClick = { activeTab = 0 }, text = { Text("Media") })
                        Tab(selected = activeTab == 1, onClick = { activeTab = 1 }, text = { Text("Ambient") })
                        Tab(selected = activeTab == 2, onClick = { activeTab = 2 }, text = { Text("Icons (${preset.icons.size})") })
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(275.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        when (activeTab) {
                            0 -> MediaControlsTab(
                                preset = preset,
                                pixelfxBackgrounds = catalog.backgrounds,
                                onPresetChanged = onPresetChanged,
                                onImportVideoOrGif = onImportVideoOrGif,
                            )

                            1 -> AmbientControlsTab(
                                preset = preset,
                                pixelfxAmbients = catalog.ambient,
                                onPresetChanged = onPresetChanged,
                            )

                            2 -> IconsControlsTab(
                                preset = preset,
                                selectedIconId = selectedIconId,
                                bursts = catalog.bursts,
                                onSelectIcon = { selectedIconId = it },
                                onAddIconClick = { showIconPicker = true },
                                onPlaceOnScreenClick = { isDockExpanded = false },
                                onEditActionClick = { showActionPickerForIconId = it },
                                onPresetChanged = onPresetChanged,
                            )
                        }
                    }
                }
            }
        }

        // Compact floating "Controls" pill when dock is collapsed and not dragging
        AnimatedVisibility(
            visible = !isDockExpanded && !isDragging,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(16.dp),
        ) {
            Surface(
                onClick = { isDockExpanded = true },
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(999.dp),
                shadowElevation = 6.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = "Show controls",
                    )
                    Text(
                        text = "Controls",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }

    if (showIconPicker) {
        IconPickerSheet(
            pixelfxIcons = catalog.icons,
            pendingSheetPngName = pendingSheetPngName,
            pendingSheetJsonName = pendingSheetJsonName,
            onDismiss = {
                showIconPicker = false
                onDismissIconPicker()
            },
            onPickPixelFxIcon = { entry ->
                showIconPicker = false
                onAddPixelFxIcon(entry)
            },
            onPickPixelatedApp = { appInfo ->
                showIconPicker = false
                onAddPixelatedAppIcon(appInfo)
            },
            onImportCustomSprite = {
                showIconPicker = false
                onImportCustomSprite()
            },
            onPickSheetPng = onPickSheetPng,
            onPickSheetJson = onPickSheetJson,
            onConfirmSheetPair = {
                showIconPicker = false
                onConfirmSheetPair()
            },
            onImportSpriteZip = {
                showIconPicker = false
                onImportSpriteZip()
            },
        )
    }

    val editingActionForId = showActionPickerForIconId
    if (editingActionForId != null) {
        ActionTargetPickerSheet(
            onDismiss = { showActionPickerForIconId = null },
            onPickSystemAction = { action ->
                val updated = preset.icons.map { icon ->
                    if (icon.id == editingActionForId) icon.copy(action = action) else icon
                }
                onPresetChanged(preset.copy(icons = updated))
                showActionPickerForIconId = null
            },
            onPickApp = { appInfo ->
                val action = ShortcutAction(
                    type = ShortcutActionType.LAUNCH_APP,
                    packageName = appInfo.packageName,
                    displayLabel = appInfo.label,
                )
                val updated = preset.icons.map { icon ->
                    if (icon.id == editingActionForId) icon.copy(action = action, label = appInfo.label) else icon
                }
                onPresetChanged(preset.copy(icons = updated))
                showActionPickerForIconId = null
            },
        )
    }
}

@Composable
private fun MediaControlsTab(
    preset: LivePixelPreset,
    pixelfxBackgrounds: List<CatalogEntry>,
    onPresetChanged: (LivePixelPreset) -> Unit,
    onImportVideoOrGif: () -> Unit,
) {
    val m = preset.media
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = preset.name,
            onValueChange = { onPresetChanged(preset.copy(name = it)) },
            label = { Text("Scene Name") },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        Button(onClick = onImportVideoOrGif) {
            Icon(Icons.Default.Movie, contentDescription = null)
            Spacer(modifier = Modifier.width(6.dp))
            Text("Video / GIF")
        }
    }

    Text(
        text = "Bundled pixelfx Loops",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(pixelfxBackgrounds, key = { it.id }) { bg ->
            val selected = m.kind == MediaKind.PIXELFX_LOOP && m.sourceRef == bg.id
            FilterChip(
                selected = selected,
                onClick = {
                    onPresetChanged(
                        preset.copy(media = m.copy(kind = MediaKind.PIXELFX_LOOP, sourceRef = bg.id))
                    )
                },
                label = { Text(bg.label) },
            )
        }
    }

    LabeledSlider("Zoom", m.zoom, 1.0f..2.5f, "${"%.2f".format(m.zoom)}x") {
        onPresetChanged(preset.copy(media = m.copy(zoom = it)))
    }
    LabeledSlider("Pan X", m.panX, -0.45f..0.45f, "${"%.2f".format(m.panX)}") {
        onPresetChanged(preset.copy(media = m.copy(panX = it)))
    }
    LabeledSlider("Pan Y", m.panY, -0.45f..0.45f, "${"%.2f".format(m.panY)}") {
        onPresetChanged(preset.copy(media = m.copy(panY = it)))
    }
    LabeledSlider("Playback Speed", m.speed, 0.25f..2.0f, "${"%.2f".format(m.speed)}x") {
        onPresetChanged(preset.copy(media = m.copy(speed = it)))
    }
    LabeledSlider("Dim Background", m.dimAmount, 0f..0.65f, "${(m.dimAmount * 100).toInt()}%") {
        onPresetChanged(preset.copy(media = m.copy(dimAmount = it)))
    }
    LabeledSlider("Vignette", m.vignetteAmount, 0f..1.0f, "${(m.vignetteAmount * 100).toInt()}%") {
        onPresetChanged(preset.copy(media = m.copy(vignetteAmount = it)))
    }

    if (m.kind == MediaKind.VIDEO) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Mute Video Audio")
            Switch(
                checked = m.muted,
                onCheckedChange = { onPresetChanged(preset.copy(media = m.copy(muted = it))) },
            )
        }

        val startSec = (m.trimStartMs / 1000f)
        val endSec = if (m.trimEndMs > 0L) (m.trimEndMs / 1000f) else 0f
        LabeledSlider("Trim Start (sec)", startSec, 0f..30f, "${"%.1f".format(startSec)}s") {
            val startMs = (it * 1000L).toLong()
            val validEnd = if (m.trimEndMs in 1..startMs) startMs + 1000L else m.trimEndMs
            onPresetChanged(preset.copy(media = m.copy(trimStartMs = startMs, trimEndMs = validEnd)))
        }
        LabeledSlider("Trim End (0 = full)", endSec, 0f..30f, if (endSec <= 0.1f) "Full" else "${"%.1f".format(endSec)}s") {
            val endMs = if (it <= 0.2f) -1L else (it * 1000L).toLong().coerceAtLeast(m.trimStartMs + 500L)
            onPresetChanged(preset.copy(media = m.copy(trimEndMs = endMs)))
        }
    }
}

@Composable
private fun AmbientControlsTab(
    preset: LivePixelPreset,
    pixelfxAmbients: List<CatalogEntry>,
    onPresetChanged: (LivePixelPreset) -> Unit,
) {
    val amb = preset.ambient
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text("pixelfx Ambient Weather Overlay", fontWeight = FontWeight.SemiBold)
            Text(
                text = "Layer crisp pixel snow, rain, fireflies, or petals over any video/GIF",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = amb.enabled,
            onCheckedChange = { onPresetChanged(preset.copy(ambient = amb.copy(enabled = it))) },
        )
    }

    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(pixelfxAmbients, key = { it.id }) { item ->
            FilterChip(
                selected = amb.effectId == item.id,
                onClick = {
                    onPresetChanged(preset.copy(ambient = amb.copy(enabled = true, effectId = item.id)))
                },
                label = { Text(item.label) },
            )
        }
    }

    LabeledSlider("Overlay Opacity", amb.opacity, 0.1f..1.0f, "${(amb.opacity * 100).toInt()}%") {
        onPresetChanged(preset.copy(ambient = amb.copy(opacity = it)))
    }
    LabeledSlider("Overlay Speed", amb.speed, 0.25f..2.0f, "${"%.2f".format(amb.speed)}x") {
        onPresetChanged(preset.copy(ambient = amb.copy(speed = it)))
    }
}

@Composable
private fun IconsControlsTab(
    preset: LivePixelPreset,
    selectedIconId: String?,
    bursts: List<CatalogEntry>,
    onSelectIcon: (String) -> Unit,
    onAddIconClick: () -> Unit,
    onPlaceOnScreenClick: () -> Unit,
    onEditActionClick: (String) -> Unit,
    onPresetChanged: (LivePixelPreset) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Placed Icons", fontWeight = FontWeight.SemiBold)
        Button(onClick = onAddIconClick) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(modifier = Modifier.width(4.dp))
            Text("Add Icon")
        }
    }

    if (preset.icons.isEmpty()) {
        Text(
            text = "No pixel icons yet. Tap 'Add Icon' to place an animated pixelfx sprite or pixelated app icon.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }

    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(preset.icons, key = { it.id }) { icon ->
            FilterChip(
                selected = icon.id == selectedIconId,
                onClick = { onSelectIcon(icon.id) },
                label = { Text(icon.label.ifBlank { "Icon" }) },
            )
        }
    }

    val selected: PixelIconBinding = preset.icons.firstOrNull { it.id == selectedIconId } ?: preset.icons.first()

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Clickable")
            Text(
                text = "Off = decorative only (no tap action or burst)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = selected.clickable,
            onCheckedChange = { isClickable ->
                val updated = preset.icons.map { if (it.id == selected.id) it.copy(clickable = isClickable) else it }
                onPresetChanged(preset.copy(icons = updated))
            },
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected.clickable) {
            val actionLabel = if (selected.action.type == ShortcutActionType.NONE) {
                "None (Visual Only)"
            } else {
                selected.action.displayLabel.ifBlank { selected.action.type.name }
            }
            OutlinedButton(
                onClick = { onEditActionClick(selected.id) },
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Default.TouchApp, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Tap -> $actionLabel")
            }
        } else {
            Text(
                text = "Decorative sprite (not clickable)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
        IconButton(
            onClick = {
                val remaining = preset.icons.filterNot { it.id == selected.id }
                onPresetChanged(preset.copy(icons = remaining))
            },
        ) {
            Icon(Icons.Default.Delete, contentDescription = "Remove icon", tint = MaterialTheme.colorScheme.error)
        }
    }

    OutlinedButton(
        onClick = onPlaceOnScreenClick,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(Icons.Default.OpenWith, contentDescription = null)
        Spacer(modifier = Modifier.width(6.dp))
        Text("Place on Screen")
    }

    LabeledSlider(
        label = "Position X",
        value = selected.normX,
        range = IconPlacementHelper.MIN_NORM_X..IconPlacementHelper.MAX_NORM_X,
        valueLabel = "${(selected.normX * 100f).roundToInt()}%",
    ) { nx ->
        val updated = preset.icons.map { if (it.id == selected.id) it.copy(normX = nx) else it }
        onPresetChanged(preset.copy(icons = updated))
    }

    LabeledSlider(
        label = "Position Y",
        value = selected.normY,
        range = IconPlacementHelper.MIN_NORM_Y..IconPlacementHelper.MAX_NORM_Y,
        valueLabel = "${(selected.normY * 100f).roundToInt()}%",
    ) { ny ->
        val updated = preset.icons.map { if (it.id == selected.id) it.copy(normY = ny) else it }
        onPresetChanged(preset.copy(icons = updated))
    }

    LabeledSlider("Icon Size", selected.sizeFraction, 0.08f..0.28f, "${(selected.sizeFraction * 100).toInt()}%") { size ->
        val updated = preset.icons.map { if (it.id == selected.id) it.copy(sizeFraction = size) else it }
        onPresetChanged(preset.copy(icons = updated))
    }

    LabeledSlider("Opacity", selected.opacity, 0.25f..1.0f, "${(selected.opacity * 100).toInt()}%") { alpha ->
        val updated = preset.icons.map { if (it.id == selected.id) it.copy(opacity = alpha) else it }
        onPresetChanged(preset.copy(icons = updated))
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Gentle Idle Float")
        Switch(
            checked = selected.idleBob,
            onCheckedChange = { bob ->
                val updated = preset.icons.map { if (it.id == selected.id) it.copy(idleBob = bob) else it }
                onPresetChanged(preset.copy(icons = updated))
            },
        )
    }

    if (selected.clickable) {
        Text(
            text = "Tap Burst Effect",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "burst_none") {
                FilterChip(
                    selected = selected.tapBurstId.isBlank(),
                    onClick = {
                        val updated = preset.icons.map { if (it.id == selected.id) it.copy(tapBurstId = "") else it }
                        onPresetChanged(preset.copy(icons = updated))
                    },
                    label = { Text("None") },
                )
            }
            items(bursts, key = { it.id }) { b ->
                FilterChip(
                    selected = selected.tapBurstId == b.id,
                    onClick = {
                        val updated = preset.icons.map { if (it.id == selected.id) it.copy(tapBurstId = b.id) else it }
                        onPresetChanged(preset.copy(icons = updated))
                    },
                    label = { Text(b.label) },
                )
            }
        }
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueLabel: String,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text = label, style = MaterialTheme.typography.bodySmall)
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(value = value.coerceIn(range), onValueChange = onValueChange, valueRange = range)
    }
}
