package dev.duma.android.hal.service.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Starts HalService automatically on device boot (BOOT_COMPLETED).
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) HalServiceLauncher.start(context)
    }
}
