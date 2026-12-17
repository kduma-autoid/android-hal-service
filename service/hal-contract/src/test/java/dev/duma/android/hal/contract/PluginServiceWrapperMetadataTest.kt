package dev.duma.android.hal.contract

import dev.duma.android.hal.contract.buildinfo.ok.OkPlugin
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Robolectric: the wrapper creates a main-looper Handler and a Binder stub. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PluginServiceWrapperMetadataTest {

    @Test
    fun `wrapper reports metadata including build info`() {
        val wrapper = PluginServiceWrapper(OkPlugin())
        assertEquals(
            PluginMetadata("fake.plugin", 3, PluginBuildInfo(20, "0.0.17", "plugin-fake")),
            PluginMetadata.fromJson(wrapper.metadataJson),
        )
    }

    @Test
    fun `wrapper reports the current contract version`() {
        assertEquals(PluginContract.CONTRACT_VERSION, PluginServiceWrapper(OkPlugin()).contractVersion)
        assertEquals(4, PluginContract.CONTRACT_VERSION)
    }

    @Test
    fun `plugin without build info yields metadata without build`() {
        val plugin = object : HalPlugin by OkPlugin() {
            override val buildInfo: PluginBuildInfo? = null
        }
        assertNull(PluginMetadata.fromJson(PluginServiceWrapper(plugin).metadataJson)?.build)
    }
}
