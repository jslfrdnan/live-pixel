package com.livepixel.app.ui.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.livepixel.app.pixelfx.AppIconPixelator
import com.livepixel.app.pixelfx.CatalogEntry
import com.livepixel.app.pixelfx.InstalledAppInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IconPickerSheet(
    pixelfxIcons: List<CatalogEntry>,
    pendingSheetPngName: String? = null,
    pendingSheetJsonName: String? = null,
    onDismiss: () -> Unit,
    onPickPixelFxIcon: (CatalogEntry) -> Unit,
    onPickPixelatedApp: (InstalledAppInfo) -> Unit,
    onImportCustomSprite: () -> Unit,
    onPickSheetPng: () -> Unit = {},
    onPickSheetJson: () -> Unit = {},
    onConfirmSheetPair: () -> Unit = {},
    onImportSpriteZip: () -> Unit = {},
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var installedApps by remember { mutableStateOf<List<InstalledAppInfo>>(emptyList()) }

    LaunchedEffect(selectedTab) {
        if (selectedTab == 1 && installedApps.isEmpty()) {
            installedApps = withContext(Dispatchers.IO) {
                AppIconPixelator.queryLaunchableApps(context)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            Text(
                text = "Add Pixel Icon",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 10.dp),
            )

            TabRow(selectedTabIndex = selectedTab) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("pixelfx") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Pixelate App") })
                Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Custom") })
            }

            Spacer(modifier = Modifier.height(12.dp))

            when (selectedTab) {
                0 -> {
                    if (pixelfxIcons.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = "No bundled pixelfx icons in this build. Use Pixelate App or Custom PNG.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 380.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(pixelfxIcons, key = { it.id }) { item ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onPickPixelFxIcon(item) },
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column {
                                            Text(text = item.label, fontWeight = FontWeight.SemiBold)
                                            Text(
                                                text = "${item.id} • ${item.frameCount}f @ ${item.fps}fps",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Text(
                                            text = "ADD",
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("Filter installed apps") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                    )
                    val filtered = remember(installedApps, searchQuery) {
                        if (searchQuery.isBlank()) installedApps
                        else installedApps.filter {
                            it.label.contains(searchQuery, ignoreCase = true) ||
                                it.packageName.contains(searchQuery, ignoreCase = true)
                        }
                    }
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(filtered, key = { it.packageName }) { app ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onPickPixelatedApp(app) },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(text = app.label, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            text = app.packageName,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Text(
                                        text = "PIXELATE",
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }
                }

                2 -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "Image or Animated GIF",
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Pick a transparent PNG/WebP/JPG or an animated .gif (auto-baked to a crisp GL_NEAREST sprite sheet).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Button(
                                    onClick = onImportCustomSprite,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("Choose PNG / GIF")
                                }
                            }
                        }

                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "Animated Sprite Sheet (PNG + JSON)",
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Import a sprite sheet PNG and matching Aseprite/pixelfx JSON directly from your phone.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = onPickSheetPng,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(
                                            text = if (pendingSheetPngName != null) "✓ PNG" else "1. Pick .png",
                                            maxLines = 1,
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = onPickSheetJson,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(
                                            text = if (pendingSheetJsonName != null) "✓ JSON" else "2. Pick .json",
                                            maxLines = 1,
                                        )
                                    }
                                }
                                if (pendingSheetPngName != null || pendingSheetJsonName != null) {
                                    Text(
                                        text = buildString {
                                            append("PNG: ${pendingSheetPngName ?: "not picked"}")
                                            append("\nJSON: ${pendingSheetJsonName ?: "not picked"}")
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Button(
                                    onClick = onConfirmSheetPair,
                                    enabled = pendingSheetPngName != null && pendingSheetJsonName != null,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("Import PNG + JSON")
                                }
                            }
                        }

                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "One-Tap Sprite Bundle (.zip)",
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Import a single .zip file containing both a .png sprite sheet and .json metadata.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Button(
                                    onClick = onImportSpriteZip,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("Choose Sprite .zip")
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionTargetPickerSheet(
    onDismiss: () -> Unit,
    onPickSystemAction: (com.livepixel.app.data.ShortcutAction) -> Unit,
    onPickApp: (InstalledAppInfo) -> Unit,
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var apps by remember { mutableStateOf<List<InstalledAppInfo>>(emptyList()) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            AppIconPixelator.queryLaunchableApps(context)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Bind Tap Action",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        onPickSystemAction(
                            com.livepixel.app.data.ShortcutAction(
                                type = com.livepixel.app.data.ShortcutActionType.OPEN_CAMERA,
                                displayLabel = "Camera",
                            )
                        )
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Camera") }
                Button(
                    onClick = {
                        onPickSystemAction(
                            com.livepixel.app.data.ShortcutAction(
                                type = com.livepixel.app.data.ShortcutActionType.TOGGLE_FLASHLIGHT,
                                displayLabel = "Flashlight",
                            )
                        )
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Torch") }
                Button(
                    onClick = {
                        onPickSystemAction(
                            com.livepixel.app.data.ShortcutAction(
                                type = com.livepixel.app.data.ShortcutActionType.TOGGLE_MEDIA_PLAY_PAUSE,
                                displayLabel = "Media",
                            )
                        )
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Media") }
            }

            OutlinedButton(
                onClick = {
                    onPickSystemAction(
                        com.livepixel.app.data.ShortcutAction(
                            type = com.livepixel.app.data.ShortcutActionType.NONE,
                            displayLabel = "None",
                        )
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("None (Visual Only)")
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Or launch any installed app...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            val filtered = remember(apps, query) {
                if (query.isBlank()) apps
                else apps.filter { it.label.contains(query, ignoreCase = true) }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(filtered, key = { it.packageName }) { app ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPickApp(app) },
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(text = app.label, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = app.packageName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}
