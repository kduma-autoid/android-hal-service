package dev.duma.android.hal.service.plugin

import android.app.Application
import android.content.ComponentName
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.ServiceInfo
import android.os.Bundle
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.client.embedded.HalEmbeddedPlugins
import dev.duma.android.hal.client.embedded.PluginExposure
import dev.duma.android.hal.client.provider.HostedPluginInstance
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.EventBus
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.MethodDescriptor
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.PluginServiceWrapper
import dev.duma.android.hal.routing.PluginSource
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * An app's SHARED embedded plugin as HAL sees it: a provider service with `plugin.source=app_embedded`
 * whose binder is the hosted wrapper. The registry must list it as APP_EMBEDDED, inspect it without
 * initializing the plugin, and execute through it once it wins.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppEmbeddedProviderSmokeTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val registry = PluginRegistry()
    private val component = ComponentName(app.packageName, "dev.duma.android.hal.client.provider.HalPluginSlot0")

    private class SharedPlugin : HalPlugin {
        var initCount = 0
        override val pluginId = "app.shared"
        override val version = 3
        override fun isSupported() = true
        override fun getCapabilities() = listOf(pluginId)
        override fun getDescriptor() = PluginDescriptor.withFlatLists(
            pluginId = pluginId, name = pluginId, version = version, capabilities = getCapabilities(),
            methods = listOf(MethodDescriptor("app.shared.ping", "ping", pluginId, exampleParameters = "{}", exampleOutput = "{}"))
        )
        override fun initialize(pluginContext: PluginContext) { initCount++ }
        override suspend fun execute(method: String, params: String) = CommandResult.Success("""{"pong":true}""")
        override fun setEventCallback(callback: HalPluginEventCallback?) {}
    }

    @After
    fun tearDown() {
        registry.disconnectAll(app)
    }

    @Test
    fun `registry lists the hosted provider as APP_EMBEDDED, inspects without initializing and executes through it`() {
        val plugin = SharedPlugin()
        HalEmbeddedPlugins.install(app) { register(factory = { plugin }, exposure = PluginExposure.SHARED) }
        val access = HalEmbeddedPlugins.hostedAccess!!

        val pm = shadowOf(app.packageManager)
        pm.addOrUpdateService(ServiceInfo().apply {
            packageName = component.packageName
            name = component.className
            exported = true
            metaData = Bundle().apply {
                putString("plugin.id", "app.shared")
                putString("plugin.source", "app_embedded")
                putInt("plugin.version", 3)
            }
            applicationInfo = ApplicationInfo().apply { packageName = component.packageName }
        })
        pm.addIntentFilterForService(component, IntentFilter("dev.duma.android.hal.HARDWARE_PLUGIN"))
        shadowOf(app).setComponentNameAndServiceForBindService(
            component, PluginServiceWrapper(HostedPluginInstance(access, "app.shared"), app)
        )

        registry.discoverExternal(app)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(PluginSource.APP_EMBEDDED, registry.getPluginInfo("app.shared")?.source)
        assertEquals(3, registry.getPlugin("app.shared")?.version)
        assertEquals("inspection must not initialize the plugin", 0, plugin.initCount)

        registry.initializeAll(app, EventBus())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, plugin.initCount)

        val result = runBlocking { registry.executeOnPlugin("app.shared.ping", "{}") }
        assertNotNull(result)
        assertTrue(result.toString(), result is CommandResult.Success)
        assertEquals("""{"pong":true}""", (result as CommandResult.Success).body)
    }
}
