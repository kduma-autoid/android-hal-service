@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.duma.android.hal.client.core

import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EventsEngineTest {
    private fun hybrid() = TestRouter(legsFn = { _, _ -> EventLegs(local = true, remote = true) })

    private fun TestScope.collect(e: HalEngine, pattern: String, into: MutableList<HalEvent>, errors: MutableList<Throwable> = ArrayList()): Job =
        launch {
            try {
                e.events(pattern).collect { into += it }
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                errors += t
            }
        }

    private val authed = HalClientConfig("app", initialToken = "t")

    @Test
    fun `listeners are ref-counted - first subscribes, last unsubscribes`() = runTest {
        val conn = FakeRemoteConnection()
        val e = newEngine(conn, authed)
        val a = ArrayList<HalEvent>()
        val b = ArrayList<HalEvent>()
        val j1 = collect(e, "scanner.*", a)
        runCurrent()
        val j2 = collect(e, "scanner.*", b)
        runCurrent()
        assertEquals(listOf("scanner.*"), conn.last.userSubscribes())
        conn.eventFlow.emit(HalEvent("scanner.onScan", "{\"c\":1}", "sunmi"))
        runCurrent()
        assertEquals(1, a.size)
        assertEquals(1, b.size)
        assertEquals("sunmi", a[0].source)

        j1.cancel()
        runCurrent()
        assertTrue(conn.last.userUnsubscribes().isEmpty())
        j2.cancel()
        runCurrent()
        assertEquals(listOf("scanner.*"), conn.last.userUnsubscribes())
        assertTrue(e.subscriptionStates.value.isEmpty())
    }

    @Test
    fun `concurrent registrations share one subscribe`() = runTest {
        val conn = FakeRemoteConnection()
        conn.configure = { s -> s.onSubscribe = { delay(500); "{}" } }
        val e = newEngine(conn, authed)
        val jobs = (1..4).map { collect(e, "x.y", ArrayList()) }
        runCurrent()
        testScheduler.advanceTimeBy(2_000)
        runCurrent()
        assertEquals(listOf("x.y"), conn.last.userSubscribes())
        assertEquals(SubscriptionState.Status.ACTIVE, e.subscriptionStates.value["x.y"]?.status)
        jobs.forEach { it.cancel() }
    }

    @Test
    fun `patterns and source filters decide delivery`() = runTest {
        val conn = FakeRemoteConnection()
        val e = newEngine(conn, authed)
        val exact = ArrayList<HalEvent>()
        val pinned = ArrayList<HalEvent>()
        val all = ArrayList<HalEvent>()
        val js = listOf(
            collect(e, "scanner.onScan", exact),
            collect(e, "scanner.onScan@inner", pinned),
            collect(e, "*", all),
        )
        runCurrent()
        conn.eventFlow.emit(HalEvent("scanner.onScan", "1", "inner"))
        conn.eventFlow.emit(HalEvent("scanner.onScan", "2", "outer"))
        conn.eventFlow.emit(HalEvent("printer.status", "3", null))
        runCurrent()
        assertEquals(listOf("1", "2"), exact.map { it.data })
        assertEquals(listOf("1"), pinned.map { it.data })
        assertEquals(3, all.size)
        js.forEach { it.cancel() }
    }

    @Test
    fun `local leg runs immediately without connection or token, remote leg attaches after auth`() = runTest {
        val conn = FakeRemoteConnection()
        val local = FakeLocalRuntime()
        val e = newEngine(conn, HalClientConfig("app"), local, hybrid())
        val got = ArrayList<HalEvent>()
        val j = collect(e, "scanner.*", got)
        runCurrent()

        local.eventFlow.emit(HalEvent("scanner.onScan", "local", "mine"))
        runCurrent()
        assertEquals(listOf("local"), got.map { it.data })
        // connected, but no token and no way to get one: the remote leg stays pending, flow keeps running
        assertEquals(SubscriptionState.Status.PENDING_REMOTE, e.subscriptionStates.value["scanner.*"]?.status)
        assertEquals(SubscriptionState.RemoteLeg.PENDING, e.subscriptionStates.value["scanner.*"]?.remoteLeg)
        assertTrue(conn.sessionList.isEmpty() || conn.last.userSubscribes().isEmpty())

        e.requestToken()
        runCurrent()
        assertEquals(SubscriptionState.Status.ACTIVE, e.subscriptionStates.value["scanner.*"]?.status)
        assertEquals(listOf("scanner.*"), conn.last.userSubscribes())
        conn.eventFlow.emit(HalEvent("scanner.onScan", "remote", "hal-plugin"))
        runCurrent()
        assertEquals(listOf("local", "remote"), got.map { it.data })
        assertEquals("hal-plugin", got[1].source)
        j.cancel()
    }

    @Test
    fun `local only router works with no remote connection at all`() = runTest {
        val local = FakeLocalRuntime()
        val e = newEngine(null, local = local, router = LocalOnlyRouter)
        val got = ArrayList<HalEvent>()
        val j = collect(e, "*", got)
        runCurrent()
        local.eventFlow.emit(HalEvent("a.b", "d", "s"))
        runCurrent()
        assertEquals(1, got.size)
        assertEquals(SubscriptionState.Status.LOCAL_ONLY, e.subscriptionStates.value["*"]?.status)
        j.cancel()
    }

    @Test
    fun `remote events honour the router dedup hook`() = runTest {
        val conn = FakeRemoteConnection()
        val local = FakeLocalRuntime()
        val router = TestRouter(
            legsFn = { _, _ -> EventLegs(true, true) },
            accept = { ev, _ -> ev.source != "mine" },
        )
        val e = newEngine(conn, authed, local, router)
        val got = ArrayList<HalEvent>()
        val j = collect(e, "a.*", got)
        runCurrent()
        conn.eventFlow.emit(HalEvent("a.x", "dup", "mine"))
        conn.eventFlow.emit(HalEvent("a.x", "other", "theirs"))
        runCurrent()
        assertEquals(listOf("other"), got.map { it.data })
        j.cancel()
    }

    @Test
    fun `permission denial fails a remote-only flow but only degrades a hybrid one`() = runTest {
        val conn = FakeRemoteConnection()
        conn.configure = { s -> s.onSubscribe = { throw HalForbiddenException("No permission to subscribe: ${it.first()}") } }
        val local = FakeLocalRuntime()
        var legs = EventLegs(local = false, remote = true)
        val e = newEngine(conn, authed, local, TestRouter(legsFn = { _, _ -> legs }))

        val errors = ArrayList<Throwable>()
        val j1 = collect(e, "secret.*", ArrayList(), errors)
        runCurrent()
        assertTrue(errors.single() is HalForbiddenException, errors.toString())
        assertTrue(e.subscriptionStates.value.isEmpty())
        j1.cancel()

        legs = EventLegs(local = true, remote = true)
        val got = ArrayList<HalEvent>()
        val errors2 = ArrayList<Throwable>()
        val j2 = collect(e, "secret.*", got, errors2)
        runCurrent()
        assertTrue(errors2.isEmpty())
        val st = e.subscriptionStates.value["secret.*"]!!
        assertEquals(SubscriptionState.Status.PARTIAL, st.status)
        assertEquals(listOf("secret.*"), st.deniedNames)
        assertEquals(SubscriptionState.RemoteLeg.DENIED, st.remoteLeg)
        local.eventFlow.emit(HalEvent("secret.x", "l", null))
        // an event that sneaks in through some other (internal) subscription must not reach the denied pattern's remote leg
        conn.eventFlow.emit(HalEvent("secret.x", "r", null))
        runCurrent()
        assertEquals(listOf("l"), got.map { it.data })
        j2.cancel()
    }

    @Test
    fun `remote-only flow fails when HAL is not installed and unavailable is reported for hybrid`() = runTest {
        val conn = FakeRemoteConnection()
        conn.connectFailure = HalNotInstalledException()
        val local = FakeLocalRuntime()
        var legs = EventLegs(local = false, remote = true)
        val e = newEngine(conn, authed, local, TestRouter(legsFn = { _, _ -> legs }))
        val errors = ArrayList<Throwable>()
        val j1 = collect(e, "a.*", ArrayList(), errors)
        runCurrent()
        assertTrue(errors.single() is HalNotInstalledException)
        j1.cancel()

        legs = EventLegs(true, true)
        val got = ArrayList<HalEvent>()
        val j2 = collect(e, "b.*", got)
        runCurrent()
        assertEquals(SubscriptionState.RemoteLeg.UNAVAILABLE, e.subscriptionStates.value["b.*"]?.remoteLeg)
        local.eventFlow.emit(HalEvent("b.x", "ok", null))
        runCurrent()
        assertEquals(1, got.size)
        j2.cancel()
    }

    @Test
    fun `a router that offers no leg fails the flow`() = runTest {
        val e = newEngine(FakeRemoteConnection(), authed, router = TestRouter(legsFn = { _, _ -> EventLegs(false, false) }))
        val errors = ArrayList<Throwable>()
        val j = collect(e, "a.*", ArrayList(), errors)
        runCurrent()
        assertTrue(errors.single() is ServiceUnavailableException)
        j.cancel()
    }

    // (b) the service drops a session's subscriptions when its token changes
    @Test
    fun `subscriptions are restored on the same session after authenticating with a different token`() = runTest {
        val conn = FakeRemoteConnection()
        val e = newEngine(conn, authed)
        val got = ArrayList<HalEvent>()
        val j = collect(e, "a.*", got)
        runCurrent()
        val s = conn.last
        assertEquals(listOf("a.*"), s.userSubscribes())

        e.authenticate("other-token")
        runCurrent()
        assertEquals(listOf("t", "other-token"), s.authenticateCalls)
        assertEquals(listOf("a.*", "a.*"), s.userSubscribes()) // replayed on the SAME session
        assertEquals(1, conn.sessionList.size)
        assertEquals(SubscriptionState.Status.ACTIVE, e.subscriptionStates.value["a.*"]?.status)
        conn.eventFlow.emit(HalEvent("a.x", "d", null))
        runCurrent()
        assertEquals(1, got.size)
        j.cancel()
    }

    // (c) invalidation keeps the desired set and re-subscribes after a valid token is back
    @Test
    fun `invalidation keeps listeners and re-subscribes once a token is authenticated again`() = runTest {
        val conn = FakeRemoteConnection()
        val e = newEngine(conn, authed)
        val got = ArrayList<HalEvent>()
        val j = collect(e, "a.*", got)
        runCurrent()
        val s = conn.last
        assertEquals(listOf("a.*"), s.userSubscribes())

        s.invalidationFlow.emit("token_revoked")
        runCurrent()
        // no renewal possible: EXPIRED, remote leg pending, listener still registered
        assertEquals(AuthState.EXPIRED, e.authState.value)
        assertEquals(SubscriptionState.Status.PENDING_REMOTE, e.subscriptionStates.value["a.*"]?.status)
        assertTrue(!j.isCompleted)
        conn.eventFlow.emit(HalEvent("a.x", "stale", null))
        runCurrent()
        assertTrue(got.isEmpty(), "no remote delivery while the session has no valid subscription")

        // the app supplies a new token -> the desired set is replayed
        e.authenticate("fresh")
        runCurrent()
        assertEquals(listOf("a.*", "a.*"), s.userSubscribes())
        assertEquals(SubscriptionState.Status.ACTIVE, e.subscriptionStates.value["a.*"]?.status)
        conn.eventFlow.emit(HalEvent("a.x", "live", null))
        runCurrent()
        assertEquals(listOf("live"), got.map { it.data })
        j.cancel()
    }

    @Test
    fun `invalidation with automatic renewal re-subscribes by itself`() = runTest {
        val conn = FakeRemoteConnection()
        conn.configure = { s -> s.onRequestToken = { tokenBody("r${s.requestTokenCalls.get()}") } }
        val e = newEngine(conn, HalClientConfig("app", serviceKey = CountingKey()))
        val j = collect(e, "a.*", ArrayList())
        runCurrent()
        val s = conn.last
        assertEquals(listOf("a.*"), s.userSubscribes())
        s.invalidationFlow.emit("token_expired")
        runCurrent()
        assertEquals(listOf("r1", "r2"), s.authenticateCalls)
        assertEquals(listOf("a.*", "a.*"), s.userSubscribes())
        assertEquals(SubscriptionState.Status.ACTIVE, e.subscriptionStates.value["a.*"]?.status)
        j.cancel()
    }

    @Test
    fun `local runtime is told which patterns have an active local leg`() = runTest {
        val conn = FakeRemoteConnection()
        val local = FakeLocalRuntime()
        val router = TestRouter(legsFn = { p, _ ->
            when {
                p.startsWith("r.") -> EventLegs(local = false, remote = true)
                else -> EventLegs(local = true, remote = p.startsWith("h."))
            }
        })
        val e = newEngine(conn, authed, local, router)
        val j1 = collect(e, "scanner.*", ArrayList())
        runCurrent()
        assertEquals(setOf("scanner.*"), local.interest.last())
        val j2 = collect(e, "h.x", ArrayList())
        val j3 = collect(e, "r.y", ArrayList()) // remote only: not part of the interest
        val j4 = collect(e, "system.plugins.changed", ArrayList()) // internal namespace excluded
        runCurrent()
        assertEquals(setOf("scanner.*", "h.x"), local.interest.last())
        j1.cancel()
        runCurrent()
        assertEquals(setOf("h.x"), local.interest.last())
        val before = local.interest.size
        j3.cancel()
        runCurrent()
        assertEquals(before, local.interest.size, "unchanged sets are not re-sent")
        e.close()
        assertEquals(emptySet(), local.interest.last())
        listOf(j2, j4).forEach { it.cancel() }
    }
}
