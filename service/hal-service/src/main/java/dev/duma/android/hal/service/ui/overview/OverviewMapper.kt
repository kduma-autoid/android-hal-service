package dev.duma.android.hal.service.ui.overview

import dev.duma.android.hal.contract.PermissionState
import dev.duma.android.hal.service.ui.access.AccessTab
import dev.duma.android.hal.service.ui.access.RequestFilter
import dev.duma.android.hal.service.ui.hardware.HardwareRef
import dev.duma.android.hal.service.ui.hardware.HardwareTab
import dev.duma.android.hal.service.ui.settings.SettingsGroup
import dev.duma.android.hal.service.ui.shell.MainDestination
import dev.duma.android.hal.service.ui.shell.NavTarget
import dev.duma.android.hal.service.ui.state.HalSnapshot
import dev.duma.android.hal.service.ui.state.InterfaceFact
import dev.duma.android.hal.service.ui.state.PluginKind
import dev.duma.android.hal.service.ui.state.Severity
import dev.duma.android.hal.service.ui.state.available
import dev.duma.android.hal.service.ui.state.hint
import dev.duma.android.hal.service.ui.state.permissionCoversInterface
import dev.duma.android.hal.service.ui.state.severity
import dev.duma.android.hal.service.ui.state.ServiceState
import dev.duma.android.hal.service.ui.state.SetupRow
import dev.duma.android.hal.service.ui.state.StopReason
import java.util.Calendar
import java.util.TimeZone

/** Pure mapping from [HalSnapshot] to the Overview models. No Android types, so it is unit-tested directly. */
object OverviewMapper {

    fun map(s: HalSnapshot, now: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getDefault()): OverviewUiState {
        val running = s.service == ServiceState.Running
        val service = when (s.service) {
            ServiceState.Running -> OverviewService.Running
            ServiceState.Starting -> OverviewService.Starting
            ServiceState.Failed -> OverviewService.Failed
            ServiceState.Stopped ->
                if (s.lastStop != null && s.lastStop.reason != StopReason.User) OverviewService.StoppedUnexpectedly
                else OverviewService.Stopped
        }
        return OverviewUiState(
            service = service,
            address = "${s.host}:${s.port}",
            connect = if (running) connect(s) else ConnectUi(),
            attention = attention(s),
            summary = if (running) summary(s) else SummaryUi(),
            interfaces = if (running) interfaceRows(s.interfaces) else emptyList(),
            lastStop = s.lastStop?.takeIf { s.service == ServiceState.Stopped }
                ?.let { LastStopUi(it.atMillis, sameDay(it.atMillis, now, zone), it.error, byUser = it.reason == StopReason.User) },
        )
    }

    /**
     * Needs attention, in order of weight: real problems only (round 9). Absent hardware is not one, so an interface
     * without a provider is listed only when a provider exists and is switched off, or (cheap extension) when an
     * active token may use an interface nothing provides. While the service is not running only the rows that do not
     * depend on it remain: permissions and the keyboard filter.
     */
    fun attention(s: HalSnapshot): List<AttentionItem> = buildList {
        val d = s.device
        if (d.notificationsRequired && !d.notificationsGranted &&
            d.notificationState != PermissionState.Pending && d.notificationState != PermissionState.Queued
        ) {
            add(AttentionItem(AttentionKind.NotificationsOff, NavTarget.DeviceSetup(SetupRow.Notifications), restricted = SetupRow.Notifications in d.restricted))
        }
        if (!d.overlayGranted && d.overlayState != PermissionState.Queued && d.overlayState != PermissionState.Pending) {
            add(AttentionItem(AttentionKind.OverlayOff, NavTarget.DeviceSetup(SetupRow.Overlay), restricted = SetupRow.Overlay in d.restricted))
        }
        val keyboardUsers = s.keyboardFilterPluginNames
        if (!d.keyboardFilterEnabled && keyboardUsers.isNotEmpty() &&
            d.keyboardState != PermissionState.Queued && d.keyboardState != PermissionState.Pending
        ) {
            add(
                AttentionItem(
                    AttentionKind.KeyboardFilterOff, NavTarget.DeviceSetup(SetupRow.KeyboardFilter),
                    args = listOf(keyboardUsers.first()), extraCount = keyboardUsers.size - 1,
                    restricted = SetupRow.KeyboardFilter in d.restricted,
                ),
            )
        }
        if (s.service != ServiceState.Running) return@buildList
        // Requests that never reached a person: only worth a row while the cause (no overlay) still stands.
        if (s.requestsNotShown > 0 && !d.overlayGranted) {
            add(AttentionItem(AttentionKind.RequestsNotShown, NavTarget.Access(AccessTab.Requests, RequestFilter.NotShown), args = listOf(s.requestsNotShown.toString())))
        }
        // A permission can block several plugins in the same APK. One row opens the place to fix it.
        val blocked = mutableSetOf<String>()
        d.permissions.filter { it.problem }.forEach { row ->
            blocked.addAll(row.pluginIds)
            val kind = when (row.state) {
                PermissionState.TimedOut -> AttentionKind.PermissionTimedOut
                PermissionState.Denied -> AttentionKind.PermissionDenied
                else -> AttentionKind.PermissionBlocked
            }
            add(AttentionItem(kind, NavTarget.Settings(SettingsGroup.DeviceSetup), args = listOf(row.label, row.ownerLabel)))
        }
        s.plugins.forEach { plugin ->
            val kind = when {
                plugin.kind == PluginKind.DriverError && plugin.id !in blocked -> AttentionKind.DriverError
                plugin.kind == PluginKind.PermissionProblem && plugin.id !in blocked -> AttentionKind.PermissionDenied
                else -> return@forEach
            }
            val target = NavTarget.Hardware(HardwareTab.Plugins, HardwareRef.Plugin(plugin.id))
            add(AttentionItem(kind, target, args = listOf(plugin.name)))
        }
        val pluginProblems = s.plugins.count { it.kind == PluginKind.ContractIgnored } + s.bundleAppProblems
        if (pluginProblems > 0) {
            add(AttentionItem(AttentionKind.PluginProblems, NavTarget.Hardware(HardwareTab.Plugins), args = listOf(pluginProblems.toString())))
        }
        s.interfaces.forEach { i ->
            val target = NavTarget.Hardware(HardwareTab.Interfaces, HardwareRef.Interface(i.id))
            when (i.severity) {
                Severity.Problem ->
                    add(AttentionItem(AttentionKind.InterfaceProviderOff, target, args = listOf(i.name, i.switchedOffProviderName.orEmpty(), i.id)))
                Severity.State -> {
                    val wanted = s.tokenGrants.firstOrNull { g -> g.permissions.any { permissionCoversInterface(it, i.id) } }
                    if (wanted != null) add(AttentionItem(AttentionKind.InterfaceWanted, target, args = listOf(i.name, wanted.name, i.id)))
                }
                else -> Unit
            }
        }
        if (s.boundToAllInterfaces) {
            add(AttentionItem(AttentionKind.LanReachable, NavTarget.ServerSettings))
        }
    }

    /** All affected plugins plus failed apps, even if several plugins need the same permission. */
    fun pluginProblems(s: HalSnapshot): Int =
        s.plugins.count { it.kind.severity == Severity.Problem } + s.bundleAppProblems

    fun connect(s: HalSnapshot): ConnectUi {
        fun endpoints(host: String) = listOf(
            Endpoint(EndpointKind.WebSocket, "ws://$host:${s.port}/ws"),
            Endpoint(EndpointKind.HttpApi, "http://$host:${s.port}/api"),
        )
        return if (s.boundToAllInterfaces) {
            ConnectUi(endpoints("localhost"), s.lanAddresses.flatMap(::endpoints))
        } else {
            ConnectUi(endpoints(s.host))
        }
    }

    fun summary(s: HalSnapshot): SummaryUi {
        val plugins = s.plugins.filter { it.kind != PluginKind.InterfaceDefiner }
        val interfaces = s.interfaces
        return SummaryUi(
            plugins = PluginCounts(
                working = plugins.count { it.kind == PluginKind.Active || it.kind == PluginKind.Experimental },
                connectable = plugins.count { it.kind == PluginKind.NotConnected || it.kind == PluginKind.PermissionPending },
                notApplicable = plugins.count { it.kind == PluginKind.NotSupported },
                problems = pluginProblems(s),
            ),
            interfacesAvailable = interfaces.count { it.available },
            interfacesTotal = interfaces.size,
            interfaceProblems = interfaces.filter { it.severity == Severity.Problem }.map { it.name },
            tokens = s.tokenCount,
            fullAccessTokens = s.fullAccessTokenCount,
            transportsOn = s.transportsOn,
            transportsTotal = s.transportsTotal,
            broadcastOff = s.broadcastOn == false,
        )
    }

    /** Problems first, then available, then unavailable; each by name. */
    fun interfaceRows(list: List<InterfaceFact>): List<InterfaceRowUi> =
        list.map { InterfaceRowUi(it.id, it.name, it.defaultProviderName, it.ready, it.total, it.severity, it.hint) }
            .sortedWith(compareBy({ rank(it.severity) }, { it.name }))

    private fun rank(s: Severity) = when (s) { Severity.Problem -> 0; Severity.Ok -> 1; else -> 2 }

    private fun sameDay(a: Long, b: Long, zone: TimeZone): Boolean {
        val ca = Calendar.getInstance(zone).apply { timeInMillis = a }
        val cb = Calendar.getInstance(zone).apply { timeInMillis = b }
        return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR) && ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR)
    }
}
