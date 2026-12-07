package dev.duma.android.hal.service.plugin

import android.content.ComponentName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BundleStateTrackerTest {
    private var now = 1_000L
    private val tracker = BundleStateTracker { now }
    private val a = ComponentName("com.a", "com.a.Svc")
    private val b = ComponentName("com.b", "com.b.Svc")

    private fun state(c: ComponentName) = tracker[c]?.state

    @Test fun `discovery then bind then connect`() {
        tracker.discovered(a, "a.id", "App A", "1.2")
        assertEquals(BundleBindState.Detected, state(a))
        assertEquals(1_000L, tracker[a]!!.discoveredAtMillis)

        tracker.connecting(a)
        assertEquals(BundleBindState.Connecting, state(a))

        now = 2_000
        tracker.connected(a)
        val r = tracker[a]!!
        assertEquals(BundleBindState.Connected, r.state)
        assertEquals(2_000L, r.lastConnectedAtMillis)
        assertEquals("App A", r.appLabel)
        assertEquals("1.2", r.versionName)
    }

    @Test fun `a failure keeps its kind detail and time, a later connect keeps the last error`() {
        tracker.discovered(a, "a.id", null, null)
        tracker.connecting(a)
        now = 3_000
        tracker.failed(a, BundleErrorKind.BindDenied, "x".repeat(500))
        val failed = tracker[a]!!
        assertEquals(BundleBindState.Failed, failed.state)
        assertEquals(BundleErrorKind.BindDenied, failed.lastError!!.kind)
        assertEquals(3_000L, failed.lastError!!.atMillis)
        assertEquals(160, failed.lastError!!.detail!!.length)

        tracker.connecting(a)
        tracker.connected(a)
        assertEquals(BundleBindState.Connected, state(a))
        assertEquals(BundleErrorKind.BindDenied, tracker[a]!!.lastError!!.kind)
    }

    @Test fun `a process death is Disconnected and remembers the connect time, but never hides a failure`() {
        tracker.discovered(a, "a.id", null, null)
        tracker.connected(a)
        now = 5_000
        tracker.disconnected(a)
        assertEquals(BundleBindState.Disconnected, state(a))
        assertEquals(1_000L, tracker[a]!!.lastConnectedAtMillis)

        tracker.failed(a, BundleErrorKind.BindingDied)
        tracker.disconnected(a)
        assertEquals(BundleBindState.Failed, state(a))
    }

    @Test fun `rediscovery keeps history and does not rewind the state`() {
        tracker.discovered(a, "a.id", "Old", "1")
        tracker.connecting(a)
        tracker.connected(a)
        now = 9_000
        tracker.discovered(a, "a.id", "New", "2")
        val r = tracker[a]!!
        assertEquals(BundleBindState.Connected, r.state)
        assertEquals(1_000L, r.discoveredAtMillis)
        assertEquals("New", r.appLabel)
        assertEquals("2", r.versionName)
    }

    @Test fun `a service without plugin id is NoPlugin and recovers when an update adds one`() {
        tracker.discovered(a, null, null, null)
        assertEquals(BundleBindState.NoPlugin, state(a))
        assertNull(tracker[a]!!.pluginId)
        tracker.discovered(a, "a.id", null, null)
        assertEquals(BundleBindState.Detected, state(a))
    }

    @Test fun `transitions of an unknown service are ignored`() {
        tracker.connecting(a)
        tracker.connected(a)
        tracker.failed(a, BundleErrorKind.NullBinding)
        tracker.disconnected(a)
        assertTrue(tracker.snapshot().isEmpty())
    }

    @Test fun `retainOnly drops what is gone for one package or for all`() {
        tracker.discovered(a, "a.id", null, null)
        tracker.discovered(b, "b.id", null, null)
        tracker.retainOnly("com.a", emptySet())
        assertEquals(listOf(b), tracker.snapshot().map { it.component })
        tracker.retainOnly(null, emptySet())
        assertTrue(tracker.snapshot().isEmpty())
    }

    @Test fun `snapshot is ordered, immutable and clear empties it`() {
        tracker.discovered(b, "b.id", null, null)
        tracker.discovered(a, "a.id", null, null)
        val snap = tracker.snapshot()
        assertEquals(listOf(a, b), snap.map { it.component })
        tracker.connected(a)
        assertEquals(BundleBindState.Detected, snap.first().state)
        tracker.clear()
        assertTrue(tracker.snapshot().isEmpty())
    }

    @Test fun `concurrent writers and readers do not lose or corrupt records`() {
        val pool = Executors.newFixedThreadPool(8)
        val components = (0 until 50).map { ComponentName("com.p$it", "com.p$it.Svc") }
        components.forEach { c ->
            pool.execute {
                repeat(100) {
                    tracker.discovered(c, "id", null, null)
                    tracker.connecting(c)
                    tracker.connected(c)
                    tracker.snapshot()
                }
            }
        }
        pool.shutdown()
        assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS))
        assertEquals(50, tracker.snapshot().size)
        assertTrue(tracker.snapshot().all { it.state == BundleBindState.Connected })
    }
}
