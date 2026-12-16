package dev.duma.android.hal.client.provider

import dev.duma.android.hal.contract.PluginBuildInfo
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProviderManifestGeneratorTest {

    @Test
    fun `generates the exact service element`() {
        val xml = ProviderManifestGenerator.generate(
            listOf(ProviderPluginDeclaration("demo.alpha", "Demo <Alpha> & co", 2, PluginBuildInfo(20, "0.0.17", "x"))),
            indent = "    ",
        )
        assertEquals(
            """
            |    <service
            |        android:name="dev.duma.android.hal.client.provider.HalPluginSlot0"
            |        android:exported="true">
            |        <intent-filter>
            |            <action android:name="dev.duma.android.hal.HARDWARE_PLUGIN" />
            |        </intent-filter>
            |        <meta-data android:name="plugin.id" android:value="demo.alpha" />
            |        <meta-data android:name="plugin.source" android:value="app_embedded" />
            |        <meta-data android:name="plugin.version" android:value="2" />
            |        <meta-data android:name="plugin.build.versionCode" android:value="20" />
            |        <meta-data android:name="plugin.build.versionName" android:value="0.0.17" />
            |        <meta-data android:name="plugin.label" android:value="Demo &lt;Alpha&gt; &amp; co" />
            |    </service>
            |
            """.trimMargin(),
            xml,
        )
    }

    @Test
    fun `optional fields are omitted and slots follow input order`() {
        val xml = ProviderManifestGenerator.generate(listOf(ProviderPluginDeclaration("a"), ProviderPluginDeclaration("b", label = " ")))
        assertTrue("HalPluginSlot0\"" in xml && "HalPluginSlot1\"" in xml)
        assertFalse("plugin.label" in xml)
        assertFalse("plugin.build" in xml)
        assertEquals(listOf(0 to "a", 1 to "b"), ProviderManifestGenerator.assign(listOf(ProviderPluginDeclaration("a"), ProviderPluginDeclaration("b"))).map { it.slot to it.plugin.pluginId })
    }

    @Test
    fun `sixteen fit and seventeen do not`() {
        val sixteen = (0 until 16).map { ProviderPluginDeclaration("p$it") }
        assertEquals(16, ProviderManifestGenerator.generate(sixteen).split("<service").size - 1)
        assertTrue("HalPluginSlot15\"" in ProviderManifestGenerator.generate(sixteen))
        assertFailsWith<IllegalArgumentException> { ProviderManifestGenerator.generate(sixteen + ProviderPluginDeclaration("p16")) }
    }

    @Test
    fun `blank and duplicate ids are rejected and empty input is empty output`() {
        assertFailsWith<IllegalArgumentException> { ProviderManifestGenerator.generate(listOf(ProviderPluginDeclaration(" "))) }
        assertFailsWith<IllegalArgumentException> { ProviderManifestGenerator.generate(listOf(ProviderPluginDeclaration("a"), ProviderPluginDeclaration("a"))) }
        assertEquals("", ProviderManifestGenerator.generate(emptyList()))
    }

    @Test
    fun `slot class names exist for every slot`() {
        for (i in 0 until 16) {
            assertEquals("dev.duma.android.hal.client.provider.HalPluginSlot$i", ProviderManifestGenerator.slotClassName(i))
            Class.forName(ProviderManifestGenerator.slotClassName(i))
        }
        assertFailsWith<IllegalArgumentException> { ProviderManifestGenerator.slotClassName(16) }
    }

    @Test
    fun `values aapt2 would reinterpret are escaped`() {
        fun valueOf(label: String): String {
            val xml = ProviderManifestGenerator.generate(listOf(ProviderPluginDeclaration("a", label)))
            return Regex("plugin.label\" android:value=\"([^\"]*)\"").find(xml)!!.groupValues[1]
        }
        assertEquals("\\@string/x", valueOf("@string/x"))
        assertEquals("\\?attr/x", valueOf("?attr/x"))
        assertEquals("\\#fff", valueOf("#fff"))
        assertEquals("a\\\\b", valueOf("a\\b"))
        assertEquals("\\\\\\\\x", valueOf("\\\\x")) // backslashes doubled, no leading-char prefix
        assertEquals("mid@dle#x?y", valueOf("mid@dle#x?y")) // only a leading character matters
        assertEquals("plain", valueOf("plain"))
        val withName = ProviderManifestGenerator.generate(listOf(ProviderPluginDeclaration("a", build = dev.duma.android.hal.contract.PluginBuildInfo(1, "#v"))))
        assertTrue("android:value=\"\\#v\"" in withName)
    }
}
