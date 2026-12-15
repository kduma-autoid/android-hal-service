package dev.duma.android.hal.client.routing

import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.Route
import dev.duma.android.hal.client.core.RoutingState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CatalogMergerTest {
    private val contract = lcontract("printer", PRINTER_METHODS)
    private val appPrinter = lplugin("app.printer", interfaces = listOf(bind("printer", 1)))

    private fun parse(m: MergedCatalog) = Json.parseToJsonElement(m.json).jsonObject
    private fun JsonObject.plugins() = this["plugins"]!!.jsonArray.map { it.jsonObject }
    private fun JsonObject.iface(id: String) = this["interfaces"]!!.jsonArray.map { it.jsonObject }.firstOrNull { it["interfaceId"]!!.jsonPrimitive.content == id }
    private fun JsonObject.providers(id: String) = iface(id)!!["providers"]!!.jsonArray.map { it.jsonObject }
    private fun JsonObject.str(k: String) = this[k]?.jsonPrimitive?.content

    private fun usbRemote(usbEnabled: Boolean = true) = describe(
        listOf(hplugin("usb", provides = listOf("printer"), build = 7)),
        listOf(hiface("printer", PRINTER_METHODS, listOf(HP("usb", priority = 50, isDefault = usbEnabled, enabled = usbEnabled)))),
    )

    @Test
    fun `offline catalog is the local one`() {
        val local = lcat(
            lplugin("own", shared = true, sourceId = "com.app/.S0", build = 4, interfaces = listOf(bind("printer", 100)), events = listOf("own.ev")),
            appPrinter,
            lplugin("gone", available = false, interfaces = listOf(bind("printer", 500))),
            contracts = mapOf("printer" to contract),
        )
        val m = CatalogMerger.merge(null, local, offline(local))
        val root = parse(m)
        assertEquals("offline", root.str("mode"))
        assertEquals(emptyList(), m.conflicts)
        assertEquals(listOf("own", "app.printer", "gone"), root.plugins().map { it.str("pluginId") })
        val own = root.plugins().first()
        assertEquals("app_embedded", own["implementation"]!!.jsonObject.str("source"))
        assertEquals("com.app/.S0", own["implementation"]!!.jsonObject.str("sourceId"))
        assertEquals("com.app", own["implementation"]!!.jsonObject.str("packageName"))
        assertEquals(true, own["local"]!!.jsonPrimitive.boolean)
        assertEquals(false, root.plugins().last()["available"]!!.jsonPrimitive.boolean)
        // unavailable provider is hidden like HAL hides it; default = best usable local
        val providers = root.providers("printer")
        assertEquals(listOf("own", "app.printer"), providers.map { it.str("pluginId") })
        assertEquals(listOf(true, false), providers.map { it["isDefault"]!!.jsonPrimitive.boolean })
        assertEquals("interface", root.iface("printer")!!.str("kind"))
    }

    @Test
    fun `offline with a not authorized connection still yields the local catalog even when a stale describe is passed`() {
        val local = lcat(appPrinter, contracts = mapOf("printer" to contract))
        val m = CatalogMerger.merge(usbRemote(), local, RoutingState(ConnectionState.CONNECTED, dev.duma.android.hal.client.core.AuthState.UNAUTHENTICATED, null, local))
        val root = parse(m)
        assertEquals("offline", root.str("mode"))
        assertEquals(listOf("app.printer"), root.plugins().map { it.str("pluginId") })
    }

    @Test
    fun `online merge keeps HAL entries and appends app-only providers after the standard ones`() {
        val shared = lplugin("own", shared = true, sourceId = "com.app/.S0", interfaces = listOf(bind("printer", 100))) // HAL lists none of it
        val local = lcat(appPrinter, shared, contracts = mapOf("printer" to contract))
        val remote = usbRemote()
        val m = CatalogMerger.merge(remote, local, online(remote, local))
        val root = parse(m)
        assertEquals("online", root.str("mode"))
        // one entry per pluginId: HAL's usb as sent, the private plugin added, the unlisted shared one not advertised
        assertEquals(listOf("usb", "app.printer"), root.plugins().map { it.str("pluginId") })
        val usb = root.plugins().first()
        assertEquals("built_in", usb["implementation"]!!.jsonObject.str("source"))
        assertNull(usb["local"])
        val priv = root.plugins().last()
        assertEquals("app_embedded", priv["implementation"]!!.jsonObject.str("source"))
        assertEquals(true, priv["local"]!!.jsonPrimitive.boolean)
        assertEquals(listOf("printer"), priv["providesInterfaces"]!!.jsonArray.map { it.jsonPrimitive.content })
        // one interface, HAL's contract, providers: HAL first then app-only
        assertEquals(1, root["interfaces"]!!.jsonArray.size)
        val providers = root.providers("printer")
        assertEquals(listOf("usb", "app.printer"), providers.map { it.str("pluginId") })
        assertEquals(listOf(true, false), providers.map { it["isDefault"]!!.jsonPrimitive.boolean })
        assertEquals("app_embedded", providers[1].str("source"))
        assertEquals(true, providers[1]["local"]!!.jsonPrimitive.boolean)
        assertNull(providers[0]["local"])
    }

    @Test
    fun `isDefault always names the provider the router reaches`() {
        val router = HybridRouter()
        val ownSource = "com.app/.S0"
        val local = lcat(
            appPrinter,
            lplugin("own", shared = true, sourceId = ownSource, interfaces = listOf(bind("printer", 100))),
            contracts = mapOf("printer" to contract),
        )
        fun remote(usbEnabled: Boolean, ownEnabled: Boolean, ownSid: String) = describe(
            listOf(hplugin("usb"), hplugin("own", sourceId = ownSid, source = "app_embedded")),
            listOf(hiface("printer", PRINTER_METHODS, listOf(
                HP("own", priority = 100, enabled = ownEnabled, source = "app_embedded"),
                HP("usb", priority = 50, enabled = usbEnabled),
            ))),
        )
        for (usb in listOf(true, false)) for (own in listOf(true, false)) for (sid in listOf(ownSource, "com.other/.S")) {
            val r = remote(usb, own, sid)
            val st = online(r, local)
            val root = parse(CatalogMerger.merge(r, local, st))
            val def = root.providers("printer").single { it["isDefault"]!!.jsonPrimitive.boolean }.str("pluginId")!!
            val route = router.route("printer.print", st)
            val local = root.providers("printer").single { it.str("pluginId") == def }["local"]?.jsonPrimitive?.boolean == true
            val expected = if (local) Route.Local(def) else Route.Remote
            assertEquals(expected, route, "usb=$usb own=$own sid=$sid default=$def")
        }
        // all HAL providers disabled: the app-only provider is the default and runs locally
        val r = remote(usbEnabled = false, ownEnabled = false, ownSid = ownSource)
        val root = parse(CatalogMerger.merge(r, local, online(r, local)))
        assertEquals("app.printer", root.providers("printer").single { it["isDefault"]!!.jsonPrimitive.boolean }.str("pluginId"))
    }

    @Test
    fun `plugin whose active implementation is our component is flagged local`() {
        val local = lcat(lplugin("own", shared = true, sourceId = "com.app/.S0", interfaces = listOf(bind("printer", 100))), contracts = mapOf("printer" to contract))
        val remote = describe(
            listOf(hplugin("own", sourceId = "com.app/.S0", source = "app_embedded", provides = listOf("printer"))),
            listOf(hiface("printer", PRINTER_METHODS, listOf(HP("own", isDefault = true, source = "app_embedded")))),
        )
        val root = parse(CatalogMerger.merge(remote, local, online(remote, local)))
        assertEquals(true, root.plugins().single()["local"]!!.jsonPrimitive.boolean)
        assertEquals(true, root.providers("printer").single()["local"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun `HAL wins for a pluginId it knows, no duplicate entries`() {
        val local = lcat(lplugin("usb", interfaces = listOf(bind("printer", 999))), contracts = mapOf("printer" to contract))
        val remote = usbRemote()
        val root = parse(CatalogMerger.merge(remote, local, online(remote, local)))
        assertEquals(listOf("usb"), root.plugins().map { it.str("pluginId") })
        assertEquals(listOf("usb"), root.providers("printer").map { it.str("pluginId") })
    }

    @Test
    fun `incompatible contract versions are reported and not advertised`() {
        val local = lcat(appPrinter, contracts = mapOf("printer" to lcontract("printer", PRINTER_METHODS, version = 2)))
        val remote = usbRemote()
        val m = CatalogMerger.merge(remote, local, online(remote, local))
        assertEquals(listOf(CatalogConflict("printer", 1, 2, "contract_version_mismatch")), m.conflicts)
        val root = parse(m)
        assertNull(root.iface("printer"))
        assertEquals(1, root["conflicts"]!!.jsonArray.size)
        assertEquals("printer", root["conflicts"]!!.jsonArray[0].jsonObject.str("interfaceId"))
        // provider plugin entries no longer claim the interface
        val usb = root.plugins().first { it.str("pluginId") == "usb" }
        assertNull(usb["providesInterfaces"])
        assertNull(root.plugins().first { it.str("pluginId") == "app.printer" }["providesInterfaces"])
    }

    @Test
    fun `same version but different method set is a conflict too`() {
        val local = lcat(appPrinter, contracts = mapOf("printer" to lcontract("printer", listOf("printer.print"))))
        val remote = usbRemote()
        val m = CatalogMerger.merge(remote, local, online(remote, local))
        assertEquals("contract_method_set_mismatch", m.conflicts.single().reason)
    }

    @Test
    fun `an incompatible shared-only contract is not a conflict because HAL is authoritative`() {
        val local = lcat(lplugin("own", shared = true, sourceId = "x/.y", interfaces = listOf(bind("printer"))), contracts = mapOf("printer" to lcontract("printer", PRINTER_METHODS, version = 9)))
        val remote = usbRemote()
        val m = CatalogMerger.merge(remote, local, online(remote, local))
        assertEquals(emptyList(), m.conflicts)
        assertEquals(1, parse(m).providers("printer").size)
    }

    @Test
    fun `interface only a private plugin knows is advertised`() {
        val local = lcat(lplugin("app.led", interfaces = listOf(bind("led"))), contracts = mapOf("led" to lcontract("led", listOf("led.on"), events = listOf("led.changed"))))
        val remote = usbRemote()
        val root = parse(CatalogMerger.merge(remote, local, online(remote, local)))
        assertEquals(listOf("led.on"), root.iface("led")!!["methods"]!!.jsonArray.map { it.jsonObject.str("name") })
        assertEquals(listOf("app.led"), root.providers("led").map { it.str("pluginId") })
        assertTrue(root.providers("led").single()["isDefault"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun `merge is deterministic and output parses as a remote catalog`() {
        val local = lcat(appPrinter, contracts = mapOf("printer" to contract))
        val remote = usbRemote()
        val a = CatalogMerger.merge(remote, local, online(remote, local))
        val b = CatalogMerger.merge(remote, local, online(remote, local))
        assertEquals(a, b)
        val c = RemoteCatalog.parse(a.json)!!
        assertEquals(listOf("usb", "app.printer"), c.plugins.map { it.pluginId })
        assertEquals("usb", c.interfaceById("printer")!!.providers.first { it.isDefault }.pluginId)
    }

    // HAL's interface methods are filtered by token permissions / super / experimental gating.
    private fun filteredRemote(visible: List<String>) = describe(
        listOf(hplugin("usb", provides = listOf("printer"))),
        listOf(hiface("printer", visible, listOf(HP("usb", priority = 50, isDefault = true)))),
    )

    @Test
    fun `restricted token view with fewer methods is compatible and routes to the private provider`() {
        val local = lcat(appPrinter, contracts = mapOf("printer" to contract))
        val remote = filteredRemote(listOf("printer.print")) // printer.cut hidden from this token
        val st = online(remote, local)
        val m = CatalogMerger.merge(remote, local, st)
        assertEquals(emptyList(), m.conflicts)
        val root = parse(m)
        assertEquals(listOf("printer.print", "printer.cut"), root.iface("printer")!!["methods"]!!.jsonArray.map { it.jsonObject.str("name") })
        assertEquals(listOf("usb", "app.printer"), root.providers("printer").map { it.str("pluginId") })
        assertEquals(listOf("printer"), root.plugins().first { it.str("pluginId") == "app.printer" }["providesInterfaces"]!!.jsonArray.map { it.jsonPrimitive.content })
        // method HAL hid still resolves as an interface method of the local provider
        assertEquals(Route.Local("app.printer"), HybridRouter().route("printer.cut@app.printer", st))
    }

    @Test
    fun `method hidden by superRequired gating still routes as interface method`() {
        val local = lcat(appPrinter, contracts = mapOf("printer" to contract))
        val remote = describe(
            listOf(hplugin("usb")),
            listOf(hiface("printer", listOf("printer.print"), listOf(HP("usb", enabled = false)))),
        )
        val st = online(remote, local)
        assertEquals(emptyList(), CatalogMerger.merge(remote, local, st).conflicts)
        // printer.cut (hidden by HAL) is an interface method: usb disabled -> app-only provider serves it locally
        assertEquals(Route.Local("app.printer"), HybridRouter().route("printer.cut", st))
    }

    @Test
    fun `remote method unknown to the local contract is still a conflict, and so is a version mismatch`() {
        val local = lcat(appPrinter, contracts = mapOf("printer" to lcontract("printer", listOf("printer.print"))))
        val remote = filteredRemote(PRINTER_METHODS)
        assertEquals("contract_method_set_mismatch", CatalogMerger.merge(remote, local, online(remote, local)).conflicts.single().reason)
        val v2 = lcat(appPrinter, contracts = mapOf("printer" to lcontract("printer", PRINTER_METHODS, version = 2)))
        assertEquals("contract_version_mismatch", CatalogMerger.merge(remote, v2, online(remote, v2)).conflicts.single().reason)
    }
}
