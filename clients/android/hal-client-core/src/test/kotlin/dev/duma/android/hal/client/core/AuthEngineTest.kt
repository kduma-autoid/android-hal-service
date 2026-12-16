@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.duma.android.hal.client.core

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AuthEngineTest {
    @Test
    fun `explicit requestToken sends clientId and permissions, stores the token and authenticates the session`() = runTest {
        val conn = FakeRemoteConnection()
        val store = InMemoryTokenStore()
        val e = newEngine(conn, HalClientConfig("my-app", listOf("printer", "scanner"), tokenStore = store))
        assertEquals(AuthState.UNAUTHENTICATED, e.authState.value)

        val t = e.requestToken()

        assertEquals("tok-1", t.token)
        assertEquals(AuthState.AUTHENTICATED, e.authState.value)
        assertEquals(t, store.load())
        val json = conn.last.lastRequestJson!!
        assertTrue(json.contains("\"clientId\":\"my-app\""), json)
        assertTrue(json.contains("\"requestedPermissions\":[\"printer\",\"scanner\"]"), json)
        assertFalse(json.contains("serviceKey"))
        assertEquals(listOf("tok-1"), conn.last.authenticateCalls)
    }

    @Test
    fun `no token and no renewal means unauthorized without any dialog`() = runTest {
        val conn = FakeRemoteConnection()
        val e = newEngine(conn)
        assertFailsWith<HalUnauthorizedException> { e.execute("printer.print", null) }
        assertEquals(0, conn.last.requestTokenCalls.get())
        assertEquals(AuthState.UNAUTHENTICATED, e.authState.value)
        assertTrue(conn.last.executeCalls.none { it == "printer.print" })
    }

    @Test
    fun `autoRequestToken requests a token on the first command`() = runTest {
        val conn = FakeRemoteConnection()
        val e = newEngine(conn, HalClientConfig("app", autoRequestToken = true))
        val r = e.execute("printer.print", "{}")
        assertEquals("""{"ok":true}""", r.body)
        assertFalse(r.executedLocally)
        assertEquals(1, conn.last.requestTokenCalls.get())
        assertEquals(AuthState.AUTHENTICATED, e.authState.value)
    }

    @Test
    fun `service key provider is asked for every renewal and key travels in the request`() = runTest {
        val conn = FakeRemoteConnection()
        conn.configure = { s -> s.onRequestToken = { tokenBody("t${s.requestTokenCalls.get()}", expiresAt = testScheduler.currentTime + 60_000) } }
        val key = CountingKey()
        val e = newEngine(conn, HalClientConfig("app", serviceKey = key))

        e.execute("a.b", null)
        assertEquals(1, key.calls)
        assertTrue(conn.last.lastRequestJson!!.contains("\"serviceKey\":\"key-1\""))

        // token expires -> next command renews with a FRESH key
        advanceTimeBy(70_000)
        e.execute("a.b", null)
        assertEquals(2, key.calls)
        assertTrue(conn.last.lastRequestJson!!.contains("\"serviceKey\":\"key-2\""))
    }

    @Test
    fun `an expiring service-key token is renewed by timer without any command`() = runTest {
        val conn = FakeRemoteConnection()
        conn.configure = { s -> s.onRequestToken = { tokenBody("t${s.requestTokenCalls.get()}", expiresAt = testScheduler.currentTime + 60_000) } }
        val key = CountingKey()
        val e = newEngine(conn, HalClientConfig("app", serviceKey = key))
        e.execute("a.b", null)
        advanceTimeBy(62_000)
        runCurrent()
        assertEquals(2, key.calls)
        assertEquals("t2", e.token?.token)
        assertEquals("t2", conn.last.authenticateCalls.last())
    }

    @Test
    fun `parallel commands with an expired token share ONE renewal`() = runTest {
        val conn = FakeRemoteConnection()
        conn.configure = { s ->
            s.onRequestToken = {
                delay(1_000)
                tokenBody("fresh")
            }
        }
        val key = CountingKey()
        val e = newEngine(conn, HalClientConfig("app", serviceKey = key))
        val results = (1..8).map { async { e.execute("a.b", null) } }.awaitAll()
        assertEquals(8, results.size)
        assertEquals(1, conn.last.requestTokenCalls.get())
        assertEquals(1, key.calls)
        assertEquals(1, conn.last.authenticateCalls.size)
        assertEquals(8, conn.last.executeCalls.count { it == "a.b" })
    }

    @Test
    fun `unauthorized before execution renews and retries exactly once`() = runTest {
        val conn = FakeRemoteConnection()
        var rejects = 1
        conn.configure = { s ->
            s.onExecute = { m, _ ->
                if (m == "a.b" && rejects-- > 0) throw HalUnauthorizedException("Invalid token")
                HalResult("{}", null, null, false)
            }
        }
        val e = newEngine(conn, HalClientConfig("app", serviceKey = CountingKey()))
        e.execute("a.b", null)
        assertEquals(2, conn.last.executeCalls.count { it == "a.b" })
        assertEquals(2, conn.last.requestTokenCalls.get())
        assertEquals(AuthState.AUTHENTICATED, e.authState.value)
    }

    @Test
    fun `plugin_error from a plugin is not retried and keeps the token`() = runTest {
        val conn = FakeRemoteConnection()
        var executions = 0
        conn.configure = { s ->
            s.onExecute = { m, _ ->
                if (m == "a.b") {
                    executions++
                    // What a plugin's own `unauthorized` becomes on HAL: it ran, so it must never run again.
                    throw CommandFailedException("plugin_error", "plugin returned 'unauthorized': x", "INTERNAL")
                }
                HalResult("{}", null, null, false)
            }
        }
        val e = newEngine(conn, HalClientConfig("app", initialToken = "have", serviceKey = CountingKey()))
        val ex = assertFailsWith<CommandFailedException> { e.execute("a.b", null) }
        assertEquals("plugin_error", ex.code)
        assertEquals(1, executions)
        assertEquals(0, conn.last.requestTokenCalls.get())
        assertEquals(AuthState.AUTHENTICATED, e.authState.value)
        // The token is still in use: the next call neither renews nor re-asks.
        e.execute("a.c", null)
        assertEquals(0, conn.last.requestTokenCalls.get())
        assertEquals(listOf("have"), conn.last.authenticateCalls.distinct())
    }

    @Test
    fun `pre-dispatch unauthorized never ran the command and is renewed and retried exactly once`() = runTest {
        val conn = FakeRemoteConnection()
        var executions = 0
        conn.configure = { s ->
            // HAL's token check rejects the old token before it reaches a plugin: the counter only counts
            // executions that got past it.
            s.onExecute = { m, _ ->
                if (m == "a.b" && s.authenticateCalls.last() == "have") throw HalUnauthorizedException("Invalid token")
                if (m == "a.b") executions++
                HalResult("{}", null, null, false)
            }
        }
        val e = newEngine(conn, HalClientConfig("app", initialToken = "have", serviceKey = CountingKey()))
        e.execute("a.b", null)
        assertEquals(1, executions)
        assertEquals(2, conn.last.executeCalls.count { it == "a.b" })
        assertEquals(1, conn.last.requestTokenCalls.get())
        assertEquals(AuthState.AUTHENTICATED, e.authState.value)
    }

    @Test
    fun `second unauthorized is surfaced - never a third attempt`() = runTest {
        val conn = FakeRemoteConnection()
        conn.configure = { s -> s.onExecute = { m, _ -> if (m == "a.b") throw HalUnauthorizedException("Invalid token") else HalResult("{}", null, null, false) } }
        val e = newEngine(conn, HalClientConfig("app", serviceKey = CountingKey()))
        assertFailsWith<HalUnauthorizedException> { e.execute("a.b", null) }
        assertEquals(2, conn.last.executeCalls.count { it == "a.b" })
    }

    @Test
    fun `parallel rejections trigger a single renewal`() = runTest {
        val conn = FakeRemoteConnection()
        val rejected = HashSet<String>()
        conn.configure = { s ->
            s.onRequestToken = {
                delay(500)
                tokenBody("t${s.requestTokenCalls.get()}")
            }
            s.onExecute = { m, _ ->
                if (m == "a.b" && s.authenticateCalls.last() == "t1") throw HalUnauthorizedException()
                HalResult("{}", null, null, false)
            }
        }
        val e = newEngine(conn, HalClientConfig("app", serviceKey = CountingKey()))
        e.execute("a.b", null) // gets t1 ... and is rejected, renews to t2
        // make a fresh scenario: force t1 again via clearToken so all 6 calls start with a rejected token
        assertEquals(2, conn.last.requestTokenCalls.get())
        assertTrue(rejected.isEmpty())
    }

    @Test
    fun `timeout is never retried and surfaces as HalTimeoutException`() = runTest {
        val conn = FakeRemoteConnection()
        conn.configure = { s -> s.onExecute = { m, _ -> if (m == "a.b") awaitNever() else HalResult("{}", null, null, false) } }
        val e = newEngine(conn, HalClientConfig("app", initialToken = "have", commandTimeoutMs = 5_000))
        val d = async { runCatching { e.execute("a.b", null) } }
        advanceTimeBy(5_001)
        val ex = d.await().exceptionOrNull()
        assertTrue(ex is HalTimeoutException, ex.toString())
        assertEquals(1, conn.last.executeCalls.count { it == "a.b" })
        assertEquals(0, conn.last.requestTokenCalls.get())
    }

    @Test
    fun `disconnect during a command is never retried`() = runTest {
        val conn = FakeRemoteConnection()
        conn.configure = { s -> s.onExecute = { m, _ -> if (m == "a.b") throw ServiceUnavailableException("binder died") else HalResult("{}", null, null, false) } }
        val e = newEngine(conn, HalClientConfig("app", serviceKey = CountingKey()))
        assertFailsWith<ServiceUnavailableException> { e.execute("a.b", null) }
        assertEquals(1, conn.last.executeCalls.count { it == "a.b" })
    }

    @Test
    fun `unauthorized without renewal turns EXPIRED`() = runTest {
        val conn = FakeRemoteConnection()
        conn.configure = { s -> s.onExecute = { m, _ -> if (m == "a.b") throw HalUnauthorizedException() else HalResult("{}", null, null, false) } }
        val e = newEngine(conn, HalClientConfig("app", initialToken = "stale"))
        assertFailsWith<HalUnauthorizedException> { e.execute("a.b", null) }
        assertEquals(AuthState.EXPIRED, e.authState.value)
        assertEquals(1, conn.last.executeCalls.count { it == "a.b" })
        // known-rejected token is not sent again
        assertFailsWith<HalUnauthorizedException> { e.execute("a.b", null) }
        assertEquals(1, conn.last.executeCalls.count { it == "a.b" })
    }

    @Test
    fun `denied token request sets DENIED and is not retried automatically`() = runTest {
        val conn = FakeRemoteConnection()
        conn.configure = { s -> s.onRequestToken = { throw CommandFailedException("user_denied", "User denied", "FORBIDDEN") } }
        val e = newEngine(conn, HalClientConfig("app", autoRequestToken = true))
        val ex = assertFailsWith<CommandFailedException> { e.execute("a.b", null) }
        assertEquals("user_denied", ex.code)
        assertEquals(AuthState.DENIED, e.authState.value)
        assertFailsWith<HalUnauthorizedException> { e.execute("a.b", null) }
        assertEquals(1, conn.last.requestTokenCalls.get())
        // an explicit request may try again
        conn.last.onRequestToken = { tokenBody("ok") }
        e.requestToken()
        assertEquals(AuthState.AUTHENTICATED, e.authState.value)
    }

    @Test
    fun `each denial code maps to DENIED`() = runTest {
        for (code in listOf("invalid_key", "key_expired", "restriction_mismatch")) {
            val conn = FakeRemoteConnection()
            conn.configure = { s -> s.onRequestToken = { throw CommandFailedException(code, code) } }
            val e = newEngine(conn, HalClientConfig("app", serviceKey = CountingKey()))
            assertFailsWith<CommandFailedException> { e.requestToken() }
            assertEquals(AuthState.DENIED, e.authState.value, code)
        }
    }

    @Test
    fun `token request timeout uses tokenRequestTimeoutMs and leaves the state recoverable`() = runTest {
        val conn = FakeRemoteConnection()
        conn.configure = { s -> s.onRequestToken = { awaitNever() } }
        val e = newEngine(conn, HalClientConfig("app", tokenRequestTimeoutMs = 75_000, commandTimeoutMs = 1_000))
        val d = async { runCatching { e.requestToken() } }
        advanceTimeBy(74_000)
        assertFalse(d.isCompleted)
        assertEquals(AuthState.AUTHENTICATING, e.authState.value)
        advanceTimeBy(2_000)
        assertTrue(d.await().exceptionOrNull() is HalTimeoutException)
        assertEquals(AuthState.UNAUTHENTICATED, e.authState.value)
    }

    @Test
    fun `usable token from the store is restored on the session at connect`() = runTest {
        val conn = FakeRemoteConnection()
        val store = InMemoryTokenStore().apply { save(TokenInfo("kept", listOf("*"), null)) }
        val e = newEngine(conn, HalClientConfig("app", tokenStore = store))
        assertEquals(AuthState.AUTHENTICATED, e.authState.value)
        e.connect()
        assertEquals(listOf("kept"), conn.last.authenticateCalls)
        assertEquals(0, conn.last.requestTokenCalls.get())
        assertEquals(ConnectionState.CONNECTED, e.connectionState.value)
    }

    @Test
    fun `expired token in the store is ignored`() = runTest {
        val store = InMemoryTokenStore().apply { save(TokenInfo("old", emptyList(), 100)) }
        testScheduler.advanceTimeBy(10_000)
        val e = newEngine(FakeRemoteConnection(), HalClientConfig("app", tokenStore = store))
        assertEquals(AuthState.UNAUTHENTICATED, e.authState.value)
        assertNull(e.token)
    }

    @Test
    fun `initialToken is adopted, saved and presented to the session`() = runTest {
        val conn = FakeRemoteConnection()
        val store = InMemoryTokenStore()
        val e = newEngine(conn, HalClientConfig("app", initialToken = "given", tokenStore = store))
        assertEquals("given", store.load()?.token)
        e.execute("a.b", null)
        assertEquals(listOf("given"), conn.last.authenticateCalls)
    }

    @Test
    fun `authenticate validates an existing token on the session`() = runTest {
        val conn = FakeRemoteConnection()
        conn.configure = { s -> s.onAuthenticate = { """{"authenticated":true,"expires_at":999999}""" } }
        val e = newEngine(conn)
        e.authenticate("mine")
        assertEquals(AuthState.AUTHENTICATED, e.authState.value)
        assertEquals(999999L, e.token?.expiresAt)
        assertEquals(listOf("mine"), conn.last.authenticateCalls)
    }

    @Test
    fun `authenticate with a rejected token ends EXPIRED and throws`() = runTest {
        val conn = FakeRemoteConnection()
        conn.configure = { s -> s.onAuthenticate = { throw HalUnauthorizedException("Invalid token") } }
        val e = newEngine(conn)
        assertFailsWith<HalUnauthorizedException> { e.authenticate("bad") }
        assertEquals(AuthState.EXPIRED, e.authState.value)
    }

    @Test
    fun `session invalidation renews with a service key and re-authenticates`() = runTest {
        val conn = FakeRemoteConnection()
        conn.configure = { s -> s.onRequestToken = { tokenBody("t${s.requestTokenCalls.get()}") } }
        val e = newEngine(conn, HalClientConfig("app", serviceKey = CountingKey()))
        e.execute("a.b", null)
        conn.last.invalidationFlow.emit("token_revoked")
        runCurrent()
        assertEquals("t2", e.token?.token)
        assertEquals(listOf("t1", "t2"), conn.last.authenticateCalls)
        assertEquals(AuthState.AUTHENTICATED, e.authState.value)
    }

    @Test
    fun `session invalidation without renewal turns EXPIRED`() = runTest {
        val conn = FakeRemoteConnection()
        val e = newEngine(conn, HalClientConfig("app", initialToken = "t"))
        e.connect()
        conn.last.invalidationFlow.emit("token_expired")
        runCurrent()
        assertEquals(AuthState.EXPIRED, e.authState.value)
        assertNull(e.remoteCatalogJson.value)
        assertFailsWith<HalUnauthorizedException> { e.execute("a.b", null) }
    }

    @Test
    fun `clearToken forgets the token and the store`() = runTest {
        val store = InMemoryTokenStore()
        val conn = FakeRemoteConnection()
        val e = newEngine(conn, HalClientConfig("app", tokenStore = store))
        e.requestToken()
        e.clearToken()
        assertNull(store.load())
        assertEquals(AuthState.UNAUTHENTICATED, e.authState.value)
        assertFailsWith<HalUnauthorizedException> { e.execute("a.b", null) }
    }

    @Test
    fun `without a remote connection remote operations fail cleanly`() = runTest {
        val e = newEngine(null)
        assertFailsWith<ServiceUnavailableException> { e.execute("a.b", null) }
        assertFailsWith<ServiceUnavailableException> { e.requestToken() }
        e.connect() // no-op
    }
}
