package dev.duma.android.hal.client.routing

import dev.duma.android.hal.client.core.LocalCatalog
import dev.duma.android.hal.client.core.RoutingState
import kotlin.test.Test
import kotlin.test.assertEquals

class ProviderChangeDetectorTest {
    private val local = lcat(
        lplugin("own", shared = true, sourceId = "com.app/.S", interfaces = listOf(bind("printer", 100))),
        lplugin("app.printer", interfaces = listOf(bind("printer", 1))),
        contracts = mapOf("printer" to lcontract("printer", PRINTER_METHODS)),
    )

    private fun merged(remote: String?, cat: LocalCatalog = local): MergedCatalog {
        val st: RoutingState = if (remote == null) offline(cat) else online(remote, cat)
        return CatalogMerger.merge(remote, cat, st)
    }

    private fun remote(ownSource: String = "com.app/.S", usbEnabled: Boolean = true, ownEnabled: Boolean = true, ownBuild: Long? = null) = describe(
        listOf(hplugin("own", sourceId = ownSource, source = "app_embedded", build = ownBuild), hplugin("usb")),
        listOf(hiface("printer", PRINTER_METHODS, listOf(HP("own", priority = 100, enabled = ownEnabled, source = "app_embedded"), HP("usb", priority = 50, enabled = usbEnabled)))),
    )

    @Test
    fun `first catalog is only a baseline and an identical one changes nothing`() {
        val d = ProviderChangeDetector()
        assertEquals(emptyList(), d.update(merged(remote())))
        assertEquals(emptyList(), d.update(merged(remote())))
    }

    @Test
    fun `reports default provider switch including where it executes`() {
        val d = ProviderChangeDetector()
        d.update(merged(remote()))
        val changes = d.update(merged(remote(ownEnabled = false)))
        assertEquals(
            listOf(
                CatalogChange.DefaultProviderChanged("printer", "own", "usb", fromLocal = true, toLocal = false),
                CatalogChange.ProviderAvailabilityChanged("printer", "own", usable = false),
            ),
            changes,
        )
    }

    @Test
    fun `reports implementation change of a plugin`() {
        val d = ProviderChangeDetector()
        d.update(merged(remote("com.app/.S", ownBuild = 1)))
        val c = d.update(merged(remote("com.other/.S", ownBuild = 1)))
        val impl = c.filterIsInstance<CatalogChange.ImplementationChanged>().single()
        assertEquals("own", impl.pluginId)
        assertEquals("com.app/.S", impl.from.sourceId)
        assertEquals("com.other/.S", impl.to.sourceId)
        // the executing side of the default provider moved from local to remote
        assertEquals(
            CatalogChange.DefaultProviderChanged("printer", "own", "own", fromLocal = true, toLocal = false),
            c.filterIsInstance<CatalogChange.DefaultProviderChanged>().single(),
        )
        // generation change alone is an implementation change too
        val g = ProviderChangeDetector()
        g.update(merged(remote(ownBuild = 1)))
        assertEquals(1, g.update(merged(remote(ownBuild = 2))).filterIsInstance<CatalogChange.ImplementationChanged>().size)
    }

    @Test
    fun `reports mode switch availability and plugin disappearance`() {
        val d = ProviderChangeDetector()
        d.update(merged(remote()))
        val offlineChanges = d.update(merged(null))
        assertEquals(CatalogChange.ModeChanged(false), offlineChanges.first())
        // usb vanished with HAL; local providers now rule
        assertEquals(true, offlineChanges.contains(CatalogChange.PluginAvailabilityChanged("usb", false)))
        // the default stays "own" and it still runs here, so no default change is reported for it
        assertEquals(emptyList(), offlineChanges.filterIsInstance<CatalogChange.DefaultProviderChanged>())
        val back = d.update(merged(remote()))
        assertEquals(CatalogChange.ModeChanged(true), back.first())
        // local hardware availability changes the local plugin entry
        val d2 = ProviderChangeDetector()
        d2.update(merged(null))
        val off = lcat(
            lplugin("own", shared = true, sourceId = "com.app/.S", available = false, interfaces = listOf(bind("printer", 100))),
            lplugin("app.printer", interfaces = listOf(bind("printer", 1))),
            contracts = mapOf("printer" to lcontract("printer", PRINTER_METHODS)),
        )
        val c = d2.update(merged(null, off))
        assertEquals(true, c.contains(CatalogChange.PluginAvailabilityChanged("own", false)))
        assertEquals(true, c.contains(CatalogChange.DefaultProviderChanged("printer", "own", "app.printer", true, true)))
        d2.reset()
        assertEquals(emptyList(), d2.update(merged(null)))
    }
}
