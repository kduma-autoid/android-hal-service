package dev.duma.android.hal.client

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.client.core.AuthState
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.HalDisposedException
import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.client.core.HalRuntimeRegistry
import dev.duma.android.hal.client.core.HalUnauthorizedException
import dev.duma.android.hal.client.core.LocalCatalog
import dev.duma.android.hal.client.core.ProviderChange
import dev.duma.android.hal.client.core.ServiceUnavailableException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HalClientTest {
    private val executor = TestExecutor()
    private val clients = mutableListOf<HalClient>()
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        HalRuntimeRegistry.localRuntime = null
    }

    @After
    fun tearDown() {
        clients.forEach { it.close() }
        HalRuntimeRegistry.localRuntime = null
        executor.shutdown()
    }

    private fun client(
        conn: FakeConnection = FakeConnection(),
        mode: HalMode = HalMode.REMOTE_ONLY,
        token: String? = "tok",
        configure: (HalClientBuilder) -> Unit = {},
    ) = newTestClient(conn, executor, mode, token, configure).also { clients += it }

    private fun <T> blocking(block: suspend kotlinx.coroutines.CoroutineScope.() -> T): T = runBlocking { withTimeout(10_000) { block() } }

    // ---- builder validation

    @Test
    fun builderRequiresClientId() {
        val e = assertFailsWith<IllegalArgumentException> { HalClient.builder(ctx).build() }
        assertTrue("clientId" in e.message!!)
        assertFailsWith<IllegalArgumentException> { HalClient.builder(ctx).clientId("  ").build() }
    }

    @Test
    fun builderRejectsBadValues() {
        fun b() = HalClient.builder(ctx).clientId("a")
        assertFailsWith<IllegalArgumentException> { b().commandTimeout(0).build() }
        assertFailsWith<IllegalArgumentException> { b().tokenRequestTimeout(-1).build() }
        assertFailsWith<IllegalArgumentException> { b().maxReconnectDelay(0).build() }
        assertFailsWith<IllegalArgumentException> { b().requestedPermissions("printer", " ").build() }
        assertFailsWith<IllegalArgumentException> { b().localRoute("", "p") }
        assertFailsWith<IllegalArgumentException> { b().localRoutePrefix("x", "") }
        assertFailsWith<IllegalArgumentException> { b().servicePackage("").build() }
    }

    @Test
    fun localRoutesOnlyInAutoMode() {
        HalRuntimeRegistry.localRuntime = FakeRuntime()
        for (m in listOf(HalMode.REMOTE_ONLY, HalMode.LOCAL_ONLY)) {
            assertFailsWith<IllegalStateException> {
                HalClient.builder(ctx).clientId("a").mode(m).localRoute("x.y", "p").build()
            }
        }
    }

    @Test
    fun localOnlyWithoutRuntimeFailsAtBuild() {
        val e = assertFailsWith<IllegalStateException> { HalClient.builder(ctx).clientId("a").mode(HalMode.LOCAL_ONLY).build() }
        assertTrue("HalEmbeddedPlugins.install" in e.message!!)
    }

    @Test
    fun buildDoesNoWork() {
        val conn = FakeConnection()
        client(conn)
        assertEquals(0, conn.connects.get())
        assertEquals(ConnectionState.DISCONNECTED, conn.state.value)
    }

    // ---- composition

    @Test
    fun autoWithoutRuntimeIsRemoteOnly() {
        val c = client(mode = HalMode.AUTO)
        @OptIn(InternalHalApi::class)
        assertEquals(AuthRequirement.REQUIRED, c.authRequirement("printer.print", AuthTarget.METHOD))
        assertEquals(HalMode.AUTO, c.mode)
    }

    @Test
    fun autoWithRuntimeRoutesPrivateLocallyAndStartsOwnership() {
        val rt = FakeRuntime()
        rt.cat.value = LocalCatalog(listOf(privatePlugin("scale", "scale.read")))
        HalRuntimeRegistry.localRuntime = rt
        val conn = FakeConnection()
        val c = client(conn, HalMode.AUTO, token = null) { it.localRoute("scale.read", "scale") }
        val r = blocking { c.execute("scale.read") }
        assertTrue(r.executedLocally)
        assertEquals(listOf("scale.read"), rt.calls)
        assertTrue(conn.session.executed.isEmpty(), "no HAL involved, no token needed")
        assertEquals(1, rt.attached.get())
        @OptIn(InternalHalApi::class)
        assertEquals(AuthRequirement.NONE, c.authRequirement("scale.read", AuthTarget.METHOD))
    }

    @Test
    fun ownershipIsReleasedWhenHalChoosesAnotherCopy() {
        val rt = FakeRuntime()
        rt.cat.value = LocalCatalog(
            listOf(privatePlugin("p1", "p1.run").copy(shared = true, sourceId = "com.app/.Slot0")),
        )
        HalRuntimeRegistry.localRuntime = rt
        val conn = FakeConnection()
        conn.session.onExecute = { m, _ ->
            if (m == "system.describe") {
                dev.duma.android.hal.client.core.HalResult(
                    """{"plugins":[{"pluginId":"p1","name":"p1","version":1,"capabilities":["p1"],"implementation":{"source":"built_in","sourceId":"other:p1"},
                        |"groups":[{"methods":[{"name":"p1.run","description":"d"}],"events":[]}]}],"interfaces":[]}""".trimMargin(),
                    null, null, false,
                )
            } else dev.duma.android.hal.client.core.HalResult("{}", null, null, false)
        }
        val c = client(conn, HalMode.AUTO)
        blocking { c.connect() }
        awaitUntil { rt.released.contains("p1") }
    }

    @Test
    fun remoteOnlyIgnoresLocalRuntime() {
        val rt = FakeRuntime()
        rt.cat.value = LocalCatalog(listOf(privatePlugin("scale", "scale.read")))
        HalRuntimeRegistry.localRuntime = rt
        val conn = FakeConnection()
        val c = client(conn, HalMode.REMOTE_ONLY)
        val r = blocking { c.execute("scale.read") }
        assertFalse(r.executedLocally)
        assertTrue(rt.calls.isEmpty())
        assertEquals(0, rt.attached.get())
        assertEquals(listOf("scale.read"), conn.session.executed.filter { !it.startsWith("system.") })
    }

    @Test
    fun localOnlyNeverBinds() {
        val rt = FakeRuntime()
        rt.cat.value = LocalCatalog(listOf(privatePlugin("scale", "scale.read")))
        HalRuntimeRegistry.localRuntime = rt
        val conn = FakeConnection()
        var factoryCalls = 0
        val c = client(conn, HalMode.LOCAL_ONLY) { it.remoteConnectionFactory = { _, _ -> factoryCalls++; conn } }
        assertEquals(ConnectionState.UNAVAILABLE, c.connectionState.value)
        assertTrue(blocking { c.execute("scale.read") }.executedLocally)
        blocking { c.connect() } // no-op
        assertEquals(0, factoryCalls)
        assertEquals(0, conn.connects.get())
        assertFailsWith<ServiceUnavailableException> { blocking { c.requestToken() } }
        @OptIn(InternalHalApi::class)
        assertEquals(AuthRequirement.NONE, c.authRequirement("anything", AuthTarget.EVENT))
    }

    // ---- Kotlin API

    @Test
    fun executeGoesThroughSession() {
        val conn = FakeConnection()
        val c = client(conn)
        val r = blocking { c.execute("printer.print", buildJsonObject { put("a", 1) }) }
        assertEquals("prov", r.provider)
        assertFalse(r.executedLocally)
        assertEquals(AuthState.AUTHENTICATED, c.authState.value)
        awaitUntil { c.connectionState.value == ConnectionState.CONNECTED }
    }

    @Test
    fun executeWithoutTokenIsUnauthorized() {
        val c = client(token = null)
        assertFailsWith<HalUnauthorizedException> { blocking { c.execute("printer.print") } }
    }

    @Test
    fun requestTokenAndAuthenticate() {
        val conn = FakeConnection()
        val c = client(conn, token = null) { it.serviceKey("key") }
        val t = blocking { c.requestToken() }
        assertEquals("tok", t.token)
        blocking { c.authenticate("other") }
        c.clearToken()
        assertEquals(AuthState.UNAUTHENTICATED, c.authState.value)
    }

    @Test
    fun remoteEventsFlow() {
        val conn = FakeConnection()
        val c = client(conn)
        val got = blocking {
            val d = kotlinx.coroutines.CompletableDeferred<HalEvent>()
            val job = launch { d.complete(c.events("scanner.onScan").first()) }
            awaitUntilSuspend { conn.session.subscribed.contains("scanner.onScan") }
            conn.eventFlow.emit(HalEvent("scanner.onScan", "{}", "scanner"))
            val e = d.await()
            job.cancel()
            e
        }
        assertEquals("scanner", got.source)
    }

    @Test
    fun getDescribeWithoutRuntimeIsHalsAnswer() {
        val c = client()
        assertEquals(EMPTY_DESCRIBE, blocking { c.getDescribe() }.body)
    }

    @Test
    fun getDescribeIsMergedWithLocalPlugins() {
        val rt = FakeRuntime()
        rt.cat.value = LocalCatalog(listOf(privatePlugin("scale", "scale.read")))
        HalRuntimeRegistry.localRuntime = rt
        val c = client(mode = HalMode.AUTO)
        val r = blocking { c.getDescribe() }
        assertFalse(r.executedLocally)
        val ids = Json.parseToJsonElement(r.body!!).jsonObject["plugins"]!!.jsonArray.map { it.jsonObject["pluginId"]!!.jsonPrimitive.content }
        assertEquals(listOf("scale"), ids)
    }

    @Test
    fun getDescribeOfflineFallsBackToLocalCatalog() {
        val rt = FakeRuntime()
        rt.cat.value = LocalCatalog(listOf(privatePlugin("scale", "scale.read")))
        HalRuntimeRegistry.localRuntime = rt
        val conn = FakeConnection().apply { connectFailure = dev.duma.android.hal.client.core.HalNotInstalledException() }
        val c = client(conn, HalMode.AUTO)
        val r = blocking { c.getDescribe() }
        assertTrue(r.executedLocally)
        val root = Json.parseToJsonElement(r.body!!).jsonObject
        assertEquals("offline", root["mode"]!!.jsonPrimitive.content)
        assertEquals(1, root["plugins"]!!.jsonArray.size)
        assertEquals("hal_not_installed", root["remoteError"]!!.jsonObject["code"]!!.jsonPrimitive.content)
        assertNotNull(root["remoteError"]!!.jsonObject["message"])
    }

    @Test
    fun getStatusAddsLocalSection() {
        val rt = FakeRuntime()
        rt.cat.value = LocalCatalog(listOf(privatePlugin("scale", "scale.read")))
        HalRuntimeRegistry.localRuntime = rt
        val conn = FakeConnection()
        conn.session.onExecute = { m, _ -> dev.duma.android.hal.client.core.HalResult("""{"version":"1"}""", null, null, false) }
        val c = client(conn, HalMode.AUTO)
        val root = Json.parseToJsonElement(blocking { c.getStatus() }.body!!).jsonObject
        assertEquals("1", root["version"]!!.jsonPrimitive.content)
        assertEquals("scale", root["local"]!!.jsonObject["plugins"]!!.jsonArray.single().jsonObject["pluginId"]!!.jsonPrimitive.content)
        // Offline: local-only status instead of the error.
        val failing = FakeConnection().apply { connectFailure = dev.duma.android.hal.client.core.HalNotInstalledException() }
        val off = client(failing, HalMode.AUTO)
        val body = Json.parseToJsonElement(blocking { off.getStatus() }.body!!).jsonObject
        assertEquals("offline", body["mode"]!!.jsonPrimitive.content)
        assertEquals("hal_not_installed", body["remoteError"]!!.jsonObject["code"]!!.jsonPrimitive.content)
    }

    @Test
    fun unauthorizedDescribeFallbackReportsTheReason() {
        val rt = FakeRuntime()
        HalRuntimeRegistry.localRuntime = rt
        val c = client(FakeConnection(), HalMode.AUTO, token = null)
        val root = Json.parseToJsonElement(blocking { c.getDescribe() }.body!!).jsonObject
        assertEquals("unauthorized", root["remoteError"]!!.jsonObject["code"]!!.jsonPrimitive.content)
    }

    @Test
    fun localOnlyOfflineViewHasNoRemoteError() {
        HalRuntimeRegistry.localRuntime = FakeRuntime()
        val c = client(mode = HalMode.LOCAL_ONLY)
        val root = Json.parseToJsonElement(blocking { c.getDescribe() }.body!!).jsonObject
        assertNull(root["remoteError"])
    }

    @Test
    fun requestTokenWithPermissionsSendsThem() {
        val conn = FakeConnection()
        var sent: String? = null
        conn.session.onRequestToken = { sent = it; tokenBody("tok") }
        val c = client(conn, token = null) { it.serviceKey("k").requestedPermissions("printer") }
        blocking { c.requestToken(listOf("scanner")) }
        assertTrue(sent!!.contains("\"requestedPermissions\":[\"scanner\"]"), sent)
    }

    @Test
    fun providerChangesReportsCatalogChangeOnly() {
        val rt = FakeRuntime()
        HalRuntimeRegistry.localRuntime = rt
        val c = client(mode = HalMode.AUTO)
        val got = java.util.concurrent.CopyOnWriteArrayList<ProviderChange>()
        blocking {
            val job = launch { c.providerChanges.toList(got) }
            kotlinx.coroutines.delay(300)
            // Local plugin becomes available: merged catalog changes.
            rt.cat.value = LocalCatalog(listOf(privatePlugin("scale", "scale.read")))
            awaitUntilSuspend { got.isNotEmpty() }
            job.cancel()
        }
        assertEquals(dev.duma.android.hal.client.core.ProviderChangeReason.LOCAL_CATALOG, got.first().reason)
    }

    @Test
    fun catalogConflictsEmptyWithoutLocalPlugins() {
        assertTrue(client().catalogConflicts.isEmpty())
    }

    @Test
    fun authRequirementForEventsAndMethods() {
        val rt = FakeRuntime()
        rt.cat.value = LocalCatalog(
            listOf(privatePlugin("scale", "scale.read", events = listOf("scale.onChange"))),
        )
        HalRuntimeRegistry.localRuntime = rt
        val c = client(mode = HalMode.AUTO)
        @OptIn(InternalHalApi::class)
        run {
            assertEquals(AuthRequirement.PARTIAL, c.authRequirement("scale.*", AuthTarget.EVENT))
            assertEquals(AuthRequirement.REQUIRED, c.authRequirement("printer.onJam", AuthTarget.EVENT))
            assertEquals(AuthRequirement.NONE, c.authRequirement("scale.read", AuthTarget.METHOD))
            assertEquals(AuthRequirement.REQUIRED, c.authRequirement("system.status", AuthTarget.METHOD))
        }
    }

    // ---- shared catalog entry point of the bridge

    private fun localScale(): FakeRuntime {
        val rt = FakeRuntime()
        rt.cat.value = LocalCatalog(listOf(privatePlugin("scale", "scale.read")))
        HalRuntimeRegistry.localRuntime = rt
        return rt
    }

    private fun obj(r: dev.duma.android.hal.client.core.HalResult) = Json.parseToJsonElement(r.body!!).jsonObject

    @OptIn(InternalHalApi::class)
    @Test
    fun hasLocalRuntimeFollowsTheComposition() {
        assertFalse(client(mode = HalMode.AUTO).hasLocalRuntime)
        localScale()
        assertTrue(client(mode = HalMode.AUTO).hasLocalRuntime)
        assertFalse(client(mode = HalMode.REMOTE_ONLY).hasLocalRuntime, "a local runtime is ignored in REMOTE_ONLY")
    }

    @OptIn(InternalHalApi::class)
    @Test
    fun rawExecuteOfTheCatalogMethodsStaysOnTheRouter() {
        localScale()
        val conn = FakeConnection()
        conn.session.onExecute = { m, _ -> dev.duma.android.hal.client.core.HalResult("""{"raw":"$m"}""", null, null, false) }
        val c = client(conn, HalMode.AUTO)
        assertEquals("""{"raw":"system.describe"}""", blocking { c.execute("system.describe") }.body)
        assertEquals("""{"raw":"system.status"}""", blocking { c.execute("system.status") }.body)
        assertEquals(AuthRequirement.REQUIRED, c.authRequirement("system.describe", AuthTarget.METHOD))
    }

    @OptIn(InternalHalApi::class)
    @Test
    fun catalogWithoutQueryRemoteNeverTouchesHal() {
        localScale()
        val conn = FakeConnection().apply { connectFailure = IllegalStateException("must not connect") }
        val c = client(conn, HalMode.AUTO)
        for (m in listOf("system.describe", "system.status")) {
            val out = blocking { c.catalog(m, null, queryRemote = false) }
            assertNull(out.remoteFailure)
            assertTrue(out.result.executedLocally)
            assertEquals("offline", obj(out.result)["mode"]!!.jsonPrimitive.content)
            assertFalse("remoteError" in obj(out.result))
        }
        assertEquals(0, conn.connects.get())
    }

    @OptIn(InternalHalApi::class)
    @Test
    fun catalogReportsTheHalFailureStructurally() {
        localScale()
        val unauthorized = client(FakeConnection(), HalMode.AUTO, token = null)
        val a = blocking { unauthorized.catalog("system.describe", "{}", queryRemote = true) }
        assertTrue(a.remoteFailure is HalUnauthorizedException, "was ${a.remoteFailure}")
        assertEquals("unauthorized", obj(a.result)["remoteError"]!!.jsonObject["code"]!!.jsonPrimitive.content)

        val missing = client(FakeConnection().apply { connectFailure = dev.duma.android.hal.client.core.HalNotInstalledException() }, HalMode.AUTO)
        val b = blocking { missing.catalog("system.status", null, queryRemote = true) }
        assertTrue(b.remoteFailure is dev.duma.android.hal.client.core.HalNotInstalledException)
        assertEquals("hal_not_installed", obj(b.result)["remoteError"]!!.jsonObject["code"]!!.jsonPrimitive.content)
    }

    @OptIn(InternalHalApi::class)
    @Test
    fun catalogOnlineIsTheMergedBodyAndForwardsTheFlags() {
        localScale()
        val conn = FakeConnection()
        val c = client(conn, HalMode.AUTO)
        val sent = java.util.concurrent.CopyOnWriteArrayList<String?>()
        conn.session.onExecute = { m, p ->
            if (m == "system.describe" && p != null) sent += p
            dev.duma.android.hal.client.core.HalResult(EMPTY_DESCRIBE, null, null, false)
        }
        val out = blocking { c.catalog("system.describe", """{"withSuper":"true","withExperimental":true,"x":1}""", queryRemote = true) }
        assertNull(out.remoteFailure)
        assertEquals("online", obj(out.result)["mode"]!!.jsonPrimitive.content)
        assertEquals(listOf("scale"), obj(out.result)["plugins"]!!.jsonArray.map { it.jsonObject["pluginId"]!!.jsonPrimitive.content })
        assertEquals("""{"withSuper":true,"withExperimental":true}""", sent.single())
    }

    @OptIn(InternalHalApi::class)
    @Test
    fun catalogReadsUnusableDescribeParamsAsFalse() {
        localScale()
        val conn = FakeConnection()
        val c = client(conn, HalMode.AUTO)
        val sent = java.util.concurrent.CopyOnWriteArrayList<String?>()
        conn.session.onExecute = { m, p ->
            if (m == "system.describe" && p != null) sent += p
            dev.duma.android.hal.client.core.HalResult(EMPTY_DESCRIBE, null, null, false)
        }
        for (p in listOf(null, "", "  ", "[true]", "42", "\"true\"", "{bad", """{"withSuper":1,"withExperimental":"yes"}""", """{"withSuper":{"a":true}}""")) {
            blocking { c.catalog("system.describe", p, queryRemote = true) }
        }
        assertEquals(9, sent.size)
        assertTrue(sent.all { it == """{"withSuper":false,"withExperimental":false}""" }, "$sent")
    }

    @OptIn(InternalHalApi::class)
    @Test
    fun catalogRejectsOtherMethods() {
        localScale()
        val c = client(mode = HalMode.AUTO)
        assertFailsWith<IllegalArgumentException> { blocking { c.catalog("system.ping", null, queryRemote = true) } }
    }

    @OptIn(InternalHalApi::class)
    @Test
    fun catalogInLocalOnlyModeNeverAsksHal() {
        localScale()
        val conn = FakeConnection()
        val c = client(conn, HalMode.LOCAL_ONLY)
        val out = blocking { c.catalog("system.describe", "{}", queryRemote = true) }
        assertNull(out.remoteFailure)
        assertEquals("offline", obj(out.result)["mode"]!!.jsonPrimitive.content)
        assertEquals(0, conn.connects.get())
    }

    // ---- close semantics

    @Test
    fun closeIsIdempotentAndDisposesEverything() {
        val rt = FakeRuntime()
        HalRuntimeRegistry.localRuntime = rt
        val conn = FakeConnection()
        val c = client(conn, HalMode.AUTO)
        blocking { c.connect() }
        c.close()
        c.close()
        assertEquals(ConnectionState.DISPOSED, c.connectionState.value)
        assertTrue(conn.disposed)
        assertEquals(1, rt.detached.get())
        assertFailsWith<HalDisposedException> { blocking { c.execute("a.b") } }
        assertFailsWith<HalDisposedException> { blocking { c.connect() } }
        assertFailsWith<HalDisposedException> { blocking { c.getDescribe() } }
        assertFailsWith<HalDisposedException> { c.disconnect() }
        assertFailsWith<HalDisposedException> { blocking { c.events("x").first() } }
    }

    @Test
    fun closeFailsInFlightKotlinCalls() {
        val conn = FakeConnection()
        conn.session.onExecute = { _, _ -> kotlinx.coroutines.awaitCancellation() }
        val c = client(conn)
        blocking {
            val d = async { runCatching { c.execute("slow.op") } }
            awaitUntilSuspend { conn.session.executed.contains("slow.op") }
            c.close()
            assertTrue(d.await().exceptionOrNull() is HalDisposedException)
        }
    }

    @Test
    fun providerChangesAndConflictUpdatesCompleteOnClose() {
        HalRuntimeRegistry.localRuntime = FakeRuntime()
        val c = client(mode = HalMode.AUTO)
        blocking {
            val changes = launch { c.providerChanges.collect { } }
            val conflicts = launch { c.catalogConflictUpdates().collect { } }
            kotlinx.coroutines.delay(300)
            c.close()
            changes.join()
            conflicts.join()
            assertTrue(changes.isCompleted && !changes.isCancelled)
            assertTrue(conflicts.isCompleted && !conflicts.isCancelled)
        }
    }

    @Test
    fun otherDescribeFailuresPropagateInsteadOfFallingBack() {
        HalRuntimeRegistry.localRuntime = FakeRuntime()
        val conn = FakeConnection()
        conn.session.onExecute = { _, _ -> throw dev.duma.android.hal.client.core.CommandFailedException("bad_request", "nope") }
        val c = client(conn, HalMode.AUTO)
        assertFailsWith<dev.duma.android.hal.client.core.CommandFailedException> { blocking { c.getDescribe() } }
        assertFailsWith<dev.duma.android.hal.client.core.CommandFailedException> { blocking { c.getStatus() } }
    }

    @Test
    fun emptyOrBlankPermissionListsFailFast() {
        val c = client()
        assertFailsWith<IllegalArgumentException> { blocking { c.requestToken(emptyList()) } }
        assertFailsWith<IllegalArgumentException> { c.requestTokenAsync(listOf(" "), java.util.function.Consumer { }, java.util.function.Consumer { }) }
    }

    @Test
    fun sessionInvalidationsEmitOncePerInvalidationAndCompleteOnClose() {
        val conn = FakeConnection()
        val c = client(conn)
        blocking { c.connect() }
        val got = java.util.concurrent.CopyOnWriteArrayList<String>()
        @OptIn(InternalHalApi::class)
        blocking {
            val job = launch { c.sessionInvalidations.collect { got += it } }
            kotlinx.coroutines.delay(200)
            conn.session.inv.emit("token_revoked")
            awaitUntilSuspend { got.size == 1 }
            kotlinx.coroutines.delay(200)
            assertEquals(listOf("token_revoked"), got.toList())
            c.close()
            job.join()
            assertTrue(job.isCompleted && !job.isCancelled)
        }
    }

    @Test
    fun sessionInvalidationsIsSubscribedUpstreamWhenAnUndispatchedLaunchReturns() = runTest {
        val conn = FakeConnection()
        val c = client(conn)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { c.connect() } // real time: connect() has a timeout
        val got = java.util.concurrent.CopyOnWriteArrayList<String>()
        @OptIn(InternalHalApi::class)
        val job = launch(start = CoroutineStart.UNDISPATCHED) { c.sessionInvalidations.collect { got += it } }
        // No runCurrent/yield: the subscription must already exist, or this replay-free emission is lost.
        conn.session.inv.emit("token_revoked")
        // Delivery may hop threads inside the engine; wait in real time (runTest would skip delays).
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            withTimeout(10_000) { while (got.isEmpty()) kotlinx.coroutines.delay(10) }
        }
        assertEquals(listOf("token_revoked"), got.toList())
        c.close()
        job.join()
        assertTrue(job.isCompleted && !job.isCancelled)
    }

    @Test
    fun sessionInvalidationsCompletesNormallyOnCloseEvenWhenUpstreamIsSilent() = runTest {
        val c = client()
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { c.connect() } // real time: connect() has a timeout
        @OptIn(InternalHalApi::class)
        val job = launch(start = CoroutineStart.UNDISPATCHED) { c.sessionInvalidations.collect { } }
        kotlinx.coroutines.yield()
        assertTrue(job.isActive)
        c.close()
        job.join()
        assertTrue(job.isCompleted && !job.isCancelled)
    }

    @Test
    fun untilClosedFlowCompletesImmediatelyWhenTheClientIsAlreadyClosed() = runTest {
        val c = client()
        c.close()
        // catalogConflictUpdates() is the public flow built on untilClosed() that does not reject a closed client.
        assertEquals(emptyList(), c.catalogConflictUpdates().toList())
    }

    @Test
    fun publicBuilderFactoryHookBuildsARealClient() {
        val conn = FakeConnection()
        @OptIn(InternalHalApi::class)
        val c = HalClient.builder(ctx).clientId("x").token("t").callbackExecutor(executor)
            .remoteConnectionFactory { _, _ -> conn }.build()
        clients += c
        assertFalse(blocking { c.execute("a.b") }.executedLocally)
    }

    @Test
    fun blankTokenIsRejectedAsIllegalArgument() {
        assertFailsWith<IllegalArgumentException> { HalClient.builder(ctx).clientId("a").token("").build() }
    }

    @Test
    fun disconnectIsReusable() {
        val conn = FakeConnection()
        val c = client(conn)
        blocking { c.connect() }
        c.disconnect()
        awaitUntil { c.connectionState.value == ConnectionState.DISCONNECTED }
        blocking { c.execute("a.b") }
        awaitUntil { c.connectionState.value == ConnectionState.CONNECTED }
        assertNull(null)
        assertNotNull(c)
    }

    private fun awaitUntil(timeoutMs: Long = 10_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!cond()) {
            check(System.currentTimeMillis() < end) { "condition not met" }
            Thread.sleep(10)
        }
    }

    private suspend fun awaitUntilSuspend(timeoutMs: Long = 10_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!cond()) {
            check(System.currentTimeMillis() < end) { "condition not met" }
            kotlinx.coroutines.delay(10)
        }
    }
}
