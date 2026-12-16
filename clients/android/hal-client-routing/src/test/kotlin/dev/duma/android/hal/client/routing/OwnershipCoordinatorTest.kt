@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.duma.android.hal.client.routing

import dev.duma.android.hal.client.core.AuthState
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.LocalCatalog
import dev.duma.android.hal.client.core.LocalPluginRuntime
import dev.duma.android.hal.client.core.HalResult
import dev.duma.android.hal.client.core.HalEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals

class OwnershipCoordinatorTest {
    private open class Runtime(cat: LocalCatalog) : LocalPluginRuntime {
        val flow = MutableStateFlow(cat)
        override val catalog: StateFlow<LocalCatalog> get() = flow
        override val events: Flow<HalEvent> = MutableSharedFlow()
        val released = CopyOnWriteArrayList<String>()
        var failOn: String? = null
        override suspend fun execute(method: String, paramsJson: String?, providerId: String?) = HalResult(null, null, null, true)
        override fun releaseOwnership(pluginId: String) {
            released += pluginId
            if (pluginId == failOn) error("boom")
        }
    }

    private fun remote(own: String?, other: String? = "com.other/.S") = describe(
        listOfNotNull(
            hplugin("a", sourceId = own, source = "app_embedded"),
            hplugin("b", sourceId = other, source = "app_embedded"),
        ),
    )

    private val local = lcat(
        lplugin("a", shared = true, sourceId = "com.app/.A"),
        lplugin("b", shared = true, sourceId = "com.app/.B"),
        lplugin("c", shared = true, sourceId = "com.app/.C"), // HAL does not list it
        lplugin("priv"),
    )

    @Test
    fun `pure rule releases shared plugins whose HAL implementation is another copy`() {
        assertEquals(listOf("b"), OwnershipCoordinator.pluginsToRelease(remote("com.app/.A"), local))
        assertEquals(listOf("a", "b"), OwnershipCoordinator.pluginsToRelease(remote("com.other/.A"), local))
        // legacy HAL: no implementation info -> not ours
        assertEquals(listOf("a", "b"), OwnershipCoordinator.pluginsToRelease(describe(listOf(hplugin("a", sourceId = null), hplugin("b", sourceId = null))), local))
        assertEquals(emptyList(), OwnershipCoordinator.pluginsToRelease(null, local))
        assertEquals(emptyList(), OwnershipCoordinator.pluginsToRelease("garbage", local))
        // already released: not asked again
        val done = lcat(lplugin("b", shared = true, sourceId = "com.app/.B", released = true))
        assertEquals(emptyList(), OwnershipCoordinator.pluginsToRelease(remote("com.app/.A"), done))
    }

    @Test
    fun `releases on catalog update and on becoming online-authorized, not before`() = runTest(UnconfinedTestDispatcher()) {
        val rt = Runtime(local)
        val json = MutableStateFlow<String?>(null)
        val conn = MutableStateFlow(ConnectionState.DISCONNECTED)
        val auth = MutableStateFlow(AuthState.UNAUTHENTICATED)
        val job = OwnershipCoordinator(json, conn, auth, rt).start(backgroundScope)

        json.value = remote("com.app/.A") // catalog without being connected/authorized: nothing
        assertEquals(emptyList(), rt.released)
        conn.value = ConnectionState.CONNECTED
        assertEquals(emptyList(), rt.released)
        auth.value = AuthState.AUTHENTICATED
        assertEquals(listOf("b"), rt.released.toList())

        // HAL now runs another copy of "a" as well.
        json.value = remote("com.other/.A")
        assertEquals(listOf("b", "a", "b"), rt.released.toList()) // flag not set by this fake -> idempotent re-call
        job.cancel()
    }

    @Test
    fun `converges once the runtime reports ownershipReleased and tolerates failures`() = runTest(UnconfinedTestDispatcher()) {
        val rt = Runtime(local)
        rt.failOn = "a"
        val json = MutableStateFlow<String?>(remote("com.other/.A"))
        val conn = MutableStateFlow(ConnectionState.CONNECTED)
        val auth = MutableStateFlow(AuthState.AUTHENTICATED)
        OwnershipCoordinator(json, conn, auth, rt).start(backgroundScope)
        assertEquals(listOf("a", "b"), rt.released.toList()) // "a" threw, "b" still released
        // runtime marks both released -> no further calls
        rt.flow.value = lcat(
            lplugin("a", shared = true, sourceId = "com.app/.A", released = true),
            lplugin("b", shared = true, sourceId = "com.app/.B", released = true),
        )
        assertEquals(listOf("a", "b"), rt.released.toList())
        // Going offline releases nothing and nothing is reclaimed by the coordinator.
        conn.value = ConnectionState.RECONNECTING
        assertEquals(2, rt.released.size)
    }

    @Test
    fun `reclaimed plugin is released again while HAL still runs another copy`() = runTest(UnconfinedTestDispatcher()) {
        val rt = Runtime(lcat(lplugin("b", shared = true, sourceId = "com.app/.B", released = true)))
        val json = MutableStateFlow<String?>(remote("com.app/.A"))
        OwnershipCoordinator(json, MutableStateFlow(ConnectionState.CONNECTED), MutableStateFlow(AuthState.AUTHENTICATED), rt).start(backgroundScope)
        assertEquals(emptyList(), rt.released)
        rt.flow.value = lcat(lplugin("b", shared = true, sourceId = "com.app/.B", released = false)) // local call reclaimed it
        assertEquals(listOf("b"), rt.released.toList())
    }

    @Test
    fun `pure rule never releases a plugin HAL holds a REMOTE lease on`() {
        val leased = lcat(lplugin("a", shared = true, sourceId = "com.app/.A", remoteLeased = true))
        val plain = lcat(lplugin("a", shared = true, sourceId = "com.app/.A"))
        // stale remote catalog: active copy is somebody else's
        assertEquals(emptyList(), OwnershipCoordinator.pluginsToRelease(remote("com.other/.A"), leased))
        // a stale local reclaim (no REMOTE lease) is still released
        assertEquals(listOf("a"), OwnershipCoordinator.pluginsToRelease(remote("com.other/.A"), plain))
    }

    @Test
    fun `stale catalog with a fresh REMOTE lease is not released, the unpin hand-over is`() = runTest(UnconfinedTestDispatcher()) {
        // Before the pin: HAL runs another copy, our copy is already released.
        val rt = Runtime(lcat(lplugin("a", shared = true, sourceId = "com.app/.A", released = true)))
        val json = MutableStateFlow<String?>(remote("com.other/.A"))
        OwnershipCoordinator(json, MutableStateFlow(ConnectionState.CONNECTED), MutableStateFlow(AuthState.AUTHENTICATED), rt).start(backgroundScope)
        assertEquals(emptyList(), rt.released)

        // HAL leases our copy before announcing the pin: the remote catalog is still the old one.
        rt.flow.value = lcat(lplugin("a", shared = true, sourceId = "com.app/.A", released = false, remoteLeased = true))
        assertEquals(emptyList(), rt.released, "a live REMOTE lease beats the stale catalog")

        // The refreshed catalog names us: still nothing.
        json.value = remote("com.app/.A")
        assertEquals(emptyList(), rt.released)

        // Unpin: HAL drops its lease first (stale catalog still names us), then announces the other copy.
        rt.flow.value = lcat(lplugin("a", shared = true, sourceId = "com.app/.A", released = false, remoteLeased = false))
        assertEquals(emptyList(), rt.released, "catalog still names us")
        json.value = remote("com.other/.A")
        assertEquals(listOf("a"), rt.released.toList())
    }

    @Test
    fun `stale catalog sequence releases when the lease is dropped while the catalog still names another copy`() = runTest(UnconfinedTestDispatcher()) {
        val rt = Runtime(lcat(lplugin("a", shared = true, sourceId = "com.app/.A", remoteLeased = true)))
        val json = MutableStateFlow<String?>(remote("com.other/.A"))
        OwnershipCoordinator(json, MutableStateFlow(ConnectionState.CONNECTED), MutableStateFlow(AuthState.AUTHENTICATED), rt).start(backgroundScope)
        assertEquals(emptyList(), rt.released)
        rt.flow.value = lcat(lplugin("a", shared = true, sourceId = "com.app/.A", remoteLeased = false))
        assertEquals(listOf("a"), rt.released.toList())
    }

    /** A runtime whose release is awaited: records starts and finishes, finishing only when the test opens the gate. */
    private class AwaitingRuntime(cat: LocalCatalog) : Runtime(cat) {
        val started = CopyOnWriteArrayList<String>()
        val finished = CopyOnWriteArrayList<String>()
        val gates = HashMap<String, CompletableDeferred<Unit>>()
        /** Plugins HAL leased since the catalog the coordinator saw: the live truth the runtime checks at release time. */
        val liveRemoteLeased = HashSet<String>()

        override suspend fun releaseOwnershipAndAwait(pluginId: String) {
            started += pluginId
            gates.getOrPut(pluginId) { CompletableDeferred() }.await()
            finished += pluginId
        }

        override suspend fun releaseOwnershipUnlessRemoteLeased(pluginId: String): Boolean {
            if (pluginId in liveRemoteLeased) return false
            releaseOwnershipAndAwait(pluginId)
            return true
        }
    }

    @Test
    fun `releases are sequential, the next plugin starts only after the previous one let go`() = runTest(UnconfinedTestDispatcher()) {
        val rt = AwaitingRuntime(local)
        val json = MutableStateFlow<String?>(remote("com.other/.A"))
        OwnershipCoordinator(json, MutableStateFlow(ConnectionState.CONNECTED), MutableStateFlow(AuthState.AUTHENTICATED), rt).start(backgroundScope)

        assertEquals(listOf("a"), rt.started.toList(), "only the first release is under way")
        assertEquals(emptyList(), rt.finished.toList())
        rt.gates.getValue("a").complete(Unit)
        assertEquals(listOf("a"), rt.finished.toList().take(1))
        assertEquals(listOf("a", "b"), rt.started.toList(), "b starts after a is done")
        rt.gates.getValue("b").complete(Unit)
        assertEquals(listOf("a", "b"), rt.finished.toList())
    }

    @Test
    fun `a lease HAL takes on a later plugin while an earlier release is awaited is not killed`() = runTest(UnconfinedTestDispatcher()) {
        val rt = AwaitingRuntime(local)
        val json = MutableStateFlow<String?>(remote("com.other/.A"))
        OwnershipCoordinator(json, MutableStateFlow(ConnectionState.CONNECTED), MutableStateFlow(AuthState.AUTHENTICATED), rt).start(backgroundScope)
        assertEquals(listOf("a"), rt.started.toList())

        // While a's release is awaited, HAL activates our copy of b (the catalog the coordinator holds is older).
        rt.liveRemoteLeased += "b"
        rt.gates.getValue("a").complete(Unit)

        assertEquals(listOf("a"), rt.started.toList(), "b was skipped: HAL holds a live REMOTE lease on it")
        assertEquals(listOf("a"), rt.finished.toList())
    }
}
