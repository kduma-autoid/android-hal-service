package dev.duma.android.hal.service.plugin

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.contract.AidlPluginAdapter
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.EventBus
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.IHardwarePlugin
import dev.duma.android.hal.contract.IPluginContext
import dev.duma.android.hal.contract.IPluginEventCallback
import dev.duma.android.hal.contract.MethodDescriptor
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.PluginNotice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PluginNoticesTest {

    private class NoticePlugin(
        override val pluginId: String,
        override val version: Int = 1,
        private val onInitialize: (PluginContext) -> Unit = {},
    ) : HalPlugin {
        val contexts = mutableListOf<PluginContext>()

        override fun isSupported() = true
        override fun getCapabilities() = listOf(pluginId)
        override fun getDescriptor() = PluginDescriptor.withFlatLists(
            pluginId = pluginId, name = pluginId, version = version, capabilities = listOf(pluginId),
            methods = listOf(MethodDescriptor(name = "$pluginId.ping", description = "ping", requiredPermission = "test", exampleParameters = "{}", exampleOutput = "{}")),
        )
        override fun initialize(pluginContext: PluginContext) {
            contexts += pluginContext
            onInitialize(pluginContext)
        }
        override suspend fun execute(method: String, params: String) = CommandResult.Success("{}")
        override fun setEventCallback(callback: HalPluginEventCallback?) = Unit
    }

    private val warning = PluginNotice("keyboard", PluginNotice.Level.WARNING, "Keyboard mode", setupCodes = listOf("hidpos"))
    private val info = PluginNotice("info", PluginNotice.Level.INFO, "Info")

    private val appContext: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `current context sets and clears notices`() {
        val registry = PluginRegistry()
        val plugin = NoticePlugin("test.notices")
        registry.registerBuiltIn(plugin)
        registry.initializeAll(appContext, EventBus())

        plugin.contexts.single().setNotices(listOf(warning, info))
        assertEquals(listOf(warning, info), registry.noticesOf("test.notices"))

        plugin.contexts.single().setNotices(emptyList())
        assertEquals(emptyList<PluginNotice>(), registry.noticesOf("test.notices"))
    }

    @Test
    fun `notices set during initialize are kept and are independent of availability`() {
        val registry = PluginRegistry()
        val plugin = NoticePlugin("test.init") { ctx ->
            ctx.setPluginAvailable(false)
            ctx.setNotices(listOf(warning))
        }
        registry.registerBuiltIn(plugin)
        registry.initializeAll(appContext, EventBus())

        assertTrue("test.init" in registry.getUnavailablePluginIds())
        assertEquals(listOf(warning), registry.noticesOf("test.init"))
    }

    @Test
    fun `reinitialize drops notices and the old context cannot set them`() {
        val registry = PluginRegistry()
        val plugin = NoticePlugin("test.reinit")
        registry.registerBuiltIn(plugin)
        val bus = EventBus()
        registry.initializeAll(appContext, bus)
        plugin.contexts[0].setNotices(listOf(warning))

        registry.initializeAll(appContext, bus)
        assertEquals(emptyList<PluginNotice>(), registry.noticesOf("test.reinit"))

        plugin.contexts[0].setNotices(listOf(warning))
        assertEquals(emptyList<PluginNotice>(), registry.noticesOf("test.reinit"))

        plugin.contexts[1].setNotices(listOf(info))
        assertEquals(listOf(info), registry.noticesOf("test.reinit"))
    }

    @Test
    fun `displaced plugin's notices go, its context is refused, and the restored one starts clean`() {
        val registry = PluginRegistry()
        val builtIn = NoticePlugin("test.same")
        registry.registerBuiltIn(builtIn)
        registry.initializeAll(appContext, EventBus())
        builtIn.contexts.single().setNotices(listOf(warning))

        val external = NoticePlugin("test.same", version = 2)
        assertTrue(registry.registerExternal(external, "vendor.test"))
        assertEquals(emptyList<PluginNotice>(), registry.noticesOf("test.same"))

        builtIn.contexts.single().setNotices(listOf(warning))
        assertEquals(emptyList<PluginNotice>(), registry.noticesOf("test.same"))

        external.contexts.single().setNotices(listOf(info))
        assertEquals(listOf(info), registry.noticesOf("test.same"))

        registry.unregisterExternal(external)
        assertEquals(emptyList<PluginNotice>(), registry.noticesOf("test.same"))
        external.contexts.single().setNotices(listOf(info))
        assertEquals(emptyList<PluginNotice>(), registry.noticesOf("test.same"))

        // Restored and re-initialized: only its new context counts.
        builtIn.contexts.last().setNotices(listOf(warning))
        assertEquals(listOf(warning), registry.noticesOf("test.same"))
    }

    @Test
    fun `disconnectAll clears notices`() {
        val registry = PluginRegistry()
        val plugin = NoticePlugin("test.disconnect")
        registry.registerBuiltIn(plugin)
        registry.initializeAll(appContext, EventBus())
        plugin.contexts.single().setNotices(listOf(warning))

        registry.disconnectAll(appContext)
        assertEquals(emptyList<PluginNotice>(), registry.noticesOf("test.disconnect"))
        plugin.contexts.single().setNotices(listOf(warning))
        assertEquals(emptyList<PluginNotice>(), registry.noticesOf("test.disconnect"))
    }

    /** A bundle plugin publishing over Binder: IPluginContext.setNoticesJson reaches the registry. */
    @Test
    fun `bundle plugin notices arrive through the AIDL context`() {
        val remote = object : IHardwarePlugin.Stub() {
            var context: IPluginContext? = null
            override fun getPluginId() = "test.bundle"
            override fun getVersion() = 1
            override fun isSupported() = true
            override fun getCapabilities() = listOf("test.bundle")
            override fun execute(method: String, jsonParams: String) = CommandResult.Success("{}")
            override fun getDescriptorJson() =
                """{"pluginId":"test.bundle","name":"b","version":1,"capabilities":["test.bundle"],""" +
                    """"groups":[{"methods":[{"name":"test.bundle.ping","description":"","requiredPermission":"t","exampleParameters":"{}","exampleOutput":"{}"}]}]}"""
            override fun registerEventCallback(callback: IPluginEventCallback) = Unit
            override fun unregisterEventCallback(callback: IPluginEventCallback) = Unit
            override fun initialize(context: IPluginContext) { this.context = context }
            override fun getSettingsJson() = "[]"
            override fun onSettingChanged(key: String, value: Boolean) = Unit
            override fun getKeyboardFilterRulesJson() = "[]"
            override fun getSetupCodesJson() = "[]"
            override fun getMetadataJson(): String? = null
            override fun getContractVersion() = 0
            override fun releaseForHandover(timeoutMs: Long): Int = 0
            override fun executePayload(method: String, params: dev.duma.android.hal.client.contract.HalPayload?): dev.duma.android.hal.client.contract.HalResponse =
                throw UnsupportedOperationException("contract 0 bundle has no executePayload")
        }
        val registry = PluginRegistry()
        registry.initializeAll(appContext, EventBus())
        assertTrue(registry.registerExternal(AidlPluginAdapter(remote), "vendor.bundle"))

        remote.context!!.setNoticesJson(
            """[{"id":"keyboard","level":"WARNING","title":"Keyboard mode","setupCodes":["hidpos"]}]""",
        )
        assertEquals(listOf(warning), registry.noticesOf("test.bundle"))
    }
}
