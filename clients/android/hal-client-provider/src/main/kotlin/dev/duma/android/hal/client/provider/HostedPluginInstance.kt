package dev.duma.android.hal.client.provider

import android.util.Log
import dev.duma.android.hal.client.embedded.HostedPluginAccess
import dev.duma.android.hal.client.embedded.LeaseOwner
import dev.duma.android.hal.client.embedded.PluginLease
import dev.duma.android.hal.client.embedded.RemoteObserver
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginInstanceProvider
import dev.duma.android.hal.contract.RemotePluginContext
import dev.duma.android.hal.client.core.CommandFailedException
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.cancel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.ThreadFactory

/**
 * Hosted [PluginInstanceProvider]: the plugin instance belongs to the app's embedded host; HAL is just
 * one more lease holder (REMOTE) next to the app's own UI (LOCAL).
 *
 * Lifecycle, driven by `PluginServiceWrapper`:
 * - bind and every metadata getter use [plugin] only: no lease, no initialize. HAL's candidate registry
 *   binds, reads metadata and unbinds losing candidates, which must not start hardware.
 * - [initialize] (HAL chose this candidate), on HAL's binder thread: creates the attachment right away so
 *   a following `execute` can wait for it, then on the main thread takes a REMOTE lease - the host
 *   initializes the plugin only if neither the app nor anybody else already did - and registers a
 *   [RemoteObserver].
 * - Once the lease attempt is over, the attachment reports how it ended to HAL (`onInitialized`), exactly once
 *   and only while it is still current: success after lease and observer are in place, failure when the plugin
 *   cannot start (HAL then fails over to its next copy). "Not supported on this device" is not a failure but the
 *   no-hardware signal (`setPluginAvailable(false)` alone); on a failure the report goes first and the
 *   availability signal second, so a HAL that predates the report still gets what it always got.
 * - `execute` on a lease that died (`releaseOwnership` followed by a reclaim) re-acquires a REMOTE lease:
 *   HAL calling this copy means HAL chose it.
 * - [handOver] (HAL switches to another copy and asks this one to let go first): detaches HAL and awaits the
 *   host disposing the plugin, dropping the app's own LOCAL lease too.
 * - [release] (HAL unbound or died) and [close] (service destroyed): unregister the observer and release
 *   the REMOTE lease. The host disposes the plugin only if that was the last lease.
 *
 * Threading: the host calls observers while holding its publish lock, so they must not block. Events and
 * availability changes are therefore handed to a single-thread executor (keeps their order) which does
 * the Binder calls into HAL.
 */
class HostedPluginInstance(
    private val access: HostedPluginAccess,
    private val pluginId: String,
) : PluginInstanceProvider {

    override val plugin: HalPlugin =
        access.plugin(pluginId) ?: throw IllegalArgumentException("'$pluginId' is not a SHARED embedded plugin")

    private val lock = Any()
    private var events: HalPluginEventCallback? = null
    private var attachment: Attachment? = null
    private var closed = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val dispatcher by lazy {
        Executors.newSingleThreadExecutor(ThreadFactory { r -> Thread(r, "hal-provider-$pluginId").apply { isDaemon = true } })
    }

    /** One initialize generation: its lease, observer and a flag that silences late callbacks. */
    private inner class Attachment(val remoteContext: PluginContext) {
        @Volatile var active = true

        /** Completed on the main thread once the lease attempt is over (successful or not). */
        val ready = CompletableDeferred<Unit>()
        val lease = AtomicReference<PluginLease?>()
        val reacquireLock = Mutex()
        var registration: AutoCloseable? = null

        /** The attachment this one replaces; its lease is released only after this one's is taken. */
        var superseded: Attachment? = null

        val observer = object : RemoteObserver {
            override fun onEvent(eventName: String, jsonData: String) =
                dispatch { events?.onEvent(eventName, jsonData) }

            override fun onError(deviceType: String, code: Int, message: String) =
                dispatch { events?.onError(deviceType, code, message) }

            override fun onAvailabilityChanged(available: Boolean) =
                dispatch { remoteContext.setPluginAvailable(available) }
        }

        /**
         * Reports how this attachment's initialize ended, on the dispatcher thread and only while the
         * attachment is still current: a superseded or detached one stays silent. Never called while
         * holding [lock] or the host's publish lock (it is a Binder call into HAL).
         */
        fun reportInitialized(success: Boolean, error: String?) {
            dispatch { (remoteContext as? RemotePluginContext)?.reportInitialized(success, error) }
        }

        private fun dispatch(block: () -> Unit) {
            if (!active) return
            try {
                dispatcher.execute {
                    if (!active) return@execute
                    try {
                        block()
                    } catch (e: Exception) {
                        Log.w(TAG, "Forwarding to HAL failed for $pluginId: ${e.message}")
                    }
                }
            } catch (_: java.util.concurrent.RejectedExecutionException) {
                // closed
            }
        }
    }

    override fun open(events: HalPluginEventCallback) {
        synchronized(lock) { this.events = events }
    }

    /** Binder thread: only creates the attachment; the lease is taken on the main thread. */
    override fun initialize(remoteContext: PluginContext) {
        val next: Attachment
        val previous: Attachment?
        synchronized(lock) {
            if (closed) return
            previous = attachment
            next = Attachment(remoteContext)
            attachment = next
        }
        // Silence the old attachment now, but keep its lease until the new one holds one: releasing first
        // could take the lease count to zero and make the host dispose and re-initialize the plugin.
        previous?.active = false
        next.superseded = previous
        mainHandler.post { startOnMain(next) }
    }

    private fun startOnMain(next: Attachment) {
        try {
            takeLease(next)
        } finally {
            // A skipped attachment (already replaced by a newer initialize) keeps its predecessor: the
            // newer one detaches the whole chain only after it holds a lease itself.
            if (next.active) {
                val old = synchronized(lock) { next.superseded.also { next.superseded = null } }
                old?.let { detach(it) }
            }
        }
    }

    private fun takeLease(next: Attachment) {
        if (!next.active) {
            next.ready.complete(Unit)
            return
        }
        val lease = try {
            access.acquireOnMainThread(pluginId, LeaseOwner.REMOTE)
        } catch (e: Exception) {
            // Not retried by execute. What HAL is told depends on why (plan 5.5): a plugin that cannot start
            // is an initialization failure (HAL fails over to the next copy), while "not supported on this
            // device" is the no-hardware case that only makes the logical plugin unavailable.
            Log.e(TAG, "HAL could not lease '$pluginId': ${e.message}")
            next.ready.complete(Unit)
            if (!(e is CommandFailedException && e.code == CODE_UNAVAILABLE)) {
                // The failure report goes first and the availability signal second, in order on the single
                // dispatcher: a HAL that knows onInitialized fails over and ignores the second call, an older
                // one ignores the unknown transaction and still gets today's setPluginAvailable(false).
                next.reportInitialized(false, e.message ?: e.javaClass.simpleName)
            }
            dispatchUnavailable(next)
            return
        }
        next.lease.set(lease)
        val registration = access.addRemoteObserver(pluginId, next.observer)
        val stale = synchronized(lock) {
            if (attachment === next && !closed) { next.registration = registration; false } else true
        }
        if (stale) {
            registration.close()
            next.lease.getAndSet(null)?.release()
        }
        next.ready.complete(Unit)
        if (!stale) next.reportInitialized(true, null)
    }

    private fun dispatchUnavailable(attachment: Attachment) {
        try {
            dispatcher.execute { runCatching { attachment.remoteContext.setPluginAvailable(false) } }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
        }
    }

    override suspend fun execute(method: String, params: String): CommandResult {
        val current = synchronized(lock) { attachment }
            ?: return CommandResult.unavailable("Plugin '$pluginId' was not initialized by HAL")
        // The main-thread step of initialize may still be queued behind the binder call that requested it.
        withTimeoutOrNull(LEASE_WAIT_MS) { current.ready.await() }
            ?: return CommandResult.unavailable("Plugin '$pluginId' is not available in the provider app")
        var lease = current.lease.get()
            ?: return CommandResult.unavailable("Plugin '$pluginId' could not be started in the provider app")
        if (!lease.isActive && current.active) {
            lease = reacquire(current)
                ?: return CommandResult.unavailable("Plugin '$pluginId' is not available in the provider app")
        }
        return lease.execute(method, params)
    }

    /**
     * The lease died (ownership was released and later reclaimed). HAL executing on this copy means HAL
     * chose it, so take a fresh REMOTE lease; this also clears the host's release flag. The work runs in
     * its own scope so a timeout of the caller cannot orphan a lease the host already handed out.
     */
    private suspend fun reacquire(a: Attachment): PluginLease? {
        val job = scope.async {
            a.reacquireLock.withLock {
                a.lease.get()?.takeIf { it.isActive }?.let { return@withLock it }
                val fresh = try {
                    access.acquire(pluginId, LeaseOwner.REMOTE)
                } catch (e: Exception) {
                    Log.w(TAG, "Could not re-acquire '$pluginId' for HAL: ${e.message}")
                    return@withLock null
                }
                if (!a.active) {
                    fresh.release()
                    return@withLock null
                }
                a.lease.getAndSet(fresh)?.release()
                // detach may have run between the check and the set
                if (!a.active) a.lease.getAndSet(null)?.release()
                fresh.takeIf { a.active }
            }
        }
        return withTimeoutOrNull(LEASE_WAIT_MS) { job.await() }
    }

    override fun onSettingChanged(key: String, value: Boolean) {
        // The host persists it (so it does not revert) and notifies the plugin on the main thread if it runs.
        try {
            access.setBooleanSetting(pluginId, key, value)
        } catch (e: Exception) {
            Log.w(TAG, "setBooleanSetting($key) failed for $pluginId: ${e.message}")
        }
    }

    override fun release() {
        val old = synchronized(lock) { attachment.also { attachment = null } }
        old?.let { detach(it) }
    }

    /**
     * HAL is switching to another copy. Detaches HAL's attachment and waits until the host disposed the
     * plugin, which drops the app's own LOCAL lease too: two copies must never hold the device. Runs on a
     * Binder thread. Best effort for the app's own use: its next router-driven local execute may reclaim
     * the plugin while its catalog is still stale; such a reclaim ends the wait early (the host completes the
     * waiters of a release it no longer carries out), so the hand-over returns instead of timing out. A hand-over
     * that times out reports false; the host
     * keeps releasing in the background.
     */
    override fun handOver(timeoutMs: Long): Boolean {
        val old = synchronized(lock) { attachment.also { attachment = null } }
        old?.let { detach(it) }
        val release = scope.async { access.releaseOwnershipAndAwait(pluginId) }
        return try {
            runBlocking { withTimeoutOrNull(timeoutMs) { release.await() } != null }
        } catch (e: Exception) {
            Log.w(TAG, "Hand-over of '$pluginId' failed: ${e.message}")
            false
        }
    }

    override fun close() {
        val old = synchronized(lock) {
            if (closed) return
            closed = true
            events = null
            attachment.also { attachment = null }
        }
        old?.let { detach(it) }
        mainHandler.removeCallbacksAndMessages(null)
        scope.cancel()
        if (!dispatcher.isShutdown) dispatcher.shutdown()
    }

    private fun detach(a: Attachment) {
        a.active = false
        val older = synchronized(lock) { a.superseded.also { a.superseded = null } }
        older?.let { detach(it) }
        val registration = synchronized(lock) { a.registration.also { a.registration = null } }
        runCatching { registration?.close() }
        a.lease.getAndSet(null)?.release()
        // Unblock waiters. A main-thread start still in flight sees the attachment is no longer current
        // and releases whatever lease it took.
        a.ready.complete(Unit)
    }

    private companion object {
        const val TAG = "HalProvider"
        const val LEASE_WAIT_MS = 10_000L
        const val CODE_UNAVAILABLE = "unavailable"
    }
}
