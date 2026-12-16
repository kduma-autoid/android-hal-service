package dev.duma.android.hal.service.plugin

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.content.pm.ServiceInfo
import android.os.Bundle
import android.os.DeadObjectException
import android.os.IBinder
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.EventBus
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.HandoverCode
import dev.duma.android.hal.contract.IHardwarePlugin
import dev.duma.android.hal.contract.IPluginContext
import dev.duma.android.hal.contract.MethodDescriptor
import dev.duma.android.hal.contract.PluginBuildInfo
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.PluginServiceWrapper
import dev.duma.android.hal.routing.CandidateState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Plan 5.4/8: the previous copy confirms that it released the device BEFORE the successor initializes.
 *
 * The providers are real `PluginServiceWrapper`s behind a transaction-logging Binder. The device is
 * exclusive and released ONLY when the provider disposes its plugin (which a standalone bundle does only
 * for a hand-over, never on unbind), so a registry that does not wait for the confirmation makes the
 * successor's `initialize` fail with "device busy".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PluginRegistryHandoverTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val registry = PluginRegistry()
    private val pluginId = "vendor.thing"
    private val seen = CopyOnWriteArrayList<String>()

    /** What the providers did to the hardware, in order, and whether two ever held it at once. */
    private class ExclusiveDevice {
        val events = CopyOnWriteArrayList<String>()
        val violations = CopyOnWriteArrayList<String>()
        @Volatile var holder: String? = null

        @Synchronized fun open(who: String) {
            val h = holder
            if (h != null && h != who) {
                violations += "$who opened the device while $h holds it"
                throw IllegalStateException("device busy: held by $h")
            }
            holder = who
            events += "$who.open"
        }

        @Synchronized fun release(who: String) {
            if (holder == who) holder = null
            events += "$who.release"
        }
    }

    private val device = ExclusiveDevice()

    /** A plugin that owns the (exclusive) device from initialize to dispose. [exclusive] false: it never touches it. */
    private class DevicePlugin(
        val name: String, override val version: Int, build: Long, private val device: ExclusiveDevice?,
    ) : HalPlugin {
        override val buildInfo = PluginBuildInfo(build, "b$build")
        override val pluginId = "vendor.thing"
        override fun isSupported() = true
        override fun getCapabilities() = listOf(pluginId)
        override fun getDescriptor() = PluginDescriptor.withFlatLists(
            pluginId = pluginId, name = pluginId, version = version, capabilities = getCapabilities(),
            methods = listOf(MethodDescriptor("vendor.thing.ping", "ping", pluginId, exampleParameters = "{}", exampleOutput = "{}"))
        )
        override fun initialize(pluginContext: PluginContext) { device?.open(name) }
        override fun dispose() { device?.release(name) }
        override suspend fun execute(method: String, params: String) = CommandResult.Success("""{"v":$version,"by":"$name"}""")
        override fun setEventCallback(callback: HalPluginEventCallback?) {}
    }

    /** The provider process as HAL's binding sees it: logs the transactions that matter and can stall or fail the release. */
    private inner class LoggingBinder(
        val name: String, inner: IHardwarePlugin, private val legacy: Boolean = false,
    ) : DelegatingHardwarePlugin(inner) {
        @Volatile var releaseGate: CountDownLatch? = null
        @Volatile var releaseFails: Throwable? = null
        /** What the death of the process does to the world before the call fails (its hardware handle goes with it). */
        @Volatile var onDeath: (() -> Unit)? = null
        @Volatile var releaseAnswer: Int? = null
        @Volatile var halContext: IPluginContext? = null
        @Volatile var requestedTimeoutMs: Long = -1

        override fun initialize(context: IPluginContext) {
            halContext = context
            log += "$name.initialize(unboundByThen=${shadowOf(app).unboundServiceConnections.size})"
            super.initialize(context)
        }
        override fun getContractVersion(): Int = if (legacy) 0 else super.getContractVersion()
        override fun releaseForHandover(timeoutMs: Long): Int {
            requestedTimeoutMs = timeoutMs
            log += "$name.releaseForHandover"
            releaseGate?.await(60, TimeUnit.SECONDS)
            releaseFails?.let { onDeath?.invoke(); throw it }
            releaseAnswer?.let { return it }
            return super.releaseForHandover(timeoutMs).also { log += "$name.released" }
        }
    }

    private val log = CopyOnWriteArrayList<String>()
    private val binders = HashMap<String, LoggingBinder>()

    private fun comp(pkg: String) = ComponentName(pkg, "$pkg.PluginService")
    private fun src(pkg: String) = comp(pkg).flattenToShortString()

    /** Installs a bundle: manifest entry plus the service that answers the bind. Returns its binder. */
    private fun install(pkg: String, version: Int, build: Long, exclusive: Boolean = true, legacy: Boolean = false): LoggingBinder {
        val plugin = DevicePlugin(pkg.substringAfterLast('.').uppercase(), version, build, if (exclusive) device else null)
        val pm = shadowOf(app.packageManager)
        pm.addOrUpdateService(ServiceInfo().apply {
            packageName = pkg
            name = comp(pkg).className
            exported = true
            metaData = Bundle().apply { putString("plugin.id", pluginId) }
            applicationInfo = ApplicationInfo().apply { packageName = pkg }
        })
        pm.addIntentFilterForService(comp(pkg), IntentFilter("dev.duma.android.hal.HARDWARE_PLUGIN"))
        val binder = LoggingBinder(plugin.name, PluginServiceWrapper(plugin, app), legacy)
        binders[pkg] = binder
        shadowOf(app).setComponentNameAndServiceForBindServiceForIntent(
            Intent("dev.duma.android.hal.HARDWARE_PLUGIN").setComponent(comp(pkg)), comp(pkg), binder as IBinder
        )
        return binder
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** The providers act on their own threads and HAL on the main looper: pump both until [done]. */
    private fun settle(what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < end) {
            idle()
            if (done()) return
            Thread.sleep(10)
        }
        idle()
        throw AssertionError("timed out waiting for: $what; active=${activeSourceId()} log=$log device=${device.events} states=${states()}")
    }

    /** Nothing is expected to happen: let anything that wrongly would, happen. */
    private fun quiesce() = repeat(8) { idle(); Thread.sleep(25) }

    private fun states() = registry.getPluginSlot(pluginId)?.slot?.candidates?.joinToString { "${it.sourceId}:${it.state}:${it.lastError}" }
    private fun activeSourceId() = registry.getPluginSlot(pluginId)?.slot?.activeSourceId
    private fun candidate(pkg: String) = registry.getPluginSlot(pluginId)!!.slot.candidates.single { it.sourceId == src(pkg) }
    private fun implementations() = seen.filter { it.startsWith("implementation") }

    private fun ping(): String? = (kotlinx.coroutines.runBlocking { registry.executeOnPlugin("vendor.thing.ping", "{}") } as? CommandResult.Success)?.body

    private fun startWithA(exclusive: Boolean = true, legacy: Boolean = false): LoggingBinder {
        val a = install("com.a", 1, 5, exclusive, legacy)
        registry.discoverExternal(app)
        settle("A active") { activeSourceId() == src("com.a") }
        if (exclusive) settle("A holds the device") { device.holder == "A" }
        seen.clear(); log.clear()
        return a
    }

    @Before
    fun setUp() {
        val bus = EventBus()
        bus.addPluginListener("test", PluginRegistry.EVENT_PLUGINS_CHANGED) { _, d ->
            val o = kotlinx.serialization.json.Json.parseToJsonElement(d) as kotlinx.serialization.json.JsonObject
            fun s(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content
            seen += "${s("change")} ${s("sourceId") ?: "-"} ${s("available")}"
        }
        registry.discoverExternal(app) // arms the discovery context
        registry.initializeAll(app, bus)
    }

    @After
    fun tearDown() {
        binders.values.forEach { it.releaseGate?.countDown() }
        registry.disconnectAll(app)
    }

    // --- external <-> external ------------------------------------------------------------------------------

    @Test
    fun `the successor initializes only after the previous copy confirmed its release`() {
        val a = startWithA()
        val gate = CountDownLatch(1)
        a.releaseGate = gate

        install("com.b", 2, 9)
        registry.discoverExternal(app)
        settle("A was asked to release") { log.contains("A.releaseForHandover") }
        quiesce()
        // Blocked on the latch: A still holds the device, so B must not have been initialized.
        assertFalse(log.toString(), log.any { it.startsWith("B.initialize") })
        assertEquals("A", device.holder)
        assertNull("nothing serves while the hand-over is in flight", activeSourceId())
        assertEquals(1, registry.pendingHandoverCount())

        gate.countDown()
        settle("B active") { activeSourceId() == src("com.b") && device.holder == "B" }

        val releaseAt = log.indexOf("A.releaseForHandover")
        val initAt = log.indexOfFirst { it.startsWith("B.initialize") }
        assertTrue(log.toString(), releaseAt in 0 until initAt)
        assertEquals(listOf("A.open", "A.release", "B.open"), device.events.toList())
        assertEquals(emptyList<String>(), device.violations.toList())
        assertEquals(CandidateState.ACTIVE, candidate("com.b").state)
        assertEquals(CandidateState.STANDBY, candidate("com.a").state)
        assertNull(candidate("com.a").lastError)
        assertEquals(0, registry.pendingHandoverCount())
        assertEquals("""{"v":2,"by":"B"}""", ping())
        // Announcements are unchanged: one implementation event for the whole switch.
        assertEquals(listOf("implementation ${src("com.b")} true"), seen.toList())
    }

    @Test
    fun `the old binding is let go once the hand-over is done`() {
        startWithA()
        install("com.b", 2, 9)
        registry.discoverExternal(app)
        settle("B active") { activeSourceId() == src("com.b") }
        quiesce()
        assertEquals(BundleBindState.Standby, registry.bundleStates[comp("com.a")]!!.state)
        assertEquals(BundleBindState.Connected, registry.bundleStates[comp("com.b")]!!.state)
    }

    @Test
    fun `a hand-over in the other direction is confirmed too`() {
        // B is better, then the user pins A: the same exclusive device changes hands twice.
        val a = install("com.a", 1, 5)
        registry.discoverExternal(app)
        settle("A active") { activeSourceId() == src("com.a") && device.holder == "A" }
        install("com.b", 2, 9)
        registry.discoverExternal(app)
        settle("B active") { activeSourceId() == src("com.b") && device.holder == "B" }
        registry.setPreferredImplementation(pluginId, src("com.a")) // back to A: B hands the device over
        settle("A active again") { activeSourceId() == src("com.a") && device.holder == "A" }
        assertEquals(emptyList<String>(), device.violations.toList())
        assertEquals(listOf("A.open", "A.release", "B.open", "B.release", "A.open"), device.events.toList())
        assertNotNull(a)
    }

    // --- external <-> built-in ------------------------------------------------------------------------------

    @Test
    fun `an external copy released before a built-in successor initializes`() {
        val a = startWithA()
        val gate = CountDownLatch(1)
        a.releaseGate = gate
        val builtIn = DevicePlugin("builtin", 3, 20, device)
        registry.registerBuiltIn(builtIn)
        settle("A was asked to release") { log.contains("A.releaseForHandover") }
        quiesce()
        assertEquals(listOf("A.open"), device.events.toList())
        assertEquals("the built-in must not start while A holds the device", "A", device.holder)

        gate.countDown()
        settle("built-in active") { activeSourceId() == PluginRegistry.builtInSourceId(builtIn) && device.holder == "builtin" }
        assertEquals(listOf("A.open", "A.release", "builtin.open"), device.events.toList())
        assertEquals(emptyList<String>(), device.violations.toList())
        assertEquals(listOf("implementation ${PluginRegistry.builtInSourceId(builtIn)} true"), seen.toList())
    }

    @Test
    fun `a built-in is disposed in process before an external successor initializes`() {
        val builtIn = DevicePlugin("builtin", 1, 5, device)
        registry.registerBuiltIn(builtIn)
        settle("built-in holds the device") { device.holder == "builtin" }
        seen.clear(); log.clear()

        install("com.b", 2, 9)
        registry.discoverExternal(app)
        settle("B active") { activeSourceId() == src("com.b") && device.holder == "B" }
        assertEquals(listOf("builtin.open", "builtin.release", "B.open"), device.events.toList())
        assertEquals(emptyList<String>(), device.violations.toList())
        assertFalse("a built-in needs no provider hand-over", log.contains("B.releaseForHandover"))
        assertEquals(0, registry.pendingHandoverCount())
        assertEquals(listOf("implementation ${src("com.b")} true"), seen.toList())
    }

    // --- timeouts and failures ------------------------------------------------------------------------------

    @Test
    fun `a release that never comes fails open at the deadline with one announcement`() {
        registry.handoverTimeoutMs = 3_000
        val a = startWithA(exclusive = false)
        a.releaseGate = CountDownLatch(1) // the provider never answers
        val unboundBefore = shadowOf(app).unboundServiceConnections.size

        install("com.b", 2, 9, exclusive = false)
        registry.discoverExternal(app)
        settle("A was asked to release") { log.contains("A.releaseForHandover") }
        assertEquals("the provider is given the time minus a margin", 2_500, a.requestedTimeoutMs)
        ShadowLooper.idleMainLooper(2_900, TimeUnit.MILLISECONDS)
        assertFalse("not before the deadline", log.any { it.startsWith("B.initialize") })
        assertNull(activeSourceId())

        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
        settle("B active after the deadline") { activeSourceId() == src("com.b") }
        assertTrue(log.toString(), log.any { it.startsWith("B.initialize") })
        assertEquals("release not confirmed after 3000 ms", candidate("com.a").lastError)
        assertEquals(CandidateState.STANDBY, candidate("com.a").state)
        assertEquals("the old binding is dropped", unboundBefore + 1, shadowOf(app).unboundServiceConnections.size)
        assertEquals(0, registry.pendingHandoverCount())
        assertEquals(listOf("implementation ${src("com.b")} true"), seen.toList())
    }

    @Test
    fun `when the deadline passes with the device still held the successor fails and the old copy serves again`() {
        registry.handoverTimeoutMs = 3_000
        val a = startWithA()
        a.releaseGate = CountDownLatch(1)

        install("com.b", 2, 9)
        registry.discoverExternal(app)
        settle("A was asked to release") { log.contains("A.releaseForHandover") }
        ShadowLooper.idleMainLooper(3_100, TimeUnit.MILLISECONDS)

        // B could not open the busy device: its initialization report fails it over to A, which still holds it.
        settle("failover back to A") { candidate("com.b").state == CandidateState.FAILED && candidate("com.a").state == CandidateState.ACTIVE }
        assertEquals(1, device.violations.size)
        assertEquals("A", device.holder)
        assertEquals(src("com.a"), activeSourceId())
        assertTrue(candidate("com.b").lastError!!.startsWith("initialization failed"))
    }

    @Test
    fun `a provider that answers timed out is treated like a missed deadline`() {
        val a = startWithA(exclusive = false)
        a.releaseAnswer = HandoverCode.TIMED_OUT
        install("com.b", 2, 9, exclusive = false)
        registry.discoverExternal(app)
        settle("B active") { activeSourceId() == src("com.b") }
        assertEquals("release not confirmed after 7000 ms", candidate("com.a").lastError)
        assertEquals(listOf("implementation ${src("com.b")} true"), seen.toList())
    }

    @Test
    fun `a provider that dies during the hand-over has released the device`() {
        val a = startWithA()
        a.onDeath = { device.release("A") } // a dead process holds nothing
        a.releaseFails = DeadObjectException()
        install("com.b", 2, 9)
        registry.discoverExternal(app)
        settle("B active") { activeSourceId() == src("com.b") }
        assertEquals(0, registry.pendingHandoverCount())
        assertNull(candidate("com.a").lastError)
        assertEquals(listOf("implementation ${src("com.b")} true"), seen.toList())
    }

    @Test
    fun `the binding of a provider that dies while asked to release is kept so Android can restart it`() {
        val a = startWithA(exclusive = false)
        val connA = shadowOf(app).boundServiceConnections.single()
        val gate = CountDownLatch(1)
        a.releaseGate = gate
        install("com.b", 2, 9, exclusive = false)
        registry.discoverExternal(app)
        settle("A was asked to release") { log.contains("A.releaseForHandover") }

        connA.onServiceDisconnected(comp("com.a")) // the process dies while the call is in flight
        a.releaseFails = DeadObjectException()
        gate.countDown()
        settle("B active") { activeSourceId() == src("com.b") }
        assertEquals(0, registry.pendingHandoverCount())
        assertFalse("the dead copy is not marked connectable", candidate("com.a").connectable)
        assertEquals(listOf("implementation ${src("com.b")} true"), seen.toList())
    }

    @Test
    fun `a provider that does not know the transaction is unbound like a legacy one`() {
        val a = startWithA(exclusive = false)
        a.releaseAnswer = HandoverCode.UNKNOWN
        val unboundBefore = shadowOf(app).unboundServiceConnections.size
        install("com.b", 2, 9, exclusive = false)
        registry.discoverExternal(app)
        settle("B active") { activeSourceId() == src("com.b") }
        assertEquals(unboundBefore + 1, shadowOf(app).unboundServiceConnections.size)
        assertNull(candidate("com.a").lastError)
    }

    // --- legacy providers -----------------------------------------------------------------------------------

    @Test
    fun `a legacy bundle is not asked and is unbound before the successor initializes`() {
        val a = startWithA(exclusive = false, legacy = true)
        val unboundBefore = shadowOf(app).unboundServiceConnections.size
        install("com.b", 2, 9, exclusive = false)
        registry.discoverExternal(app)
        settle("B active") { activeSourceId() == src("com.b") }

        assertFalse("a legacy bundle has no such transaction", log.contains("A.releaseForHandover"))
        val init = log.single { it.startsWith("B.initialize") }
        assertEquals("A's binding was already released when B was initialized", "B.initialize(unboundByThen=${unboundBefore + 1})", init)
        assertEquals(0, registry.pendingHandoverCount())
        assertEquals(listOf("implementation ${src("com.b")} true"), seen.toList())
        assertNotNull(a)
    }

    // --- selection while a hand-over is in flight -----------------------------------------------------------

    @Test
    fun `the winner removed during the hand-over gives one outcome and an unchanged announcement`() {
        val a = startWithA()
        val gate = CountDownLatch(1)
        a.releaseGate = gate
        install("com.b", 2, 9)
        registry.discoverExternal(app)
        settle("A was asked to release") { log.contains("A.releaseForHandover") }

        shadowOf(app.packageManager).removeService(comp("com.b"))
        registry.discoverExternal(app, "com.b")
        quiesce()
        assertNull("nothing activates while the hand-over is in flight", activeSourceId())
        assertEquals(1, registry.pendingHandoverCount())

        gate.countDown()
        settle("A serves again") { activeSourceId() == src("com.a") && device.holder == "A" }
        assertEquals(0, registry.pendingHandoverCount())
        assertEquals(listOf("A.open", "A.release", "A.open"), device.events.toList())
        assertEquals(emptyList<String>(), device.violations.toList())
        assertEquals("an aborted hand-over announces nothing", emptyList<String>(), seen.toList())
        assertEquals("""{"v":1,"by":"A"}""", ping())
    }

    @Test
    fun `a pin back to the old copy during the hand-over is honoured once, without an announcement`() {
        val a = startWithA()
        val gate = CountDownLatch(1)
        a.releaseGate = gate
        install("com.b", 2, 9)
        registry.discoverExternal(app)
        settle("A was asked to release") { log.contains("A.releaseForHandover") }

        registry.setPreferredImplementation(pluginId, src("com.a"))
        quiesce()
        assertNull(activeSourceId())
        assertEquals(1, registry.pendingHandoverCount())

        gate.countDown()
        settle("A serves again") { activeSourceId() == src("com.a") && device.holder == "A" }
        quiesce()
        assertEquals(0, registry.pendingHandoverCount())
        assertFalse("B never started", log.any { it.startsWith("B.initialize") })
        assertEquals(emptyList<String>(), seen.toList())
        assertEquals(emptyList<String>(), device.violations.toList())
    }

    @Test
    fun `disconnecting during a hand-over announces nothing and starts nothing`() {
        val a = startWithA()
        val gate = CountDownLatch(1)
        a.releaseGate = gate
        install("com.b", 2, 9)
        registry.discoverExternal(app)
        settle("A was asked to release") { log.contains("A.releaseForHandover") }

        registry.disconnectAll(app)
        assertEquals(0, registry.pendingHandoverCount())
        gate.countDown()
        quiesce()
        ShadowLooper.idleMainLooper(registry.handoverTimeoutMs + 1_000, TimeUnit.MILLISECONDS)
        assertFalse(log.toString(), log.any { it.startsWith("B.initialize") })
        assertEquals(emptyList<String>(), seen.toList())
    }

    // --- stale callbacks ------------------------------------------------------------------------------------

    @Test
    fun `late callbacks of the displaced copy are still rejected after the hand-over`() {
        val a = startWithA(exclusive = false)
        val staleContext = a.halContext!!
        install("com.b", 2, 9, exclusive = false)
        registry.discoverExternal(app)
        settle("B active") { activeSourceId() == src("com.b") }
        seen.clear()

        staleContext.setPluginAvailable(false)       // A's old generation
        staleContext.onInitialized(false, "late")    // and a late failure report
        quiesce()
        assertEquals(src("com.b"), activeSourceId())
        assertEquals(CandidateState.ACTIVE, candidate("com.b").state)
        assertEquals("""{"v":2,"by":"B"}""", ping())
        assertEquals(emptyList<String>(), seen.toList())
    }
}
