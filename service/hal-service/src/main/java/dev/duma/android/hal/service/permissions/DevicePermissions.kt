package dev.duma.android.hal.service.permissions

import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.SYSTEM_ALERT_WINDOW
import android.content.Context
import dev.duma.android.hal.contract.PermissionState
import dev.duma.android.hal.contract.UnavailableReason
import dev.duma.android.hal.service.plugin.PluginRegistry
import dev.duma.android.hal.service.surface.HalSurfaces
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Compose, the widget and quick settings consume the same snapshot. No Binder I/O on read. */
object DevicePermissions {
    @Volatile private var allRows = emptyList<PermissionRow>()
    fun pluginRows(): List<PermissionRow> = allRows

    private val rows = MutableStateFlow<List<PermissionRow>>(emptyList())
    val state = rows.asStateFlow()
    private val ready = MutableStateFlow(false)
    val setupReady = ready.asStateFlow()
    private val overlay = MutableStateFlow(PermissionState.Unknown)
    val overlayState = overlay.asStateFlow()
    private val keyboard = MutableStateFlow(PermissionState.Unknown)
    val keyboardState = keyboard.asStateFlow()
    private val notifications = MutableStateFlow(PermissionState.Unknown)
    val notificationState = notifications.asStateFlow()
    @Volatile private var reasons = emptyMap<String, UnavailableReason>()
    private var coordinator: PermissionCoordinator? = null
    private var serviceRunning = false
    private var setupPending = false
    private var screen: ((Prompt) -> Unit)? = null

    private val static = setOf(POST_NOTIFICATIONS, SYSTEM_ALERT_WINDOW, "keyboard")

    @Suppress("UNUSED_PARAMETER")
    fun rows(context: Context): List<PermissionRow> = rows.value

    @Suppress("UNUSED_PARAMETER")
    fun hasProblems(context: Context): Boolean = rows.value.any { it.problem } ||
        reasons.any { (id, reason) ->
            reason == UnavailableReason.DriverError || (reason == UnavailableReason.UsbPermissionDenied &&
                rows.value.none { it.permission == "usb" && id in it.pluginIds })
        }

    fun reason(pluginId: String) = reasons[pluginId] ?: UnavailableReason.None

    internal fun start(app: Context, registry: PluginRegistry, io: CoroutineDispatcher = Dispatchers.IO): PermissionCoordinator {
        serviceRunning = true
        return create(app, registry, io).also { if (setupPending) beginSetup() }
    }

    // Focus can arrive before the service replaces the settings-only coordinator.
    internal fun beginSetup() {
        setupPending = !serviceRunning
        if (serviceRunning) coordinator?.beginSetup()
    }

    private fun create(app: Context, registry: PluginRegistry, io: CoroutineDispatcher = Dispatchers.IO): PermissionCoordinator {
        coordinator?.close()
        ready.value = false
        return PermissionCoordinator(app, registry, io = io, onSetupReady = { ready.value = true }) { all, diagnostics ->
            allRows = all
            val visible = all.filter { it.key !in static }
            overlay.value = all.firstOrNull { it.key == SYSTEM_ALERT_WINDOW }?.state ?: PermissionState.Unknown
            keyboard.value = all.firstOrNull { it.key == "keyboard" }?.state ?: PermissionState.Unknown
            notifications.value = all.firstOrNull { it.key == POST_NOTIFICATIONS }?.state ?: PermissionState.Unknown
            if (visible != rows.value || diagnostics != reasons) {
                reasons = diagnostics
                rows.value = visible
                HalSurfaces.refresh(app)
            }
        }.also {
            coordinator = it
            it.refresh()
            it.focus(screen)
        }
    }

    internal fun close(app: Context, registry: PluginRegistry) {
        if (registry.permissions !== coordinator) return
        coordinator?.close()
        coordinator = null
        serviceRunning = false
        reasons = emptyMap()
        allRows = emptyList()
        rows.value = emptyList()
        ready.value = false
        overlay.value = PermissionState.Unknown
        keyboard.value = PermissionState.Unknown
        notifications.value = PermissionState.Unknown
        if (screen != null) create(app, PluginRegistry())
    }

    internal fun focus(app: Context, launcher: (Prompt) -> Unit) {
        screen = launcher
        // Device settings remain usable even if the operator manually stopped the service.
        val active = coordinator
        if (active == null) create(app, PluginRegistry()) else active.focus(launcher)
    }

    internal fun blur(launcher: (Prompt) -> Unit) {
        if (screen === launcher) {
            screen = null
            coordinator?.focus(null)
        }
    }

    internal fun result(attempt: String, state: PermissionState) {
        coordinator?.result(attempt, state)
        coordinator?.refresh()
    }

    fun request(key: String) { coordinator?.request(key) }
    fun skip(key: String) { coordinator?.skip(key) }
    fun stop() {
        setupPending = false
        coordinator?.stop()
    }
}
