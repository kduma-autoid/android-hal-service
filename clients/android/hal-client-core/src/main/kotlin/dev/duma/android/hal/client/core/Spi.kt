package dev.duma.android.hal.client.core

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * One HAL session (one `openSession`). Implementations map wire failures to [HalException] subclasses
 * (see [HalErrors.fromWire]) and must make `execute`/`requestToken`/... cancellable: when the calling
 * coroutine is cancelled (the engine does that on timeout) they must tell the service to cancel the request.
 */
interface RemoteSession {
    /** Body JSON `{"token","permissions","expires_at"}`. */
    suspend fun requestToken(requestJson: String): String

    /** Body JSON `{"authenticated":true,"expires_at":...}`; throws [HalUnauthorizedException] for a bad token. */
    suspend fun authenticate(token: String): String
    suspend fun execute(method: String, paramsJson: String?): HalResult
    suspend fun subscribe(events: List<String>): String
    suspend fun unsubscribe(events: List<String>)

    /** Reasons (`token_revoked`, `token_expired`) for which the service invalidated this session's token. */
    val invalidations: Flow<String>
    fun close()
}

interface RemoteConnection {
    val state: StateFlow<ConnectionState>
    val events: Flow<HalEvent>

    /** A new object after every (re)connect, null while there is no session. */
    val sessions: StateFlow<RemoteSession?>

    /** Throws [HalException] subclasses. Idempotent while connected. */
    suspend fun connect(): RemoteSession

    /** Stops auto-reconnect until the next [connect]. */
    fun disconnect()
    fun dispose()
}

/** The in-process (embedded) side: private routes and the app's own copies of shared plugins. */
/**
 * Failures must be thrown as [HalException] (use [CommandFailedException] for plugin failures); the engine
 * wraps anything else into `CommandFailedException("internal_error")` so local and remote routes look alike.
 */
interface LocalPluginRuntime {
    val catalog: StateFlow<LocalCatalog>
    suspend fun execute(method: String, paramsJson: String?, providerId: String?): HalResult
    val events: Flow<HalEvent>

    /** Dispose the local instance when HAL chose another copy of the plugin. */
    fun releaseOwnership(pluginId: String)

    /**
     * [releaseOwnership], returning only once the local instance is disposed, i.e. the device is free (plan
     * section 8: the local copy yields before the other copy works). Default: [releaseOwnership] without waiting;
     * a runtime that can wait should override it.
     */
    suspend fun releaseOwnershipAndAwait(pluginId: String) {
        releaseOwnership(pluginId)
    }

    /**
     * [releaseOwnershipAndAwait] unless HAL holds a live REMOTE lease on [pluginId] (its entry's `remoteLeased`):
     * HAL activating this copy is fresher than any catalog this client has, so such a plugin must never be
     * released. A runtime should check the lease and mark the release under ONE lock, so a lease HAL takes
     * while another plugin's release is being awaited cannot be killed. Returns whether the release ran.
     *
     * The default reads the catalog entry and then releases, which is not atomic: it is only as good as the
     * catalog is fresh.
     */
    suspend fun releaseOwnershipUnlessRemoteLeased(pluginId: String): Boolean {
        if (catalog.value.plugins.firstOrNull { it.pluginId == pluginId }?.remoteLeased == true) return false
        releaseOwnershipAndAwait(pluginId)
        return true
    }

    /**
     * Called once by every [HalEngine] created with this runtime; closing the handle (on `HalEngine.close()`)
     * tells the runtime that client is gone. One per engine; the runtime may keep lazily-initialised plugins
     * alive while any client is attached.
     */
    fun attachClient(): AutoCloseable = AutoCloseable { }

    /**
     * The app event patterns whose *local* leg is active (internal `system.*` patterns excluded); sent whenever
     * the set changes and as the empty set on `HalEngine.close()`. The runtime should activate exactly the
     * plugins whose declared events match, instead of initialising everything when [events] is collected.
     */
    fun setEventInterest(patterns: Set<String>) {}
}

/** Discovery point for optional modules: the embedded host installs itself here. */
object HalRuntimeRegistry {
    @Volatile
    @JvmStatic
    var localRuntime: LocalPluginRuntime? = null
}
