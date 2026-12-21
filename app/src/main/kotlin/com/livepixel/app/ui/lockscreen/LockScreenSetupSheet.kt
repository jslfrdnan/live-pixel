package com.livepixel.app.ui.lockscreen

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.livepixel.app.data.GlobalSettings
import com.livepixel.app.lockscreen.LockScreenActivity

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LockScreenSetupSheet(
    settings: GlobalSettings,
    onDismiss: () -> Unit,
    onToggleLockScreenMode: (Boolean) -> Unit,
    onTogglePixelClock: (Boolean) -> Unit,
    onTogglePowerSaverThrottle: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val pm = remember(context) { context.getSystemService(Context.POWER_SERVICE) as PowerManager }

    var isBatteryExempt by remember { mutableStateOf(pm.isIgnoringBatteryOptimizations(context.packageName)) }
    var canDrawOverlays by remember { mutableStateOf(Settings.canDrawOverlays(context)) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isBatteryExempt = pm.isIgnoringBatteryOptimizations(context.packageName)
                canDrawOverlays = Settings.canDrawOverlays(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Lock-Screen Mode & Battery",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Because Android's stock lock screen blocks taps to live wallpapers, Lock-Screen Mode displays your live video/GIF and clickable pixel icons on wake. Grant 'Appear on Top' so Android 10+ allows opening the wake screen reliably.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            SettingToggleRow(
                title = "Enable Lock-Screen Mode",
                subtitle = "Show clickable pixel icons when waking the phone",
                checked = settings.lockScreenModeEnabled,
                onCheckedChange = onToggleLockScreenMode,
            )

            SettingToggleRow(
                title = "Minimal Pixel Time Readout",
                subtitle = "Show a clean retro pixel clock at the top of Lock-Screen Mode",
                checked = settings.lockScreenShowPixelClock,
                onCheckedChange = onTogglePixelClock,
            )

            SettingToggleRow(
                title = "Power Saver Adaptive Throttle",
                subtitle = "Pause ambient overlays & cap to 30 FPS when Battery Saver is on",
                checked = settings.powerSaverAdaptiveThrottle,
                onCheckedChange = onTogglePowerSaverThrottle,
            )

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        runCatching { context.startActivity(intent) }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (canDrawOverlays) "Appear on Top ✓" else "Allow Appear on Top")
                }

                OutlinedButton(
                    onClick = {
                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        runCatching { context.startActivity(intent) }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (isBatteryExempt) "Battery Exempt ✓" else "Allow Wake Service")
                }
            }

            Button(
                onClick = {
                    context.startActivity(Intent(context, LockScreenActivity::class.java))
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Test Lock Screen")
            }

            Spacer(modifier = Modifier.height(18.dp))
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
