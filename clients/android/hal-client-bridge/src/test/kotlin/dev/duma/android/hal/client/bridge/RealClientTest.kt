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
import kotlinx.serialization.json.jsonArray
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
import kotlin.test.assertNull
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
        val executed = CopyOnWriteArrayList<Pair<String, String?>>()
        override suspend fun execute(method: String, paramsJson: String?): HalResult {
            executed += method to paramsJson
            return onExecute(method, paramsJson)
        }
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
        val connects = java.util.concurrent.atomic.AtomicInteger()
        override suspend fun connect(): RemoteSession {
            connects.incrementAndGet()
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

    // ------------------------------------------------------------------ shared catalog over the bridge (F6)

    private val fixture = Json.parseToJsonElement(
        java.io.File("../../ts/packages/transport-native/contract/offline-describe.json").also {
            assertTrue(it.isFile, "fixture not found at ${it.absolutePath}")
        }.readText(),
    ).jsonObject

    private fun call(b: HalBridge, id: String, method: String, params: String? = null) =
        Json.parseToJsonElement(runBlocking { b.execute(id, "r-${System.nanoTime()}", method, params) }).jsonObject

    /** The `remoteError.message` text depends on the platform; the fixture holds a placeholder. */
    private fun normalized(envelope: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
        val result = envelope["result"]!!.jsonObject
        val err = result["remoteError"]?.jsonObject ?: return envelope
        val fixed = kotlinx.serialization.json.JsonObject(
            result + ("remoteError" to kotlinx.serialization.json.JsonObject(err + ("message" to kotlinx.serialization.json.JsonPrimitive("<message>")))),
        )
        return kotlinx.serialization.json.JsonObject(envelope + ("result" to fixed))
    }

    private fun stateOf(envelope: kotlinx.serialization.json.JsonObject, key: String) =
        envelope["result"]!!.jsonObject[key]

    @Test
    fun catalogMethodsNeedNoTokenWithALocalRuntime() {
        val id = create()
        runBlocking {
            assertEquals("partial", bridge.authRequirement(id, "system.describe", "method"))
            assertEquals("partial", bridge.authRequirement(id, "system.status", "method"))
            // everything else keeps following the router
            assertEquals("required", bridge.authRequirement(id, "system.ping", "method"))
            assertEquals("none", bridge.authRequirement(id, "scale.read", "method"))
        }
    }

    @Test
    fun describeWithoutHalAndWithoutATokenIsTheOfflineLocalCatalog() {
        val id = create()
        val out = call(bridge, id, "system.describe", "{}")
        assertEquals(fixture["describe"]!!.jsonObject, normalized(out), "the offline body drifted from offline-describe.json")
        val result = out["result"]!!.jsonObject
        assertEquals("offline", result["mode"]!!.jsonPrimitive.content)
        assertEquals(true, out["local"]!!.jsonPrimitive.content.toBoolean())
        val plugin = result["plugins"]!!.jsonArray.single().jsonObject
        assertEquals("scale", plugin["pluginId"]!!.jsonPrimitive.content)
        assertEquals("app_embedded", plugin["implementation"]!!.jsonObject["source"]!!.jsonPrimitive.content)
        assertTrue("code" in result["remoteError"]!!.jsonObject)
    }

    @Test
    fun statusWithoutHalListsTheLocalPlugins() {
        val id = create()
        val out = call(bridge, id, "system.status")
        assertEquals(fixture["status"]!!.jsonObject, normalized(out), "the offline body drifted from offline-describe.json")
        val result = out["result"]!!.jsonObject
        assertEquals("offline", result["mode"]!!.jsonPrimitive.content)
        assertEquals("scale", result["local"]!!.jsonObject["plugins"]!!.jsonArray[0].jsonObject["pluginId"]!!.jsonPrimitive.content)
    }

    @Test
    fun withoutALocalRuntimeTheCatalogMethodsStayRemoteOnly() {
        HalRuntimeRegistry.localRuntime = null
        val id = create()
        runBlocking {
            assertEquals("required", bridge.authRequirement(id, "system.describe", "method"))
            assertEquals("required", bridge.authRequirement(id, "system.status", "method"))
        }
        val e = assertFailsWith<BridgeException> { runBlocking { bridge.execute(id, "r1", "system.describe", "{}") } }
        assertEquals("service_not_installed", e.code)
    }

    @Test
    fun aLocalInterfaceProviderShowsUpOffline() {
        runtime.cat.value = LocalCatalog(
            listOf(
                LocalPluginEntry(
                    pluginId = "scale", version = 1, available = true, shared = false,
                    descriptorJson = """{"pluginId":"scale","name":"scale","version":1,"capabilities":["scale"]}""",
                    methods = listOf("scale.read"),
                    interfaces = listOf(dev.duma.android.hal.client.core.LocalInterfaceBinding("scale", 5, listOf("tare"))),
                ),
            ),
            mapOf("scale" to """{"interfaceId":"scale","version":1,"methods":[{"name":"scale.read","description":"d"}],"events":[],"features":[]}"""),
        )
        val id = create()
        val out = call(bridge, id, "system.describe", "{}")
        assertEquals(fixture["describeWithInterface"]!!.jsonObject, normalized(out), "the offline body drifted from offline-describe.json")
        val ifaces = out["result"]!!.jsonObject["interfaces"]!!.jsonArray
        val scale = ifaces.single().jsonObject
        assertEquals("scale", scale["interfaceId"]!!.jsonPrimitive.content)
        val provider = scale["providers"]!!.jsonArray.single().jsonObject
        assertEquals("scale", provider["pluginId"]!!.jsonPrimitive.content)
        assertEquals("app_embedded", provider["source"]!!.jsonPrimitive.content)
        assertEquals(true, provider["local"]!!.jsonPrimitive.content.toBoolean())
        assertEquals(true, provider["isDefault"]!!.jsonPrimitive.content.toBoolean())
    }

    private fun halDescribe() =
        """{"plugins":[{"pluginId":"printer","name":"printer","version":1,"capabilities":["printer"],""" +
            """"implementation":{"source":"built_in","sourceId":"builtin:printer"},"groups":[]},""" +
            """{"pluginId":"scale","name":"scale","version":1,"capabilities":["scale"],""" +
            """"implementation":{"source":"built_in","sourceId":"builtin:scale"},"groups":[]}],"interfaces":[]}"""

    private fun onlineBridge(): Triple<FakeConnection, HalBridge, String> {
        val conn = FakeConnection()
        conn.session.onExecute = { m, _ ->
            if (m == "system.describe") HalResult(halDescribe(), null, null, false) else HalResult("{\"remote\":true}", null, null, false)
        }
        val b = remoteBridge(conn)
        val id = runBlocking { b.createClient("{\"clientId\":\"app\"}") }
        runBlocking { b.setToken(id, "tok-A") }
        await { "authenticated" in states() }
        return Triple(conn, b, id)
    }

    @Test
    fun describeWithATokenIsTheMergedCatalogWithOneEntryPerPlugin() {
        val (conn, b, id) = onlineBridge()
        val result = call(b, id, "system.describe", """{"withSuper":true,"withExperimental":true}""")["result"]!!.jsonObject
        assertEquals("online", result["mode"]!!.jsonPrimitive.content)
        val ids = result["plugins"]!!.jsonArray.map { it.jsonObject["pluginId"]!!.jsonPrimitive.content }
        assertEquals(listOf("printer", "scale"), ids.sorted())
        assertEquals(1, ids.count { it == "scale" }, "HAL's and the local entry of one plugin must be merged")
        val sent = conn.session.executed.single { it.first == "system.describe" && it.second != null }.second
        val params = Json.parseToJsonElement(sent!!).jsonObject
        assertEquals("true", params["withSuper"]!!.jsonPrimitive.content)
        assertEquals("true", params["withExperimental"]!!.jsonPrimitive.content)
        b.closeAll()
    }

    @Test
    fun describeParamsAreReadLeniently() {
        val (conn, b, id) = onlineBridge()
        fun sentFor(params: String?): Pair<String, String> {
            conn.session.executed.clear()
            call(b, id, "system.describe", params)
            val p = Json.parseToJsonElement(conn.session.executed.single { it.first == "system.describe" && it.second != null }.second!!).jsonObject
            return p["withSuper"]!!.jsonPrimitive.content to p["withExperimental"]!!.jsonPrimitive.content
        }
        assertEquals("true" to "false", sentFor("""{"withSuper":"true","withExperimental":"false","other":1}"""))
        assertEquals("false" to "true", sentFor("""{"withExperimental":true}"""))
        assertEquals("false" to "false", sentFor("""{"withSuper":"yes","withExperimental":1}"""))
        assertEquals("false" to "false", sentFor("[true]"))
        assertEquals("false" to "false", sentFor("{not json"))
        assertEquals("false" to "false", sentFor("\"true\""))
        assertEquals("false" to "false", sentFor(null))
        b.closeAll()
    }

    @Test
    fun statusWithATokenAddsTheLocalSectionToHalsBody() {
        val (conn, b, id) = onlineBridge()
        conn.session.onExecute = { _, _ -> HalResult("""{"uptime":5,"plugins":{},"transports":{}}""", null, null, false) }
        val result = call(b, id, "system.status")["result"]!!.jsonObject
        assertEquals("5", result["uptime"]!!.jsonPrimitive.content)
        assertEquals("scale", result["local"]!!.jsonObject["plugins"]!!.jsonArray[0].jsonObject["pluginId"]!!.jsonPrimitive.content)
        b.closeAll()
    }

    @Test
    fun afterAPermanentDisconnectTheCatalogIsLocalAndNeverRebindsHal() {
        val (conn, b, id) = onlineBridge()
        runBlocking { b.disconnect(id, true) }
        val connectsBefore = conn.connects.get()
        conn.session.executed.clear()
        val out = call(b, id, "system.describe", "{}")
        assertEquals("offline", out["result"]!!.jsonObject["mode"]!!.jsonPrimitive.content)
        assertEquals("scale", out["result"]!!.jsonObject["plugins"]!!.jsonArray.single().jsonObject["pluginId"]!!.jsonPrimitive.content)
        assertNull(out["result"]!!.jsonObject["remoteError"], "HAL was not asked, so there is no remote error")
        assertEquals("offline", call(b, id, "system.status")["result"]!!.jsonObject["mode"]!!.jsonPrimitive.content)
        assertEquals(connectsBefore, conn.connects.get(), "connect() must not be called")
        assertTrue(conn.session.executed.isEmpty(), "HAL must not be asked: ${conn.session.executed}")
        // other remote calls are still refused, and connect() brings HAL back
        assertEquals("not_connected", assertFailsWith<BridgeException> { runBlocking { b.execute(id, "r9", "printer.print", null) } }.code)
        runBlocking { b.connect(id) }
        assertEquals("online", call(b, id, "system.describe", "{}")["result"]!!.jsonObject["mode"]!!.jsonPrimitive.content)
        b.closeAll()
    }

    @Test
    fun anUnauthorizedHalDegradesToOfflineAndRejectsTheUsedToken() {
        val (conn, b, id) = onlineBridge()
        conn.session.onExecute = { _, _ -> throw HalUnauthorizedException("revoked") }
        val out = call(b, id, "system.describe", "{}")
        val result = out["result"]!!.jsonObject
        assertEquals("offline", result["mode"]!!.jsonPrimitive.content)
        assertEquals("unauthorized", result["remoteError"]!!.jsonObject["code"]!!.jsonPrimitive.content)
        await { "rejected" in states() }
        assertEquals("tok-A", emitter.named("halAuthState").last { it.json["state"]!!.jsonPrimitive.content == "rejected" }.json["token"]!!.jsonPrimitive.content)
        b.closeAll()
    }

    @Test
    fun anUnauthorizedHalWithoutATokenEmitsNoRejection() {
        val conn = FakeConnection()
        conn.session.onExecute = { _, _ -> throw HalUnauthorizedException("no token") }
        val b = remoteBridge(conn)
        val id = runBlocking { b.createClient("{\"clientId\":\"app\"}") }
        val result = call(b, id, "system.describe", "{}")["result"]!!.jsonObject
        assertEquals("offline", result["mode"]!!.jsonPrimitive.content)
        // The rejection (if any) is emitted before execute() returns, and emissions are ordered: a later event on
        // the same auth-state path proves nothing was emitted ahead of it.
        runBlocking { b.setToken(id, "tok-B") }
        await { "authenticated" in states() }
        assertTrue("rejected" !in states(), "no token was used, so none can be rejected: ${states()}")
        b.closeAll()
    }
}
