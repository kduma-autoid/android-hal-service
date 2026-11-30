package dev.duma.android.hal.service.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.duma.android.hal.service.ui.state.LastStop
import dev.duma.android.hal.service.ui.state.StopReason

/**
 * Brings the service back after the app was updated (an update kills the process, `START_STICKY` does
 * not survive it). Like [BootReceiver] it only reacts to its own action; additionally it leaves the
 * service stopped when the user had stopped it on purpose.
 *
 * Spike #12 (fable-improvements.md) must verify on device that starting a foreground service from this
 * broadcast is allowed on Android 12+ (MY_PACKAGE_REPLACED is on the background-start exemption list
 * of the platform, but that is not confirmed on the Sunmi builds).
 */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val log = ServiceStopLog.of(context)
        // The old process died because of the update, not because of a failure.
        log.markUpdated()
        if (!shouldRestart(log.lastStop())) return
        HalServiceControl.start(context)
    }

    companion object {
        /** Restart unless the last thing that happened was the user's own Stop. */
        fun shouldRestart(lastStop: LastStop?): Boolean = lastStop?.reason != StopReason.User
    }
}
