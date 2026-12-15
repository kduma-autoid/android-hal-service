@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.duma.android.hal.client.core

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Per-call permissions of `requestToken(requestedPermissions)` and how renewals inherit them. */
class RequestTokenPermissionsTest {
    private fun FakeRemoteConnection.expiring() {
        configure = { s -> s.onRequestToken = { tokenBody("t${s.requestTokenCalls.get()}", expiresAt = testSchedulerNow() + 60_000) } }
    }

    private var now: () -> Long = { 0 }
    private fun testSchedulerNow() = now()

    @Test
    fun `per-call permissions replace the configured ones for that request only`() = runTest {
        val conn = FakeRemoteConnection()
        val e = newEngine(conn, HalClientConfig("app", listOf("printer")))
        e.requestToken(listOf("scanner", "scale"))
        assertTrue(conn.last.lastRequestJson!!.contains("\"requestedPermissions\":[\"scanner\",\"scale\"]"), conn.last.lastRequestJson)
        e.requestToken()
        assertTrue(conn.last.lastRequestJson!!.contains("\"requestedPermissions\":[\"printer\"]"), conn.last.lastRequestJson)
    }

    @Test
    fun `renewals reuse the permissions of the last successful explicit request`() = runTest {
        now = { testScheduler.currentTime }
        val conn = FakeRemoteConnection().also { it.expiring() }
        val e = newEngine(conn, HalClientConfig("app", listOf("printer"), serviceKey = CountingKey()))
        e.requestToken(listOf("scanner"))
        advanceTimeBy(70_000)
        e.execute("a.b", null) // expired -> automatic renewal
        assertTrue(conn.last.lastRequestJson!!.contains("\"requestedPermissions\":[\"scanner\"]"), conn.last.lastRequestJson)
        // A later explicit request without a list resets the rule to the configured permissions.
        e.requestToken()
        advanceTimeBy(70_000)
        e.execute("a.b", null)
        assertTrue(conn.last.lastRequestJson!!.contains("\"requestedPermissions\":[\"printer\"]"), conn.last.lastRequestJson)
    }

    @Test
    fun `a failed explicit request does not change what renewals ask for`() = runTest {
        now = { testScheduler.currentTime }
        val conn = FakeRemoteConnection().also { it.expiring() }
        val e = newEngine(conn, HalClientConfig("app", listOf("printer"), serviceKey = CountingKey()))
        e.requestToken()
        conn.last.onRequestToken = { throw CommandFailedException("user_denied", "no", "FORBIDDEN") }
        assertFailsWith<CommandFailedException> { e.requestToken(listOf("scanner")) }
        conn.last.onRequestToken = { tokenBody("renewed", expiresAt = testScheduler.currentTime + 60_000) }
        advanceTimeBy(70_000)
        e.execute("a.b", null)
        val json = conn.last.lastRequestJson!!
        assertTrue(json.contains("\"requestedPermissions\":[\"printer\"]"), json)
        assertFalse(json.contains("scanner"), json)
    }

    @Test
    fun `clearToken resets the remembered permissions`() = runTest {
        now = { testScheduler.currentTime }
        val conn = FakeRemoteConnection().also { it.expiring() }
        val e = newEngine(conn, HalClientConfig("app", listOf("printer"), serviceKey = CountingKey()))
        e.requestToken(listOf("scanner"))
        e.clearToken()
        e.execute("a.b", null) // service key renews
        assertTrue(conn.last.lastRequestJson!!.contains("\"requestedPermissions\":[\"printer\"]"), conn.last.lastRequestJson)
    }

    /** Token source that records the permissions of every request and answers after [latency] ms of virtual time. */
    private fun kotlinx.coroutines.test.TestScope.slowSource(conn: FakeRemoteConnection, requests: MutableList<String>, latency: Long = 100) {
        conn.configure = { sess ->
            sess.onRequestToken = { json ->
                val perms = Regex("\"requestedPermissions\":\\[(.*?)\\]").find(json)?.groupValues?.get(1)?.replace("\"", "") ?: "cfg"
                requests += perms
                delay(latency)
                tokenBody("t:$perms", expiresAt = testScheduler.currentTime + 60_000)
            }
        }
    }

    @Test
    fun `concurrent requests for different lists each get a token for their own list`() = runTest {
        val conn = FakeRemoteConnection()
        val requests = mutableListOf<String>()
        slowSource(conn, requests)
        val e = newEngine(conn, HalClientConfig("app", listOf("printer")))
        val a = async { e.requestToken(listOf("scanner")) }
        runCurrent()
        val b = async { e.requestToken(listOf("scale")) }
        advanceUntilIdle()
        assertEquals("t:scanner", a.await().token)
        assertEquals("t:scale", b.await().token)
        assertEquals(listOf("scanner", "scale"), requests)
    }

    @Test
    fun `a request without list does not join a flight for another list and resets renewals`() = runTest {
        now = { testScheduler.currentTime }
        val conn = FakeRemoteConnection()
        val requests = mutableListOf<String>()
        slowSource(conn, requests)
        val e = newEngine(conn, HalClientConfig("app", listOf("printer"), serviceKey = CountingKey()))
        val a = async { e.requestToken(listOf("scanner")) }
        runCurrent()
        val n = async { e.requestToken() }
        advanceUntilIdle()
        assertEquals("t:scanner", a.await().token)
        assertEquals("t:printer", n.await().token)
        advanceTimeBy(70_000)
        e.execute("a.b", null)
        assertEquals("printer", requests.last())
    }

    @Test
    fun `an explicit request does not join a renewal that runs with other permissions`() = runTest {
        val conn = FakeRemoteConnection()
        val requests = mutableListOf<String>()
        slowSource(conn, requests)
        val e = newEngine(conn, HalClientConfig("app", listOf("printer"), serviceKey = CountingKey()))
        e.requestToken(listOf("scanner"))
        // the expiry timer starts a renewal (remembered list "scanner")
        advanceTimeBy(61_150)
        runCurrent()
        val n = async { e.requestToken() }
        advanceUntilIdle()
        assertEquals("t:printer", n.await().token)
        assertEquals(listOf("scanner", "scanner", "printer"), requests)
    }

    @Test
    fun `identical concurrent requests share one flight`() = runTest {
        val conn = FakeRemoteConnection()
        val requests = mutableListOf<String>()
        slowSource(conn, requests)
        val e = newEngine(conn, HalClientConfig("app", listOf("printer")))
        val a = async { e.requestToken(listOf("scanner", "scale")) }
        runCurrent()
        val b = async { e.requestToken(listOf("scale", "scanner")) }
        advanceUntilIdle()
        assertEquals(a.await().token, b.await().token)
        assertEquals(1, requests.size)
    }

    @Test
    fun `empty or blank permission lists are rejected and duplicates removed`() = runTest {
        val conn = FakeRemoteConnection()
        val e = newEngine(conn, HalClientConfig("app", listOf("printer")))
        assertFailsWith<IllegalArgumentException> { e.requestToken(emptyList()) }
        assertFailsWith<IllegalArgumentException> { e.requestToken(listOf("a", " ")) }
        e.requestToken(listOf("a", "a", "b"))
        assertTrue(conn.last.lastRequestJson!!.contains("\"requestedPermissions\":[\"a\",\"b\"]"), conn.last.lastRequestJson)
    }

    /** Runs dispatched blocks only when told to, so a continuation can be resumed "late" on purpose. */
    private class ManualDispatcher : CoroutineDispatcher() {
        val queue = ArrayDeque<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            queue.addLast(block)
        }

        fun runAll() {
            while (queue.isNotEmpty()) queue.removeFirst().run()
        }
    }

    @Test
    fun `a joiner resuming late does not overwrite the remembered list of a newer token`() = runTest {
        now = { testScheduler.currentTime }
        val conn = FakeRemoteConnection()
        val requests = mutableListOf<String>()
        slowSource(conn, requests)
        val e = newEngine(conn, HalClientConfig("app", listOf("printer"), serviceKey = CountingKey()))
        val late = ManualDispatcher()
        val a1 = async { e.requestToken(listOf("a")) }
        runCurrent()
        val a2 = async(late) { e.requestToken(listOf("a")) } // joins a1's flight, resumes only when we say so
        runCurrent()
        late.runAll() // start a2 (it registers on the flight)
        val b = async { e.requestToken(listOf("b")) } // waits for the "a" flight, then runs its own
        advanceTimeBy(150) // "a" flight done; B's flight is running or done, a2's continuation is parked
        runCurrent()
        advanceUntilIdle()
        assertEquals("t:b", b.await().token)
        late.runAll() // a2 resumes now, after b's token is live
        advanceUntilIdle()
        a1.await()
        assertEquals("t:a", a2.await().token)
        // Renewals must ask for b: it produced the live token.
        advanceTimeBy(70_000)
        e.execute("a.b", null)
        assertEquals("b", requests.last())
    }

    @Test
    fun `an expiry renewal that waited behind a denied request starts no request of its own`() = runTest {
        now = { testScheduler.currentTime }
        val conn = FakeRemoteConnection()
        val requests = mutableListOf<String>()
        conn.configure = { sess ->
            sess.onRequestToken = { json ->
                val perms = Regex("\"requestedPermissions\":\\[(.*?)\\]").find(json)?.groupValues?.get(1)?.replace("\"", "") ?: "cfg"
                requests += perms
                delay(100)
                if (perms == "b") throw CommandFailedException("user_denied", "no", "FORBIDDEN")
                tokenBody("t:$perms", expiresAt = testScheduler.currentTime + 60_000)
            }
        }
        val e = newEngine(conn, HalClientConfig("app", listOf("printer"), serviceKey = CountingKey()))
        e.requestToken(listOf("a")) // token expires at ~60_100, timer renewal at ~61_100 asks for "a"
        advanceTimeBy(60_950)
        val b = async { runCatching { e.requestToken(listOf("b")) } }
        runCurrent()
        advanceTimeBy(60) // timer fires and has to wait for b's flight (other permission set)
        advanceUntilIdle()
        assertTrue(b.await().exceptionOrNull() is CommandFailedException)
        assertEquals(listOf("a", "b"), requests)
        assertEquals(AuthState.DENIED, e.authState.value)
    }

    @Test
    fun `a command arriving during an explicit request uses its token and starts no second request`() = runTest {
        now = { testScheduler.currentTime }
        val conn = FakeRemoteConnection()
        val requests = mutableListOf<String>()
        slowSource(conn, requests)
        val e = newEngine(conn, HalClientConfig("app", listOf("printer"), autoRequestToken = true))
        val b = async { e.requestToken(listOf("b")) }
        runCurrent()
        e.execute("a.b", null)
        assertEquals("t:b", b.await().token)
        assertEquals(listOf("b"), requests)
    }
}
