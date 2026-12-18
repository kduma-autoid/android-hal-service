package dev.duma.android.hal.client.embedded

import dev.duma.android.hal.contract.PermissionState
import dev.duma.android.hal.contract.UnavailableReason
import dev.duma.android.hal.contract.HalPlugin

/** Receives what a SHARED plugin does, so the provider component can forward it to HAL Service. */
interface RemoteObserver {
    /** An event the plugin emitted (via `PluginContext.emitEvent` or its event callback). */
    fun onEvent(eventName: String, jsonData: String)

    /** The plugin reported a device error through its event callback. */
    fun onError(deviceType: String, code: Int, message: String) {}

    /** `PluginContext.setPluginAvailable` was called (or the plugin was re-initialized, which resets it to true). */
    fun onAvailabilityChanged(available: Boolean) {}
}

/**
 * What the provider component (`hal-client-provider`) needs to serve a SHARED plugin to HAL from the very
 * instance the app uses locally. Typical use in a bound service:
 *
 * ```
 * val access = HalEmbeddedPlugins.hostedAccess ?: return null
 * val plugin = access.plugin(pluginId) ?: return null          // metadata getters, no init needed
 * // HAL calls initialize(...) on the binder:
 * val lease = access.acquireOnMainThread(pluginId, LeaseOwner.REMOTE)
 * val reg = access.addRemoteObserver(pluginId, observer)       // events + availability -> HAL callbacks
 * // HAL executes:  lease.execute(method, params)
 * // service onDestroy / HAL disconnects:  reg.close(); lease.release()
 * ```
 */
interface HostedPluginAccess {
    /** Install before taking the lease: USB detection can run synchronously inside initialize. */
    fun observePermissions(pluginId: String, observer: PermissionObserver): AutoCloseable = AutoCloseable {}


    /** Ids of the plugins registered as [PluginExposure.SHARED] (and usable on this device). */
    val sharedPluginIds: Set<String>

    /**
     * The shared instance of a SHARED plugin, for read-only metadata (descriptor, settings, build info,
     * keyboard rules). Do not call `initialize`/`dispose`/`setEventCallback` on it: the host owns those.
     */
    fun plugin(pluginId: String): HalPlugin?

    /** Current `setPluginAvailable` state of the plugin (true by default). */
    fun isAvailable(pluginId: String): Boolean

    /**
     * Takes a lease, initializing the plugin on the main thread if it is the first one. Taking a
     * [LeaseOwner.REMOTE] lease means HAL chose this copy, so it also clears a previous `releaseOwnership`.
     * Throws [dev.duma.android.hal.client.core.CommandFailedException] when the plugin is unknown,
     * unsupported or its initialize failed.
     */
    suspend fun acquire(pluginId: String, owner: LeaseOwner): PluginLease

    /** Same as [acquire] for a caller already on the main thread (e.g. `Service.onBind`); throws otherwise. */
    fun acquireOnMainThread(pluginId: String, owner: LeaseOwner): PluginLease

    /**
     * Registers [observer] for events/errors/availability of [pluginId]. If the plugin is currently
     * unavailable the observer is told immediately. Close the result to unregister.
     */
    fun addRemoteObserver(pluginId: String, observer: RemoteObserver): AutoCloseable

    /**
     * HAL changed a user setting of [pluginId]: persists it in the host's store (the one
     * `PluginContext.getBooleanSetting` reads, so it does not revert) and, if the plugin is running,
     * notifies it on the main thread. With no running instance (e.g. during inspection) it only persists.
     */
    fun setBooleanSetting(pluginId: String, key: String, value: Boolean)

    /**
     * HAL is handing this plugin over to another copy (`IHardwarePlugin.releaseForHandover`): kills every
     * lease on it, REMOTE and the app's own LOCAL ones, and returns once the instance is disposed, so the
     * device is free before the other copy initializes (two copies must never hold it). Executions still
     * running drain first. PRIVATE plugins have nothing to release.
     *
     * Best effort for the app's own use: the app's next router-driven local `execute` reclaims the plugin
     * while its catalog is still stale. A reclaim or teardown failure throws.
     */
    suspend fun releaseOwnershipAndAwait(pluginId: String) {
        throw dev.duma.android.hal.contract.HandoverException()
    }
}

/** An observer forwards requests to the HAL instance holding the remote lease. */
interface PermissionObserver {
    fun usb(deviceKey: String, state: PermissionState, attempt: String)
    fun availability(available: Boolean, reason: UnavailableReason, message: String?)
    suspend fun ensure(permission: String): PermissionState
}
