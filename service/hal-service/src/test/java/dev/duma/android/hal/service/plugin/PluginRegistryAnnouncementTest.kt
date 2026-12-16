package dev.duma.android.hal.service.plugin

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.ServiceInfo
import android.os.Bundle
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.EventBus
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.MethodDescriptor
import dev.duma.android.hal.contract.PluginBuildInfo
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.PluginServiceWrapper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.robolectric.shadows.ShadowLooper
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * `system.plugins.changed`: exactly one announcement per transition, relative to what clients were last
 * told. Real discovery and binding; the bind completes at once ([sync]) or only when the main looper runs.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PluginRegistryAnnouncementTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val registry = PluginRegistry()
    private val pluginId = "vendor.thing"
    private val seen = mutableListOf<String>()

    private class Impl(
        override val version: Int, build: Long,
        override val pluginId: String = "vendor.thing", private val supported: Boolean = true,
    ) : HalPlugin {
        override val buildInfo = PluginBuildInfo(build, "b$build")
        override fun isSupported() = supported
        override fun getCapabilities() = listOf(pluginId)
        override fun getDescriptor() = PluginDescriptor.withFlatLists(
            pluginId = pluginId, name = pluginId, version = version, capabilities = getCapabilities(),
            methods = listOf(MethodDescriptor("vendor.thing.ping", "ping", pluginId, exampleParameters = "{}", exampleOutput = "{}"))
        )
        override fun initialize(pluginContext: PluginContext) {}
        override suspend fun execute(method: String, params: String) = CommandResult.Success("{}")
        override fun setEventCallback(callback: HalPluginEventCallback?) {}
    }

    private fun comp(pkg: String) = ComponentName(pkg, "$pkg.PluginService")
    private fun src(pkg: String) = comp(pkg).flattenToShortString()
    private fun sync(on: Boolean) = shadowOf(app).setBindServiceCallsOnServiceConnectedDirectly(on)
    private fun ev(pid: String, change: String, sourceId: String?, available: Boolean) = "$pid $change ${sourceId ?: "-"} $available"
    private fun ev(change: String, sourceId: String?, available: Boolean) = ev(pluginId, change, sourceId, available)
    private val wrappers = HashMap<String, PluginServiceWrapper>()

    /** The context discovery binds from; with [hold] a bind succeeds and then never connects (a service that is slow to start). */
    private inner class GatedContext : android.content.ContextWrapper(app) {
        var hold = false
        private val held = HashSet<android.content.ServiceConnection>()
        override fun bindService(service: Intent, conn: android.content.ServiceConnection, flags: Int): Boolean {
            if (hold) { held += conn; return true }
            return super.bindService(service, conn, flags)
        }
        override fun unbindService(conn: android.content.ServiceConnection) {
            if (!held.remove(conn)) super.unbindService(conn)
        }
    }
    private val ctx = GatedContext()

    private fun broadcastReplaced(pkg: String) {
        app.sendBroadcast(Intent(Intent.ACTION_PACKAGE_REPLACED, android.net.Uri.parse("package:$pkg")).putExtra(Intent.EXTRA_REPLACING, true))
        idle()
    }

    @Before
    fun setUp() {
        registry.watchPackages(ctx)
        val bus = EventBus()
        bus.addPluginListener("test", PluginRegistry.EVENT_PLUGINS_CHANGED) { _, d ->
            val o = kotlinx.serialization.json.Json.parseToJsonElement(d) as kotlinx.serialization.json.JsonObject
            fun s(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content
            seen += ev(s("pluginId")!!, s("change")!!, s("sourceId"), s("available").toBoolean())
        }
        registry.initializeAll(app, bus)
    }

    @After
    fun tearDown() {
        registry.disconnectAll(app)
    }

    /** [declares] is the plugin id in the manifest, [answers] the one the service gives; null [answers]: nothing answers the bind. */
    private fun install(
        pkg: String, build: Long, declares: String = pluginId, answers: String? = declares, supported: Boolean = true,
    ) {
        val pm = shadowOf(app.packageManager)
        pm.addOrUpdateService(ServiceInfo().apply {
            packageName = pkg
            name = comp(pkg).className
            exported = true
            metaData = Bundle().apply { putString("plugin.id", declares) }
            applicationInfo = ApplicationInfo().apply { packageName = pkg }
        })
        val action = "dev.duma.android.hal.HARDWARE_PLUGIN"
        pm.addIntentFilterForService(comp(pkg), IntentFilter(action))
        if (answers != null) answer(pkg, Impl(1, build, answers, supported))
    }

    private fun answer(pkg: String, plugin: Impl) {
        val w = PluginServiceWrapper(plugin)
        wrappers[pkg] = w
        shadowOf(app).setComponentNameAndServiceForBindServiceForIntent(
            Intent("dev.duma.android.hal.HARDWARE_PLUGIN").setComponent(comp(pkg)), comp(pkg), w
        )
    }

    /** What the package manager does when an app goes away; discovery runs at once, the looper does not. */
    private fun remove(pkg: String) {
        shadowOf(app.packageManager).removeService(comp(pkg))
        registry.discoverExternal(ctx, pkg)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** The previous copy's release is confirmed by its provider on another thread: pump the main looper until [done]. */
    private fun idleUntil(done: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < end) {
            idle()
            if (done()) break
            Thread.sleep(5)
        }
        repeat(6) { idle(); Thread.sleep(10) } // anything wrongly announced twice would show by now
    }

    private fun startWith(vararg apps: Pair<String, Long>) {
        apps.forEach { install(it.first, it.second) }
        registry.discoverExternal(ctx)
        idle()
        seen.clear()
    }

    @Test
    fun `a pin with a synchronous bind announces one implementation`() {
        sync(true)
        startWith("com.a" to 2L, "com.b" to 1L)
        registry.setPreferredImplementation(pluginId, src("com.b"))
        idleUntil { seen.isNotEmpty() }
        assertEquals(listOf(ev("implementation", src("com.b"), true)), seen)
    }

    @Test
    fun `removing the active copy announces nothing until an unbound standby connects, then one implementation`() {
        sync(false)
        startWith("com.a" to 2L, "com.b" to 1L)
        remove("com.a")
        assertEquals(emptyList<String>(), seen)
        idleUntil { registry.pendingHandoverCount() == 0 }
        assertEquals(listOf(ev("implementation", src("com.b"), true)), seen)
    }

    @Test
    fun `removing the active copy announces disconnected once when the standby cannot bind`() {
        sync(false)
        startWith("com.a" to 2L, "com.b" to 1L)
        shadowOf(app).declareComponentUnbindable(comp("com.b"))
        remove("com.a")
        idleUntil { registry.pendingHandoverCount() == 0 }
        assertEquals(listOf(ev("disconnected", null, false)), seen)
    }

    @Test
    fun `removing the active copy announces disconnected once when the standby's bind times out`() {
        sync(false)
        startWith("com.a" to 2L, "com.b" to 1L)
        ctx.hold = true // B's next bind succeeds and is never answered
        remove("com.a")
        idleUntil { registry.pendingHandoverCount() == 0 }
        assertEquals(emptyList<String>(), seen)
        ShadowLooper.idleMainLooper(registry.bindTimeoutMs - 1, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals(emptyList<String>(), seen)
        ShadowLooper.idleMainLooper(2, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals(listOf(ev("disconnected", null, false)), seen)
    }

    @Test
    fun `an unsupported copy and then a supported one announce connected(false) then connected(true)`() {
        sync(true)
        install("com.a", 2, supported = false)
        registry.discoverExternal(ctx)
        idle()
        install("com.b", 1)
        registry.discoverExternal(ctx)
        idle()
        assertEquals(listOf(ev("connected", null, false), ev("connected", null, true)), seen)
    }

    @Test
    fun `updating the sole active copy to a new build announces one implementation of the same source`() {
        sync(true)
        startWith("com.a" to 2L)
        answer("com.a", Impl(1, 3))
        broadcastReplaced("com.a")
        assertEquals(listOf(ev("implementation", src("com.a"), true)), seen)
    }

    @Test
    fun `updating the sole active copy to a new build with an asynchronous bind announces one implementation`() {
        sync(false)
        startWith("com.a" to 2L)
        answer("com.a", Impl(1, 3))
        broadcastReplaced("com.a")
        assertEquals(listOf(ev("implementation", src("com.a"), true)), seen)
    }

    @Test
    fun `updating the sole active copy to the same build announces nothing`() {
        sync(true)
        startWith("com.a" to 2L)
        answer("com.a", Impl(1, 2))
        broadcastReplaced("com.a")
        assertEquals(emptyList<String>(), seen)
    }

    @Test
    fun `updating a sole listed unsupported copy announces nothing`() {
        sync(true)
        install("com.a", 2, supported = false)
        registry.discoverExternal(ctx)
        idle()
        seen.clear()
        broadcastReplaced("com.a")
        assertEquals(emptyList<String>(), seen)
    }

    @Test
    fun `an update after which the package no longer offers the service announces disconnected`() {
        sync(true)
        startWith("com.a" to 2L)
        shadowOf(app.packageManager).removeService(comp("com.a"))
        broadcastReplaced("com.a")
        assertEquals(listOf(ev("disconnected", null, false)), seen)
    }

    @Test
    fun `removing the last copy announces disconnected at once`() {
        sync(true)
        startWith("com.a" to 2L)
        remove("com.a")
        assertEquals(listOf(ev("disconnected", null, false)), seen)
    }

    @Test
    fun `the first external copy where nothing served announces connected`() {
        sync(true)
        install("com.a", 2)
        registry.discoverExternal(ctx)
        idle()
        assertEquals(listOf(ev("connected", null, true)), seen)
    }

    @Test
    fun `a crash of the sole copy announces disconnected and its reconnect connected`() {
        sync(true)
        startWith("com.a" to 2L)
        val conn = shadowOf(app).boundServiceConnections.single()
        conn.onServiceDisconnected(comp("com.a"))
        assertEquals(listOf(ev("disconnected", null, false)), seen)
        conn.onServiceConnected(comp("com.a"), wrappers.getValue("com.a"))
        assertEquals(listOf(ev("disconnected", null, false), ev("connected", null, true)), seen)
    }

    @Test
    fun `a bundle displacing a built-in and leaving again announces implementation both times`() {
        val local = PluginRegistry()
        val builtIn = Impl(1, 1)
        local.registerBuiltIn(builtIn)
        val events = mutableListOf<String>()
        val bus = EventBus()
        bus.addPluginListener("test", PluginRegistry.EVENT_PLUGINS_CHANGED) { _, d ->
            val o = kotlinx.serialization.json.Json.parseToJsonElement(d) as kotlinx.serialization.json.JsonObject
            fun s(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content
            events += ev(s("pluginId")!!, s("change")!!, s("sourceId"), s("available").toBoolean())
        }
        local.initializeAll(app, bus)
        val builtInSource = local.getImplementation(pluginId)!!.sourceId
        val bundle = Impl(1, 5)
        local.registerExternal(bundle, "com.bundle")
        val bundleSource = ComponentName("com.bundle", Impl::class.java.name).flattenToShortString()
        assertEquals(listOf(ev("implementation", bundleSource, true)), events)
        local.unregisterExternal(bundle)
        assertEquals(listOf(ev("implementation", bundleSource, true), ev("implementation", builtInSource, true)), events)
        local.disconnectAll(app)
    }

    @Test
    fun `two unsupported copies announce connected once and disconnected only when the last is gone`() {
        sync(true)
        install("com.a", 2, supported = false)
        install("com.b", 3, supported = false)
        registry.discoverExternal(ctx)
        idle()
        assertEquals(listOf(ev("connected", null, false)), seen)
        remove("com.b")
        assertEquals(listOf(ev("connected", null, false)), seen)
        remove("com.a")
        assertEquals(listOf(ev("connected", null, false), ev("disconnected", null, false)), seen)
    }

    @Test
    fun `an active copy replaced by an unsupported one announces a single disconnected`() {
        sync(false)
        startWith("com.a" to 2L, "com.b" to 1L)
        // B was a supported standby when it was inspected; its next bind finds it unsupported.
        answer("com.b", Impl(1, 1, pluginId, supported = false))
        remove("com.a")
        assertEquals(emptyList<String>(), seen)
        idleUntil { registry.pendingHandoverCount() == 0 }
        assertEquals(listOf(ev("disconnected", null, false)), seen)
    }

    @Test
    fun `a service that answers as another plugin announces that plugin, even from inside a reselect of the first`() {
        sync(true)
        startWith("com.a" to 2L, "com.b" to 1L)
        // B now answers as another plugin; pinning it binds it in the middle of reselect(vendor.thing).
        answer("com.b", Impl(1, 1, "vendor.other"))
        registry.setPreferredImplementation(pluginId, src("com.b"))
        idle()
        assertEquals(listOf(ev("vendor.other", "connected", null, true)), seen)
    }
}
