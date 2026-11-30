package dev.duma.android.hal.service.ui.connections

import android.content.Context
import dev.duma.android.hal.contract.allEvents
import dev.duma.android.hal.service.BuildConfig
import dev.duma.android.hal.service.config.ServerConfig
import dev.duma.android.hal.service.service.HalService
import dev.duma.android.hal.service.service.HalServiceControl
import dev.duma.android.hal.service.service.TransportControls

/**
 * [ConnectionsBackend] over the same things the classic dashboard uses: the transport registry, the
 * Intent switch ([TransportControls]), [dev.duma.android.hal.service.config.BroadcastConfig] and
 * [ServerConfig]. Everything is looked up per call, so a read after a write sees the change.
 */
class AndroidConnectionsBackend(context: Context) : ConnectionsBackend {
    private val app = context.applicationContext

    override val development: Boolean get() = BuildConfig.DEVELOPMENT

    private fun serverConfig() = HalService.serverConfig ?: ServerConfig(app)

    override fun readTransports(): TransportFacts? {
        val registry = HalService.transportRegistry ?: return null
        val commands = registry.getCommandTransports().map {
            val intent = it.transportId == TransportControls.INTENT_ID
            val switch = if (intent) TransportControls.isIntentEnabled() else null
            TransportFact(it.transportId, it.displayName, it.isRunning, toggleable = switch != null, enabled = switch ?: true)
        }
        val events = registry.getEventTransports().map {
            TransportFact(it.transportId, it.displayName, it.isRunning, it.isToggleable, it.isEnabled)
        }
        return TransportFacts(commands, events, HalService.boundHost, HalService.boundPort, readBroadcast()?.groups.orEmpty().sumOf { g -> g.second.count { it.enabled } })
    }

    override fun readBroadcast(): BroadcastFacts? {
        val registry = HalService.pluginRegistry ?: return null
        val config = HalService.broadcastConfig ?: return null
        val master = HalService.transportRegistry?.getEventTransports()
            ?.firstOrNull { it.transportId == "broadcast" }?.isEnabled
        val seen = mutableSetOf<String>()
        val groups = registry.getSupportedDescriptors().mapNotNull { d ->
            val events = d.allEvents.filter { seen.add(it.name) }
                .map { BroadcastEventFact(it.name, it.description, it.experimental, config.isEventEnabled(it.name)) }
            if (events.isEmpty()) null else d.name to events
        }.sortedBy { it.first.lowercase() }
        return BroadcastFacts(master, groups)
    }

    override fun readServer(): ServerFacts {
        val c = serverConfig()
        return ServerFacts(c.isCustomPortEnabled(), c.getPort(), c.isLanAccessAsLocal())
    }

    override fun setTransportEnabled(id: String, enabled: Boolean) {
        if (id == TransportControls.INTENT_ID) {
            TransportControls.setIntentEnabled(enabled)
            return
        }
        val transport = HalService.transportRegistry?.getEventTransports()?.firstOrNull { it.transportId == id }
            ?: error("No transport $id")
        check(transport.isToggleable) { "Transport $id cannot be switched" }
        transport.isEnabled = enabled
    }

    override fun setBroadcastEvent(name: String, enabled: Boolean) {
        val config = HalService.broadcastConfig ?: error("Service is not running")
        if (enabled) config.enableEvent(name) else config.disableEvent(name)
    }

    override fun saveServer(customPort: Boolean, port: Int?, lan: Boolean) {
        val c = serverConfig()
        c.setCustomPortEnabled(customPort)
        if (port != null) c.setPort(port)
        c.setLanAccessAsLocal(lan)
    }

    override fun isPortAvailable(port: Int, lan: Boolean): Boolean {
        if (HalService.isServiceRunning && HalService.boundPort == port) return true
        val host = if (lan) ServerConfig.ALL_INTERFACES else ServerConfig.LOCALHOST
        return try {
            java.net.ServerSocket().use {
                it.reuseAddress = true
                it.bind(java.net.InetSocketAddress(host, port))
            }
            true
        } catch (_: java.io.IOException) {
            false
        }
    }

    override suspend fun restart() = HalServiceControl.restart(app)
}
