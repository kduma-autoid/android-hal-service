package dev.duma.android.hal.service.ui.connections

class FakeConnectionsBackend : ConnectionsBackend {
    var transports: TransportFacts? = facts()
    var broadcast: BroadcastFacts? = BroadcastFacts(
        masterOn = true,
        groups = listOf(
            "Sunmi Card Reader" to listOf(
                BroadcastEventFact("sunmi.card.swiped", "A card was swiped.", false, true),
                BroadcastEventFact("sunmi.card.nfcDetected", "An NFC tag entered the field.", true, false),
            ),
        ),
    )
    var server = ServerFacts(false, 8400, false)
    override var development = true
    var failWrites = false
    var failSave = false
    var busyPorts = setOf<Int>()
    val calls = mutableListOf<String>()

    override fun readTransports() = transports
    override fun readBroadcast() = broadcast
    override fun readServer() = server

    override fun setTransportEnabled(id: String, enabled: Boolean) {
        calls += "enable $id=$enabled"
        if (failWrites) error("nope")
        transports = transports?.let { t ->
            fun upd(l: List<TransportFact>) = l.map { if (it.id == id) it.copy(enabled = enabled) else it }
            t.copy(commands = upd(t.commands), events = upd(t.events))
        }
        if (id == "broadcast") broadcast = broadcast?.copy(masterOn = enabled)
    }

    override fun setBroadcastEvent(name: String, enabled: Boolean) {
        calls += "event $name=$enabled"
        if (failWrites) error("nope")
        broadcast = broadcast?.copy(groups = broadcast!!.groups.map { (p, e) -> p to e.map { if (it.name == name) it.copy(enabled = enabled) else it } })
    }

    override fun saveServer(customPort: Boolean, port: Int?, lan: Boolean) {
        calls += "save $customPort $port $lan"
        if (failSave) error("nope")
        server = ServerFacts(customPort, port ?: server.port, lan)
    }

    override fun isPortAvailable(port: Int, lan: Boolean) = port !in busyPorts

    override suspend fun restart() { calls += "restart" }

    companion object {
        fun facts(host: String = "127.0.0.1", port: Int = 8400) = TransportFacts(
            commands = listOf(
                TransportFact("aidl", "AIDL", true, false, true),
                TransportFact("ws", "WebSocket", true, false, true),
                TransportFact("http", "HTTP REST", true, false, true),
                TransportFact("intent", "Android Intent", true, true, true),
            ),
            events = listOf(
                TransportFact("aidl", "AIDL", true, false, true),
                TransportFact("ws", "WebSocket", true, false, true),
                TransportFact("broadcast", "Android Broadcast", true, true, false),
            ),
            host = host, port = port, broadcastEvents = 1,
        )
    }
}
