package dev.duma.android.hal.plugins.newland.nls

import android.content.SharedPreferences
import android.hardware.usb.UsbDevice

/** One scanner's values from before HAL's changes, in [prefs] under its `vid:pid:serial`. */
class NlsPrefsSnapshotStore(private val prefs: SharedPreferences, private val id: String) : NlsController.SnapshotStore {
    constructor(prefs: SharedPreferences, device: UsbDevice) : this(prefs, idOf(device))

    override fun load(): Map<String, Int> = prefs.getString(id, null).orEmpty().split(',').mapNotNull {
        val (key, value) = it.split('=').takeIf { parts -> parts.size == 2 } ?: return@mapNotNull null
        value.toIntOrNull()?.let { int -> key to int }
    }.toMap()

    override fun save(values: Map<String, Int>) {
        prefs.edit().putString(id, values.entries.joinToString(",") { "${it.key}=${it.value}" }).commit()
    }

    override fun clear() {
        prefs.edit().remove(id).commit()
    }

    companion object {
        /** The serial number Android read at enumeration; never a new string-descriptor request (NS021 hangs on some). */
        fun idOf(device: UsbDevice): String =
            "${device.vendorId}:${device.productId}:${runCatching { device.serialNumber }.getOrNull()}"
    }
}
