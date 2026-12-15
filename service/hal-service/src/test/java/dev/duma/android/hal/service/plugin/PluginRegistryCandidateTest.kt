package dev.duma.android.hal.service.plugin

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.EventBus
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.InterfaceBinding
import dev.duma.android.hal.contract.InterfaceContract
import dev.duma.android.hal.contract.MethodDescriptor
import dev.duma.android.hal.contract.PluginBuildInfo
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.routing.CandidateState
import dev.duma.android.hal.routing.PluginSource
import dev.duma.android.hal.service.config.ImplementationPreferenceConfig
import dev.duma.android.hal.service.config.InterfacePreferenceConfig
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Candidate selection through the registry: plan 5.2 table, determinism, preference, failure and process death. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PluginRegistryCandidateTest {

    private val id = "sunmi.printerx.printer"

    private val lightContract = InterfaceContract(
        interfaceId = "light",
        methods = listOf(MethodDescriptor("light.on", "on", "light", exampleParameters = "{}", exampleOutput = "{}"))
    )

    /** A plugin id offered by any source; [build] null = legacy (no build info). */
    private class Impl(
        override val pluginId: String,
        override val version: Int = 1,
        build: Long? = null,
        private val tag: String,
        private val supported: Boolean = true,
        private val binding: InterfaceBinding? = null,
        private val defines: InterfaceContract? = null,
        private val failInit: Boolean = false,
    ) : HalPlugin {
        var initError: Exception? = null
        var descriptorError: Exception? = null
        override val buildInfo: PluginBuildInfo? = build?.let { PluginBuildInfo(it, "v$it") }
        var inits = 0
        var disposed = 0
        override fun isSupported() = supported
        override fun getCapabilities() = listOf(pluginId)
        override fun getDescriptor(): PluginDescriptor {
            descriptorError?.let { throw it }
            return descriptor()
        }
        private fun descriptor() = PluginDescriptor(
            pluginId = pluginId, name = pluginId, version = version, capabilities = listOf(pluginId), groups = emptyList(),
            definesInterfaces = listOfNotNull(defines), interfaces = listOfNotNull(binding ?: if (defines == null) InterfaceBinding("light") else null)
        )
        override fun initialize(pluginContext: PluginContext) { inits++; initError?.let { throw it }; if (failInit) throw IllegalStateException("boom") }
        override suspend fun execute(method: String, params: String) = CommandResult.Success("""{"who":"$tag"}""")
        override fun setEventCallback(callback: HalPluginEventCallback?) {}
        override fun dispose() { disposed++ }
    }

    /** One class per component so each gets its own sourceId. */
    private fun PluginRegistry.ext(p: Impl, pkg: String, source: PluginSource = PluginSource.EXTERNAL) =
        registerExternal(p, pkg, className = "$pkg.Svc", source = source)

    private fun PluginRegistry.activeTag(): String? =
        getPluginSlot(id)?.slot?.activeSourceId

    private fun src(pkg: String) = android.content.ComponentName(pkg, "$pkg.Svc").flattenToShortString()

    // --- plan 5.2 table ------------------------------------------------------------------------

    private data class Row(val hal: Long?, val bundle: Long?, val pos: Long?, val wh: Long?, val expected: String)

    private val builtInSource: String get() = PluginRegistry.builtInSourceId(HalImpl(null))

    /** A distinct class so the built-in sourceId is stable and recognisable. */
    private class HalImpl(build: Long?) : HalPlugin by Impl("sunmi.printerx.printer", build = build, tag = "hal") {
        override val buildInfo: PluginBuildInfo? = build?.let { PluginBuildInfo(it) }
    }

    private fun populate(registry: PluginRegistry, row: Row, order: List<Int>) {
        val steps = listOf<() -> Unit>(
            { row.hal?.let { registry.registerBuiltIn(HalImpl(it)) } },
            { row.bundle?.let { registry.ext(Impl(id, build = it, tag = "bundle"), "com.bundle") } },
            { row.pos?.let { registry.ext(Impl(id, build = it, tag = "pos"), "com.pos", PluginSource.APP_EMBEDDED) } },
            { row.wh?.let { registry.ext(Impl(id, build = it, tag = "wh"), "com.wh", PluginSource.APP_EMBEDDED) } },
        )
        order.forEach { steps[it]() }
    }

    private val table = listOf(
        Row(20, 19, 18, 17, "builtin"),
        Row(20, 21, 18, 17, "bundle"),
        Row(20, 21, 22, 17, "pos"),
        Row(20, 20, 20, 20, "builtin"),
        Row(null, 20, 20, 20, "bundle"),
        Row(null, null, 20, 20, "pos"), // by sourceId: com.pos < com.wh
    )

    private fun expectedSourceId(name: String) = when (name) {
        "builtin" -> builtInSource
        "bundle" -> src("com.bundle")
        "pos" -> src("com.pos")
        else -> src("com.wh")
    }

    private fun permutations(n: Int): List<List<Int>> =
        if (n == 0) listOf(emptyList()) else permutations(n - 1).flatMap { p -> (0..p.size).map { i -> p.toMutableList().apply { add(i, n - 1) } } }

    @Test
    fun `the plan table picks the same implementation for every registration order`() {
        for (row in table) for (order in permutations(4)) {
            val registry = PluginRegistry()
            populate(registry, row, order)
            assertEquals("$row order=$order", expectedSourceId(row.expected), registry.getPluginSlot(id)!!.slot.activeSourceId)
            // The ranking, not just the winner, is order independent.
            assertEquals(
                "$row ranking",
                registry.getPluginSlot(id)!!.selection.ranking.map { it.sourceId },
                run { val r2 = PluginRegistry(); populate(r2, row, listOf(3, 2, 1, 0)); r2.getPluginSlot(id)!!.selection.ranking.map { it.sourceId } }
            )
        }
    }

    @Test
    fun `a manual preference beats a newer build`() {
        val registry = PluginRegistry()
        populate(registry, Row(20, 19, 22, 17, "pos"), listOf(0, 1, 2, 3))
        assertEquals(src("com.pos"), registry.activeTag())
        registry.setPreferredImplementation(id, src("com.bundle"))
        assertEquals(src("com.bundle"), registry.activeTag())
        assertEquals(src("com.bundle"), registry.getPluginSlot(id)!!.slot.preferredSourceId)
    }

    @Test
    fun `a preference that vanishes falls back and wins again when its source returns`() {
        val registry = PluginRegistry()
        registry.implementationPreferenceConfig = ImplementationPreferenceConfig(ApplicationProvider.getApplicationContext())
        val old = Impl(id, build = 5, tag = "old")
        registry.ext(Impl(id, build = 9, tag = "new"), "com.new")
        registry.setPreferredImplementation(id, src("com.old")) // not installed yet
        assertEquals(src("com.new"), registry.activeTag())
        assertTrue(registry.getPluginSlot(id)!!.selection.preferredUnavailable)

        registry.ext(old, "com.old")
        assertEquals(src("com.old"), registry.activeTag())

        registry.unregisterExternal(old)
        assertEquals(src("com.new"), registry.activeTag())
        registry.ext(Impl(id, build = 5, tag = "old2"), "com.old")
        assertEquals(src("com.old"), registry.activeTag())

        registry.setPreferredImplementation(id, null)
        assertEquals(src("com.new"), registry.activeTag())
    }

    @Test
    fun `the preference is persisted by pluginId`() {
        val config = ImplementationPreferenceConfig(ApplicationProvider.getApplicationContext())
        val registry = PluginRegistry().also { it.implementationPreferenceConfig = config }
        registry.setPreferredImplementation(id, "x/y")
        assertEquals("x/y", config.getPreferred(id))
        registry.setPreferredImplementation(id, null)
        assertNull(config.getPreferred(id))
    }

    // --- failures ------------------------------------------------------------------------------

    @Test
    fun `a failing candidate is marked FAILED and the next one serves`() = runTest {
        val registry = PluginRegistry()
        val best = Impl(id, build = 9, tag = "best")
        registry.ext(Impl(id, build = 5, tag = "second"), "com.second")
        registry.ext(best, "com.best")
        assertEquals(src("com.best"), registry.activeTag())

        registry.externalFailed(best, "binding died")
        assertEquals(src("com.second"), registry.activeTag())
        val failed = registry.getPluginSlot(id)!!.slot.candidates.single { it.sourceId == src("com.best") }
        assertEquals(CandidateState.FAILED, failed.state)
        assertEquals("binding died", failed.lastError)
    }

    @Test
    fun `an initialize failure at startup falls back to the next candidate`() {
        val registry = PluginRegistry()
        val bad = Impl(id, build = 9, tag = "bad", failInit = true)
        val good = Impl(id, build = 5, tag = "good")
        registry.ext(bad, "com.bad")
        registry.ext(good, "com.good")
        registry.initializeAll(ApplicationProvider.getApplicationContext<Context>(), EventBus())
        assertEquals(src("com.good"), registry.activeTag())
        assertEquals(1, good.inits)
        assertEquals(CandidateState.FAILED, registry.getPluginSlot(id)!!.slot.candidates.single { it.sourceId == src("com.bad") }.state)
    }

    @Test
    fun `process death switches to the next candidate and back on reconnect`() = runTest {
        val registry = PluginRegistry()
        registry.registerBuiltIn(HalImpl(10))
        val ext = Impl(id, build = 20, tag = "ext")
        registry.ext(ext, "com.bundle")
        assertEquals(src("com.bundle"), registry.activeTag())

        registry.externalProcessDied(ext)
        assertEquals(builtInSource, registry.activeTag())
        val dead = registry.getPluginSlot(id)!!.slot.candidates.single { it.sourceId == src("com.bundle") }
        assertFalse(dead.connectable)

        registry.ext(Impl(id, build = 20, tag = "ext2"), "com.bundle") // Android reconnected it
        assertEquals(src("com.bundle"), registry.activeTag())
        assertTrue(registry.getPluginSlot(id)!!.slot.candidates.single { it.sourceId == src("com.bundle") }.connectable)
    }

    @Test
    fun `a loser disconnecting does not affect the winner and removing the winner activates the best remaining`() {
        val registry = PluginRegistry()
        val winner = Impl(id, build = 9, tag = "w")
        val loser = Impl(id, build = 5, tag = "l")
        registry.ext(winner, "com.w"); registry.ext(loser, "com.l")
        registry.unregisterExternal(loser)
        assertEquals(src("com.w"), registry.activeTag())
        registry.ext(Impl(id, build = 3, tag = "l3"), "com.l3")
        registry.unregisterExternal(winner)
        assertEquals(src("com.l3"), registry.activeTag())
    }

    @Test
    fun `unavailability of the logical plugin does not switch implementations`() {
        val registry = PluginRegistry()
        registry.registerBuiltIn(HalImpl(10))
        registry.ext(Impl(id, build = 20, tag = "ext"), "com.bundle")
        registry.setPluginAvailability(id, false)
        assertEquals(src("com.bundle"), registry.activeTag())
        assertTrue(id in registry.getUnavailablePluginIds())
    }

    @Test
    fun `the old implementation is disposed before the new one is initialized`() {
        val registry = PluginRegistry()
        val old = Impl(id, build = 1, tag = "old")
        val new = Impl(id, build = 2, tag = "new")
        registry.ext(old, "com.old")
        registry.initializeAll(ApplicationProvider.getApplicationContext<Context>(), EventBus())
        assertEquals(1, old.inits)
        registry.ext(new, "com.new")
        assertEquals(1, old.disposed)
        assertEquals(1, new.inits)
    }

    @Test
    fun `switches are announced with the new sourceId`() {
        val registry = PluginRegistry()
        registry.registerBuiltIn(HalImpl(10))
        val seen = mutableListOf<String>()
        val bus = EventBus()
        bus.addPluginListener("test", PluginRegistry.EVENT_PLUGINS_CHANGED) { _, d -> seen += d }
        registry.initializeAll(ApplicationProvider.getApplicationContext<Context>(), bus)
        registry.ext(Impl(id, build = 20, tag = "ext"), "com.bundle")
        assertEquals(
            listOf("""{"pluginId":"$id","available":true,"change":"implementation","sourceId":"${src("com.bundle")}"}"""),
            seen
        )
    }

    // --- unsupported / empty ----------------------------------------------------------------

    @Test
    fun `unsupported candidates are listed but never selected`() {
        val registry = PluginRegistry()
        assertTrue(registry.ext(Impl(id, build = 99, tag = "u", supported = false), "com.u"))
        assertNull(registry.getPlugin(id))
        assertTrue(id in registry.getUnsupportedPluginIds())
        assertEquals(CandidateState.UNSUPPORTED, registry.getPluginSlot(id)!!.slot.candidates.single().state)

        registry.ext(Impl(id, build = 1, tag = "ok"), "com.ok")
        assertEquals(src("com.ok"), registry.activeTag())
        assertFalse(id in registry.getUnsupportedPluginIds())
    }

    // --- contracts with app-embedded sources -----------------------------------------------

    @Test
    fun `an app-embedded definer cannot redefine a built-in interface`() {
        val registry = PluginRegistry()
        registry.registerBuiltIn(Impl("interface.light", tag = "b", defines = lightContract))
        val rival = Impl("com.app.light", tag = "r", defines = lightContract.copy(version = 9))
        registry.ext(rival, "com.app", PluginSource.APP_EMBEDDED)
        assertEquals("interface.light", registry.definerForInterface("light"))
        assertEquals(1, registry.getInterfaceContract("light")!!.version)
        assertTrue(registry.heldInterfaces("com.app.light").isEmpty())
    }

    @Test
    fun `a standby built-in keeps its contract while an app-embedded copy serves its slot`() {
        val registry = PluginRegistry()
        registry.registerBuiltIn(Impl("interface.light", tag = "b", defines = lightContract))
        val app = Impl("interface.light", tag = "a", build = 50, defines = lightContract.copy(version = 9))
        registry.ext(app, "com.app", PluginSource.APP_EMBEDDED)
        assertEquals(PluginSource.APP_EMBEDDED, registry.getPluginInfo("interface.light")?.source)
        assertEquals(1, registry.getInterfaceContract("light")!!.version)
        registry.unregisterExternal(app)
        assertEquals(PluginSource.BUILT_IN, registry.getPluginInfo("interface.light")?.source)
        assertEquals(1, registry.getInterfaceContract("light")!!.version)
    }

    // --- provider grouping (plan 6) ---------------------------------------------------------

    @Test
    fun `providers only an app offers sort after standard ones, until the user reorders`() = runTest {
        val registry = PluginRegistry()
        registry.interfacePreferenceConfig = InterfacePreferenceConfig(ApplicationProvider.getApplicationContext())
        registry.registerBuiltIn(Impl("interface.light", tag = "def", defines = lightContract))
        registry.ext(Impl("usb.printer", tag = "usb", binding = InterfaceBinding("light", priority = 50)), "com.usb")
        registry.ext(
            Impl("sunmi.printer", tag = "sunmi", build = 1, binding = InterfaceBinding("light", priority = 100)),
            "com.pos", PluginSource.APP_EMBEDDED
        )
        assertEquals(listOf("usb.printer", "sunmi.printer"), registry.getInterfaceProviders("light").map { it.pluginId })
        assertEquals("usb", (registry.executeInterface("light", null, "light.on", "{}") as CommandResult.Success).body!!.substringAfter("\"who\":\"").substringBefore("\""))

        registry.setInterfaceOrder("light", listOf("sunmi.printer", "usb.printer"))
        val all = registry.getAllInterfaceImplementors("light")
        assertEquals(listOf("sunmi.printer", "usb.printer"), all.map { it.pluginId })
        assertTrue(all.first().isDefault)
        assertFalse(all.last().isDefault)
    }

    @Test
    fun `a standard provider stays standard when its newest copy comes from an app`() {
        val registry = PluginRegistry()
        registry.registerBuiltIn(Impl("interface.light", tag = "def", defines = lightContract))
        registry.registerBuiltIn(Impl("hal.printer", tag = "hal", build = 1, binding = InterfaceBinding("light", priority = 100)))
        registry.ext(Impl("hal.printer", tag = "app", build = 5, binding = InterfaceBinding("light", priority = 100)), "com.pos", PluginSource.APP_EMBEDDED)
        registry.ext(Impl("app.only", tag = "x", build = 1, binding = InterfaceBinding("light", priority = 100)), "com.x", PluginSource.APP_EMBEDDED)
        assertEquals(listOf("hal.printer", "app.only"), registry.getInterfaceProviders("light").map { it.pluginId })
    }

    // --- implementation info ----------------------------------------------------------------

    @Test
    fun `the active implementation is described`() {
        val registry = PluginRegistry()
        registry.ext(Impl(id, build = 21, tag = "ext"), "com.bundle")
        val info = registry.getImplementation(id)!!
        assertEquals(PluginSource.EXTERNAL, info.source)
        assertEquals(src("com.bundle"), info.sourceId)
        assertEquals("com.bundle", info.packageName)
        assertEquals(21L, info.buildVersionCode)
        assertEquals("v21", info.buildVersionName)
        assertNotNull(registry.getPluginSlots().single())
    }

    // --- Binder death vs. plugin failure ----------------------------------------------------

    @Test
    fun `a Binder death during initialize is process death, not a failure`() {
        val registry = PluginRegistry()
        registry.registerBuiltIn(HalImpl(10))
        val dying = Impl(id, build = 20, tag = "ext").apply { initError = android.os.DeadObjectException() }
        registry.ext(dying, "com.bundle")
        registry.initializeAll(ApplicationProvider.getApplicationContext<Context>(), EventBus())

        assertEquals(builtInSource, registry.activeTag())
        val c = registry.getPluginSlot(id)!!.slot.candidates.single { it.sourceId == src("com.bundle") }
        assertFalse(c.connectable)
        assertTrue(c.state != CandidateState.FAILED)

        val back = Impl(id, build = 20, tag = "ext2")
        registry.ext(back, "com.bundle") // reconnected
        assertEquals(src("com.bundle"), registry.activeTag())
        assertEquals(1, back.inits)
    }

    @Test
    fun `a Binder death during inspection is process death, not a failure`() {
        val registry = PluginRegistry()
        val dying = Impl(id, build = 20, tag = "ext").apply { descriptorError = android.os.DeadObjectException() }
        assertFalse(registry.ext(dying, "com.bundle"))
        val c = registry.getPluginSlot(id)!!.slot.candidates.single()
        assertTrue(c.state != CandidateState.FAILED)
        assertFalse(c.connectable)

        registry.ext(Impl(id, build = 20, tag = "ok"), "com.bundle")
        assertEquals(src("com.bundle"), registry.activeTag())
    }

    @Test
    fun `selecting a FAILED candidate retries it once`() {
        val registry = PluginRegistry()
        val flaky = Impl(id, build = 1, tag = "flaky").apply { initError = IllegalStateException("boom") }
        registry.registerBuiltIn(flaky)
        registry.initializeAll(ApplicationProvider.getApplicationContext<Context>(), EventBus())
        assertNull(registry.getPlugin(id))
        assertEquals(CandidateState.FAILED, registry.getPluginSlot(id)!!.slot.candidates.single().state)

        flaky.initError = null
        registry.setPreferredImplementation(id, PluginRegistry.builtInSourceId(flaky))
        assertEquals(PluginRegistry.builtInSourceId(flaky), registry.activeTag())
        assertEquals(2, flaky.inits)
    }
}
