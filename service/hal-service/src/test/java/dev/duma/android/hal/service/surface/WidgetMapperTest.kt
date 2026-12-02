package dev.duma.android.hal.service.surface

import dev.duma.android.hal.service.auth.AccessDecision
import dev.duma.android.hal.service.auth.AccessRequestEntity
import dev.duma.android.hal.service.ui.overview.AttentionKind
import dev.duma.android.hal.service.ui.state.DeviceSetup
import dev.duma.android.hal.service.ui.state.HalSnapshot
import dev.duma.android.hal.service.ui.state.InterfaceFact
import dev.duma.android.hal.service.ui.state.PluginFact
import dev.duma.android.hal.service.ui.state.PluginKind
import dev.duma.android.hal.service.ui.state.ServiceState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetMapperTest {
    private val device = DeviceSetup(notificationsRequired = false, overlayGranted = true, keyboardFilterEnabled = true)
    private val running = HalSnapshot(
        service = ServiceState.Running,
        device = device,
        plugins = listOf(
            PluginFact("a", "A", PluginKind.Active),
            PluginFact("b", "B", PluginKind.NotConnected),
            PluginFact("c", "C", PluginKind.NotSupported),
            PluginFact("def", "[Interface] Printer", PluginKind.InterfaceDefiner),
        ),
        interfaces = listOf(
            InterfaceFact("scale", "Scale", 1, 1),
            InterfaceFact("printer", "Printer", 5, 3),
            InterfaceFact("light", "Light", 1, 0),
            InterfaceFact("barcodeScanner", "Barcode Scanner", 1, 1),
        ),
        tokenCount = 4, fullAccessTokenCount = 1,
    )

    private fun request(client: String, decision: AccessDecision, at: Long) =
        AccessRequestEntity(1, at, client, null, null, "*", decision.name, "Overlay", 0)

    @Test fun `devices sort problems first, then partial, then by name`() {
        val d = WidgetMapper.map(running, emptyList(), true).devices
        assertEquals(listOf("light", "printer", "barcodeScanner", "scale"), d.map { it.id })
        assertEquals(listOf(DeviceBadge.Missing, DeviceBadge.Partial, DeviceBadge.Ready, DeviceBadge.Ready), d.map { it.badge })
    }

    @Test fun `plugin counts leave out interface definers and count unavailable ones as issues`() {
        val d = WidgetMapper.map(running, emptyList(), true)
        assertEquals(3, d.plugins)
        assertEquals(2, d.pluginIssues)
        assertEquals(4, d.tokens)
        assertEquals(1, d.fullAccessTokens)
    }

    @Test fun `attention rows carry the deep link of the Overview row`() {
        val d = WidgetMapper.map(running, emptyList(), true)
        assertEquals(listOf(AttentionKind.InterfaceNoProvider), d.attention.map { it.kind })
        assertEquals("hardware/interface/light", d.attention.single().target)
    }

    @Test fun `a stopped service shows no hardware, tokens or attention, but keeps requests`() {
        val stopped = running.copy(service = ServiceState.Stopped, device = DeviceSetup(overlayGranted = false))
        val req = listOf(request("pos", AccessDecision.Denied, 5))
        val d = WidgetMapper.map(stopped, req, true)
        assertTrue(d.attention.isEmpty())
        assertTrue(d.devices.isEmpty())
        assertEquals(0, d.tokens)
        assertEquals(0, d.plugins)
        assertEquals(listOf(WidgetRequest("pos", AccessDecision.Denied, 5)), d.requests)
    }

    @Test fun `at most three requests, newest as given, and none when the switch is off`() {
        val req = List(5) { request("c$it", AccessDecision.AllowedToday, 100L - it) }
        assertEquals(listOf("c0", "c1", "c2"), WidgetMapper.map(running, req, true).requests.map { it.client })
        val off = WidgetMapper.map(running, req, false)
        assertTrue(off.requests.isEmpty())
        assertEquals(false, off.showRequests)
    }

    @Test fun `an unknown stored decision reads as timed out instead of failing`() {
        val bad = request("x", AccessDecision.Denied, 1).copy(decision = "FromTheFuture")
        assertEquals(AccessDecision.TimedOut, WidgetMapper.map(running, listOf(bad), true).requests.single().decision)
    }
}
