package dev.duma.android.hal.client.embedded

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.EventDescriptor
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.InterfaceBinding
import dev.duma.android.hal.contract.InterfaceContract
import dev.duma.android.hal.contract.InterfaceFeature
import dev.duma.android.hal.contract.MethodDescriptor
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.PluginSetting
import java.util.concurrent.Executors

fun app(): Application = ApplicationProvider.getApplicationContext()

/** A plugin whose behaviour tests script; records the lifecycle. */
open class FakePlugin(
    override val pluginId: String,
    private val capabilities: List<String> = emptyList(),
    private val methods: List<String> = emptyList(),
    private val events: List<String> = emptyList(),
    private val interfaces: List<InterfaceBinding> = emptyList(),
    private val defines: List<InterfaceContract> = emptyList(),
    private val supported: Boolean = true,
    ver: Int = 1,
    private val failInit: Boolean = false,
    private val settings: List<PluginSetting> = emptyList(),
) : HalPlugin {
    private val declaredVersion = ver
    override val version: Int get() = declaredVersion
    var initCount = 0
    var disposeCount = 0
    var contexts = mutableListOf<PluginContext>()
    var callback: HalPluginEventCallback? = null
    var initThread: Thread? = null
    val settingChanges = mutableListOf<Pair<String, Boolean>>()
    var handler: suspend (FakePlugin, String, String) -> CommandResult = { _, m, _ -> CommandResult.Success("""{"ran":"$m"}""") }
    val ctx: PluginContext get() = contexts.last()

    override fun isSupported() = supported
    override fun getCapabilities() = capabilities
    override fun getDescriptor() = PluginDescriptor.withFlatLists(
        pluginId = pluginId, name = pluginId, version = declaredVersion, capabilities = capabilities,
        methods = methods.map { MethodDescriptor(it, "d", it.substringBeforeLast('.'), examples = emptyList()) },
        events = events.map { EventDescriptor(it, "d", it.substringBeforeLast('.'), payload = dev.duma.android.hal.descriptor.Shape(), examples = emptyList()) },
        definesInterfaces = defines, interfaces = interfaces,
    )
    override fun initialize(pluginContext: PluginContext) {
        initCount++
        initThread = Thread.currentThread()
        contexts += pluginContext
        if (failInit) error("boom")
    }
    override suspend fun execute(method: String, params: String): CommandResult = handler(this, method, params)
    override fun setEventCallback(callback: HalPluginEventCallback?) { this.callback = callback }
    override fun dispose() { disposeCount++ }
    override fun getSettings() = settings
    override fun onSettingChanged(key: String, value: Boolean) { settingChanges += key to value }
}

internal fun reg(plugin: HalPlugin, exposure: PluginExposure = PluginExposure.PRIVATE) =
    PluginRegistration(PluginFactory { plugin }, exposure)

internal fun host(vararg regs: PluginRegistration, sourceIds: Map<String, String> = emptyMap(), mainThread: MainThread = AndroidMainThread) =
    EmbeddedPluginHost(app(), regs.toList(), mainThread, sourceIds)

/** A "main thread" that is a separate executor thread, to prove lifecycle work is marshalled. */
internal class ExecutorMainThread : MainThread {
    private val executor = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "fake-main") }
    @Volatile var thread: Thread? = null
    init { executor.submit { thread = Thread.currentThread() }.get() }
    override fun isCurrent() = Thread.currentThread() === thread
    override fun post(r: Runnable) { executor.execute(r) }
    override fun postDelayed(r: Runnable, delayMs: Long) { executor.schedule(r, delayMs, java.util.concurrent.TimeUnit.MILLISECONDS) }
    fun drain() { executor.submit {}.get() }
    fun shutdown() = executor.shutdown()
}

val demoContract = InterfaceContract(
    interfaceId = "light",
    methods = listOf(MethodDescriptor("light.on", "on", "light", examples = emptyList()), MethodDescriptor("light.flash", "flash", "light", examples = emptyList())),
    events = listOf(EventDescriptor("light.changed", "c", "light", payload = dev.duma.android.hal.descriptor.Shape(), examples = emptyList())),
    features = listOf(InterfaceFeature("flash", "flashing", methods = listOf("light.flash"))),
)
