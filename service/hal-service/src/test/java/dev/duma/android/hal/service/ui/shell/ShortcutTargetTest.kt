package dev.duma.android.hal.service.ui.shell

import dev.duma.android.hal.service.ui.access.AccessTab
import dev.duma.android.hal.service.ui.access.RequestFilter
import dev.duma.android.hal.service.ui.hardware.HardwareRef
import dev.duma.android.hal.service.ui.hardware.HardwareTab
import dev.duma.android.hal.service.ui.hardware.PluginFilter
import dev.duma.android.hal.service.ui.state.SetupRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The keys the widget puts in EXTRA_TARGET and what they do to a fresh navigation state. */
class ShortcutTargetTest {
    private fun nav(key: String?) = AppNavState().also { ShortcutTarget.apply(it, key) }

    @Test fun `overview and unknown keys stay on Overview`() {
        assertEquals(MainDestination.Overview, nav("overview").destination)
        assertEquals(MainDestination.Overview, nav(null).destination)
        assertEquals(MainDestination.Overview, nav("nonsense/path").destination)
    }

    @Test fun `an interface key opens its providers page`() {
        val n = nav("hardware/interface/printer")
        assertEquals(MainDestination.Hardware, n.destination)
        assertEquals(HardwareTab.Interfaces, n.hardwareTab)
        assertEquals(HardwareRef.Interface("printer"), n.hardwareTop)
    }

    @Test fun `interface ids with odd characters survive`() {
        assertEquals(HardwareRef.Interface("vendor.scanner/2"), nav(ShortcutTarget.interfaceKey("vendor.scanner/2")).hardwareTop)
    }

    @Test fun `plugins with the issues filter`() {
        val n = nav("hardware/plugins?filter=issues")
        assertEquals(MainDestination.Hardware, n.destination)
        assertEquals(HardwareTab.Plugins, n.hardwareTab)
        assertEquals(PluginFilter.Issues, n.pluginFilter)
        assertEquals(1, n.pluginFilterNonce)
        assertEquals(PluginFilter.All, nav("hardware/plugins").pluginFilter)
    }

    @Test fun `the same filter link twice changes the nonce so the list applies it again`() {
        val n = nav("hardware/plugins?filter=issues")
        ShortcutTarget.apply(n, "hardware/plugins?filter=issues")
        assertEquals(2, n.pluginFilterNonce)
    }

    @Test fun `interfaces list and a plugin page`() {
        assertEquals(HardwareTab.Interfaces, nav("hardware/interfaces").hardwareTab)
        assertEquals(HardwareRef.Plugin("sunmi.printer"), nav("hardware/plugin/sunmi.printer").hardwareTop)
    }

    @Test fun `access requests and tokens`() {
        val r = nav("access/requests")
        assertEquals(MainDestination.Access, r.destination)
        assertEquals(AccessTab.Requests, r.accessTab)
        assertEquals(RequestFilter.All, r.requestFilter)
        assertEquals(RequestFilter.NotShown, nav("access/requests?filter=not_shown").requestFilter)
        assertEquals(AccessTab.Tokens, nav("access/tokens").accessTab)
        assertEquals(AccessTab.Tokens, nav(ShortcutTarget.TOKENS).accessTab)
    }

    @Test fun `device setup with and without a row`() {
        assertEquals(Screen.Settings, nav("settings/device-setup").top)
        assertNull(nav("settings/device-setup").highlight)
        assertEquals(Screen.Settings, nav(ShortcutTarget.DEVICE_SETUP).top)
        val n = nav("settings/device-setup#KeyboardFilter")
        assertEquals(Screen.Settings, n.top)
        assertEquals(SetupRow.KeyboardFilter, n.highlight)
        assertNull(nav("settings/device-setup#Bogus").highlight)
    }

    @Test fun `connections and its server settings`() {
        assertEquals(MainDestination.Connections, nav("connections").destination)
        assertEquals(Screen.ServerSettings, nav("connections/server").top)
    }

    @Test fun `a link while another screen is open replaces it`() {
        val n = nav("settings/device-setup")
        ShortcutTarget.apply(n, "overview")
        assertEquals(null, n.top)
        assertEquals(MainDestination.Overview, n.destination)
    }

    @Test fun `keyOf is the inverse of apply for every NavTarget the Overview produces`() {
        val targets = listOf(
            NavTarget.Destination(MainDestination.Overview),
            NavTarget.Hardware(HardwareTab.Interfaces, HardwareRef.Interface("light")),
            NavTarget.Hardware(HardwareTab.Interfaces),
            NavTarget.Hardware(HardwareTab.Plugins, filter = PluginFilter.Issues),
            NavTarget.Hardware(HardwareTab.Plugins, HardwareRef.Plugin("p")),
            NavTarget.Access(AccessTab.Requests, RequestFilter.NotShown),
            NavTarget.Access(AccessTab.Tokens),
            NavTarget.DeviceSetup(SetupRow.Overlay),
            NavTarget.ServerSettings,
        )
        targets.forEach { t ->
            val viaKey = AppNavState().also { ShortcutTarget.apply(it, ShortcutTarget.keyOf(t)) }
            val direct = AppNavState().also { it.open(t) }
            assertEquals(t.toString(), direct.destination, viaKey.destination)
            assertEquals(t.toString(), direct.stack, viaKey.stack)
            assertEquals(t.toString(), direct.hardwareStack, viaKey.hardwareStack)
            assertEquals(t.toString(), direct.hardwareTab, viaKey.hardwareTab)
            assertEquals(t.toString(), direct.accessTab, viaKey.accessTab)
            assertEquals(t.toString(), direct.requestFilter, viaKey.requestFilter)
            assertEquals(t.toString(), direct.highlight, viaKey.highlight)
            assertEquals(t.toString(), direct.pluginFilter, viaKey.pluginFilter)
        }
    }
}
