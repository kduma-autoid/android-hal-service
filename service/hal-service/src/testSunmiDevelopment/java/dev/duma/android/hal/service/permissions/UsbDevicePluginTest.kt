package dev.duma.android.hal.service.permissions

import android.app.PendingIntent
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.PermissionState
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.plugins.dymo.m10.DymoM10Plugin
import dev.duma.android.hal.plugins.msr605x.Msr605xPlugin
import dev.duma.android.hal.plugins.sunmi.card.SunmiCardPlugin
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Exercise the real receivers of the three single-device plugins in the variant that includes all three. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UsbDevicePluginTest {
    private val usb = mockk<UsbManager>(relaxed = true)
    private val context = object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
        override fun getSystemService(name: String): Any? = if (name == Context.USB_SERVICE) usb else super.getSystemService(name)
    }

    @Test fun dymo() = checkSelection(DymoM10Plugin(context), 0x0922, 0x8003)
    @Test fun msr605x() = checkSelection(Msr605xPlugin(context), 0x0801, 0x0003)
    @Test fun sunmiCard() = checkSelection(SunmiCardPlugin(context), 0x1a86, 0x7523)

    private fun checkSelection(plugin: HalPlugin, vendor: Int, product: Int) {
        fun device(id: Int) = mockk<UsbDevice>().also {
            every { it.vendorId } returns vendor
            every { it.productId } returns product
            every { it.deviceId } returns id
            every { it.deviceName } returns "/dev/bus/usb/001/00$id"
        }

        val a = device(2)
        val b = device(1)
        val firstKey = a.deviceName
        val secondKey = b.deviceName
        val devices = linkedMapOf(firstKey to a)
        val owner = mockk<PluginContext>(relaxed = true)
        val requests = mutableListOf<PendingIntent>()
        every { usb.deviceList } answers { LinkedHashMap(devices) }
        every { usb.hasPermission(any<UsbDevice>()) } returns false
        every { usb.requestPermission(any<UsbDevice>(), capture(requests)) } returns Unit
        every { owner.reportUsbPermission(any(), any(), any()) } returns true

        fun broadcast(intent: Intent, device: UsbDevice) {
            context.sendBroadcast(intent.putExtra(UsbManager.EXTRA_DEVICE, device))
            shadowOf(Looper.getMainLooper()).idle()
        }

        try {
            plugin.initialize(owner)
            verify { owner.reportUsbPermission(firstKey, PermissionState.Missing, "") }
            assertTrue(requests.isEmpty())
            assertTrue(plugin.requestUsbPermission(firstKey, "first"))
            devices[secondKey] = b
            broadcast(Intent(UsbManager.ACTION_USB_DEVICE_ATTACHED), b)
            assertFalse(plugin.requestUsbPermission(secondKey, "other"))
            devices.remove(secondKey)
            broadcast(Intent(UsbManager.ACTION_USB_DEVICE_DETACHED), b)
            verify(exactly = 0) { owner.reportUsbPermission(firstKey, PermissionState.NotApplicable, "") }
            broadcast(Intent(shadowOf(requests.single()).savedIntent), a)
            verify { owner.reportUsbPermission(firstKey, PermissionState.Denied, "first") }

            // Reordering the map cannot cause a retry for A to target B.
            devices.clear()
            devices[secondKey] = b
            devices[firstKey] = a
            broadcast(Intent(UsbManager.ACTION_USB_DEVICE_ATTACHED), b)
            assertTrue(plugin.requestUsbPermission(firstKey, "retry"))
            verify(exactly = 2) { usb.requestPermission(a, any()) }

            devices.remove(firstKey)
            broadcast(Intent(UsbManager.ACTION_USB_DEVICE_DETACHED), a)
            verify { owner.reportUsbPermission(firstKey, PermissionState.NotApplicable, "") }
            verify { owner.reportUsbPermission(secondKey, PermissionState.Missing, "") }
            assertTrue(plugin.requestUsbPermission(secondKey, "replacement"))
            broadcast(Intent(shadowOf(requests[1]).savedIntent), a)
            verify(exactly = 0) { owner.reportUsbPermission(any(), any(), "retry") }
            verify(exactly = 1) { usb.requestPermission(b, any()) }
            assertEquals(3, requests.size)
        } finally {
            plugin.dispose()
        }
    }
}
