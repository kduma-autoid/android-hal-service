package dev.duma.android.hal.contract

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager

/**
 * The scale and card-reader plugins expose one logical device. Pin that attachment for both
 * permission checks and I/O even if Android changes the order of its device map. Only a detach
 * of the selected device can switch the driver to another matching unit.
 */
class UsbDeviceSelection(private val accepts: (UsbDevice) -> Boolean) {
    @Volatile private var selected: UsbDevice? = null

    fun first(usb: UsbManager?, excluding: UsbDevice? = null): UsbDevice? =
        usb?.deviceList?.values?.filter { accepts(it) && !it.sameAs(excluding) }?.minByOrNull { it.deviceName }

    fun current(usb: UsbManager?): UsbDevice? {
        val expected = selected ?: return null
        return usb?.deviceList?.values?.firstOrNull { it.sameAs(expected) && accepts(it) }
    }

    /** Selection changes run on the plugin's lifecycle and receiver thread. */
    fun attach(device: UsbDevice): Boolean {
        if (selected != null || !accepts(device)) return false
        selected = device
        return true
    }

    fun detach(device: UsbDevice): Boolean {
        if (!device.sameAs(selected)) return false
        selected = null
        return true
    }

    fun clear() {
        selected = null
    }

    private fun UsbDevice.sameAs(other: UsbDevice?) =
        other != null && deviceName == other.deviceName && deviceId == other.deviceId
}
