package dev.duma.android.hal.contract

import android.content.Context
import android.os.DeadObjectException
import android.os.Looper
import dev.duma.android.hal.client.contract.HalPayload
import dev.duma.android.hal.client.contract.HalResponse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBinder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Contract 3, plan 5.4/8: the confirmed release. `releaseForHandover` on the wrapper, what the adapter makes of
 * its answers, and how an owned (standalone) plugin is disposed, re-initialized and never disposed twice.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PluginHandoverTest {
    @Test
    fun reviewFailedDisposeCannotConfirmRelease() {
        val driver = Device()
        val plugin = object : HalPlugin by driver {
            var fail = true
            override fun dispose() {
                if (fail) error("exclusive device still held")
                driver.dispose()
            }
        }
        val wrapper = PluginServiceWrapper(plugin, context)
        wrapper.initialize(HalSide())
        idle()
        repeat(2) { assertEquals(HandoverCode.FAILED, onBinderThread { wrapper.releaseForHandover(5_000) }) }
        assertEquals(0, driver.disposed.get())
        wrapper.initialize(HalSide())
        idle()
        assertEquals(1, driver.initialized.get())
        plugin.fail = false
        assertEquals(HandoverCode.RELEASED, onBinderThread { wrapper.releaseForHandover(5_000) })
        assertEquals(1, driver.disposed.get())
    }


    private val context: Context get() = RuntimeEnvironment.getApplication()

    private class Device : HalPlugin {
        override val pluginId = "handover.dev"
        override val version = 1
        val log = CopyOnWriteArrayList<String>()
        val initialized = AtomicInteger()
        val disposed = AtomicInteger()
        @Volatile var callback: HalPluginEventCallback? = null
        override fun isSupported() = true
        override fun getCapabilities() = emptyList<String>()
        override fun getDescriptor() = PluginDescriptor(pluginId, "Dev", version, capabilities = emptyList(), groups = emptyList())
        override fun initialize(pluginContext: PluginContext) { initialized.incrementAndGet(); log += "initialize" }
        override fun dispose() { disposed.incrementAndGet(); log += "dispose" }
        override fun setEventCallback(callback: HalPluginEventCallback?) { this.callback = callback; log += "callback:${callback != null}" }
        override suspend fun execute(method: String, params: String) = CommandResult.Success("{}")
    }

    private class HalSide : IPluginContext.Stub() {
        override fun getPermissionHost(): dev.duma.android.hal.contract.IPermissionHost? = null
        override fun execute(method: String, jsonParams: String) = CommandResult.Success(null)
        override fun getAvailableCapabilities() = emptyList<String>()
        override fun hasCapability(capability: String) = false
        override fun setPluginAvailable(available: Boolean) {}
        override fun getSetting(key: String): String? = null
        override fun onInitialized(success: Boolean, error: String?) {}
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** A Binder thread calls while the test thread plays the main thread: pump its looper until the call returns. */
    private fun <T> onBinderThread(block: () -> T): T {
        var result: Result<T>? = null
        val t = Thread { result = runCatching(block) }
        t.start()
        val end = System.currentTimeMillis() + 10_000
        while (t.isAlive && System.currentTimeMillis() < end) {
            idle()
            Thread.sleep(5)
        }
        t.join(1_000)
        return result!!.getOrThrow()
    }

    // --- the wrapper -----------------------------------------------------------------------------------------

    @Test
    fun `an owned plugin is disposed by the hand-over, which returns released`() {
        val plugin = Device()
        val wrapper = PluginServiceWrapper(plugin, context)
        wrapper.initialize(HalSide())
        idle()
        assertEquals(1, plugin.initialized.get())

        assertEquals(HandoverCode.RELEASED, onBinderThread { wrapper.releaseForHandover(5_000) })
        assertEquals(1, plugin.disposed.get())
        assertNull(plugin.callback, "the plugin's events no longer flow to HAL")
    }

    @Test
    fun `the wrapper's end does not dispose a plugin the hand-over already disposed`() {
        val plugin = Device()
        val wrapper = PluginServiceWrapper(plugin, context)
        wrapper.initialize(HalSide())
        idle()
        onBinderThread { wrapper.releaseForHandover(5_000) }
        // A repeated hand-over (HAL asks again) and then the Service's onDestroy: still one dispose.
        assertEquals(HandoverCode.RELEASED, onBinderThread { wrapper.releaseForHandover(5_000) })
        wrapper.dispose()
        assertEquals(1, plugin.disposed.get())
    }

    @Test
    fun `an owned plugin is initialized again after a hand-over and its events flow again`() {
        val plugin = Device()
        val wrapper = PluginServiceWrapper(plugin, context)
        wrapper.initialize(HalSide())
        idle()
        onBinderThread { wrapper.releaseForHandover(5_000) }
        assertNull(plugin.callback)

        wrapper.initialize(HalSide())
        idle()
        assertEquals(2, plugin.initialized.get())
        assertNotNull(plugin.callback, "the callback is attached again before the plugin starts")
        assertEquals(listOf("callback:true", "initialize", "callback:false", "dispose", "callback:true", "initialize"), plugin.log.toList())

        wrapper.dispose()
        assertEquals(2, plugin.disposed.get(), "the second life is disposed once, at the end")
    }

    @Test
    fun `a hand-over that cannot finish in time answers timed out and still completes later`() {
        val plugin = Device()
        val wrapper = PluginServiceWrapper(plugin, context)
        wrapper.initialize(HalSide())
        idle()
        // The main thread is not pumped: the dispose cannot run within the timeout.
        var code = -1
        val t = Thread { code = wrapper.releaseForHandover(50) }
        t.start(); t.join(5_000)
        assertEquals(HandoverCode.TIMED_OUT, code)
        assertEquals(0, plugin.disposed.get())
        idle()
        assertEquals(1, plugin.disposed.get())
    }

    @Test
    fun `standalone handover waits for a running command and rejects new commands`() {
        val driver = Device()
        val running = java.util.concurrent.CountDownLatch(1)
        val finish = java.util.concurrent.CountDownLatch(1)
        val plugin = object : HalPlugin by driver {
            override suspend fun execute(method: String, params: String): CommandResult {
                running.countDown()
                check(finish.await(5, java.util.concurrent.TimeUnit.SECONDS))
                return CommandResult.Success("{}")
            }
        }
        val wrapper = PluginServiceWrapper(plugin, context)
        wrapper.initialize(HalSide())
        idle()
        val command = Thread { wrapper.execute("go", "{}") }.also { it.start() }
        try {
            assertTrue(running.await(5, java.util.concurrent.TimeUnit.SECONDS))
            assertEquals(HandoverCode.TIMED_OUT, onBinderThread { wrapper.releaseForHandover(50) })
            assertTrue(wrapper.execute("go", "{}") is CommandResult.Failure)
            assertEquals(0, driver.disposed.get())
        } finally {
            finish.countDown()
            command.join(5_000)
        }
        assertEquals(HandoverCode.RELEASED, onBinderThread { wrapper.releaseForHandover(5_000) })
        assertEquals(1, driver.disposed.get())
    }

    @Test
    fun `a wrapper that is already disposed holds nothing`() {
        val wrapper = PluginServiceWrapper(Device(), context)
        wrapper.dispose()
        assertEquals(HandoverCode.RELEASED, wrapper.releaseForHandover(1_000))
    }

    @Test
    fun `a provider without anything to release confirms at once`() {
        val instance = object : PluginInstanceProvider {
            override val plugin: HalPlugin = Device()
            override fun open(events: HalPluginEventCallback) {}
            override fun initialize(remoteContext: PluginContext) {}
            override suspend fun execute(method: String, params: String) = CommandResult.Success("{}")
            override fun onSettingChanged(key: String, value: Boolean) {}
            override fun release() {}
            override fun close() {}
        }
        assertEquals(HandoverCode.RELEASED, PluginServiceWrapper(instance, context).releaseForHandover(1_000))
    }

    @Test
    fun `caller policy is enforced on releaseForHandover`() {
        val plugin = Device()
        val wrapper = PluginServiceWrapper(plugin, context)
        wrapper.callerPolicy = PackageCallerPolicy(listOf("hal.pkg"), { if (it == "hal.pkg") 10_123 else null })
        try {
            ShadowBinder.setCallingUid(10_999)
            assertFailsWith<SecurityException> { wrapper.releaseForHandover(1_000) }
            assertEquals(0, plugin.disposed.get())
            ShadowBinder.setCallingUid(10_123)
            assertEquals(HandoverCode.RELEASED, onBinderThread { wrapper.releaseForHandover(1_000) })
        } finally {
            ShadowBinder.reset()
        }
    }

    // --- the adapter -----------------------------------------------------------------------------------------

    private class Bundle(
        private val contract: Int,
        private val answer: () -> Int,
    ) : IHardwarePlugin.Stub() {
        override fun getPermissionController(): dev.duma.android.hal.contract.IPermissionController? = null
        val releaseCalls = AtomicInteger()
        val timeouts = CopyOnWriteArrayList<Long>()
        override fun getPluginId() = "p"
        override fun getVersion() = 1
        override fun isSupported() = true
        override fun getCapabilities() = emptyList<String>()
        override fun execute(method: String, jsonParams: String) = CommandResult.Success("{}")
        override fun getDescriptorJson() = ""
        override fun registerEventCallback(callback: IPluginEventCallback) {}
        override fun unregisterEventCallback(callback: IPluginEventCallback) {}
        override fun initialize(context: IPluginContext) {}
        override fun getSettingsJson(): String? = null
        override fun onSettingChanged(key: String, value: Boolean) {}
        override fun getKeyboardFilterRulesJson(): String? = null
        override fun getMetadataJson(): String? = null
        override fun getContractVersion() = contract
        override fun executePayload(method: String, params: HalPayload?): HalResponse = throw UnsupportedOperationException()
        override fun releaseForHandover(timeoutMs: Long): Int {
            releaseCalls.incrementAndGet(); timeouts += timeoutMs
            return answer()
        }
    }

    @Test
    fun `the adapter maps the provider's answer`() {
        fun result(answer: () -> Int) = AidlPluginAdapter(Bundle(3, answer)).releaseForHandover(7_000)
        assertEquals(HandoverResult.RELEASED, result { HandoverCode.RELEASED })
        assertEquals(HandoverResult.TIMED_OUT, result { HandoverCode.TIMED_OUT })
        assertEquals(HandoverResult.FAILED, result { HandoverCode.FAILED })
        assertEquals(HandoverResult.RECLAIMED, result { HandoverCode.RECLAIMED })
        assertEquals(HandoverResult.UNSUPPORTED, result { HandoverCode.UNKNOWN })
        assertEquals(HandoverResult.UNSUPPORTED, result { 42 })
    }

    @Test
    fun `only a dead provider counts as released`() {
        assertEquals(HandoverResult.GONE, AidlPluginAdapter(Bundle(3) { throw DeadObjectException() }).releaseForHandover(1_000))
        assertEquals(HandoverResult.FAILED, AidlPluginAdapter(Bundle(3) { throw android.os.RemoteException("died") }).releaseForHandover(1_000))
        assertEquals(HandoverResult.FAILED, AidlPluginAdapter(Bundle(3) { throw IllegalStateException("old binder") }).releaseForHandover(1_000))
    }

    @Test
    fun `a provider below contract 3 is not asked`() {
        for (contract in listOf(0, 1, 2)) {
            val bundle = Bundle(contract) { HandoverCode.RELEASED }
            assertEquals(HandoverResult.UNSUPPORTED, AidlPluginAdapter(bundle).releaseForHandover(1_000), "contract $contract")
            assertEquals(0, bundle.releaseCalls.get(), "contract $contract")
        }
    }

    @Test
    fun `the adapter passes the timeout on, and its dispose stays callback-only`() {
        val bundle = Bundle(3) { HandoverCode.RELEASED }
        val adapter = AidlPluginAdapter(bundle)
        adapter.releaseForHandover(6_500)
        assertEquals(listOf(6_500L), bundle.timeouts.toList())
        adapter.dispose()
        assertEquals(1, bundle.releaseCalls.get(), "dispose() must not request a release")
    }

    @Test
    fun `an aidl adapter is a confirmed release`() {
        assertTrue(AidlPluginAdapter(Bundle(3) { 1 }) is ConfirmedRelease)
    }
}
