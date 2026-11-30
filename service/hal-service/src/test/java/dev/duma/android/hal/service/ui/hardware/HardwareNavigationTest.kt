package dev.duma.android.hal.service.ui.hardware

import androidx.compose.runtime.saveable.SaverScope
import dev.duma.android.hal.service.ui.shell.AppNavState
import dev.duma.android.hal.service.ui.shell.MainDestination
import dev.duma.android.hal.service.ui.shell.NavTarget
import dev.duma.android.hal.service.ui.shell.Screen
import dev.duma.android.hal.service.ui.state.SetupRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HardwareNavigationTest {
    private val printer = HardwareRef.Interface("printer")
    private val plugin = HardwareRef.Plugin("sunmi.printer")

    @Test fun `refs survive encoding, ids with colons included`() {
        assertEquals(printer, HardwareRef.decode(printer.encode()))
        assertEquals(HardwareRef.Plugin("a:b"), HardwareRef.decode(HardwareRef.Plugin("a:b").encode()))
        assertNull(HardwareRef.decode("garbage"))
    }

    @Test fun `overview links open the right tab and page`() {
        val nav = AppNavState()
        nav.open(NavTarget.Hardware(HardwareTab.Interfaces, printer))
        assertEquals(MainDestination.Hardware, nav.destination)
        assertEquals(HardwareTab.Interfaces, nav.hardwareTab)
        assertEquals(printer, nav.hardwareTop)

        nav.open(NavTarget.Hardware(HardwareTab.Plugins))
        assertEquals(HardwareTab.Plugins, nav.hardwareTab)
        assertNull(nav.hardwareTop)
    }

    @Test fun `on a narrow window back goes from detail to the list and then to the system`() {
        val nav = AppNavState()
        nav.open(NavTarget.Hardware(HardwareTab.Interfaces, printer))
        assertTrue(nav.canGoBack(wide = false))
        assertTrue(nav.goBack(wide = false))
        assertNull(nav.hardwareTop)
        assertEquals(HardwareTab.Interfaces, nav.hardwareTab)
        assertFalse(nav.canGoBack(wide = false))
        assertFalse(nav.goBack(wide = false))
    }

    @Test fun `on a wide window the first page is a pane and only linked pages pop`() {
        val nav = AppNavState()
        nav.showHardware(printer)
        nav.select(MainDestination.Hardware)
        assertFalse(nav.canGoBack(wide = true))
        nav.pushHardware(plugin)
        assertEquals(HardwareTab.Plugins, nav.hardwareTab)
        assertTrue(nav.canGoBack(wide = true))
        assertTrue(nav.goBack(wide = true))
        assertEquals(printer, nav.hardwareTop)
        assertEquals(HardwareTab.Interfaces, nav.hardwareTab)
        assertFalse(nav.canGoBack(wide = true))
    }

    @Test fun `a link from an interface returns to it on back`() {
        val nav = AppNavState()
        nav.select(MainDestination.Hardware)
        nav.showHardware(printer)
        nav.pushHardware(plugin)
        nav.goBack(wide = false)
        assertEquals(printer, nav.hardwareTop)
        nav.pushHardware(printer) // already on top: no duplicate
        assertEquals(1, nav.hardwareStack.size)
    }

    @Test fun `picking a row replaces the page and switching tabs clears it`() {
        val nav = AppNavState()
        nav.showHardware(printer)
        nav.pushHardware(plugin)
        nav.showHardware(HardwareRef.Plugin("bt.printer"))
        assertEquals(listOf<HardwareRef>(HardwareRef.Plugin("bt.printer")), nav.hardwareStack)
        nav.selectHardwareTab(HardwareTab.Interfaces)
        assertTrue(nav.hardwareStack.isEmpty())
    }

    @Test fun `pushed screens still come before hardware pages`() {
        val nav = AppNavState()
        nav.select(MainDestination.Hardware)
        nav.showHardware(printer)
        nav.push(Screen.Settings, SetupRow.KeyboardFilter)
        assertTrue(nav.canGoBack(wide = true))
        nav.goBack(wide = true)
        assertNull(nav.top)
        assertEquals(printer, nav.hardwareTop)
    }

    @Test fun `navigation state is saveable with pages and screens`() {
        val nav = AppNavState()
        nav.showHardware(printer)
        nav.pushHardware(plugin)
        nav.push(Screen.Settings, SetupRow.Overlay)
        val saved = with(AppNavState.Saver) { SaverScope { true }.save(nav) }!!
        val back = AppNavState.Saver.restore(saved)!!
        assertEquals(nav.destination, back.destination)
        assertEquals(nav.hardwareStack, back.hardwareStack)
        assertEquals(HardwareTab.Plugins, back.hardwareTab)
        assertEquals(listOf(Screen.Settings), back.stack)
        assertEquals(SetupRow.Overlay, back.highlight)
    }

    @Test fun `an empty state round-trips`() {
        val saved = with(AppNavState.Saver) { SaverScope { true }.save(AppNavState()) }!!
        val back = AppNavState.Saver.restore(saved)!!
        assertEquals(MainDestination.Overview, back.destination)
        assertTrue(back.hardwareStack.isEmpty())
        assertTrue(back.stack.isEmpty())
    }

    // ------------------------------------------------------------------ effective selection on wide windows

    private val lists = HardwareListsUi(
        PluginListUi(
            listOf(
                PluginListItem("z", "Zed", PluginStatus.NotSupported, SourceKind.BuiltIn, 1, 1, 0),
                PluginListItem("a", "Alpha", PluginStatus.Active, SourceKind.BuiltIn, 1, 1, 0),
            ),
        ),
        InterfaceListUi(listOf(InterfaceListItem("light", "Light", 0, 1, null), InterfaceListItem("printer", "Printer", 1, 1, "P"))),
    )

    @Test fun `a wide window defaults to the first row as displayed`() {
        assertEquals(HardwareRef.Plugin("a"), effectiveRef(HardwareTab.Plugins, null, lists, wide = true))
        assertEquals(HardwareRef.Interface("light"), effectiveRef(HardwareTab.Interfaces, null, lists, wide = true))
    }

    @Test fun `a chosen page wins and a narrow window shows none by itself`() {
        assertEquals(printer, effectiveRef(HardwareTab.Plugins, printer, lists, wide = true))
        assertNull(effectiveRef(HardwareTab.Plugins, null, lists, wide = false))
        assertEquals(printer, effectiveRef(HardwareTab.Plugins, printer, null, wide = false))
        assertNull(effectiveRef(HardwareTab.Plugins, null, null, wide = true))
        assertNull(effectiveRef(HardwareTab.Plugins, null, HardwareListsUi(), wide = true))
    }
}
