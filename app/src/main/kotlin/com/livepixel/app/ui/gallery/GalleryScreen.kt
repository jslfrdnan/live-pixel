package com.livepixel.app.ui.gallery

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.livepixel.app.data.GlobalSettings
import com.livepixel.app.data.LivePixelPreset
import com.livepixel.app.data.MediaKind

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    presets: List<LivePixelPreset>,
    settings: GlobalSettings,
    onCreatePreset: () -> Unit,
    onEditPreset: (LivePixelPreset) -> Unit,
    onActivateAndApplyWallpaper: (LivePixelPreset) -> Unit,
    onDeletePreset: (LivePixelPreset) -> Unit,
    onExportPreset: (LivePixelPreset) -> Unit,
    onImportBundle: () -> Unit,
    onOpenLockScreenSettings: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(text = "LivePixel", fontWeight = FontWeight.Bold)
                        Text(
                            text = "Video, GIF & pixelfx Live Wallpaper Studio",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                actions = {
                    IconButton(onClick = onImportBundle) {
                        Icon(Icons.Default.FileDownload, contentDescription = "Import .livepixel")
                    }
                    IconButton(onClick = onOpenLockScreenSettings) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Lock-Screen Mode",
                            tint = if (settings.lockScreenModeEnabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onCreatePreset,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Icon(Icons.Default.Add, contentDescription = "New Scene")
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = if (settings.lockScreenModeEnabled) {
                        BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                    } else {
                        null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenLockScreenSettings),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (settings.lockScreenModeEnabled) {
                                    "Lock-Screen Mode: ON"
                                } else {
                                    "Lock-Screen Mode: OFF"
                                },
                                fontWeight = FontWeight.Bold,
                                color = if (settings.lockScreenModeEnabled) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                            Text(
                                text = "Tap to configure wake-overlay clickable pixel icons, pixel time readout & battery settings",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(Icons.Default.Lock, contentDescription = null)
                    }
                }
            }

            items(presets, key = { it.id }) { preset ->
                val isActive = preset.id == settings.activePresetId
                PresetCard(
                    preset = preset,
                    isActive = isActive,
                    onEdit = { onEditPreset(preset) },
                    onApply = { onActivateAndApplyWallpaper(preset) },
                    onExport = { onExportPreset(preset) },
                    onDelete = { onDeletePreset(preset) },
                )
            }

            item { Spacer(modifier = Modifier.height(72.dp)) }
        }
    }
}

@Composable
private fun PresetCard(
    preset: LivePixelPreset,
    isActive: Boolean,
    onEdit: () -> Unit,
    onApply: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = if (isActive) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        },
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = preset.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    val kindLabel = when (preset.media.kind) {
                        MediaKind.PIXELFX_LOOP -> "pixelfx Loop"
                        MediaKind.VIDEO -> "Video Wallpaper"
                        MediaKind.GIF -> "Animated GIF"
                    }
                    val ambientSuffix = if (preset.ambient.enabled) " • Ambient FX" else ""
                    Text(
                        text = "$kindLabel • ${preset.icons.size} clickable icon(s)$ambientSuffix",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (isActive) {
                    AssistChip(onClick = onApply, label = { Text("ACTIVE") })
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onApply,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Wallpaper, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Set Wallpaper")
                }

                OutlinedButton(onClick = onEdit) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit")
                }

                IconButton(onClick = onExport) {
                    Icon(Icons.Default.Share, contentDescription = "Export .livepixel")
                }

                if (!preset.isBuiltIn) {
                    IconButton(onClick = onDelete) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Delete preset",
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}
