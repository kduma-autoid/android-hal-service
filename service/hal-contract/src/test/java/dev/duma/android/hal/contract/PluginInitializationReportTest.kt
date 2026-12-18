package dev.duma.android.hal.contract

import android.content.Context
import android.os.Looper
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Contract 3, plan 5.5: how an initialize ended travels from the provider (`IPluginContext.onInitialized`)
 * to HAL's context ([InitializationObserver]), so HAL can tell "could not start" from "no hardware".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PluginInitializationReportTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    private class Plugin(private val failure: Throwable? = null) : HalPlugin {
        override val pluginId = "init.report"
        override val version = 1
        var initialized = 0
        var disposed = 0
        override fun isSupported() = true
        override fun getCapabilities() = emptyList<String>()
        override fun getDescriptor() = PluginDescriptor(pluginId, "Init", version, capabilities = emptyList(), groups = emptyList())
        override fun initialize(pluginContext: PluginContext) {
            initialized++
            failure?.let { throw it }
        }
        override fun dispose() { disposed++ }
        override fun setEventCallback(callback: HalPluginEventCallback?) {}
        override suspend fun execute(method: String, params: String) = CommandResult.Success("{}")
    }

    /** HAL's side of IPluginContext; [onInitialized] is what the provider reported. */
    private class HalSide(private val failOnReport: Throwable? = null) : IPluginContext.Stub() {
        override fun getPermissionHost(): dev.duma.android.hal.contract.IPermissionHost? = null
        val reports = CopyOnWriteArrayList<String>()
        override fun execute(method: String, jsonParams: String) = CommandResult.Success(null)
        override fun getAvailableCapabilities() = emptyList<String>()
        override fun hasCapability(capability: String) = false
        override fun setPluginAvailable(available: Boolean) {}
        override fun getSetting(key: String): String? = null
        override fun onInitialized(success: Boolean, error: String?) {
            failOnReport?.let { throw it }
            reports += if (success) "ok" else "failed:$error"
        }
    }

    private class Observing(private val boom: Boolean = false) : PluginContext, InitializationObserver {
        val results = CopyOnWriteArrayList<Pair<Boolean, String?>>()
        override suspend fun execute(method: String, params: String) = CommandResult.Success(null)
        override fun getAvailableCapabilities() = emptyList<String>()
        override fun hasCapability(capability: String) = false
        override fun emitEvent(eventName: String, jsonData: String) {}
        override fun onEvent(pattern: String, callback: (String, String) -> Unit) {}
        override val applicationContext: Context get() = RuntimeEnvironment.getApplication()
        override fun onInitializationResult(success: Boolean, error: String?) {
            if (boom) throw IllegalStateException("observer failed")
            results += success to error
        }
    }

    private class Plain : PluginContext {
        override suspend fun execute(method: String, params: String) = CommandResult.Success(null)
        override fun getAvailableCapabilities() = emptyList<String>()
        override fun hasCapability(capability: String) = false
        override fun emitEvent(eventName: String, jsonData: String) {}
        override fun onEvent(pattern: String, callback: (String, String) -> Unit) {}
        override val applicationContext: Context get() = RuntimeEnvironment.getApplication()
    }

    /** The hardware stub only keeps the context the adapter hands it, like a real bundle would. */
    private class Bundle : IHardwarePlugin.Stub() {
        override fun getPermissionController(): dev.duma.android.hal.contract.IPermissionController? = null
        var ctx: IPluginContext? = null
        override fun getPluginId() = "p"
        override fun getVersion() = 1
        override fun isSupported() = true
        override fun getCapabilities() = emptyList<String>()
        override fun execute(method: String, jsonParams: String) = CommandResult.Success("{}")
        override fun getDescriptorJson() = ""
        override fun registerEventCallback(callback: IPluginEventCallback) {}
        override fun unregisterEventCallback(callback: IPluginEventCallback) {}
        override fun initialize(context: IPluginContext) { ctx = context }
        override fun getSettingsJson(): String? = null
        override fun onSettingChanged(key: String, value: Boolean) {}
        override fun getKeyboardFilterRulesJson(): String? = null
        override fun getMetadataJson(): String? = null
        override fun getContractVersion() = PluginContract.CONTRACT_VERSION
        override fun releaseForHandover(timeoutMs: Long): Int = HandoverCode.UNKNOWN
        override fun executePayload(method: String, params: dev.duma.android.hal.client.contract.HalPayload?) =
            throw UnsupportedOperationException()
    }

    @Test
    fun `the adapter forwards a provider's report to a context that observes initialization`() {
        val bundle = Bundle()
        val observing = Observing()
        AidlPluginAdapter(bundle).initialize(observing)
        bundle.ctx!!.onInitialized(false, "device busy")
        bundle.ctx!!.onInitialized(true, null)
        assertEquals(listOf(false to "device busy", true to null), observing.results)
    }

    @Test
    fun `a context that does not observe, or one that throws, does not break the provider's call`() {
        val plainBundle = Bundle()
        AidlPluginAdapter(plainBundle).initialize(Plain())
        plainBundle.ctx!!.onInitialized(false, "ignored") // no observer: nothing happens, nothing thrown

        val boomBundle = Bundle()
        AidlPluginAdapter(boomBundle).initialize(Observing(boom = true))
        boomBundle.ctx!!.onInitialized(false, "x") // the observer's failure stays on HAL's side
    }

    @Test
    fun `a standalone bundle reports success once its plugin initialized`() {
        val plugin = Plugin()
        val hal = HalSide()
        PluginServiceWrapper(plugin, context).initialize(hal)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, plugin.initialized)
        assertEquals(listOf("ok"), hal.reports)
    }

    @Test
    fun `a standalone plugin whose initialize throws reports the failure instead of crashing the main thread`() {
        val plugin = Plugin(failure = IllegalStateException("cannot open the device"))
        val hal = HalSide()
        PluginServiceWrapper(plugin, context).initialize(hal)
        shadowOf(Looper.getMainLooper()).idle() // would rethrow the plugin's exception without the fix
        assertEquals(1, plugin.initialized)
        assertEquals(listOf("failed:cannot open the device"), hal.reports)
    }

    @Test
    fun `an Error from a standalone initialize is reported as well`() {
        val hal = HalSide()
        PluginServiceWrapper(Plugin(failure = NoClassDefFoundError("vendor/Sdk")), context).initialize(hal)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(hal.reports.single().startsWith("failed:"), hal.reports.toString())
    }

    @Test
    fun `a standalone bundle that was closed before its initialize ran reports nothing`() {
        val plugin = Plugin()
        val hal = HalSide()
        val wrapper = PluginServiceWrapper(plugin, context)
        wrapper.initialize(hal)
        wrapper.dispose()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, plugin.initialized)
        assertEquals(emptyList<String>(), hal.reports)
    }

    @Test
    fun `reporting to a HAL that is gone or throws is a no-op`() {
        val remote = RemotePluginContext(HalSide(failOnReport = android.os.DeadObjectException()), context)
        remote.reportInitialized(false, "x")
        RemotePluginContext(HalSide(failOnReport = UnsupportedOperationException("old HAL")), context).reportInitialized(true, null)
    }
}
