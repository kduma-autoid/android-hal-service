@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.duma.android.hal.client.routing

import dev.duma.android.hal.client.core.AuthState
import dev.duma.android.hal.client.core.CommandFailedException
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.HalClientConfig
import dev.duma.android.hal.client.core.HalErrors
import dev.duma.android.hal.client.core.HalEngine
import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.client.core.HalForbiddenException
import dev.duma.android.hal.client.core.HalResult
import dev.duma.android.hal.client.core.LocalCatalog
import dev.duma.android.hal.client.core.LocalPluginRuntime
import dev.duma.android.hal.client.core.RemoteConnection
import dev.duma.android.hal.client.core.RemoteSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

// Minimal fakes (copied in spirit from hal-client-core's tests, which this module must not depend on).
private class FakeSession(val describeJson: () -> String) : RemoteSession {
    val executed = CopyOnWriteArrayList<String>()
    /** While set, `system.describe` does not answer until it is completed (a slow describe round trip). */
    @Volatile var describeGate: CompletableDeferred<Unit>? = null
    var describeOverride: (suspend () -> String)? = null
    /** Methods HAL refuses (it applies its own permission layer, which the local runtime does not have). */
    val refused = HashMap<String, Throwable>()
    override suspend fun requestToken(requestJson: String) = """{"token":"t","permissions":["*"],"expires_at":null}"""
    override suspend fun authenticate(token: String) = """{"authenticated":true,"expires_at":null}"""
    override suspend fun execute(method: String, paramsJson: String?): HalResult {
        executed += method
        if (method == "system.describe") {
            describeOverride?.let { return HalResult(it(), null, null, false) }
            describeGate?.await()
        }
        refused[method]?.let { throw it }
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
    val eventFlow = MutableSharedFlow<HalEvent>(extraBufferCapacity = 64)
    override val events: Flow<HalEvent> get() = eventFlow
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
    val eventFlow = MutableSharedFlow<HalEvent>(extraBufferCapacity = 64)
    override val events: Flow<HalEvent> get() = eventFlow
    val calls = CopyOnWriteArrayList<String>()
    val released = CopyOnWriteArrayList<String>()
    /** Runs when a call reaches the host (before anything executes): the moment a stale decision meets the host's state. */
    @Volatile var atHost: (suspend () -> Unit)? = null
    override suspend fun execute(method: String, paramsJson: String?, providerId: String?): HalResult {
        calls += "$method@$providerId"
        atHost?.invoke()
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
    fun reviewTokenChangeDoesNotReusePreviousMethodGrant() = runTest {
        val own = lplugin("own.dev", shared = true, sourceId = ourComponent, methods = listOf("own.dev.reset"))
        val runtime = FakeRuntime(lcat(own))
        var methods = listOf("own.dev.reset")
        val session = FakeSession { describe(listOf(hplugin("own.dev", sourceId = ourComponent, source = "app_embedded", methods = methods))) }
        val engine = HalEngine(HalClientConfig("app", initialToken = "admin"), FakeConnection(session), runtime, HybridRouter(), backgroundScope, clock = { testScheduler.currentTime })
        engine.connect()
        testScheduler.runCurrent()
        assertTrue(engine.remoteCatalogJson.value!!.contains("own.dev.reset"))
        session.describeGate = CompletableDeferred()
        methods = listOf("own.dev.info")
        session.refused["own.dev.reset"] = HalForbiddenException("no permission")
        engine.authenticate("reader")
        testScheduler.runCurrent()
        assertEquals(AuthState.AUTHENTICATED, engine.authState.value)
        val attempt = backgroundScope.async { runCatching { engine.execute("own.dev.reset", null) } }
        testScheduler.runCurrent()
        session.describeGate!!.complete(Unit)
        testScheduler.runCurrent()
        assertEquals(emptyList(), runtime.calls.toList(), "admin-only method executed after switching to reader")
        assertTrue(attempt.await().exceptionOrNull() is HalForbiddenException)
    }

    @Test
    fun reviewTokenChangeDoesNotReusePreviousEventGrant() = runTest {
        val w = switching(ourComponent)
        testScheduler.runCurrent()
        assertTrue(w.engine.remoteCatalogJson.value!!.contains("own.dev.scan"))
        w.session.describeGate = CompletableDeferred()
        w.session.refused["system.describe"] = HalForbiddenException("no catalog access")
        w.engine.authenticate("reader")
        testScheduler.runCurrent()
        w.session.describeGate!!.complete(Unit)
        testScheduler.runCurrent()
        w.runtime.eventFlow.emit(HalEvent("own.dev.scan", "secret", "own.dev"))
        testScheduler.runCurrent()
        assertEquals(emptyList(), w.got.map { it.data }, "old grant used after reader's catalog failed")
    }

    @Test
    fun reviewLateDescribeFromPreviousTokenIsDiscarded() = runTest {
        val own = lplugin("own.dev", shared = true, sourceId = ourComponent, methods = listOf("own.dev.reset"))
        val runtime = FakeRuntime(lcat(own))
        val adminCatalog = describe(listOf(hplugin("own.dev", sourceId = ourComponent, methods = listOf("own.dev.reset"))))
        val session = FakeSession { adminCatalog }
        val connection = FakeConnection(session)
        val engine = HalEngine(HalClientConfig("app", initialToken = "admin"), connection, runtime, HybridRouter(), backgroundScope, clock = { testScheduler.currentTime })
        engine.connect()
        testScheduler.runCurrent()

        val stale = CompletableDeferred<Unit>()
        val reader = CompletableDeferred<Unit>()
        session.describeOverride = {
            session.describeOverride = {
                reader.await()
                describe(listOf(hplugin("own.dev", sourceId = ourComponent, methods = emptyList())))
            }
            stale.await()
            adminCatalog
        }
        connection.eventFlow.emit(HalEvent("system.plugins.changed", "{}", null))
        testScheduler.runCurrent()
        engine.authenticate("reader")
        stale.complete(Unit)
        testScheduler.runCurrent()

        assertEquals(null, engine.remoteCatalogJson.value, "a describe started under admin must be discarded")
        session.refused["own.dev.reset"] = HalForbiddenException("no permission")
        assertFailsWith<HalForbiddenException> { engine.execute("own.dev.reset", null) }
        assertEquals(emptyList(), runtime.calls.toList())
        reader.complete(Unit)
    }

    @Test
    fun reviewNativeMethodDoesNotIgnoreInvalidSelector() = runTest {
        val (engine, runtime, session) = hiddenMethodEngine(backgroundScope, { testScheduler.currentTime }, true)
        engine.connect()
        testScheduler.runCurrent()
        val method = "own.dev.info@other"
        session.refused[method] = HalForbiddenException("invalid selector")
        runCatching { engine.execute(method, null) }
        assertEquals(emptyList(), runtime.calls.toList(), "invalid selector was replaced by the local owner")
    }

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

    // A method HAL does not list for this session (token permission, super/experimental gating) must reach HAL, which
    // answers with its own error. The local runtime has no permission layer: running it there would bypass the policy.
    private fun hiddenMethodEngine(scope: kotlinx.coroutines.CoroutineScope, now: () -> Long, ownAvailable: Boolean): Triple<HalEngine, FakeRuntime, FakeSession> {
        val own = lplugin("own.dev", shared = true, sourceId = "com.app/.S", methods = listOf("own.dev.info", "own.dev.reset"), available = ownAvailable)
        val runtime = FakeRuntime(lcat(own))
        val session = FakeSession { describe(listOf(hplugin("own.dev", sourceId = "com.app/.S", source = "app_embedded", methods = listOf("own.dev.info")))) }
        session.refused["own.dev.reset"] = HalForbiddenException("No permission for method: own.dev.reset")
        val engine = HalEngine(HalClientConfig("app", initialToken = "t"), FakeConnection(session), runtime, HybridRouter(), scope, clock = now)
        return Triple(engine, runtime, session)
    }

    @Test
    fun `online a method HAL hides is answered by HAL and never runs locally`() = runTest {
        val (engine, runtime, session) = hiddenMethodEngine(backgroundScope, { testScheduler.currentTime }, ownAvailable = true)
        engine.execute("system.status", null) // connect; the catalog now names our own component
        testScheduler.runCurrent()
        assertTrue(engine.remoteCatalogJson.value != null)

        assertFailsWith<HalForbiddenException> { engine.execute("own.dev.reset", null) }
        assertEquals(emptyList(), runtime.calls.toList(), "the hidden method must not have run in the local runtime")
        assertTrue("own.dev.reset" in session.executed)
        // The listed method of the same plugin keeps its in-process shortcut.
        assertTrue(engine.execute("own.dev.info", null).executedLocally)
        assertEquals(listOf("own.dev.info@own.dev"), runtime.calls.toList())
    }

    @Test
    fun `a call routed remote while offline does not flip to local for a hidden method once the catalog arrives`() = runTest {
        // The local copy is not available, so offline routing sends both calls to HAL; executeRemote re-asks the
        // router after connecting (reroute) and a listed method may then run locally, a hidden one must not.
        val (engine, runtime, session) = hiddenMethodEngine(backgroundScope, { testScheduler.currentTime }, ownAvailable = false)
        assertFailsWith<HalForbiddenException> { engine.execute("own.dev.reset", null) }
        assertEquals(emptyList(), runtime.calls.toList())
        assertTrue("own.dev.reset" in session.executed)
    }

    // ------------------------------------------------------------------ events across an implementation switch (plan section 11)

    private val ourComponent = "com.app/.S"
    private val otherComponent = "com.other/.S"

    private fun describeOf(sourceId: String) =
        describe(listOf(hplugin("own.dev", sourceId = sourceId, source = "app_embedded", events = listOf("own.dev.scan"))))

    private fun pluginsChanged(sourceId: String) =
        HalEvent("system.plugins.changed", """{"pluginId":"own.dev","change":"implementation","sourceId":"$sourceId"}""", "system")

    private class Switching(
        val engine: HalEngine,
        val runtime: FakeRuntime,
        val conn: FakeConnection,
        val session: FakeSession,
        val got: MutableList<HalEvent>,
        private val active: AtomicReference<String>,
    ) {
        /** HAL now runs [sourceId]; the next describe says so. */
        fun switchTo(sourceId: String) = active.set(sourceId)

        /** One physical event: the host emits it locally, HAL forwards it with the identity of the instance that emitted it. */
        suspend fun hardwareScan(code: String, emittedBy: String, localToo: Boolean) {
            if (localToo) runtime.eventFlow.emit(HalEvent("own.dev.scan", code, "own.dev"))
            conn.eventFlow.emit(HalEvent("own.dev.scan", code, "own.dev", emittedBy))
        }
    }

    private fun kotlinx.coroutines.test.TestScope.switching(initial: String): Switching {
        val own = lplugin("own.dev", shared = true, sourceId = ourComponent, events = listOf("own.dev.scan"))
        val runtime = FakeRuntime(lcat(own))
        val active = AtomicReference(initial)
        val session = FakeSession { describeOf(active.get()) }
        val conn = FakeConnection(session)
        val engine = HalEngine(HalClientConfig("app", initialToken = "t"), conn, runtime, HybridRouter(), backgroundScope, clock = { testScheduler.currentTime })
        val got = CopyOnWriteArrayList<HalEvent>()
        backgroundScope.launch { engine.events("own.dev.scan").collect { got += it } }
        return Switching(engine, runtime, conn, session, got, active)
    }

    @Test
    fun `a wildcard subscription gets no own shared event HAL hides through the local leg`() = runTest {
        val own = lplugin("own.dev", shared = true, sourceId = ourComponent, events = listOf("own.dev.scan", "own.dev.secret"))
        val priv = lplugin("own.priv", events = listOf("own.dev.private"))
        val runtime = FakeRuntime(lcat(own, priv))
        // HAL lists only own.dev.scan for this session.
        val session = FakeSession { describeOf(ourComponent) }
        val engine = HalEngine(HalClientConfig("app", initialToken = "t"), FakeConnection(session), runtime, HybridRouter(), backgroundScope, clock = { testScheduler.currentTime })
        val got = CopyOnWriteArrayList<String>()
        backgroundScope.launch { engine.events("own.dev.*").collect { got += it.name } }
        testScheduler.runCurrent()
        assertTrue(engine.remoteCatalogJson.value!!.contains(ourComponent))

        runtime.eventFlow.emit(HalEvent("own.dev.secret", "1", "own.dev"))
        runtime.eventFlow.emit(HalEvent("own.dev.scan", "2", "own.dev"))
        runtime.eventFlow.emit(HalEvent("own.dev.private", "3", "own.priv"))
        testScheduler.runCurrent()
        assertEquals(listOf("own.dev.scan", "own.dev.private"), got.toList())
    }

    @Test
    fun `offline a wildcard subscription still gets every local event`() = runTest {
        val own = lplugin("own.dev", shared = true, sourceId = ourComponent, events = listOf("own.dev.scan", "own.dev.secret"))
        val runtime = FakeRuntime(lcat(own))
        val engine = HalEngine(HalClientConfig("app"), FakeConnection(FakeSession { describeOf(ourComponent) }), runtime, HybridRouter(), backgroundScope, clock = { testScheduler.currentTime })
        val got = CopyOnWriteArrayList<String>()
        backgroundScope.launch { engine.events("own.dev.*").collect { got += it.name } }
        testScheduler.runCurrent()
        assertEquals(null, engine.remoteCatalogJson.value, "no HAL session: offline")

        runtime.eventFlow.emit(HalEvent("own.dev.secret", "1", "own.dev"))
        runtime.eventFlow.emit(HalEvent("own.dev.scan", "2", "own.dev"))
        testScheduler.runCurrent()
        assertEquals(listOf("own.dev.secret", "own.dev.scan"), got.toList())
    }

    @Test
    fun `HAL switches from our copy to another one and the new copy's first events are not lost while describe is slow`() = runTest {
        val w = switching(ourComponent)
        testScheduler.runCurrent()
        assertTrue(w.engine.remoteCatalogJson.value!!.contains(ourComponent), "the catalog names our copy")
        // Steady state: our copy emits; the local leg delivers it, HAL's forwarded copy is the duplicate.
        w.hardwareScan("1", emittedBy = ourComponent, localToo = true)
        testScheduler.runCurrent()
        assertEquals(listOf("1"), w.got.map { it.data })

        // HAL switches to another copy; the describe that says so is slow.
        w.switchTo(otherComponent)
        w.session.describeGate = CompletableDeferred()
        w.conn.eventFlow.emit(pluginsChanged(otherComponent))
        testScheduler.runCurrent()
        assertTrue(w.engine.remoteCatalogJson.value!!.contains(ourComponent), "describe has not answered: the catalog is stale")
        w.hardwareScan("2", emittedBy = otherComponent, localToo = false)
        testScheduler.runCurrent()
        assertEquals(listOf("1", "2"), w.got.map { it.data }, "exactly one delivery of the new copy's scan, catalog or not")

        // Describe arrives: the same identity-only decision, one delivery per emitted event, identical events stay two.
        w.session.describeGate!!.complete(Unit)
        testScheduler.runCurrent()
        assertTrue(w.engine.remoteCatalogJson.value!!.contains(otherComponent))
        w.hardwareScan("2", emittedBy = otherComponent, localToo = false)
        w.hardwareScan("3", emittedBy = otherComponent, localToo = false)
        testScheduler.runCurrent()
        assertEquals(listOf("1", "2", "2", "3"), w.got.map { it.data })
    }

    @Test
    fun `HAL switches from another copy to ours and no event is doubled or lost across the switch`() = runTest {
        val w = switching(otherComponent)
        testScheduler.runCurrent()
        assertTrue(w.engine.remoteCatalogJson.value!!.contains(otherComponent))
        // Steady state: only HAL's copy; the host has no local leg for a plugin HAL runs elsewhere.
        w.hardwareScan("1", emittedBy = otherComponent, localToo = false)
        testScheduler.runCurrent()
        assertEquals(listOf("1"), w.got.map { it.data })

        // HAL switches to our copy; describe is slow. Our instance emits (locally and through HAL).
        w.switchTo(ourComponent)
        w.session.describeGate = CompletableDeferred()
        w.conn.eventFlow.emit(pluginsChanged(ourComponent))
        testScheduler.runCurrent()
        assertTrue(w.engine.remoteCatalogJson.value!!.contains(otherComponent), "the catalog is stale")
        w.hardwareScan("2", emittedBy = ourComponent, localToo = true)
        testScheduler.runCurrent()
        assertEquals(listOf("1", "2"), w.got.map { it.data }, "one delivery (HAL's), the local leg is not attached yet")

        // Describe arrives: the local leg takes over, HAL's forwarded copy is the duplicate.
        w.session.describeGate!!.complete(Unit)
        testScheduler.runCurrent()
        assertTrue(w.engine.remoteCatalogJson.value!!.contains(ourComponent))
        w.hardwareScan("3", emittedBy = ourComponent, localToo = true)
        testScheduler.runCurrent()
        assertEquals(listOf("1", "2", "3"), w.got.map { it.data })
    }

    @Test
    fun `a call routed on the stale catalog whose copy gives way to HAL's switch is answered by HAL`() = runTest {
        val w = switching(ourComponent)
        testScheduler.runCurrent()
        assertTrue(w.engine.remoteCatalogJson.value!!.contains(ourComponent), "the catalog names our copy")
        // HAL switches to the other copy, but the call is routed before the new catalog arrives: it is local. When
        // it reaches the host the switch has landed: the catalog is refreshed and the host reports that this copy let
        // go of the device (the ownership coordinator released it) before anything ran.
        w.runtime.atHost = {
            w.switchTo(otherComponent)
            w.conn.eventFlow.emit(pluginsChanged(otherComponent))
            delay(1)
            assertTrue(w.engine.remoteCatalogJson.value!!.contains(otherComponent), "the engine now knows HAL's choice")
            throw CommandFailedException(HalErrors.OWNERSHIP_RELEASED, "Ownership of 'own.dev' was released to another implementation", "UNAVAILABLE")
        }
        val r = w.engine.execute("own.dev.run", null)
        assertEquals(false, r.executedLocally, "HAL's copy answered")
        assertEquals(listOf("own.dev.run@own.dev"), w.runtime.calls.toList(), "one local attempt, nothing ran in it")
        assertTrue("own.dev.run" in w.session.executed)
    }

    @Test
    fun `a remote command waits for a release that already started and has not disposed the copy yet`() = runTest {
        // The catalog flags the copy released as soon as the release begins, before the instance is disposed
        // (an execution is still draining). The gate must still wait for it.
        val own = lplugin("own.dev", shared = true, sourceId = "com.app/.S", methods = listOf("own.dev.run"), released = true)
        val dispose = kotlinx.coroutines.CompletableDeferred<Unit>()
        val log = CopyOnWriteArrayList<String>()
        val base = FakeRuntime(lcat(own))
        val runtime = object : LocalPluginRuntime by base {
            override suspend fun releaseOwnershipUnlessRemoteLeased(pluginId: String): Boolean {
                log += "release-start:$pluginId"
                dispose.await()
                log += "disposed:$pluginId"
                return true
            }
        }
        val session = FakeSession { describe(listOf(hplugin("own.dev", sourceId = "com.other/.S", source = "app_embedded"))) }
        val engine = HalEngine(HalClientConfig("app", initialToken = "t"), FakeConnection(session), runtime, HybridRouter(), backgroundScope, clock = { testScheduler.currentTime })
        engine.execute("system.status", null) // connect and learn HAL's catalog
        testScheduler.runCurrent()

        val call = async { engine.execute("own.dev.run", null) }
        testScheduler.runCurrent()
        assertEquals(listOf("release-start:own.dev"), log.toList(), "the gate asked although the catalog already says released")
        assertTrue("own.dev.run" !in session.executed, "no remote command while the copy is still draining")
        assertTrue(!call.isCompleted)

        dispose.complete(Unit)
        assertEquals(false, call.await().executedLocally)
        assertEquals(listOf("release-start:own.dev", "disposed:own.dev"), log.toList())
        assertTrue("own.dev.run" in session.executed)
    }
}
