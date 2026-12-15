package dev.duma.android.hal.client.embedded

import dev.duma.android.hal.contract.CommandResult
import java.util.concurrent.atomic.AtomicBoolean

/** Who holds a lease: a client of this app, or HAL Service through the provider component. */
enum class LeaseOwner { LOCAL, REMOTE }

/** Why a lease exists. CLIENT/EVENTS/DEPENDENCY are taken by the host itself and report [LeaseOwner.LOCAL]. */
internal enum class LeaseKind { LOCAL, REMOTE, CLIENT, EVENTS, DEPENDENCY }

/**
 * A claim on one initialize generation of an embedded plugin. The host initializes the plugin when the first
 * lease (of either owner) is taken and disposes it when the last one is released, so a local client going
 * away never disposes a plugin HAL still uses, and the other way round. [release] is idempotent and may be
 * called from any thread; disposal itself always runs on the main thread.
 *
 * A lease is bound to the generation that was live when it was taken: if that instance is force-disposed
 * (`releaseOwnership`) the lease is dead for good ([isActive] false, [execute] fails) even if the plugin is
 * later re-initialized; take a new lease then.
 */
class PluginLease internal constructor(
    private val host: EmbeddedPluginHost,
    internal val entry: HostedEntry,
    internal val kind: LeaseKind,
) : AutoCloseable {
    private val released = AtomicBoolean(false)

    /** Set by the host when the generation is force-disposed, or a dependency's owner is disposed. */
    @Volatile internal var killed = false

    /** The generation this lease belongs to; 0 only while the lease is being acquired. */
    @Volatile internal var generation = 0L

    val owner: LeaseOwner get() = if (kind == LeaseKind.REMOTE) LeaseOwner.REMOTE else LeaseOwner.LOCAL

    val pluginId: String get() = entry.pluginId

    /** False once released or killed, or when the instance of its generation is gone. */
    val isActive: Boolean get() = !released.get() && !killed && entry.activeGeneration == generation

    /** True while the plugin is initialized in the generation of this lease. */
    val isInstanceActive: Boolean get() = entry.activeGeneration == generation && generation != 0L

    internal val isReleased: Boolean get() = released.get()

    /**
     * Runs [method] directly on the shared instance, bypassing local routing and the descriptor guard (the
     * caller - HAL's registry - already did both). Failures come back as [CommandResult.Failure]; a dead lease
     * gives `unavailable`. Delegated calls the plugin makes while running are loop-protected.
     */
    suspend fun execute(method: String, params: String): CommandResult {
        if (!isActive) return CommandResult.unavailable("Lease on '$pluginId' is no longer active")
        return host.executeOnLease(this, method, params)
    }

    fun release() {
        if (released.compareAndSet(false, true)) host.onLeaseReleased(this)
    }

    override fun close() = release()
}
