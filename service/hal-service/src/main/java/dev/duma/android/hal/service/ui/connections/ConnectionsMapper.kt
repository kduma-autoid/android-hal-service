package dev.duma.android.hal.service.ui.connections

import dev.duma.android.hal.service.config.ServerConfig

/** Pure mapping from backend facts to the Connections models, and the port rules. No Android types: unit-tested directly. */
object ConnectionsMapper {

    fun kindOf(id: String): TransportKind = when (id) {
        "aidl" -> TransportKind.Aidl
        "ws" -> TransportKind.WebSocket
        "http" -> TransportKind.Http
        "intent" -> TransportKind.Intent
        "broadcast" -> TransportKind.Broadcast
        else -> TransportKind.Other
    }

    /** `0.0.0.0` is not an address to call: show localhost, like Overview. */
    fun displayHost(host: String): String = if (host == ServerConfig.ALL_INTERFACES) "localhost" else host

    fun map(facts: TransportFacts?, server: ServerFacts, development: Boolean): ConnectionsUiState {
        val summary = ServerSummary(if (server.customPort) server.port else ServerConfig.DEFAULT_PORT, server.lan)
        if (facts == null) return ConnectionsUiState(loaded = true, running = false, development = development, server = summary)
        val host = displayHost(facts.host)
        fun row(f: TransportFact): TransportRowUi {
            val kind = kindOf(f.id)
            return TransportRowUi(
                f.id, kind, f.displayName, f.running, f.toggleable, f.enabled,
                url = when (kind) {
                    TransportKind.WebSocket -> "ws://$host:${facts.port}/ws"
                    TransportKind.Http -> "http://$host:${facts.port}/api"
                    else -> null
                },
            )
        }
        return ConnectionsUiState(
            loaded = true, running = true,
            commands = facts.commands.map(::row),
            events = facts.events.map(::row),
            broadcastSelected = facts.broadcastEvents,
            httpBaseUrl = "http://$host:${facts.port}/api",
            development = development,
            server = summary,
        )
    }

    fun mapBroadcast(facts: BroadcastFacts?): BroadcastUiState =
        if (facts == null) BroadcastUiState(loaded = true)
        else BroadcastUiState(
            loaded = true, running = true, masterOn = facts.masterOn,
            groups = facts.groups.map { (plugin, events) ->
                BroadcastGroupUi(plugin, events.map { BroadcastEventUi(it.name, it.description, it.enabled, it.experimental) })
            },
        )

    // ------------------------------------------------------------------ server form

    /** The port in [text], or null unless it is 1 to 65535 written with digits only. */
    fun parsePort(text: String): Int? {
        val t = text.trim()
        if (t.isEmpty() || t.length > 5 || !t.all { it in '0'..'9' }) return null
        return t.toInt().takeIf { it in 1..65535 }
    }

    fun form(facts: ServerFacts) = ServerForm(facts.customPort, facts.port.toString(), facts.lan)

    fun serverState(form: ServerForm, saved: ServerFacts, saving: Boolean = false, portBusy: Boolean = false): ServerSettingsUiState {
        val port = parsePort(form.portText)
        val portError = form.customPort && port == null
        val dirty = form.customPort != saved.customPort || form.lan != saved.lan ||
            (form.customPort && port != saved.port)
        return ServerSettingsUiState(form, portError, dirty, saving, portBusy)
    }
}
