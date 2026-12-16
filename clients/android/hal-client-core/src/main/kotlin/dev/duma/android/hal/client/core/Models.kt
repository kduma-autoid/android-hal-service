package dev.duma.android.hal.client.core

/**
 * Outcome of a command. [body] is the JSON result (or null), [provider] the plugin id that handled an
 * interface call, [sourceId] the provider component that executed it, [executedLocally] whether the
 * embedded host handled it in this process (no HAL Service involved, no token needed).
 */
data class HalResult(
    val body: String?,
    val provider: String?,
    val sourceId: String?,
    val executedLocally: Boolean,
)

/**
 * An event with its emitter ([source], usually a plugin id) kept outside the JSON [data].
 *
 * [sourceId] and [buildVersionCode] identify the implementation that emitted it, when HAL says so (the component
 * of the active candidate and its build, as in the catalog's `implementation`). null means unknown: a local event,
 * or HAL did not name an implementation. Routers use them to tell an event of this app's own component from the
 * event of another copy of the same plugin.
 */
data class HalEvent @JvmOverloads constructor(
    val name: String,
    val data: String,
    val source: String?,
    val sourceId: String? = null,
    val buildVersionCode: Long? = null,
)

/** A HAL token. [expiresAt] is epoch milliseconds, null for a permanent token. */
data class TokenInfo(val token: String, val permissions: List<String>, val expiresAt: Long?)

enum class ConnectionState { DISCONNECTED, CONNECTING, CONNECTED, RECONNECTING, UNAVAILABLE, DISPOSED }

enum class AuthState { UNAUTHENTICATED, AUTHENTICATING, AUTHENTICATED, REFRESHING, EXPIRED, DENIED }

/**
 * Availability of one active event subscription ([HalEngine.subscriptionStates], keyed by pattern).
 *
 * - LOCAL_ONLY: only the local leg exists; nothing is expected from HAL.
 * - PENDING_REMOTE: a remote leg is wanted but not attached yet (connecting, unauthorized, reconnecting).
 *   Events of the local leg, if any, already flow.
 * - ACTIVE: the remote leg is attached (the local leg too, when the router asked for both).
 * - PARTIAL: the local leg works but HAL refused the remote one ([SubscriptionState.deniedNames]).
 * - DENIED: HAL refused the only leg; the collector of such a flow has been failed.
 */
data class SubscriptionState(
    val status: Status,
    val deniedNames: List<String> = emptyList(),
    /** State of the remote leg alone; null when the router asked for no remote leg. */
    val remoteLeg: RemoteLeg? = null,
) {
    enum class Status { LOCAL_ONLY, PENDING_REMOTE, ACTIVE, PARTIAL, DENIED }

    /** PENDING: connecting/authorizing/re-attaching; ACTIVE: attached; DENIED: HAL refused it; UNAVAILABLE: HAL cannot be reached. */
    enum class RemoteLeg { PENDING, ACTIVE, DENIED, UNAVAILABLE }
}

/** Why the provider selection may have changed; see [HalEngine.providerChanges]. */
enum class ProviderChangeReason { REMOTE_CATALOG, LOCAL_CATALOG, CONNECTION, AUTH }

/**
 * Notification that routing inputs changed. Unpinned operations simply use the new choice; handles
 * pinned to a provider (`@source` subscriptions, device handles, facades) should be re-created.
 */
data class ProviderChange(val reason: ProviderChangeReason)
