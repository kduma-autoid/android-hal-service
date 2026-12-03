package dev.duma.android.hal.service.ui.access

import dev.duma.android.hal.service.ui.overview.AttentionKind
import dev.duma.android.hal.service.ui.overview.OverviewMapper
import dev.duma.android.hal.service.ui.shell.AppNavState
import dev.duma.android.hal.service.ui.shell.MainDestination
import dev.duma.android.hal.service.ui.shell.NavTarget
import dev.duma.android.hal.service.ui.shell.Screen
import dev.duma.android.hal.service.ui.state.DeviceSetup
import dev.duma.android.hal.service.ui.state.HalSnapshot
import dev.duma.android.hal.service.ui.state.ServiceState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessNavigationTest {
    private fun roundTrip(nav: AppNavState): AppNavState {
        val saved = with(AppNavState.Saver) { androidx.compose.runtime.saveable.SaverScope { true }.save(nav) }!!
        return AppNavState.Saver.restore(saved)!!
    }

    @Test fun `the Overview link to not shown requests opens Requests filtered`() {
        val nav = AppNavState()
        nav.open(NavTarget.Access(AccessTab.Requests, RequestFilter.NotShown))
        assertEquals(MainDestination.Access, nav.destination)
        assertEquals(AccessTab.Requests, nav.accessTab)
        assertEquals(RequestFilter.NotShown, nav.requestFilter)
        assertNull(nav.accessOpened)
    }

    @Test fun `the LAN link opens Server settings over For developers and Back unwinds both`() {
        val nav = AppNavState()
        nav.open(NavTarget.ServerSettings)
        assertEquals(Screen.ServerSettings, nav.top)
        assertTrue(nav.canGoBack(wide = false))
        assertTrue(nav.goBack(wide = false))
        assertEquals(Screen.SettingsPage, nav.top)
        assertTrue(nav.goBack(wide = false))
        assertNull(nav.top)
        assertFalse(nav.canGoBack(wide = false))
    }

    @Test fun `on a narrow window Back leaves a detail, on a wide one the pane stays`() {
        val nav = AppNavState()
        nav.open(NavTarget.Access(AccessTab.Tokens))
        nav.showAccess(AccessRef.Token(3))
        assertTrue(nav.canGoBack(wide = false))
        assertFalse(nav.canGoBack(wide = true))
        assertTrue(nav.goBack(wide = false))
        assertNull(nav.accessOpened)
        assertFalse(nav.canGoBack(wide = false))
    }

    @Test fun `switching tab closes the open page and a request page selects the Requests tab`() {
        val nav = AppNavState()
        nav.showAccess(AccessRef.Request(9))
        assertEquals(AccessTab.Requests, nav.accessTab)
        nav.selectAccessTab(AccessTab.Tokens)
        assertNull(nav.accessOpened)
    }

    @Test fun `access state survives saving`() {
        val nav = AppNavState()
        nav.open(NavTarget.Access(AccessTab.Requests, RequestFilter.Denied))
        nav.showAccess(AccessRef.Request(4))
        nav.push(Screen.BroadcastEvents)
        val back = roundTrip(nav)
        assertEquals(MainDestination.Access, back.destination)
        assertEquals(AccessTab.Requests, back.accessTab)
        assertEquals(AccessRef.Request(4), back.accessOpened)
        assertEquals(RequestFilter.Denied, back.requestFilter)
        assertEquals(listOf(Screen.BroadcastEvents), back.stack)
    }

    // ------------------------------------------------------------------ the attention row

    private val running = HalSnapshot(service = ServiceState.Running, device = DeviceSetup(notificationsRequired = false, overlayGranted = false, keyboardFilterEnabled = true))

    @Test fun `requests that were not shown add an attention row while overlay is missing`() {
        val item = OverviewMapper.attention(running.copy(requestsNotShown = 2)).single { it.kind == AttentionKind.RequestsNotShown }
        assertEquals(listOf("2"), item.args)
        assertEquals(NavTarget.Access(AccessTab.Requests, RequestFilter.NotShown), item.target)
    }

    @Test fun `no row once the overlay is allowed, or when nothing was missed`() {
        assertTrue(OverviewMapper.attention(running.copy(requestsNotShown = 2, device = running.device.copy(overlayGranted = true))).none { it.kind == AttentionKind.RequestsNotShown })
        assertTrue(OverviewMapper.attention(running).none { it.kind == AttentionKind.RequestsNotShown })
    }
}
