@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.duma.android.hal.client.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoutingEngineTest {
    @Test
    fun `local routes run without connection and without token`() = runTest {
        val conn = FakeRemoteConnection()
        val local = FakeLocalRuntime()
        val e = newEngine(conn, HalClientConfig("app"), local, TestRouter(routeFn = { m, _ -> if (m.startsWith("my.")) Route.Local("pluginX") else Route.Remote }))
        val r = e.execute("my.print", """{"a":1}""")
        assertTrue(r.executedLocally)
        assertEquals("pluginX", r.provider)
        assertEquals(listOf(Triple("my.print", """{"a":1}""", "pluginX")), local.calls.toList())
        assertEquals(0, conn.connectCalls.get())
        assertEquals(AuthState.UNAUTHENTICATED, e.authState.value)
        assertEquals(ConnectionState.DISCONNECTED, e.connectionState.value)
    }

    @Test
    fun `local-only router with no remote at all`() = runTest {
        val local = FakeLocalRuntime()
        val e = newEngine(null, local = local, router = LocalOnlyRouter)
        assertTrue(e.execute("x.y", null).executedLocally)
        assertNull(local.calls.single().third)
    }

    @Test
    fun `remote route reports executedLocally false and keeps provider`() = runTest {
        val conn = FakeRemoteConnection()
        conn.configure = { s -> s.onExecute = { _, _ -> HalResult("{}", "plug", "src", true) } }
        val e = newEngine(conn, HalClientConfig("app", initialToken = "t"))
        val r = e.execute("x.y", null)
        assertEquals(HalResult("{}", "plug", "src", false), r)
    }

    @Test
    fun `router sees connection auth and catalogs`() = runTest {
        val conn = FakeRemoteConnection()
        val local = FakeLocalRuntime()
        val cat = LocalCatalog(interfaceContracts = mapOf("i" to "{}"))
        local.catalogFlow.value = cat
        val states = ArrayList<RoutingState>()
        val e = newEngine(conn, HalClientConfig("app", initialToken = "t"), local, TestRouter(routeFn = { _, st ->
            states += st
            if (st.connection == ConnectionState.CONNECTED) Route.Remote else Route.Local(null)
        }))
        e.execute("a.b", null) // offline -> local
        assertEquals(ConnectionState.DISCONNECTED, states.first().connection)
        assertEquals(cat, states.first().localCatalog)
        assertEquals(AuthState.AUTHENTICATED, states.first().auth)
        e.connect()
        val r = e.execute("a.b", null)
        assertTrue(!r.executedLocally)
        assertEquals("""{"plugins":[],"interfaces":[]}""", states.last().remoteCatalogJson)
    }

    @Test
    fun `local route without runtime fails and local timeouts are enforced`() = runTest {
        val e = newEngine(null, router = LocalOnlyRouter)
        assertFailsWith<ServiceUnavailableException> { e.execute("a.b", null) }

        val local = FakeLocalRuntime()
        local.onExecute = { _, _, _ -> awaitNever() }
        val e2 = newEngine(null, HalClientConfig("app", commandTimeoutMs = 100), local, LocalOnlyRouter)
        val d = async { runCatching { e2.execute("a.b", null) }.exceptionOrNull() }
        testScheduler.advanceTimeBy(101)
        testScheduler.runCurrent()
        assertTrue(d.await() is HalTimeoutException)
    }

    @Test
    fun `getStatus and getDescribe go to HAL`() = runTest {
        val conn = FakeRemoteConnection()
        val e = newEngine(conn, HalClientConfig("app", initialToken = "t"), router = LocalOnlyRouter, local = FakeLocalRuntime())
        e.getStatus()
        e.getDescribe(withSuper = true, withExperimental = false)
        assertTrue(conn.last.executeCalls.containsAll(listOf("system.status", "system.describe")))
    }

    @Test
    fun `local runtime is attached on create and detached on close`() = runTest {
        var attached = 0
        var closed = 0
        val local = object : LocalPluginRuntime by FakeLocalRuntime() {
            override fun attachClient(): AutoCloseable {
                attached++
                return AutoCloseable { closed++ }
            }
        }
        val e = newEngine(null, local = local, router = LocalOnlyRouter)
        assertEquals(1, attached)
        assertEquals(0, closed)
        e.close()
        e.close()
        assertEquals(1, closed)
    }

    @Test
    fun `default attachClient is a harmless no-op`() {
        FakeLocalRuntime().attachClient().close()
        assertTrue(!LocalPluginEntry("p", 1, true, true, descriptorJson = "{}").ownershipReleased)
    }

    // ------------------------------------------------------------------ gate before a remote command

    private fun gatedRuntime(log: MutableList<String>, release: suspend (String) -> Unit) = object : LocalPluginRuntime by FakeLocalRuntime() {
        override suspend fun releaseOwnershipUnlessRemoteLeased(pluginId: String): Boolean {
            log += "release-start:$pluginId"
            release(pluginId)
            log += "release-done:$pluginId"
            return true
        }
    }

    @Test
    fun `a remote command does not start until the local copy let go of the device`() = runTest {
        val conn = FakeRemoteConnection()
        val gate = CompletableDeferred<Unit>()
        val local = gatedRuntime(conn.log) { gate.await() }
        val e = newEngine(conn, HalClientConfig("app", initialToken = "t"), local, TestRouter(localOwnersFn = { m, _ -> if (m == "dev.run") listOf("dev") else emptyList() }))

        val call = async { e.execute("dev.run", null) }
        runCurrent()
        assertTrue("release-start:dev" in conn.log, "the release began")
        assertEquals(emptyList(), conn.last.executeCalls.filter { it == "dev.run" }, "the command is held back while the local copy still holds the device")
        assertTrue(!call.isCompleted)

        gate.complete(Unit)
        val r = call.await()
        assertTrue(!r.executedLocally)
        val order = conn.log.filter { it.startsWith("release-") || it == "execute:dev.run" }
        assertEquals(listOf("release-start:dev", "release-done:dev", "execute:dev.run"), order)
    }

    @Test
    fun `a method with no local copy to release goes straight to HAL`() = runTest {
        val conn = FakeRemoteConnection()
        val local = gatedRuntime(conn.log) { error("must not be asked") }
        val e = newEngine(conn, HalClientConfig("app", initialToken = "t"), local, TestRouter())
        assertTrue(!e.execute("dev.run", null).executedLocally)
        assertEquals(emptyList(), conn.log.filter { it.startsWith("release-") })
    }

    @Test
    fun `a failed release stops remote dispatch`() = runTest {
        val conn = FakeRemoteConnection()
        val local = gatedRuntime(conn.log) { error("device busy") }
        val e = newEngine(conn, HalClientConfig("app", initialToken = "t"), local, TestRouter(localOwnersFn = { _, _ -> listOf("dev", "dev2") }))
        assertEquals("ownership_release_failed", assertFailsWith<CommandFailedException> { e.execute("dev.run", null) }.code)
        assertEquals(listOf("release-start:dev"), conn.log.filter { it.startsWith("release-") })
        assertTrue("execute:dev.run" !in conn.log)
    }

    @Test
    fun `a release that hangs is cut off by the command timeout and blocks remote dispatch`() = runTest {
        val conn = FakeRemoteConnection()
        val local = gatedRuntime(conn.log) { awaitNever() }
        val e = newEngine(conn, HalClientConfig("app", initialToken = "t", commandTimeoutMs = 100), local, TestRouter(localOwnersFn = { _, _ -> listOf("dev") }))
        val call = async { runCatching { e.execute("dev.run", null) } }
        testScheduler.advanceTimeBy(101)
        testScheduler.runCurrent()
        assertTrue(call.await().exceptionOrNull() is HalTimeoutException)
        assertTrue("execute:dev.run" !in conn.log)
    }

    @Test
    fun `a local route never asks for a release`() = runTest {
        val conn = FakeRemoteConnection()
        val fake = FakeLocalRuntime()
        val local = object : LocalPluginRuntime by fake {
            override suspend fun releaseOwnershipUnlessRemoteLeased(pluginId: String): Boolean = error("must not be asked")
        }
        val e = newEngine(conn, HalClientConfig("app"), local, TestRouter(routeFn = { _, _ -> Route.Local("dev") }, localOwnersFn = { _, _ -> listOf("dev") }))
        assertTrue(e.execute("dev.run", null).executedLocally)
    }

    // ------------------------------------------------------------------ a local copy that gave way before the call started

    private fun releasedLocal() = FakeLocalRuntime().apply {
        onExecute = { _, _, _ -> throw CommandFailedException(HalErrors.OWNERSHIP_RELEASED, "Ownership of 'dev' was released to another implementation", "UNAVAILABLE") }
    }

    @Test
    fun `a local call that lost its copy to HAL runs on HAL when the router now says so`() = runTest {
        val conn = FakeRemoteConnection()
        val local = releasedLocal()
        // The first decision is made on the stale catalog (our own copy is HAL's); by the time the copy has given
        // way, the catalog names the other copy.
        var decisions = 0
        val e = newEngine(conn, HalClientConfig("app", initialToken = "t"), local, TestRouter(routeFn = { _, _ -> if (decisions++ == 0) Route.Local("dev") else Route.Remote }))
        val r = e.execute("dev.run", null)
        assertTrue(!r.executedLocally)
        assertEquals(1, local.calls.size, "the local attempt happened once and ran nothing")
        assertTrue("execute:dev.run" in conn.log, "HAL answered")
        assertEquals(2, decisions)
    }

    @Test
    fun `a local call that lost its copy stays a failure while the router still says local`() = runTest {
        val conn = FakeRemoteConnection()
        val local = releasedLocal()
        val e = newEngine(conn, HalClientConfig("app", initialToken = "t"), local, TestRouter(routeFn = { _, _ -> Route.Local("dev") }))
        val ex = assertFailsWith<CommandFailedException> { e.execute("dev.run", null) }
        assertEquals(HalErrors.OWNERSHIP_RELEASED, ex.code)
        assertEquals(1, local.calls.size)
        assertEquals(emptyList(), conn.log.filter { it == "execute:dev.run" }, "nothing is sent to HAL on a guess")
    }

    @Test
    fun `only the lost ownership is decided again, every other local failure is returned as it is`() = runTest {
        val conn = FakeRemoteConnection()
        val local = FakeLocalRuntime().apply { onExecute = { _, _, _ -> throw CommandFailedException("init_failed", "boom", "INTERNAL") } }
        var decisions = 0
        val e = newEngine(conn, HalClientConfig("app", initialToken = "t"), local, TestRouter(routeFn = { _, _ -> if (decisions++ == 0) Route.Local("dev") else Route.Remote }))
        assertEquals("init_failed", assertFailsWith<CommandFailedException> { e.execute("dev.run", null) }.code)
        assertEquals(1, decisions)
        assertEquals(emptyList(), conn.log.filter { it == "execute:dev.run" })
    }

    @Test
    fun `without HAL access a released local copy is a plain failure`() = runTest {
        val local = releasedLocal()
        val e = newEngine(null, local = local, router = LocalOnlyRouter)
        assertEquals(HalErrors.OWNERSHIP_RELEASED, assertFailsWith<CommandFailedException> { e.execute("dev.run", null) }.code)
    }
}
