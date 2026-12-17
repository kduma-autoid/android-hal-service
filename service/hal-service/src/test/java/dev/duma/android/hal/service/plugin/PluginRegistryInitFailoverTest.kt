package dev.duma.android.hal.service.plugin

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.ServiceInfo
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.client.core.CommandFailedException
import dev.duma.android.hal.client.embedded.HostedPluginAccess
import dev.duma.android.hal.client.embedded.LeaseOwner
import dev.duma.android.hal.client.embedded.PluginLease
import dev.duma.android.hal.client.embedded.RemoteObserver
import dev.duma.android.hal.client.provider.HostedPluginInstance
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.EventBus
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.IHardwarePlugin
import dev.duma.android.hal.contract.IPluginContext
import dev.duma.android.hal.contract.MethodDescriptor
import dev.duma.android.hal.contract.PluginBuildInfo
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.PluginServiceWrapper
import dev.duma.android.hal.routing.CandidateState
import dev.duma.android.hal.routing.PluginSource
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * Plan 5.5: a plugin that cannot START (its `initialize` throws) is not a plugin without hardware. When the
 * provider initializes asynchronously (a hosted SHARED plugin, a standalone bundle's main thread) HAL only
 * learns it from the provider's report, `IPluginContext.onInitialized`: the candidate must then FAIL and the
 * slot must select the next healthy copy, while `setPluginAvailable(false)` from a plugin that did initialize
 * only hides the logical plugin (no failover).
 *
 * The SHARED copy is the real provider stack (`PluginServiceWrapper` + `HostedPluginInstance`) over a fake
 * [HostedPluginAccess] whose lease attempt fails like `EmbeddedPluginHost` does when `initialize()` throws
 * (the real host is covered by hal-client-provider's tests; it is a process-wide singleton).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PluginRegistryInitFailoverTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val registry = PluginRegistry()
    private val pluginId = "vendor.thing"
    private val seen = CopyOnWriteArrayList<String>()
    private val wrappers = HashMap<String, PluginServiceWrapper>()

    private open class Impl(
        override val version: Int, build: Long,
        private val onInit: (PluginContext) -> Unit = {},
    ) : HalPlugin {
        override val buildInfo = PluginBuildInfo(build, "b$build")
        override val pluginId = "vendor.thing"
        val initCount = AtomicInteger()
        override fun isSupported() = true
        override fun getCapabilities() = listOf(pluginId)
        override fun getDescriptor() = PluginDescriptor.withFlatLists(
            pluginId = pluginId, name = pluginId, version = version, capabilities = getCapabilities(),
            methods = listOf(MethodDescriptor("vendor.thing.ping", "ping", pluginId, exampleParameters = "{}", exampleOutput = "{}"))
        )
        override fun initialize(pluginContext: PluginContext) { initCount.incrementAndGet(); onInit(pluginContext) }
        override suspend fun execute(method: String, params: String) = CommandResult.Success("""{"v":$version}""")
        override fun setEventCallback(callback: HalPluginEventCallback?) {}
    }

    /** What EmbeddedPluginHost does for a REMOTE lease: initialize failed -> `init_failed`; not supported -> `unavailable`. */
    private class FailingAccess(private val code: String, build: Long) : HostedPluginAccess {
        private val meta = Impl(2, build)
        val acquisitions = AtomicInteger()
        override val sharedPluginIds = setOf("vendor.thing")
        override fun plugin(pluginId: String): HalPlugin = meta
        override fun isAvailable(pluginId: String) = true
        override suspend fun acquire(pluginId: String, owner: LeaseOwner): PluginLease = error("not used")
        override fun acquireOnMainThread(pluginId: String, owner: LeaseOwner): PluginLease {
            acquisitions.incrementAndGet()
            throw CommandFailedException(code, "Plugin 'vendor.thing' failed to initialize: cannot open the device", "INTERNAL")
        }
        override fun addRemoteObserver(pluginId: String, observer: RemoteObserver): AutoCloseable = AutoCloseable {}
        override fun setBooleanSetting(pluginId: String, key: String, value: Boolean) {}
        override suspend fun releaseOwnershipAndAwait(pluginId: String) {}
    }

    /** Hands the context HAL gave to a bundle to the test, and lets it answer like an old (never reporting) one. */
    private class Spy(inner: IHardwarePlugin, private val legacy: Boolean = false) : DelegatingHardwarePlugin(inner) {
        @Volatile var context: IPluginContext? = null
        override fun initialize(context: IPluginContext) {
            this.context = context
            if (!legacy) super.initialize(context) // a legacy bundle's initialize reports nothing, ever
        }
        override fun getContractVersion(): Int = if (legacy) 0 else super.getContractVersion()
    }

    /** Logs, in one shared order, what HAL asks of each provider; a legacy one answers contract 0 and has no release. */
    private inner class Ordered(
        val name: String, inner: IHardwarePlugin, private val legacy: Boolean = false,
    ) : DelegatingHardwarePlugin(inner) {
        override fun initialize(context: IPluginContext) {
            order += "$name.initialize(unboundByThen=${shadowOf(app).unboundServiceConnections.size})"
            super.initialize(context)
        }
        override fun getContractVersion(): Int = if (legacy) 0 else super.getContractVersion()
        override fun releaseForHandover(timeoutMs: Long): Int {
            order += "$name.releaseForHandover"
            return super.releaseForHandover(timeoutMs)
        }
    }
    private val order = CopyOnWriteArrayList<String>()

    private fun comp(pkg: String) = ComponentName(pkg, "$pkg.PluginService")
    private fun src(pkg: String) = comp(pkg).flattenToShortString()

    private fun declare(pkg: String, source: String? = null) {
        val pm = shadowOf(app.packageManager)
        pm.addOrUpdateService(ServiceInfo().apply {
            packageName = pkg
            name = comp(pkg).className
            exported = true
            metaData = Bundle().apply {
                putString("plugin.id", pluginId)
                source?.let { putString("plugin.source", it) }
            }
            applicationInfo = ApplicationInfo().apply { packageName = pkg }
        })
        pm.addIntentFilterForService(comp(pkg), IntentFilter("dev.duma.android.hal.HARDWARE_PLUGIN"))
    }

    private fun serve(pkg: String, binder: IBinder) {
        shadowOf(app).setComponentNameAndServiceForBindServiceForIntent(
            Intent("dev.duma.android.hal.HARDWARE_PLUGIN").setComponent(comp(pkg)), comp(pkg), binder
        )
    }

    private fun standalone(pkg: String, plugin: Impl): PluginServiceWrapper {
        declare(pkg)
        return PluginServiceWrapper(plugin, app).also { wrappers[pkg] = it; serve(pkg, it) }
    }

    private fun hosted(pkg: String, access: HostedPluginAccess): PluginServiceWrapper {
        declare(pkg, source = "app_embedded")
        return PluginServiceWrapper(HostedPluginInstance(access, pluginId), app).also { wrappers[pkg] = it; serve(pkg, it) }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** The provider reports on its own thread and HAL fails over on the main looper: pump both until [done]. */
    private fun settle(what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < end) {
            idle()
            if (done()) return
            Thread.sleep(10)
        }
        idle()
        throw AssertionError("timed out waiting for: $what; slot=${slotSummary()}")
    }

    private fun quiesce() {
        // Nothing is expected to happen: give a (wrongly) pending provider thread the time it would need.
        repeat(8) { idle(); Thread.sleep(25) }
    }

    private fun slotSummary(): String =
        registry.getPluginSlot(pluginId)?.slot?.let { s ->
            "active=${s.activeSourceId} " + s.candidates.joinToString { "${it.sourceId}:${it.state}:${it.lastError}" }
        } ?: "none"

    private fun candidate(pkg: String) = registry.getPluginSlot(pluginId)!!.slot.candidates.single { it.sourceId == src(pkg) }
    private fun activeSourceId() = registry.getPluginSlot(pluginId)?.slot?.activeSourceId

    @Before
    fun setUp() {
        registry.watchPackages(app)
        val bus = EventBus()
        bus.addPluginListener("test", PluginRegistry.EVENT_PLUGINS_CHANGED) { _, d ->
            val o = kotlinx.serialization.json.Json.parseToJsonElement(d) as kotlinx.serialization.json.JsonObject
            fun s(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content
            seen += "${s("change")} ${s("sourceId") ?: "-"} ${s("available")}"
        }
        registry.initializeAll(app, bus)
    }

    @After
    fun tearDown() {
        registry.disconnectAll(app)
    }

    private fun pingVersion(): Int? = runBlocking {
        val result = registry.executeOnPlugin("vendor.thing.ping", "{}")
        (result as? CommandResult.Success)?.body?.let { Regex("\"v\":(\\d+)").find(it)?.groupValues?.get(1)?.toInt() }
    }

    @Test
    fun `a SHARED copy whose initialize fails hands over to the healthy older copy`() {
        val older = Impl(1, 5)
        standalone("com.a", older)
        registry.discoverExternal(app)
        settle("older copy active") { activeSourceId() == src("com.a") }
        assertEquals(1, pingVersion())

        hosted("com.b", FailingAccess("init_failed", build = 9))
        registry.discoverExternal(app)

        settle("failover to the older copy") { activeSourceId() == src("com.a") && candidate("com.b").state == CandidateState.FAILED }
        settle("older copy re-activated") { candidate("com.a").state == CandidateState.ACTIVE }

        assertEquals(CandidateState.FAILED, candidate("com.b").state)
        assertTrue(candidate("com.b").lastError.toString(), candidate("com.b").lastError!!.startsWith("initialization failed"))
        assertEquals(CandidateState.ACTIVE, candidate("com.a").state)
        val record = registry.bundleStates[comp("com.b")]!!
        assertEquals(BundleBindState.Failed, record.state)
        assertEquals(BundleErrorKind.StartFailed, record.lastError!!.kind)
        // The method resolves to the older copy: the capability is routable again.
        assertEquals(1, pingVersion())
        assertEquals(PluginSource.EXTERNAL, registry.getPluginInfo(pluginId)!!.source)
    }

    @Test
    fun `without anything else to serve a failed SHARED copy leaves the plugin unrouted instead of ACTIVE and broken`() {
        hosted("com.b", FailingAccess("init_failed", build = 9))
        registry.discoverExternal(app)
        settle("failed") { candidate("com.b").state == CandidateState.FAILED }
        assertNull(activeSourceId())
        assertNull(registry.findForMethod("vendor.thing.ping"))
    }

    @Test
    fun `the event stream shows implementation of the newer copy and then of the older one`() {
        standalone("com.a", Impl(1, 5))
        registry.discoverExternal(app)
        settle("older active") { activeSourceId() == src("com.a") }
        seen.clear()

        hosted("com.b", FailingAccess("init_failed", build = 9))
        registry.discoverExternal(app)
        settle("failover") { candidate("com.b").state == CandidateState.FAILED && candidate("com.a").state == CandidateState.ACTIVE }
        quiesce()
        // Accepted behaviour (documented): clients briefly see the failing copy, then the one that serves.
        assertEquals(listOf("implementation ${src("com.b")} true", "implementation ${src("com.a")} true"), seen.toList())
    }

    @Test
    fun `no hardware is not a start failure - the unsupported race hides the plugin and does not fail over`() {
        standalone("com.a", Impl(1, 5))
        registry.discoverExternal(app)
        settle("older active") { activeSourceId() == src("com.a") }

        val access = FailingAccess("unavailable", build = 9)
        hosted("com.b", access)
        registry.discoverExternal(app)
        settle("newer copy took over") { activeSourceId() == src("com.b") }
        settle("lease attempt made") { access.acquisitions.get() == 1 }
        quiesce()

        assertEquals(src("com.b"), activeSourceId())
        assertEquals(CandidateState.ACTIVE, candidate("com.b").state)
        assertEquals(CandidateState.STANDBY, candidate("com.a").state)
        assertNull("setPluginAvailable(false): the logical plugin is hidden", registry.findForMethod("vendor.thing.ping"))
    }

    @Test
    fun `setPluginAvailable(false) after a successful initialize does not fail over`() {
        standalone("com.a", Impl(1, 5))
        registry.discoverExternal(app)
        settle("older active") { activeSourceId() == src("com.a") }

        standalone("com.b", Impl(2, 9) { it.setPluginAvailable(false) })
        registry.discoverExternal(app)
        settle("newer copy active") { activeSourceId() == src("com.b") }
        quiesce()

        assertEquals(src("com.b"), activeSourceId())
        assertEquals(CandidateState.ACTIVE, candidate("com.b").state)
        assertEquals(CandidateState.STANDBY, candidate("com.a").state)
        assertNull(registry.findForMethod("vendor.thing.ping"))
    }

    @Test
    fun `a standalone bundle whose initialize throws fails over too`() {
        standalone("com.a", Impl(1, 5))
        registry.discoverExternal(app)
        settle("older active") { activeSourceId() == src("com.a") }

        standalone("com.b", Impl(2, 9) { throw IllegalStateException("sdk refused") })
        registry.discoverExternal(app)
        settle("failover") { candidate("com.b").state == CandidateState.FAILED && candidate("com.a").state == CandidateState.ACTIVE }
        assertEquals("initialization failed: sdk refused", candidate("com.b").lastError)
        assertEquals(1, pingVersion())
    }

    @Test
    fun `a legacy bundle is rejected during inspection`() {
        val legacy = standalone("com.a", Impl(1, 5))
        serve("com.a", Spy(legacy, legacy = true))
        registry.discoverExternal(app)
        settle("legacy rejected") { candidate("com.a").state == CandidateState.FAILED }
        assertTrue(candidate("com.a").lastError.orEmpty().contains("v4 required"))
        assertNull(activeSourceId())
        assertNull(registry.findForMethod("vendor.thing.ping"))
    }

    @Test
    fun `a late failure report of a displaced copy is ignored`() {
        val old = standalone("com.a", Impl(1, 5))
        val spyA = Spy(old)
        serve("com.a", spyA)
        registry.discoverExternal(app)
        settle("older active") { activeSourceId() == src("com.a") && spyA.context != null }
        val contextOfA = spyA.context!!

        standalone("com.b", Impl(2, 9))
        registry.discoverExternal(app)
        settle("newer copy active") { activeSourceId() == src("com.b") }

        contextOfA.onInitialized(false, "too late: A was displaced")
        quiesce()
        assertEquals(src("com.b"), activeSourceId())
        assertEquals(CandidateState.ACTIVE, candidate("com.b").state)
        assertEquals(CandidateState.STANDBY, candidate("com.a").state)
        assertNull(candidate("com.a").lastError)
    }

    @Test
    fun `a duplicate failure report changes nothing once the slot has moved on`() {
        val older = standalone("com.a", Impl(1, 5))
        registry.discoverExternal(app)
        settle("older active") { activeSourceId() == src("com.a") }

        val newer = standalone("com.b", Impl(2, 9))
        val spyB = Spy(newer)
        serve("com.b", spyB)
        registry.discoverExternal(app)
        settle("newer copy active") { activeSourceId() == src("com.b") && spyB.context != null }
        val contextOfB = spyB.context!!

        contextOfB.onInitialized(false, "first")
        settle("failover") { candidate("com.b").state == CandidateState.FAILED && candidate("com.a").state == CandidateState.ACTIVE }
        contextOfB.onInitialized(false, "second")
        contextOfB.onInitialized(true, null)
        quiesce()
        assertEquals(src("com.a"), activeSourceId())
        assertEquals("initialization failed: first", candidate("com.b").lastError)
        assertEquals(CandidateState.ACTIVE, candidate("com.a").state)
        assertNotNull(older)
    }

    @Test
    fun `a success report never changes the slot`() {
        val a = standalone("com.a", Impl(1, 5))
        val spyA = Spy(a)
        serve("com.a", spyA)
        registry.discoverExternal(app)
        settle("active") { activeSourceId() == src("com.a") && spyA.context != null }
        spyA.context!!.onInitialized(true, null)
        spyA.context!!.onInitialized(true, null)
        quiesce()
        assertEquals(CandidateState.ACTIVE, candidate("com.a").state)
    }

    @Test
    fun `the failed copy releases the device before the older copy initializes again`() {
        val a = standalone("com.a", Impl(1, 5))
        serve("com.a", Ordered("A", a))
        registry.discoverExternal(app)
        settle("older active") { activeSourceId() == src("com.a") }
        order.clear()

        val b = standalone("com.b", Impl(2, 9) { throw IllegalStateException("sdk refused") })
        serve("com.b", Ordered("B", b))
        registry.discoverExternal(app)
        settle("failover") { candidate("com.b").state == CandidateState.FAILED && candidate("com.a").state == CandidateState.ACTIVE }

        val release = order.indexOf("B.releaseForHandover")
        val reinit = order.indexOfFirst { it.startsWith("A.initialize") }
        assertTrue(order.toString(), release >= 0 && reinit >= 0)
        assertTrue("B released before A initialized: $order", release < reinit)
        // Once it has released, the failed copy's binding is let go.
        assertTrue(shadowOf(app).unboundServiceConnections.isNotEmpty())
    }

    @Test
    fun `an incompatible copy never displaces the active v4 provider`() {
        val a = standalone("com.a", Impl(1, 5))
        serve("com.a", Ordered("A", a))
        registry.discoverExternal(app)
        settle("older active") { activeSourceId() == src("com.a") }
        order.clear()

        val b = standalone("com.b", Impl(2, 9) { throw IllegalStateException("sdk refused") })
        serve("com.b", object : DelegatingHardwarePlugin(b) {
            override fun getContractVersion(): Int = 0
            override fun initialize(context: IPluginContext) { throw IllegalStateException("legacy refused") }
        })
        registry.discoverExternal(app)
        settle("failover") { candidate("com.b").state == CandidateState.FAILED && candidate("com.a").state == CandidateState.ACTIVE }

        assertTrue(candidate("com.b").lastError.orEmpty().contains("v4 required"))
        assertTrue("A must stay initialized: $order", order.none { it.startsWith("A.initialize") })
        assertTrue(order.toString(), "B.releaseForHandover" !in order)
        assertEquals(1, pingVersion())
    }
}
