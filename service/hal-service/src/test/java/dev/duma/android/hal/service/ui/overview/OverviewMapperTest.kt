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
import dev.duma.android.hal.service.ui.state.InterfaceHint
import dev.duma.android.hal.service.ui.state.InterfaceHintKind
import dev.duma.android.hal.service.ui.state.ServiceState
import dev.duma.android.hal.service.ui.state.Severity
import dev.duma.android.hal.service.ui.state.SetupRow
import dev.duma.android.hal.service.ui.state.StopReason
import dev.duma.android.hal.service.ui.state.TokenGrant
import dev.duma.android.hal.service.ui.state.permissionCoversInterface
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

    @Test fun `an interface nothing provides is a state, not attention`() {
        // Light is not plugged in, Printer has an unsupported provider only: neither raises a row.
        val kinds = kinds(PreviewHalState.running)
        assertFalse(AttentionKind.InterfaceProviderOff in kinds)
        assertFalse(AttentionKind.InterfaceWanted in kinds)
        assertEquals(listOf(AttentionKind.KeyboardFilterOff), kinds)
    }

    @Test fun `an interface whose only ready provider is switched off links to its page and names the provider`() {
        val item = OverviewMapper.attention(PreviewHalState.problems).first { it.kind == AttentionKind.InterfaceProviderOff }
        assertEquals(listOf("Printer", "Sunmi Printer", "printer"), item.args)
        assertEquals(NavTarget.Hardware(HardwareTab.Interfaces, HardwareRef.Interface("printer")), item.target)
    }

    @Test fun `failed plugin apps and refused contracts are one problem row that links to the plugin list`() {
        val s = PreviewHalState.allGood.copy(
            bundleAppProblems = 1,
            plugins = PreviewHalState.plugins + PluginFact("combo", "Combo", PluginKind.ContractIgnored),
        )
        val item = OverviewMapper.attention(s).single()
        assertEquals(AttentionKind.PluginProblems, item.kind)
        assertEquals(listOf("2"), item.args)
        assertEquals(NavTarget.Hardware(HardwareTab.Plugins), item.target)
    }

    @Test fun `a plugin with a warning notice gets its own row that opens the plugin`() {
        val s = PreviewHalState.allGood.copy(
            plugins = PreviewHalState.plugins + PluginFact("newland.ns021", "Newland NS021", PluginKind.NotConnected, alertNotice = "Keyboard mode"),
        )
        val item = OverviewMapper.attention(s).single()
        assertEquals(AttentionKind.PluginNotice, item.kind)
        assertEquals(listOf("Newland NS021", "Keyboard mode", "newland.ns021"), item.args)
        assertEquals(NavTarget.Hardware(HardwareTab.Plugins, HardwareRef.Plugin("newland.ns021")), item.target)
    }

    @Test fun `not connected and not supported plugins never raise attention`() {
        val s = PreviewHalState.allGood
        assertTrue(s.plugins.any { it.kind == PluginKind.NotConnected } && s.plugins.any { it.kind == PluginKind.NotSupported })
        assertEquals(emptyList<AttentionKind>(), kinds(s))
    }

    @Test fun `a token with access to an interface nothing provides raises the cheap extension row`() {
        val s = PreviewHalState.allGood.copy(
            interfaces = PreviewHalState.interfaces.map { if (it.id == "printer") it.copy(total = 1, ready = 0) else it },
            tokenGrants = listOf(TokenGrant("pos-frontend", listOf("printer.print", "scale"))),
        )
        val item = OverviewMapper.attention(s).single()
        assertEquals(AttentionKind.InterfaceWanted, item.kind)
        // Printer has nothing ready (a state) and the token may use it; scale is ready so it stays silent.
        assertEquals(listOf("Printer", "pos-frontend", "printer"), item.args)
    }

    @Test fun `token permissions cover an interface by prefix`() {
        assertTrue(permissionCoversInterface("printer", "printer"))
        assertTrue(permissionCoversInterface("printer.*", "printer"))
        assertTrue(permissionCoversInterface("printer.print", "printer"))
        assertFalse(permissionCoversInterface("printerx", "printer"))
        assertFalse(permissionCoversInterface("scale", "printer"))
        assertFalse(permissionCoversInterface("*", "printer"))
    }

    @Test fun `LAN bind adds a row that links to Server settings`() {
        val item = OverviewMapper.attention(PreviewHalState.lan).last()
        assertEquals(AttentionKind.LanReachable, item.kind)
        assertEquals(NavTarget.ServerSettings, item.target)
    }

    @Test fun `rows are ordered by weight`() {
        val s = PreviewHalState.problems.copy(host = "0.0.0.0", device = DeviceSetup())
        assertEquals(
            listOf(
                AttentionKind.NotificationsOff, AttentionKind.OverlayOff, AttentionKind.KeyboardFilterOff,
                AttentionKind.PluginProblems, AttentionKind.InterfaceProviderOff, AttentionKind.LanReachable,
            ),
            kinds(s),
        )
    }

    @Test fun `only permission rows remain while the service is stopped`() {
        val s = PreviewHalState.problems.copy(
            service = ServiceState.Stopped, device = DeviceSetup(), requestsNotShown = 3,
            plugins = PreviewHalState.plugins + PluginFact("combo", "Combo", PluginKind.ContractIgnored),
        )
        assertEquals(listOf(AttentionKind.NotificationsOff, AttentionKind.OverlayOff, AttentionKind.KeyboardFilterOff), kinds(s))
    }

    @Test fun `restricted rows are flagged`() {
        val item = OverviewMapper.attention(PreviewHalState.restricted).first { it.kind == AttentionKind.OverlayOff }
        assertTrue(item.restricted)
    }

    // ------------------------------------------------------------ summary

    @Test fun `summary counts follow the severity model`() {
        val s = map(PreviewHalState.running).summary
        // 11 active + 1 opted-in experimental work; the opted-out one is neither working nor a problem.
        assertEquals(PluginCounts(working = 12, connectable = 2, notApplicable = 2, problems = 0), s.plugins)
        assertEquals(5, s.interfacesAvailable)
        assertEquals(6, s.interfacesTotal)
        assertEquals(emptyList<String>(), s.interfaceProblems)
        assertEquals(4, s.tokens)
        assertEquals(1, s.fullAccessTokens)
        assertEquals(6, s.transportsOn)
        assertEquals(7, s.transportsTotal)
        assertTrue(s.broadcastOff)
    }

    @Test fun `summary counts problems separately`() {
        val s = map(PreviewHalState.problems).summary
        assertEquals(1, s.plugins.problems)
        assertEquals(listOf("Printer"), s.interfaceProblems)
        assertEquals(4, s.interfacesAvailable)
    }

    @Test fun `interface definers are not counted as plugins`() {
        val s = PreviewHalState.running.copy(plugins = PreviewHalState.plugins + PluginFact("interface.printer", "[Interface] Printer", PluginKind.InterfaceDefiner))
        assertEquals(12, map(s).summary.plugins.working)
    }

    @Test fun `interfaces list puts problems first, then available, then unavailable`() {
        assertEquals(
            listOf("Printer", "Barcode Scanner", "Demo", "Magnetic Card Reader", "Scale", "Light"),
            map(PreviewHalState.problems).interfaces.map { it.name },
        )
        val light = map(PreviewHalState.running).interfaces.last()
        assertEquals(Severity.State, light.severity)
        assertEquals(InterfaceHint(InterfaceHintKind.Connect, "Sunmi Status Light"), light.hint)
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
        // The hero says "Stopped by you today at ..." from the stop log.
        assertEquals(LastStopUi(PreviewHalState.STOPPED_AT, today = true, byUser = true), ui.lastStop)
    }

    @Test fun `a system or error stop is stopped unexpectedly with time and error`() {
        val ui = map(PreviewHalState.stoppedUnexpectedly)
        assertEquals(OverviewService.StoppedUnexpectedly, ui.service)
        assertEquals(LastStopUi(PreviewHalState.STOPPED_AT, today = true, error = "Address already in use: 127.0.0.1:8400", byUser = false), ui.lastStop)
        val system = map(PreviewHalState.stopped.copy(lastStop = LastStop(StopReason.System, PreviewHalState.STOPPED_AT)))
        assertEquals(OverviewService.StoppedUnexpectedly, system.service)
    }

    @Test fun `a stop on an earlier day is not today`() {
        val s = PreviewHalState.stoppedUnexpectedly
        val ui = OverviewMapper.map(s, PreviewHalState.NOW + 24 * 3_600_000L, utc)
        assertFalse(ui.lastStop!!.today)
    }
}
