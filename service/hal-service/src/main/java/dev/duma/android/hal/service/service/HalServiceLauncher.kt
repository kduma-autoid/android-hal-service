package dev.duma.android.hal.service.service

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.annotation.MainThread

/**
 * Starts and stops [HalService]. All callers go through here, because Android kills the process when a
 * service started with `startForegroundService()` is stopped before it called `startForeground()` —
 * which a quick Start, Stop on the dashboard did. A stop that comes too early is therefore put off
 * until the service has started.
 */
@MainThread
object HalServiceLauncher {
    /** Started, but [onStarted] has not been reached yet. */
    private var starting = false
    private var stopWhenStarted = false

    fun start(context: Context) {
        stopWhenStarted = false
        if (starting) return
        val intent = Intent(context, HalService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
        else context.startService(intent)
        starting = true
    }

    fun stop(context: Context) {
        if (starting) stopWhenStarted = true
        else context.stopService(Intent(context, HalService::class.java))
    }

    /**
     * [HalService] received its start command; `onCreate` has called `startForeground()` by then.
     * Returns whether it should stop again.
     */
    internal fun onStarted(): Boolean {
        starting = false
        return stopWhenStarted.also { stopWhenStarted = false }
    }
}
