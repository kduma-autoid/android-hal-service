package dev.duma.android.hal.client.routing

import dev.duma.android.hal.client.core.AuthState
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.HalEngine
import dev.duma.android.hal.client.core.LocalCatalog
import dev.duma.android.hal.client.core.LocalPluginRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Hands driver ownership back when HAL picks another copy of a plugin this app also embeds as SHARED
 * (plan section 8, "Lokalna optymalizacja wykonania"): whenever HAL's catalog is authoritative (connected,
 * authenticated, parsable) every local SHARED plugin for which HAL reports an active implementation that is
 * *not* this app's own component gets [LocalPluginRuntime.releaseOwnership], so the local instance lets go of
 * the hardware before/while the chosen remote copy works.
 *
 * Triggers: every remote catalog update, connection or authorization change, and every local catalog change
 * (a plugin that reclaimed ownership by a local call is released again; a plugin on which HAL holds a REMOTE
 * lease is never released, because HAL's activation of this copy is the authority and is fresher than the
 * remote catalog this class sees, which still names the previous implementation until
 * `system.plugins.changed` arrives). The runtime's `ownershipReleased`
 * flag makes this converge: plugins already released are not asked again. A plugin HAL does not list at all
 * is left alone (no other copy runs, nothing to hand over).
 *
 * Residual window (cannot be closed from the client side): HAL announces an implementation change
 * (`system.plugins.changed`), the engine re-fetches `system.describe`, the new catalog reaches this
 * coordinator, and only then the release happens. Between HAL starting the other copy and the release the
 * local instance may still hold the hardware, and a local call routed from the stale catalog can still start
 * in that interval (calls already running when the release arrives are not interrupted by this class; the
 * runtime decides). Offline -> online transitions have the same window: the first catalog arrives after the
 * connection is already CONNECTED. Nothing is released while this client has no engine, or while it is not
 * authorized (HAL's choice is unknown then, local plugins stay standalone).
 */
class OwnershipCoordinator(
    private val remoteCatalogJson: StateFlow<String?>,
    private val connectionState: StateFlow<ConnectionState>,
    private val authState: StateFlow<AuthState>,
    private val localRuntime: LocalPluginRuntime,
) {
    constructor(engine: HalEngine, localRuntime: LocalPluginRuntime) :
        this(engine.remoteCatalogJson, engine.connectionState, engine.authState, localRuntime)

    /** Starts observing in [scope]; cancel the returned job (or the scope) to stop. */
    fun start(scope: CoroutineScope): Job = scope.launch {
        combine(remoteCatalogJson, connectionState, authState, localRuntime.catalog) { json, conn, auth, local ->
            if (conn == ConnectionState.CONNECTED && auth == AuthState.AUTHENTICATED) pluginsToRelease(json, local) else emptyList()
        }.collect { ids ->
            // Sequential and awaited: the next plugin is released only after this one let go of the device. The
            // REMOTE-lease rule is applied again by the runtime at the moment of the release (atomically), because
            // HAL may take a lease on a later plugin while an earlier release is still being awaited.
            for (id in ids) {
                try {
                    localRuntime.releaseOwnershipUnlessRemoteLeased(id)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // One misbehaving plugin must not stop the coordination of the others.
                }
            }
        }
    }

    companion object {
        /** Pure core: local SHARED plugins not yet released whose HAL active implementation is not ours. */
        @JvmStatic
        fun pluginsToRelease(remoteCatalogJson: String?, local: LocalCatalog?): List<String> {
            val remote = RemoteCatalog.parse(remoteCatalogJson) ?: return emptyList()
            val ctx = RoutingContext(remote, LocalIndex(local))
            return ctx.local.plugins.filter { shouldRelease(ctx, it) }.map { it.pluginId }
        }

        /** The release predicate: a SHARED local plugin, not released yet, no REMOTE lease, HAL lists it and runs another copy. */
        internal fun shouldRelease(ctx: RoutingContext, plugin: LocalPlugin): Boolean =
            shouldYield(ctx, plugin) && !plugin.entry.ownershipReleased

        /**
         * [shouldRelease] without the "not released yet" condition, for the gate before a remote command. The
         * catalog flags a plugin released as soon as the release starts, i.e. before its instance is disposed (an
         * execution may still be draining), and it has no field for "still active". The gate therefore has to ask
         * again: the host's release is idempotent, returns at once when the copy is gone, and otherwise waits for
         * the dispose that is already under way.
         */
        internal fun shouldYield(ctx: RoutingContext, plugin: LocalPlugin): Boolean =
            plugin.shared && !plugin.entry.remoteLeased &&
                ctx.remote?.plugin(plugin.pluginId) != null && ctx.ours(plugin.pluginId) == null
    }
}
