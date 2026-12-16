package dev.duma.android.hal.client.routing

import dev.duma.android.hal.client.core.CommandRouter
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.EventLegs
import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.client.core.LocalCatalog
import dev.duma.android.hal.client.core.Route
import dev.duma.android.hal.client.core.RoutingState
import dev.duma.android.hal.routing.EventPatterns
import dev.duma.android.hal.routing.LocalRouteTable
import dev.duma.android.hal.routing.MethodSelector
import dev.duma.android.hal.routing.ProviderResolution

/**
 * Hybrid local/remote router (plan section 8). It first decides the *logical provider* and only then where
 * the command runs.
 *
 * Decision table, top to bottom, first match wins:
 *
 * | # | Situation | Decision |
 * |---|-----------|----------|
 * | 1 | [privateRoutes] matches the bare method name (exact, then longest prefix) | `Local(pluginId)`, even online |
 * | 2 | Offline: the local catalog serves the method (native owner, or interface provider by [ProviderResolver][dev.duma.android.hal.routing.ProviderResolver] honouring `method@provider` and feature gating) | `Local(provider, connectRemote = true)`; `connectRemote = false` while the connection is UNAVAILABLE (HAL not installed) |
 * | 3 | Same, but nothing local can serve it | `Remote` (the engine connects and HAL answers); while UNAVAILABLE and the method is known locally: `Local` so the caller gets the precise local error |
 * | 4 | Online, native method owned by a plugin of HAL's catalog | owner's `implementation.sourceId` is one of this app's own SHARED components AND HAL lists the method for this session ([RemotePlugin.methodSet]): `Local(owner)`; otherwise `Remote` (HAL answers, also for a method it hides or does not know) |
 * | 5 | Online, native method no HAL plugin owns, but a local PRIVATE plugin does | `Local(plugin)` |
 * | 6 | Online, interface method | HAL's provider order plus this app's PRIVATE providers as app-only candidates (after HAL's), resolved by `ProviderResolver`: private provider -> `Local` (HAL is not involved); HAL provider whose active implementation is our own component AND HAL lists the method for this session ([RemoteInterface.methodSet]) -> `Local`; any other HAL provider, an unlisted method, or nothing usable -> `Remote` |
 * | 7 | Anything else (`system.*`, unknown methods) | `Remote` |
 *
 * While a HAL session with credentials has no usable catalog, only private candidates can run in-process.
 * Pinned interface calls with selector-dependent privileges are sent to HAL for authorization.
 *
 * Rows 4 and 6 never run an own SHARED plugin locally when HAL did not select exactly that component: a
 * plugin that HAL lists as disabled, or does not list at all, yields `Remote` so HAL answers "unavailable"
 * (plan table "Własny współdzielony plugin wyłączony w HAL"). Nor do they run a method HAL does not list for
 * this session (token permission, `superRequired`, experimental gating, or a name nobody declares): the local
 * runtime has no permission layer, so HAL must answer with its own error (plan §8 and §12). The router never
 * rejects by itself; being listed in HAL's filtered describe is the whole gate.
 *
 * Events follow the same rule ([eventLegs], [acceptRemoteEvent]): for an own SHARED plugin the local leg
 * carries only the events HAL lists for this session, and a remote event is dropped as a duplicate only when
 * that local leg delivers it and the event was emitted by this app's own instance (identity carried by the event
 * itself, the catalog only for an event without one). Private plugins are not filtered. A private plugin whose
 * id HAL also knows loses to HAL (use [privateRoutes] to force it). An interface whose contract is incompatible
 * with HAL's is routed to HAL only (see [CatalogMerger]).
 *
 * Pure and thread-safe: the parsed context is cached per (remote catalog string, local catalog) pair, so a
 * decision costs a few hash lookups.
 */
class HybridRouter @JvmOverloads constructor(
    private val privateRoutes: LocalRouteTable = LocalRouteTable(emptyMap(), emptyMap()),
) : CommandRouter {

    private class Cached(val online: Boolean, val remoteJson: String?, val local: LocalCatalog?, val ctx: RoutingContext)

    @Volatile
    private var cached: Cached? = null

    override fun route(method: String, state: RoutingState): Route {
        val sel = MethodSelector.parse(method)
        privateRoutes.lookup(sel.name)?.let { return Route.Local(it) }
        val ctx = context(state)
        return if (ctx.online) routeOnline(sel, ctx) else {
            val offline = routeOffline(sel, ctx, state)
            if (state.requiresRemoteCatalog && offline is Route.Local &&
                ctx.local.plugin(offline.providerId ?: "")?.shared != false
            ) Route.Remote else offline
        }
    }

    private fun routeOffline(sel: MethodSelector, ctx: RoutingContext, state: RoutingState): Route {
        // HAL not installed: nothing to connect to, and a local failure is the more precise answer.
        val unavailable = state.connection == ConnectionState.UNAVAILABLE
        val connect = !unavailable && state.connection != ConnectionState.DISPOSED
        val ifaceId = ctx.interfaceOf(sel.name)
        if (ifaceId != null) {
            val view = ctx.ifaces.getValue(ifaceId)
            return when (val r = view.resolve(sel.providerId, sel.name)) {
                is ProviderResolution.Resolved -> Route.Local(r.provider.pluginId, connect)
                is ProviderResolution.Unavailable ->
                    if (unavailable && view.candidates.isNotEmpty()) Route.Local(sel.providerId, false) else Route.Remote
            }
        }
        val owner = ctx.local.nativeOwner(sel.name) ?: return Route.Remote
        return if (owner.entry.available) Route.Local(owner.pluginId, connect)
        else if (unavailable) Route.Local(owner.pluginId, false)
        else Route.Remote
    }

    private fun routeOnline(sel: MethodSelector, ctx: RoutingContext): Route {
        val remote = ctx.remote!!
        val ifaceId = ctx.interfaceOf(sel.name)
        if (ifaceId != null) {
            val view = ctx.ifaces.getValue(ifaceId)
            return when (val r = view.resolve(sel.providerId, sel.name)) {
                is ProviderResolution.Resolved -> {
                    val id = r.provider.pluginId
                    // A private provider exists only here. A HAL-known provider runs locally only when HAL itself lists
                    // the method for this session: otherwise HAL answers (forbidden, experimental, ...) like for anyone.
                    if (id in view.localOnlyIds) Route.Local(id)
                    else if (view.remote?.providers?.any { it.pluginId == id && it.raw.bool("experimental") == true } == true) Route.Remote
                    else if (sel.providerId != null && view.remote?.needsPinAuthorization(sel.name) == true) Route.Remote
                    else if (ctx.ours(id) != null && sel.name in (view.remote?.methodSet ?: emptySet())) Route.Local(id)
                    else Route.Remote
                }
                // HAL does not know the interface at all and a private plugin serves it: the local error is the real one.
                is ProviderResolution.Unavailable ->
                    if (view.remote == null && view.candidates.isNotEmpty()) Route.Local(sel.providerId) else Route.Remote
            }
        }
        val owner = remote.nativeOwner(sel.name)
        if (owner != null) {
            if (sel.providerId != null) return Route.Remote
            // Ownership by capability prefix does not prove the session may call the method: HAL's describe hides
            // methods the token lacks, and undeclared names resolve to the owner too. Not listed -> HAL decides.
            return if (ctx.ours(owner.pluginId) != null && sel.name in owner.methodSet) Route.Local(owner.pluginId) else Route.Remote
        }
        val privateOwner = ctx.local.nativeOwner(sel.name)
        if (privateOwner != null && !privateOwner.shared) return Route.Local(privateOwner.pluginId)
        return Route.Remote
    }

    override fun eventLegs(pattern: String, state: RoutingState): EventLegs {
        val ctx = context(state)
        val at = pattern.indexOf('@')
        val source = if (at >= 0) pattern.substring(at + 1) else null
        // `name@somePrivatePlugin`: that plugin only exists here, HAL cannot deliver it.
        if (source != null && source != "*" && !source.endsWith(".*") &&
            ctx.local.plugin(source)?.let { !it.shared } == true
        ) return EventLegs(local = true, remote = false)
        val local = ctx.localEmitters.any { p ->
            val eligible = ctx.online || !state.requiresRemoteCatalog || ctx.local.plugin(p.pluginId)?.shared == false
            eligible && p.events.any { EventPatterns.matchesSubscription(pattern, it, p.pluginId) }
        }
        return EventLegs(local = local, remote = true)
    }

    /**
     * Whether a remote event is worth delivering; false means the host has already delivered it through the
     * local leg (a duplicate). An event is such a duplicate only when BOTH hold:
     *
     * 1. it was emitted by this app's own SHARED instance of the `source` plugin. When the event names its
     *    emitter ([HalEvent.sourceId], plus [HalEvent.buildVersionCode] when both sides know the build), that
     *    identity is compared with the local entry's and the cached remote catalog is NOT read, so a catalog that
     *    is stale after a `system.plugins.changed` cannot make another copy's event look like ours. Only an event
     *    without identity (legacy HAL, or a source that reports none) falls back to the catalog's active
     *    implementation of `source`;
     * 2. the local leg really delivers that event ([RoutingContext.deliversLocally], the set the subscriptions'
     *    local legs are built from), so an event the local leg does not carry is never dropped.
     *
     * The decision uses identity only (source plugin + implementation generation), never event content, so two
     * identical hardware events stay two events. When unsure it accepts: a rare duplicate beats a lost scan. The
     * engine passes no pattern, hence the per-event check; it also keeps the event for any subscription that has
     * no local leg of its own.
     */
    override fun acceptRemoteEvent(event: HalEvent, state: RoutingState): Boolean {
        val source = event.source ?: return true
        val ctx = context(state)
        if (!ctx.online) return true
        val sid = event.sourceId
        val ownCopy = if (sid != null) ctx.isOwnCopy(source, sid, event.buildVersionCode) else ctx.ours(source) != null
        if (!ownCopy) return true
        return !ctx.deliversLocally(source, event.name)
    }

    /**
     * Online, the local leg of an own SHARED plugin carries only the events HAL lists for this session
     * ([RoutingContext.deliversLocally]): a wildcard subscription attaches the local leg when any matching event
     * is deliverable, so the events it must not see (hidden by the token's permissions or experimental gating) are
     * filtered here, per event. PRIVATE plugins are unfiltered, and offline (no HAL session) everything the host
     * emits is delivered. An event without a source is accepted.
     */
    override fun acceptLocalEvent(event: HalEvent, state: RoutingState): Boolean {
        val source = event.source ?: return true
        val ctx = context(state)
        val plugin = ctx.local.plugin(source) ?: return true
        if (!plugin.shared) return true
        return if (ctx.online) ctx.deliversLocally(source, event.name) else !state.requiresRemoteCatalog
    }

    /**
     * The own SHARED copy of the plugin that HAL is about to run for [method], when it must yield first: the
     * predicate of [OwnershipCoordinator.pluginsToRelease] but also for a copy whose release is already under
     * way (its instance may still be draining), applied to the method's logical owner (a native method's plugin;
     * for an interface method the provider the resolver picks). Offline there is nothing to yield to.
     */
    override fun localOwnersToRelease(method: String, state: RoutingState): List<String> {
        val ctx = context(state)
        val sel = MethodSelector.parse(method)
        val ifaceId = ctx.interfaceOf(sel.name)
        if (!ctx.online) {
            if (!state.requiresRemoteCatalog) return emptyList()
            // The live session has no verified provider order. Yield shared copies that could own this method.
            val candidates = if (ifaceId != null) ctx.local.providersOf(ifaceId)
                else if (sel.providerId == null) listOfNotNull(ctx.local.nativeOwner(sel.name))
                else emptyList()
            return candidates.filter {
                it.shared && !it.entry.remoteLeased && (sel.providerId == null || it.pluginId == sel.providerId)
            }.map { it.pluginId }
        }
        if (ifaceId == null && sel.providerId != null) return emptyList()
        val ownerId = if (ifaceId != null) {
            (ctx.ifaces.getValue(ifaceId).resolve(sel.providerId, sel.name) as? ProviderResolution.Resolved)?.provider?.pluginId
        } else {
            ctx.remote!!.nativeOwner(sel.name)?.pluginId
        } ?: return emptyList()
        val own = ctx.local.plugin(ownerId) ?: return emptyList()
        return if (OwnershipCoordinator.shouldYield(ctx, own)) listOf(ownerId) else emptyList()
    }

    internal fun context(state: RoutingState): RoutingContext {
        val online = state.isOnlineAuthorized() && state.remoteCatalogJson != null
        val json = if (online) state.remoteCatalogJson else null
        val c = cached
        if (c != null && c.online == online && same(c.remoteJson, json) && same(c.local, state.localCatalog)) return c.ctx
        // An unparsable remote catalog yields an offline context: the local catalog decides.
        val ctx = RoutingContext.build(json, state.localCatalog, online)
        cached = Cached(online, json, state.localCatalog, ctx)
        return ctx
    }

    private fun same(a: Any?, b: Any?) = a === b || a == b

    companion object {
        /** True when HAL's catalog decides (connected, authenticated, catalog present). */
        @JvmStatic
        fun isOnline(state: RoutingState): Boolean =
            state.isOnlineAuthorized() && RemoteCatalog.parse(state.remoteCatalogJson) != null
    }
}
