package dev.duma.android.hal.contract

import android.content.Context
import android.os.Binder
import android.os.Handler
import android.os.Looper
import android.os.RemoteCallbackList
import android.util.Log
import dev.duma.android.hal.client.contract.HalPayload
import dev.duma.android.hal.client.contract.HalProtocol
import dev.duma.android.hal.client.contract.HalResponse
import dev.duma.android.hal.client.contract.PayloadTooLargeException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.IOException

/**
 * Wrapper exposing HalPlugin (in-process) as IHardwarePlugin.Stub (AIDL Binder).
 * Used by bundle APKs (e.g. plugin-sunmi-bundle) to expose plugins as an Android Service
 * with AIDL. Serializes PluginDescriptor to JSON, uses RemoteCallbackList
 * to manage event callbacks.
 *
 * Instance management is delegated to a [PluginInstanceProvider]: `PluginServiceWrapper(plugin)` keeps
 * the standalone behaviour (the wrapper initializes and disposes the plugin), while a provider app
 * passes a hosted provider that leases the plugin from its embedded host. Both constructors are
 * source- and binary-compatible with bundles built against earlier versions.
 */
class PluginServiceWrapper(
    private val instance: PluginInstanceProvider,
    private val applicationContext: Context? = null
) : IHardwarePlugin.Stub() {

    /** Standalone mode: this wrapper owns [plugin]. */
    constructor(plugin: HalPlugin, applicationContext: Context? = null) :
        this(OwnedPluginInstance(plugin), applicationContext)

    private val plugin: HalPlugin get() = instance.plugin

    /**
     * Optional caller check applied to every Binder transaction before the plugin is touched. A
     * standalone wrapper with application context also protects calls that can start permission
     * dialogs when this is null, leaving legacy metadata access unchanged. The provider SDK sets a
     * [PackageCallerPolicy] so hosted plugins only serve HAL Service. Set it right after construction,
     * before the binder is handed out.
     */
    @Volatile
    var callerPolicy: CallerPolicy? = null

    private val permissionPolicy by lazy { applicationContext?.let { PackageCallerPolicy(it) } }

    private fun enforceCaller(policy: CallerPolicy? = callerPolicy) {
        if (policy == null) return
        val uid = Binder.getCallingUid()
        if (!policy.isAllowed(uid)) {
            Log.w("PluginServiceWrapper", "Rejected call from uid $uid")
            throw SecurityException("Caller uid $uid is not allowed to use this plugin")
        }
    }

    // Guard the indirect routes too. A fake pre-v4 host must not trigger local permission
    // dialogs by initializing a device or invoking a feature such as the camera scanner.
    private fun enforcePermissionCaller() = enforceCaller(callerPolicy ?: permissionPolicy)

    @Volatile private var permissionController: PermissionController? = null

    // During inspection the host may read requirements, but cannot start any requests yet.
    private val inspectionController by lazy {
        applicationContext?.let { PermissionController(it, instance, ::enforcePermissionCaller) { false } }
    }

    override fun getPermissionController(): IPermissionController? {
        if (applicationContext == null || disposed) return null
        enforcePermissionCaller()
        return permissionController ?: inspectionController
    }

    private val callbackList = RemoteCallbackList<IPluginEventCallback>()
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var disposed = false

    init {
        instance.open(object : HalPluginEventCallback {
            override fun onEvent(eventName: String, jsonData: String) {
                broadcastEvent(eventName, jsonData)
            }

            override fun onError(deviceType: String, code: Int, message: String) {
                broadcastError(deviceType, code, message)
            }
        })
    }

    override fun getPluginId(): String {
        enforceCaller()
        return plugin.pluginId
    }

    override fun getVersion(): Int {
        enforceCaller()
        return plugin.version
    }

    override fun isSupported(): Boolean {
        enforceCaller()
        return plugin.isSupported()
    }

    override fun getCapabilities(): List<String> {
        enforceCaller()
        return plugin.getCapabilities()
    }

    override fun execute(method: String, jsonParams: String): CommandResult {
        enforcePermissionCaller()
        return runBlocking { instance.execute(method, jsonParams) }
    }

    /**
     * Contract 3: params arrive as a [HalPayload] (inline or a pipe), the result leaves as a
     * [HalResponse] that streams above 64 KiB. The incoming payload is always closed, also on failure,
     * so a rejected request cannot leak its descriptor.
     */
    override fun executePayload(method: String, params: HalPayload?): HalResponse {
        try {
            enforcePermissionCaller()
        } catch (e: SecurityException) {
            params?.close() // a rejected caller must not leave its descriptor open here
            throw e
        }
        val json = try {
            params.use { it?.readUtf8(MAX_PARAMS_BYTES, HalProtocol.DEFAULT_STREAM_TIMEOUT_MS) }
        } catch (e: PayloadTooLargeException) {
            return HalResponse.failure(HalProtocol.ERROR_PAYLOAD_TOO_LARGE, e.message ?: "Payload too large", CommandResult.ErrorType.BAD_REQUEST.name)
        } catch (e: Exception) {
            // IOException (truncated/timeout/bad UTF-8) or IllegalStateException (stream already consumed).
            return HalResponse.failure(HalProtocol.ERROR_PROTOCOL, "Cannot read params: ${e.message}", CommandResult.ErrorType.BAD_REQUEST.name)
        }
        return when (val result = runBlocking { instance.execute(method, json ?: "{}") }) {
            is CommandResult.Success -> try {
                HalResponse.success(result.body, result.provider)
            } catch (e: IOException) {
                HalResponse.failure("internal_error", "Cannot send result: ${e.message}", CommandResult.ErrorType.INTERNAL.name)
            }
            is CommandResult.Failure -> HalResponse.failure(result.code, result.message, result.type.name)
        }
    }

    override fun getDescriptorJson(): String {
        enforceCaller()
        return Json.encodeToString(plugin.getDescriptor())
    }

    override fun getSettingsJson(): String {
        enforceCaller()
        return Json.encodeToString(plugin.getSettings())
    }

    override fun onSettingChanged(key: String, value: Boolean) {
        enforcePermissionCaller()
        if (!disposed) instance.onSettingChanged(key, value)
    }

    override fun getKeyboardFilterRulesJson(): String {
        enforceCaller()
        // Explicit serializer: the `type` tag is written only when encoding as the sealed interface.
        return Json.encodeToString(ListSerializer(KeyboardFilterRule.serializer()), plugin.getKeyboardFilterRules())
    }

    override fun getMetadataJson(): String {
        enforceCaller()
        return PluginMetadata(plugin.pluginId, plugin.version, plugin.buildInfo).toJson()
    }

    override fun getContractVersion(): Int {
        enforceCaller()
        return PluginContract.CONTRACT_VERSION
    }

    /**
     * Contract 3: HAL is switching to another copy and wants this one to let go of the device first (plan
     * 5.4/8). Returns [HandoverCode.RELEASED] once the provider released it, [HandoverCode.TIMED_OUT] when
     * [timeoutMs] ran out first. Blocks the Binder thread for up to [timeoutMs]; HAL calls it off its main
     * thread. A failed or interrupted release is reported separately.
     */
    override fun releaseForHandover(timeoutMs: Long): Int {
        enforceCaller()
        return try {
            if (instance.handOver(timeoutMs.coerceAtLeast(0L))) {
                permissionController = null
                HandoverCode.RELEASED
            } else HandoverCode.TIMED_OUT
        } catch (e: HandoverException) {
            if (e.reclaimed) HandoverCode.RECLAIMED else HandoverCode.FAILED
        } catch (e: Exception) {
            HandoverCode.FAILED
        }
    }

    override fun registerEventCallback(callback: IPluginEventCallback) {
        enforceCaller()
        if (!disposed) callbackList.register(callback)
    }

    override fun unregisterEventCallback(callback: IPluginEventCallback) {
        enforceCaller()
        callbackList.unregister(callback)
    }

    override fun initialize(pluginContext: IPluginContext) {
        enforcePermissionCaller()
        if (disposed) return
        val appCtx = applicationContext ?: return
        val remoteContext = RemotePluginContext(pluginContext, appCtx)
        lateinit var next: PermissionController
        next = PermissionController(appCtx, instance, ::enforcePermissionCaller) {
            !disposed && permissionController === next
        }
        permissionController = next
        // On the binder thread: the provider must return quickly and marshal main-thread work itself.
        instance.initialize(remoteContext)
    }

    /**
     * HAL unbound or died while the Service lives on: drops what HAL held on the plugin (hosted: the
     * REMOTE lease and observer), but leaves the wrapper usable for a later
     * bind. Standalone bundles are not affected (they are disposed with their Service).
     */
    fun release() {
        if (disposed) return
        permissionController = null
        mainHandler.removeCallbacksAndMessages(null)
        instance.release()
    }

    /**
     * Tears down the wrapper. Call from the hosting Service's onDestroy so that
     * plugins holding resources (e.g. a BroadcastReceiver) can release them. Hosted: releases only
     * HAL's lease; the shared instance keeps running for the app's own users.
     */
    fun dispose() {
        if (disposed) return
        disposed = true
        permissionController = null
        mainHandler.removeCallbacksAndMessages(null)
        instance.close()
        callbackList.kill()
    }

    private fun broadcastEvent(eventName: String, jsonData: String) {
        val count = callbackList.beginBroadcast()
        try {
            for (i in 0 until count) {
                try {
                    callbackList.getBroadcastItem(i).onEvent(eventName, jsonData)
                } catch (_: Exception) {
                    // Remote callback died — RemoteCallbackList handles cleanup
                }
            }
        } finally {
            callbackList.finishBroadcast()
        }
    }

    private fun broadcastError(deviceType: String, code: Int, message: String) {
        val count = callbackList.beginBroadcast()
        try {
            for (i in 0 until count) {
                try {
                    callbackList.getBroadcastItem(i).onError(deviceType, code, message)
                } catch (_: Exception) {
                    // Remote callback died
                }
            }
        } finally {
            callbackList.finishBroadcast()
        }
    }

    private companion object {
        /** Upper bound for params a bundle accepts over AIDL; same as HAL's session limit. */
        const val MAX_PARAMS_BYTES = HalProtocol.DEFAULT_MAX_PAYLOAD_BYTES
    }
}
