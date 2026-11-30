package dev.duma.android.hal.service.ui.overview

import dev.duma.android.hal.service.ui.shell.NavTarget

/** Service state as the Overview shows it. [StoppedUnexpectedly] is [dev.duma.android.hal.service.ui.state.ServiceState.Stopped] with a non-user [LastStopUi]. */
enum class OverviewService { Running, Stopped, Starting, Failed, StoppedUnexpectedly }

enum class AttentionKind { NotificationsOff, OverlayOff, KeyboardFilterOff, InterfaceNoProvider, LanReachable, RequestsNotShown }

/**
 * One "Needs attention" row; a chevron-only link to [target]. Texts are chosen by the screen from
 * [kind] and [args] so the mapping stays testable without Android resources.
 *
 * Args: KeyboardFilterOff = first plugin name; InterfaceNoProvider = interface name, broken provider
 * name or "", interface id; RequestsNotShown = the count.
 */
data class AttentionItem(
    val kind: AttentionKind,
    val target: NavTarget,
    val args: List<String> = emptyList(),
    /** Plugins beyond the first one named (KeyboardFilterOff). */
    val extraCount: Int = 0,
    /** The setting cannot be opened on this device (improvement #4). */
    val restricted: Boolean = false,
)

enum class EndpointKind { WebSocket, HttpApi }

data class Endpoint(val kind: EndpointKind, val url: String)

/** Copyable addresses. [network] is empty unless the server listens on all interfaces. */
data class ConnectUi(val thisDevice: List<Endpoint> = emptyList(), val network: List<Endpoint> = emptyList())

data class PluginCounts(val active: Int = 0, val experimental: Int = 0, val notConnected: Int = 0, val notSupported: Int = 0)

data class SummaryUi(
    val plugins: PluginCounts = PluginCounts(),
    val interfacesReady: Int = 0,
    val interfacesTotal: Int = 0,
    /** Names of interfaces with no working provider. */
    val interfaceProblems: List<String> = emptyList(),
    val tokens: Int = 0,
    val fullAccessTokens: Int = 0,
    val transportsOn: Int = 0,
    val transportsTotal: Int = 0,
    val broadcastOff: Boolean = false,
)

data class InterfaceRowUi(
    val id: String,
    val name: String,
    val defaultProviderName: String?,
    val brokenProviderName: String?,
    val ready: Int,
    val total: Int,
)

data class LastStopUi(val atMillis: Long, val today: Boolean, val error: String? = null)

data class OverviewUiState(
    val service: OverviewService = OverviewService.Starting,
    /** "127.0.0.1:8400" */
    val address: String = "",
    val connect: ConnectUi = ConnectUi(),
    val attention: List<AttentionItem> = emptyList(),
    val summary: SummaryUi = SummaryUi(),
    /** Problems first, then by name. Shown in the third column from 1200dp. */
    val interfaces: List<InterfaceRowUi> = emptyList(),
    val lastStop: LastStopUi? = null,
) {
    val running: Boolean get() = service == OverviewService.Running
}

data class OverviewCallbacks(
    val onStart: () -> Unit = {},
    /** Opens the stop confirmation; the dialog is owned by the shell. */
    val onStop: () -> Unit = {},
    val onNavigate: (NavTarget) -> Unit = {},
    val onOpenDiagnostics: () -> Unit = {},
)
