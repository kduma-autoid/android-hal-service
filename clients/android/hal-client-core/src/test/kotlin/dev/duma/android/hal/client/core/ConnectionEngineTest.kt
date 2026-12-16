@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.duma.android.hal.client.core

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ConnectionEngineTest {
    private fun hybrid(local: Boolean = true, remote: Boolean = true) =
        TestRouter(legsFn = { _, _ -> EventLegs(local, remote) })

    @Test
    fun `first operation connects on demand and parallel operations share one connect`() = runTest {
        val conn = FakeRemoteConnection()
        val e = newEngine(conn, HalClientConfig("app", initialToken = "t"))
        (1..5).map { async { e.execute("a.b", null) } }.awaitAll()
        assertEquals(1, conn.connectCalls.get())
        assertEquals(ConnectionState.CONNECTED, e.connectionState.value)
    }

    @Test
    fun `restore order is auth then catalog then subscriptions then ready`() = runTest {
        val conn = FakeRemoteConnection()
        val seenStates = ArrayList<ConnectionState>()
        lateinit var e: HalEngine
        conn.configure = { s ->
            s.onSubscribe = { seenStates += e.connectionState.value; "{}" }
            s.onExecute = { _, _ -> HalResult("""{"plugins":[],"interfaces":[]}""", null, null, false) }
        }
        e = newEngine(conn, HalClientConfig("app", initialToken = "t"), router = RemoteOnlyRouter)
        val got = ArrayList<HalEvent>()
        val job = launch { e.events("a.*").collect { got += it } }
        runCurrent()
        // first connect (explicit via subscription demand)
        val first = conn.last
        val idxAuth = conn.log.indexOf("authenticate:t")
        val idxDescribe = conn.log.indexOf("execute:system.describe")
        val idxSub = conn.log.indexOf("subscribe:a.*")
        assertTrue(idxAuth in 0 until idxDescribe && idxDescribe < idxSub, conn.log.toString())
        assertTrue(seenStates.all { it != ConnectionState.CONNECTED }, "CONNECTED reported before restoration finished: $seenStates")
        assertEquals(ConnectionState.CONNECTED, e.connectionState.value)
        assertEquals("""{"plugins":[],"interfaces":[]}""", e.remoteCatalogJson.value)

        // reconnect: new session goes through the same sequence
        conn.log.clear()
        seenStates.clear()
        conn.drop()
        runCurrent()
        assertNotEquals(ConnectionState.CONNECTED, e.connectionState.value)
        val second = conn.newSession()
        runCurrent()
        assertNotEquals(first, second)
        assertEquals(
            listOf("authenticate:t", "execute:system.describe"),
            conn.log.filter { it.startsWith("authenticate") || it.startsWith("execute") },
        )
        assertTrue(conn.log.indexOf("subscribe:a.*") > conn.log.indexOf("execute:system.describe"))
        assertTrue(seenStates.all { it != ConnectionState.CONNECTED }, seenStates.toString())
        assertEquals(ConnectionState.CONNECTED, e.connectionState.value)
        assertEquals(SubscriptionState.Status.ACTIVE, e.subscriptionStates.value["a.*"]?.status)

        conn.eventFlow.emit(HalEvent("a.x", "{}", "p"))
        runCurrent()
        assertEquals(listOf(HalEvent("a.x", "{}", "p")), got)
        job.cancel()
    }

    @Test
    fun `commands wait for the restoration of a new session`() = runTest {
        val conn = FakeRemoteConnection()
        val e = newEngine(conn, HalClientConfig("app", initialToken = "t"))
        e.connect()
        conn.drop()
        runCurrent()
        val d = async { e.execute("a.b", null) }
        runCurrent()
        assertTrue(!d.isCompleted)
        val s2 = conn.newSession()
        runCurrent()
        d.await()
        assertTrue(s2.log.indexOf("authenticate:t") < s2.log.lastIndexOf("execute:a.b"))
    }

    @Test
    fun `disconnect stops reconnecting, connect and operations bring it back`() = runTest {
        val conn = FakeRemoteConnection()
        val e = newEngine(conn, HalClientConfig("app", initialToken = "t"))
        e.connect()
        e.disconnect()
        runCurrent()
        assertEquals(1, conn.disconnectCalls)
        assertEquals(ConnectionState.DISCONNECTED, e.connectionState.value)
        assertEquals(1, conn.connectCalls.get())
        e.connect()
        assertEquals(ConnectionState.CONNECTED, e.connectionState.value)
        assertEquals(2, conn.sessionList.size)
    }

    @Test
    fun `connect failure surfaces the specific exception`() = runTest {
        val conn = FakeRemoteConnection()
        conn.connectFailure = HalNotInstalledException()
        val e = newEngine(conn)
        assertFailsWith<HalNotInstalledException> { e.execute("a.b", null) }
        assertEquals(ConnectionState.UNAVAILABLE, e.connectionState.value)
    }

    @Test
    fun `close disposes everything and is idempotent`() = runTest {
        val conn = FakeRemoteConnection()
        val local = FakeLocalRuntime()
        val e = newEngine(conn, HalClientConfig("app", initialToken = "t"), local, hybrid())
        val job = launch { e.events("a.*").collect { } }
        runCurrent()
        val s = conn.last
        e.close()
        e.close()
        runCurrent()
        assertTrue(s.closed)
        assertTrue(conn.disposed)
        assertEquals(ConnectionState.DISPOSED, e.connectionState.value)
        assertTrue(job.isCompleted, "event flows complete when the client is closed")
        assertFailsWith<HalDisposedException> { e.execute("a.b", null) }
        assertFailsWith<HalDisposedException> { e.connect() }
        assertFailsWith<HalDisposedException> { e.requestToken() }
        assertFailsWith<HalDisposedException> { e.events("x").collect { } }
        // listeners removed: events after close reach nobody and nothing crashes
        local.eventFlow.emit(HalEvent("a.x", "{}", null))
    }

    @Test
    fun `catalog refreshes on plugins changed and token changes and emits provider changes`() = runTest {
        val conn = FakeRemoteConnection()
        var version = 1
        conn.configure = { s ->
            s.onExecute = { m, _ -> HalResult(if (m == "system.describe") """{"v":${version}}""" else "{}", null, null, false) }
        }
        val e = newEngine(conn, HalClientConfig("app", initialToken = "t"))
        val changes = ArrayList<ProviderChange>()
        val job = launch { e.providerChanges.collect { changes += it } }
        runCurrent()
        e.connect()
        runCurrent()
        assertEquals("""{"v":1}""", e.remoteCatalogJson.value)
        assertTrue(conn.last.subscribeCalls.flatten().containsAll(listOf("system.plugins.changed", "system.interfaces.changed")))
        version = 2
        conn.eventFlow.emit(HalEvent("system.plugins.changed", "{}", null))
        runCurrent()
        assertEquals("""{"v":2}""", e.remoteCatalogJson.value)
        version = 3
        conn.eventFlow.emit(HalEvent("system.interfaces.changed", "{}", null))
        runCurrent()
        assertEquals("""{"v":3}""", e.remoteCatalogJson.value)
        assertTrue(changes.count { it.reason == ProviderChangeReason.REMOTE_CATALOG } >= 3)
        // token change -> catalog is read again with the new token
        version = 4
        conn.last.onRequestToken = { tokenBody("newtok") }
        e.requestToken()
        runCurrent()
        assertEquals("""{"v":4}""", e.remoteCatalogJson.value)
        job.cancel()
    }

    @Test
    fun `local catalog changes are announced`() = runTest {
        val local = FakeLocalRuntime()
        val e = newEngine(null, local = local, router = LocalOnlyRouter)
        val changes = ArrayList<ProviderChange>()
        val job = launch { e.providerChanges.collect { changes += it } }
        runCurrent()
        local.catalogFlow.value = LocalCatalog(interfaceContracts = mapOf("i" to "{}"))
        runCurrent()
        assertEquals(listOf(ProviderChange(ProviderChangeReason.LOCAL_CATALOG)), changes)
        job.cancel()
    }
}
