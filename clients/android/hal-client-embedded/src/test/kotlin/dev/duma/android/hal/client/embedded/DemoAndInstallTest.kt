package dev.duma.android.hal.client.embedded

import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.client.core.HalRuntimeRegistry
import dev.duma.android.hal.plugins.generic.demo.DemoAlphaPlugin
import dev.duma.android.hal.plugins.generic.demo.DemoBetaPlugin
import dev.duma.android.hal.plugins.generic.demo.DemoInterface
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DemoAndInstallTest {

    @Before @After
    fun reset() = HalEmbeddedPlugins.resetForTesting()

    private fun installDemo(): EmbeddedPluginHost = HalEmbeddedPlugins.install(app()) {
        register(factory = { DemoInterface() })
        register(factory = { DemoAlphaPlugin() }, exposure = PluginExposure.SHARED)
        register(factory = { DemoBetaPlugin() })
    }

    @Test
    fun `install registers the host as the local runtime and is idempotent`() {
        assertNull(HalRuntimeRegistry.localRuntime)
        val h = installDemo()
        assertSame(h, HalRuntimeRegistry.localRuntime)
        assertSame(h, HalEmbeddedPlugins.host)
        assertSame(h, HalEmbeddedPlugins.hostedAccess)
        // Same call site -> same signature -> same host.
        assertSame(h, installDemo())
        // Different registrations: still the first host (and a log line).
        val other = HalEmbeddedPlugins.install(app(), EmbeddedPluginsConfig.builder().register(PluginFactory { DemoBetaPlugin() }).build())
        assertSame(h, other)
        assertEquals(3, h.catalog.value.plugins.size)
    }

    @Test
    fun `java style config builder`() {
        val h = HalEmbeddedPlugins.install(
            app(),
            EmbeddedPluginsConfig.builder()
                .register(PluginFactory { DemoInterface() })
                .register(PluginFactory { DemoAlphaPlugin() }, PluginExposure.SHARED)
                .build(),
        )
        assertEquals(setOf("demo.alpha"), h.sharedPluginIds)
        assertEquals(PluginExposure.PRIVATE, PluginExposure.entries.first())
    }

    @Test
    fun `demo echo end to end with priority, selector and explicit provider`() = runTest {
        val h = installDemo()
        val runtime = HalRuntimeRegistry.localRuntime!!
        val r = runtime.execute("demo.echo", """{"text":"Hello"}""", null)
        assertEquals("""{"result":"HELLO"}""", r.body)
        assertEquals("demo.alpha", r.provider)
        assertTrue(r.executedLocally)
        assertEquals("""{"result":"olleH"}""", runtime.execute("demo.echo@demo.beta", """{"text":"Hello"}""", null).body)
        assertEquals("demo.beta", runtime.execute("demo.ping", "{}", "demo.beta").provider)
        assertNotNull(h.catalog.value.interfaceContracts["demo"])
        val alpha = h.catalog.value.plugins.first { it.pluginId == "demo.alpha" }
        assertEquals(100, alpha.interfaces.single().priority)
        assertEquals(listOf("uppercase"), alpha.interfaces.single().features)
    }

    @Test
    fun `demo emit reaches local collectors with its source and remote observers`() = runTest {
        val h = installDemo()
        val got = mutableListOf<HalEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { h.events.toList(got) }
        val remote = mutableListOf<String>()
        h.addRemoteObserver("demo.alpha", object : RemoteObserver {
            override fun onEvent(eventName: String, jsonData: String) { remote += "$eventName $jsonData" }
        })
        h.execute("demo.emit", """{"message":"hi"}""", null)
        assertEquals(listOf(HalEvent("demo.notice", """{"message":"hi"}""", "demo.alpha")), got)
        assertEquals(listOf("""demo.notice {"message":"hi"}"""), remote)
        h.execute("demo.emit@demo.beta", """{"message":"b"}""", null)
        assertEquals("demo.beta", got.last().source)
        assertEquals(2, got.size, "beta has no remote observer; alpha's was not told")
        assertEquals(1, remote.size)
    }

    @Test
    fun `shared demo plugin keeps running for HAL after the local session ends`() = runTest {
        val h = installDemo()
        val remote = h.acquire("demo.alpha", LeaseOwner.REMOTE)
        val session = h.openLocalSession()
        h.execute("demo.echo", """{"text":"a"}""", null)
        session.close()
        assertTrue(remote.isInstanceActive)
        assertEquals("""{"pong":true}""", (remote.execute("demo.ping", "{}") as dev.duma.android.hal.contract.CommandResult.Success).body)
        remote.release()
        assertTrue(!remote.isInstanceActive)
    }
}
