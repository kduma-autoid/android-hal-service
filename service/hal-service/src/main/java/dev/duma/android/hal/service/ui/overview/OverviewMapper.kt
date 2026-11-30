package dev.duma.android.hal.service.ui.overview

import dev.duma.android.hal.service.ui.access.AccessTab
import dev.duma.android.hal.service.ui.access.RequestFilter
import dev.duma.android.hal.service.ui.hardware.HardwareRef
import dev.duma.android.hal.service.ui.hardware.HardwareTab
import dev.duma.android.hal.service.ui.shell.MainDestination
import dev.duma.android.hal.service.ui.shell.NavTarget
import dev.duma.android.hal.service.ui.state.HalSnapshot
import dev.duma.android.hal.service.ui.state.InterfaceFact
import dev.duma.android.hal.service.ui.state.PluginKind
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
            lastStop = s.lastStop?.takeIf { service == OverviewService.StoppedUnexpectedly }
                ?.let { LastStopUi(it.atMillis, sameDay(it.atMillis, now, zone), it.error) },
        )
    }

    /** Needs attention, in order of weight. Interface and LAN rows only exist while the service runs. */
    fun attention(s: HalSnapshot): List<AttentionItem> = buildList {
        val d = s.device
        if (d.notificationsRequired && !d.notificationsGranted) {
            add(AttentionItem(AttentionKind.NotificationsOff, NavTarget.DeviceSetup(SetupRow.Notifications), restricted = SetupRow.Notifications in d.restricted))
        }
        if (!d.overlayGranted) {
            add(AttentionItem(AttentionKind.OverlayOff, NavTarget.DeviceSetup(SetupRow.Overlay), restricted = SetupRow.Overlay in d.restricted))
        }
        val keyboardUsers = s.keyboardFilterPluginNames
        if (!d.keyboardFilterEnabled && keyboardUsers.isNotEmpty()) {
            add(
                AttentionItem(
                    AttentionKind.KeyboardFilterOff, NavTarget.DeviceSetup(SetupRow.KeyboardFilter),
                    args = listOf(keyboardUsers.first()), extraCount = keyboardUsers.size - 1,
                    restricted = SetupRow.KeyboardFilter in d.restricted,
                ),
            )
        }
        // Requests that never reached a person: only worth a row while the cause (no overlay) still stands.
        if (s.requestsNotShown > 0 && !d.overlayGranted) {
            add(AttentionItem(AttentionKind.RequestsNotShown, NavTarget.Access(AccessTab.Requests, RequestFilter.NotShown), args = listOf(s.requestsNotShown.toString())))
        }
        if (s.service == ServiceState.Running) {
            interfaceRows(s.interfaces).filter { it.ready == 0 }.forEach {
                add(
                    AttentionItem(
                        AttentionKind.InterfaceNoProvider,
                        NavTarget.Hardware(HardwareTab.Interfaces, HardwareRef.Interface(it.id)),
                        args = listOf(it.name, it.brokenProviderName.orEmpty(), it.id),
                    ),
                )
            }
            if (s.boundToAllInterfaces) {
                add(AttentionItem(AttentionKind.LanReachable, NavTarget.ServerSettings))
            }
        }
    }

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
        val interfaces = interfaceRows(s.interfaces)
        return SummaryUi(
            plugins = PluginCounts(
                active = plugins.count { it.kind == PluginKind.Active },
                experimental = plugins.count { it.kind == PluginKind.Experimental || it.kind == PluginKind.ExperimentalOff },
                notConnected = plugins.count { it.kind == PluginKind.NotConnected },
                notSupported = plugins.count { it.kind == PluginKind.NotSupported },
            ),
            interfacesReady = interfaces.count { it.ready > 0 },
            interfacesTotal = interfaces.size,
            interfaceProblems = interfaces.filter { it.ready == 0 }.map { it.name },
            tokens = s.tokenCount,
            fullAccessTokens = s.fullAccessTokenCount,
            transportsOn = s.transportsOn,
            transportsTotal = s.transportsTotal,
            broadcastOff = s.broadcastOn == false,
        )
    }

    /** Problems first, then by name. */
    fun interfaceRows(list: List<InterfaceFact>): List<InterfaceRowUi> =
        list.map { InterfaceRowUi(it.id, it.name, it.defaultProviderName, it.brokenProviderName, it.ready, it.total) }
            .sortedWith(compareBy({ it.ready > 0 }, { it.name }))

    private fun sameDay(a: Long, b: Long, zone: TimeZone): Boolean {
        val ca = Calendar.getInstance(zone).apply { timeInMillis = a }
        val cb = Calendar.getInstance(zone).apply { timeInMillis = b }
        return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR) && ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR)
    }
}
