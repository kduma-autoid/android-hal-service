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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Minimal fakes (copied in spirit from hal-client-core's tests, which this module must not depend on).
private class FakeSession(val describeJson: () -> String) : RemoteSession {
    val executed = CopyOnWriteArrayList<String>()
    override suspend fun requestToken(requestJson: String) = """{"token":"t","permissions":["*"],"expires_at":null}"""
    override suspend fun authenticate(token: String) = """{"authenticated":true,"expires_at":null}"""
    override suspend fun execute(method: String, paramsJson: String?): HalResult {
        executed += method
        return if (method == "system.describe") HalResult(describeJson(), null, null, false) else HalResult("""{"remote":true}""", "own.dev", "com.other/.S", false)
    }
    override suspend fun subscribe(events: List<String>) = "{}"
    override suspend fun unsubscribe(events: List<String>) {}
    override val invalidations: Flow<String> = MutableSharedFlow()
    override fun close() {}
}

private class FakeConnection(private val session: FakeSession) : RemoteConnection {
    private val _state = MutableStateFlow(ConnectionState.DISCONNECTED)
    override val state: StateFlow<ConnectionState> get() = _state
    override val events: Flow<HalEvent> = MutableSharedFlow()
    private val _sessions = MutableStateFlow<RemoteSession?>(null)
    override val sessions: StateFlow<RemoteSession?> get() = _sessions
    var connects = 0
    override suspend fun connect(): RemoteSession {
        connects++
        _sessions.value = session
        _state.value = ConnectionState.CONNECTED
        return session
    }
    override fun disconnect() {}
    override fun dispose() {}
}

private class FakeRuntime(cat: LocalCatalog) : LocalPluginRuntime {
    val flow = MutableStateFlow(cat)
    override val catalog: StateFlow<LocalCatalog> get() = flow
    override val events: Flow<HalEvent> = MutableSharedFlow()
    val calls = CopyOnWriteArrayList<String>()
    val released = CopyOnWriteArrayList<String>()
    override suspend fun execute(method: String, paramsJson: String?, providerId: String?): HalResult {
        calls += "$method@$providerId"
        return HalResult("""{"local":true}""", providerId, "com.app/.S", false)
    }
    override fun releaseOwnership(pluginId: String) {
        released += pluginId
        // like the real host: report the release in the catalog so the coordinator converges
        flow.value = flow.value.copy(plugins = flow.value.plugins.map { if (it.pluginId == pluginId) it.copy(ownershipReleased = true) else it })
    }
}

class EngineIntegrationTest {
    @Test
    fun `offline local call, connect, HAL picks another copy, ownership released, next call is remote`() = runTest {
        val own = lplugin("own.dev", shared = true, sourceId = "com.app/.S", methods = listOf("own.dev.run"))
        val runtime = FakeRuntime(lcat(own))
        // HAL runs ANOTHER copy of the plugin.
        val session = FakeSession { describe(listOf(hplugin("own.dev", sourceId = "com.other/.S", source = "app_embedded"))) }
        val conn = FakeConnection(session)
        val engine = HalEngine(HalClientConfig("app", initialToken = "t"), conn, runtime, HybridRouter(), backgroundScope, clock = { testScheduler.currentTime })
        OwnershipCoordinator(engine, runtime).start(backgroundScope)

        // 1. offline: runs locally right away and starts HAL in the background
        val first = engine.execute("own.dev.run", null)
        assertTrue(first.executedLocally)
        assertEquals(listOf("own.dev.run@own.dev"), runtime.calls.toList())

        // 2. connect finishes in the background; the catalog says another copy is active
        testScheduler.runCurrent()
        assertEquals(1, conn.connects, "state=${engine.connectionState.value} auth=${engine.authState.value}")
        assertEquals(ConnectionState.CONNECTED, engine.connectionState.value)
        assertEquals(AuthState.AUTHENTICATED, engine.authState.value)
        assertTrue(engine.remoteCatalogJson.value!!.contains("com.other/.S"))

        // 3. ownership handed over
        assertEquals(listOf("own.dev"), runtime.released.toList())

        // 4. the next call goes to HAL
        val second = engine.execute("own.dev.run", null)
        assertEquals(false, second.executedLocally)
        assertEquals(listOf("own.dev.run@own.dev"), runtime.calls.toList()) // unchanged
        assertTrue("own.dev.run" in session.executed)
    }

    @Test
    fun `when HAL runs our own component the call stays local after connecting`() = runTest {
        val own = lplugin("own.dev", shared = true, sourceId = "com.app/.S", methods = listOf("own.dev.run"))
        val runtime = FakeRuntime(lcat(own))
        val session = FakeSession { describe(listOf(hplugin("own.dev", sourceId = "com.app/.S", source = "app_embedded"))) }
        val conn = FakeConnection(session)
        val engine = HalEngine(HalClientConfig("app", initialToken = "t"), conn, runtime, HybridRouter(), backgroundScope, clock = { testScheduler.currentTime })
        OwnershipCoordinator(engine, runtime).start(backgroundScope)
        engine.execute("own.dev.run", null)
        testScheduler.runCurrent()
        assertEquals(emptyList(), runtime.released.toList())
        assertTrue(engine.execute("own.dev.run", null).executedLocally)
        assertEquals(2, runtime.calls.size)
        assertTrue("own.dev.run" !in session.executed)
    }

    @Test
    fun `a HAL-only method goes remote and connects on demand`() = runTest {
        val own = lplugin("own.dev", shared = true, sourceId = "com.app/.S", methods = listOf("own.dev.run"))
        val runtime = FakeRuntime(lcat(own))
        val session = FakeSession { describe(listOf(hplugin("own.dev", sourceId = "com.app/.S", source = "app_embedded"))) }
        val engine = HalEngine(HalClientConfig("app", initialToken = "t"), FakeConnection(session), runtime, HybridRouter(), backgroundScope, clock = { testScheduler.currentTime })
        val r = engine.execute("system.status", null)
        assertEquals(false, r.executedLocally)
        assertTrue("system.status" in session.executed)
    }
}
