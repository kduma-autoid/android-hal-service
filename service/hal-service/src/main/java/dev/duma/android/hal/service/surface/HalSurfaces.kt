package dev.duma.android.hal.service.surface

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.quicksettings.TileService
import android.util.Log
import androidx.glance.appwidget.updateAll
import dev.duma.android.hal.service.BuildConfig
import dev.duma.android.hal.service.service.DashboardActivity
import dev.duma.android.hal.service.service.HalServiceControl
import dev.duma.android.hal.service.service.ServiceStopLog
import dev.duma.android.hal.service.ui.shell.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Entry points shared by the Quick Settings tile and the home-screen widget: pushing fresh state to them,
 * starting the service on their behalf and opening the app. The service calls [refresh] on every change
 * (push, not polling; the widget has `updatePeriodMillis="0"`).
 */
object HalSurfaces {
    private const val TAG = "HalSurfaces"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** One update at a time, each reading the state when it runs, so a late call can never overwrite a newer state. */
    private val updateLock = Mutex()

    /** Asks the tile to re-read the state and refreshes every placed widget. Never throws, never blocks. */
    fun refresh(context: Context) {
        val app = context.applicationContext
        requestTileUpdate(app)
        scope.launch { updateWidgets(app) }
    }

    /**
     * Same as [refresh], but waits up to [timeoutMillis] for the widgets: used by the crash recorder, where the
     * process is about to die and a fire-and-forget update would never run.
     */
    fun refreshBlocking(context: Context, timeoutMillis: Long) {
        val app = context.applicationContext
        requestTileUpdate(app)
        runCatching { runBlocking(Dispatchers.Default) { withTimeoutOrNull(timeoutMillis) { updateWidgets(app) } } }
    }

    private suspend fun updateWidgets(app: Context) {
        updateLock.withLock {
            runCatching { HalWidget().updateAll(app) }
                .onFailure { Log.w(TAG, "Widget update failed", it) }
        }
    }

    fun requestTileUpdate(context: Context) {
        runCatching {
            TileService.requestListeningState(context, ComponentName(context, HalTileService::class.java))
        }.onFailure { Log.w(TAG, "Tile update request failed", it) }
    }

    /**
     * What a tap on Start does: forget the previous stop, then start the foreground service. Throws when
     * Android refuses a start from the background (IllegalStateException, on 12+ the
     * ForegroundServiceStartNotAllowedException subclass), so callers can fall back to [ServiceStartActivity].
     */
    fun startService(context: Context) {
        ServiceStopLog.of(context).clear()
        HalServiceControl.start(context)
    }

    /** The app's front door: the new UI in development builds, the classic dashboard otherwise. */
    fun openAppIntent(context: Context): Intent =
        Intent(context, if (BuildConfig.DEVELOPMENT) MainActivity::class.java else DashboardActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
