package dev.duma.android.hal.service.e2e

import dev.duma.android.hal.client.HalClient
import dev.duma.android.hal.client.HalMode
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.HalNotInstalledException
import dev.duma.android.hal.client.core.ServiceUnavailableException
import kotlinx.serialization.json.jsonObject
import dev.duma.android.hal.routing.PluginSource
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Plan section 18.4 end to end, inside one JVM (Robolectric): the real SDK, the real embedded host, HAL Service's real
 * registry/auth/handler/transports (AIDL, WebSocket, HTTP on a real Netty server), and fake packages in between.
 *
 * Each test replays the phases before it (the numbered "phase" helpers) and then asserts its own, so a failure names
 * the step and tests stay independent of one another and of the order JUnit picks.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class E2EScenarioTest : E2EBase() {

    // ------------------------------------------------------------------------------------ T1

    /** Steps 1-2: the POS app with its embedded Alpha, no HAL on the device. */
    @Test
    fun `T1 standalone POS runs its embedded Alpha without HAL`() {
        world.installPos()
        val client = posClient()
        val notices = client.collect("demo.notice")

        val echo = client.run("demo.echo", """{"text":"hello"}""")
        assertEquals("HELLO", echo.result())
        assertTrue("runs in the app's own process", echo.executedLocally)
        assertEquals("demo.alpha", echo.provider)

        assertEquals("""{"emitted":true}""", client.run("demo.emit", """{"message":"ping"}""").body)
        Pump.until("demo.notice arrives locally") { notices.isNotEmpty() }
        assertEquals("demo.notice", notices.first().name)
        assertEquals("""{"message":"ping"}""", notices.first().data)
        assertEquals("demo.alpha", notices.first().source)

        // HAL is not installed: nothing was bound, and the SDK says so rather than waiting for it.
        assertTrue("no bindService to HAL succeeded", shadowOf(app).boundServiceConnections.isEmpty())
        assertEquals(ConnectionState.UNAVAILABLE, client.connectionState.value)
        // One Alpha instance, created by the host's factory once.
        assertEquals(1, world.posAlpha.created.get())
    }

    // ------------------------------------------------------------------------------------ T2

    /** Steps 3-5: HAL appears, finds the POS slot, and serves the shared plugin to a second app and to the Web. */
    @Test
    fun `T2 HAL discovers the shared plugin and serves a second app and the Web from the one instance`() {
        world.installPos()
        world.packages.installApp(Pkg.CLIENT, emptyList(), linuxUid = E2EWorld.CLIENT_UID)

        world.installHal(afterDiscovery = {
            // Step 4: discovery inspected the candidates; the plugin itself is not initialized by it.
            val registry = world.registry
            Pump.until("POS slot inspected") { registry.getPluginInfo("demo.alpha") != null && registry.getInterfaceContract("demo") != null }
            assertEquals(PluginSource.APP_EMBEDDED, registry.getPluginInfo("demo.alpha")?.source)
            assertEquals(Pkg.POS, registry.getPluginInfo("demo.alpha")?.packageName)
            assertEquals("the definer's contract gives HAL the `demo` interface", "interface.demo", registry.definerForInterface("demo"))
            assertEquals("inspection must not initialize the plugin", 0, world.posAlpha.inits.get())
        })
        val registry = world.registry
        assertEquals(world.posSourceId, registry.getImplementation("demo.alpha")?.sourceId)

        // Step 5a: the second app, raw AIDL, its own uid and token.
        val second = RawAidlClient(world.serviceAs(E2EWorld.CLIENT_UID)).also { it.open() }
        second.requestToken("demo")
        second.subscribe("demo.notice")
        val echo = second.execute("demo.echo", """{"text":"abc"}""")
        assertTrue(echo.errorCode, echo.ok)
        assertEquals("""{"result":"ABC"}""", echo.body)
        assertEquals("demo.alpha", echo.provider)
        assertEquals("served by the POS app's slot", world.posSourceId, activeSource())

        // Step 5b: the Web client: token over HTTP, execute over HTTP, events over WS with the SAME token.
        val web = WebClient(world.port)
        val token = web.requestToken("demo")
        val http = web.execute(token, "demo.echo", """{"text":"web"}""")
        assertEquals(http.body, 200, http.status)
        assertEquals("WEB", http.json["result"]!!.jsonPrimitive.content)
        assertEquals("demo.alpha", http.provider)
        val ws = web.openSocket()
        assertEquals("response", web.call(ws, "authenticate") { JsonObject(this + ("token" to JsonPrimitive(token))) }.str("type"))
        assertEquals("response", web.call(ws, "subscribe") { JsonObject(this + ("events" to JsonArray(listOf(JsonPrimitive("demo.notice"))))) }.str("type"))

        // The notice reaches both.
        assertTrue(second.execute("demo.emit", """{"message":"hello"}""").ok)
        Pump.until("notice at the second app") { second.events.any { it.name == "demo.notice" } }
        Pump.until("notice at the Web client") { web.events().isNotEmpty() }
        assertEquals("""{"message":"hello"}""", second.events.first { it.name == "demo.notice" }.data)
        assertEquals("demo.alpha", second.events.first { it.name == "demo.notice" }.source)
        assertEquals("demo.notice", web.events().first().str("event"))
        assertEquals("demo.alpha", web.events().first().str("source"))

        // Exactly one plugin instance served everyone (one factory call, one initialize generation).
        assertEquals(1, world.posAlpha.created.get())
        assertEquals(1, world.posAlpha.inits.get())
        assertEquals(1, world.posAlpha.live)
        // Identity: HAL recorded the packages the callers really were.
        val bound = Pump.await("tokens") { world.tokenDao.getAll() }.map { it.boundPackageName to it.boundOrigin }
        assertTrue(bound.toString(), (Pkg.CLIENT to null) in bound)
        assertTrue(bound.toString(), (null to web.origin) in bound)

        web.close()
        second.close()
    }

    // ------------------------------------------------------------------------------------ phases

    /** What is on the device after steps 1-5 (T3 and later start here). */
    private inner class Stage(val pos: HalClient?, val second: RawAidlClient)

    /** Steps 1-5 with the POS client attached and authorized, and the second app holding a token. */
    private fun stepsOneToFive(withPosClient: Boolean = true): Stage {
        world.installPos()
        world.packages.installApp(Pkg.CLIENT, emptyList(), linuxUid = E2EWorld.CLIENT_UID)
        val pos = if (withPosClient) posClient() else null
        if (pos != null) assertEquals("HELLO", pos.run("demo.echo", """{"text":"hello"}""").result())
        world.installHal()
        val second = RawAidlClient(world.serviceAs(E2EWorld.CLIENT_UID)).autoClose().also { it.open() }
        second.requestToken("demo")
        pos?.connectAs(E2EWorld.POS_UID, "demo")
        return Stage(pos, second)
    }

    private fun activeSource(pluginId: String = "demo.alpha") = world.registry.getImplementation(pluginId)?.sourceId

    private fun RawAidlClient.changes(): List<JsonObject> =
        events.filter { it.name == "system.plugins.changed" }.map { json(it.data) }

    /** Retries [what] until [accept] likes the result: the SDK's catalog follows HAL's events asynchronously. */
    private fun <T> eventually(what: String, produce: () -> T, accept: (T) -> Boolean): T {
        var last: T? = null
        Pump.until(what) { produce().also { last = it }.let(accept) }
        return last as T
    }

    // ------------------------------------------------------------------------------------ T3

    /** Steps 6-10: a newer Alpha in another app, then the Beta bundle. */
    @Test
    fun `T3 a newer Alpha takes over, the POS follows HAL, and Beta becomes the default provider`() {
        val (pos, second) = stepsOneToFive().let { it.pos!! to it.second }
        assertEquals(world.posSourceId, activeSource())
        second.subscribe("system.plugins.changed")

        // Steps 6-7: HAL switches the active implementation, the logical pluginId stays.
        world.installPosNext()
        Pump.until("HAL switched to the newer copy") { activeSource() == world.posNextSourceId }
        val impl = world.registry.getImplementation("demo.alpha")!!
        assertEquals(PluginSource.APP_EMBEDDED, impl.source)
        assertEquals(Pkg.POS_NEXT, impl.packageName)
        assertEquals(1020L, impl.buildVersionCode)
        Pump.until("system.plugins.changed for the switch") {
            second.changes().any { it.str("change") == "implementation" && it.str("pluginId") == "demo.alpha" }
        }
        assertEquals(world.posNextSourceId, second.changes().first { it.str("change") == "implementation" }.str("sourceId"))
        val described = describedPlugin(second.execute("system.describe").body, "demo.alpha")["implementation"]!!.jsonObject
        assertEquals("app_embedded", described.str("source"))
        assertEquals(world.posNextSourceId, described.str("sourceId"))
        assertEquals(Pkg.POS_NEXT, described.str("packageName"))
        assertEquals("1020", described.str("buildVersionCode"))
        assertEquals("0.0.17-build1020", described.str("buildVersionName"))

        // Step 8: the POS client follows HAL's choice: ownership of its own copy is released, calls go to HAL.
        Pump.until("the POS app released its own Alpha") { hostOwnershipReleased("demo.alpha") }
        val viaHal = eventually("POS routes to HAL", { pos.run("demo.echo", """{"text":"x"}""") }) { !it.executedLocally }
        assertEquals("X", viaHal.result())
        assertEquals(world.posNextSourceId, activeSource())
        assertEquals("the local instance let go of the hardware", 0, world.posAlpha.live)

        // Steps 9-10: the independent bundle; Beta (EXTERNAL, standard group) outranks the app-embedded Alpha.
        world.installBetaBundle()
        Pump.until("Beta is the default provider of demo") {
            world.registry.getInterfaceProviders("demo").firstOrNull { it.isDefault }?.pluginId == "demo.beta"
        }
        val beta = second.execute("demo.echo", """{"text":"abc"}""")
        assertTrue(beta.errorCode, beta.ok)
        assertEquals("""{"result":"cba"}""", beta.body)
        assertEquals("demo.beta", beta.provider)
        assertEquals(world.betaSourceId, world.registry.getImplementation("demo.beta")?.sourceId)
        val pinned = second.execute("demo.echo@demo.alpha", """{"text":"abc"}""")
        assertTrue(pinned.errorCode, pinned.ok)
        assertEquals("""{"result":"ABC"}""", pinned.body)
        assertEquals("demo.alpha", pinned.provider)
        val posBeta = eventually("POS follows the new default", { pos.run("demo.echo", """{"text":"abc"}""") }) { it.provider == "demo.beta" }
        assertEquals("cba", posBeta.result())
        assertFalse(posBeta.executedLocally)
    }

    // ------------------------------------------------------------------------------------ T4

    /** Steps 11-14 as HAL alone sees them (the POS app hosts the plugin but has no client attached). */
    @Test
    fun `T4 preferences move the default and the active copy, and removing the pinned copy falls back`() {
        preferencesScenario(withPosClient = false)
    }

    /**
     * Steps 11-14 with the POS app's own client attached, which is the scenario as written (step 13: "POS uses its
     * instance locally, the second app uses it through HAL").
     *
     * Actual: right after HAL switches to the POS copy and leases it, the POS client re-releases ownership of it and
     * HAL's `demo.alpha` goes unavailable (see the log of `HalEmbedded`: initialize generation, then dispose, then
     * `Plugin demo.alpha availability -> false`); `system.describe` then no longer lists `demo.alpha` and Beta is the
     * default provider. Cause (suspected): `OwnershipCoordinator` (hal-client-routing) combines the *local* catalog flow
     * with the remote catalog it still holds from before the switch (`activeSourceId` = posNext). HAL's REMOTE lease
     * flips the local catalog's `ownershipReleased` to false first, the coordinator evaluates that against the stale
     * remote catalog, finds "HAL's active copy is not ours", and calls `releaseOwnership` again, which kills HAL's lease
     * (`EmbeddedPluginHost.markReleased` drops REMOTE leases too). The refreshed catalog arrives afterwards, with
     * nobody left to reclaim. The same switch without a POS client attached (T4) works.
     */
    @Ignore("E2E-DEFECT-2: with a POS client attached, pinning the POS copy in HAL leaves demo.alpha unavailable (stale-catalog re-release)")
    @Test
    fun `DEFECT-2 the POS app's own copy keeps serving after HAL pins it`() {
        preferencesScenario(withPosClient = true)
    }

    private fun preferencesScenario(withPosClient: Boolean) {
        val (pos, second) = stepsOneToFive(withPosClient).let { it.pos to it.second }
        second.subscribe("system.plugins.changed", "system.interfaces.changed")
        world.installPosNext()
        Pump.until("newer copy active") { activeSource() == world.posNextSourceId }
        world.installBetaBundle()
        Pump.until("Beta default") { world.registry.getInterfaceProviders("demo").firstOrNull { it.isDefault }?.pluginId == "demo.beta" }

        // Step 11: the device preference (HAL's own setting) puts Alpha first again.
        world.registry.setInterfaceOrder("demo", listOf("demo.alpha", "demo.beta"))
        Pump.until("system.interfaces.changed") { second.events.any { it.name == "system.interfaces.changed" && json(it.data).str("interfaceId") == "demo" } }
        Pump.until("Alpha is the default again") { world.registry.getInterfaceProviders("demo").firstOrNull { it.isDefault }?.pluginId == "demo.alpha" }
        val alpha = second.execute("demo.echo", """{"text":"abc"}""")
        assertEquals("""{"result":"ABC"}""", alpha.body)
        assertEquals("demo.alpha", alpha.provider)
        assertEquals(world.posNextSourceId, activeSource())

        // Step 12: pin the older copy supplied by the POS app.
        world.registry.setPreferredImplementation("demo.alpha", world.posSourceId)
        Pump.until("the pinned older copy is active") { activeSource() == world.posSourceId }
        assertEquals(20L, world.registry.getImplementation("demo.alpha")?.buildVersionCode)
        Pump.until("pin announced") { second.changes().any { it.str("change") == "implementation" && it.str("sourceId") == world.posSourceId } }

        // Step 13: POS runs its own instance locally; the second app is served by that same instance through HAL.
        if (pos != null) {
            eventually("the POS client's catalog shows HAL's new choice", {
                describedPlugin(Pump.await("describe") { pos.getDescribe() }.body, "demo.alpha")["implementation"]?.str("sourceId")
            }) { it == world.posSourceId }
            val local = pos.run("demo.echo", """{"text":"abc"}""")
            assertTrue("HAL chose the POS app's own copy: it runs locally", local.executedLocally)
            assertEquals("ABC", local.result())
        }
        val viaHal = second.execute("demo.echo", """{"text":"zz"}""")
        assertTrue("${viaHal.errorCode}: ${viaHal.body}", viaHal.ok)
        assertEquals("""{"result":"ZZ"}""", viaHal.body)
        assertEquals(world.posSourceId, activeSource())
        assertEquals("one instance behind both callers", 1, world.posAlpha.created.get())
        assertEquals(1, world.posAlpha.live)

        // Step 14: the pinned copy goes away (HAL's view only): HAL falls back, the pin is kept.
        world.packages.uninstall(Pkg.POS)
        Pump.until("fallback to the remaining copy") { activeSource() == world.posNextSourceId }
        assertEquals("the preference outlives the package", world.posSourceId, world.registry.getPluginSlot("demo.alpha")?.slot?.preferredSourceId)
        assertEquals("demo.alpha", second.execute("demo.echo", """{"text":"abc"}""").provider)
        assertEquals(world.posNextSourceId, activeSource())
        world.reinstallPos()
        Pump.until("the pinned copy is back") { activeSource() == world.posSourceId }
        assertEquals("ABC", json(second.execute("demo.echo", """{"text":"abc"}""").body).str("result"))
    }

    // ------------------------------------------------------------------------------------ T5

    /** Step 15: HAL is uninstalled while the POS app lives on with its local plugin. */
    @Test
    fun `T5 uninstalling HAL leaves the POS app standalone`() {
        val (pos, second) = stepsOneToFive().let { it.pos!! to it.second }
        val clientApp = HalClient.builder(world.pos).clientId("second-sdk-app").requestedPermissions("demo")
            .mode(HalMode.REMOTE_ONLY).build().autoClose()
        clientApp.connectAs(E2EWorld.CLIENT_UID, "demo")
        assertEquals("ABC", clientApp.run("demo.echo", """{"text":"abc"}""").result())
        assertEquals(ConnectionState.CONNECTED, pos.connectionState.value)
        assertEquals(1, world.posAlpha.live)
        val notices = pos.collect("demo.notice")

        world.uninstallHal()

        Pump.until("POS client is offline") { pos.connectionState.value == ConnectionState.UNAVAILABLE }
        val echo = pos.run("demo.echo", """{"text":"alone"}""")
        assertEquals("ALONE", echo.result())
        assertTrue(echo.executedLocally)
        pos.run("demo.emit", """{"message":"solo"}""")
        Pump.until("local demo.notice after HAL is gone") { notices.any { it.data == """{"message":"solo"}""" } }
        assertEquals("offline", json(Pump.await("status") { pos.getStatus() }.body).str("mode"))

        // The second application has nobody to talk to any more.
        Pump.until("raw session told") { second.invalidations.isNotEmpty() }
        assertTrue(second.invalidations.toString(), "service_stopping" in second.invalidations)
        assertFalse(second.execute("demo.echo").ok)
        val failure = runCatching { clientApp.run("demo.echo", """{"text":"abc"}""") }.exceptionOrNull()
        assertTrue("second app must fail with an unavailable/not installed error, was $failure",
            failure is ServiceUnavailableException || failure is HalNotInstalledException)

        // HAL's (REMOTE) lease is gone: the POS client's own lease is the last thing keeping Alpha alive.
        assertEquals(1, world.posAlpha.live)
        pos.close()
        Pump.until("Alpha disposed once its last lease is released") { world.posAlpha.live == 0 }
        assertEquals(1, world.posAlpha.created.get())
    }

    // ------------------------------------------------------------------------------------ T6

    /** Plan 18.2 leak criteria on the whole scenario: nothing is left behind once every client has gone. */
    @Test
    fun `T6 no sessions, sockets or leases are left behind after every client closed`() {
        val (pos, second) = stepsOneToFive().let { it.pos!! to it.second }
        second.subscribe("demo.notice")
        val web = WebClient(world.port)
        val token = web.requestToken("demo")
        val ws = web.openSocket()
        web.call(ws, "authenticate") { JsonObject(this + ("token" to JsonPrimitive(token))) }
        web.call(ws, "subscribe") { JsonObject(this + ("events" to JsonArray(listOf(JsonPrimitive("demo.notice"))))) }
        pos.collect("demo.notice")
        assertTrue(second.execute("demo.emit", """{"message":"x"}""").ok)
        Pump.until("event reached the web client") { web.events().isNotEmpty() }
        assertEquals("one session per AIDL client (POS SDK + raw second app)", 2, world.aidlSessionCount())
        assertEquals(1, world.wsSessionCount())

        web.close()
        second.close()
        pos.close()

        Pump.until("AIDL sessions released") { world.aidlSessionCount() == 0 }
        Pump.until("WebSocket sessions released") { world.wsSessionCount() == 0 }
        // HAL still serves the plugin, so exactly its lease keeps the one instance alive; nobody else holds it.
        assertEquals(1, world.posAlpha.live)
        world.uninstallHal()
        Pump.until("HAL's lease released with HAL") { world.posAlpha.live == 0 }
        assertEquals(1, world.posAlpha.created.get())
    }

    // ------------------------------------------------------------------------------------ defects found

    /**
     * Expected from the contract (`HalResponse.sourceId`: "executor metadata", DESIGN.md, protocol-aidl.md) and from the
     * example app's console, which prints it: the response of an interface call names the implementation that served it.
     * Actual: `CommandResult.Success` carries no source id, `toHalResponse()` never sets one, so every remote
     * `HalResult.sourceId` is null. (HAL knows it: `PluginRegistry.getImplementation(pluginId).sourceId`.)
     */
    @Ignore("E2E-DEFECT-1: HAL never fills HalResponse.sourceId, so remote HalResult.sourceId is always null")
    @Test
    fun `DEFECT-1 a remote result names the implementation that served it`() {
        val second = stepsOneToFive().second
        assertEquals(world.posSourceId, second.execute("demo.echo", """{"text":"abc"}""").sourceId)
    }
}
