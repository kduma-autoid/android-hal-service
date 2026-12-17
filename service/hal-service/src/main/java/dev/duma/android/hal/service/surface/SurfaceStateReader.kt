package dev.duma.android.hal.service.surface

import android.content.Context
import dev.duma.android.hal.service.auth.AccessRequestEntity
import dev.duma.android.hal.service.auth.TokenDatabase
import dev.duma.android.hal.service.permissions.DevicePermissions
import dev.duma.android.hal.service.service.HalService
import dev.duma.android.hal.service.service.ServiceStopLog
import dev.duma.android.hal.service.ui.state.AndroidHalSource
import dev.duma.android.hal.service.ui.state.ServiceState
import kotlinx.coroutines.CancellationException

/** Reads the real state for the surfaces. The widget uses [read] (with Needs attention), the tile [readCheap]. */
class SurfaceStateReader(private val context: Context) {
    private val stopLog = ServiceStopLog.of(context)
    private val source by lazy { AndroidHalSource(context) }

    /**
     * Up in this process AND no stop recorded: right after a crash the statics still say "running" for a
     * moment, but the crash recorder already cleared the marker, so the surface shows the crash.
     */
    private fun isRunning() = HalService.isServiceRunning && stopLog.wasRunning()

    /** No Room, no registries: fit for `TileService.onStartListening` on the main thread. */
    fun readCheap(): SurfaceState {
        val running = isRunning()
        if (!running) runCatching { stopLog.resolveDirtyExit() }
        return withStarting(SurfaceMapper.map(
            running, HalService.boundHost, HalService.boundPort,
            if (running) null else stopLog.lastStop(),
            attention = if (running && DevicePermissions.hasProblems(context)) 1 else 0,
        ))
    }

    /** Full read including the Needs attention count; call off the main thread. */
    suspend fun read(): SurfaceState = readWidget().state

    /**
     * Everything the widget draws, from one snapshot: the state and the data of the large layouts. Reads Room
     * (the latest requests), so call it off the main thread; the requests are skipped when the privacy switch is off.
     */
    suspend fun readWidget(): WidgetModel {
        val snapshot = source.read()
        val running = snapshot.service == ServiceState.Running && stopLog.wasRunning()
        val data = WidgetMapper.map(
            if (running) snapshot else snapshot.copy(service = ServiceState.Stopped),
            requests = if (showRequests()) recentRequests() else emptyList(),
            showRequests = showRequests(),
        )
        val state = withStarting(
            SurfaceMapper.map(running, snapshot.host, snapshot.port, if (running) null else stopLog.lastStop(), data.attention.size),
        )
        return WidgetModel(state, data)
    }

    private fun showRequests() = HalSurfaces.showRequestsOnWidget(context)

    private suspend fun recentRequests(): List<AccessRequestEntity> =
        try {
            TokenDatabase.get(context).accessRequestDao().getRecent(WidgetMapper.RECENT_REQUESTS)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }

    /** Applies the optimistic "Starting…" of a recent tap on Start; forgets it once the service is up. */
    private fun withStarting(state: SurfaceState): SurfaceState {
        if (state.running) {
            HalSurfaces.clearStarting(context)
            return state
        }
        return SurfaceMapper.withStarting(state, HalSurfaces.startingSince(context), System.currentTimeMillis())
    }

    companion object {
        @Volatile private var instance: SurfaceStateReader? = null

        fun get(context: Context): SurfaceStateReader = instance ?: synchronized(this) {
            instance ?: SurfaceStateReader(context.applicationContext).also { instance = it }
        }
    }
}
