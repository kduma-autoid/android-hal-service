package dev.duma.android.hal.contract

import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Where a [PluginServiceWrapper] gets its plugin instance from. It separates "expose a plugin over
 * AIDL" (the wrapper: Binder, callback list, payload handling) from "who owns the instance":
 *
 * - [OwnedPluginInstance] (what `PluginServiceWrapper(plugin)` uses): the wrapper initializes and
 *   disposes the plugin itself - the behaviour of every standalone bundle.
 * - hosted (`hal-client-provider`): the instance belongs to the app's embedded plugin host and is
 *   shared with the app's own UI; HAL only holds a REMOTE lease on it.
 *
 * Contract for implementations:
 * - [plugin] is used for metadata/descriptor/settings getters. HAL inspects candidates by binding
 *   and reading those WITHOUT calling `initialize`, so reading [plugin] must never initialize it or
 *   take a lease.
 * - All methods may be called from Binder threads, including [initialize], which must return quickly:
 *   do main-thread work asynchronously (a hosted provider creates its attachment synchronously so a
 *   following [execute] can wait for it).
 */
interface PluginInstanceProvider {
    /** The instance for read-only metadata access. Never initialize/dispose it through this reference. */
    val plugin: HalPlugin

    /**
     * Called once when the wrapper is created, before any [initialize]. [events] forwards plugin events
     * and errors to HAL's callbacks. Hosted providers only remember it; they attach when HAL initializes.
     */
    fun open(events: HalPluginEventCallback)

    /**
     * HAL called `initialize(IPluginContext)`; [remoteContext] talks back to HAL. Owned: initializes the
     * plugin with it. Hosted: takes a REMOTE lease (initializing the plugin only if nobody else did),
     * starts forwarding events and forwards availability changes to [remoteContext]. Calling it again
     * replaces the previous attachment.
     */
    fun initialize(remoteContext: PluginContext)

    /** Runs [method] on the plugin. Failures are reported as [CommandResult.Failure], not thrown. */
    suspend fun execute(method: String, params: String): CommandResult

    /** HAL changed a plugin setting. */
    fun onSettingChanged(key: String, value: Boolean)

    /**
     * HAL went away (unbind, binder death) but the wrapper may be bound again. Hosted: drop the REMOTE
     * lease and observer - nothing else. Owned: nothing (a bundle is disposed only with its Service).
     */
    fun release()

    /**
     * HAL is switching to another copy and asks this one to let go of the device before the next copy
     * initializes (plan 5.4/8; `IHardwarePlugin.releaseForHandover`). Returns true once released, false when
     * [timeoutMs] ran out first. Called on a Binder thread and expected to block until done. Must leave the
     * provider usable: HAL may initialize it again later (a handover that was aborted, or this copy winning
     * again), which re-initializes the plugin.
     *
     * Default true: a provider with nothing to release. Owned: disposes the plugin. Hosted: drops HAL's
     * attachment and the app's own local use too, because two copies must never hold the same device.
     */
    fun handOver(timeoutMs: Long): Boolean = true

    /** The wrapper is disposed for good: release everything this provider holds. */
    fun close()
}

/**
 * Today's standalone semantics: the wrapper owns the plugin, initializes it on HAL's request and disposes it at the end.
 *
 * A confirmed hand-over ([handOver]) disposes the plugin before the wrapper ends, and HAL may initialize it
 * again afterwards. So [HalPlugin.dispose] of a plugin served this way must be idempotent and the plugin must
 * be re-initializable (built-in plugins already are: HAL re-initializes a reserved built-in after disposing it).
 * The wrapper never disposes twice: [close] skips the dispose a hand-over already did.
 */
internal class OwnedPluginInstance(override val plugin: HalPlugin) : PluginInstanceProvider {
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var closed = false
    private var events: HalPluginEventCallback? = null

    /** The plugin's event callback is attached (it is cleared again by a hand-over). Main thread. */
    @Volatile private var callbackAttached = false

    /** The plugin was not disposed since it last needed it: the next teardown must dispose it. */
    @Volatile private var needsDispose = true

    private companion object {
        const val TAG = "OwnedPluginInstance"
    }

    override fun open(events: HalPluginEventCallback) {
        this.events = events
        plugin.setEventCallback(events)
        callbackAttached = true
    }

    override fun initialize(remoteContext: PluginContext) {
        mainHandler.post {
            if (closed) return@post
            // After a hand-over the plugin was disposed and detached: attach and initialize it afresh.
            if (!callbackAttached) {
                plugin.setEventCallback(events)
                callbackAttached = true
            }
            needsDispose = true
            // A plugin that cannot start is reported to HAL (which then fails over to its next copy)
            // instead of crashing this bundle's main thread. Without a HAL that knows the report, HAL
            // sees what it always saw.
            val failure = try {
                plugin.initialize(remoteContext)
                null
            } catch (e: Throwable) {
                Log.e(TAG, "initialize() failed for ${plugin.pluginId}: ${e.message}", e)
                e.message ?: e.javaClass.simpleName
            }
            if (!closed) (remoteContext as? RemotePluginContext)?.reportInitialized(failure == null, failure)
        }
    }

    override suspend fun execute(method: String, params: String): CommandResult = plugin.execute(method, params)

    override fun onSettingChanged(key: String, value: Boolean) {
        mainHandler.post { plugin.onSettingChanged(key, value) }
    }

    override fun release() {}

    /**
     * Detaches the callback and disposes the plugin on the main thread, where it was initialized, and
     * waits for it. A plugin disposed already (a repeated hand-over) is left alone.
     */
    override fun handOver(timeoutMs: Long): Boolean {
        if (closed) return true
        if (Looper.myLooper() == Looper.getMainLooper()) {
            teardown()
            return true
        }
        val done = java.util.concurrent.CountDownLatch(1)
        if (!mainHandler.post { try { teardown() } finally { done.countDown() } }) return false
        return done.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    /** Main thread. */
    private fun teardown() {
        if (closed) return
        if (callbackAttached) {
            plugin.setEventCallback(null)
            callbackAttached = false
        }
        if (needsDispose) {
            needsDispose = false
            try {
                plugin.dispose()
            } catch (e: Throwable) {
                Log.w(TAG, "dispose() failed for ${plugin.pluginId}: ${e.message}")
            }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        mainHandler.removeCallbacksAndMessages(null)
        plugin.setEventCallback(null)
        callbackAttached = false
        if (needsDispose) {
            needsDispose = false
            plugin.dispose()
        }
    }
}
