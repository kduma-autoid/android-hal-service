package dev.duma.android.hal.contract

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PluginMetadataTest {

    @Test
    fun `matches the documented wire format`() {
        val meta = PluginMetadata("sunmi.printerx.printer", 1, PluginBuildInfo(20, "0.0.17"))
        assertEquals(
            """{"pluginId":"sunmi.printerx.printer","version":1,"build":{"versionCode":20,"versionName":"0.0.17"}}""",
            meta.toJson(),
        )
    }

    @Test
    fun `round trip keeps artifact and absent build`() {
        val full = PluginMetadata("a.b", 2, PluginBuildInfo(5, "1.0", "plugin-x"))
        assertEquals(full, PluginMetadata.fromJson(full.toJson()))
        val bare = PluginMetadata("a.b", 2)
        assertEquals("""{"pluginId":"a.b","version":2}""", bare.toJson())
        assertEquals(bare, PluginMetadata.fromJson(bare.toJson()))
    }

    @Test
    fun `unknown keys are ignored`() {
        val parsed = PluginMetadata.fromJson(
            """{"pluginId":"a.b","version":1,"future":true,"build":{"versionCode":7,"extra":"x"}}""",
        )
        assertEquals(PluginMetadata("a.b", 1, PluginBuildInfo(7)), parsed)
    }

    @Test
    fun `malformed input yields null`() {
        assertNull(PluginMetadata.fromJson(null))
        assertNull(PluginMetadata.fromJson(""))
        assertNull(PluginMetadata.fromJson("not json"))
        assertNull(PluginMetadata.fromJson("""{"pluginId":"a.b"}"""))
        assertNull(PluginMetadata.fromJson("""{"pluginId":"a.b","version":"x"}"""))
    }
}
