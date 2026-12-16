@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.duma.android.hal.client.routing

import dev.duma.android.hal.client.core.AuthState
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.HalClientConfig
import dev.duma.android.hal.client.core.HalEngine
import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.client.core.HalResult
import dev.duma.android.hal.client.core.LocalCatalog
import dev.duma.android.hal.client.core.LocalPluginRuntime
import dev.duma.android.hal.client.core.RemoteConnection
import dev.duma.android.hal.client.core.RemoteSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A HAL that pins our own copy takes its REMOTE lease first and announces `system.plugins.changed` (with the
 * catalog naming us) only afterwards. The coordinator must not mistake the stale catalog for a reason to give
 * the instance away.
 */
class RemoteLeaseEngineTest {
    private class Session(val describeJson: AtomicReference<String>) : RemoteSession {
        override suspend fun requestToken(requestJson: String) = """{"token":"t","permissions":["*"],"expires_at":null}"""
        override suspend fun authenticate(token: String) = """{"authenticated":true,"expires_at":null}"""
        override suspend fun execute(method: String, paramsJson: String?): HalResult =
            if (method == "system.describe") HalResult(describeJson.get(), null, null, false) else HalResult("""{"remote":true}""", "own.dev", "com.other/.S", false)
        override suspend fun subscribe(events: List<String>) = "{}"
        override suspend fun unsubscribe(events: List<String>) {}
        override val invalidations: Flow<String> = MutableSharedFlow()
        override fun close() {}
    }

    private class Connection(private val session: Session) : RemoteConnection {
        private val _state = MutableStateFlow(ConnectionState.DISCONNECTED)
        override val state: StateFlow<ConnectionState> get() = _state
        val eventFlow = MutableSharedFlow<HalEvent>(extraBufferCapacity = 16)
        override val events: Flow<HalEvent> get() = eventFlow
        private val _sessions = MutableStateFlow<RemoteSession?>(null)
        override val sessions: StateFlow<RemoteSession?> get() = _sessions
        override suspend fun connect(): RemoteSession {
            _sessions.value = session
            _state.value = ConnectionState.CONNECTED
            return session
        }
        override fun disconnect() {}
        override fun dispose() {}
    }

    /** Mimics the host: release disposes the instance and kills the REMOTE lease. */
    private class Runtime(cat: LocalCatalog) : LocalPluginRuntime {
        val flow = MutableStateFlow(cat)
        override val catalog: StateFlow<LocalCatalog> get() = flow
        override val events: Flow<HalEvent> = MutableSharedFlow()
        val disposed = CopyOnWriteArrayList<String>()
        override suspend fun execute(method: String, paramsJson: String?, providerId: String?) = HalResult("""{"local":true}""", providerId, "com.app/.S", false)
        override fun releaseOwnership(pluginId: String) {
            disposed += pluginId
            flow.value = flow.value.copy(plugins = flow.value.plugins.map {
                if (it.pluginId == pluginId) it.copy(ownershipReleased = true, remoteLeased = false) else it
            })
        }
        fun halLeases(remoteLeased: Boolean, released: Boolean) {
            flow.value = flow.value.copy(plugins = flow.value.plugins.map { it.copy(ownershipReleased = released, remoteLeased = remoteLeased) })
        }
    }

    private fun describeOf(sourceId: String) = describe(listOf(hplugin("own.dev", sourceId = sourceId, source = "app_embedded")))

    @Test
    fun `HAL leases our copy before the catalog refresh and the instance is never disposed, then unpin hands it over`() = runTest {
        val runtime = Runtime(lcat(lplugin("own.dev", shared = true, sourceId = "com.app/.S", methods = listOf("own.dev.run"))))
        val describeJson = AtomicReference(describeOf("com.other/.S"))
        val conn = Connection(Session(describeJson))
        val engine = HalEngine(HalClientConfig("app", initialToken = "t"), conn, runtime, HybridRouter(), backgroundScope, clock = { testScheduler.currentTime })
        OwnershipCoordinator(engine, runtime).start(backgroundScope)

        // Connect: HAL runs the other copy, ours is handed over (dispose #1).
        engine.execute("own.dev.run", null)
        testScheduler.runCurrent()
        assertEquals(AuthState.AUTHENTICATED, engine.authState.value)
        assertEquals(listOf("own.dev"), runtime.disposed.toList())

        // The pin: HAL leases our copy first. The remote catalog in the engine is still the old one.
        runtime.halLeases(remoteLeased = true, released = false)
        testScheduler.runCurrent()
        assertTrue(engine.remoteCatalogJson.value!!.contains("com.other/.S"))
        assertEquals(1, runtime.disposed.size, "no release on the stale catalog")

        // HAL announces the change; the refreshed catalog names us.
        describeJson.set(describeOf("com.app/.S"))
        conn.eventFlow.tryEmit(HalEvent("system.plugins.changed", """{"pluginId":"own.dev"}""", null))
        testScheduler.runCurrent()
        assertTrue(engine.remoteCatalogJson.value!!.contains("com.app/.S"))
        assertEquals(1, runtime.disposed.size)
        assertTrue(engine.execute("own.dev.run", null).executedLocally)

        // Unpin: HAL drops its lease, then announces the other copy: now the hand-over happens.
        runtime.halLeases(remoteLeased = false, released = false)
        testScheduler.runCurrent()
        assertEquals(1, runtime.disposed.size)
        describeJson.set(describeOf("com.other/.S"))
        conn.eventFlow.tryEmit(HalEvent("system.plugins.changed", """{"pluginId":"own.dev"}""", null))
        testScheduler.runCurrent()
        assertEquals(2, runtime.disposed.size)
    }
}
