package dev.duma.android.hal.service.ui.overview

import dev.duma.android.hal.service.ui.preview.PreviewHalState
import dev.duma.android.hal.service.ui.hardware.HardwareRef
import dev.duma.android.hal.service.ui.hardware.HardwareTab
import dev.duma.android.hal.service.ui.shell.MainDestination
import dev.duma.android.hal.service.ui.shell.NavTarget
import dev.duma.android.hal.service.ui.state.DeviceSetup
import dev.duma.android.hal.service.ui.state.HalSnapshot
import dev.duma.android.hal.service.ui.state.LastStop
import dev.duma.android.hal.service.ui.state.PluginFact
import dev.duma.android.hal.service.ui.state.PluginKind
import dev.duma.android.hal.service.ui.state.ServiceState
import dev.duma.android.hal.service.ui.state.SetupRow
import dev.duma.android.hal.service.ui.state.StopReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class OverviewMapperTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val now = PreviewHalState.NOW

    private fun map(s: HalSnapshot) = OverviewMapper.map(s, now, utc)
    private fun kinds(s: HalSnapshot) = OverviewMapper.attention(s).map { it.kind }

    // ------------------------------------------------------------ Needs attention

    @Test fun `nothing needs attention when everything is set up`() {
        assertEquals(emptyList<AttentionKind>(), kinds(PreviewHalState.allGood))
    }

    @Test fun `notifications off links to the Notifications row`() {
        val s = PreviewHalState.allGood.copy(device = PreviewHalState.allGood.device.copy(notificationsGranted = false))
        val item = OverviewMapper.attention(s).single()
        assertEquals(AttentionKind.NotificationsOff, item.kind)
        assertEquals(NavTarget.DeviceSetup(SetupRow.Notifications), item.target)
    }

    @Test fun `notifications are not required below Android 13`() {
        val s = PreviewHalState.allGood.copy(
            device = PreviewHalState.allGood.device.copy(notificationsRequired = false, notificationsGranted = false),
        )
        assertEquals(emptyList<AttentionKind>(), kinds(s))
    }

    @Test fun `overlay off links to the overlay row`() {
        val s = PreviewHalState.allGood.copy(device = PreviewHalState.allGood.device.copy(overlayGranted = false))
        val item = OverviewMapper.attention(s).single()
        assertEquals(AttentionKind.OverlayOff, item.kind)
        assertEquals(NavTarget.DeviceSetup(SetupRow.Overlay), item.target)
    }

    @Test fun `keyboard filter off names the first affected plugin and counts the rest`() {
        val item = OverviewMapper.attention(PreviewHalState.running).first { it.kind == AttentionKind.KeyboardFilterOff }
        assertEquals(listOf("MSR605X Card Reader/Writer"), item.args)
        assertEquals(1, item.extraCount)
        assertEquals(NavTarget.DeviceSetup(SetupRow.KeyboardFilter), item.target)
    }

    @Test fun `keyboard filter is silent when no plugin uses it`() {
        val s = PreviewHalState.running.copy(plugins = PreviewHalState.plugins.map { it.copy(usesKeyboardFilter = false) })
        assertFalse(AttentionKind.KeyboardFilterOff in kinds(s))
    }

    @Test fun `keyboard filter with one plugin has no extra count`() {
        val s = PreviewHalState.running.copy(plugins = listOf(PluginFact("a", "Scanner", PluginKind.Active, true)))
        assertEquals(0, OverviewMapper.attention(s).first { it.kind == AttentionKind.KeyboardFilterOff }.extraCount)
    }

    @Test fun `an interface without working provider links to its interface page and names the broken provider`() {
        val item = OverviewMapper.attention(PreviewHalState.running).first { it.kind == AttentionKind.InterfaceNoProvider }
        assertEquals(listOf("Light", "Sunmi Status Light", "light"), item.args)
        assertEquals(NavTarget.Hardware(HardwareTab.Interfaces, HardwareRef.Interface("light")), item.target)
    }

    @Test fun `LAN bind adds a row that links to Connections`() {
        val item = OverviewMapper.attention(PreviewHalState.lan).last()
        assertEquals(AttentionKind.LanReachable, item.kind)
        assertEquals(NavTarget.Destination(MainDestination.Connections), item.target)
    }

    @Test fun `rows are ordered by weight`() {
        val s = PreviewHalState.lan.copy(device = DeviceSetup())
        assertEquals(
            listOf(
                AttentionKind.NotificationsOff, AttentionKind.OverlayOff, AttentionKind.KeyboardFilterOff,
                AttentionKind.InterfaceNoProvider, AttentionKind.LanReachable,
            ),
            kinds(s),
        )
    }

    @Test fun `interface and LAN rows disappear while the service is stopped`() {
        val s = PreviewHalState.lan.copy(service = ServiceState.Stopped, interfaces = emptyList())
        assertEquals(listOf(AttentionKind.KeyboardFilterOff), kinds(s))
    }

    @Test fun `restricted rows are flagged`() {
        val item = OverviewMapper.attention(PreviewHalState.restricted).first { it.kind == AttentionKind.OverlayOff }
        assertTrue(item.restricted)
    }

    // ------------------------------------------------------------ summary

    @Test fun `summary counts match the V2A mockup`() {
        val s = map(PreviewHalState.running).summary
        assertEquals(PluginCounts(active = 11, experimental = 2, notConnected = 2, notSupported = 2), s.plugins)
        assertEquals(5, s.interfacesReady)
        assertEquals(6, s.interfacesTotal)
        assertEquals(listOf("Light"), s.interfaceProblems)
        assertEquals(4, s.tokens)
        assertEquals(1, s.fullAccessTokens)
        assertEquals(6, s.transportsOn)
        assertEquals(7, s.transportsTotal)
        assertTrue(s.broadcastOff)
    }

    @Test fun `interface definers are not counted as plugins`() {
        val s = PreviewHalState.running.copy(plugins = PreviewHalState.plugins + PluginFact("interface.printer", "[Interface] Printer", PluginKind.InterfaceDefiner))
        assertEquals(11, map(s).summary.plugins.active)
    }

    @Test fun `interfaces list puts problems first then sorts by name`() {
        assertEquals(
            listOf("Light", "Barcode Scanner", "Demo", "Magnetic Card Reader", "Printer", "Scale"),
            map(PreviewHalState.running).interfaces.map { it.name },
        )
    }

    @Test fun `summary and connect are empty while stopped`() {
        val ui = map(PreviewHalState.stopped)
        assertEquals(SummaryUi(), ui.summary)
        assertEquals(ConnectUi(), ui.connect)
        assertTrue(ui.interfaces.isEmpty())
    }

    // ------------------------------------------------------------ addresses

    @Test fun `local addresses use the bound host`() {
        val c = map(PreviewHalState.running).connect
        assertEquals(
            listOf(Endpoint(EndpointKind.WebSocket, "ws://127.0.0.1:8400/ws"), Endpoint(EndpointKind.HttpApi, "http://127.0.0.1:8400/api")),
            c.thisDevice,
        )
        assertTrue(c.network.isEmpty())
        assertEquals("127.0.0.1:8400", map(PreviewHalState.running).address)
    }

    @Test fun `LAN mode lists localhost and every network address`() {
        val s = PreviewHalState.lan.copy(lanAddresses = listOf("192.168.1.42", "10.0.0.7"), port = 9000)
        val c = map(s).connect
        assertEquals("ws://localhost:9000/ws", c.thisDevice[0].url)
        assertEquals("http://localhost:9000/api", c.thisDevice[1].url)
        assertEquals(
            listOf("ws://192.168.1.42:9000/ws", "http://192.168.1.42:9000/api", "ws://10.0.0.7:9000/ws", "http://10.0.0.7:9000/api"),
            c.network.map { it.url },
        )
        assertEquals("0.0.0.0:9000", map(s).address)
    }

    // ------------------------------------------------------------ service state

    @Test fun `states map one to one`() {
        assertEquals(OverviewService.Running, map(PreviewHalState.running).service)
        assertEquals(OverviewService.Starting, map(PreviewHalState.starting).service)
        assertEquals(OverviewService.Failed, map(PreviewHalState.failed).service)
        assertEquals(OverviewService.Stopped, map(PreviewHalState.stopped).service)
    }

    @Test fun `a stop by the user is a plain Stopped`() {
        val s = PreviewHalState.stopped.copy(lastStop = LastStop(StopReason.User, PreviewHalState.STOPPED_AT))
        val ui = map(s)
        assertEquals(OverviewService.Stopped, ui.service)
        assertNull(ui.lastStop)
    }

    @Test fun `a system or error stop is stopped unexpectedly with time and error`() {
        val ui = map(PreviewHalState.stoppedUnexpectedly)
        assertEquals(OverviewService.StoppedUnexpectedly, ui.service)
        assertEquals(LastStopUi(PreviewHalState.STOPPED_AT, today = true, error = "Address already in use: 127.0.0.1:8400"), ui.lastStop)
        val system = map(PreviewHalState.stopped.copy(lastStop = LastStop(StopReason.System, PreviewHalState.STOPPED_AT)))
        assertEquals(OverviewService.StoppedUnexpectedly, system.service)
    }

    @Test fun `a stop on an earlier day is not today`() {
        val s = PreviewHalState.stoppedUnexpectedly
        val ui = OverviewMapper.map(s, PreviewHalState.NOW + 24 * 3_600_000L, utc)
        assertFalse(ui.lastStop!!.today)
    }
}
