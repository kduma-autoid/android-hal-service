package dev.duma.android.hal.service.ui.settings

import androidx.compose.runtime.saveable.SaverScope
import dev.duma.android.hal.service.ui.shell.AppNavState
import dev.duma.android.hal.service.ui.shell.NavTarget
import dev.duma.android.hal.service.ui.shell.Screen
import dev.duma.android.hal.service.ui.state.SetupRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsNavigationTest {
    private fun roundTrip(nav: AppNavState): AppNavState {
        val saved = with(AppNavState.Saver) { SaverScope { true }.save(nav) }!!
        return AppNavState.Saver.restore(saved)!!
    }

    @Test fun `the gear opens the hub and a group opens its page over it`() {
        val nav = AppNavState()
        nav.push(Screen.Settings)
        nav.openSettings(SettingsGroup.Security)
        assertEquals(listOf(Screen.Settings, Screen.SettingsPage), nav.stack)
        assertEquals(SettingsGroup.Security, nav.settingsGroup)
        assertTrue(nav.back())
        assertEquals(Screen.Settings, nav.top)
    }

    @Test fun `a link straight to a group goes back to where it came from, not to the hub`() {
        val nav = AppNavState()
        nav.open(NavTarget.DeviceSetup(SetupRow.Overlay))
        assertEquals(listOf(Screen.SettingsPage), nav.stack)
        assertEquals(SettingsGroup.DeviceSetup, nav.settingsGroup)
        assertEquals(SetupRow.Overlay, nav.highlight)
        assertTrue(nav.back())
        assertNull(nav.top)
        assertNull(nav.highlight)
    }

    @Test fun `on a wide window picking a group only changes the pane`() {
        val nav = AppNavState()
        nav.push(Screen.Settings)
        nav.selectSettingsGroup(SettingsGroup.About)
        assertEquals(listOf(Screen.Settings), nav.stack)
        assertEquals(SettingsGroup.About, nav.settingsGroup)
    }

    @Test fun `server settings opens over For developers and Back returns there`() {
        val nav = AppNavState()
        nav.open(NavTarget.ServerSettings)
        assertEquals(listOf(Screen.SettingsPage, Screen.ServerSettings), nav.stack)
        nav.back()
        assertEquals(Screen.SettingsPage, nav.top)
        assertEquals(SettingsGroup.Developer, nav.settingsGroup)
    }

    @Test fun `the open group survives saving`() {
        val nav = AppNavState()
        nav.push(Screen.Settings)
        nav.openSettings(SettingsGroup.Widget)
        val back = roundTrip(nav)
        assertEquals(listOf(Screen.Settings, Screen.SettingsPage), back.stack)
        assertEquals(SettingsGroup.Widget, back.settingsGroup)
        assertFalse(roundTrip(AppNavState()).stack.isNotEmpty())
    }

    @Test fun `the Developer group exists in development builds only`() {
        assertTrue(SettingsGroup.Developer in SettingsGroup.visible(development = true))
        assertFalse(SettingsGroup.Developer in SettingsGroup.visible(development = false))
        assertEquals(
            listOf(SettingsGroup.DeviceSetup, SettingsGroup.Security, SettingsGroup.Widget, SettingsGroup.About),
            SettingsGroup.visible(development = false),
        )
    }
}
