package dev.duma.android.hal.contract

import android.app.PendingIntent
import android.os.RemoteException
import android.util.Log
import dev.duma.android.hal.client.contract.HalPayload
import dev.duma.android.hal.client.contract.HalProtocol
import dev.duma.android.hal.client.contract.HalResponse
import dev.duma.android.hal.client.contract.PayloadTooLargeException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Adapter wrapping IHardwarePlugin (Binder, out-of-process) into the HalPlugin interface (in-process).
 * Used by hal-service to communicate with plugins running in separate processes
 * (e.g. plugin-sunmi-bundle APK). Moves execute() to Dispatchers.IO, parses PluginDescriptor from JSON.
 */
class AidlPluginAdapter(
    private val binder: IHardwarePlugin
) : HalPlugin, ConfirmedRelease {

    internal companion object {
        private const val TAG = "AidlPluginAdapter"

        /**
         * A bundle may be built against a newer contract than this core: fields it adds (e.g. a
         * descriptor `description`) must not make decoding fail and take the bundle down.
         */
        internal val json = Json { ignoreUnknownKeys = true }

        /** Decodes the bundle's keyboard filter rules; missing or malformed input means none. */
        fun decodeKeyboardFilterRules(json: String?): List<KeyboardFilterRule> {
            if (json.isNullOrBlank()) return emptyList()
            return try {
                this.json.decodeFromString<List<KeyboardFilterRule>>(json)
            } catch (e: Exception) {
                Log.w(TAG, "Malformed keyboard filter rule list: ${e.message}")
                emptyList()
            }
        }
    }

    /**
     * The remote callback is retained by the other process. Keep the exact Binder object so it can
     * be unregistered, and gate delivery as well: unregister is asynchronous from the point of view
     * of an already-running Binder transaction.
     */
    private class EventCallbackRegistration(
        private val callback: HalPluginEventCallback
    ) {
        val active = AtomicBoolean(true)
        val binderCallback = object : IPluginEventCallback.Stub() {
            override fun onEvent(eventName: String, jsonData: String) {
                if (active.get()) callback.onEvent(eventName, jsonData)
            }

            override fun onError(deviceType: String, code: Int, message: String) {
                if (active.get()) callback.onError(deviceType, code, message)
            }
        }
    }

    private val callbackLock = Any()
    private var callbackGeneration = 0L
    private var eventCallbackRegistration: EventCallbackRegistration? = null

    override val pluginId: String
        get() = binder.pluginId

    override val version: Int
        get() = binder.version

    override fun isSupported(): Boolean = binder.isSupported

    override fun getCapabilities(): List<String> = binder.capabilities

    override fun getDescriptor(): PluginDescriptor {
        val json = binder.descriptorJson
        return AidlPluginAdapter.json.decodeFromString(json)
    }

    /**
     * A bundle built before this transaction existed does not handle it: depending on the AIDL
     * generator the call returns no reply (read as `null`) or throws. Either way it simply has no
     * keyboard filter rules, and must not fail registration.
     */
    override fun getKeyboardFilterRules(): List<KeyboardFilterRule> {
        val json = try {
            binder.keyboardFilterRulesJson
        } catch (e: Exception) {
            Log.w(TAG, "getKeyboardFilterRulesJson() unavailable: ${e.message}")
            return emptyList()
        }
        return decodeKeyboardFilterRules(json)
    }

    /**
     * Build info reported by the bundle, cached (it never changes while connected). A bundle built
     * before `getMetadataJson` existed returns null (no reply) or throws; both mean "no build info"
     * and the host falls back to [version].
     */
    override val buildInfo: PluginBuildInfo? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        try {
            PluginMetadata.fromJson(binder.metadataJson)?.build
        } catch (e: Exception) {
            Log.w(TAG, "getMetadataJson() unavailable: ${e.message}")
            null
        }
    }

    @Volatile private var cachedContractVersion: Int? = null

    /**
     * AIDL contract version of the bundle ([PluginContract.CONTRACT_VERSION] for current ones). Only an
     * answer is cached: a bundle without the transaction answers 0 (no reply reads as 0) and stays 0. A
     * failure (transient `RemoteException`, or an old Binder implementation that throws) returns 0 for
     * that call only and is retried next time, so a hiccup cannot pin a v3 bundle to the legacy
     * `execute` (and its 1 MiB transaction limit) for the adapter's lifetime.
     */
    val contractVersion: Int
        get() {
            cachedContractVersion?.let { return it }
            return try {
                binder.contractVersion.also { cachedContractVersion = it }
            } catch (e: Exception) {
                Log.w(TAG, "getContractVersion() unavailable: ${e.message}")
                0
            }
        }

    @Volatile private var permissionHost: PermissionHost? = null

    /** Never cache a controller across a hand-over: it belongs to one activation. */
    private fun <T> withPermissions(fallback: T, action: (IPermissionController) -> T): T = try {
        if (contractVersion >= 4) binder.permissionController?.let(action) ?: fallback else fallback
    } catch (_: Exception) {
        fallback
    }

    override fun getPermissionRequirements(): List<PermissionRequirement> = withPermissions(emptyList()) {
        json.decodeFromString<List<PermissionRequirement>>(it.requirementsJson)
    }

    override fun requestUsbPermission(deviceKey: String, attempt: String): Boolean =
        withPermissions(false) { it.requestUsbPermission(deviceKey, attempt) }

    override fun refreshUsbPermission(deviceKey: String) {
        withPermissions(Unit) { it.refreshUsbPermission(deviceKey) }
    }

    fun preparePermission(permission: String, attempt: String): PendingIntent? =
        withPermissions<PendingIntent?>(null) { it.preparePermission(permission, attempt) }

    fun specialPermissionState(permission: String): PermissionState = withPermissions(PermissionState.Unknown) {
        PermissionState.fromWire(it.specialPermissionState(permission))
    }

    override fun initialize(pluginContext: PluginContext) {
        permissionHost?.close()
        val host = PermissionHost(pluginContext)
        permissionHost = host
        val pluginContextBinder = object : IPluginContext.Stub() {
            override fun getPermissionHost(): IPermissionHost = host

            override fun execute(method: String, jsonParams: String): CommandResult {
                return runBlocking(Dispatchers.IO) {
                    pluginContext.execute(method, jsonParams)
                }
            }

            override fun getAvailableCapabilities(): List<String> {
                return pluginContext.getAvailableCapabilities()
            }

            override fun hasCapability(capability: String): Boolean {
                return pluginContext.hasCapability(capability)
            }

            override fun setPluginAvailable(available: Boolean) {
                pluginContext.setPluginAvailable(available)
            }

            override fun onInitialized(success: Boolean, error: String?) {
                val observer = pluginContext as? InitializationObserver ?: return
                try {
                    observer.onInitializationResult(success, error)
                } catch (e: Exception) {
                    Log.w(TAG, "Initialization report ignored: ${e.message}")
                }
            }

            override fun getSetting(key: String): String? {
                // Both lookups miss only when the user never changed the setting.
                val a = pluginContext.getBooleanSetting(key, default = true)
                val b = pluginContext.getBooleanSetting(key, default = false)
                return if (a == b) a.toString() else null
            }
        }
        binder.initialize(pluginContextBinder)
    }

    /** Settings of the remote plugin; empty for bundles built before settings existed. */
    override fun getSettings(): List<PluginSetting> = try {
        binder.settingsJson?.takeIf { it.isNotBlank() }?.let { json.decodeFromString<List<PluginSetting>>(it) }
            ?: emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    override fun onSettingChanged(key: String, value: Boolean) {
        try {
            binder.onSettingChanged(key, value)
        } catch (_: Exception) {
            // Remote plugin gone or too old to know settings.
        }
    }

    /**
     * Contract 3+ bundles are called through `executePayload` always, not only for large params: the
     * size of the RESULT is not known in advance, and a result above ~1 MiB would otherwise fail the
     * whole transaction. The cost for small calls is one inline [HalPayload] and one [HalResponse]
     * (a few extra ints in the parcel). Older bundles keep `execute(String, String)`.
     */
    override suspend fun execute(method: String, params: String): CommandResult {
        return withContext(Dispatchers.IO) {
            if (contractVersion >= 3) executePayload(method, params) else binder.execute(method, params)
        }
    }

    private fun executePayload(method: String, params: String): CommandResult {
        val payload = try {
            HalPayload.of(params)
        } catch (e: IOException) {
            return CommandResult.internalError("Cannot send params to '$method': ${e.message}")
        }
        // The sender closes its copy of a streamed payload after the call: deterministic FD lifetime.
        val response = payload.use { binder.executePayload(method, it) }
            ?: return CommandResult.internalError("Plugin returned no response for '$method'")
        return response.use { toCommandResult(it) }
    }

    private fun toCommandResult(response: HalResponse): CommandResult {
        if (!response.ok) {
            val type = response.errorType?.let { name -> CommandResult.ErrorType.entries.firstOrNull { it.name == name } }
                ?: CommandResult.ErrorType.INTERNAL
            return CommandResult.Failure(response.errorCode ?: "internal_error", response.errorMessage ?: "", type)
        }
        val body = try {
            response.result?.readUtf8()
        } catch (e: PayloadTooLargeException) {
            return CommandResult.Failure(HalProtocol.ERROR_PAYLOAD_TOO_LARGE, e.message ?: "Result too large", CommandResult.ErrorType.INTERNAL)
        } catch (e: IOException) {
            return CommandResult.internalError("Cannot read result: ${e.message}")
        }
        return CommandResult.Success(body, response.provider)
    }

    override fun setEventCallback(callback: HalPluginEventCallback?) {
        val next = callback?.let(::EventCallbackRegistration)
        val generation: Long
        val old: EventCallbackRegistration?
        synchronized(callbackLock) {
            generation = ++callbackGeneration
            old = eventCallbackRegistration
            old?.active?.set(false)
            eventCallbackRegistration = next
        }
        if (old != null) safeUnregister(old)

        if (next == null) return

        // Binder calls intentionally happen outside the atomic state transition. A Binder endpoint
        // can re-enter the host, and a slow unregister/register must not serialize or deadlock a
        // concurrent clear. The active bit and generation check make a late transaction harmless.
        if (!isCurrentCallback(next, generation)) {
            next.active.set(false)
            safeUnregister(next)
            return
        }
        try {
            binder.registerEventCallback(next.binderCallback)
        } catch (_: RemoteException) {
            clearFailedCallback(next, generation)
            safeUnregister(next)
        } catch (_: RuntimeException) {
            clearFailedCallback(next, generation)
            safeUnregister(next)
        }

        // A newer setEventCallback may have won while registerEventCallback was in flight. Remove
        // this losing registration from the remote side; its callback gate was already closed.
        if (!isCurrentCallback(next, generation)) {
            next.active.set(false)
            synchronized(callbackLock) {
                if (eventCallbackRegistration === next) eventCallbackRegistration = null
            }
            safeUnregister(next)
        }
    }

    private fun isCurrentCallback(registration: EventCallbackRegistration, generation: Long): Boolean =
        synchronized(callbackLock) {
            eventCallbackRegistration === registration && callbackGeneration == generation
        }

    private fun clearFailedCallback(registration: EventCallbackRegistration, generation: Long) {
        synchronized(callbackLock) {
            registration.active.set(false)
            if (eventCallbackRegistration === registration && callbackGeneration == generation) {
                eventCallbackRegistration = null
            }
        }
    }

    private fun safeUnregister(registration: EventCallbackRegistration) {
        try {
            binder.unregisterEventCallback(registration.binderCallback)
        } catch (_: RemoteException) {
            // The remote service is already gone.
        } catch (_: RuntimeException) {
            // Keep clear/dispose safe for old Binder implementations as well.
        }
    }

    /**
     * Contract 3+ providers confirm the release; an older one is not asked (it has no such transaction, and
     * asking could only be misread), so the caller falls back to unbinding it first. A dead Binder confirms that the provider process is gone.
     */
    override fun releaseForHandover(timeoutMs: Long): HandoverResult {
        if (contractVersion < 3) return HandoverResult.UNSUPPORTED
        return try {
            when (binder.releaseForHandover(timeoutMs)) {
                HandoverCode.RELEASED -> HandoverResult.RELEASED
                HandoverCode.TIMED_OUT -> HandoverResult.TIMED_OUT
                HandoverCode.FAILED -> HandoverResult.FAILED
                HandoverCode.RECLAIMED -> HandoverResult.RECLAIMED
                else -> HandoverResult.UNSUPPORTED
            }
        } catch (e: android.os.DeadObjectException) {
            HandoverResult.GONE
        } catch (e: RemoteException) {
            HandoverResult.FAILED
        } catch (e: RuntimeException) {
            Log.w(TAG, "releaseForHandover() failed: ${e.message}")
            HandoverResult.FAILED
        }
    }

    override fun dispose() {
        permissionHost?.close()
        permissionHost = null
        // HalPlugin.dispose is also used when a remote process disconnects. Do not leave the
        // callback object retained by a still-running/late Binder endpoint.
        setEventCallback(null)
    }
}
