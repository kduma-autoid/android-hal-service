package dev.duma.android.hal.client.embedded

import dev.duma.android.hal.client.core.CommandFailedException
import dev.duma.android.hal.client.core.HalException
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.InterfaceBinding
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HardeningTest {

    private fun simple(id: String, vararg events: String) =
        FakePlugin(id, capabilities = listOf(id), methods = listOf("$id.go"), events = events.toList())

    private class Obs : RemoteObserver {
        val availability = mutableListOf<Boolean>()
        override fun onEvent(eventName: String, jsonData: String) {}
        override fun onAvailabilityChanged(available: Boolean) { availability += available }
    }

    // (a) attachClient

    @Test
    fun `implicit local leases live while any client is attached`() = runBlocking {
        val p = simple("p.one")
        val h = host(reg(p))
        val c1 = h.attachClient()
        val c2 = h.attachClient()
        h.execute("p.one.go", null, null)
        c1.close()
        assertEquals(0, p.disposeCount)
        c2.close()
        assertEquals(1, p.disposeCount)
    }

    // (b) ownershipReleased in the catalog

    @Test
    fun `catalog reports ownershipReleased and republishes on release and reclaim`() = runBlocking {
        val p = simple("p.one")
        val h = host(reg(p, PluginExposure.SHARED))
        val seen = mutableListOf<Boolean>()
        assertFalse(h.catalog.value.plugins.single().ownershipReleased)
        h.releaseOwnership("p.one")
        seen += h.catalog.value.plugins.single().ownershipReleased
        h.reclaimOwnership("p.one")
        seen += h.catalog.value.plugins.single().ownershipReleased
        h.releaseOwnershipAndAwait("p.one")
        seen += h.catalog.value.plugins.single().ownershipReleased
        assertEquals(listOf(true, false, true), seen)
    }

    // (c) event interest

    @Test
    fun `event interest activates exactly the plugins declaring matching events and releases the rest`() = runBlocking {
        val a = simple("e.a", "e.a.evt")
        val b = simple("e.b", "e.b.evt")
        val c = simple("e.c")
        val h = host(reg(a), reg(b), reg(c))
        h.setEventInterest(setOf("e.a.*"))
        assertEquals(listOf(1, 0, 0), listOf(a, b, c).map { it.initCount })
        h.setEventInterest(setOf("e.b.evt@e.b"))
        assertEquals(1, a.disposeCount)
        assertEquals(1, b.initCount)
        h.setEventInterest(setOf("e.b.evt@someone.else"))
        assertEquals(1, b.disposeCount, "source part must match too")
        h.setEventInterest(setOf("*"))
        assertEquals(listOf(2, 2, 0), listOf(a, b, c).map { it.initCount })
        h.setEventInterest(emptySet())
        assertEquals(listOf(2, 2), listOf(a, b).map { it.disposeCount })
    }

    @Test
    fun `interest is not restored for a released plugin until reclaim`() = runBlocking {
        val a = simple("e.a", "e.a.evt")
        val h = host(reg(a, PluginExposure.SHARED))
        h.setEventInterest(setOf("e.a.evt"))
        h.releaseOwnershipAndAwait("e.a")
        assertEquals(1, a.disposeCount)
        h.setEventInterest(setOf("e.a.evt", "x"))
        assertEquals(1, a.initCount)
        h.reclaimOwnership("e.a")
        assertEquals(2, a.initCount)
    }

    // 1 context calls never reclaim

    @Test
    fun `context calls do not reclaim a released plugin and treat it as unavailable`() = runBlocking {
        val a = simple("c.a")
        val b = simple("c.b")
        val h = host(reg(a), reg(b, PluginExposure.SHARED))
        h.execute("c.b.go", null, null)
        h.releaseOwnership("c.b")
        assertEquals(1, b.disposeCount)
        h.execute("c.a.go", null, null)
        val r = a.ctx.execute("c.b.go", "{}")
        assertTrue(r is CommandResult.Failure && r.type == CommandResult.ErrorType.UNAVAILABLE, r.toString())
        assertEquals(1, b.initCount, "no second copy was started")
        // The router-driven path may reclaim.
        h.execute("c.b.go", null, null)
        assertEquals(2, b.initCount)
    }

    @Test
    fun `interface resolution from a plugin context skips released providers`() = runBlocking {
        val definer = FakePlugin("interface.light", defines = listOf(demoContract))
        fun prov(id: String, prio: Int) = FakePlugin(id, interfaces = listOf(InterfaceBinding("light", prio)))
        val hi = prov("l.hi", 10)
        val lo = prov("l.lo", 1)
        val caller = simple("c.a")
        val h = host(reg(definer), reg(hi, PluginExposure.SHARED), reg(lo), reg(caller))
        h.execute("light.on", null, null)
        assertEquals(1, hi.initCount)
        h.releaseOwnership("l.hi")
        h.execute("c.a.go", null, null)
        val viaContext = caller.ctx.executeInterface("light", null, "light.on", "{}") as CommandResult.Success
        assertEquals("l.lo", viaContext.provider)
        assertEquals(1, hi.initCount)
    }

    // 2 dependency leases

    @Test
    fun `dependency lease is released when the calling generation is disposed`() = runBlocking {
        val a = simple("d.a")
        val b = simple("d.b")
        a.handler = { self, _, _ -> self.ctx.execute("d.b.go", "{}") }
        val h = host(reg(a, PluginExposure.SHARED), reg(b))
        val remote = h.acquire("d.a", LeaseOwner.REMOTE)
        assertTrue(remote.execute("d.a.go", "{}") is CommandResult.Success)
        assertEquals(1, b.initCount)
        assertEquals(0, b.disposeCount, "kept while A runs")
        remote.release()
        assertEquals(1, a.disposeCount)
        assertEquals(1, b.disposeCount, "B went with A")
    }

    @Test
    fun `dependency cycles are collected`() = runBlocking {
        val a = FakePlugin("d.a", capabilities = listOf("d.a"), methods = listOf("d.a.go", "d.a.back"))
        val b = simple("d.b")
        a.handler = { self, m, _ -> if (m == "d.a.go") self.ctx.execute("d.b.go", "{}") else CommandResult.Success("{}") }
        b.handler = { self, _, _ -> self.ctx.execute("d.a.back", "{}") }
        val h = host(reg(a), reg(b))
        val session = h.attachClient()
        h.execute("d.a.go", null, null)
        assertEquals(1, b.initCount)
        session.close()
        assertEquals(1, a.disposeCount)
        assertEquals(1, b.disposeCount)
    }

    // 3 dead leases + observer notice

    @Test
    fun `force dispose kills remote leases and tells remote observers`() = runBlocking {
        val a = simple("r.a")
        val h = host(reg(a, PluginExposure.SHARED))
        val obs = Obs()
        h.addRemoteObserver("r.a", obs)
        val lease = h.acquire("r.a", LeaseOwner.REMOTE)
        h.releaseOwnershipAndAwait("r.a")
        assertEquals(listOf(false), obs.availability)
        assertFalse(lease.isActive)
        val r = lease.execute("r.a.go", "{}")
        assertTrue(r is CommandResult.Failure && r.code == "unavailable")
        val again = h.acquire("r.a", LeaseOwner.REMOTE)
        assertEquals(listOf(false, true), obs.availability, "told when it is back")
        again.release()
    }

    // 4 in flight

    @Test
    fun `dispose waits for running executions`() {
        val main = ExecutorMainThread()
        try {
            val p = simple("f.a")
            val started = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            p.handler = { _, _, _ -> started.complete(Unit); gate.await(); CommandResult.Success("{}") }
            val h = host(reg(p), mainThread = main)
            runBlocking {
                val job = launch(Dispatchers.Default) { h.execute("f.a.go", null, null) }
                started.await()
                h.releaseLocalLeases()
                main.drain()
                assertEquals(0, p.disposeCount, "still running")
                // A new call on a draining instance is refused rather than racing the dispose.
                gate.complete(Unit)
                job.join()
                main.drain()
                assertEquals(1, p.disposeCount)
            }
        } finally {
            main.shutdown()
        }
    }

    @Test
    fun `dispose gives up after the timeout`() {
        val main = ExecutorMainThread()
        try {
            val p = simple("f.a")
            val started = CompletableDeferred<Unit>()
            p.handler = { _, _, _ -> started.complete(Unit); CompletableDeferred<Unit>().await(); CommandResult.Success("{}") }
            val h = EmbeddedPluginHost(app(), listOf(reg(p)), main, emptyMap(), disposeTimeoutMs = 150)
            runBlocking {
                val job = launch(Dispatchers.Default) { runCatching { h.execute("f.a.go", null, null) } }
                started.await()
                h.releaseLocalLeases()
                main.drain()
                assertEquals(0, p.disposeCount)
                val deadline = System.currentTimeMillis() + 5000
                while (p.disposeCount == 0 && System.currentTimeMillis() < deadline) { kotlinx.coroutines.delay(20); main.drain() }
                assertEquals(1, p.disposeCount)
                job.cancel()
            }
        } finally {
            main.shutdown()
        }
    }

    @Test
    fun `an awaited release returns only after running executions drained and the plugin was disposed`() {
        val main = ExecutorMainThread()
        try {
            val p = simple("f.a")
            val started = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            p.handler = { _, _, _ -> started.complete(Unit); gate.await(); CommandResult.Success("{}") }
            val h = host(reg(p, PluginExposure.SHARED), mainThread = main)
            runBlocking {
                val job = launch(Dispatchers.Default) { runCatching { h.execute("f.a.go", null, null) } }
                started.await()
                val returned = java.util.concurrent.atomic.AtomicBoolean(false)
                val release = launch(Dispatchers.Default) { h.releaseOwnershipAndAwait("f.a"); returned.set(true) }
                // The release has been requested, but the execution still runs: not confirmed yet.
                val until = System.currentTimeMillis() + 300
                while (System.currentTimeMillis() < until) { main.drain(); kotlinx.coroutines.delay(20) }
                assertFalse(returned.get())
                assertEquals(0, p.disposeCount)
                gate.complete(Unit)
                release.join()
                assertEquals(1, p.disposeCount, "it returned only after dispose ran")
                job.join()
            }
        } finally {
            main.shutdown()
        }
    }

    @Test
    fun `awaited handover keeps draining after the ordinary dispose timeout`() {
        val main = ExecutorMainThread()
        try {
            val p = simple("f.a")
            val started = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            p.handler = { _, _, _ -> started.complete(Unit); gate.await(); CommandResult.Success("{}") }
            val h = EmbeddedPluginHost(app(), listOf(reg(p, PluginExposure.SHARED)), main, emptyMap(), disposeTimeoutMs = 150)
            runBlocking {
                val job = launch(Dispatchers.Default) { runCatching { h.execute("f.a.go", null, null) } }
                started.await()
                assertEquals(null, kotlinx.coroutines.withTimeoutOrNull(300) { h.releaseOwnershipAndAwait("f.a") })
                assertEquals(0, p.disposeCount)
                gate.complete(Unit)
                job.join()
                h.releaseOwnershipAndAwait("f.a")
                assertEquals(1, p.disposeCount)
            }
        } finally {
            main.shutdown()
        }
    }

    @Test
    fun `concurrent callers share one client lease and never run on a disposed instance`() {
        val main = ExecutorMainThread()
        try {
            val p = simple("f.a")
            val h = host(reg(p), mainThread = main)
            val session = h.attachClient()
            runBlocking {
                val jobs = (1..20).map { launch(Dispatchers.Default) { h.execute("f.a.go", null, null) } }
                jobs.forEach { it.join() }
            }
            main.drain()
            assertEquals(1, p.initCount)
            assertEquals(0, p.disposeCount)
            session.close()
            main.drain()
            assertEquals(1, p.disposeCount)
        } finally {
            main.shutdown()
        }
    }

    // 5 serialized publishing

    @Test
    fun `concurrent availability changes leave catalog and observers consistent`() = runBlocking {
        val a = simple("s.a")
        val h = host(reg(a, PluginExposure.SHARED))
        val lease = h.acquire("s.a", LeaseOwner.LOCAL)
        val obs = Obs()
        h.addRemoteObserver("s.a", obs)
        val ctx = a.ctx
        val start = CountDownLatch(1)
        val threads = (0 until 4).map { t ->
            thread {
                start.await()
                repeat(300) { i -> ctx.setPluginAvailable((i + t) % 2 == 0) }
            }
        }
        start.countDown()
        threads.forEach { it.join() }
        val finalState = h.isAvailable("s.a")
        assertEquals(finalState, h.catalog.value.plugins.single().available, "catalog matches the final state")
        assertEquals(finalState, obs.availability.last(), "last notification matches the final state")
        assertTrue(obs.availability.zipWithNext().all { (x, y) -> x != y }, "no duplicate or reordered-away notifications")
        lease.release()
    }

    // 6 guarded getters

    @Test
    fun `a throwing version getter does not crash the host`() = runBlocking {
        val definer = FakePlugin("interface.light", defines = listOf(demoContract))
        val bad = object : FakePlugin("l.bad", interfaces = listOf(InterfaceBinding("light", 1))) {
            override val version: Int get() = error("no version")
        }
        val h = host(reg(definer), reg(bad))
        assertEquals(1, h.catalog.value.plugins.first { it.pluginId == "l.bad" }.version)
        assertEquals("l.bad", h.execute("light.on", null, null).provider)
    }

    // 7 awaited release that spares a live REMOTE lease (HAL activated this copy meanwhile)

    @Test
    fun `release unless remote leased skips a copy HAL holds a live lease on, and releases one it does not`() = runBlocking {
        val leased = simple("u.a")
        val free = simple("u.b")
        val h = host(reg(leased, PluginExposure.SHARED), reg(free, PluginExposure.SHARED))
        h.execute("u.b.go", null, null)
        val lease = h.acquire("u.a", LeaseOwner.REMOTE)
        assertEquals(1, leased.initCount)

        assertFalse(h.releaseOwnershipUnlessRemoteLeased("u.a"), "HAL's lease is fresher than any catalog")
        assertEquals(0, leased.disposeCount)
        assertTrue(lease.isActive)
        assertFalse(h.catalog.value.plugins.first { it.pluginId == "u.a" }.ownershipReleased)

        assertTrue(h.releaseOwnershipUnlessRemoteLeased("u.b"))
        assertEquals(1, free.disposeCount, "returned only after the instance was disposed")
        assertTrue(h.catalog.value.plugins.first { it.pluginId == "u.b" }.ownershipReleased)

        // Once HAL lets go, the same call releases it.
        lease.release()
        assertTrue(h.releaseOwnershipUnlessRemoteLeased("u.a"))
        assertEquals(1, leased.disposeCount)
        assertFalse(h.releaseOwnershipUnlessRemoteLeased("nobody"), "unknown plugin: nothing to release")
    }

    @Test
    fun `a private plugin is never released by the lease-aware release either`() = runBlocking {
        val p = simple("u.p")
        val h = host(reg(p))
        h.execute("u.p.go", null, null)
        assertFalse(h.releaseOwnershipUnlessRemoteLeased("u.p"))
        assertEquals(0, p.disposeCount)
    }

    @Test
    fun `a release that another path started and that is still draining is waited for, not skipped`() {
        val main = ExecutorMainThread()
        try {
            val p = simple("f.a")
            val started = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            p.handler = { _, _, _ -> started.complete(Unit); gate.await(); CommandResult.Success("{}") }
            val h = host(reg(p, PluginExposure.SHARED), mainThread = main)
            runBlocking {
                val job = launch(Dispatchers.Default) { runCatching { h.execute("f.a.go", null, null) } }
                started.await()
                // Fire-and-forget release (HAL hand-over, ...): the flag flips now, dispose comes later.
                h.releaseOwnership("f.a")
                assertTrue(h.catalog.value.plugins.single().ownershipReleased)
                assertEquals(0, p.disposeCount, "the catalog says released while the instance still holds the device")

                val returned = java.util.concurrent.atomic.AtomicBoolean(false)
                val again = launch(Dispatchers.Default) { assertTrue(h.releaseOwnershipUnlessRemoteLeased("f.a")); returned.set(true) }
                val until = System.currentTimeMillis() + 300
                while (System.currentTimeMillis() < until) { main.drain(); kotlinx.coroutines.delay(20) }
                assertFalse(returned.get(), "the second release must wait for the dispose that is under way")
                gate.complete(Unit)
                again.join()
                assertEquals(1, p.disposeCount, "it returned only after dispose ran")
                job.join()

                // Settled: a further release is a cheap no-op (nothing republished, no waiter left behind).
                val before = h.catalog.value
                assertTrue(h.releaseOwnershipUnlessRemoteLeased("f.a"))
                main.drain()
                assertTrue(before === h.catalog.value, "nothing was republished")
                assertEquals(0, h.pendingDisposeWaiters("f.a"))
            }
        } finally {
            main.shutdown()
        }
    }

    @Test
    fun `a caller cancelled while waiting for the dispose leaves no waiter behind`() {
        val main = ExecutorMainThread()
        try {
            val p = simple("f.a")
            val started = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            p.handler = { _, _, _ -> started.complete(Unit); gate.await(); CommandResult.Success("{}") }
            val h = host(reg(p, PluginExposure.SHARED), mainThread = main)
            runBlocking {
                val job = launch(Dispatchers.Default) { runCatching { h.execute("f.a.go", null, null) } }
                started.await()
                val waiter = launch(Dispatchers.Default) { h.releaseOwnershipAndAwait("f.a") }
                val until = System.currentTimeMillis() + 200
                while (System.currentTimeMillis() < until) { main.drain(); kotlinx.coroutines.delay(20) }
                assertEquals(1, h.pendingDisposeWaiters("f.a"))
                waiter.cancelAndJoin()
                assertEquals(0, h.pendingDisposeWaiters("f.a"))
                gate.complete(Unit)
                job.join()
            }
        } finally {
            main.shutdown()
        }
    }

    /** A release that waits for a draining dispose, then [reclaim] ends it: the waiter must return, not wait out its timeout. */
    private fun reclaimEndsAWaitingRelease(reclaim: (EmbeddedPluginHost) -> Unit) {
        val main = ExecutorMainThread()
        try {
            val p = simple("f.a")
            val started = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            p.handler = { _, _, _ -> started.complete(Unit); gate.await(); CommandResult.Success("{}") }
            val h = host(reg(p, PluginExposure.SHARED), mainThread = main)
            runBlocking {
                val job = launch(Dispatchers.Default) { runCatching { h.execute("f.a.go", null, null) } }
                started.await()
                val result = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
                val waiter = launch(Dispatchers.Default) { result.set(runCatching { h.releaseOwnershipUnlessRemoteLeased("f.a") }.exceptionOrNull()) }
                val until = System.currentTimeMillis() + 5_000
                while (h.pendingDisposeWaiters("f.a") == 0 && System.currentTimeMillis() < until) { main.drain(); kotlinx.coroutines.delay(5) }
                assertEquals(1, h.pendingDisposeWaiters("f.a"))
                assertTrue(h.isOwnershipReleased("f.a"))

                reclaim(h)
                val end = System.currentTimeMillis() + 5_000
                while (result.get() == null && System.currentTimeMillis() < end) { main.drain(); kotlinx.coroutines.delay(5) }
                assertTrue((result.get() as? dev.duma.android.hal.contract.HandoverException)?.reclaimed == true)
                assertEquals(0, p.disposeCount)
                assertFalse(h.isOwnershipReleased("f.a"))
                assertEquals(0, h.pendingDisposeWaiters("f.a"))
                gate.complete(Unit)
                waiter.join()
                job.join()
            }
        } finally {
            main.shutdown()
        }
    }

    @Test
    fun `reclaiming ownership ends a release that waits for the dispose`() = reclaimEndsAWaitingRelease { it.reclaimOwnership("f.a") }

    @Test
    fun `a router-driven local execute that reclaims ownership ends a release that waits for the dispose`() =
        reclaimEndsAWaitingRelease { h -> Thread { runCatching { runBlocking { h.execute("f.a.go", null, null) } } }.start() }
}
