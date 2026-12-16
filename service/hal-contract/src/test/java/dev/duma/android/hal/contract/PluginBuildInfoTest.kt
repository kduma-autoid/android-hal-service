package dev.duma.android.hal.contract

import dev.duma.android.hal.contract.buildinfo.malformed.Probe as MalformedProbe
import dev.duma.android.hal.contract.buildinfo.none.Probe as NoneProbe
import dev.duma.android.hal.contract.buildinfo.ok.OkPlugin
import dev.duma.android.hal.contract.buildinfo.ok.Probe as OkProbe
import dev.duma.android.hal.contract.buildinfo.ok.deep.Probe as DeepProbe
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

class PluginBuildInfoTest {

    private val expected = PluginBuildInfo(20, "0.0.17", "plugin-fake")

    @Test
    fun `finds HalBuildInfo in the class own package`() {
        assertEquals(expected, PluginBuildInfo.lookup(OkProbe::class.java))
    }

    @Test
    fun `walks up from a sub package`() {
        assertEquals(expected, PluginBuildInfo.lookup(DeepProbe::class.java))
    }

    @Test
    fun `no HalBuildInfo on the way up is a miss`() {
        assertNull(PluginBuildInfo.lookup(NoneProbe::class.java))
        assertNull(PluginBuildInfo.lookup(String::class.java))
        assertNull(PluginBuildInfo.lookup(Int::class.javaPrimitiveType!!))
    }

    @Test
    fun `mistyped fields never throw and read as no build info`() {
        assertNull(PluginBuildInfo.lookup(MalformedProbe::class.java))
    }

    @Test
    fun `answers are cached`() {
        val first = PluginBuildInfo.lookup(OkProbe::class.java)
        assertNotNull(first)
        assertSame(first, PluginBuildInfo.lookup(OkProbe::class.java))
    }

    @Test
    fun `HalPlugin default buildInfo uses the implementing class`() {
        assertEquals(expected, OkPlugin().buildInfo)
    }
}
