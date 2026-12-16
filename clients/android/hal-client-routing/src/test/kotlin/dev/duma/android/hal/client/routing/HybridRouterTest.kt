package dev.duma.android.hal.client.routing

import dev.duma.android.hal.client.core.AuthState
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.EventLegs
import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.client.core.Route
import dev.duma.android.hal.client.core.RoutingState
import dev.duma.android.hal.routing.LocalRouteTable
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

class HybridRouterTest {
    private val router = HybridRouter()

    private val printerContract = lcontract("printer", PRINTER_METHODS, events = listOf("printer.done"), features = mapOf("cut" to listOf("printer.cut")))

    // ------------------------------------------------------------------ offline (plan table rows 1-4)

    @Test
    fun `HAL not installed runs local plugins without trying to connect`() {
        val local = lcat(lplugin("acme.scan"))
        val st = offline(local, ConnectionState.UNAVAILABLE)
        assertEquals(Route.Local("acme.scan", connectRemote = false), router.route("acme.scan.run", st))
    }

    @Test
    fun `HAL installed but not authorized runs local plugins and connects in the background`() {
        val local = lcat(lplugin("acme.scan"))
        for (conn in listOf(ConnectionState.DISCONNECTED, ConnectionState.CONNECTING, ConnectionState.CONNECTED)) {
            val st = RoutingState(conn, AuthState.UNAUTHENTICATED, null, local)
            assertEquals(Route.Local("acme.scan", true), router.route("acme.scan.run", st), "$conn")
        }
        // Authorization still pending/denied/expired: HAL's catalog is not authoritative.
        for (auth in listOf(AuthState.AUTHENTICATING, AuthState.DENIED, AuthState.EXPIRED)) {
            val st = RoutingState(ConnectionState.CONNECTED, auth, describe(), local)
            assertEquals(Route.Local("acme.scan", true), router.route("acme.scan.run", st), "$auth")
        }
    }

    @Test
    fun `HAL temporarily unavailable falls back to local providers and HAL's return restores the shared ranking`() {
        val local = lcat(lplugin("app.printer", interfaces = listOf(bind("printer", 5))), contracts = mapOf("printer" to printerContract))
        val remote = describe(
            listOf(hplugin("usb.printer", provides = listOf("printer"))),
            listOf(hiface("printer", PRINTER_METHODS, listOf(HP("usb.printer", isDefault = true)))),
        )
        val reconnecting = RoutingState(ConnectionState.RECONNECTING, AuthState.AUTHENTICATED, remote, local)
        assertEquals(Route.Local("app.printer", true), router.route("printer.print", reconnecting))
        assertEquals(Route.Remote, router.route("printer.print", online(remote, local)))
    }

    @Test
    fun `offline method nobody local serves goes remote so the engine connects`() {
        val st = offline(lcat(lplugin("acme.scan")))
        assertEquals(Route.Remote, router.route("system.describe", st))
        assertEquals(Route.Remote, router.route("other.thing.run", st))
        // HAL not installed: still Remote, the engine reports hal_not_installed.
        assertEquals(Route.Remote, router.route("other.thing.run", offline(lcat(lplugin("acme.scan")), ConnectionState.UNAVAILABLE)))
        assertEquals(Route.Remote, router.route("x.y", offline(null)))
    }

    @Test
    fun `native method resolves by capability prefix and by declared name`() {
        val local = lcat(
            lplugin("a.b", capability = "a.b", methods = listOf("a.b.c")),
            lplugin("dec", capability = "dec", methods = listOf("legacy.name")),
        )
        val st = offline(local)
        assertEquals(Route.Local("a.b", true), router.route("a.b.c", st))
        assertEquals(Route.Local("a.b", true), router.route("a.b.other.deep", st))
        assertEquals(Route.Local("dec", true), router.route("legacy.name", st))
        assertEquals(Route.Remote, router.route("a.bc.run", st)) // whole dot segments only
    }

    @Test
    fun `offline interface resolution uses ProviderResolver with explicit selector and feature gating`() {
        val local = lcat(
            lplugin("low", interfaces = listOf(bind("printer", 10, "cut"))),
            lplugin("high", interfaces = listOf(bind("printer", 20))),
            lplugin("off", available = false, interfaces = listOf(bind("printer", 99))),
            contracts = mapOf("printer" to printerContract),
        )
        val st = offline(local)
        assertEquals(Route.Local("high", true), router.route("printer.print", st))
        assertEquals(Route.Local("low", true), router.route("printer.print@low", st))
        assertEquals(Route.Local("low", true), router.route("printer.cut", st)) // feature "cut" only on `low`
        // Explicit provider that is unavailable: not silently replaced; HAL may know better.
        assertEquals(Route.Remote, router.route("printer.print@off", st))
        assertEquals(Route.Remote, router.route("printer.print@nobody", st))
    }

    @Test
    fun `interface with only unavailable local providers goes remote, or local when HAL is not installed`() {
        val local = lcat(lplugin("off", available = false, interfaces = listOf(bind("printer"))), contracts = mapOf("printer" to printerContract))
        assertEquals(Route.Remote, router.route("printer.print", offline(local)))
        assertEquals(Route.Local(null, false), router.route("printer.print", offline(local, ConnectionState.UNAVAILABLE)))
        val nativeOff = lcat(lplugin("n", available = false))
        assertEquals(Route.Remote, router.route("n.run", offline(nativeOff)))
        assertEquals(Route.Local("n", false), router.route("n.run", offline(nativeOff, ConnectionState.UNAVAILABLE)))
    }

    @Test
    fun `released shared plugin still runs locally offline`() {
        val local = lcat(lplugin("own", shared = true, released = true))
        assertEquals(Route.Local("own", true), router.route("own.run", offline(local)))
    }

    // ------------------------------------------------------------------ private routes

    @Test
    fun `private routes win exact then longest prefix, even online, default is remote`() {
        val r = HybridRouter(LocalRouteTable(mapOf("printer.print" to "exact"), mapOf("printer" to "p1", "printer.cash" to "p2", "scan." to "p3")))
        val remote = describe(listOf(hplugin("usb", capability = "printer")))
        val on = online(remote, lcat())
        assertEquals(Route.Local("exact"), r.route("printer.print", on))
        assertEquals(Route.Local("p1"), r.route("printer.cut", on))
        assertEquals(Route.Local("p2"), r.route("printer.cash.open", on))
        assertEquals(Route.Local("p3"), r.route("scan.read", on))
        assertEquals(Route.Remote, r.route("light.on", on))
        // no connectRemote for private routes, offline too (the engine connects only if asked)
        assertEquals(Route.Local("p1"), r.route("printer.cut", offline(null)))
        assertEquals(Route.Local("exact"), r.route("printer.print@x", on)) // selector does not defeat the route
    }

    // ------------------------------------------------------------------ online, native methods

    @Test
    fun `online native method of a HAL plugin goes remote`() {
        val remote = describe(listOf(hplugin("sunmi.printer")))
        assertEquals(Route.Remote, router.route("sunmi.printer.run", online(remote, lcat())))
    }

    @Test
    fun `own shared component chosen by HAL runs locally, another copy goes remote`() {
        val own = lplugin("sunmi.printer", shared = true, sourceId = "com.app/.Slot0")
        val local = lcat(own)
        val ours = describe(listOf(hplugin("sunmi.printer", sourceId = "com.app/.Slot0", source = "app_embedded")))
        val other = describe(listOf(hplugin("sunmi.printer", sourceId = "com.other/.Slot3", source = "app_embedded")))
        val builtin = describe(listOf(hplugin("sunmi.printer")))
        assertEquals(Route.Local("sunmi.printer"), router.route("sunmi.printer.run", online(ours, local)))
        assertEquals(Route.Remote, router.route("sunmi.printer.run", online(other, local)))
        assertEquals(Route.Remote, router.route("sunmi.printer.run", online(builtin, local)))
    }

    @Test
    fun `legacy HAL without implementation metadata is never ours`() {
        val local = lcat(lplugin("p", shared = true, sourceId = "com.app/.S"))
        val legacy = describe(listOf(hplugin("p", sourceId = null)))
        assertEquals(Route.Remote, router.route("p.run", online(legacy, local)))
    }

    @Test
    fun `different implementation generation of our component is not ours`() {
        val local = lcat(lplugin("p", shared = true, sourceId = "com.app/.S", build = 21))
        val sameGen = describe(listOf(hplugin("p", sourceId = "com.app/.S", build = 21)))
        val oldGen = describe(listOf(hplugin("p", sourceId = "com.app/.S", build = 19)))
        val unknownGen = describe(listOf(hplugin("p", sourceId = "com.app/.S")))
        assertEquals(Route.Local("p"), router.route("p.run", online(sameGen, local)))
        assertEquals(Route.Remote, router.route("p.run", online(oldGen, local)))
        assertEquals(Route.Local("p"), router.route("p.run", online(unknownGen, local)))
        // legacy: our entry without build metadata falls back to sourceId only
        val noBuildLocal = lcat(lplugin("p", shared = true, sourceId = "com.app/.S"))
        assertEquals(Route.Local("p"), router.route("p.run", online(oldGen, noBuildLocal)))
    }

    @Test
    fun `own shared plugin HAL does not list is not run locally while authorized online`() {
        val local = lcat(lplugin("own.dev", shared = true, sourceId = "com.app/.S"))
        // HAL has no entry (disabled / unavailable / filtered): HAL answers "unavailable", no silent local run.
        assertEquals(Route.Remote, router.route("own.dev.run", online(describe(), local)))
        // ... and it is not reachable offline-style either: the same method offline does run locally.
        assertEquals(Route.Local("own.dev", true), router.route("own.dev.run", offline(local)))
    }

    @Test
    fun `local private native plugin unknown to HAL runs locally, HAL wins for ids it knows`() {
        val local = lcat(lplugin("priv.dev"), lplugin("both"))
        val remote = describe(listOf(hplugin("both")))
        val st = online(remote, local)
        assertEquals(Route.Local("priv.dev"), router.route("priv.dev.run", st))
        assertEquals(Route.Remote, router.route("both.run", st))
        assertEquals(Route.Remote, router.route("system.describe", st))
        assertEquals(Route.Remote, router.route("unknown.method", st))
    }

    // ------------------------------------------------------------------ online, interface methods

    private fun printerRemote(vararg providers: HP, plugins: List<String> = emptyList()) =
        describe(plugins, listOf(hiface("printer", PRINTER_METHODS, providers.toList(), features = mapOf("cut" to listOf("printer.cut")))))

    @Test
    fun `HAL order decides, app-only providers come after the standard ones`() {
        val local = lcat(lplugin("app.printer", interfaces = listOf(bind("printer", 1000))), contracts = mapOf("printer" to printerContract))
        val remote = printerRemote(HP("usb", isDefault = true, priority = 1), plugins = listOf(hplugin("usb", provides = listOf("printer"))))
        val st = online(remote, local)
        // Even with a far higher priority the app-only provider is behind HAL's usable one.
        assertEquals(Route.Remote, router.route("printer.print", st))
        // Usable HAL provider disappears (disabled): the app-only provider takes over locally.
        val disabled = printerRemote(HP("usb", enabled = false, priority = 1), plugins = listOf(hplugin("usb")))
        assertEquals(Route.Local("app.printer"), router.route("printer.print", online(disabled, local)))
    }

    @Test
    fun `explicit provider selector is honoured online`() {
        val local = lcat(lplugin("app.printer", interfaces = listOf(bind("printer"))), contracts = mapOf("printer" to printerContract))
        val remote = printerRemote(HP("usb", isDefault = true), plugins = listOf(hplugin("usb")))
        val st = online(remote, local)
        assertEquals(Route.Local("app.printer"), router.route("printer.print@app.printer", st))
        assertEquals(Route.Remote, router.route("printer.print@usb", st))
        assertEquals(Route.Remote, router.route("printer.print@ghost", st)) // HAL answers
    }

    @Test
    fun `HAL choosing our own shared provider component runs locally, another copy remotely`() {
        val own = lplugin("sunmi.printerx", shared = true, sourceId = "com.app/.Slot1", interfaces = listOf(bind("printer", 100)))
        val local = lcat(own, contracts = mapOf("printer" to printerContract))
        fun remote(sourceId: String) = printerRemote(
            HP("sunmi.printerx", isDefault = true, priority = 100, source = "app_embedded"), HP("usb", priority = 50),
            plugins = listOf(hplugin("sunmi.printerx", sourceId = sourceId, source = "app_embedded", provides = listOf("printer")), hplugin("usb")),
        )
        assertEquals(Route.Local("sunmi.printerx"), router.route("printer.print", online(remote("com.app/.Slot1"), local)))
        assertEquals(Route.Remote, router.route("printer.print", online(remote("com.other/.Slot0"), local)))
        // Pinned to the other provider: HAL.
        assertEquals(Route.Remote, router.route("printer.print@usb", online(remote("com.app/.Slot1"), local)))
    }

    @Test
    fun `own shared provider disabled in HAL is not used locally while online`() {
        val own = lplugin("sunmi.printerx", shared = true, sourceId = "com.app/.Slot1", interfaces = listOf(bind("printer", 100)))
        val local = lcat(own, contracts = mapOf("printer" to printerContract))
        val remote = printerRemote(
            HP("sunmi.printerx", enabled = false, source = "app_embedded"),
            plugins = listOf(hplugin("sunmi.printerx", sourceId = "com.app/.Slot1", source = "app_embedded")),
        )
        val st = online(remote, local)
        assertEquals(Route.Remote, router.route("printer.print", st))
        assertEquals(Route.Remote, router.route("printer.print@sunmi.printerx", st))
        // Not listed at all (unavailable in HAL): same.
        assertEquals(Route.Remote, router.route("printer.print", online(printerRemote(), local)))
        // Offline the same plugin runs.
        assertEquals(Route.Local("sunmi.printerx", true), router.route("printer.print", offline(local)))
    }

    @Test
    fun `required feature picks the first provider that advertises it`() {
        val local = lcat(lplugin("app.printer", interfaces = listOf(bind("printer", 0, "cut"))), contracts = mapOf("printer" to printerContract))
        val remote = printerRemote(HP("usb", isDefault = true), plugins = listOf(hplugin("usb")))
        val st = online(remote, local)
        assertEquals(Route.Remote, router.route("printer.print", st))
        assertEquals(Route.Local("app.printer"), router.route("printer.cut", st))
        val withFeature = printerRemote(HP("usb", isDefault = true, features = listOf("cut")), plugins = listOf(hplugin("usb")))
        assertEquals(Route.Remote, router.route("printer.cut", online(withFeature, local)))
    }

    @Test
    fun `interface only a private plugin knows is served locally`() {
        val local = lcat(
            lplugin("app.led", interfaces = listOf(bind("led"))),
            lplugin("app.led.off", available = false, interfaces = listOf(bind("led", 1))),
            contracts = mapOf("led" to lcontract("led", listOf("led.on"))),
        )
        val st = online(describe(), local)
        assertEquals(Route.Local("app.led"), router.route("led.on", st))
        val allOff = lcat(lplugin("app.led", available = false, interfaces = listOf(bind("led"))), contracts = mapOf("led" to lcontract("led", listOf("led.on"))))
        assertEquals(Route.Local(null), router.route("led.on", online(describe(), allOff)))
    }

    @Test
    fun `incompatible contract is routed to HAL only`() {
        val local = lcat(lplugin("app.printer", interfaces = listOf(bind("printer"))), contracts = mapOf("printer" to lcontract("printer", PRINTER_METHODS, version = 2)))
        val remote = printerRemote(HP("usb", enabled = false), plugins = listOf(hplugin("usb")))
        assertEquals(Route.Remote, router.route("printer.print", online(remote, local)))
    }

    @Test
    fun `an unparsable remote catalog behaves like offline`() {
        val local = lcat(lplugin("acme.scan"))
        assertEquals(Route.Local("acme.scan", true), router.route("acme.scan.run", online("not json", local)))
    }

    @Test
    fun `parsed context is cached per catalog identity`() {
        val local = lcat(lplugin("x"))
        val remote = describe(listOf(hplugin("y")))
        val a = router.context(online(remote, local))
        assertSame(a, router.context(online(remote, local)))
        assertSame(a, router.context(online(String(remote.toCharArray()), lcat(lplugin("x"))))) // equal content
        assertNotSame(a, router.context(online(describe(), local)))
        assertTrue(a.online)
        assertTrue(!router.context(offline(local)).online)
    }

    // ------------------------------------------------------------------ event legs and dedup

    private val eventsLocal = lcat(
        lplugin("acme.scan", events = listOf("acme.scan.read")),
        lplugin("own.dev", shared = true, sourceId = "com.app/.S", events = listOf("own.dev.tick")),
        lplugin("sh.printer", shared = true, sourceId = "com.app/.P", interfaces = listOf(bind("printer"))),
        contracts = mapOf("printer" to printerContract),
    )

    @Test
    fun `offline every local plugin feeds the local leg and the remote leg stays attached`() {
        val st = offline(eventsLocal)
        assertEquals(EventLegs(true, true), router.eventLegs("acme.scan.read", st))
        assertEquals(EventLegs(true, true), router.eventLegs("acme.scan.*", st))
        assertEquals(EventLegs(true, true), router.eventLegs("*", st))
        assertEquals(EventLegs(true, true), router.eventLegs("own.dev.tick", st))
        assertEquals(EventLegs(true, true), router.eventLegs("printer.done", st)) // interface event of a local provider
        assertEquals(EventLegs(false, true), router.eventLegs("other.*", st))
        assertEquals(EventLegs(false, true), router.eventLegs("system.plugins.changed", st))
        assertEquals(EventLegs(false, true), router.eventLegs("acme.scan.read@someone.else", st))
        assertEquals(EventLegs(true, true), router.eventLegs("acme.scan.read@acme.*", st))
    }

    @Test
    fun `subscription pinned to a private local plugin has no remote leg`() {
        val st = online(describe(listOf(hplugin("usb"))), eventsLocal)
        assertEquals(EventLegs(true, false), router.eventLegs("acme.scan.read@acme.scan", st))
        assertEquals(EventLegs(true, false), router.eventLegs("*@acme.scan", st))
        // Pinned to a HAL plugin or to a SHARED local plugin: HAL leg stays.
        assertEquals(EventLegs(false, true), router.eventLegs("x.y@usb", st))
        assertEquals(EventLegs(false, true), router.eventLegs("own.dev.tick@own.dev", st))
    }

    @Test
    fun `online only private plugins and shared plugins HAL runs from our component feed the local leg`() {
        fun remote(sid: String?) = describe(listOf(hplugin("own.dev", sourceId = sid, source = "app_embedded", events = listOf("own.dev.tick"))))
        // HAL runs our component: local leg.
        assertEquals(EventLegs(true, true), router.eventLegs("own.dev.tick", online(remote("com.app/.S"), eventsLocal)))
        // HAL runs another copy: remote only.
        assertEquals(EventLegs(false, true), router.eventLegs("own.dev.tick", online(remote("com.other/.S"), eventsLocal)))
        // HAL does not list it: remote only.
        assertEquals(EventLegs(false, true), router.eventLegs("own.dev.tick", online(describe(), eventsLocal)))
        // Private plugin always local.
        assertEquals(EventLegs(true, true), router.eventLegs("acme.scan.read", online(remote("com.other/.S"), eventsLocal)))
    }

    @Test
    fun `remote event of our own active implementation is dropped, others pass`() {
        val remote = describe(listOf(
            hplugin("own.dev", sourceId = "com.app/.S", source = "app_embedded", events = listOf("own.dev.tick")),
            hplugin("usb", events = listOf("usb.ev")),
            hplugin("sh.printer", sourceId = "com.other/.P", source = "app_embedded"),
        ))
        val on = online(remote, eventsLocal)
        val tick = HalEvent("own.dev.tick", "{}", "own.dev")
        assertEquals(false, router.acceptRemoteEvent(tick, on))
        assertEquals(false, router.acceptRemoteEvent(tick, on)) // identity based: repeated identical events are all handled the same
        // undeclared event name of our plugin: no local leg could have delivered it
        assertEquals(true, router.acceptRemoteEvent(HalEvent("own.dev.surprise", "{}", "own.dev"), on))
        // another copy runs sh.printer (printer.done is ours only on paper)
        assertEquals(true, router.acceptRemoteEvent(HalEvent("printer.done", "{}", "sh.printer"), on))
        assertEquals(true, router.acceptRemoteEvent(HalEvent("usb.ev", "{}", "usb"), on))
        assertEquals(true, router.acceptRemoteEvent(HalEvent("usb.ev", "{}", null), on))
        assertEquals(true, router.acceptRemoteEvent(tick, offline(eventsLocal)))
    }

    @Test
    fun `online the local leg of an own shared plugin carries only the events HAL lists, private and offline are unfiltered`() {
        val cat = lcat(
            lplugin("own.dev", shared = true, sourceId = "com.app/.S", events = listOf("own.dev.scan", "own.dev.secret")),
            lplugin("acme.scan", events = listOf("acme.scan.read")),
        )
        val remote = describe(listOf(hplugin("own.dev", sourceId = "com.app/.S", source = "app_embedded", events = listOf("own.dev.scan"))))
        val on = online(remote, cat)
        assertTrue(router.acceptLocalEvent(HalEvent("own.dev.scan", "{}", "own.dev"), on))
        assertFalse(router.acceptLocalEvent(HalEvent("own.dev.secret", "{}", "own.dev"), on))
        assertTrue(router.acceptLocalEvent(HalEvent("acme.scan.read", "{}", "acme.scan"), on))
        assertTrue(router.acceptLocalEvent(HalEvent("own.dev.secret", "{}", null), on))
        assertTrue(router.acceptLocalEvent(HalEvent("own.dev.secret", "{}", "own.dev"), offline(cat)))
    }

    @Test
    fun `two identical hardware events from another source are both accepted`() {
        val remote = describe(listOf(hplugin("usb", events = listOf("usb.ev"))))
        val on = online(remote, eventsLocal)
        val e = HalEvent("usb.ev", """{"code":"1"}""", "usb")
        assertTrue(router.acceptRemoteEvent(e, on))
        assertTrue(router.acceptRemoteEvent(e.copy(), on))
    }

    // ------------------------------------------------------------------ dedup by the emitter's own identity (plan section 11)

    private val ownTick = lcat(lplugin("own.dev", shared = true, sourceId = "com.app/.S", build = 5, events = listOf("own.dev.tick")))

    /** HAL's catalog naming [sourceId] as the active implementation, possibly a stale one. */
    private fun catalogNaming(sourceId: String, build: Long? = 5) =
        describe(listOf(hplugin("own.dev", sourceId = sourceId, build = build, source = "app_embedded", events = listOf("own.dev.tick"))))

    private fun tickFrom(sourceId: String?, build: Long? = null) = HalEvent("own.dev.tick", "{}", "own.dev", sourceId, build)

    @Test
    fun `an event that names our own copy and that the local leg delivers is a duplicate`() {
        val st = online(catalogNaming("com.app/.S"), ownTick)
        assertEquals(EventLegs(true, true), router.eventLegs("own.dev.tick", st))
        assertEquals(false, router.acceptRemoteEvent(tickFrom("com.app/.S", 5), st))
        // The build is optional on the wire: an event that does not know it still names our component.
        assertEquals(false, router.acceptRemoteEvent(tickFrom("com.app/.S"), st))
    }

    @Test
    fun `an event of another copy is accepted while the cached catalog is still stale`() {
        // HAL has just switched from our copy to com.other/.S, but the describe that says so is still on its way.
        val stale = online(catalogNaming("com.app/.S"), ownTick)
        assertEquals(true, router.acceptRemoteEvent(tickFrom("com.other/.S", 7), stale))
        assertEquals(true, router.acceptRemoteEvent(tickFrom("com.other/.S"), stale))
        // Same component, other build = another implementation generation.
        assertEquals(true, router.acceptRemoteEvent(tickFrom("com.app/.S", 4), stale))
        assertEquals(true, router.acceptRemoteEvent(tickFrom("com.app/.S", 6), stale))
    }

    @Test
    fun `an event without identity falls back to the catalog rule`() {
        assertEquals(false, router.acceptRemoteEvent(tickFrom(null), online(catalogNaming("com.app/.S"), ownTick)))
        assertEquals(true, router.acceptRemoteEvent(tickFrom(null), online(catalogNaming("com.other/.S"), ownTick)))
        assertEquals(true, router.acceptRemoteEvent(tickFrom(null), online(catalogNaming("com.app/.S", build = 4), ownTick)))
    }

    @Test
    fun `an event of our copy is accepted when the local leg does not deliver it`() {
        // The reverse direction: HAL has just switched to our copy, the catalog still names the other one, so the
        // local leg is not attached yet. The event is the only one and must reach the app.
        val stale = online(catalogNaming("com.other/.S"), ownTick)
        assertEquals(EventLegs(false, true), router.eventLegs("own.dev.tick", stale))
        assertEquals(true, router.acceptRemoteEvent(tickFrom("com.app/.S", 5), stale))
        // An event HAL hides from this session is not on the local leg either, so it is never a duplicate.
        val hidden = online(describe(listOf(hplugin("own.dev", sourceId = "com.app/.S", build = 5, source = "app_embedded", events = listOf("other.event")))), ownTick)
        assertEquals(true, router.acceptRemoteEvent(tickFrom("com.app/.S", 5), hidden))
    }

    @Test
    fun `the emitter identity only counts for a shared plugin of this app`() {
        val private = lcat(lplugin("own.dev", sourceId = "com.app/.S", events = listOf("own.dev.tick")))
        assertEquals(true, router.acceptRemoteEvent(tickFrom("com.app/.S"), online(catalogNaming("com.app/.S"), private)))
        assertEquals(true, router.acceptRemoteEvent(HalEvent("x.y", "{}", "unknown.plugin", "com.app/.S", 1), online(catalogNaming("com.app/.S"), ownTick)))
    }

    @Test
    fun `two identical hardware events of the other copy stay two events`() {
        val stale = online(catalogNaming("com.app/.S"), ownTick)
        val scan = HalEvent("own.dev.tick", """{"code":"1"}""", "own.dev", "com.other/.S", 7)
        assertEquals(listOf(true, true), listOf(scan, scan.copy()).map { router.acceptRemoteEvent(it, stale) })
    }

    @Test
    fun `dedup follows the implementation generation`() {
        val local = lcat(lplugin("own.dev", shared = true, sourceId = "com.app/.S", build = 5, events = listOf("own.dev.tick")))
        val tick = HalEvent("own.dev.tick", "{}", "own.dev")
        val same = describe(listOf(hplugin("own.dev", sourceId = "com.app/.S", build = 5, events = listOf("own.dev.tick"))))
        val older = describe(listOf(hplugin("own.dev", sourceId = "com.app/.S", build = 4, events = listOf("own.dev.tick"))))
        assertEquals(false, router.acceptRemoteEvent(tick, online(same, local)))
        assertEquals(true, router.acceptRemoteEvent(tick, online(older, local)))
        // and the local leg follows the same predicate, so nothing is lost or doubled
        assertEquals(EventLegs(true, true), router.eventLegs("own.dev.tick", online(same, local)))
        assertEquals(EventLegs(false, true), router.eventLegs("own.dev.tick", online(older, local)))
    }

    // ------------------------------------------------------------------ online: HAL's session view gates the local shortcut

    @Test
    fun `hidden native method of an own shared plugin goes remote, listed one stays local`() {
        val local = lcat(lplugin("own.dev", shared = true, sourceId = "com.app/.Slot", methods = listOf("own.dev.info", "own.dev.reset")))
        val filtered = describe(listOf(hplugin("own.dev", source = "app_embedded", sourceId = "com.app/.Slot", methods = listOf("own.dev.info"))))
        val st = online(filtered, local)
        assertEquals(Route.Remote, router.route("own.dev.reset", st))
        assertEquals(Route.Local("own.dev"), router.route("own.dev.info", st))
        // A name nobody declares resolves to the owner by capability prefix, but HAL does not list it either.
        assertEquals(Route.Remote, router.route("own.dev.typo", st))
        // Offline there is no session policy to honour: the local descriptor decides.
        assertEquals(Route.Local("own.dev", true), router.route("own.dev.reset", offline(local)))
    }

    @Test
    fun `super and experimental methods HAL leaves out of the default describe go remote`() {
        val local = lcat(lplugin("own.dev", shared = true, sourceId = "com.app/.Slot", methods = listOf("own.dev.info", "own.dev.superOp", "own.dev.expOp")))
        fun remote(vararg methods: String) = describe(listOf(hplugin("own.dev", source = "app_embedded", sourceId = "com.app/.Slot", methods = methods.toList())))
        // The session catalog is fetched without withSuper/withExperimental, so HAL hides them even from a token
        // that holds the grants: only HAL can tell, so the call is HAL's to answer.
        val hidden = online(remote("own.dev.info"), local)
        assertEquals(Route.Remote, router.route("own.dev.superOp", hidden))
        assertEquals(Route.Remote, router.route("own.dev.expOp", hidden))
        // Once HAL lists them, the shortcut applies again.
        val listed = online(remote("own.dev.info", "own.dev.superOp", "own.dev.expOp"), local)
        assertEquals(Route.Local("own.dev"), router.route("own.dev.superOp", listed))
        assertEquals(Route.Local("own.dev"), router.route("own.dev.expOp", listed))
    }

    @Test
    fun `hidden interface method with an own shared provider goes remote, a private provider stays local`() {
        val own = lplugin("sunmi.printerx", shared = true, sourceId = "com.app/.Slot1", interfaces = listOf(bind("printer", 100, "cut")))
        val priv = lplugin("app.printer", interfaces = listOf(bind("printer", 0, "cut")))
        val local = lcat(own, priv, contracts = mapOf("printer" to printerContract))
        val remote = describe(
            listOf(hplugin("sunmi.printerx", sourceId = "com.app/.Slot1", source = "app_embedded", provides = listOf("printer"))),
            // HAL lists only printer.print for this session; printer.cut is hidden.
            listOf(hiface("printer", listOf("printer.print"), listOf(HP("sunmi.printerx", isDefault = true, priority = 100, features = listOf("cut"), source = "app_embedded")))),
        )
        val st = online(remote, local)
        assertEquals(Route.Local("sunmi.printerx"), router.route("printer.print", st))
        assertEquals(Route.Remote, router.route("printer.cut", st))
        assertEquals(Route.Remote, router.route("printer.cut@sunmi.printerx", st))
        // Pinned to the app's private provider HAL does not know: HAL is not involved, so it runs here.
        assertEquals(Route.Local("app.printer"), router.route("printer.cut@app.printer", st))
        // Listed again: the own SHARED provider serves it in-process.
        val listed = describe(
            listOf(hplugin("sunmi.printerx", sourceId = "com.app/.Slot1", source = "app_embedded", provides = listOf("printer"))),
            listOf(hiface("printer", PRINTER_METHODS, listOf(HP("sunmi.printerx", isDefault = true, priority = 100, features = listOf("cut"), source = "app_embedded")))),
        )
        assertEquals(Route.Local("sunmi.printerx"), router.route("printer.cut", online(listed, local)))
    }

    @Test
    fun `hidden interface method with only an own shared provider goes remote`() {
        val own = lplugin("sunmi.printerx", shared = true, sourceId = "com.app/.Slot1", interfaces = listOf(bind("printer", 100)))
        val local = lcat(own, contracts = mapOf("printer" to printerContract))
        val remote = describe(
            listOf(hplugin("sunmi.printerx", sourceId = "com.app/.Slot1", source = "app_embedded", provides = listOf("printer"))),
            listOf(hiface("printer", listOf("printer.print"), listOf(HP("sunmi.printerx", isDefault = true, priority = 100, source = "app_embedded")))),
        )
        val st = online(remote, local)
        assertEquals(Route.Local("sunmi.printerx"), router.route("printer.print", st))
        assertEquals(Route.Remote, router.route("printer.cut", st))

        val experimentalMethod = remote.replace("""{"name":"printer.print",""", """{"name":"printer.print","experimental":true,""")
        val methodState = online(experimentalMethod, local)
        assertEquals(Route.Local("sunmi.printerx"), router.route("printer.print", methodState))
        assertEquals(Route.Remote, router.route("printer.print@sunmi.printerx", methodState))
        val experimentalProvider = remote.replace(""""priority":100""", """"priority":100,"experimental":true""")
        assertEquals(Route.Remote, router.route("printer.print", online(experimentalProvider, local)))
    }

    // ------------------------------------------------------------------ online: events follow what HAL lists

    private val ownEvents = lcat(
        lplugin("own.dev", shared = true, sourceId = "com.app/.S", events = listOf("own.scan", "own.secret")),
        lplugin("acme.scan", events = listOf("acme.scan.read", "acme.scan.hidden")),
    )

    @Test
    fun `an own shared event HAL does not list gets no local leg`() {
        val remote = describe(listOf(hplugin("own.dev", sourceId = "com.app/.S", source = "app_embedded", events = listOf("own.scan"))))
        val st = online(remote, ownEvents)
        assertEquals(EventLegs(true, true), router.eventLegs("own.scan", st))
        assertEquals(EventLegs(false, true), router.eventLegs("own.secret", st))
        assertEquals(EventLegs(true, true), router.eventLegs("own.*", st)) // the listed event still feeds the wildcard
        assertEquals(EventLegs(false, true), router.eventLegs("own.secret@own.dev", st))
        // Private plugins are not filtered by HAL's view: HAL does not know them.
        assertEquals(EventLegs(true, true), router.eventLegs("acme.scan.hidden", st))
        // Offline nothing is filtered.
        assertEquals(EventLegs(true, true), router.eventLegs("own.secret", offline(ownEvents)))
    }

    @Test
    fun `a remote event the local leg does not deliver is never dropped as a duplicate`() {
        val remote = describe(listOf(hplugin("own.dev", sourceId = "com.app/.S", source = "app_embedded", events = listOf("own.scan"))))
        val st = online(remote, ownEvents)
        // Delivered by the local leg: HAL's copy is the duplicate.
        assertEquals(false, router.acceptRemoteEvent(HalEvent("own.scan", "{}", "own.dev"), st))
        // Hidden from the local leg: HAL's copy is the only one, whatever HAL's own reason for sending it.
        assertEquals(true, router.acceptRemoteEvent(HalEvent("own.secret", "{}", "own.dev"), st))
        // The two predicates agree for every event name.
        for (name in listOf("own.scan", "own.secret", "own.other")) {
            val delivered = router.eventLegs(name, st).local
            assertEquals(delivered, !router.acceptRemoteEvent(HalEvent(name, "{}", "own.dev"), st), name)
        }
    }

    @Test
    fun `interface events of an own shared provider follow the interface events HAL lists`() {
        val own = lplugin("sunmi.printerx", shared = true, sourceId = "com.app/.Slot1", interfaces = listOf(bind("printer", 100)))
        val local = lcat(own, contracts = mapOf("printer" to lcontract("printer", PRINTER_METHODS, events = listOf("printer.done", "printer.jam"))))
        fun remote(vararg events: String) = describe(
            listOf(hplugin("sunmi.printerx", sourceId = "com.app/.Slot1", source = "app_embedded", provides = listOf("printer"))),
            listOf(hiface("printer", PRINTER_METHODS, listOf(HP("sunmi.printerx", isDefault = true, source = "app_embedded")), events = events.toList())),
        )
        val st = online(remote("printer.done"), local)
        assertEquals(EventLegs(true, true), router.eventLegs("printer.done", st))
        assertEquals(EventLegs(false, true), router.eventLegs("printer.jam", st))
        assertEquals(true, router.acceptRemoteEvent(HalEvent("printer.jam", "{}", "sunmi.printerx"), st))
        assertEquals(false, router.acceptRemoteEvent(HalEvent("printer.done", "{}", "sunmi.printerx"), st))
    }

    // ------------------------------------------------------------------ localOwnersToRelease (gate before a remote command)

    private val ownScan = lcat(lplugin("own.dev", shared = true, sourceId = "com.app/.S"))

    @Test
    fun `a method HAL runs from another copy names our copy to release first`() {
        val other = describe(listOf(hplugin("own.dev", sourceId = "com.other/.S", source = "app_embedded")))
        assertEquals(listOf("own.dev"), router.localOwnersToRelease("own.dev.run", online(other, ownScan)))
    }

    @Test
    fun `nothing to release when HAL runs our own copy, does not list it, or we are offline`() {
        val ours = describe(listOf(hplugin("own.dev", sourceId = "com.app/.S", source = "app_embedded")))
        assertEquals(emptyList(), router.localOwnersToRelease("own.dev.run", online(ours, ownScan)))
        assertEquals(emptyList(), router.localOwnersToRelease("own.dev.run", online(describe(), ownScan)), "HAL does not list it")
        val other = describe(listOf(hplugin("own.dev", sourceId = "com.other/.S", source = "app_embedded")))
        assertEquals(emptyList(), router.localOwnersToRelease("own.dev.run", offline(ownScan)), "offline there is nothing to yield to")
        assertEquals(emptyList(), router.localOwnersToRelease("own.dev.run", RoutingState(ConnectionState.CONNECTED, AuthState.UNAUTHENTICATED, other, ownScan)), "not authorized")
        assertEquals(emptyList(), router.localOwnersToRelease("other.thing.run", online(other, ownScan)), "a method of a plugin we do not host")
    }

    @Test
    fun `a REMOTE lease and a PRIVATE plugin are not released`() {
        val other = describe(listOf(hplugin("own.dev", sourceId = "com.other/.S", source = "app_embedded")))
        assertEquals(emptyList(), router.localOwnersToRelease("own.dev.run", online(other, lcat(lplugin("own.dev", shared = true, sourceId = "com.app/.S", remoteLeased = true)))))
        assertEquals(emptyList(), router.localOwnersToRelease("own.dev.run", online(other, lcat(lplugin("own.dev")))))
    }

    @Test
    fun `a copy whose release already started is still named, because its instance may be draining`() {
        val other = describe(listOf(hplugin("own.dev", sourceId = "com.other/.S", source = "app_embedded")))
        val releasing = lcat(lplugin("own.dev", shared = true, sourceId = "com.app/.S", released = true))
        assertEquals(listOf("own.dev"), router.localOwnersToRelease("own.dev.run", online(other, releasing)))
        // the periodic coordinator keeps its own rule: a released copy is not asked again
        assertEquals(emptyList(), OwnershipCoordinator.pluginsToRelease(other, releasing))
    }

    @Test
    fun `an interface method names the provider HAL resolves when our copy of it is another one`() {
        val remote = describe(
            listOf(hplugin("sh.printer", sourceId = "com.other/.P", source = "app_embedded", provides = listOf("printer"))),
            listOf(hiface("printer", PRINTER_METHODS, listOf(HP("sh.printer", isDefault = true, source = "app_embedded")))),
        )
        assertEquals(listOf("sh.printer"), router.localOwnersToRelease("printer.print", online(remote, eventsLocal)))
        assertEquals(listOf("sh.printer"), router.localOwnersToRelease("printer.print@sh.printer", online(remote, eventsLocal)))
        val ours = describe(
            listOf(hplugin("sh.printer", sourceId = "com.app/.P", source = "app_embedded", provides = listOf("printer"))),
            listOf(hiface("printer", PRINTER_METHODS, listOf(HP("sh.printer", isDefault = true, source = "app_embedded")))),
        )
        assertEquals(emptyList(), router.localOwnersToRelease("printer.print", online(ours, eventsLocal)))
    }
}
