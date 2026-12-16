package dev.duma.android.hal.service.plugin

import dev.duma.android.hal.routing.PluginSource
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.ServiceConnection
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.MethodDescriptor
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.PluginServiceWrapper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * External plugin discovery while the service runs: bundle APKs that are installed, disabled,
 * re-enabled or updated after start-up take effect without a restart.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PluginRegistryDiscoveryTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val registry = PluginRegistry()
    private val pkg = "com.vendor.bundle"
    private val component = ComponentName(pkg, "$pkg.PluginService")

    private class BundlePlugin(override val version: Int = 1, build: Long? = null) : HalPlugin {
        override val buildInfo: dev.duma.android.hal.contract.PluginBuildInfo? =
            build?.let { dev.duma.android.hal.contract.PluginBuildInfo(it, "b$it") }
        override val pluginId = "vendor.thing"
        override fun isSupported() = true
        override fun getCapabilities() = listOf(pluginId)
        override fun getDescriptor() = PluginDescriptor.withFlatLists(
            pluginId = pluginId, name = pluginId, version = version,
            capabilities = getCapabilities(),
            methods = listOf(MethodDescriptor("vendor.thing.ping", "ping", pluginId, exampleParameters = "{}", exampleOutput = "{}"))
        )
        override fun initialize(pluginContext: PluginContext) {}
        override suspend fun execute(method: String, params: String) = CommandResult.Success("""{"v":$version}""")
        override fun setEventCallback(callback: HalPluginEventCallback?) {}
    }

    @Before
    fun setUp() {
        registry.watchPackages(app)
    }

    @After
    fun tearDown() {
        registry.disconnectAll(app)
    }

    private fun install(version: Int = 1) {
        val pm = shadowOf(app.packageManager)
        pm.addOrUpdateService(ServiceInfo().apply {
            packageName = pkg
            name = component.className
            exported = true
            metaData = Bundle().apply { putString("plugin.id", "vendor.thing") }
            applicationInfo = ApplicationInfo().apply { packageName = pkg }
        })
        pm.addIntentFilterForService(component, IntentFilter("dev.duma.android.hal.HARDWARE_PLUGIN"))
        shadowOf(app).setComponentNameAndServiceForBindService(component, PluginServiceWrapper(BundlePlugin(version)))
    }

    private fun uninstall() {
        shadowOf(app.packageManager).removeService(component)
    }

    private fun broadcast(action: String, replacing: Boolean = false) {
        app.sendBroadcast(Intent(action, Uri.parse("package:$pkg")).putExtra(Intent.EXTRA_REPLACING, replacing))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun versionOfRegistered(): Int? = registry.getPlugin("vendor.thing")?.version

    @Test
    fun `a bundle installed after start-up is picked up`() {
        registry.discoverExternal(app)
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(versionOfRegistered())

        install()
        broadcast(Intent.ACTION_PACKAGE_ADDED)

        assertEquals(1, versionOfRegistered())
        assertEquals(PluginSource.EXTERNAL, registry.getPluginInfo("vendor.thing")?.source)
    }

    @Test
    fun `disabling and re-enabling a bundle drops and restores its plugin`() {
        install()
        registry.discoverExternal(app)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, versionOfRegistered())

        uninstall() // as `pm disable-user` makes it: the service no longer resolves
        broadcast(Intent.ACTION_PACKAGE_CHANGED)
        assertNull(versionOfRegistered())
        idleUntil { registry.pendingHandoverCount() == 0 }
        assertEquals(1, shadowOf(app).unboundServiceConnections.size) // let go, not leaked

        install()
        broadcast(Intent.ACTION_PACKAGE_CHANGED)
        assertEquals(1, versionOfRegistered())
    }

    @Test
    fun `an update rebinds to the new version`() {
        install(version = 1)
        registry.discoverExternal(app)
        shadowOf(Looper.getMainLooper()).idle()

        install(version = 2)
        broadcast(Intent.ACTION_PACKAGE_REMOVED, replacing = true)
        broadcast(Intent.ACTION_PACKAGE_ADDED, replacing = true)
        broadcast(Intent.ACTION_PACKAGE_REPLACED, replacing = true)

        assertEquals(2, versionOfRegistered())
    }

    @Test
    fun `an uninstalled bundle is removed`() {
        install()
        registry.discoverExternal(app)
        shadowOf(Looper.getMainLooper()).idle()

        uninstall()
        broadcast(Intent.ACTION_PACKAGE_REMOVED)

        assertNull(versionOfRegistered())
        assertNull(registry.getPluginInfo("vendor.thing"))
    }

    @Test
    fun `rediscovery does not bind a service twice`() {
        install()
        registry.discoverExternal(app)
        registry.discoverExternal(app)
        broadcast(Intent.ACTION_PACKAGE_CHANGED)

        assertEquals(1, shadowOf(app).boundServiceConnections.size)
        assertEquals(1, versionOfRegistered())
    }

    @Test
    fun `bundle states follow discovery, connection and removal`() {
        // An app declaring the intent without a plugin id is listed as such.
        val other = ComponentName("com.vendor.empty", "com.vendor.empty.Svc")
        shadowOf(app.packageManager).addOrUpdateService(ServiceInfo().apply {
            packageName = other.packageName
            name = other.className
            exported = true
            applicationInfo = ApplicationInfo().apply { packageName = other.packageName }
        })
        shadowOf(app.packageManager).addIntentFilterForService(other, IntentFilter("dev.duma.android.hal.HARDWARE_PLUGIN"))
        install()
        registry.discoverExternal(app)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(BundleBindState.Connected, registry.bundleStates[component]?.state)
        assertEquals("vendor.thing", registry.bundleStates[component]?.pluginId)
        assertEquals(BundleBindState.NoPlugin, registry.bundleStates[other]?.state)

        uninstall()
        broadcast(Intent.ACTION_PACKAGE_REMOVED)
        assertNull(registry.bundleStates[component])
        assertEquals(BundleBindState.NoPlugin, registry.bundleStates[other]?.state)

        registry.disconnectAll(app)
        assertEquals(0, registry.bundleStates.snapshot().size)
    }

    /** Installs a second/third app serving the same plugin id. */
    private fun installApp(pkg2: String, build: Long, source: String? = null, supported: Boolean = true, meta: Map<String, String> = emptyMap()): ComponentName {
        val c = ComponentName(pkg2, "$pkg2.PluginService")
        val pm = shadowOf(app.packageManager)
        pm.addOrUpdateService(ServiceInfo().apply {
            packageName = pkg2
            name = c.className
            exported = true
            metaData = Bundle().apply {
                putString("plugin.id", "vendor.thing")
                source?.let { putString("plugin.source", it) }
                meta.forEach { (k, v) -> putString(k, v) }
            }
            applicationInfo = ApplicationInfo().apply { packageName = pkg2 }
        })
        pm.addIntentFilterForService(c, IntentFilter("dev.duma.android.hal.HARDWARE_PLUGIN"))
        shadowOf(app).setComponentNameAndServiceForBindServiceForIntent(
            Intent("dev.duma.android.hal.HARDWARE_PLUGIN").setComponent(c), c, PluginServiceWrapper(BundlePlugin(1, build))
        )
        return c
    }

    private fun activeSource() = registry.getPluginSlot("vendor.thing")?.slot?.activeSourceId

    /**
     * Switching from a running bundle waits for it to confirm that it released the device, which it does on its
     * own thread and through the main looper: keep pumping until the switch is through.
     */
    private fun idleUntilActive(sourceId: String) = idleUntil { activeSource() == sourceId }

    private fun idleUntil(done: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            if (done()) return
            Thread.sleep(5)
        }
    }

    @Test
    fun `inspection keeps the winner bound and unbinds the loser`() {
        val a = installApp("com.a", build = 5)
        val b = installApp("com.b", build = 9)
        registry.discoverExternal(app)
        idleUntilActive(b.flattenToShortString())

        assertEquals(b.flattenToShortString(), activeSource())
        val loser = registry.getPluginSlot("vendor.thing")!!.slot.candidates.single { it.sourceId == a.flattenToShortString() }
        assertEquals(dev.duma.android.hal.routing.CandidateState.STANDBY, loser.state)
        assertEquals(5L, loser.buildVersionCode) // metadata kept
        assertEquals(BundleBindState.Standby, registry.bundleStates[a]?.state)
        assertEquals(BundleBindState.Connected, registry.bundleStates[b]?.state)
        assertEquals(1, shadowOf(app).unboundServiceConnections.size)
        assertEquals(2, shadowOf(app).boundServiceConnections.size + shadowOf(app).unboundServiceConnections.size)
    }

    @Test
    fun `removing the winner rebinds the best standby candidate`() {
        val a = installApp("com.a", build = 5)
        val b = installApp("com.b", build = 9)
        registry.discoverExternal(app)
        idleUntilActive(b.flattenToShortString())
        assertEquals(b.flattenToShortString(), activeSource())

        shadowOf(app.packageManager).removeService(b)
        app.sendBroadcast(Intent(Intent.ACTION_PACKAGE_REMOVED, Uri.parse("package:com.b")))
        idleUntilActive(a.flattenToShortString())
        assertEquals(a.flattenToShortString(), activeSource())
        assertEquals(BundleBindState.Connected, registry.bundleStates[a]?.state)
    }

    @Test
    fun `plugin source meta-data classifies app-embedded services and records build metadata`() {
        val c = installApp(
            "com.app", build = 3, source = "app_embedded",
            meta = mapOf("plugin.build.versionCode" to "42", "plugin.build.versionName" to "4.2", "plugin.label" to "POS")
        )
        registry.discoverExternal(app)
        // Before the service answers, the manifest values stand in.
        val before = registry.getPluginSlot("vendor.thing")!!.slot.candidates.single()
        assertEquals(PluginSource.APP_EMBEDDED, before.source)
        assertEquals(42L, before.buildVersionCode)
        assertEquals("POS", before.label)
        shadowOf(Looper.getMainLooper()).idle()
        val after = registry.getPluginSlot("vendor.thing")!!.slot.candidates.single()
        assertEquals(PluginSource.APP_EMBEDDED, after.source)
        assertEquals(3L, after.buildVersionCode) // the service's own answer wins
        assertEquals(c.flattenToShortString(), after.sourceId)
        assertEquals(PluginSource.APP_EMBEDDED, registry.getPluginInfo("vendor.thing")?.source)
    }

    @Test
    fun `a service answering to another id than its manifest keeps its binding`() {
        val c = installApp("com.a", build = 5, meta = mapOf("plugin.id" to "vendor.declared"))
        registry.discoverExternal(app)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(c.flattenToShortString(), activeSource())
        assertNull(registry.getPluginSlot("vendor.declared"))
        assertEquals(1, shadowOf(app).boundServiceConnections.size)
        assertEquals(0, shadowOf(app).unboundServiceConnections.size)

        // The binding still reports: its death is seen and the slot empties.
        shadowOf(app).boundServiceConnections.single().onServiceDisconnected(c)
        assertNull(activeSource())
    }

    @Test
    fun `the reserved built-in serves while the winner binds`() {
        val builtIn = BundlePlugin(1, build = 1)
        registry.registerBuiltIn(builtIn)
        val a = installApp("com.a", build = 5)
        val b = installApp("com.b", build = 9)
        registry.discoverExternal(app)
        idleUntilActive(b.flattenToShortString())
        assertEquals(b.flattenToShortString(), activeSource())

        shadowOf(app).boundServiceConnections.single().onServiceDisconnected(b)
        // com.a wins the ranking but is not bound; the slot is not left empty meanwhile.
        assertEquals(PluginRegistry.builtInSourceId(builtIn), activeSource())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(a.flattenToShortString(), activeSource())
    }

    /** A context whose binds are accepted and never answered. */
    private class SilentContext(base: Context) : ContextWrapper(base) {
        override fun bindService(service: Intent, conn: ServiceConnection, flags: Int) = true
        override fun unbindService(conn: ServiceConnection) {}
    }

    @Test
    fun `a service that never answers fails after the bind timeout`() {
        val c = installApp("com.a", build = 5)
        registry.bindTimeoutMs = 1_000
        registry.discoverExternal(SilentContext(app))
        assertEquals(dev.duma.android.hal.routing.CandidateState.INSPECTING, registry.getPluginSlot("vendor.thing")!!.slot.candidates.single().state)

        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
        val failed = registry.getPluginSlot("vendor.thing")!!.slot.candidates.single()
        assertEquals(dev.duma.android.hal.routing.CandidateState.FAILED, failed.state)
        assertEquals("bind timeout", failed.lastError)
        assertEquals(c.flattenToShortString(), failed.sourceId)
    }

    @Test
    fun `selecting a FAILED external candidate binds it again`() {
        val c = installApp("com.a", build = 5)
        var refuse = true
        val flaky = object : ContextWrapper(app) {
            override fun bindService(service: Intent, conn: ServiceConnection, flags: Int) =
                if (refuse) false else super.bindService(service, conn, flags)
        }
        registry.discoverExternal(flaky)
        assertEquals(dev.duma.android.hal.routing.CandidateState.FAILED, registry.getPluginSlot("vendor.thing")!!.slot.candidates.single().state)

        refuse = false
        registry.setPreferredImplementation("vendor.thing", c.flattenToShortString())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(c.flattenToShortString(), activeSource())
    }
}
