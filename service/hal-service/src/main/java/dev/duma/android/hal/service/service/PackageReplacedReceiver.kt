package dev.duma.android.hal.service.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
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
        // Read before markUpdated() clears the running marker: it says whether the service was up.
        val wasRunning = log.wasRunning()
        // The old process died because of the update, not because of a failure.
        log.markUpdated()
        // The widget still shows what the old process last said: the app process starting for this broadcast
        // refreshes it (HalApplication), and the service pushes again once it is up.
        if (!shouldRestart(wasRunning, log.lastStop())) return
        // Android 12+ may refuse a foreground start (ForegroundServiceStartNotAllowedException): never crash here.
        runCatching { HalServiceControl.start(context) }
            .onFailure { Log.w(TAG, "Could not restart the service after the update", it) }
    }

    companion object {
        private const val TAG = "PackageReplaced"

        /** Restart only a service that was running before the update, and not one the user had stopped. */
        fun shouldRestart(wasRunning: Boolean, lastStop: LastStop?): Boolean =
            wasRunning && lastStop?.reason != StopReason.User
    }
}
