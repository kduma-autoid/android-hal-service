@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.duma.android.hal.client.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Regression tests for the review round 2 findings (numbering follows the review). */
class ReviewFixesTest {
    private val authed = HalClientConfig("app", initialToken = "t")

    private fun TestScope.collect(e: HalEngine, pattern: String, into: MutableList<HalEvent> = ArrayList(), errors: MutableList<Throwable> = ArrayList()): Job =
        launch {
            try {
                e.events(pattern).collect { into += it }
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                errors += t
            }
        }

    // ---- 1
    @Test
    fun `1 fast stop-start of a remote-only pattern does not hang`() = runTest {
        val conn = FakeRemoteConnection()
        val e = newEngine(conn, authed)
        val j1 = collect(e, "a.*")
        runCurrent()
        j1.cancel()
        val got = ArrayList<HalEvent>()
        val errors = ArrayList<Throwable>()
        val j2 = collect(e, "a.*", got, errors) // before the reconcile unsubscribed it
        runCurrent()
        conn.eventFlow.emit(HalEvent("a.x", "d", null))
        runCurrent()
        assertEquals(1, got.size, "second collector must be attached, not hanging")
        assertTrue(errors.isEmpty())
        assertEquals(listOf("a.*"), conn.last.userSubscribes())
        assertTrue(conn.last.userUnsubscribes().isEmpty())
        j2.cancel()
    }

    @Test
    fun `1 app subscribing to an internally subscribed pattern attaches immediately and shares the subscription`() = runTest {
        val conn = FakeRemoteConnection()
        val e = newEngine(conn, authed)
        e.connect()
        runCurrent()
        val got = ArrayList<HalEvent>()
        val j = collect(e, "system.plugins.changed", got)
        runCurrent()
        conn.eventFlow.emit(HalEvent("system.plugins.changed", "{}", null))
        runCurrent()
        assertEquals(1, got.size)
        assertEquals(SubscriptionState.Status.ACTIVE, e.subscriptionStates.value["system.plugins.changed"]?.status)

        // app unsubscribes: the engine's own subscription must stay
        j.cancel()
        runCurrent()
        assertFalse(conn.last.unsubscribeCalls.flatten().contains("system.plugins.changed"))
        // ...and the catalog trigger still works
        var describes = conn.last.executeCalls.count { it == "system.describe" }
        conn.eventFlow.emit(HalEvent("system.plugins.changed", "{}", null))
        runCurrent()
        assertEquals(describes + 1, conn.last.executeCalls.count { it == "system.describe" })
        // a second app subscription neither re-subscribes nor hangs
        val j2 = collect(e, "system.plugins.changed")
        runCurrent()
        assertEquals(1, conn.last.subscribeCalls.flatten().count { it == "system.plugins.changed" })
        j2.cancel()
    }

    // ---- 2
    @Test
    fun `2 a subscribe in flight during a token change is redone under the new token`() = runTest {
        val conn = FakeRemoteConnection()
        conn.configure = { s -> s.onSubscribe = { delay(1_000); "{}" } }
        val e = newEngine(conn, authed)
        val j = collect(e, "a.*")
        runCurrent()
        advanceTimeBy(500) // subscribe(a.*) is in flight
        e.authenticate("other")
        advanceTimeBy(10_000)
        runCurrent()
        val s = conn.last
        assertEquals(listOf("t", "other"), s.authenticateCalls)
        assertEquals(listOf("a.*", "a.*"), s.userSubscribes(), "re-subscribed after the token change")
        assertEquals(SubscriptionState.Status.ACTIVE, e.subscriptionStates.value["a.*"]?.status)
        j.cancel()
    }

    // ---- 3
    @Test
    fun `3 connection state is never left stale after concurrent reconnects`() = runBlocking {
        val conn = FakeRemoteConnection()
        val scope = kotlinx.coroutines.CoroutineScope(Dispatchers.Default + kotlinx.coroutines.SupervisorJob())
        val e = HalEngine(authed, conn, null, RemoteOnlyRouter, scope)
        e.connect()
        repeat(100) {
            conn.drop()
            conn.newSession()
        }
        val final = withTimeoutOrNull(10_000) { e.connectionState.first { it == ConnectionState.CONNECTED } }
        kotlinx.coroutines.delay(200)
        assertEquals(ConnectionState.CONNECTED, final)
        assertEquals(ConnectionState.CONNECTED, e.connectionState.value)
        e.close()
        scope.coroutineContext[Job]!!.cancel()
    }

    // ---- 4
    @Test
    fun `4 waiting for a connect that never finishes fails with ServiceUnavailable after commandTimeout`() = runTest {
        val conn = FakeRemoteConnection()
        conn.connectDelay = { awaitNever() }
        val e = newEngine(conn, HalClientConfig("app", initialToken = "t", commandTimeoutMs = 5_000))
        val d = async { runCatching { e.execute("a.b", null) }.exceptionOrNull() }
        advanceTimeBy(4_000)
        assertFalse(d.isCompleted)
        advanceTimeBy(1_500)
        val ex = d.await()
        assertIs<ServiceUnavailableException>(ex)
        assertIs<TimeoutCancellationException>(ex.cause)
    }

    @Test
    fun `4 commands do not wait for subscription replay of a new session`() = runTest {
        val conn = FakeRemoteConnection()
        conn.configure = { s -> s.onSubscribe = { delay(20_000); "{}" } }
        val router = TestRouter(legsFn = { _, _ -> EventLegs(local = true, remote = true) })
        val e = newEngine(conn, authed, FakeLocalRuntime(), router)
        val js = (1..3).map { collect(e, "p$it.*") }
        runCurrent()
        advanceTimeBy(200_000) // first session fully replayed
        conn.drop()
        runCurrent()
        val s2 = conn.newSession()
        runCurrent()
        val started = testScheduler.currentTime
        val r = e.execute("a.b", null)
        assertEquals(started, testScheduler.currentTime, "execute finished without waiting for the replay")
        assertEquals("""{"ok":true}""", r.body)
        assertTrue(e.connectionState.value != ConnectionState.CONNECTED, "ready still follows the full sequence")
        advanceTimeBy(200_000)
        assertEquals(ConnectionState.CONNECTED, e.connectionState.value)
        assertEquals(3, s2.userSubscribes().size)
        js.forEach { it.cancel() }
    }

    // ---- 5
    @Test
    fun `5 an outer withTimeout is not turned into HalTimeoutException`() = runTest {
        val conn = FakeRemoteConnection()
        conn.configure = { s -> s.onExecute = { m, _ -> if (m == "a.b") awaitNever() else HalResult("{}", null, null, false) } }
        val e = newEngine(conn, HalClientConfig("app", initialToken = "t", commandTimeoutMs = 60_000))
        val d = async { runCatching { withTimeout(1_000) { e.execute("a.b", null) } }.exceptionOrNull() }
        advanceTimeBy(1_500)
        val ex = d.await()
        assertIs<TimeoutCancellationException>(ex)
        assertFalse(ex is HalException)
    }

    // ---- 6
    @Test
    fun `6 local runtime failures are wrapped into HalException codes`() = runTest {
        val local = FakeLocalRuntime()
        val e = newEngine(null, local = local, router = LocalOnlyRouter)
        local.onExecute = { _, _, _ -> throw IllegalStateException("boom") }
        val ex = assertFailsWith<CommandFailedException> { e.execute("a.b", null) }
        assertEquals("internal_error", ex.code)
        assertEquals("boom", ex.message)
        assertIs<IllegalStateException>(ex.cause)

        local.onExecute = { _, _, _ -> throw CommandFailedException("plugin_error", "printer jam", "INTERNAL") }
        assertEquals("plugin_error", assertFailsWith<CommandFailedException> { e.execute("a.b", null) }.code)
        local.onExecute = { _, _, _ -> throw HalUnauthorizedException() }
        assertFailsWith<HalUnauthorizedException> { e.execute("a.b", null) }
    }

    // ---- 7
    @Test
    fun `7 Local with connectRemote runs now and connects in the background`() = runTest {
        val conn = FakeRemoteConnection()
        val local = FakeLocalRuntime()
        val e = newEngine(conn, authed, local, TestRouter(routeFn = { _, _ -> Route.Local("p", connectRemote = true) }))
        val r = e.execute("a.b", null)
        assertTrue(r.executedLocally)
        runCurrent()
        assertEquals(1, conn.connectCalls.get())
        assertEquals(ConnectionState.CONNECTED, e.connectionState.value)
    }

    @Test
    fun `7 a failing background connect never fails the local call`() = runTest {
        val conn = FakeRemoteConnection()
        conn.connectFailure = HalNotInstalledException()
        val e = newEngine(conn, authed, FakeLocalRuntime(), TestRouter(routeFn = { _, _ -> Route.Local(null, connectRemote = true) }))
        assertTrue(e.execute("a.b", null).executedLocally)
        runCurrent()
        assertEquals(ConnectionState.UNAVAILABLE, e.connectionState.value)
        assertTrue(e.execute("a.b", null).executedLocally)
    }

    @Test
    fun `7 router is asked again after the session is up and may switch to local`() = runTest {
        val conn = FakeRemoteConnection()
        val local = FakeLocalRuntime()
        val asked = ArrayList<RoutingState>()
        val router = TestRouter(routeFn = { _, st ->
            asked += st
            if (st.remoteCatalogJson != null) Route.Local("mine") else Route.Remote
        })
        val e = newEngine(conn, authed, local, router)
        val r = e.execute("a.b", null)
        assertTrue(r.executedLocally)
        assertEquals(2, asked.size)
        assertNull(asked[0].remoteCatalogJson)
        assertEquals(ConnectionState.CONNECTED, asked[1].connection)
        assertTrue(asked[1].remoteCatalogJson != null)
        assertEquals(listOf("mine"), local.calls.map { it.third })
        assertTrue(conn.last.executeCalls.none { it == "a.b" })
    }

    @Test
    fun `7 a second Remote answer executes remotely`() = runTest {
        val conn = FakeRemoteConnection()
        val e = newEngine(conn, authed, FakeLocalRuntime(), TestRouter(routeFn = { _, _ -> Route.Remote }))
        assertFalse(e.execute("a.b", null).executedLocally)
        assertEquals(1, conn.last.executeCalls.count { it == "a.b" })
    }

    // ---- 8
    @Test
    fun `8 a token produced by a rejection-triggered renewal that is rejected before acceptance stops the renewals`() = runTest {
        val conn = FakeRemoteConnection()
        conn.configure = { s ->
            s.onRequestToken = { tokenBody("t${s.requestTokenCalls.get()}") }
            s.onExecute = { m, _ -> if (m == "a.b") throw HalUnauthorizedException() else HalResult("{}", null, null, false) }
            s.onAuthenticate = { if (it == "t1") """{"authenticated":true}""" else throw HalUnauthorizedException() }
        }
        val e = newEngine(conn, HalClientConfig("app", serviceKey = CountingKey()))
        assertFailsWith<HalUnauthorizedException> { e.execute("a.b", null) }
        assertEquals(2, conn.last.requestTokenCalls.get(), "t1 initially, t2 after the rejection, never a t3")
        assertEquals(AuthState.EXPIRED, e.authState.value)
    }

    private fun TestScope.controller(requester: suspend (String) -> String, config: HalClientConfig = HalClientConfig("app", serviceKey = CountingKey())) =
        AuthController(config, kotlinx.coroutines.CoroutineScope(backgroundScope.coroutineContext + kotlinx.coroutines.SupervisorJob(backgroundScope.coroutineContext[Job])), { testScheduler.currentTime }, true, requester, { false }, { })

    @Test
    fun `8 noteTokenAccepted re-enables automatic renewal for a later rejection`() = runTest {
        var n = 0
        val c = controller({ tokenBody("tok${++n}") })
        c.ensureValidToken() // tok1
        assertTrue(c.handleUnauthorized("tok1")) // rejection-triggered -> tok2
        assertEquals("tok2", c.token?.token)
        c.noteTokenAccepted("tok2")
        testScheduler.advanceTimeBy(10_000)
        assertTrue(c.handleUnauthorized("tok2"), "tok2 proved itself; its revocation earns a renewal")
        assertEquals("tok3", c.token?.token)
        // without acceptance the next rejection is final
        testScheduler.advanceTimeBy(10_000)
        assertFalse(c.handleUnauthorized("tok3"))
        assertEquals(AuthState.EXPIRED, c.state.value)
        assertEquals(3, n)
    }

    @Test
    fun `8 successful commands and subscribes clear the marker in the engine`() = runTest {
        val conn = FakeRemoteConnection()
        var reject = 1
        conn.configure = { s ->
            s.onRequestToken = { tokenBody("t${s.requestTokenCalls.get()}") }
            s.onExecute = { m, _ -> if (m == "a.b" && reject-- > 0) throw HalUnauthorizedException() else HalResult("{}", null, null, false) }
        }
        val e = newEngine(conn, HalClientConfig("app", serviceKey = CountingKey()))
        e.execute("a.b", null) // t1 rejected -> t2 accepted
        advanceTimeBy(10_000)
        conn.last.onExecute = { m, _ -> if (m == "a.b" && reject-- > 0) throw HalUnauthorizedException() else HalResult("{}", null, null, false) }
        reject = 1
        e.execute("a.b", null) // later rejection of t2 renews again
        assertEquals("t3", e.token?.token)
        assertEquals(AuthState.AUTHENTICATED, e.authState.value)
    }

    // ---- 9
    @Test
    fun `9 DENIED does not block a usable token and a service key may renew silently later`() = runTest {
        val conn = FakeRemoteConnection()
        conn.configure = { s -> s.onRequestToken = { throw CommandFailedException("invalid_key", "bad key") } }
        val store = InMemoryTokenStore().apply { save(TokenInfo("kept", listOf("*"), 60_000)) }
        val key = CountingKey()
        val e = newEngine(conn, HalClientConfig("app", serviceKey = key, tokenStore = store))
        assertFailsWith<CommandFailedException> { e.requestToken() }
        assertEquals(AuthState.DENIED, e.authState.value)

        // the held token is still good
        assertEquals("""{"ok":true}""", e.execute("a.b", null).body)
        assertEquals(1, key.calls)

        // after expiry, with the provider able to sign again, renewal is silent
        advanceTimeBy(70_000)
        conn.last.onRequestToken = { tokenBody("renewed") }
        e.execute("a.b", null)
        assertEquals(2, key.calls)
        assertEquals("renewed", e.token?.token)
        assertEquals(AuthState.AUTHENTICATED, e.authState.value)
    }

    @Test
    fun `9 a refused key is not hammered by every command`() = runTest {
        val conn = FakeRemoteConnection()
        conn.configure = { s -> s.onRequestToken = { throw CommandFailedException("key_expired", "expired key") } }
        val key = CountingKey()
        val e = newEngine(conn, HalClientConfig("app", serviceKey = key))
        assertFailsWith<CommandFailedException> { e.execute("a.b", null) }
        repeat(5) { assertFailsWith<HalUnauthorizedException> { e.execute("a.b", null) } }
        assertEquals(1, key.calls)
        advanceTimeBy(6_000)
        assertFailsWith<CommandFailedException> { e.execute("a.b", null) }
        assertEquals(2, key.calls)
    }

    @Test
    fun `9 autoRequestToken alone never reopens a dialog while DENIED, even without a token`() = runTest {
        val conn = FakeRemoteConnection()
        conn.configure = { s -> s.onRequestToken = { throw CommandFailedException("user_denied", "no") } }
        val e = newEngine(conn, HalClientConfig("app", autoRequestToken = true))
        assertFailsWith<CommandFailedException> { e.execute("a.b", null) }
        advanceTimeBy(60_000)
        assertFailsWith<HalUnauthorizedException> { e.execute("a.b", null) }
        assertEquals(1, conn.last.requestTokenCalls.get())
    }

    // ---- 10
    @Test
    fun `10 adopt during an in-flight renewal wins over the late result`() = runTest {
        val gate = CompletableDeferred<String>()
        val store = InMemoryTokenStore()
        val c = controller({ gate.await() }, HalClientConfig("app", serviceKey = CountingKey(), tokenStore = store))
        val d = async { runCatching { c.requestToken() }.exceptionOrNull() }
        runCurrent()
        c.adopt("mine")
        gate.complete(tokenBody("late"))
        runCurrent()
        assertIs<HalCancelledException>(d.await())
        assertEquals("mine", c.token?.token)
        assertEquals("mine", store.load()?.token)
        assertEquals(AuthState.AUTHENTICATING, c.state.value)
    }

    @Test
    fun `10 clear during an in-flight renewal is not resurrected`() = runTest {
        val gate = CompletableDeferred<String>()
        val store = InMemoryTokenStore()
        val c = controller({ gate.await() }, HalClientConfig("app", serviceKey = CountingKey(), tokenStore = store))
        val d = async { runCatching { c.requestToken() }.exceptionOrNull() }
        runCurrent()
        c.clear()
        gate.complete(tokenBody("late"))
        runCurrent()
        assertIs<HalCancelledException>(d.await())
        assertNull(c.token)
        assertNull(store.load())
        assertEquals(AuthState.UNAUTHENTICATED, c.state.value)
    }
}
