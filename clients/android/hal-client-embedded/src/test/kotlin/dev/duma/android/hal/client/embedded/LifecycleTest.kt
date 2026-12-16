package dev.duma.android.hal.client.embedded

import dev.duma.android.hal.client.core.CommandFailedException
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LifecycleTest {

    private fun simple(id: String = "p.one", failInit: Boolean = false) =
        FakePlugin(id, capabilities = listOf(id), methods = listOf("$id.go"), failInit = failInit)

    @Test
    fun `factory called once and plugin is not initialized before the first lease`() = runBlocking {
        var created = 0
        val plugin = simple()
        val h = EmbeddedPluginHost(app(), listOf(PluginRegistration({ created++; plugin }, PluginExposure.SHARED)), AndroidMainThread, emptyMap())
        assertEquals(1, created)
        assertEquals(0, plugin.initCount)
        h.acquire("p.one", LeaseOwner.LOCAL).release()
        assertEquals(1, created)
    }

    @Test
    fun `initializes on first lease and disposes on last`() = runBlocking {
        val plugin = simple()
        val h = host(reg(plugin))
        val a = h.acquire("p.one", LeaseOwner.LOCAL)
        val b = h.acquire("p.one", LeaseOwner.REMOTE)
        assertEquals(1, plugin.initCount)
        a.release()
        assertEquals(0, plugin.disposeCount)
        b.release()
        assertEquals(1, plugin.disposeCount)
        assertNotNull(plugin.contexts.single())
        assertEquals(null, plugin.callback) // event callback cleared on dispose
    }

    @Test
    fun `local and remote leases are independent`() = runBlocking {
        val plugin = simple()
        val h = host(reg(plugin, PluginExposure.SHARED))
        val remote = h.acquire("p.one", LeaseOwner.REMOTE)
        val local = h.acquire("p.one", LeaseOwner.LOCAL)
        local.release()
        assertEquals(0, plugin.disposeCount, "HAL still uses it")
        assertTrue(remote.isInstanceActive)
        val local2 = h.acquire("p.one", LeaseOwner.LOCAL)
        remote.release()
        assertEquals(0, plugin.disposeCount, "local client still uses it")
        assertEquals(1, plugin.initCount)
        local2.release()
        assertEquals(1, plugin.disposeCount)
    }

    @Test
    fun `release is idempotent`() = runBlocking {
        val plugin = simple()
        val h = host(reg(plugin))
        val a = h.acquire("p.one", LeaseOwner.LOCAL)
        val b = h.acquire("p.one", LeaseOwner.LOCAL)
        a.release(); a.release(); a.close()
        assertEquals(0, plugin.disposeCount)
        b.release()
        assertEquals(1, plugin.disposeCount)
    }

    @Test
    fun `re-acquire after dispose creates a new generation and the old context is inert`() = runBlocking {
        val plugin = simple()
        val h = host(reg(plugin))
        h.acquire("p.one", LeaseOwner.LOCAL).release()
        val stale = plugin.ctx
        h.acquire("p.one", LeaseOwner.LOCAL)
        assertEquals(2, plugin.initCount)
        assertNotSame(stale, plugin.ctx)
        stale.emitEvent("p.one.evt", "{}")
        stale.setPluginAvailable(false)
        assertTrue(h.isAvailable("p.one"), "stale context cannot change availability")
        val r = stale.execute("p.one.go", "{}")
        assertTrue(r is dev.duma.android.hal.contract.CommandResult.Failure)
    }

    @Test
    fun `stale context does not emit events or register listeners`() = runBlocking {
        val a = simple("p.a")
        val b = simple("p.b")
        val h = host(reg(a), reg(b))
        h.acquire("p.a", LeaseOwner.LOCAL).release()
        val stale = a.ctx
        val bLease = h.acquire("p.b", LeaseOwner.LOCAL)
        val heard = mutableListOf<String>()
        b.ctx.onEvent("*") { n, _ -> heard += n }
        stale.emitEvent("x", "{}")
        assertTrue(heard.isEmpty())
        bLease.release()
    }

    @Test
    fun `initialize failure is reported and rolls the lease back`() = runBlocking {
        val plugin = simple(failInit = true)
        val h = host(reg(plugin))
        val e = assertFailsWith<CommandFailedException> { h.acquire("p.one", LeaseOwner.LOCAL) }
        assertEquals("init_failed", e.code)
        assertEquals(1, plugin.disposeCount)
        assertEquals("boom", h.lastError("p.one"))
        // Not stuck: a later attempt retries.
        assertFailsWith<CommandFailedException> { h.acquire("p.one", LeaseOwner.LOCAL) }
        assertEquals(2, plugin.initCount)
    }

    @Test
    fun `unknown and unsupported plugins cannot be leased`() = runBlocking {
        val h = host(reg(FakePlugin("p.no", methods = listOf("p.no.x"), supported = false)))
        assertEquals("not_found", assertFailsWith<CommandFailedException> { h.acquire("nope", LeaseOwner.LOCAL) }.code)
        assertEquals("unavailable", assertFailsWith<CommandFailedException> { h.acquire("p.no", LeaseOwner.LOCAL) }.code)
        val entry = h.catalog.value.plugins.single()
        assertFalse(entry.available)
    }

    @Test
    fun `duplicate ids and empty-api plugins are skipped`() {
        val first = simple("dup")
        val second = simple("dup")
        val empty = FakePlugin("empty")
        val h = host(reg(first), reg(second), reg(empty))
        assertEquals(listOf("dup"), h.catalog.value.plugins.map { it.pluginId })
    }

    @Test
    fun `releaseOwnership disposes even with remote leases and blocks local acquire`() = runBlocking {
        val plugin = simple()
        val h = host(reg(plugin, PluginExposure.SHARED))
        val remote = h.acquire("p.one", LeaseOwner.REMOTE)
        h.releaseOwnershipAndAwait("p.one")
        assertEquals(1, plugin.disposeCount)
        assertFalse(remote.isInstanceActive)
        assertTrue(h.isOwnershipReleased("p.one"))
        assertEquals("ownership_released", assertFailsWith<CommandFailedException> { h.acquire("p.one", LeaseOwner.LOCAL) }.code)
        assertEquals(1, plugin.initCount)
    }

    @Test
    fun `a release landing between adding a lease and initializing is reported as released, not as a failed init`() = runBlocking {
        val plugin = simple()
        val h = host(reg(plugin, PluginExposure.SHARED))
        h.releaseOwnershipAndAwait("p.one")
        // The lease clears the release and publishes the catalog; a release arriving right then kills the fresh
        // lease before anything initializes. The unconfined collector runs inside that publish.
        var raced = false
        val collector = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined).launch {
            h.catalog.collect { c ->
                if (!raced && c.plugins.any { it.pluginId == "p.one" && !it.ownershipReleased }) {
                    raced = true
                    h.releaseOwnershipAndAwait("p.one")
                }
            }
        }
        try {
            val e = assertFailsWith<CommandFailedException> { h.acquire("p.one", LeaseOwner.REMOTE) }
            assertTrue(raced, "the release must have landed inside the acquire")
            assertEquals("ownership_released", e.code)
            assertEquals(0, plugin.initCount)
            assertTrue(h.isOwnershipReleased("p.one"))
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun `leases of a force-disposed generation stay dead after reclaim`() = runBlocking {
        val plugin = simple()
        val h = host(reg(plugin, PluginExposure.SHARED))
        val remote = h.acquire("p.one", LeaseOwner.REMOTE)
        h.releaseOwnershipAndAwait("p.one")
        assertFalse(remote.isActive)
        h.reclaimOwnership("p.one")
        assertEquals(1, plugin.initCount, "nothing wants it until a new lease")
        val fresh = h.acquire("p.one", LeaseOwner.REMOTE)
        assertEquals(2, plugin.initCount)
        assertFalse(remote.isActive, "old lease is not revived by the new generation")
        assertFalse(remote.isInstanceActive)
        assertTrue(remote.execute("p.one.go", "{}") is dev.duma.android.hal.contract.CommandResult.Failure)
        assertTrue(fresh.isActive)
    }

    @Test
    fun `remote acquire means HAL chose this copy and clears the release`() = runBlocking {
        val plugin = simple()
        val h = host(reg(plugin, PluginExposure.SHARED))
        h.acquire("p.one", LeaseOwner.LOCAL).release()
        h.releaseOwnership("p.one")
        assertTrue(h.isOwnershipReleased("p.one"))
        h.acquire("p.one", LeaseOwner.REMOTE)
        assertFalse(h.isOwnershipReleased("p.one"))
        assertEquals(2, plugin.initCount)
    }

    @Test
    fun `local execute reclaims a released plugin`() = runBlocking {
        val plugin = simple()
        val h = host(reg(plugin, PluginExposure.SHARED))
        h.execute("p.one.go", "{}", null)
        h.releaseOwnership("p.one")
        assertEquals(1, plugin.disposeCount)
        val r = h.execute("p.one.go", "{}", null)
        assertEquals("""{"ran":"p.one.go"}""", r.body)
        assertEquals(2, plugin.initCount)
    }

    @Test
    fun `releaseOwnership ignores PRIVATE plugins`() = runBlocking {
        val plugin = simple()
        val h = host(reg(plugin, PluginExposure.PRIVATE))
        h.execute("p.one.go", "{}", null)
        h.releaseOwnership("p.one")
        assertEquals(0, plugin.disposeCount)
    }

    @Test
    fun `local sessions drop implicit leases when the last closes`() = runBlocking {
        val plugin = simple()
        val h = host(reg(plugin))
        val s1 = h.openLocalSession()
        val s2 = h.openLocalSession()
        h.execute("p.one.go", "{}", null)
        s1.close()
        assertEquals(0, plugin.disposeCount)
        s2.close()
        assertEquals(1, plugin.disposeCount)
    }

    @Test
    fun `remote lease survives local sessions ending`() = runBlocking {
        val plugin = simple()
        val h = host(reg(plugin, PluginExposure.SHARED))
        val remote = h.acquire("p.one", LeaseOwner.REMOTE)
        val s = h.openLocalSession()
        h.execute("p.one.go", "{}", null)
        s.close()
        assertEquals(0, plugin.disposeCount)
        assertTrue(remote.isInstanceActive)
        remote.release()
        assertEquals(1, plugin.disposeCount)
    }

    @Test
    fun `initialize and dispose run on the main thread even for off-thread callers`() {
        val main = ExecutorMainThread()
        try {
            val plugin = simple()
            val h = host(reg(plugin), mainThread = main)
            val lease = runBlocking { h.acquire("p.one", LeaseOwner.LOCAL) }
            assertSame(main.thread, plugin.initThread)
            var disposeThread: Thread? = null
            val p2 = object : FakePlugin("p.two", methods = listOf("p.two.go"), capabilities = listOf("p.two")) {
                override fun dispose() { disposeThread = Thread.currentThread(); super.dispose() }
            }
            val h2 = host(reg(p2), mainThread = main)
            val l2 = runBlocking { h2.acquire("p.two", LeaseOwner.LOCAL) }
            l2.release() // from the test thread: posted
            main.drain()
            assertSame(main.thread, disposeThread)
            lease.release()
            main.drain()
            assertEquals(1, plugin.disposeCount)
        } finally {
            main.shutdown()
        }
    }

    @Test
    fun `setBooleanSetting persists, getBooleanSetting reads and the plugin is notified`() = runBlocking {
        val plugin = FakePlugin("p.s", methods = listOf("p.s.go"), capabilities = listOf("p.s"))
        val h = host(reg(plugin))
        h.acquire("p.s", LeaseOwner.LOCAL)
        assertTrue(plugin.ctx.getBooleanSetting("k", true))
        h.setBooleanSetting("p.s", "k", false)
        assertFalse(plugin.ctx.getBooleanSetting("k", true))
        assertEquals(listOf("k" to false), plugin.settingChanges)
    }
}
