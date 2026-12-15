@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.duma.android.hal.client.core

import kotlinx.coroutines.async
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
}
