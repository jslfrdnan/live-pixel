package com.livepixel.app.lockscreen

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.livepixel.app.LivePixelApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootRestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? LivePixelApp
                val enabled = app?.repository?.settings?.value?.lockScreenModeEnabled == true
                if (enabled) {
                    ScreenWakeMonitorService.start(context)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
