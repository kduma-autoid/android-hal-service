package dev.duma.android.hal.client.bridge

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.client.core.CommandFailedException
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.client.core.HalUnauthorizedException
import dev.duma.android.hal.client.core.RemoteConnection
import dev.duma.android.hal.client.core.RemoteSession
import dev.duma.android.hal.client.core.ServiceUnavailableException
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CopyOnWriteArraySet
import dev.duma.android.hal.client.core.HalResult
import dev.duma.android.hal.client.core.HalRuntimeRegistry
import dev.duma.android.hal.client.core.LocalCatalog
import dev.duma.android.hal.client.core.LocalPluginEntry
import dev.duma.android.hal.client.core.LocalPluginRuntime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The bridge over the real `HalClient` (no HAL Service is installed): local routes and link errors. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RealClientTest {
    private class LocalRuntime : LocalPluginRuntime {
        val cat = MutableStateFlow(
            LocalCatalog(
                listOf(
                    LocalPluginEntry(
                        pluginId = "scale", version = 1, available = true, shared = false,
                        descriptorJson = """{"pluginId":"scale","name":"scale","version":1,"capabilities":["scale"]}""",
                        methods = listOf("scale.read"), events = listOf("scale.weight"),
                    ),
                ),
            ),
        )
        override val catalog: StateFlow<LocalCatalog> get() = cat
        val ev = MutableSharedFlow<HalEvent>(extraBufferCapacity = 16)
        override val events: Flow<HalEvent> get() = ev
        override suspend fun execute(method: String, paramsJson: String?, providerId: String?) =
            HalResult("""{"grams":120}""", providerId ?: "scale", "local-src", true)

        override fun releaseOwnership(pluginId: String) {}
    }

    private val emitter = RecordingEmitter()
    private lateinit var bridge: HalBridge
    private val runtime = LocalRuntime()

    @Before
    fun setUp() {
        HalRuntimeRegistry.localRuntime = runtime
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        bridge = HalBridge(ctx, emitter)
    }

    @After
    fun tearDown() {
        bridge.closeAll()
        HalRuntimeRegistry.localRuntime = null
    }

    private class FakeSession : RemoteSession {
        var onExecute: suspend (String, String?) -> HalResult = { _, _ -> HalResult("{\"remote\":true}", "printer", "svc", false) }
        val rejectedTokens = CopyOnWriteArraySet<String>()
        val authenticated = CopyOnWriteArrayList<String>()
        val subscribed = CopyOnWriteArrayList<String>()
        val inv = MutableSharedFlow<String>(extraBufferCapacity = 4)
        override val invalidations: Flow<String> get() = inv
        override suspend fun requestToken(requestJson: String) = "{\"token\":\"t\",\"permissions\":[\"*\"],\"expires_at\":null}"
        override suspend fun authenticate(token: String): String {
            authenticated += token
            if (token in rejectedTokens) throw HalUnauthorizedException("rejected")
            return "{\"authenticated\":true,\"expires_at\":null}"
        }
        override suspend fun execute(method: String, paramsJson: String?) = onExecute(method, paramsJson)
        override suspend fun subscribe(events: List<String>): String { subscribed += events; return "{}" }
        override suspend fun unsubscribe(events: List<String>) {}
        override fun close() {}
    }

    private class FakeConnection : RemoteConnection {
        private val st = MutableStateFlow(ConnectionState.DISCONNECTED)
        override val state: StateFlow<ConnectionState> get() = st
        val eventFlow = MutableSharedFlow<HalEvent>(extraBufferCapacity = 16)
        override val events: Flow<HalEvent> get() = eventFlow
        private val ss = MutableStateFlow<RemoteSession?>(null)
        override val sessions: StateFlow<RemoteSession?> get() = ss
        val session = FakeSession()
        @Volatile var connectDelayMs = 0L
        @Volatile var connectFailure: Throwable? = null
        override suspend fun connect(): RemoteSession {
            ss.value?.let { return it }
            if (connectDelayMs > 0 || connectFailure != null) {
                st.value = ConnectionState.CONNECTING
                kotlinx.coroutines.delay(connectDelayMs)
                connectFailure?.let { st.value = ConnectionState.UNAVAILABLE; throw it }
            }
            ss.value = session
            st.value = ConnectionState.CONNECTED
            return session
        }
        override fun disconnect() { ss.value = null; st.value = ConnectionState.DISCONNECTED }
        override fun dispose() {}
    }

    private fun remoteBridge(conn: FakeConnection): HalBridge {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        return HalBridge(emitter, HalBackend(ctx) { _, _ -> conn }, Dispatchers.Default)
    }

    private fun states() = emitter.named("halAuthState").map { it.json["state"]!!.jsonPrimitive.content }

    @Test
    fun remoteExecuteAndAcceptedToken() {
        val conn = FakeConnection()
        val b = remoteBridge(conn)
        val id = runBlocking { b.createClient("{\"clientId\":\"app\"}") }
        runBlocking { b.setToken(id, "tok-A") }
        await { "authenticated" in states() }
        assertEquals("tok-A", emitter.named("halAuthState").first().json["token"]!!.jsonPrimitive.content)
        val out = Json.parseToJsonElement(runBlocking { b.execute(id, "r1", "printer.print", "{\"a\":1}") }).jsonObject
        assertEquals("{\"remote\":true}", out["result"].toString())
        assertEquals("printer", out["provider"]!!.jsonPrimitive.content)
        assertEquals(false, out["local"]!!.jsonPrimitive.content.toBoolean())
        await { emitter.named("halConnectionState").any { it.json["state"]!!.jsonPrimitive.content == "connected" } }
        b.closeAll()
    }

    @Test
    fun rejectedPushedTokenAndUnauthorizedCommandAreReported() {
        val conn = FakeConnection()
        conn.session.rejectedTokens += "bad"
        val b = remoteBridge(conn)
        val id = runBlocking { b.createClient("{\"clientId\":\"app\"}") }
        runBlocking { b.setToken(id, "bad") }
        await { "rejected" in states() }
        assertEquals("bad", emitter.named("halAuthState").first { it.json["state"]!!.jsonPrimitive.content == "rejected" }.json["token"]!!.jsonPrimitive.content)

        runBlocking { b.setToken(id, "good") }
        await { states().count { it == "authenticated" } == 1 }
        conn.session.onExecute = { _, _ -> throw HalUnauthorizedException("revoked") }
        val e = assertFailsWith<BridgeException> { runBlocking { b.execute(id, "r1", "printer.print", null) } }
        assertEquals("unauthorized", e.code)
        await { emitter.named("halAuthState").count { it.json["state"]!!.jsonPrimitive.content == "rejected" } == 2 }
        assertEquals("good", emitter.named("halAuthState").last { it.json["state"]!!.jsonPrimitive.content == "rejected" }.json["token"]!!.jsonPrimitive.content)
        b.closeAll()
    }

    @Test
    fun pluginErrorIsNotATokenRejectionAndKeepsTheToken() {
        val conn = FakeConnection()
        val b = remoteBridge(conn)
        val id = runBlocking { b.createClient("{\"clientId\":\"app\"}") }
        runBlocking { b.setToken(id, "good") }
        await { states().count { it == "authenticated" } == 1 }
        // What HAL reports when a plugin that already ran answered with its own `unauthorized`.
        var executions = 0
        conn.session.onExecute = { _, _ ->
            executions++
            throw CommandFailedException("plugin_error", "plugin returned 'unauthorized': x", "INTERNAL")
        }
        val e = assertFailsWith<BridgeException> { runBlocking { b.execute(id, "r1", "printer.print", null) } }
        assertEquals("plugin_error", e.code)
        assertEquals(1, executions)
        Thread.sleep(200)
        assertTrue(states().none { it == "rejected" }, states().toString())
        // The held token survived: the next command still runs without a new token.
        conn.session.onExecute = { _, _ -> HalResult("{\"remote\":true}", "printer", "svc", false) }
        val out = Json.parseToJsonElement(runBlocking { b.execute(id, "r2", "printer.print", null) }).jsonObject
        assertEquals("{\"remote\":true}", out["result"].toString())
        assertTrue(states().none { it == "rejected" })
        b.closeAll()
    }

    @Test
    fun subscriptionWaitingOnAFailedConnectEndsAsUnavailableAndAttachesWhenTheLinkComesUp() {
        val conn = FakeConnection()
        conn.connectDelayMs = 300
        conn.connectFailure = ServiceUnavailableException("HAL is down")
        val b = remoteBridge(conn)
        val id = runBlocking { b.createClient("{\"clientId\":\"app\"}") }
        // The app's own connect() owns the attempt; the subscription only waits for it.
        val attempt = kotlinx.coroutines.GlobalScope.launch { runCatching { b.connect(id) } }
        await(what = "attempt in flight") { conn.state.value == ConnectionState.CONNECTING }
        runBlocking { b.subscribe(id, listOf("printer.status")) }
        // The engine ends the flow with the connect's failure, so the pattern shows as unavailable, not as pending forever.
        await(what = "unavailable subscription state") {
            emitter.named("halSubscriptionState").any { it.json["remote"]!!.jsonPrimitive.content == "unavailable" }
        }
        assertEquals("printer.status", emitter.named("halSubscriptionState").last { it.json["remote"]!!.jsonPrimitive.content == "unavailable" }.json["pattern"]!!.jsonPrimitive.content)
        runBlocking { attempt.join() }

        // The link comes up: the same subscription is attached without JS subscribing again.
        conn.connectFailure = null
        conn.connectDelayMs = 0
        runBlocking { b.setToken(id, "tok-A") }
        await(what = "re-attached subscription") { "printer.status" in conn.session.subscribed }
        b.closeAll()
    }

    @Test
    fun invalidationIsEmittedAndSubscriptionsRestoreAfterTheTokenIsPushedAgain() {
        val conn = FakeConnection()
        val b = remoteBridge(conn)
        val id = runBlocking { b.createClient("{\"clientId\":\"app\"}") }
        runBlocking { b.setToken(id, "tok-A"); b.subscribe(id, listOf("printer.status")) }
        // The engine also subscribes its own catalog triggers on every session; only the app's pattern counts here.
        fun attached() = conn.session.subscribed.count { it == "printer.status" }
        await(what = "first remote subscribe") { attached() >= 1 }

        // the engine attaches to the session's invalidations asynchronously after connecting
        await(what = "engine subscribed to invalidations") { conn.session.inv.subscriptionCount.value > 0 }
        conn.session.inv.tryEmit("token_revoked")
        await { emitter.named("halSessionInvalidated").isNotEmpty() }
        val e = emitter.named("halSessionInvalidated").single().json
        assertEquals(id, e["clientId"]!!.jsonPrimitive.content)
        assertEquals("token_revoked", e["reason"]!!.jsonPrimitive.content)

        runBlocking { b.setToken(id, "tok-B") } // JS pushes a renewed token; it never resubscribes
        await(what = "re-subscribe after re-push") { attached() >= 2 }
        await { conn.eventFlow.tryEmit(HalEvent("printer.status", "1", "printer")); emitter.named("halEvent").isNotEmpty() }
        b.closeAll()
    }

    private fun create() = runBlocking { bridge.createClient("""{"clientId":"app","commandTimeoutMs":4000}""") }

    @Test
    fun localMethodRunsInProcessWithoutAToken() {
        val id = create()
        val out = Json.parseToJsonElement(runBlocking { bridge.execute(id, "r1", "scale.read", null) }).jsonObject
        assertEquals("""{"grams":120}""", out["result"].toString())
        assertEquals(true, out["local"]!!.jsonPrimitive.content.toBoolean())
        assertEquals("local-src", out["sourceId"]!!.jsonPrimitive.content)
    }

    @Test
    fun authRequirementReflectsRouting() {
        val id = create()
        runBlocking {
            assertEquals("none", bridge.authRequirement(id, "scale.read", "method"))
            assertEquals("required", bridge.authRequirement(id, "printer.print", "method"))
            // events always have a remote leg too: local part free, remote part needs a token
            assertEquals("partial", bridge.authRequirement(id, "scale.weight", "event"))
        }
    }

    @Test
    fun localEventsAreDeliveredAsHalEvents() {
        val id = create()
        runBlocking { bridge.subscribe(id, listOf("scale.weight")) }
        // the engine collects the local flow asynchronously: publish until the first event shows up
        await { runtime.ev.tryEmit(HalEvent("scale.weight", """{"g":5}""", "scale")); emitter.named("halEvent").isNotEmpty() }
        val e = emitter.named("halEvent").first().json
        assertEquals(id, e["clientId"]!!.jsonPrimitive.content)
        assertEquals("scale.weight", e["event"]!!.jsonPrimitive.content)
        assertEquals("""{"g":5}""", e["data"].toString())
    }

    @Test
    fun remoteCallWithoutServiceFailsWithALinkCode() {
        val id = create()
        val e = assertFailsWith<BridgeException> { runBlocking { bridge.execute(id, "r1", "printer.print", null) } }
        assertTrue(
            e.code in setOf("service_not_installed", "service_unavailable", "unauthorized"),
            "unexpected code ${e.code}: ${e.message}",
        )
    }

    @Test
    fun requestTokenWithoutServiceFailsWithALinkCode() {
        val id = create()
        val e = assertFailsWith<BridgeException> { runBlocking { bridge.requestToken(id, """{"clientId":"app"}""") } }
        assertTrue(e.code in setOf("service_not_installed", "service_unavailable"), "unexpected code ${e.code}: ${e.message}")
    }

    @Test
    fun closeClientReleasesTheHalClient() {
        val id = create()
        runBlocking { bridge.closeClient(id) }
        assertFailsWith<BridgeException> { runBlocking { bridge.execute(id, "r1", "scale.read", null) } }
    }
}
