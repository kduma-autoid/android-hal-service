package dev.duma.android.hal.client.provider

import android.content.Intent
import android.os.Looper
import dev.duma.android.hal.client.embedded.LeaseOwner
import dev.duma.android.hal.contract.HandoverCode
import dev.duma.android.hal.contract.IHardwarePlugin
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Plan 5.4/8, provider side: when HAL switches to another copy, the hosted provider lets go of the device
 * for good, including the app's own LOCAL lease, and confirms only once the plugin is disposed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HostedHandoverTest {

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

    /** Runs [block] on a worker (a Binder thread) while the test thread plays the main thread. */
    private fun <T> onBinderThread(block: () -> T): T {
        var result: Result<T>? = null
        val t = Thread { result = runCatching(block) }
        t.start()
        val end = System.currentTimeMillis() + 15_000
        while (t.isAlive && System.currentTimeMillis() < end) {
            idle()
            Thread.sleep(5)
        }
        t.join(1_000)
        return result!!.getOrThrow()
    }

    @Test
    fun `the hand-over disposes the plugin and drops the app's own LOCAL lease`() {
        val plugin = Fixture.handover.getValue("t.handover1")
        val local = Fixture.access().acquireOnMainThread("t.handover1", LeaseOwner.LOCAL)
        val controller = bindable("t.handover1")
        val hal = IHardwarePlugin.Stub.asInterface(assertNotNull(controller.get().onBind(Intent())))
        hal.initialize(FakeHalContext())
        idle()
        assertEquals(1, plugin.initCount)
        assertTrue(local.isActive)

        assertEquals(HandoverCode.RELEASED, onBinderThread { hal.releaseForHandover(5_000) })

        // Confirmed means done: the device is free, whoever held a lease on it.
        assertEquals(1, plugin.disposeCount)
        assertFalse(local.isActive, "two copies must never hold the device: the app's own lease is dropped too")
        controller.destroy(); idle()
    }

    @Test
    fun `failed hosted disposal stays unconfirmed until a later release succeeds`() {
        val plugin = Fixture.handover.getValue("t.handover5")
        val controller = bindable("t.handover5")
        val hal = IHardwarePlugin.Stub.asInterface(assertNotNull(controller.get().onBind(Intent())))
        hal.initialize(FakeHalContext())
        idle()
        assertEquals(1, plugin.initCount)

        plugin.disposeFailure = true
        try {
            repeat(2) { assertEquals(HandoverCode.FAILED, onBinderThread { hal.releaseForHandover(5_000) }) }
            hal.initialize(FakeHalContext())
            idle()
            assertEquals(1, plugin.initCount)
            assertEquals(0, plugin.disposeCount)
        } finally {
            plugin.disposeFailure = false
        }
        assertEquals(HandoverCode.RELEASED, onBinderThread { hal.releaseForHandover(5_000) })
        assertEquals(1, plugin.disposeCount)
        controller.destroy()
        idle()
    }

    @Test
    fun `without a local lease the hand-over disposes the plugin HAL was holding`() {
        val plugin = Fixture.handover.getValue("t.handover2")
        val controller = bindable("t.handover2")
        val hal = IHardwarePlugin.Stub.asInterface(assertNotNull(controller.get().onBind(Intent())))
        hal.initialize(FakeHalContext())
        idle()
        assertEquals(HandoverCode.RELEASED, onBinderThread { hal.releaseForHandover(5_000) })
        assertEquals(1, plugin.disposeCount)
        // HAL's attachment is gone: the copy answers unavailable until HAL initializes it again.
        assertIs<dev.duma.android.hal.contract.CommandResult.Failure>(onBinderThread { hal.execute("t.handover2.go", "{}") })

        hal.initialize(FakeHalContext())
        idle()
        assertEquals(2, plugin.initCount, "HAL choosing this copy again initializes it again (REMOTE lease clears the release)")
        controller.destroy(); idle()
    }

    @Test
    fun `an execution still running delays the confirmation and a short timeout answers timed out`() {
        val plugin = Fixture.handover.getValue("t.handover3")
        val controller = bindable("t.handover3")
        val hal = IHardwarePlugin.Stub.asInterface(assertNotNull(controller.get().onBind(Intent())))
        hal.initialize(FakeHalContext())
        idle()
        val running = Thread { runCatching { hal.execute("block", "{}") } }.also { it.start() }
        val end = System.currentTimeMillis() + 5_000
        while (!plugin.blocked && System.currentTimeMillis() < end) { idle(); Thread.sleep(5) }
        assertTrue(plugin.blocked, "the execution is running")

        assertEquals(HandoverCode.TIMED_OUT, onBinderThread { hal.releaseForHandover(200) })
        assertEquals(0, plugin.disposeCount, "the plugin cannot be disposed under a running execution")

        plugin.blockGate.countDown() // the execution finishes: the release completes in the background
        running.join(5_000)
        val deadline = System.currentTimeMillis() + 5_000
        while (plugin.disposeCount == 0 && System.currentTimeMillis() < deadline) { idle(); Thread.sleep(5) }
        assertEquals(1, plugin.disposeCount)
        controller.destroy(); idle()
    }
}
