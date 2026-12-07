package dev.duma.android.hal.service.surface

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.quicksettings.TileService
import android.util.Log
import androidx.glance.appwidget.updateAll
import dev.duma.android.hal.service.service.HalServiceControl
import dev.duma.android.hal.service.service.ServiceStopLog
import dev.duma.android.hal.service.ui.shell.MainActivity
import dev.duma.android.hal.service.ui.shell.ShortcutTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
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
    private const val PREFS = "hal_surfaces"
    private const val KEY_TILE_ADDED = "tile_added"
    private const val KEY_STARTING_SINCE = "starting_since"
    private const val KEY_WIDGET_REQUESTS = "widget_show_requests"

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

    private val widgetRevision = MutableStateFlow(0L)

    /**
     * Grows with every widget update. A Glance session that is already running recomposes on `updateAll` with the
     * model it was given, without calling `provideGlance` again, so [HalWidget] watches this to read the model anew
     * (otherwise turning the request history off would leave client names on the home screen).
     */
    val revision: StateFlow<Long> get() = widgetRevision

    private suspend fun updateWidgets(app: Context) {
        updateLock.withLock {
            widgetRevision.update { it + 1 }
            runCatching { HalWidget().updateAll(app) }
                .onFailure { Log.w(TAG, "Widget update failed", it) }
        }
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Whether the user has the tile in the Quick Settings panel; asking the system about a tile that isn't there only logs noise. */
    fun isTileAdded(context: Context): Boolean = prefs(context).getBoolean(KEY_TILE_ADDED, false)

    fun setTileAdded(context: Context, added: Boolean) {
        prefs(context).edit().putBoolean(KEY_TILE_ADDED, added).apply()
        lastTileKey = null
    }

    /** What the tile was last asked to show; an identical state is not requested again (periodic refreshes). */
    @Volatile private var lastTileKey: String? = null

    /**
     * Asks the system to bind the tile so it re-reads the state. Only when the tile is added and only when
     * what it shows would change; opening the panel re-reads the truth anyway (onStartListening).
     */
    fun requestTileUpdate(context: Context) {
        val app = context.applicationContext
        if (!isTileAdded(app)) return
        runCatching {
            val state = SurfaceStateReader.get(app).readCheap()
            val key = "${state.status}:${state.port}"
            if (key == lastTileKey) return
            lastTileKey = key
            TileService.requestListeningState(app, ComponentName(app, HalTileService::class.java))
        }.onFailure { Log.w(TAG, "Tile update request failed", it) }
    }

    /**
     * Privacy switch of Settings: whether the widget lists the latest access requests (client names and decisions are
     * visible on the home screen). On by default.
     */
    fun showRequestsOnWidget(context: Context): Boolean = prefs(context).getBoolean(KEY_WIDGET_REQUESTS, true)

    fun setShowRequestsOnWidget(context: Context, show: Boolean) {
        prefs(context).edit().putBoolean(KEY_WIDGET_REQUESTS, show).apply()
        refresh(context)
    }

    /** When the user last tapped Start (epoch millis), 0 when never or since cleared. */
    fun startingSince(context: Context): Long = prefs(context).getLong(KEY_STARTING_SINCE, 0L)

    fun clearStarting(context: Context) {
        if (startingSince(context) != 0L) prefs(context).edit().remove(KEY_STARTING_SINCE).apply()
    }

    /**
     * Optimistic "Starting…" on the tile and widgets right after a tap on Start. The mapper honours the
     * timestamp for [SurfaceMapper.STARTING_TIMEOUT_MS]; a delayed refresh then shows the real state if
     * the service has not come up by then. No polling: the service's own refresh replaces it earlier.
     */
    fun markStarting(context: Context) {
        val app = context.applicationContext
        prefs(app).edit().putLong(KEY_STARTING_SINCE, System.currentTimeMillis()).apply()
        refresh(app)
        scope.launch {
            delay(SurfaceMapper.STARTING_TIMEOUT_MS + 500)
            refresh(app)
        }
    }

    /**
     * What a tap on Start does: forget the previous stop, then start the foreground service. Throws when
     * Android refuses a start from the background (IllegalStateException, on 12+ the
     * ForegroundServiceStartNotAllowedException subclass), so callers can fall back to [ServiceStartActivity].
     */
    fun startService(context: Context) {
        ServiceStopLog.of(context).clear()
        HalServiceControl.start(context)
        markStarting(context)
    }

    /** The app's front door: [MainActivity]. */
    fun openAppIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * A widget tap that opens screen [key] ([ShortcutTarget]), routed inside [MainActivity]. The data URI makes each target's intent
     * different for `PendingIntent` matching (extras are ignored there), so taps never reuse each other's target.
     */
    fun deepLinkIntent(context: Context, key: String): Intent =
        openAppIntent(context)
            .setData(android.net.Uri.Builder().scheme("hal-widget").authority("open").appendQueryParameter("t", key).build())
            .putExtra(MainActivity.EXTRA_TARGET, key)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
}
