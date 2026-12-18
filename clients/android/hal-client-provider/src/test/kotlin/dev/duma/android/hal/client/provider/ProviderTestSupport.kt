package dev.duma.android.hal.client.provider

import android.content.ComponentName
import android.content.pm.ServiceInfo
import android.os.Bundle
import dev.duma.android.hal.client.embedded.HalEmbeddedPlugins
import dev.duma.android.hal.client.embedded.HostedPluginAccess
import dev.duma.android.hal.client.embedded.PluginExposure
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.EventDescriptor
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.MethodDescriptor
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.IPluginContext
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** A plugin that records its lifecycle. */
class TPlugin(
    override val pluginId: String,
    private val supported: Boolean = true,
    /** When set, `initialize` throws it: the plugin cannot start. */
    private val initFailure: String? = null,
) : HalPlugin {
    override val version = 4
    /** `execute("block")` waits for this latch (an execution that is still running while the plugin is handed over). */
    val blockGate = java.util.concurrent.CountDownLatch(1)
    @Volatile var blocked = false
    @Volatile var initCount = 0
    @Volatile var disposeCount = 0
    @Volatile var disposeFailure = false
    @Volatile var callback: HalPluginEventCallback? = null
    val usbHosts = java.util.concurrent.CopyOnWriteArrayList<Boolean>()
    val contexts = java.util.concurrent.CopyOnWriteArrayList<PluginContext>()
    val settingChanges = java.util.concurrent.CopyOnWriteArrayList<Pair<String, Boolean>>()
    val ctx: PluginContext get() = contexts.last()

    override fun isSupported() = supported
    override fun getCapabilities() = emptyList<String>()
    override fun getDescriptor() = PluginDescriptor.withFlatLists(
        pluginId = pluginId, name = pluginId, version = version, capabilities = emptyList(),
        methods = listOf(MethodDescriptor("$pluginId.go", "d", pluginId, exampleParameters = "{}", exampleOutput = "{}")),
        events = listOf(EventDescriptor("$pluginId.ping", "d", pluginId, exampleEvent = "{}")),
    )
    override fun initialize(pluginContext: PluginContext) {
        initCount++; contexts += pluginContext
        initFailure?.let { throw IllegalStateException(it) }
    }
    override fun dispose() {
        check(!disposeFailure) { "Device still held" }
        disposeCount++
    }
    override fun setEventCallback(callback: HalPluginEventCallback?) { this.callback = callback }
    override fun onUsbPermissionHostChanged(managed: Boolean) { usbHosts += managed }
    override fun onSettingChanged(key: String, value: Boolean) { settingChanges += key to value }
    override suspend fun execute(method: String, params: String): CommandResult {
        if (method == "block") { blocked = true; blockGate.await(30, java.util.concurrent.TimeUnit.SECONDS) }
        return run(method, params)
    }

    private fun run(method: String, params: String): CommandResult =
        if (method == "big") CommandResult.Success("z".repeat(params.toInt())) else CommandResult.Success("""{"ran":"$method","id":"$pluginId"}""")
}

/**
 * One host per test JVM (HalEmbeddedPlugins.install is process-global and idempotent), registered once with a
 * fixed set of plugins; each test uses its own plugin id so tests do not influence each other.
 */
object Fixture {
    val shared = (1..19).associate { "t.shared$it" to TPlugin("t.shared$it") }
    /** SHARED plugins whose `initialize` throws (a device that cannot be opened). */
    val failing = (1..3).associate { "t.failing$it" to TPlugin("t.failing$it", initFailure = "cannot open the device") }
    /** SHARED plugins for the hand-over tests. */
    val handover = (1..5).associate { "t.handover$it" to TPlugin("t.handover$it") }
    val private = TPlugin("t.private")
    val unsupported = TPlugin("t.unsupported", supported = false)

    fun access(): HostedPluginAccess {
        HalEmbeddedPlugins.host?.let { return it }
        HalEmbeddedPlugins.install(RuntimeEnvironment.getApplication()) {
            shared.values.forEach { p -> register(factory = { p }, exposure = PluginExposure.SHARED) }
            handover.values.forEach { p -> register(factory = { p }, exposure = PluginExposure.SHARED) }
            failing.values.forEach { p -> register(factory = { p }, exposure = PluginExposure.SHARED) }
            register(factory = { private })
            register(factory = { unsupported }, exposure = PluginExposure.SHARED)
        }
        return HalEmbeddedPlugins.hostedAccess!!
    }

    /** Declares [serviceClass] in the package manager with the given meta-data, like the manifest would. */
    fun declare(serviceClass: Class<*>, meta: Map<String, Any>) {
        val app = RuntimeEnvironment.getApplication()
        val info = ServiceInfo().apply {
            packageName = app.packageName
            name = serviceClass.name
            exported = true
            metaData = Bundle().apply {
                meta.forEach { (k, v) -> if (v is Int) putInt(k, v) else putString(k, v.toString()) }
            }
        }
        shadowOf(app.packageManager).addOrUpdateService(info)
    }

    fun component(serviceClass: Class<*>) = ComponentName(RuntimeEnvironment.getApplication(), serviceClass)
}

/** A slot-like service whose host access tests control. */
class TestSlotService : HalSharedPluginService() {
    override fun hostedAccess(): HostedPluginAccess? = access

    companion object {
        @Volatile var access: HostedPluginAccess? = null
    }
}

/** HAL's side of IPluginContext. */
class FakeHalContext : IPluginContext.Stub() {
    override fun getPermissionHost(): dev.duma.android.hal.contract.IPermissionHost? = null
    val availability = java.util.concurrent.CopyOnWriteArrayList<Boolean>()

    /** What the provider reported through `onInitialized`, in order ("ok" or "failed:<error>"), interleaved with availability in [calls]. */
    val initialized = java.util.concurrent.CopyOnWriteArrayList<String>()
    val calls = java.util.concurrent.CopyOnWriteArrayList<String>()
    override fun execute(method: String, jsonParams: String) = CommandResult.Success(null)
    override fun getAvailableCapabilities() = emptyList<String>()
    override fun hasCapability(capability: String) = false
    override fun setPluginAvailable(available: Boolean) { availability += available; calls += "available:$available" }
    override fun getSetting(key: String): String? = null
    override fun onInitialized(success: Boolean, error: String?) {
        initialized += if (success) "ok" else "failed:$error"
        calls += if (success) "initialized" else "initFailed"
    }
}

fun <T> await(timeoutMs: Long = 5_000, probe: () -> T?): T {
    val end = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < end) {
        probe()?.let { return it }
        Thread.sleep(10)
    }
    throw AssertionError("timed out waiting for condition")
}

/**
 * Robolectric's createPipe()/createReliablePipe() are backed by temp files, not real pipes: a reader that gets
 * ahead of the async `hal-payload-writer` thread sees EOF instead of blocking (a device pipe blocks). To keep
 * tests deterministic, wait until the payload writer threads have finished. Product code stays unchanged.
 */
fun awaitStreamWriters() {
    Thread.sleep(30) // let a just-started writer thread become visible
    val deadline = System.nanoTime() + 5_000_000_000L
    while (System.nanoTime() < deadline) {
        val busy = Thread.getAllStackTraces().keys.any {
            it.name.startsWith("hal-payload-writer") && it.state == Thread.State.RUNNABLE
        }
        if (!busy) return
        Thread.sleep(10)
    }
}

/** Delegating binder that returns a streamed response only after its writer thread finished. */
class WriterAwaitingPlugin(private val target: dev.duma.android.hal.contract.IHardwarePlugin) :
    dev.duma.android.hal.contract.IHardwarePlugin by target {
    override fun executePayload(method: String, params: dev.duma.android.hal.client.contract.HalPayload?) =
        target.executePayload(method, params).also { awaitStreamWriters() }
}
