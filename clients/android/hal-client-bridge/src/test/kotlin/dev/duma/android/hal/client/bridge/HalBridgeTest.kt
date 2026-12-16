package dev.duma.android.hal.client.bridge

import dev.duma.android.hal.client.AuthRequirement
import dev.duma.android.hal.client.AuthTarget
import dev.duma.android.hal.client.core.AuthState
import dev.duma.android.hal.client.core.CommandFailedException
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.client.core.HalResult
import dev.duma.android.hal.client.core.HalUnauthorizedException
import dev.duma.android.hal.client.core.ServiceUnavailableException
import dev.duma.android.hal.client.core.SubscriptionState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(dev.duma.android.hal.client.InternalHalApi::class)
class HalBridgeTest {
    private val backend = FakeBackend()
    private val emitter = RecordingEmitter()
    private val bridge = HalBridge(emitter, backend, Dispatchers.Default)

    @AfterEach
    fun tearDown() = bridge.closeAll()

    private fun create(id: String = "my-pos-app", extra: String = ""): String =
        runBlocking { bridge.createClient("""{"clientId":"$id"$extra}""") }

    private fun fake(index: Int = 0) = backend.clients[index]

    private fun errorOf(block: suspend () -> Unit): BridgeException = assertFailsWith { runBlocking { block() } }

    private fun events(name: String) = emitter.named(name)

    // ------------------------------------------------------------------ lifecycle

    @Test
    fun createClientReturnsOpaqueIdsAndPassesOptions() {
        val a = create(extra = ""","commandTimeoutMs":1500,"tokenTimeoutMs":9000.0""")
        val b = create("other")
        assertEquals("hc_1", a)
        assertEquals("hc_2", b)
        assertEquals(ClientSpec("my-pos-app", 1500, 9000), backend.specs[0])
        assertEquals(ClientSpec("other", null, null), backend.specs[1])
    }

    @Test
    fun createClientRejectsBadOptions() {
        assertEquals("invalid_params", errorOf { bridge.createClient("""{"commandTimeoutMs":5}""") }.code)
        assertEquals("invalid_params", errorOf { bridge.createClient("""{"clientId":" "}""") }.code)
        assertEquals("invalid_params", errorOf { bridge.createClient("[1]") }.code)
        assertEquals("invalid_params", errorOf { bridge.createClient("""{"clientId":"a","commandTimeoutMs":-1}""") }.code)
        backend.createFailure = IllegalStateException("builder says no")
        assertEquals("internal_error", errorOf { bridge.createClient("""{"clientId":"a"}""") }.code)
    }

    @Test
    fun unknownClientIsInvalidParams() {
        assertEquals("invalid_params", errorOf { bridge.connect("hc_99") }.code)
        runBlocking { bridge.closeClient("hc_99"); bridge.cancel("hc_99", "r") } // ignored
    }

    @Test
    fun closeClientIsIdempotentClosesTheClientAndStopsEvents() {
        val id = create()
        val c = fake()
        runBlocking { bridge.subscribe(id, listOf("a.b")) }
        await { c.active("a.b") == 1 }
        c.conn.value = ConnectionState.CONNECTING
        await { events("halConnectionState").size == 1 }

        runBlocking { bridge.closeClient(id); bridge.closeClient(id) }
        assertTrue(c.closed)
        val before = emitter.events.size
        c.conn.value = ConnectionState.CONNECTED
        runBlocking { c.deliver(HalEvent("a.b", "1", null), "a.b") }
        c.invalidations.tryEmit("token_revoked") // nobody collects after close: must stay silent
        Thread.sleep(150)
        assertEquals(before, emitter.events.size)
        assertEquals("invalid_params", errorOf { bridge.connect(id) }.code)
        assertEquals(0, c.active("a.b"))
    }

    @Test
    fun closeClientCancelsInFlightExecutes() {
        val id = create()
        fake().onExecute = { _, _ -> awaitCancellation() }
        val call = CompletableDeferred<BridgeException>()
        Thread {
            call.complete(errorOf { bridge.execute(id, "r1", "slow", null) })
        }.start()
        await { fake().executed.isNotEmpty() }
        runBlocking { bridge.closeClient(id) }
        assertEquals("cancelled", runBlocking { call.await() }.code)
    }

    @Test
    fun closeAllClosesEveryClient() {
        create(); create("b")
        bridge.closeAll()
        assertTrue(backend.clients.all { it.closed })
        assertEquals("invalid_params", errorOf { bridge.connect("hc_1") }.code)
    }

    // ------------------------------------------------------------------ connection

    @Test
    fun connectionStatesAreMappedWithReasons() {
        val id = create()
        val c = fake()
        runBlocking { assertEquals("disconnected", bridge.getConnectionState(id)) }
        c.conn.value = ConnectionState.CONNECTING
        await { events("halConnectionState").size == 1 }
        c.conn.value = ConnectionState.CONNECTED
        await { events("halConnectionState").size == 2 }
        assertEquals(listOf("connecting", "connected"), events("halConnectionState").map { it.json["state"]!!.jsonPrimitive.content })
        assertEquals(id, events("halConnectionState")[0].json["clientId"]!!.jsonPrimitive.content)

        runBlocking { bridge.disconnect(id) }
        await { events("halConnectionState").size == 3 }
        val last = events("halConnectionState")[2].json
        assertEquals("disconnected", last["state"]!!.jsonPrimitive.content)
        assertEquals("manual", last["reason"]!!.jsonPrimitive.content)

        c.conn.value = ConnectionState.RECONNECTING
        await { events("halConnectionState").size == 4 }
        c.conn.value = ConnectionState.UNAVAILABLE
        await { events("halConnectionState").size == 5 }
        val un = events("halConnectionState")[4].json
        assertEquals("unavailable", un["state"]!!.jsonPrimitive.content)
        assertEquals("unavailable", un["reason"]!!.jsonPrimitive.content)
        assertNotNull(un["error"])
        runBlocking { assertEquals("unavailable", bridge.getConnectionState(id)) }
    }

    @Test
    fun connectAndDisconnectDelegate() {
        val id = create()
        runBlocking { bridge.connect(id); bridge.disconnect(id, true) }
        assertEquals(1, fake().connects.get())
        assertEquals(1, fake().disconnects.get())
    }

    @Test
    fun permanentDisconnectRefusesRemoteCallsUntilConnect() {
        val id = create()
        fake().requirements["local.m" to AuthTarget.METHOD] = AuthRequirement.NONE
        runBlocking { bridge.disconnect(id, true) }
        assertEquals("not_connected", errorOf { bridge.execute(id, "r1", "remote.m", null) }.code)
        assertEquals("not_connected", errorOf { bridge.requestToken(id, """{"clientId":"my-pos-app"}""") }.code)
        runBlocking { bridge.execute(id, "r2", "local.m", null) } // local route still works
        runBlocking { bridge.connect(id) }
        runBlocking { bridge.execute(id, "r3", "remote.m", null) }
    }

    // ------------------------------------------------------------------ tokens and auth

    @Test
    fun requestTokenReturnsTokenWithoutAdoptingIt() {
        val id = create()
        val json = runBlocking {
            bridge.requestToken(id, """{"clientId":"my-pos-app","serviceKey":"jwt","requestedPermissions":["printer","scanner"]}""")
        }
        val o = Json.parseToJsonElement(json).jsonObject
        assertEquals("tok-1", o["token"]!!.jsonPrimitive.content)
        assertEquals(listOf("printer"), o["permissions"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(1_700_000_000_000, o["expiresAt"]!!.jsonPrimitive.content.toLong())
        val spec = backend.tokenRequests.single()
        assertEquals("jwt", spec.serviceKey)
        assertEquals(listOf("printer", "scanner"), spec.requestedPermissions)
        assertEquals("my-pos-app", spec.client.clientId)
        assertTrue(fake().authenticated.isEmpty(), "must not adopt the token in the client session")
        assertTrue(emitter.events.none { it.raw.contains("jwt") })
    }

    @Test
    fun requestTokenWithoutKeyOrPermissionsAndNeverExpiring() {
        val id = create()
        backend.token = dev.duma.android.hal.client.core.TokenInfo("t", emptyList(), null)
        val o = Json.parseToJsonElement(runBlocking { bridge.requestToken(id, """{"clientId":"my-pos-app"}""") }).jsonObject
        assertFalse("expiresAt" in o)
        val spec = backend.tokenRequests.single()
        assertNull(spec.serviceKey)
        assertEquals(emptyList(), spec.requestedPermissions)
    }

    @Test
    fun requestTokenRejectsMismatchedBusinessClientIdAndBadArguments() {
        val id = create()
        assertEquals("invalid_params", errorOf { bridge.requestToken(id, """{"clientId":"someone-else"}""") }.code)
        assertEquals("invalid_params", errorOf { bridge.requestToken(id, """{}""") }.code)
        assertEquals("invalid_params", errorOf { bridge.requestToken(id, """{"clientId":"my-pos-app","requestedPermissions":"x"}""") }.code)
        assertEquals("invalid_params", errorOf { bridge.requestToken(id, """{"clientId":"my-pos-app","requestedPermissions":[" "]}""") }.code)
        assertTrue(backend.tokenRequests.isEmpty())
    }

    @Test
    fun requestTokenFailuresKeepServiceCodes() {
        val id = create()
        backend.tokenFailure = CommandFailedException("user_denied", "No", "FORBIDDEN")
        assertEquals("user_denied", errorOf { bridge.requestToken(id, """{"clientId":"my-pos-app"}""") }.code)
        backend.tokenFailure = null
        backend.tokenHang = true
        val call = CompletableDeferred<BridgeException>()
        Thread { call.complete(errorOf { bridge.requestToken(id, """{"clientId":"my-pos-app"}""") }) }.start()
        await { backend.tokenRequests.size == 2 }
        runBlocking { bridge.closeClient(id) }
        assertEquals("cancelled", runBlocking { call.await() }.code)
    }

    @Test
    fun setTokenAuthenticatesAndReportsAcceptance() {
        val id = create()
        runBlocking { bridge.setToken(id, "tok-A") }
        await { events("halAuthState").isNotEmpty() }
        val e = events("halAuthState").single().json
        assertEquals("authenticated", e["state"]!!.jsonPrimitive.content)
        assertEquals("tok-A", e["token"]!!.jsonPrimitive.content)
        assertEquals(listOf("tok-A"), fake().authenticated)
    }

    @Test
    fun rejectedPushedTokenIsReportedAndForgotten() {
        val id = create()
        fake().authenticateFailure = HalUnauthorizedException("bad token")
        runBlocking { bridge.setToken(id, "tok-bad") }
        await { events("halAuthState").isNotEmpty() }
        await { fake().clearCount.get() >= 1 }
        val e = events("halAuthState").first().json
        assertEquals("rejected", e["state"]!!.jsonPrimitive.content)
        assertEquals("tok-bad", e["token"]!!.jsonPrimitive.content)
        // The flow turning EXPIRED afterwards must not produce a second rejection of the same token.
        fake().auth.value = AuthState.EXPIRED
        Thread.sleep(100)
        assertEquals(1, events("halAuthState").count { it.json["state"]!!.jsonPrimitive.content == "rejected" })
    }

    @Test
    fun unreachableServiceKeepsTheToken() {
        val id = create()
        fake().authenticateFailure = ServiceUnavailableException()
        runBlocking { bridge.setToken(id, "tok-A") }
        await { fake().authenticated.isNotEmpty() }
        Thread.sleep(100)
        assertTrue(events("halAuthState").isEmpty())
        assertEquals(0, fake().clearCount.get())
    }

    @Test
    fun serviceSideExpiryOfTheSessionTokenIsReportedAsRejected() {
        val id = create()
        runBlocking { bridge.setToken(id, "tok-A") }
        await { events("halAuthState").size == 1 }
        fake().auth.value = AuthState.EXPIRED
        await { events("halAuthState").any { it.json["state"]!!.jsonPrimitive.content == "rejected" } }
        assertEquals("tok-A", events("halAuthState").last { it.json["state"]!!.jsonPrimitive.content == "rejected" }.json["token"]!!.jsonPrimitive.content)
    }

    @Test
    fun setTokenNullClears() {
        val id = create()
        runBlocking { bridge.setToken(id, "tok-A") }
        await { events("halAuthState").size == 1 }
        runBlocking { bridge.setToken(id, null) }
        assertEquals(1, fake().clearCount.get())
        await { events("halAuthState").any { it.json["state"]!!.jsonPrimitive.content == "unauthenticated" } }
    }

    @Test
    fun sessionInvalidationIsEmittedAndTheTokenDropped() {
        val id = create()
        runBlocking { bridge.setToken(id, "tok-A") }
        await { events("halAuthState").size == 1 }
        fake().invalidate("token_revoked")
        await { events("halSessionInvalidated").isNotEmpty() }
        val e = events("halSessionInvalidated").single().json
        assertEquals(id, e["clientId"]!!.jsonPrimitive.content)
        assertEquals("token_revoked", e["reason"]!!.jsonPrimitive.content)
        assertTrue(fake().clearCount.get() >= 1)
        // a later EXPIRED must not blame a token the bridge no longer holds
        fake().auth.value = AuthState.EXPIRED
        Thread.sleep(100)
        assertTrue(events("halAuthState").none { it.json["state"]!!.jsonPrimitive.content == "rejected" })
    }

    // ------------------------------------------------------------------ execute

    private fun exec(id: String, body: String?, provider: String? = null, source: String? = null, local: Boolean = false, params: String? = null): JsonObject {
        fake().onExecute = { _, _ -> HalResult(body, provider, source, local) }
        return Json.parseToJsonElement(runBlocking { bridge.execute(id, "r${System.nanoTime()}", "m", params) }).jsonObject
    }

    @Test
    fun executeWrapsEveryKindOfResult() {
        val id = create()
        assertEquals(Json.parseToJsonElement("""{"a":[1,2]}"""), exec(id, """{"a":[1,2]}""", "printer", "svc")["result"])
        assertEquals(Json.parseToJsonElement("[1,\"x\"]"), exec(id, "[1,\"x\"]")["result"])
        assertEquals(JsonPrimitive("text"), exec(id, "\"text\"")["result"])
        assertEquals(JsonPrimitive(42), exec(id, "42")["result"])
        assertEquals(JsonPrimitive(true), exec(id, "true")["result"])
        assertEquals(JsonNull, exec(id, "null")["result"])
        assertEquals(JsonNull, exec(id, null)["result"])
        val meta = exec(id, "1", "printer", "com.x/.Svc", local = true)
        assertEquals("printer", meta["provider"]!!.jsonPrimitive.content)
        assertEquals("com.x/.Svc", meta["sourceId"]!!.jsonPrimitive.content)
        assertTrue(meta["local"]!!.jsonPrimitive.boolean)
        val bare = exec(id, "1")
        assertFalse("provider" in bare)
        assertFalse(bare["local"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun executeDoesNotDoubleEncodeOrLimitLargeResults() {
        val id = create()
        val big = "x".repeat(3 * 1024 * 1024)
        val out = exec(id, "\"$big\"")
        assertEquals(big, out["result"]!!.jsonPrimitive.content)
    }

    @Test
    fun executePassesParamsThroughUntouched() {
        val id = create()
        fake().onExecute = { _, _ -> HalResult("null", null, null, false) }
        runBlocking {
            bridge.execute(id, "a", "m", """{"n":1,"s":"é"}""")
            bridge.execute(id, "b", "m", "null")
            bridge.execute(id, "c", "m", null)
            bridge.execute(id, "d", "m", "7")
        }
        assertEquals(listOf("""{"n":1,"s":"é"}""", null, null, "7"), fake().executed.map { it.second })
    }

    @Test
    fun cancelRejectsThePendingCallWithCancelled() {
        val id = create()
        fake().onExecute = { _, _ -> awaitCancellation() }
        val call = CompletableDeferred<BridgeException>()
        Thread { call.complete(errorOf { bridge.execute(id, "r1", "slow", null) }) }.start()
        await { fake().executed.isNotEmpty() }
        runBlocking { bridge.cancel(id, "other"); bridge.cancel(id, "r1") }
        assertEquals("cancelled", runBlocking { call.await() }.code)
        // the id is free again
        fake().onExecute = { _, _ -> HalResult("1", null, null, false) }
        runBlocking { bridge.execute(id, "r1", "m", null) }
    }

    @Test
    fun duplicateRequestIdIsRejected() {
        val id = create()
        fake().onExecute = { _, _ -> awaitCancellation() }
        val first = CompletableDeferred<BridgeException>()
        Thread { first.complete(errorOf { bridge.execute(id, "r1", "slow", null) }) }.start()
        await { fake().executed.isNotEmpty() }
        assertEquals("invalid_params", errorOf { bridge.execute(id, "r1", "slow", null) }.code)
        runBlocking { bridge.cancel(id, "r1") }
        assertEquals("cancelled", runBlocking { first.await() }.code)
    }

    @Test
    fun executeErrorsAreMapped() {
        val id = create()
        fake().onExecute = { _, _ -> throw CommandFailedException("device_unavailable", "No printer", "NOT_FOUND") }
        val e = errorOf { bridge.execute(id, "r1", "printer.print", null) }
        assertEquals("device_unavailable", e.code)
        assertEquals("No printer", e.message)
        assertEquals("invalid_params", errorOf { bridge.execute(id, "r2", " ", null) }.code)
    }

    @Test
    fun unauthorizedExecuteAlsoTellsJsToRenew() {
        val id = create()
        runBlocking { bridge.setToken(id, "tok-A") }
        await { events("halAuthState").size == 1 }
        fake().onExecute = { _, _ -> throw HalUnauthorizedException("expired") }
        assertEquals("unauthorized", errorOf { bridge.execute(id, "r1", "m", null) }.code)
        await { events("halAuthState").any { it.json["state"]!!.jsonPrimitive.content == "rejected" } }
        val rejected = events("halAuthState").first { it.json["state"]!!.jsonPrimitive.content == "rejected" }.json
        assertEquals("rejected", rejected["state"]!!.jsonPrimitive.content)
        assertEquals("tok-A", rejected["token"]!!.jsonPrimitive.content)
    }

    @Test
    fun unauthorizedWithoutAHeldTokenDoesNotEmitRejected() {
        val id = create()
        fake().onExecute = { _, _ -> throw HalUnauthorizedException("no token") }
        assertEquals("unauthorized", errorOf { bridge.execute(id, "r1", "m", null) }.code)
        assertTrue(events("halAuthState").isEmpty())
    }

    // ------------------------------------------------------------------ subscriptions

    @Test
    fun subscribeIsRefCountedPerPattern() {
        val id = create()
        val c = fake()
        runBlocking { bridge.subscribe(id, listOf("a.b", "x.*")); bridge.subscribe(id, listOf("a.b")) }
        await { c.active("a.b") == 1 && c.active("x.*") == 1 }
        assertEquals(1, c.startedCollectors["a.b"]!!.get())

        runBlocking { bridge.unsubscribe(id, listOf("a.b")) }
        Thread.sleep(100)
        assertEquals(1, c.active("a.b"), "second reference keeps the collector")
        runBlocking { bridge.unsubscribe(id, listOf("a.b", "unknown")) }
        await { c.active("a.b") == 0 }
        assertEquals(1, c.active("x.*"))
    }

    @Test
    fun eventsAreEmittedInOrderWithSourceAndRawData() {
        val id = create()
        val c = fake()
        runBlocking { bridge.subscribe(id, listOf("scanner.*")) }
        await { c.active("scanner.*") == 1 }
        runBlocking {
            c.deliver(HalEvent("scanner.scan", """{"code":"123"}""", "scanner"), "scanner.*")
            c.deliver(HalEvent("scanner.raw", "\"str\"", null), "scanner.*")
            c.deliver(HalEvent("scanner.n", "5", "s2"), "scanner.*")
        }
        await { events("halEvent").size == 3 }
        val all = events("halEvent").map { it.json }
        assertEquals(listOf("scanner.scan", "scanner.raw", "scanner.n"), all.map { it["event"]!!.jsonPrimitive.content })
        assertEquals(Json.parseToJsonElement("""{"code":"123"}"""), all[0]["data"])
        assertEquals("scanner", all[0]["source"]!!.jsonPrimitive.content)
        assertEquals(JsonPrimitive("str"), all[1]["data"])
        assertFalse("source" in all[1])
        assertEquals(JsonPrimitive(5), all[2]["data"])
        assertFalse(emitter.overlapped)
    }

    @Test
    fun overlappingPatternsDeliverAnEventOnce() {
        val id = create()
        val c = fake()
        runBlocking { bridge.subscribe(id, listOf("*", "a.b")) }
        await { c.active("*") == 1 && c.active("a.b") == 1 }
        runBlocking { c.deliver(HalEvent("a.b", "1", null), "*", "a.b") }
        await { events("halEvent").isNotEmpty() }
        Thread.sleep(100)
        assertEquals(1, events("halEvent").size)
    }

    @Test
    fun eventsOfDifferentClientsAreTaggedAndIsolated() {
        val a = create(); val b = create("b")
        runBlocking { bridge.subscribe(a, listOf("e")); bridge.subscribe(b, listOf("e")) }
        await { fake(0).active("e") == 1 && fake(1).active("e") == 1 }
        runBlocking { fake(1).deliver(HalEvent("e", "1", null), "e") }
        await { events("halEvent").isNotEmpty() }
        Thread.sleep(50)
        assertEquals(b, events("halEvent").single().json["clientId"]!!.jsonPrimitive.content)
    }

    @Test
    fun subscriptionStateOfTheRemoteLegIsReported() {
        val id = create()
        val c = fake()
        runBlocking { bridge.subscribe(id, listOf("hybrid.*", "local.*")) }
        c.subStates.value = mapOf(
            "hybrid.*" to SubscriptionState(SubscriptionState.Status.PENDING_REMOTE, remoteLeg = SubscriptionState.RemoteLeg.PENDING),
            "local.*" to SubscriptionState(SubscriptionState.Status.LOCAL_ONLY),
            "not.mine" to SubscriptionState(SubscriptionState.Status.ACTIVE, remoteLeg = SubscriptionState.RemoteLeg.ACTIVE),
        )
        await { events("halSubscriptionState").size == 1 }
        c.subStates.value = mapOf(
            "hybrid.*" to SubscriptionState(SubscriptionState.Status.ACTIVE, remoteLeg = SubscriptionState.RemoteLeg.ACTIVE),
        )
        await { events("halSubscriptionState").size == 2 }
        c.subStates.value = mapOf(
            "hybrid.*" to SubscriptionState(SubscriptionState.Status.PARTIAL, remoteLeg = SubscriptionState.RemoteLeg.DENIED),
        )
        await { events("halSubscriptionState").size == 3 }
        val states = events("halSubscriptionState").map { it.json["pattern"]!!.jsonPrimitive.content to it.json["remote"]!!.jsonPrimitive.content }
        assertEquals(listOf("hybrid.*" to "pending", "hybrid.*" to "active", "hybrid.*" to "denied"), states)
    }

    @Test
    fun failedCollectorReportsStateAndRestartsWhenTheTokenIsPushed() {
        val id = create()
        val c = fake()
        c.eventsFailure = CommandFailedException("forbidden", "no permission")
        runBlocking { bridge.subscribe(id, listOf("secret.*")) }
        await { events("halSubscriptionState").isNotEmpty() }
        val e = events("halSubscriptionState").single().json
        assertEquals("denied", e["remote"]!!.jsonPrimitive.content)
        assertEquals("no permission", e["error"]!!.jsonPrimitive.content)

        c.eventsFailure = null
        runBlocking { bridge.setToken(id, "tok-A") }
        await { c.active("secret.*") == 1 }
        assertEquals(2, c.startedCollectors["secret.*"]!!.get())
    }

    @Test
    fun unauthorizedSubscribeFailureTellsJsToRenew() {
        val id = create()
        runBlocking { bridge.setToken(id, "tok-A") }
        await { events("halAuthState").size == 1 }
        fake().eventsFailure = HalUnauthorizedException("rejected")
        runBlocking { bridge.subscribe(id, listOf("e")) }
        await { events("halAuthState").any { it.json["state"]!!.jsonPrimitive.content == "rejected" } }
        await { events("halSubscriptionState").isNotEmpty() }
        assertEquals("pending", events("halSubscriptionState").single().json["remote"]!!.jsonPrimitive.content)
    }

    @Test
    fun subscriptionsSurviveSessionInvalidationAndResumeWithoutResubscribe() {
        val id = create()
        val c = fake()
        runBlocking { bridge.subscribe(id, listOf("e")) }
        await { c.active("e") == 1 }
        c.invalidate("token_revoked")
        await { events("halSessionInvalidated").isNotEmpty() }
        assertEquals(1, c.active("e"), "the collector (desired subscription) stays")
        runBlocking { c.deliver(HalEvent("e", "1", null), "e") }
        await { events("halEvent").size == 1 }
    }

    @Test
    fun permanentDisconnectSuspendsCollectorsAndConnectResumesThem() {
        val id = create()
        val c = fake()
        runBlocking { bridge.subscribe(id, listOf("e")) }
        await { c.active("e") == 1 }
        runBlocking { bridge.disconnect(id, true) }
        await { c.active("e") == 0 }
        runBlocking { bridge.subscribe(id, listOf("late")) }
        Thread.sleep(50)
        assertEquals(0, c.active("late"))
        runBlocking { bridge.connect(id) }
        await { c.active("e") == 1 && c.active("late") == 1 }
    }

    @Test
    fun blankPatternIsRejected() {
        val id = create()
        assertEquals("invalid_params", errorOf { bridge.subscribe(id, listOf("ok", " ")) }.code)
        assertEquals(0, fake().startedCollectors.size)
    }

    // ------------------------------------------------------------------ authRequirement

    @Test
    fun authRequirementPassesThrough() {
        val id = create()
        fake().requirements["scale.read" to AuthTarget.METHOD] = AuthRequirement.NONE
        fake().requirements["scale.*" to AuthTarget.EVENT] = AuthRequirement.PARTIAL
        runBlocking {
            assertEquals("none", bridge.authRequirement(id, "scale.read", "method"))
            assertEquals("partial", bridge.authRequirement(id, "scale.*", "event"))
            assertEquals("required", bridge.authRequirement(id, "printer.print", "method"))
        }
        assertEquals("invalid_params", errorOf { bridge.authRequirement(id, "x", "bogus") }.code)
    }

    // ------------------------------------------------------------------ review fixes

    private fun rejectedEvents() = events("halAuthState").filter { it.json["state"]!!.jsonPrimitive.content == "rejected" }

    @Test
    fun unauthorizedExecuteStartedWithAnOldTokenDoesNotRejectTheNewOne() {
        val id = create()
        runBlocking { bridge.setToken(id, "tok-A") }
        await { events("halAuthState").size == 1 }
        val gate = CompletableDeferred<Unit>()
        fake().onExecute = { _, _ -> gate.await(); throw HalUnauthorizedException("A expired") }
        val call = CompletableDeferred<BridgeException>()
        Thread { call.complete(errorOf { bridge.execute(id, "r1", "m", null) }) }.start()
        await { fake().executed.isNotEmpty() }
        runBlocking { bridge.setToken(id, "tok-B") }
        await { events("halAuthState").count { it.json["token"]?.jsonPrimitive?.content == "tok-B" } == 1 }
        val clears = fake().clearCount.get()
        gate.complete(Unit)
        assertEquals("unauthorized", runBlocking { call.await() }.code)
        Thread.sleep(100)
        assertTrue(rejectedEvents().isEmpty())
        assertEquals(clears, fake().clearCount.get(), "B must not be cleared")
    }

    @Test
    fun unauthorizedCollectorStartedWithAnOldTokenDoesNotRejectTheNewOne() {
        val id = create()
        runBlocking { bridge.setToken(id, "tok-A") }
        await { events("halAuthState").size == 1 }
        val gate = CompletableDeferred<Unit>()
        fake().eventsGate = gate
        fake().eventsFailure = HalUnauthorizedException("A expired")
        runBlocking { bridge.subscribe(id, listOf("e")) }
        await { fake().startedCollectors["e"]?.get() == 1 }
        runBlocking { bridge.setToken(id, "tok-B") }
        await { events("halAuthState").count { it.json["token"]?.jsonPrimitive?.content == "tok-B" } == 1 }
        val clears = fake().clearCount.get()
        gate.complete(Unit)
        await { events("halSubscriptionState").isNotEmpty() }
        Thread.sleep(100)
        assertTrue(rejectedEvents().isEmpty())
        assertEquals(clears, fake().clearCount.get())
    }

    @Test
    fun collectorThatBeatsTheAdoptionOfAPushedTokenAttachesOnceItIsHeldInsteadOfRejectingIt() {
        val id = create()
        val c = fake()
        val gate = CompletableDeferred<Unit>()
        c.authenticateGate = gate // the engine has not finished taking the token when the subscription attaches
        c.eventsNeedToken = true
        runBlocking { bridge.setToken(id, "tok-A") }
        runBlocking { bridge.subscribe(id, listOf("e")) }
        await(what = "attempt without a token") { c.noTokenFailures.get() >= 1 }
        // "No token" is not the service refusing tok-A: JS is not told to renew and the token is kept.
        assertTrue(rejectedEvents().isEmpty(), "token rejected before it was ever presented")
        assertEquals(0, c.clearCount.get())
        assertEquals(0, c.active("e"))

        gate.complete(Unit)
        await(what = "re-attached subscription") { c.active("e") == 1 }
        await(what = "authenticated") { events("halAuthState").any { it.json["state"]!!.jsonPrimitive.content == "authenticated" } }
        assertTrue(rejectedEvents().isEmpty())
        assertEquals(0, c.clearCount.get())
        runBlocking { c.deliver(HalEvent("e", "1", null), "e") }
        await { events("halEvent").size == 1 }
    }

    @Test
    fun setTokenLandingWhileATokenIsBeingClearedIsNotWipedByThatClear() {
        for (viaInvalidation in listOf(false, true)) {
            val id = create("race-$viaInvalidation")
            val c = backend.clients.last()
            runBlocking { bridge.setToken(id, "tok-A") }
            await { c.engineToken == "tok-A" }
            await(what = "bridge collecting invalidations") { c.invalidations.subscriptionCount.value > 0 }
            val pusher = Thread { runBlocking { bridge.setToken(id, "tok-B") } }
            // Opens the window between the bridge dropping tok-A and the engine forgetting it: the new push is
            // started right there and the clear holds on until that push is either blocked behind it or has been
            // fully handed over to the engine.
            c.onClearToken = {
                c.onClearToken = {}
                pusher.start()
                await(what = "push blocked or adopted") {
                    pusher.state == Thread.State.BLOCKED || (!pusher.isAlive && c.engineToken == "tok-B")
                }
            }
            if (viaInvalidation) c.invalidations.tryEmit("token_revoked") else c.auth.value = AuthState.DENIED
            await(what = "tok-B pushed") { pusher.state != Thread.State.NEW && !pusher.isAlive }
            await(what = "tok-B adopted") { c.authenticated.contains("tok-B") }
            await(what = "settled") { c.auth.value == AuthState.AUTHENTICATED }
            assertEquals("tok-B", c.engineToken, "the clear of tok-A wiped tok-B (invalidation=$viaInvalidation)")
        }
    }

    @Test
    fun commandPushedRightAfterATokenWaitsForItsAdoptionInsteadOfRejectingIt() {
        val id = create()
        val c = fake()
        val gate = CompletableDeferred<Unit>()
        c.authenticateGate = gate // the engine has not taken the token yet when the command arrives
        c.executeNeedsToken = true
        runBlocking { bridge.setToken(id, "tok-A") }
        await { c.authenticated.size == 1 }
        val call = CompletableDeferred<String>()
        Thread { call.complete(runBlocking { bridge.execute(id, "r1", "m", null) }) }.start()
        // Hold the adoption back until the command has reached the engine (the old behaviour) or waits for it.
        await(what = "command waiting for adoption") { c.executed.isNotEmpty() || bridge.callsAwaitingAdoption(id) == 1 }
        assertTrue(c.executed.isEmpty(), "the command ran before the engine held the token")
        gate.complete(Unit)
        assertTrue(runBlocking { call.await() }.contains("result"))
        assertEquals(listOf("m"), c.executed.map { it.first })
        assertTrue(rejectedEvents().isEmpty())
        assertEquals(0, c.clearCount.get())
        assertEquals("tok-A", c.engineToken)
    }

    @Test
    fun commandThatNeverSawTheEngineHoldTheTokenDoesNotBlameIt() {
        val id = create(extra = ""","commandTimeoutMs":1000""")
        val c = fake()
        c.authenticateGate = CompletableDeferred() // adoption never completes within the wait
        c.executeNeedsToken = true
        runBlocking { bridge.setToken(id, "tok-A") }
        assertEquals("unauthorized", errorOf { bridge.execute(id, "r1", "m", null) }.code)
        assertTrue(rejectedEvents().isEmpty(), "a token the engine never received was reported as rejected")
        assertEquals(0, c.clearCount.get())
    }

    @Test
    fun staleExpiredStateDoesNotRejectATokenBeingPushed() {
        val id = create()
        runBlocking { bridge.setToken(id, "tok-A") }
        await { events("halAuthState").size == 1 }
        val gate = CompletableDeferred<Unit>()
        fake().authenticateGate = gate
        runBlocking { bridge.setToken(id, "tok-B") }
        await { fake().authenticated.size == 2 }
        fake().auth.value = AuthState.EXPIRED // left over from A
        Thread.sleep(100)
        assertTrue(rejectedEvents().isEmpty())
        gate.complete(Unit)
        await { events("halAuthState").any { it.json["token"]?.jsonPrimitive?.content == "tok-B" } }
        assertTrue(rejectedEvents().isEmpty())
    }

    @Test
    fun cancelArrivingBeforeExecuteIsHonoured() {
        val id = create()
        runBlocking { bridge.cancel(id, "r1") }
        assertEquals("cancelled", errorOf { bridge.execute(id, "r1", "m", null) }.code)
        assertTrue(fake().executed.isEmpty())
        // the tombstone is consumed: the id can be used again
        runBlocking { bridge.execute(id, "r1", "m", null) }
    }

    @Test
    fun cancelRacingExecuteNeverGetsLost() {
        val id = create()
        fake().onExecute = { _, _ -> awaitCancellation() }
        repeat(50) { i ->
            val rid = "race$i"
            val call = CompletableDeferred<BridgeException>()
            Thread { call.complete(errorOf { bridge.execute(id, rid, "m", null) }) }.start()
            runBlocking { bridge.cancel(id, rid) }
            assertEquals("cancelled", runBlocking { call.await() }.code, rid)
        }
    }

    @Test
    fun tombstonesAreBounded() {
        val id = create()
        runBlocking { for (i in 0 until 300) bridge.cancel(id, "t$i") }
        runBlocking { bridge.execute(id, "t0", "m", null) } // evicted
        assertEquals("cancelled", errorOf { bridge.execute(id, "t299", "m", null) }.code)
    }

    @Test
    fun quickConnectAfterPermanentDisconnectRelaunchesCollectors() {
        val id = create()
        val c = fake()
        runBlocking { bridge.subscribe(id, listOf("e")) }
        await { c.active("e") == 1 }
        repeat(20) {
            val before = events("halEvent").size
            runBlocking { bridge.disconnect(id, true); bridge.connect(id) }
            await(what = "event after reconnect $it") {
                runBlocking { c.deliver(HalEvent("e", "$it", null), "e") }
                events("halEvent").size > before
            }
        }
    }

    @Test
    fun createClientRacingCloseAllDoesNotLeakASession() {
        backend.onCreate = { bridge.closeAll() }
        assertEquals("cancelled", errorOf { bridge.createClient("""{"clientId":"x"}""") }.code)
        assertTrue(fake().closed)
        assertEquals("invalid_params", errorOf { bridge.connect("hc_1") }.code)
        backend.onCreate = {}
        assertEquals("hc_2", create()) // the bridge stays usable
    }

    // ------------------------------------------------------------------ callback facade

    private class Captor : BridgeCallback {
        val done = CompletableDeferred<Pair<String?, Pair<String, String>?>>()
        override fun resolve(resultJson: String?) { done.complete(resultJson to null) }
        override fun reject(code: String, message: String) { done.complete(null to (code to message)) }
        fun result() = runBlocking { done.await() }
    }

    @Test
    fun callbackFacadeResolvesAndRejects() {
        val cb = Captor()
        bridge.createClient("""{"clientId":"my-pos-app"}""", cb)
        val id = cb.result().first!!
        assertEquals("hc_1", id)

        val state = Captor(); bridge.getConnectionState(id, state)
        assertEquals("disconnected", state.result().first)

        val exec = Captor(); bridge.execute(id, "r1", "m", null, exec)
        assertEquals("""{"result":{"ok":true},"provider":"prov","sourceId":"src","local":false}""", exec.result().first)

        val sub = Captor(); bridge.subscribe(id, listOf("e"), sub)
        assertEquals(null to null, sub.result())

        val bad = Captor(); bridge.connect("nope", bad)
        assertEquals("invalid_params", bad.result().second!!.first)

        fake().onExecute = { _, _ -> throw CommandFailedException("device_busy", "busy") }
        val err = Captor(); bridge.execute(id, "r2", "m", null, err)
        assertEquals("device_busy" to "busy", err.result().second)

        val close = Captor(); bridge.closeClient(id, close)
        assertEquals(null to null, close.result())
        assertTrue(fake().closed)
    }

    // ------------------------------------------------------------------ shared catalog (system.describe / system.status)

    private fun offlineOutcome(failure: dev.duma.android.hal.client.core.HalException? = null) =
        dev.duma.android.hal.client.CatalogOutcome(
            HalResult("""{"mode":"offline","plugins":[],"interfaces":[]}""", null, null, true),
            failure,
        )

    @Test
    fun catalogMethodsWithALocalRuntimeAreServedByTheCatalogNotByExecute() {
        val id = create()
        fake().hasLocalRuntime = true
        for (m in listOf("system.describe", "system.status")) {
            val out = Json.parseToJsonElement(runBlocking { bridge.execute(id, "r-$m", m, """{"withSuper":true}""") }).jsonObject
            assertEquals("offline", out["result"]!!.jsonObject["mode"]!!.jsonPrimitive.content)
            assertTrue(out["local"]!!.jsonPrimitive.boolean)
        }
        assertTrue(fake().executed.isEmpty(), "the raw execute must not be used: ${fake().executed}")
        assertEquals(
            listOf(Triple("system.describe", """{"withSuper":true}""", true), Triple("system.status", """{"withSuper":true}""", true)),
            fake().catalogCalls.toList(),
        )
    }

    @Test
    fun catalogMethodsWithoutALocalRuntimeStayOnTheRawPath() {
        val id = create()
        runBlocking { bridge.execute(id, "r1", "system.describe", null) }
        assertEquals(listOf("system.describe" to null), fake().executed.toList())
        assertTrue(fake().catalogCalls.isEmpty())
        // and after a permanent disconnect it is still refused, as before
        runBlocking { bridge.disconnect(id, true) }
        assertEquals("not_connected", errorOf { bridge.execute(id, "r2", "system.describe", null) }.code)
    }

    @Test
    fun otherSystemMethodsStayOnTheRawPathEvenWithALocalRuntime() {
        val id = create()
        fake().hasLocalRuntime = true
        runBlocking { bridge.execute(id, "r1", "system.ping", null) }
        assertEquals(listOf("system.ping" to null), fake().executed.toList())
        assertTrue(fake().catalogCalls.isEmpty())
    }

    @Test
    fun catalogAfterAPermanentDisconnectIsLocalOnlyAndNeverRebindsHal() {
        val id = create()
        fake().hasLocalRuntime = true
        runBlocking { bridge.disconnect(id, true) }
        val connectsBefore = fake().connects.get()
        val out = Json.parseToJsonElement(runBlocking { bridge.execute(id, "r1", "system.describe", null) }).jsonObject
        assertEquals("offline", out["result"]!!.jsonObject["mode"]!!.jsonPrimitive.content)
        assertEquals(listOf(Triple("system.describe", null, false)), fake().catalogCalls.toList())
        assertEquals(connectsBefore, fake().connects.get(), "connect() must not be called")
        // connect() lifts the restriction: HAL is asked again
        runBlocking { bridge.connect(id); bridge.execute(id, "r2", "system.status", null) }
        assertEquals(true, fake().catalogCalls.last().third)
    }

    @Test
    fun anUnauthorizedHalBehindTheCatalogRejectsTheUsedToken() {
        val id = create()
        fake().hasLocalRuntime = true
        fake().onCatalog = { _, _, _ -> offlineOutcome(HalUnauthorizedException("revoked")) }
        runBlocking { bridge.setToken(id, "tok-A") }
        await { events("halAuthState").any { it.json["state"]!!.jsonPrimitive.content == "authenticated" } }
        val out = Json.parseToJsonElement(runBlocking { bridge.execute(id, "r1", "system.describe", null) }).jsonObject
        assertEquals("offline", out["result"]!!.jsonObject["mode"]!!.jsonPrimitive.content, "the call itself still succeeds")
        await { events("halAuthState").any { it.json["state"]!!.jsonPrimitive.content == "rejected" } }
        val rejected = events("halAuthState").single { it.json["state"]!!.jsonPrimitive.content == "rejected" }
        assertEquals("tok-A", rejected.json["token"]!!.jsonPrimitive.content)
        assertEquals(1, fake().clearCount.get())
    }

    @Test
    fun anUnauthorizedHalBehindTheCatalogWithoutATokenEmitsNothing() {
        val id = create()
        fake().hasLocalRuntime = true
        fake().onCatalog = { _, _, _ -> offlineOutcome(HalUnauthorizedException("no token")) }
        runBlocking { bridge.execute(id, "r1", "system.describe", null) }
        Thread.sleep(100)
        assertTrue(events("halAuthState").none { it.json["state"]!!.jsonPrimitive.content == "rejected" })
        assertEquals(0, fake().clearCount.get())
    }

    @Test
    fun otherRemoteFailuresBehindTheCatalogDoNotRejectTheToken() {
        val id = create()
        fake().hasLocalRuntime = true
        fake().onCatalog = { _, _, _ -> offlineOutcome(ServiceUnavailableException("down")) }
        runBlocking { bridge.setToken(id, "tok-A") }
        await { events("halAuthState").any { it.json["state"]!!.jsonPrimitive.content == "authenticated" } }
        runBlocking { bridge.execute(id, "r1", "system.describe", null) }
        Thread.sleep(100)
        assertTrue(events("halAuthState").none { it.json["state"]!!.jsonPrimitive.content == "rejected" })
    }

    @Test
    fun emitterFailureDoesNotStopTheStream() {
        var first = true
        val seen = java.util.concurrent.CopyOnWriteArrayList<String>()
        val b = HalBridge({ n, p -> if (first) { first = false; throw IllegalStateException("boom") } else seen += n }, backend, Dispatchers.Default)
        val id = runBlocking { b.createClient("""{"clientId":"x"}""") }
        fake().conn.value = ConnectionState.CONNECTING
        Thread.sleep(100)
        fake().conn.value = ConnectionState.CONNECTED
        await { seen.size == 1 }
        b.closeAll()
        assertTrue(id.isNotEmpty())
    }
}
