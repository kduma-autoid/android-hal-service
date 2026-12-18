package dev.duma.android.hal.client.provider

import android.content.Intent
import android.os.Looper
import dev.duma.android.hal.contract.IHardwarePlugin
import dev.duma.android.hal.contract.IPluginContext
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
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Plan 5.5, provider side: a hosted plugin tells HAL how its initialize ended (`onInitialized`), exactly once
 * per attachment, from the dispatcher thread and never for a superseded attachment. "Cannot start" is a
 * failure report; "not supported here" stays the plain no-hardware signal (`setPluginAvailable(false)`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HostedInitializationReportTest {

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

    private fun hal(controller: ServiceController<TestSlotService>): IHardwarePlugin =
        IHardwarePlugin.Stub.asInterface(assertNotNull(controller.get().onBind(Intent())))

    /** The report is sent on the provider's dispatcher thread: pump the main looper (the lease) and wait for it. */
    private fun <T> settle(probe: () -> T?): T {
        val end = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < end) {
            idle()
            probe()?.let { return it }
            Thread.sleep(10)
        }
        throw AssertionError("timed out waiting for the provider's report")
    }

    private fun quiesce() = repeat(6) { idle(); Thread.sleep(20) }

    @Test
    fun `a plugin that initialized reports success once`() {
        val controller = bindable("t.shared14")
        val ctx = FakeHalContext()
        hal(controller).initialize(ctx)
        settle { ctx.initialized.firstOrNull() }
        quiesce()
        assertEquals(listOf("ok"), ctx.initialized)
        assertEquals(listOf("initialized"), ctx.calls.toList())
        controller.destroy(); idle()
    }

    @Test
    fun `a plugin whose initialize throws reports the failure before the availability signal`() {
        val plugin = Fixture.failing.getValue("t.failing1")
        val controller = bindable("t.failing1")
        val ctx = FakeHalContext()
        hal(controller).initialize(ctx)
        settle { ctx.calls.takeIf { it.size >= 2 } }
        quiesce()
        assertEquals(1, plugin.initCount)
        // Failure first, then the compatibility signal an older HAL still understands: in this order.
        assertEquals(listOf("initFailed", "available:false"), ctx.calls.toList())
        val report = ctx.initialized.single()
        assertTrue(report.startsWith("failed:") && report.contains("cannot open the device"), report)
        controller.destroy(); idle()
    }

    @Test
    fun `an older HAL that ignores the report still gets the availability signal`() {
        val controller = bindable("t.failing2")
        val calls = java.util.concurrent.CopyOnWriteArrayList<String>()
        val oldHal = object : IPluginContext.Stub() {
            override fun getPermissionHost(): dev.duma.android.hal.contract.IPermissionHost? = null
            override fun execute(method: String, jsonParams: String) = dev.duma.android.hal.contract.CommandResult.Success(null)
            override fun getAvailableCapabilities() = emptyList<String>()
            override fun hasCapability(capability: String) = false
            override fun setPluginAvailable(available: Boolean) { calls += "available:$available" }
            override fun getSetting(key: String): String? = null
            // What an unknown transaction does to the caller on a pre-v3 HAL: it fails, and must not matter.
            override fun onInitialized(success: Boolean, error: String?): Unit = throw UnsupportedOperationException("unknown transaction")
        }
        hal(controller).initialize(oldHal)
        settle { calls.firstOrNull() }
        assertEquals(listOf("available:false"), calls.toList())
        controller.destroy(); idle()
    }

    @Test
    fun `not supported on this device is the no-hardware signal and no failure report`() {
        val controller = bindable("t.unsupported")
        val ctx = FakeHalContext()
        hal(controller).initialize(ctx)
        settle { ctx.availability.firstOrNull() }
        quiesce()
        assertEquals(listOf("available:false"), ctx.calls.toList())
        assertEquals(emptyList<String>(), ctx.initialized.toList())
        controller.destroy(); idle()
    }

    @Test
    fun `each attachment reports once and a superseded one stays silent`() {
        val controller = bindable("t.shared15")
        val hal = hal(controller)
        val first = FakeHalContext()
        val second = FakeHalContext()
        // Two initializes before the main thread ran: the first attachment is superseded before it starts.
        hal.initialize(first)
        hal.initialize(second)
        settle { second.initialized.firstOrNull() }
        quiesce()
        assertEquals(emptyList<String>(), first.initialized.toList())
        assertEquals(listOf("ok"), second.initialized.toList())

        // A later initialize is a new attachment and reports again, once; the replaced one stays silent.
        val third = FakeHalContext()
        hal.initialize(third)
        settle { third.initialized.firstOrNull() }
        quiesce()
        assertEquals(listOf("ok"), third.initialized.toList())
        assertEquals(listOf("ok"), second.initialized.toList())
        assertEquals(emptyList<String>(), first.initialized.toList())
        controller.destroy(); idle()
    }

    @Test
    fun `an attachment detached before its lease attempt ran reports nothing`() {
        val controller = bindable("t.shared16")
        val ctx = FakeHalContext()
        hal(controller).initialize(ctx)
        controller.get().onUnbind(Intent()) // HAL went away before the main thread started the attachment
        quiesce()
        assertEquals(emptyList<String>(), ctx.initialized.toList())
        controller.destroy(); idle()
    }
}
