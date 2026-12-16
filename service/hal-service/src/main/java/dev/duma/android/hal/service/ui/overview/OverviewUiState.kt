package dev.duma.android.hal.service.ui.overview

import dev.duma.android.hal.service.ui.shell.NavTarget
import dev.duma.android.hal.service.ui.state.InterfaceHint
import dev.duma.android.hal.service.ui.state.Severity

/** Service state as the Overview shows it. [StoppedUnexpectedly] is [dev.duma.android.hal.service.ui.state.ServiceState.Stopped] with a non-user [LastStopUi]. */
enum class OverviewService { Running, Stopped, Starting, Failed, StoppedUnexpectedly }

enum class AttentionKind { NotificationsOff, OverlayOff, KeyboardFilterOff, InterfaceProviderOff, InterfaceWanted, PluginProblems, PluginNotice, LanReachable, RequestsNotShown }

/**
 * One "Needs attention" row; a chevron-only link to [target]. Texts are chosen by the screen from
 * [kind] and [args] so the mapping stays testable without Android resources.
 *
 * Args: KeyboardFilterOff = first plugin name; InterfaceProviderOff = interface name, the switched-off provider's
 * name, interface id; InterfaceWanted = interface name, name of a token that may use it, interface id;
 * PluginProblems = the count; PluginNotice = plugin name, title of its worst notice, plugin id; RequestsNotShown = the
 * count.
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

/**
 * [working] = active plus opted-in experimental; [connectable] = not connected (neutral); [notApplicable] = not
 * supported (neutral, muted); [problems] = contract ignored plus plugin apps that failed (the only warning level).
 */
data class PluginCounts(val working: Int = 0, val connectable: Int = 0, val notApplicable: Int = 0, val problems: Int = 0)

data class SummaryUi(
    val plugins: PluginCounts = PluginCounts(),
    /** Interfaces with a ready provider. */
    val interfacesAvailable: Int = 0,
    val interfacesTotal: Int = 0,
    /** Names of interfaces that are real problems (a provider exists but is switched off). */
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
    val ready: Int,
    val total: Int,
    val severity: Severity,
    val hint: InterfaceHint,
)

data class LastStopUi(val atMillis: Long, val today: Boolean, val error: String? = null, val byUser: Boolean = false)

data class OverviewUiState(
    val service: OverviewService = OverviewService.Starting,
    /** "127.0.0.1:8400" */
    val address: String = "",
    val connect: ConnectUi = ConnectUi(),
    val attention: List<AttentionItem> = emptyList(),
    val summary: SummaryUi = SummaryUi(),
    /** Problems first, then available, then unavailable, each by name. Shown in the third column from 1200dp. */
    val interfaces: List<InterfaceRowUi> = emptyList(),
    /** Why and when the service stopped; filled for a stop the user asked for as well as for an unexpected one. */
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
    /** The "Try it in the demo" row of the Connect card. */
    val onOpenDemo: () -> Unit = {},
)
