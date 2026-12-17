package dev.duma.android.hal.contract

import kotlinx.serialization.Serializable

/** Names are stable protocol values. Never use the ordinal on the wire. */
enum class PermissionState {
    Granted, Missing, Queued, Pending, Denied, SettingsRequired, TimedOut, Restricted, NotApplicable, Unknown;

    companion object {
        fun fromWire(value: String?): PermissionState = entries.firstOrNull { it.name == value } ?: Unknown
    }
}

enum class UnavailableReason { None, DeviceNotAttached, UsbPermissionPending, UsbPermissionDenied, DriverError }

/** An Android manifest permission used by this plugin. [purpose] is optional detail for the user. */
@Serializable
data class PermissionRequirement(val permission: String, val required: Boolean = false, val purpose: String = "")
