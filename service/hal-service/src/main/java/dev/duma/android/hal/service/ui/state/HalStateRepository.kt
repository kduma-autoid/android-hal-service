package dev.duma.android.hal.service.ui.state

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.channels.BufferOverflow

/**
 * Single source of UI state. Polls [HalSource] every [pollMillis] but only while [snapshot] has
 * subscribers (`WhileSubscribed`), so a backgrounded UI costs nothing. Owns the transient "starting"
 * and "failed to start" phases, which the service statics cannot express, and the set of device-setup
 * rows found to be restricted.
 *
 * Start is `startForegroundService`, then wait for
 * `HalService.isServiceRunning` (a 5 s budget decides "Failed").
 */
class HalStateRepository(
    private val source: HalSource,
    scope: CoroutineScope,
    private val pollMillis: Long = 1_000,
    private val startTimeoutMillis: Long = 5_000,
    private val clock: () -> Long = System::currentTimeMillis,
    stopTimeoutMillis: Long = 2_000,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private sealed interface Phase {
        data object Idle : Phase
        data class Starting(val since: Long) : Phase
        data object Failed : Phase
    }

    private val phase = MutableStateFlow<Phase>(Phase.Idle)
    private val restricted = MutableStateFlow<Set<SetupRow>>(emptySet())
    private val refreshes = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    private val ticks = merge(
        flow { while (true) { emit(Unit); delay(pollMillis) } },
        refreshes,
    )

    val snapshot: StateFlow<HalSnapshot> = combine(ticks, phase, restricted) { _, p, r -> Triple(readOrKeep(), p, r) }
        .flowOn(ioDispatcher)
        .map { (raw, p, r) -> resolve(raw, p, r) }
        .stateIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis), HalSnapshot())

    private var lastRead: HalSnapshot? = null

    /**
     * One poll. [HalSource.read] can touch Binder (external plugins), so a failure such as a plugin process dying
     * must not end the poll and crash the UI process: the previous snapshot stays until the next tick.
     */
    private suspend fun readOrKeep(): HalSnapshot =
        try {
            source.read().also { lastRead = it }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            lastRead ?: HalSnapshot()
        }

    private fun resolve(raw: HalSnapshot, p: Phase, restrictedRows: Set<SetupRow>): HalSnapshot {
        val service = when {
            raw.service == ServiceState.Running -> {
                if (p != Phase.Idle) phase.value = Phase.Idle
                ServiceState.Running
            }
            p is Phase.Starting ->
                if (clock() - p.since > startTimeoutMillis) {
                    phase.value = Phase.Failed
                    ServiceState.Failed
                } else ServiceState.Starting
            p == Phase.Failed -> ServiceState.Failed
            else -> ServiceState.Stopped
        }
        return raw.copy(service = service, device = raw.device.withRestricted(restrictedRows))
    }

    private fun DeviceSetup.withRestricted(rows: Set<SetupRow>) = copy(
        restricted = rows.filterTo(mutableSetOf()) { row ->
            when (row) {
                SetupRow.Notifications -> !notificationsGranted
                SetupRow.Overlay -> !overlayGranted
                SetupRow.KeyboardFilter -> !keyboardFilterEnabled
            }
        },
    )

    fun start() {
        phase.value = Phase.Starting(clock())
        source.start()
        refresh()
    }

    fun stop() {
        phase.value = Phase.Idle
        source.stop()
        refresh()
    }

    /** Re-reads now (after an action, or on resume) instead of waiting for the next tick. */
    fun refresh() {
        refreshes.tryEmit(Unit)
    }

    /** The Android settings screen for [row] could not be opened on this device. */
    fun markRestricted(row: SetupRow) {
        restricted.value = restricted.value + row
        refresh()
    }

    companion object {
        @Volatile private var instance: HalStateRepository? = null

        /** Process-wide repository over the real service statics. */
        fun get(context: Context): HalStateRepository = instance ?: synchronized(this) {
            instance ?: HalStateRepository(
                AndroidHalSource(context.applicationContext),
                CoroutineScope(SupervisorJob() + Dispatchers.Default),
            ).also { instance = it }
        }
    }
}
