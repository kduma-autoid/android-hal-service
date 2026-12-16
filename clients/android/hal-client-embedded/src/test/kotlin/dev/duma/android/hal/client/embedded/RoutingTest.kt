package dev.duma.android.hal.client.embedded

import dev.duma.android.hal.client.core.CommandFailedException
import dev.duma.android.hal.client.core.CommandRouter
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.HalClientConfig
import dev.duma.android.hal.client.core.HalEngine
import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.client.core.HalException
import dev.duma.android.hal.client.core.HalForbiddenException
import dev.duma.android.hal.client.core.HalResult
import dev.duma.android.hal.client.core.RemoteConnection
import dev.duma.android.hal.client.core.RemoteOnlyRouter
import dev.duma.android.hal.client.core.RemoteSession
import dev.duma.android.hal.client.core.Route
import dev.duma.android.hal.client.core.RoutingState
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.InterfaceBinding
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoutingTest {
    @Test
    fun reviewDoNotRetryPluginFailureAfterDispatch() = runBlocking {
        var localRuns = 0
        var remoteRuns = 0
        val p = FakePlugin("v.device", capabilities = listOf("v.device"), methods = listOf("v.device.print"))
        p.handler = { _, _, _ ->
            localRuns++
            CommandResult.Failure("ownership_released", "released during print", CommandResult.ErrorType.UNAVAILABLE)
        }
        val session = object : RemoteSession {
            override val invalidations = kotlinx.coroutines.flow.emptyFlow<String>()
            override suspend fun authenticate(token: String) = """{"authenticated":true}"""
            override suspend fun requestToken(requestJson: String): String = error("unexpected")
            override suspend fun subscribe(events: List<String>) = "{}"
            override suspend fun unsubscribe(events: List<String>) {}
            override fun close() {}
            override suspend fun execute(method: String, paramsJson: String?): HalResult {
                if (method == "v.device.print") remoteRuns++
                return HalResult("{}", null, null, false)
            }
        }
        val connection = object : RemoteConnection {
            override val state = kotlinx.coroutines.flow.MutableStateFlow(ConnectionState.CONNECTED)
            override val sessions = kotlinx.coroutines.flow.MutableStateFlow<RemoteSession?>(session)
            override val events = kotlinx.coroutines.flow.emptyFlow<HalEvent>()
            override suspend fun connect() = session
            override fun disconnect() {}
            override fun dispose() {}
        }
        // Simulate HAL selecting another copy during the local operation.
        val router = object : CommandRouter by RemoteOnlyRouter {
            override fun route(method: String, state: RoutingState): Route =
                if (localRuns == 0) Route.Local("v.device") else Route.Remote
        }
        val engine = HalEngine(HalClientConfig("app", initialToken = "t"), connection, host(reg(p)), router, this)
        try {
            engine.connect()
            val failure = assertFailsWith<CommandFailedException> { engine.execute("v.device.print", null) }
            assertEquals("plugin_error", failure.code)
            assertEquals(1, localRuns)
            assertEquals(0, remoteRuns, "the plugin ran already, so no fallback is safe")
        } finally {
            engine.close()
        }
    }


    private fun definer() = FakePlugin("interface.light", defines = listOf(demoContract))

    private fun provider(id: String, priority: Int, features: List<String> = emptyList(), version: Int = 1) =
        FakePlugin(id, interfaces = listOf(InterfaceBinding("light", priority, features)), ver = version).also {
            it.handler = { _, m, _ -> CommandResult.Success("""{"by":"$id","m":"$m"}""") }
        }

    private suspend fun EmbeddedPluginHost.fail(method: String, params: String? = null, provider: String? = null): HalException =
        assertFailsWith<HalException> { execute(method, params, provider) }

    @Test
    fun `interface call goes to the highest priority provider and reports it`() = runBlocking {
        val h = host(reg(definer()), reg(provider("l.low", 1)), reg(provider("l.high", 10)))
        val r = h.execute("light.on", "{}", null)
        assertEquals("l.high", r.provider)
        assertEquals("""{"by":"l.high","m":"light.on"}""", r.body)
        assertTrue(r.executedLocally)
    }

    @Test
    fun `method at provider selector and explicit provider pin`() = runBlocking {
        val h = host(reg(definer()), reg(provider("l.low", 1)), reg(provider("l.high", 10)))
        assertEquals("l.low", h.execute("light.on@l.low", null, null).provider)
        assertEquals("l.low", h.execute("light.on", null, "l.low").provider)
        assertEquals("l.low", h.execute("light.on@l.high", null, "l.low").provider, "router's pin wins")
        assertEquals("unavailable", h.fail("light.on@nobody").code)
    }

    @Test
    fun `unavailable providers are skipped and then fail`() = runBlocking {
        val high = provider("l.high", 10)
        val low = provider("l.low", 1)
        val h = host(reg(definer()), reg(low), reg(high))
        h.acquire("l.high", LeaseOwner.LOCAL)
        high.ctx.setPluginAvailable(false)
        assertEquals("l.low", h.execute("light.on", null, null).provider)
        assertEquals("unavailable", h.fail("light.on", provider = "l.high").code)
        h.acquire("l.low", LeaseOwner.LOCAL)
        low.ctx.setPluginAvailable(false)
        assertEquals("unavailable", h.fail("light.on").code)
    }

    @Test
    fun `feature gated method needs a provider advertising the feature`() = runBlocking {
        val h = host(reg(definer()), reg(provider("l.high", 10)), reg(provider("l.flash", 1, features = listOf("flash"))))
        assertEquals("l.flash", h.execute("light.flash", null, null).provider)
        val e = h.fail("light.flash", provider = "l.high")
        assertEquals("unavailable", e.code)
        assertTrue(e.message!!.contains("feature 'flash'"))
    }

    @Test
    fun `equal priority orders by version then id`() = runBlocking {
        val h = host(reg(definer()), reg(provider("l.b", 5, version = 1)), reg(provider("l.a", 5, version = 1)), reg(provider("l.c", 5, version = 3)))
        assertEquals("l.c", h.execute("light.on", null, null).provider)
        assertEquals(listOf("l.c", "l.a", "l.b"), h.interfaceProviderIds("light"))
    }

    @Test
    fun `contract defined twice - the first definer wins`() = runBlocking {
        val second = FakePlugin("interface.light2", defines = listOf(demoContract.copy(version = 2)))
        val h = host(reg(definer()), reg(second), reg(provider("l.a", 1)))
        val cat = h.catalog.value
        assertEquals(listOf("light"), cat.interfaceContracts.keys.toList())
        assertEquals(listOf("light"), cat.plugins.first { it.pluginId == "interface.light" }.definedInterfaces)
        assertTrue(cat.plugins.first { it.pluginId == "interface.light2" }.definedInterfaces.isEmpty())
    }

    @Test
    fun `unknown interface method and unregistered interface`() = runBlocking {
        val h = host(reg(provider("l.a", 1))) // no definer: methods are not routable
        assertEquals("not_found", h.fail("light.on").code)
        val h2 = host(reg(definer()), reg(provider("l.a", 1)))
        assertEquals("not_found", h2.fail("zzz.unknown").code)
    }

    @Test
    fun `native method routes by capability prefix under the descriptor guard`() = runBlocking {
        val p = FakePlugin("vendor.printer", capabilities = listOf("vendor.printer"), methods = listOf("vendor.printer.print"))
        val h = host(reg(p))
        val ok = h.execute("vendor.printer.print", "{}", null)
        assertEquals("""{"ran":"vendor.printer.print"}""", ok.body)
        assertNull(ok.provider)
        assertNull(ok.sourceId)
        assertEquals("unsupported_method", h.fail("vendor.printer.secret").code)
        assertEquals("not_found", h.fail("other.thing.run").code)
        assertEquals("bad_request", h.fail("vendor.printer.print@someone").code)
        assertEquals("bad_request", h.fail("vendor.printer.print@someone", provider = "vendor.printer").code)
        assertEquals("bad_request", h.fail("vendor.printer.print@vendor.printer").code)
        assertEquals("""{"ran":"vendor.printer.print"}""", h.execute("vendor.printer.print", null, "vendor.printer").body)
    }

    @Test
    fun `plugin failures map to core exceptions`() = runBlocking {
        val p = FakePlugin("v.x", capabilities = listOf("v.x"), methods = listOf("v.x.a", "v.x.b", "v.x.c"))
        p.handler = { _, m, _ ->
            when (m) {
                "v.x.a" -> CommandResult.forbidden("no")
                "v.x.b" -> CommandResult.timeout("slow")
                else -> error("kaput")
            }
        }
        val h = host(reg(p))
        assertEquals("forbidden", h.fail("v.x.a").code)
        assertEquals("timeout", h.fail("v.x.b").code)
        assertEquals("internal_error", h.fail("v.x.c").code)
    }

    @Test
    fun `sourceId of a shared plugin is reported on results`() = runBlocking {
        val p = FakePlugin("v.x", capabilities = listOf("v.x"), methods = listOf("v.x.a"))
        val h = host(reg(p, PluginExposure.SHARED), sourceIds = mapOf("v.x" to "pkg/.Slot0"))
        assertEquals("pkg/.Slot0", h.execute("v.x.a", null, null).sourceId)
    }

    // ---- delegated calls and loop protection ----

    private fun pair(): Triple<FakePlugin, FakePlugin, EmbeddedPluginHost> {
        val a = FakePlugin("a.p", capabilities = listOf("a"), methods = listOf("a.p.go", "a.p.other"))
        val b = FakePlugin("b.p", capabilities = listOf("b"), methods = listOf("b.p.go"))
        return Triple(a, b, host(reg(a), reg(b)))
    }

    @Test
    fun `plugin can delegate to another plugin through its context`() = runBlocking {
        val (a, b, h) = pair()
        a.handler = { self, _, _ -> self.ctx.execute("b.p.go", "{}") }
        b.handler = { _, _, _ -> CommandResult.Success("""{"from":"b"}""") }
        assertEquals("""{"from":"b"}""", h.execute("a.p.go", null, null).body)
        assertEquals(1, b.initCount, "target activated on demand")
        assertTrue(a.ctx.hasCapability("b"))
    }

    @Test
    fun `A to B to A cycle is detected`() = runBlocking {
        val (a, b, h) = pair()
        a.handler = { self, _, _ -> self.ctx.execute("b.p.go", "{}") }
        b.handler = { self, _, _ -> self.ctx.execute("a.p.go", "{}") }
        val e = assertFailsWith<CommandFailedException> { h.execute("a.p.go", null, null) }
        assertEquals("loop_detected", e.code)
        assertTrue(e.message!!.contains("a.p:a.p.go -> b.p:b.p.go -> a.p:a.p.go"), e.message)
    }

    @Test
    fun `same plugin different method is not a cycle`() = runBlocking {
        val (a, _, h) = pair()
        a.handler = { self, m, _ -> if (m == "a.p.go") self.ctx.execute("a.p.other", "{}") else CommandResult.Success("""{"inner":true}""") }
        assertEquals("""{"inner":true}""", h.execute("a.p.go", null, null).body)
    }

    @Test
    fun `depth limit stops runaway delegation`() = runBlocking {
        // Each call goes to a distinct method name so no cycle exists; only the depth can stop it.
        val names = (0..12).map { "d.p.m$it" }
        val d = FakePlugin("d.p", capabilities = listOf("d"), methods = names)
        d.handler = { self, m, _ ->
            val n = m.removePrefix("d.p.m").toInt()
            self.ctx.execute("d.p.m${n + 1}", "{}")
        }
        val h = host(reg(d))
        val e = assertFailsWith<CommandFailedException> { h.execute("d.p.m0", null, null) }
        assertEquals("loop_detected", e.code)
        assertTrue(e.message!!.contains("depth"), e.message)
    }

    @Test
    fun `interface delegation cycle between providers is detected`() = runBlocking {
        val a = provider("l.a", 10)
        val b = provider("l.b", 5)
        a.handler = { self, m, p -> self.ctx.executeInterface("light", "l.b", m, p) }
        b.handler = { self, m, p -> self.ctx.executeInterface("light", "l.a", m, p) }
        val h = host(reg(definer()), reg(a), reg(b))
        assertEquals("loop_detected", assertFailsWith<CommandFailedException> { h.execute("light.on", null, null) }.code)
    }

    @Test
    fun `interface call delegated to another provider works and getInterfaceProviders lists usable ones`() = runBlocking {
        val a = provider("l.a", 10)
        val b = provider("l.b", 5)
        a.handler = { self, m, p -> self.ctx.executeInterface("light", "l.b", m, p) }
        val h = host(reg(definer()), reg(a), reg(b))
        val r = h.execute("light.on", null, null)
        assertEquals("""{"by":"l.b","m":"light.on"}""", r.body)
        assertEquals(listOf("l.a", "l.b"), a.ctx.getInterfaceProviders("light"))
    }

    @Test
    fun `remote lease execute runs on the shared instance and guards loops`() = runBlocking {
        val (a, b, h) = pair()
        val lease = h.acquire("a.p", LeaseOwner.REMOTE)
        a.handler = { self, m, _ -> if (m == "a.p.go") self.ctx.execute("a.p.go", "{}") else CommandResult.Success("{}") }
        val r = lease.execute("a.p.go", "{}")
        assertTrue(r is CommandResult.Failure && r.code == "loop_detected")
        lease.release()
        assertTrue(lease.execute("a.p.other", "{}") is CommandResult.Failure)
    }

    // A plugin that has executed and then answers with HAL's reserved `unauthorized` must not read as a token
    // rejection: the engine would renew the token and run the command a second time.
    @Test
    fun `a native plugin returning unauthorized fails as plugin_error and ran once`() = runBlocking {
        var runs = 0
        val p = FakePlugin("v.auth", capabilities = listOf("v.auth"), methods = listOf("v.auth.go"))
        p.handler = { _, _, _ -> runs++; CommandResult.unauthorized("not mine") }
        val e = assertFailsWith<CommandFailedException> { host(reg(p)).execute("v.auth.go", null, null) }
        assertEquals("plugin_error", e.code)
        assertEquals("INTERNAL", e.errorType)
        assertTrue(e.message!!.contains("plugin returned 'unauthorized'") && e.message!!.contains("not mine"))
        assertEquals(1, runs)
    }

    @Test
    fun `an interface provider returning unauthorized fails as plugin_error and other failures pass through`() = runBlocking {
        val p = provider("l.auth", 10)
        var mode: CommandResult = CommandResult.unauthorized("nope")
        p.handler = { _, _, _ -> mode }
        val h = host(reg(definer()), reg(p))
        assertEquals("plugin_error", assertFailsWith<CommandFailedException> { h.execute("light.on", null, null) }.code)
        // Type alone is enough to be recognised as the reserved failure.
        mode = CommandResult.Failure("custom", "x", CommandResult.ErrorType.UNAUTHORIZED)
        assertEquals("plugin_error", assertFailsWith<CommandFailedException> { h.execute("light.on", null, null) }.code)
        mode = CommandResult.forbidden("denied")
        assertTrue(h.fail("light.on") is HalForbiddenException)
    }

    @Test
    fun `the remapped failure is what a calling plugin and a remote lease see`() = runBlocking {
        val callee = FakePlugin("a.p", capabilities = listOf("a"), methods = listOf("a.p.go"))
        callee.handler = { _, _, _ -> CommandResult.unauthorized("inner") }
        val caller = FakePlugin("b.p", capabilities = listOf("b"), methods = listOf("b.p.go"))
        var seen: CommandResult? = null
        caller.handler = { self, _, _ -> self.ctx.execute("a.p.go", "{}").also { seen = it } }
        val h = host(reg(callee), reg(caller))
        assertEquals("plugin_error", assertFailsWith<CommandFailedException> { h.execute("b.p.go", null, null) }.code)
        assertEquals("plugin_error", (seen as CommandResult.Failure).code)
        val lease = h.acquire("a.p", LeaseOwner.REMOTE)
        assertEquals("plugin_error", (lease.execute("a.p.go", "{}") as CommandResult.Failure).code)
    }
}
