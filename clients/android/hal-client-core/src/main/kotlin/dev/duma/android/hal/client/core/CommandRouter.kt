package dev.duma.android.hal.client.core

sealed interface Route {
    /** Execute through HAL Service. */
    object Remote : Route {
        override fun toString() = "Route.Remote"
    }

    /**
     * Execute in-process; [providerId] pins a plugin, null lets the local runtime resolve it.
     *
     * [connectRemote] runs the call locally *now* while the engine brings HAL up in the background
     * (offline -> online transition, plan section 8/10.1); a failing connect only updates the connection
     * state and never fails the local call.
     */
    data class Local @JvmOverloads constructor(val providerId: String?, val connectRemote: Boolean = false) : Route
}

/** Everything the router may base a decision on; a consistent snapshot taken per decision. */
data class RoutingState @JvmOverloads constructor(
    val connection: ConnectionState,
    val auth: AuthState,
    /** Last `system.describe` body from HAL, null while offline or unauthorized. */
    val remoteCatalogJson: String?,
    val localCatalog: LocalCatalog?,
    /** A live HAL session has credentials, so SHARED shortcuts need a verified catalog for them. */
    val requiresRemoteCatalog: Boolean = false,
)

/** Which legs deliver a subscription: the embedded host (local) and/or HAL Service (remote). */
data class EventLegs(val local: Boolean, val remote: Boolean)

/**
 * Decides where commands run and which legs serve an event pattern. Implementations must be fast,
 * side-effect free and thread-safe: the engine re-evaluates [eventLegs] whenever [RoutingState] changes.
 *
 * The engine connects on demand for [Route.Remote] and, for [Route.Local], only when `connectRemote` is set.
 * After a [Route.Remote] decision has waited for the session (connected, authenticated, catalog loaded) the
 * engine asks [route] a second time with the fresh [RoutingState]; if that now answers [Route.Local]
 * (e.g. the catalog shows HAL's active implementation is this app's own copy) the call runs locally.
 * Routers must therefore be idempotent.
 */
interface CommandRouter {
    fun route(method: String, state: RoutingState): Route
    fun eventLegs(pattern: String, state: RoutingState): EventLegs

    /**
     * Dedup hook: false marks a remote event as already delivered by the local host. The engine drops it only
     * for subscriptions that have a local leg themselves; a subscription without one still receives it.
     */
    fun acceptRemoteEvent(event: HalEvent, state: RoutingState): Boolean = true

    /**
     * Filter for events of the local leg: false drops [event], emitted by the local host, for every subscription
     * (a local leg may be attached by a wildcard that also matches events this session must not see, e.g. an own
     * SHARED event HAL does not list for the token). Default: everything the host emits is delivered.
     */
    fun acceptLocalEvent(event: HalEvent, state: RoutingState): Boolean = true

    /**
     * The ids of this app's own local plugins that must let go of the hardware before [method] is sent to HAL:
     * the method's logical owner/provider, when HAL runs another copy of it while this app's copy still holds
     * the device (plan section 8). The engine awaits their release before the remote command starts. Default:
     * none.
     */
    fun localOwnersToRelease(method: String, state: RoutingState): List<String> = emptyList()
}

object RemoteOnlyRouter : CommandRouter {
    override fun route(method: String, state: RoutingState): Route = Route.Remote
    override fun eventLegs(pattern: String, state: RoutingState) = EventLegs(local = false, remote = true)
}

object LocalOnlyRouter : CommandRouter {
    override fun route(method: String, state: RoutingState): Route = Route.Local(null)
    override fun eventLegs(pattern: String, state: RoutingState) = EventLegs(local = true, remote = false)
}
