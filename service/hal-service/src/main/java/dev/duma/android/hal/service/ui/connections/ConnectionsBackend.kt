package dev.duma.android.hal.service.ui.connections

/** One transport as the registry reports it. */
data class TransportFact(
    val id: String,
    val displayName: String,
    val running: Boolean,
    val toggleable: Boolean,
    val enabled: Boolean,
)

data class TransportFacts(
    val commands: List<TransportFact>,
    val events: List<TransportFact>,
    /** Address the server was bound to at start. */
    val host: String,
    val port: Int,
    /** Names of the events the Broadcast transport forwards. */
    val broadcastEvents: Int,
)

data class BroadcastEventFact(val name: String, val description: String, val experimental: Boolean, val enabled: Boolean)

data class BroadcastFacts(
    /** Null when there is no broadcast transport. */
    val masterOn: Boolean?,
    /** Plugin name to its events (an event several plugins describe appears once). */
    val groups: List<Pair<String, List<BroadcastEventFact>>>,
)

/** What is saved for the server: the stored toggles, which take effect on the next start. */
data class ServerFacts(val customPort: Boolean, val port: Int, val lan: Boolean)

/**
 * What the Connections screens read and write. [AndroidConnectionsBackend] is the real one over the
 * service statics and the config classes; view-model tests inject a fake. Writes throw when they fail.
 */
interface ConnectionsBackend {
    /** Null while the service is not running (no transports). */
    fun readTransports(): TransportFacts?

    /** Null while the service is not running. */
    fun readBroadcast(): BroadcastFacts?

    fun readServer(): ServerFacts

    val development: Boolean

    /** Switches a toggleable command or event transport. */
    fun setTransportEnabled(id: String, enabled: Boolean)

    fun setBroadcastEvent(name: String, enabled: Boolean)

    fun saveServer(customPort: Boolean, port: Int?, lan: Boolean)

    /**
     * Whether [port] can be bound on the address the server would use ([lan]: all interfaces, else localhost).
     * The port the running service holds counts as free: it is released by the restart that applies the change.
     */
    fun isPortAvailable(port: Int, lan: Boolean): Boolean

    /** Restarts the service so saved server settings apply. Returns when the new instance has been started. */
    suspend fun restart()
}
