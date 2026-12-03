package dev.duma.android.hal.service.ui.connections

import androidx.compose.runtime.Immutable

/** The transports the UI knows by name (ids as the transports register them); anything else is [Other]. */
enum class TransportKind { Aidl, WebSocket, Http, Intent, Broadcast, Other }

/**
 * One row of Commands or Events. A transport that cannot be switched is "Always on" ([toggleable] false).
 * [enabled] is the switch; [running] is whether the transport is up (a switched-off one may still run).
 */
@Immutable
data class TransportRowUi(
    val id: String,
    val kind: TransportKind,
    /** The transport's own name, used for [TransportKind.Other] and in error messages. */
    val displayName: String,
    val running: Boolean,
    val toggleable: Boolean,
    val enabled: Boolean,
    /** ws:// or http:// address for the transports that have one. */
    val url: String? = null,
) {
    /** Switch position, or the "on" of a transport that is simply always on. */
    val on: Boolean get() = if (toggleable) enabled else running
}

/** [running] is false while the service is stopped: there are no transports to list then. */
@Immutable
data class ConnectionsUiState(
    val loaded: Boolean = false,
    val running: Boolean = false,
    val commands: List<TransportRowUi> = emptyList(),
    val events: List<TransportRowUi> = emptyList(),
    /** Events the Broadcast transport forwards. */
    val broadcastSelected: Int = 0,
) {
    val isEmpty: Boolean get() = commands.isEmpty() && events.isEmpty()
}

// ------------------------------------------------------------------ broadcast events

data class BroadcastEventUi(val name: String, val description: String, val enabled: Boolean, val experimental: Boolean)

data class BroadcastGroupUi(val pluginName: String, val events: List<BroadcastEventUi>)

/** [masterOn] null: the build has no broadcast transport. */
@Immutable
data class BroadcastUiState(
    val loaded: Boolean = false,
    val running: Boolean = false,
    val masterOn: Boolean? = null,
    val groups: List<BroadcastGroupUi> = emptyList(),
) {
    val selected: Int get() = groups.sumOf { g -> g.events.count { it.enabled } }
}

// ------------------------------------------------------------------ server settings (development builds, Settings -> For developers)

/** What the form edits. [portText] is what the field shows; it may be empty or invalid while typing. */
@Immutable
data class ServerForm(val customPort: Boolean, val portText: String, val lan: Boolean)

@Immutable
data class ServerSettingsUiState(
    val form: ServerForm = ServerForm(false, "8400", false),
    /** The port field holds something that is not 1..65535 (and the custom port is on). */
    val portError: Boolean = false,
    /** Differs from what is saved. */
    val dirty: Boolean = false,
    val saving: Boolean = false,
    /** Saving was refused because another app already listens on the chosen port. */
    val portBusy: Boolean = false,
) {
    val canSave: Boolean get() = dirty && !portError && !saving
}

/** Something to tell the user once (snackbar). Texts are the screen's job. */
sealed interface ConnectionsMessage {
    data class ToggleFailed(val name: String) : ConnectionsMessage
    data object BroadcastFailed : ConnectionsMessage
    data object SaveFailed : ConnectionsMessage

    /** Saved; the server restarts. The host leaves the form. */
    data object SavedRestarting : ConnectionsMessage
}

data class ConnectionsCallbacks(
    val onStart: () -> Unit = {},
    val onToggle: (TransportRowUi, Boolean) -> Unit = { _, _ -> },
    val onOpenBroadcast: () -> Unit = {},
)
