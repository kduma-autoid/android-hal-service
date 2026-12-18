package dev.duma.android.hal.service.e2e

import android.os.Binder
import android.os.Process
import dev.duma.android.hal.client.HalClient
import dev.duma.android.hal.client.HalMode
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.HalNotInstalledException
import dev.duma.android.hal.client.core.ServiceUnavailableException
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonArray
import dev.duma.android.hal.routing.PluginSource
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Plan section 18.4 end to end, inside one JVM (Robolectric): the real SDK, the real embedded host, HAL Service's real
 * registry/auth/handler/transports (AIDL, WebSocket, HTTP on a real Netty server), and fake packages in between.
 *
 * Each test replays the phases before it (the numbered "phase" helpers) and then asserts its own, so a failure names
 * the step and tests stay independent of one another and of the order JUnit picks.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [E2EBinderShadow::class])
class E2EScenarioTest : E2EBase() {

    @Test
    fun `a plugin worker sees HAL even while a client transaction is in progress`() {
        val halUid = Process.myUid()
        E2EBinderShadow.asUid(E2EWorld.CLIENT_UID) {
            assertEquals(E2EWorld.CLIENT_UID, Binder.getCallingUid())
            val workerUid = FutureTask { Binder.getCallingUid() }
            thread { workerUid.run() }
            assertEquals(halUid, workerUid.get(5, TimeUnit.SECONDS))
        }
        assertEquals(halUid, Binder.getCallingUid())
    }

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
        assertEquals("the response names the POS slot", world.posSourceId, echo.sourceId)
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

    /**
     * HAL runs [alphaSource] AND the same app's interface definer, and no release is still being confirmed. Alpha and
     * the definer are two plugins that switch separately, each after its previous copy confirmed its release, so
     * waiting for Alpha alone can catch the definer (hence `demo.echo`) halfway: pass [definerFollows] right after
     * the newer app was installed. Later switches (a user's pin moves one plugin only, a Beta bundle may take the
     * definer over) leave the definer where it is.
     */
    private fun switchedTo(alphaSource: String, definerFollows: Boolean = false) =
        activeSource() == alphaSource &&
            (!definerFollows || world.registry.getImplementation("interface.demo")?.packageName == world.registry.getImplementation("demo.alpha")?.packageName) &&
            world.registry.pendingHandoverCount() == 0

    /** Waits until no confirmed-release hand-over is in flight: until then the switching plugin is deliberately unrouted. */
    private fun settled() = Pump.until("no hand-over in flight") { world.registry.pendingHandoverCount() == 0 }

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
        Pump.until("HAL switched to the newer copy") { switchedTo(world.posNextSourceId, definerFollows = true) }
        val impl = world.registry.getImplementation("demo.alpha")!!
        assertEquals(PluginSource.APP_EMBEDDED, impl.source)
        assertEquals(Pkg.POS_NEXT, impl.packageName)
        assertEquals(1020L, impl.buildVersionCode)
        Pump.until("system.plugins.changed for the switch") {
            second.changes().any { it.str("change") == "implementation" && it.str("pluginId") == "demo.alpha" }
        }
        assertEquals(world.posNextSourceId, second.changes().first { it.str("change") == "implementation" && it.str("pluginId") == "demo.alpha" }.str("sourceId"))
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
        assertEquals("the newer copy serves it through HAL", world.posNextSourceId, viaHal.sourceId)
        assertEquals(world.posNextSourceId, activeSource())
        assertEquals("the local instance let go of the hardware", 0, world.posAlpha.live)

        // Steps 9-10: the independent bundle; Beta (EXTERNAL, standard group) outranks the app-embedded Alpha.
        world.installBetaBundle()
        Pump.until("Beta is the default provider of demo") {
            world.registry.getInterfaceProviders("demo").firstOrNull { it.isDefault }?.pluginId == "demo.beta"
        }
        settled()
        val beta = second.execute("demo.echo", """{"text":"abc"}""")
        assertTrue(beta.errorCode, beta.ok)
        assertEquals("""{"result":"cba"}""", beta.body)
        assertEquals("demo.beta", beta.provider)
        assertEquals(world.betaSourceId, beta.sourceId)
        assertEquals(world.betaSourceId, world.registry.getImplementation("demo.beta")?.sourceId)
        val pinned = second.execute("demo.echo@demo.alpha", """{"text":"abc"}""")
        assertTrue(pinned.errorCode, pinned.ok)
        assertEquals("""{"result":"ABC"}""", pinned.body)
        assertEquals("demo.alpha", pinned.provider)
        assertEquals("the newer copy serves the pinned call", world.posNextSourceId, pinned.sourceId)
        val posBeta = eventually("POS follows the new default", { pos.run("demo.echo", """{"text":"abc"}""") }) { it.provider == "demo.beta" }
        assertEquals("cba", posBeta.result())
        assertEquals(world.betaSourceId, posBeta.sourceId)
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
     * Was E2E-DEFECT-2: HAL's REMOTE lease on the POS copy cleared the host's release flag and published a local
     * catalog before HAL could announce the pin, and `OwnershipCoordinator` paired it with the stale remote catalog
     * (still naming posNext), released ownership again and killed HAL's lease (`demo.alpha` went unavailable). Fixed:
     * the local catalog now carries `remoteLeased` atomically with the cleared release, and the coordinator never
     * releases a plugin HAL holds a REMOTE lease on. Step 13 now shows one instance behind both callers, no
     * availability change, and Alpha still listed and default.
     */
    @Test
    fun `DEFECT-2 the POS app's own copy keeps serving after HAL pins it`() {
        preferencesScenario(withPosClient = true)
    }

    /**
     * What HAL says about `demo.alpha` across a transition, from the outside: the `system.plugins.changed` events that
     * reach the second app (AIDL) and a Web client (WebSocket), and `system.describe` sampled while the test waits.
     * `demo.alpha` must never be reported unavailable and must stay listed. (Replaces grepping the registry's own log,
     * which says nothing about a flip made by a stale instance.) Only events after construction count.
     */
    private companion object Bounds { const val MAX_HANDOVER_ABSENCE_MS = 2_000L }

    private inner class AlphaWatch(private val second: RawAidlClient) : AutoCloseable {
        private val web = WebClient(world.port)
        private val ws: java.net.http.WebSocket
        private val first: Int
        private val webFirst: Int
        private val missing = ArrayList<String>()
        private var lastSample = 0L
        /** When `demo.alpha` was last seen listed (an upper bound of where the current absence began). */
        private var lastListed = System.nanoTime()

        init {
            val token = web.requestToken("demo")
            ws = web.openSocket()
            web.call(ws, "authenticate") { JsonObject(this + ("token" to JsonPrimitive(token))) }
            web.call(ws, "subscribe") { JsonObject(this + ("events" to JsonArray(listOf(JsonPrimitive("system.plugins.changed"))))) }
            first = second.changes().size
            webFirst = webChanges().size
        }

        /** Closed by the test base even when an assertion threw. */
        override fun close() = web.close()

        private fun webChanges(): List<JsonObject> = web.events().filter { it.str("event") == "system.plugins.changed" }
            .map { f -> f["data"].let { d -> if (d is JsonObject) d else json(d?.jsonPrimitive?.content) } }

        private fun aidlChanges(): List<JsonObject> = second.changes().drop(first)

        /** Lists `system.describe` (at most every 50 ms) and records a moment where `demo.alpha` was absent. */
        fun sample(label: String) {
            val now = System.nanoTime()
            if (now - lastSample < 50_000_000L) return
            lastSample = now
            val handoversBefore = world.registry.startedHandoverCount()
            val pendingBefore = world.registry.pendingHandoverCount() > 0
            val described = second.execute("system.describe")
            // A failing describe is a failure of its own, not "demo.alpha vanished".
            assertTrue("system.describe failed while waiting for '$label': ${described.errorCode}", described.ok)
            val listed = json(described.body)["plugins"]!!.jsonArray.any { it.jsonObject.str("pluginId") == "demo.alpha" }
            // A switch away from a running copy waits for its confirmed release (plan 5.4): until the successor is
            // initialized the plugin is not served and not listed, by design. Only an absence with no hand-over in
            // flight before, during or after describing (one that ended while describing was pending before), is a vanished plugin.
            val handover = pendingBefore || world.registry.pendingHandoverCount() > 0 || world.registry.startedHandoverCount() != handoversBefore
            if (!listed && !handover) missing += label
            if (listed) lastListed = now
            else if (handover) {
                // A hand-over takes tens of milliseconds (measured about 70 ms); the fail-open deadline is 7 s. An
                // absence that long is a wedged release being excused, not a hand-over.
                val absentMs = (now - lastListed) / 1_000_000L
                if (absentMs > MAX_HANDOVER_ABSENCE_MS) missing += "$label (absent for $absentMs ms across a hand-over)"
            }
        }

        /** [Pump.until] that samples on every poll. */
        fun until(what: String, cond: () -> Boolean) = Pump.until(what) { sample(what); cond() }

        private fun implementations(changes: List<JsonObject>) =
            changes.filter { it.str("pluginId") == "demo.alpha" && it.str("change") == "implementation" }.mapNotNull { it.str("sourceId") }

        /**
         * After the LAST transition: waits until BOTH channels have delivered the final implementation change, flushes
         * each channel with a round trip, then asserts the exact sequence of implementation switches (identical on both
         * channels), that nothing reported `demo.alpha` unavailable, and that it never left `system.describe` outside a confirmed-release hand-over window.
         */
        fun verify(expectedSwitches: List<String>) {
            Pump.until("final implementation change on both channels") {
                // At least as many switches as expected, so an early event with the same sourceId does not end the wait.
                implementations(aidlChanges()).let { it.size >= expectedSwitches.size && it.last() == expectedSwitches.last() } &&
                    implementations(webChanges().drop(webFirst)).let { it.size >= expectedSwitches.size && it.last() == expectedSwitches.last() }
            }
            Pump.idle()
            // One more round trip per channel: whatever HAL queued before these answers has been delivered by now.
            lastSample = 0L // a real AIDL round trip, not skipped by the throttle
            sample("end")
            web.call(ws, "subscribe") { JsonObject(this + ("events" to JsonArray(listOf(JsonPrimitive("system.plugins.changed"))))) }
            Pump.idle()
            val aidl = aidlChanges()
            val webSeen = webChanges().drop(webFirst)
            assertEquals("implementation switches seen over AIDL", expectedSwitches, implementations(aidl))
            assertEquals("implementation switches seen over WebSocket", expectedSwitches, implementations(webSeen))
            // Every change of demo.alpha here is a switch between copies, one announcement each: never connected/disconnected.
            for ((channel, seen) in listOf("AIDL" to aidl, "WebSocket" to webSeen)) {
                val lifecycle = seen.filter { it.str("pluginId") == "demo.alpha" && it.str("change") in setOf("connected", "disconnected") }
                assertTrue("demo.alpha was announced as connected/disconnected over $channel: $lifecycle", lifecycle.isEmpty())
            }
            val unavailable = (aidl + webSeen).filter { it.str("pluginId") == "demo.alpha" && it.str("available") == "false" }
            assertTrue("demo.alpha was reported unavailable: $unavailable", unavailable.isEmpty())
            assertTrue("demo.alpha vanished from system.describe while waiting for: $missing", missing.isEmpty())
        }
    }

    private fun preferencesScenario(withPosClient: Boolean) {
        val (pos, second) = stepsOneToFive(withPosClient).let { it.pos to it.second }
        second.subscribe("system.plugins.changed", "system.interfaces.changed")
        world.installPosNext()
        Pump.until("newer copy active") { switchedTo(world.posNextSourceId, definerFollows = true) }
        world.installBetaBundle()
        Pump.until("Beta default") { world.registry.getInterfaceProviders("demo").firstOrNull { it.isDefault }?.pluginId == "demo.beta" }
        settled()

        // Step 11: the device preference (HAL's own setting) puts Alpha first again.
        world.registry.setInterfaceOrder("demo", listOf("demo.alpha", "demo.beta"))
        Pump.until("system.interfaces.changed") { second.events.any { it.name == "system.interfaces.changed" && json(it.data).str("interfaceId") == "demo" } }
        Pump.until("Alpha is the default again") { world.registry.getInterfaceProviders("demo").firstOrNull { it.isDefault }?.pluginId == "demo.alpha" }
        settled()
        val alpha = second.execute("demo.echo", """{"text":"abc"}""")
        assertEquals("""{"result":"ABC"}""", alpha.body)
        assertEquals("demo.alpha", alpha.provider)
        assertEquals(world.posNextSourceId, alpha.sourceId)
        assertEquals(world.posNextSourceId, activeSource())

        // Step 12: pin the older copy supplied by the POS app.
        val watch = AlphaWatch(second).autoClose()
        world.registry.setPreferredImplementation("demo.alpha", world.posSourceId)
        watch.until("the pinned older copy is active") { switchedTo(world.posSourceId) }
        assertEquals(20L, world.registry.getImplementation("demo.alpha")?.buildVersionCode)
        watch.until("pin announced") { second.changes().any { it.str("change") == "implementation" && it.str("sourceId") == world.posSourceId } }

        // Step 13: POS runs its own instance locally; the second app is served by that same instance through HAL.
        if (pos != null) {
            watch.sample("before the POS client follows")
            eventually("the POS client's catalog shows HAL's new choice", {
                watch.sample("the POS client follows")
                describedPlugin(Pump.await("describe") { pos.getDescribe() }.body, "demo.alpha")["implementation"]?.str("sourceId")
            }) { it == world.posSourceId }
            val local = pos.run("demo.echo", """{"text":"abc"}""")
            assertTrue("HAL chose the POS app's own copy: it runs locally", local.executedLocally)
            assertEquals("ABC", local.result())
            assertEquals("the POS app's own slot ran it", world.posSourceId, local.sourceId)
        }
        val viaHal = second.execute("demo.echo", """{"text":"zz"}""")
        assertTrue("${viaHal.errorCode}: ${viaHal.body}", viaHal.ok)
        assertEquals("""{"result":"ZZ"}""", viaHal.body)
        assertEquals("the pinned POS copy served it", world.posSourceId, viaHal.sourceId)
        assertEquals(world.posSourceId, activeSource())
        assertEquals("one instance behind both callers", 1, world.posAlpha.created.get())
        assertEquals(1, world.posAlpha.live)
        if (pos != null) {
            // DEFECT-2: HAL's lease survived the pin, so nothing flipped the plugin unavailable and it is still listed.
            watch.sample("after the pin")
            assertEquals(world.posSourceId, describedPlugin(second.execute("system.describe").body, "demo.alpha")["implementation"]!!.jsonObject.str("sourceId"))
            assertEquals("demo.alpha", world.registry.getInterfaceProviders("demo").firstOrNull { it.isDefault }?.pluginId)
            assertFalse("the POS client kept its own copy", hostOwnershipReleased("demo.alpha"))
        }

        // Step 14: the pinned copy goes away (HAL's view only): HAL falls back, the pin is kept.
        world.packages.uninstall(Pkg.POS)
        Pump.until("fallback to the remaining copy") { switchedTo(world.posNextSourceId) }
        assertEquals("the preference outlives the package", world.posSourceId, world.registry.getPluginSlot("demo.alpha")?.slot?.preferredSourceId)
        val fallback = second.execute("demo.echo", """{"text":"abc"}""")
        assertEquals("demo.alpha", fallback.provider)
        assertEquals("the remaining copy, not the removed one, served the fallback", world.posNextSourceId, fallback.sourceId)
        assertEquals(world.posNextSourceId, activeSource())
        world.reinstallPos()
        Pump.until("the pinned copy is back") { switchedTo(world.posSourceId) }
        val back = second.execute("demo.echo", """{"text":"abc"}""")
        assertEquals("ABC", json(back.body).str("result"))
        assertEquals(world.posSourceId, back.sourceId)
        // pin -> POS copy; its removal -> newer copy; its reinstall -> pinned copy again
        watch.verify(listOf(world.posSourceId, world.posNextSourceId, world.posSourceId))
    }

    /**
     * After DEFECT-2: with the POS client attached HAL's pin of the POS copy is honoured, and unpinning (HAL switches
     * back to the newer posNext copy) drops HAL's REMOTE lease on the POS instance, so the POS client hands the
     * instance over, calls go through HAL to posNext, and `demo.alpha` is served throughout except the short window in which the previous copy confirms its release.
     */
    @Test
    fun `DEFECT-2b unpinning the POS copy with the POS client attached hands over to the newer copy`() {
        val (pos, second) = stepsOneToFive().let { it.pos!! to it.second }
        second.subscribe("system.plugins.changed")
        world.installPosNext()
        Pump.until("newer copy active") { switchedTo(world.posNextSourceId, definerFollows = true) }
        Pump.until("the POS app released its own Alpha") { hostOwnershipReleased("demo.alpha") }

        val watch = AlphaWatch(second).autoClose()
        world.registry.setPreferredImplementation("demo.alpha", world.posSourceId)
        watch.until("the pinned older copy is active") { switchedTo(world.posSourceId) }
        eventually("the POS client follows the pin", { watch.sample("the POS client follows the pin"); pos.run("demo.echo", """{"text":"abc"}""") }) { it.executedLocally }
        assertFalse(hostOwnershipReleased("demo.alpha"))
        assertEquals(1, world.posAlpha.live)

        // Unpin: HAL re-selects the newer copy and lets go of the POS instance.
        world.registry.setPreferredImplementation("demo.alpha", null)
        watch.until("HAL serves the newer copy again") { switchedTo(world.posNextSourceId) }
        watch.until("the POS client released its own Alpha again") { hostOwnershipReleased("demo.alpha") }
        val viaHal = eventually("POS routes to HAL", { watch.sample("POS routes to HAL"); pos.run("demo.echo", """{"text":"x"}""") }) { !it.executedLocally }
        assertEquals("X", viaHal.result())
        assertEquals(world.posNextSourceId, viaHal.sourceId)
        assertEquals("the local instance let go of the hardware", 0, world.posAlpha.live)
        val other = second.execute("demo.echo", """{"text":"zz"}""")
        assertEquals("""{"result":"ZZ"}""", other.body)
        assertEquals(world.posNextSourceId, other.sourceId)
        assertEquals("demo.alpha", describedPlugin(second.execute("system.describe").body, "demo.alpha")["pluginId"]?.jsonPrimitive?.content)
        // HAL deactivated the POS copy on its own; nothing was flipped unavailable by the client or a stale instance.
        // pin -> POS copy; unpin -> newer copy
        watch.verify(listOf(world.posSourceId, world.posNextSourceId))
    }

    // ------------------------------------------------------------------------------------ T4b

    /** An app that supplies the active copy is updated in place: HAL re-inspects it and the active build follows. */
    @Test
    fun `T4b updating the active copy in place makes HAL follow its new build`() {
        val second = stepsOneToFive(withPosClient = false).second
        world.installPosNext()
        Pump.until("newer copy active") { switchedTo(world.posNextSourceId, definerFollows = true) }
        assertEquals(1020L, world.registry.getImplementation("demo.alpha")?.buildVersionCode)
        assertEquals(world.posNextSourceId, second.execute("demo.echo", """{"text":"abc"}""").sourceId)

        second.subscribe("system.plugins.changed")
        val watch = AlphaWatch(second).autoClose()
        world.updatePosNext(Builds.NEXT_ALPHA_UPDATED)

        Pump.until("HAL re-inspected the updated copy") {
            world.registry.getImplementation("demo.alpha")?.buildVersionCode == 2020L
        }
        assertEquals("0.0.18-build2020", world.registry.getImplementation("demo.alpha")?.buildVersionName)
        assertEquals("same component, still the active copy", world.posNextSourceId, activeSource())
        val after = eventually("the updated copy answers", { second.execute("demo.echo", """{"text":"abc"}""") }) { it.ok }
        assertEquals("ABC", json(after.body).str("result"))
        assertEquals(world.posNextSourceId, after.sourceId)
        // The update is ONE switch to the same sourceId (a newer release), never disconnected/connected.
        watch.verify(listOf(world.posNextSourceId))
    }

    // ------------------------------------------------------------------------------------ T5

    /** Step 15: HAL is uninstalled while the POS app lives on with its local plugin. */
    @Test
    fun `T5 uninstalling HAL leaves the POS app standalone`() {
        val (pos, second) = stepsOneToFive().let { it.pos!! to it.second }
        val clientApp = HalClient.builder(AppContext(world.pos, E2EWorld.CLIENT_UID)).clientId("second-sdk-app").requestedPermissions("demo")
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
        assertTrue("second app must fail with HalNotInstalledException, was $failure", failure is HalNotInstalledException)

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
    @Test
    fun `DEFECT-1 a remote result names the implementation that served it`() {
        val second = stepsOneToFive().second
        assertEquals(world.posSourceId, second.execute("demo.echo", """{"text":"abc"}""").sourceId)
        assertNull("system.* methods are served by HAL itself", second.execute("system.describe").sourceId)

        world.installPosNext()
        Pump.until("HAL switched to the newer copy") { switchedTo(world.posNextSourceId, definerFollows = true) }
        assertEquals(world.posNextSourceId, second.execute("demo.echo", """{"text":"abc"}""").sourceId)
    }
}
