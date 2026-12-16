package dev.duma.android.hal.client.routing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class RemoteCatalogTest {
    @Test
    fun `parses plugins interfaces providers and implementation`() {
        val json = describe(
            listOf(hplugin("sunmi.printerx", sourceId = "com.app/.S0", source = "app_embedded", build = 21, events = listOf("sunmi.printerx.done"), provides = listOf("printer"))),
            listOf(hiface("printer", PRINTER_METHODS, listOf(HP("sunmi.printerx", isDefault = true, priority = 100, features = listOf("cut")), HP("usb", enabled = false)), version = 3, features = mapOf("cut" to listOf("printer.cut")))),
        )
        val c = assertNotNull(RemoteCatalog.parse(json))
        val p = assertNotNull(c.plugin("sunmi.printerx"))
        assertEquals("com.app/.S0", p.implementation?.sourceId)
        assertEquals(21L, p.implementation?.buildVersionCode)
        assertEquals(dev.duma.android.hal.routing.PluginSource.APP_EMBEDDED, p.implementation?.source)
        assertEquals(listOf("sunmi.printerx.run"), p.methods)
        assertEquals(listOf("sunmi.printerx.done"), p.events)
        assertEquals(listOf("printer"), p.providesInterfaces)
        val i = assertNotNull(c.interfaceById("printer"))
        assertEquals(3, i.version)
        assertEquals(listOf("sunmi.printerx", "usb"), i.providers.map { it.pluginId })
        assertEquals(true, i.providers[0].isDefault)
        assertEquals(false, i.providers[1].enabled)
        assertEquals(listOf("cut"), i.providers[0].features)
        assertEquals(setOf("cut"), c.interfaceById("printer")!!.features.keys)
        assertEquals("printer", c.interfaceOf("printer.cut"))
        assertEquals("sunmi.printerx", c.nativeOwner("sunmi.printerx.anything")?.pluginId)
    }

    @Test
    fun `accepts the flat methods form of the spec and ignores unknown fields`() {
        val json = """{"plugins":[{"pluginId":"a","version":2,"capabilities":["a"],"future":{"x":1},
            "methods":[{"name":"a.one","permission":"a"}],"events":[{"name":"a.ev"}]}],"interfaces":[],"newTop":true}"""
        val p = RemoteCatalog.parse(json)!!.plugin("a")!!
        assertEquals(listOf("a.one"), p.methods)
        assertEquals(listOf("a.ev"), p.events)
        assertNull(p.implementation) // legacy HAL: not ours
    }

    @Test
    fun `tolerates garbage`() {
        assertNull(RemoteCatalog.parse(null))
        assertNull(RemoteCatalog.parse(""))
        assertNull(RemoteCatalog.parse("[1]"))
        assertNull(RemoteCatalog.parse("{broken"))
        val c = RemoteCatalog.parse("""{"plugins":[1,{"name":"no id"},{"pluginId":"ok","version":"x","capabilities":"nope"}],"interfaces":[{"providers":3}]}""")!!
        assertEquals(listOf("ok"), c.plugins.map { it.pluginId })
        assertEquals(0, c.plugins[0].version)
        assertEquals(emptyList(), c.interfaces)
    }

    @Test
    fun `native owner uses the longest whole-segment capability`() {
        val c = RemoteCatalog.parse(describe(listOf(hplugin("a", capability = "a"), hplugin("a.b", capability = "a.b"))))!!
        assertEquals("a.b", c.nativeOwner("a.b.c")?.pluginId)
        assertEquals("a", c.nativeOwner("a.x")?.pluginId)
        assertNull(c.nativeOwner("ab.c"))
        assertNull(c.nativeOwner("a"))
    }

    @Test
    fun `method and event sets merge the flat and grouped forms like the lists`() {
        val json = """{"plugins":[{"pluginId":"a","version":1,"capabilities":["a"],
            "methods":[{"name":"a.flat"}],"events":[{"name":"a.flatEv"}],
            "groups":[{"methods":[{"name":"a.grouped"},{"name":"a.flat"}],"events":[{"name":"a.groupedEv"}]},{"methods":[{"name":"a.second"}]}]}],
            "interfaces":[{"interfaceId":"i","version":1,"methods":[{"name":"i.m"}],"events":[{"name":"i.e"}],"providers":[]}]}"""
        val c = RemoteCatalog.parse(json)!!
        val p = c.plugin("a")!!
        assertEquals(setOf("a.flat", "a.grouped", "a.second"), p.methodSet)
        assertEquals(p.methods.toSet(), p.methodSet)
        assertEquals(setOf("a.flatEv", "a.groupedEv"), p.eventSet)
        val i = c.interfaceById("i")!!
        assertEquals(setOf("i.m"), i.methodSet)
        assertEquals(setOf("i.e"), i.eventSet)
        // ownership by capability prefix does not make an undeclared name a member
        assertEquals("a", c.nativeOwner("a.typo")?.pluginId)
        assertEquals(false, "a.typo" in c.nativeOwner("a.typo")!!.methodSet)
    }
}
