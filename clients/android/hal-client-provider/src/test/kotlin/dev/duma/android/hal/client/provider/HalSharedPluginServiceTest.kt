package dev.duma.android.hal.client.provider

import android.Manifest
import android.content.Intent
import android.os.Looper
import dev.duma.android.hal.client.embedded.HalEmbeddedPlugins
import dev.duma.android.hal.client.embedded.HostedPluginAccess
import dev.duma.android.hal.client.embedded.LeaseOwner
import dev.duma.android.hal.client.embedded.PermissionObserver
import dev.duma.android.hal.client.contract.HalPayload
import dev.duma.android.hal.contract.AidlPluginAdapter
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.IHardwarePlugin
import dev.duma.android.hal.contract.IPermissionHost
import dev.duma.android.hal.contract.IPluginContext
import dev.duma.android.hal.contract.IPluginEventCallback
import dev.duma.android.hal.contract.PermissionState
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginContract
import dev.duma.android.hal.contract.PluginMetadata
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import org.robolectric.shadows.ShadowBinder
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HalSharedPluginServiceTest {

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Before
    fun setUp() {
        TestSlotService.access = Fixture.access()
    }

    @After
    fun tearDown() {
        TestSlotService.access = null
    }

    private fun bindable(pluginId: String): ServiceController<TestSlotService> {
        Fixture.declare(TestSlotService::class.java, mapOf("plugin.id" to pluginId, "plugin.source" to "app_embedded"))
        return Robolectric.buildService(TestSlotService::class.java).create()
    }

    @Test
    fun `a shared plugin hands existing USB state and first use requests to the active HAL lease`() {
        val plugin = Fixture.shared.getValue("t.shared17")
        val local = Fixture.access().acquireOnMainThread(plugin.pluginId, LeaseOwner.LOCAL)
        val shared = plugin.ctx
        val usb = CopyOnWriteArrayList<PermissionState>()
        val controller = bindable(plugin.pluginId)
        val adapter = AidlPluginAdapter(IHardwarePlugin.Stub.asInterface(controller.get().onBind(Intent())))
        try {
            assertTrue(!shared.reportUsbPermission("device", PermissionState.Granted))
            adapter.initialize(object : PluginContext {
                override val applicationContext = controller.get().applicationContext
                override suspend fun execute(method: String, params: String) = CommandResult.Success(null)
                override fun getAvailableCapabilities() = emptyList<String>()
                override fun hasCapability(capability: String) = false
                override fun emitEvent(eventName: String, jsonData: String) {}
                override fun onEvent(pattern: String, callback: (String, String) -> Unit) {}
                override fun reportUsbPermission(deviceKey: String, state: PermissionState, attempt: String): Boolean {
                    usb.add(state)
                    return true
                }
                override suspend fun ensureRuntimePermission(permission: String) = PermissionState.Denied
            })
            idle()
            assertEquals(listOf(true), plugin.usbHosts)
            assertEquals(PermissionState.Granted, await { usb.firstOrNull() })
            assertTrue(shared.reportUsbPermission("device", PermissionState.NotApplicable))
            assertEquals(PermissionState.NotApplicable, await { usb.getOrNull(1) })
            assertEquals(PermissionState.Denied, runBlocking { shared.ensureRuntimePermission("camera") })
            controller.get().onUnbind(Intent())
            idle()
            assertEquals(listOf(true, false), plugin.usbHosts)
            assertTrue(!shared.reportUsbPermission("device", PermissionState.Granted))
        } finally {
            adapter.dispose()
            controller.destroy()
            local.release()
            idle()
        }
    }

    @Test
    fun `a local POS camera request cannot start a second dialog while HAL is in the background`() {
        val plugin = Fixture.shared.getValue("t.shared18")
        val host = Fixture.access()
        val local = host.acquireOnMainThread(plugin.pluginId, LeaseOwner.LOCAL)
        var replace: (() -> Unit)? = null
        TestSlotService.access = object : HostedPluginAccess by host {
            override fun observePermissions(pluginId: String, observer: PermissionObserver): AutoCloseable {
                val registration = host.observePermissions(pluginId, observer)
                replace?.also { replace = null }?.invoke()
                return registration
            }
        }
        val controller = bindable(plugin.pluginId)
        val adapter = AidlPluginAdapter(IHardwarePlugin.Stub.asInterface(controller.get().onBind(Intent())))
        val requests = CopyOnWriteArrayList<String>()
        val backgroundHal = object : PluginContext {
            override val applicationContext = controller.get().applicationContext
            override suspend fun execute(method: String, params: String) = CommandResult.Success(null)
            override fun getAvailableCapabilities() = emptyList<String>()
            override fun hasCapability(capability: String) = false
            override fun emitEvent(eventName: String, jsonData: String) {}
            override fun onEvent(pattern: String, callback: (String, String) -> Unit) {}
            override suspend fun ensureRuntimePermission(permission: String): PermissionState {
                requests += permission
                return PermissionState.Missing
            }
        }
        fun cameraState() = runBlocking { plugin.ctx.ensureRuntimePermission(Manifest.permission.CAMERA) }
        try {
            // Supersede the observer before registration returns. Local prompts stay disabled.
            replace = { adapter.initialize(backgroundHal) }
            adapter.initialize(backgroundHal)
            idle()
            assertEquals(listOf(true, true), plugin.usbHosts)
            assertEquals(PermissionState.Missing, cameraState())
            assertEquals(listOf(Manifest.permission.CAMERA), requests)
            controller.get().onUnbind(Intent())
            idle()
            // Only now can the scanner use its legacy local request path.
            assertEquals(PermissionState.Unknown, cameraState())
            assertEquals(listOf(true, true, false), plugin.usbHosts)
        } finally {
            adapter.dispose()
            controller.destroy()
            local.release()
            idle()
        }
    }

    @Test
    fun `losing the sole remote lease disposes USB without starting the local queue`() {
        val plugin = Fixture.shared.getValue("t.shared19")
        val controller = bindable(plugin.pluginId)
        try {
            val hal = IHardwarePlugin.Stub.asInterface(controller.get().onBind(Intent()))
            hal.initialize(object : IPluginContext.Default() {
                override fun getPermissionHost() = IPermissionHost.Default()
            })
            idle()
            assertEquals(1, plugin.initCount)
            controller.get().onUnbind(Intent())
            idle()
            assertEquals(1, plugin.disposeCount)
            assertTrue(plugin.usbHosts.isEmpty())
        } finally {
            controller.destroy()
            idle()
        }
    }

    @Test
    fun `bind and metadata reads never initialize the plugin`() {
        val plugin = Fixture.shared.getValue("t.shared1")
        val controller = bindable("t.shared1")
        val binder = controller.get().onBind(Intent())
        val hal = IHardwarePlugin.Stub.asInterface(assertNotNull(binder))

        // What the candidate registry reads while inspecting.
        assertEquals("t.shared1", hal.pluginId)
        assertEquals(4, hal.version)
        assertTrue(hal.isSupported)
        assertNotNull(hal.descriptorJson)
        assertEquals(PluginContract.CONTRACT_VERSION, hal.contractVersion)
        assertEquals("t.shared1", PluginMetadata.fromJson(hal.metadataJson)?.pluginId)
        hal.capabilities; hal.settingsJson; hal.keyboardFilterRulesJson
        idle()
        assertEquals(0, plugin.initCount)
        assertEquals(0, plugin.disposeCount)
        assertNull(plugin.callback)

        // Losing candidate: unbind, destroy. Still nothing happened.
        controller.get().onUnbind(Intent())
        controller.destroy()
        idle()
        assertEquals(0, plugin.initCount)
        assertEquals(0, plugin.disposeCount)
    }

    @Test
    fun `HAL initialize takes a REMOTE lease and executes on the shared instance`() = runBlocking {
        val plugin = Fixture.shared.getValue("t.shared2")
        val controller = bindable("t.shared2")
        val hal = IHardwarePlugin.Stub.asInterface(controller.get().onBind(Intent()))
        hal.initialize(FakeHalContext())
        idle()
        assertEquals(1, plugin.initCount)

        val adapter = AidlPluginAdapter(WriterAwaitingPlugin(hal)) // Robolectric pipes do not block: see awaitStreamWriters
        assertEquals(PluginContract.CONTRACT_VERSION, adapter.contractVersion)
        val ok = adapter.execute("do.it", "{}"); assertIs<CommandResult.Success>(ok, ok.toString())
        assertEquals("""{"ran":"do.it","id":"t.shared2"}""", assertIs<CommandResult.Success>(ok).body)
        // Large result streams through executePayload.
        val big = assertIs<CommandResult.Success>(adapter.execute("big", "300000"))
        assertEquals(300_000, big.body!!.length)

        controller.get().onUnbind(Intent())
        controller.destroy()
        idle()
        assertEquals(1, plugin.disposeCount)
    }

    @Test
    fun `refuses PRIVATE, unknown, id-less services and a missing host`() {
        val access = Fixture.access()
        // PRIVATE
        assertNull(bindable("t.private").get().onBind(Intent()))
        // unknown
        assertNull(bindable("t.nope").get().onBind(Intent()))
        // no plugin.id
        Fixture.declare(TestSlotService::class.java, mapOf("plugin.source" to "app_embedded"))
        assertNull(Robolectric.buildService(TestSlotService::class.java).create().get().onBind(Intent()))
        // host not installed
        TestSlotService.access = null
        assertNull(bindable("t.shared3").get().onBind(Intent()))
        TestSlotService.access = access
        assertEquals(0, Fixture.private.initCount)
    }

    @Test
    fun `unbind releases only the REMOTE lease while a LOCAL lease keeps the instance alive`() {
        val plugin = Fixture.shared.getValue("t.shared4")
        val access = Fixture.access()
        val local = access.acquireOnMainThread("t.shared4", LeaseOwner.LOCAL)
        idle()
        assertEquals(1, plugin.initCount)

        val controller = bindable("t.shared4")
        val hal = IHardwarePlugin.Stub.asInterface(controller.get().onBind(Intent()))
        hal.initialize(FakeHalContext())
        idle()
        assertEquals(1, plugin.initCount, "an already running instance is not initialized again")

        controller.get().onUnbind(Intent())
        controller.destroy()
        idle()
        assertEquals(0, plugin.disposeCount, "the app's own lease keeps it running")
        assertTrue(local.isActive)

        local.release()
        idle()
        assertEquals(1, plugin.disposeCount)
    }

    @Test
    fun `rebinding after an unbind initializes again through a fresh lease`() {
        val plugin = Fixture.shared.getValue("t.shared5")
        val controller = bindable("t.shared5")
        val hal = IHardwarePlugin.Stub.asInterface(controller.get().onBind(Intent()))
        hal.initialize(FakeHalContext())
        idle()
        controller.get().onUnbind(Intent())
        idle()
        assertEquals(1, plugin.disposeCount)
        hal.initialize(FakeHalContext())
        idle()
        assertEquals(2, plugin.initCount)
        controller.destroy()
        idle()
        assertEquals(2, plugin.disposeCount)
    }

    @Test
    fun `events reach the HAL callback and local collectors, and availability reaches HAL`() {
        val plugin = Fixture.shared.getValue("t.shared6")
        val access = Fixture.access()
        val got = CopyOnWriteArrayList<String>()
        val controller = bindable("t.shared6")
        val hal = IHardwarePlugin.Stub.asInterface(controller.get().onBind(Intent()))
        hal.registerEventCallback(object : IPluginEventCallback.Stub() {
            override fun onEvent(eventName: String, jsonData: String) { got += "$eventName=$jsonData" }
            override fun onError(deviceType: String, code: Int, message: String) { got += "err:$deviceType:$code" }
        })
        val halCtx = FakeHalContext()
        hal.initialize(halCtx)
        idle()

        // A local collector of the app, through the host's event flow.
        val local = CopyOnWriteArrayList<String>()
        val host = HalEmbeddedPlugins.host!!
        val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined).launch {
            host.events.collect { local += "${it.name}=${it.data}" }
        }
        host.setEventInterest(setOf("t.shared6.*"))
        idle()

        plugin.ctx.emitEvent("t.shared6.ping", "{}")
        plugin.callback!!.onEvent("t.shared6.hw", "{\"a\":1}")
        plugin.callback!!.onError("scale", 7, "bad")
        await { got.takeIf { it.size >= 3 } }
        assertEquals(listOf("t.shared6.ping={}", "t.shared6.hw={\"a\":1}", "err:scale:7"), got.toList())
        assertEquals(listOf("t.shared6.ping={}", "t.shared6.hw={\"a\":1}"), local.toList())

        plugin.ctx.setPluginAvailable(false)
        await { halCtx.availability.takeIf { it.contains(false) } }
        plugin.ctx.setPluginAvailable(true)
        await { halCtx.availability.takeIf { it.lastOrNull() == true } }

        job.cancel()
        host.setEventInterest(emptySet())
        controller.get().onUnbind(Intent())
        controller.destroy()
        idle()
        val before = got.size
        plugin.callback?.onEvent("t.shared6.late", "{}")
        Thread.sleep(100)
        assertEquals(before, got.size, "nothing is forwarded to HAL after unbind")
        assertEquals(access.sharedPluginIds.contains("t.shared6"), true)
    }

    @Test
    fun `the real slot component reads its own meta-data`() {
        Fixture.declare(HalPluginSlot0::class.java, mapOf("plugin.id" to "t.shared7", "plugin.source" to "app_embedded"))
        // Default hostedAccess(): the installed host (installed by Fixture.access()).
        val controller = Robolectric.buildService(HalPluginSlot0::class.java).create()
        val hal = IHardwarePlugin.Stub.asInterface(controller.get().onBind(Intent()))
        assertEquals("t.shared7", hal.pluginId)
        idle()
        assertEquals(0, Fixture.shared.getValue("t.shared7").initCount)
        controller.destroy()
    }

    @Test
    fun `settings changed by HAL reach the shared plugin`() {
        val plugin = Fixture.shared.getValue("t.shared8")
        val controller = bindable("t.shared8")
        val hal = IHardwarePlugin.Stub.asInterface(controller.get().onBind(Intent()))
        hal.initialize(FakeHalContext())
        idle()
        hal.onSettingChanged("k", true)
        idle()
        assertEquals(listOf("k" to true), plugin.settingChanges.toList())
        controller.destroy()
        idle()
    }

    /** Runs [block] on a worker while the test (main) thread pumps the main looper, like a binder thread would. */
    private fun <T> onBinderThread(block: () -> T): T {
        var result: Result<T>? = null
        val t = Thread { result = runCatching(block) }
        t.start()
        val end = System.currentTimeMillis() + 15_000
        while (t.isAlive && System.currentTimeMillis() < end) {
            idle()
            Thread.sleep(5)
        }
        return result!!.getOrThrow()
    }

    // 1. execute right after initialize, before the main-thread step ran
    @Test
    fun `execute arriving before the main thread took the lease waits for it`() {
        val plugin = Fixture.shared.getValue("t.shared9")
        val controller = bindable("t.shared9")
        val hal = IHardwarePlugin.Stub.asInterface(controller.get().onBind(Intent()))
        hal.initialize(FakeHalContext()) // main-thread step is queued, not run
        assertEquals(0, plugin.initCount)
        val result = AtomicReference<CommandResult>()
        val t = Thread { result.set(hal.execute("t.shared9.go", "{}")) }
        t.start()
        Thread.sleep(150)
        assertEquals(null, result.get(), "execute must wait, not fail with unavailable")
        val end = System.currentTimeMillis() + 10_000
        while (t.isAlive && System.currentTimeMillis() < end) { idle(); Thread.sleep(5) }
        assertIs<CommandResult.Success>(result.get())
        assertEquals(1, plugin.initCount)
        controller.destroy(); idle()
    }

    // 2. caller check through the real service
    @Test
    fun `hosted service rejects other uids with SecurityException and serves its own uid`() {
        val controller = bindable("t.shared10")
        val hal = IHardwarePlugin.Stub.asInterface(controller.get().onBind(Intent()))
        assertEquals("t.shared10", hal.pluginId) // own uid
        val plugin = Fixture.shared.getValue("t.shared10")
        ShadowBinder.setCallingUid(android.os.Process.myUid() + 4242)
        try {
            assertFailsWith<SecurityException> { hal.pluginId }
            assertFailsWith<SecurityException> { hal.execute("t.shared10.go", "{}") }
            assertFailsWith<SecurityException> { hal.initialize(FakeHalContext()) }
            assertFailsWith<SecurityException> { hal.executePayload("t.shared10.go", HalPayload.of("{}")) }
        } finally {
            ShadowBinder.reset()
        }
        idle()
        assertEquals(0, plugin.initCount, "a rejected caller must not start hardware")
        controller.destroy(); idle()
    }

    @Test
    fun `allowed callers meta-data default, override and extend`() {
        assertEquals(listOf("dev.duma.android.hal.service"), AllowedCallers.parse(null))
        assertEquals(listOf("dev.duma.android.hal.service"), AllowedCallers.parse("  "))
        assertEquals(listOf("a.b", "c.d"), AllowedCallers.parse("a.b, c.d"))
        assertEquals(listOf("dev.duma.android.hal.service", "a.b"), AllowedCallers.parse("default,a.b,default"))
    }

    // 3. settings persist in the host store
    @Test
    fun `setting changed by HAL is persisted even when the plugin is not running`() {
        val plugin = Fixture.shared.getValue("t.shared11")
        val controller = bindable("t.shared11")
        val hal = IHardwarePlugin.Stub.asInterface(controller.get().onBind(Intent()))
        hal.onSettingChanged("sk", true) // inspection: no attachment, plugin not running
        idle()
        assertEquals(0, plugin.initCount)
        assertEquals(emptyList(), plugin.settingChanges.toList())
        val local = Fixture.access().acquireOnMainThread("t.shared11", LeaseOwner.LOCAL)
        idle()
        assertTrue(plugin.ctx.getBooleanSetting("sk", false), "the value must not revert")
        // And a running plugin is notified.
        hal.onSettingChanged("sk", false)
        idle()
        assertEquals(listOf("sk" to false), plugin.settingChanges.toList())
        assertEquals(false, plugin.ctx.getBooleanSetting("sk", true))
        local.release(); controller.destroy(); idle()
    }

    // 4. unsupported SHARED plugin binds so HAL can read isSupported() == false
    @Test
    fun `an unsupported SHARED plugin still binds and reports unsupported without initializing`() {
        val controller = bindable("t.unsupported")
        val hal = IHardwarePlugin.Stub.asInterface(assertNotNull(controller.get().onBind(Intent())))
        assertEquals("t.unsupported", hal.pluginId)
        assertEquals(false, hal.isSupported)
        idle()
        assertEquals(0, Fixture.unsupported.initCount)
        controller.destroy()
    }

    // 5. dead lease after releaseOwnership + reclaim
    @Test
    fun `execute re-acquires a REMOTE lease after ownership was released and reclaimed`() {
        val plugin = Fixture.shared.getValue("t.shared12")
        val controller = bindable("t.shared12")
        val hal = IHardwarePlugin.Stub.asInterface(controller.get().onBind(Intent()))
        hal.initialize(FakeHalContext())
        idle()
        assertIs<CommandResult.Success>(onBinderThread { hal.execute("t.shared12.go", "{}") })
        val host = HalEmbeddedPlugins.host!!
        host.releaseOwnership("t.shared12")
        idle()
        val dead = onBinderThread { hal.execute("t.shared12.go", "{}") }
        // Released and not reclaimed: HAL executing is itself the signal that HAL chose this copy.
        assertIs<CommandResult.Success>(dead)
        host.releaseOwnership("t.shared12")
        host.reclaimOwnership("t.shared12")
        idle()
        assertIs<CommandResult.Success>(onBinderThread { hal.execute("t.shared12.go", "{}") })
        assertTrue(plugin.initCount >= 2, "the plugin was initialized again for the new lease")
        controller.destroy(); idle()
    }

    @Test
    fun `initializing twice keeps the plugin initialized without a LOCAL lease`() {
        val plugin = Fixture.shared.getValue("t.shared13")
        val controller = bindable("t.shared13")
        val hal = IHardwarePlugin.Stub.asInterface(controller.get().onBind(Intent()))
        hal.initialize(FakeHalContext())
        idle()
        hal.initialize(FakeHalContext())
        idle()
        assertEquals(1, plugin.initCount)
        assertEquals(0, plugin.disposeCount)
        assertIs<CommandResult.Success>(onBinderThread { hal.execute("t.shared13.go", "{}") })
        // Two back-to-back initializes before the main thread ran also leave exactly one lease behind.
        hal.initialize(FakeHalContext())
        hal.initialize(FakeHalContext())
        idle()
        assertEquals(1, plugin.initCount)
        assertEquals(0, plugin.disposeCount)
        controller.get().onUnbind(Intent())
        idle()
        assertEquals(1, plugin.disposeCount, "the last REMOTE lease is gone: now it is disposed")
        controller.destroy(); idle()
    }
}
