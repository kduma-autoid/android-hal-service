package dev.duma.android.hal.client.embedded

import dev.duma.android.hal.client.core.LocalPluginEntry
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * HAL's REMOTE lease and the published catalog: a REMOTE acquire that clears a release must publish
 * `ownershipReleased=false` together with `remoteLeased=true` (never the first without the second), so the
 * ownership coordinator cannot pair it with a stale remote catalog and give the instance away.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RemoteLeaseCatalogTest {
    private fun shared(id: String) = FakePlugin(id, capabilities = listOf(id), methods = listOf("$id.go"))

    private fun EmbeddedPluginHost.entry(): LocalPluginEntry = catalog.value.plugins.single()

    @Test
    fun `first catalog after a REMOTE acquire already has remoteLeased and the instance is created once`() = runBlocking {
        val p = shared("p.one")
        val h = host(reg(p, PluginExposure.SHARED))
        h.releaseOwnership("p.one")
        assertTrue(h.entry().ownershipReleased)
        assertFalse(h.entry().remoteLeased)

        val seen = CopyOnWriteArrayList<LocalPluginEntry>()
        val job = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { h.catalog.collect { seen += it.plugins.single() } }
        seen.clear()
        val lease = h.acquire("p.one", LeaseOwner.REMOTE)
        job.cancel()

        val firstUnreleased = seen.first { !it.ownershipReleased }
        assertTrue(firstUnreleased.remoteLeased, "first snapshot without the release must already carry the REMOTE lease")
        assertTrue(seen.none { !it.ownershipReleased && !it.remoteLeased })
        assertEquals(1, p.initCount)
        assertEquals(0, p.disposeCount)

        // A second, local lease joins the same instance.
        val local = h.acquire("p.one", LeaseOwner.LOCAL)
        assertEquals(1, p.initCount)
        local.release()
        assertTrue(h.entry().remoteLeased)

        // Dropping the REMOTE lease republishes.
        lease.release()
        assertFalse(h.entry().remoteLeased)
    }

    @Test
    fun `a REMOTE acquire on a plugin that was never released publishes remoteLeased too`() = runBlocking {
        val h = host(reg(shared("p.one"), PluginExposure.SHARED))
        assertFalse(h.entry().remoteLeased)
        val lease = h.acquire("p.one", LeaseOwner.REMOTE)
        assertTrue(h.entry().remoteLeased)
        assertFalse(h.entry().ownershipReleased)
        lease.release()
        assertFalse(h.entry().remoteLeased)
    }

    @Test
    fun `LOCAL and client leases alone never set remoteLeased`() = runBlocking {
        val h = host(reg(shared("p.one"), PluginExposure.SHARED))
        val local = h.acquire("p.one", LeaseOwner.LOCAL)
        assertFalse(h.entry().remoteLeased)
        val client = h.attachClient()
        h.execute("p.one.go", null, null)
        assertFalse(h.entry().remoteLeased)
        client.close()
        local.release()
        assertFalse(h.entry().remoteLeased)
    }

    @Test
    fun `releaseOwnership still kills a REMOTE lease and clears remoteLeased`() = runBlocking {
        val p = shared("p.one")
        val h = host(reg(p, PluginExposure.SHARED))
        val lease = h.acquire("p.one", LeaseOwner.REMOTE)
        assertTrue(h.entry().remoteLeased)
        h.releaseOwnershipAndAwait("p.one")
        assertFalse(lease.isActive)
        assertTrue(h.entry().ownershipReleased)
        assertFalse(h.entry().remoteLeased)
        assertEquals(1, p.disposeCount)
    }

    @Test
    fun `a failed REMOTE acquire does not leave remoteLeased set`() = runBlocking {
        val p = FakePlugin("p.bad", capabilities = listOf("p.bad"), methods = listOf("p.bad.go"), failInit = true)
        val h = host(reg(p, PluginExposure.SHARED))
        runCatching { h.acquire("p.bad", LeaseOwner.REMOTE) }
        assertFalse(h.entry().remoteLeased)
    }
}
