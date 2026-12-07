package dev.duma.android.hal.service.service

import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Starts and stops [HalService]. All callers go through here, because Android kills the process when a
 * service started with `startForegroundService()` is stopped before it called `startForeground()` —
 * which a quick Start, Stop on the dashboard did. A stop that comes too early is therefore put off
 * until the service has started.
 *
 * Thread-safe (the flags are guarded by the object's monitor): the service reads them on the main thread,
 * while Glance actions or the tile may call in from elsewhere. [HalServiceControl] is the user-facing
 * layer on top (stop log); every start and stop in the app ends up here.
 */
object HalServiceLauncher {
    /** Started, but [onStarted] has not been reached yet. */
    private var starting = false
    private var stopWhenStarted = false

    @Synchronized
    fun start(context: Context) {
        stopWhenStarted = false
        if (starting) return
        val intent = Intent(context, HalService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
        else context.startService(intent)
        starting = true
    }

    @Synchronized
    fun stop(context: Context) {
        if (starting) stopWhenStarted = true
        else context.stopService(Intent(context, HalService::class.java))
    }

    /**
     * [HalService] received its start command; `onCreate` has called `startForeground()` by then.
     * Returns whether it should stop again.
     */
    @Synchronized
    internal fun onStarted(): Boolean {
        starting = false
        return stopWhenStarted.also { stopWhenStarted = false }
    }
}
