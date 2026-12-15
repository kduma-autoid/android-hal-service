package dev.duma.android.hal.contract

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.RemoteCallbackList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Wrapper exposing HalPlugin (in-process) as IHardwarePlugin.Stub (AIDL Binder).
 * Used by bundle APKs (e.g. plugin-sunmi-bundle) to expose plugins as an Android Service
 * with AIDL. Serializes PluginDescriptor to JSON, uses RemoteCallbackList
 * to manage event callbacks.
 */
class PluginServiceWrapper(
    private val plugin: HalPlugin,
    private val applicationContext: Context? = null
) : IHardwarePlugin.Stub() {

    private val callbackList = RemoteCallbackList<IPluginEventCallback>()
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var disposed = false

    init {
        plugin.setEventCallback(object : HalPluginEventCallback {
            override fun onEvent(eventName: String, jsonData: String) {
                broadcastEvent(eventName, jsonData)
            }

            override fun onError(deviceType: String, code: Int, message: String) {
                broadcastError(deviceType, code, message)
            }
        })
    }

    override fun getPluginId(): String = plugin.pluginId

    override fun getVersion(): Int = plugin.version

    override fun isSupported(): Boolean = plugin.isSupported()

    override fun getCapabilities(): List<String> = plugin.getCapabilities()

    override fun execute(method: String, jsonParams: String): CommandResult {
        return runBlocking { plugin.execute(method, jsonParams) }
    }

    override fun getDescriptorJson(): String {
        return Json.encodeToString(plugin.getDescriptor())
    }

    override fun getSettingsJson(): String = Json.encodeToString(plugin.getSettings())

    override fun onSettingChanged(key: String, value: Boolean) {
        Handler(Looper.getMainLooper()).post { plugin.onSettingChanged(key, value) }
    }

    override fun getKeyboardFilterRulesJson(): String {
        // Explicit serializer: the `type` tag is written only when encoding as the sealed interface.
        return Json.encodeToString(ListSerializer(KeyboardFilterRule.serializer()), plugin.getKeyboardFilterRules())
    }

    override fun getMetadataJson(): String =
        PluginMetadata(plugin.pluginId, plugin.version, plugin.buildInfo).toJson()

    override fun getContractVersion(): Int = PluginContract.CONTRACT_VERSION

    override fun registerEventCallback(callback: IPluginEventCallback) {
        if (!disposed) callbackList.register(callback)
    }

    override fun unregisterEventCallback(callback: IPluginEventCallback) {
        callbackList.unregister(callback)
    }

    override fun initialize(pluginContext: IPluginContext) {
        if (disposed) return
        val appCtx = applicationContext ?: return
        val remoteContext = RemotePluginContext(pluginContext, appCtx)
        mainHandler.post {
            if (!disposed) {
                plugin.initialize(remoteContext)
            }
        }
    }

    /**
     * Tears down the wrapped plugin. Call from the hosting Service's onDestroy so that
     * plugins holding resources (e.g. a BroadcastReceiver) can release them.
     */
    fun dispose() {
        if (disposed) return
        disposed = true
        mainHandler.removeCallbacksAndMessages(null)
        plugin.setEventCallback(null)
        callbackList.kill()
        plugin.dispose()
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
}
