package dev.duma.android.hal.contract

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.provider.Settings
import kotlinx.serialization.json.Json

/** Bundle side. Recheck the caller even if a holder passed the controller binder to another app. */
internal class PermissionController(
    private val context: Context,
    private val instance: PluginInstanceProvider,
    private val enforceCaller: () -> Unit,
    private val active: () -> Boolean,
) : IPermissionController.Stub() {
    private fun declares(name: String) = instance.plugin.getPermissionRequirements().any { it.permission == name }

    override fun getRequirementsJson(): String {
        enforceCaller()
        return Json.encodeToString(instance.plugin.getPermissionRequirements())
    }

    override fun preparePermission(permission: String, attempt: String): PendingIntent? {
        enforceCaller()
        if (!active() || !declares(permission)) return null
        return PluginPermissionActivity.prepare(context, permission, attempt)
    }

    override fun specialPermissionState(permission: String): String {
        enforceCaller()
        if (!declares(permission)) return PermissionState.Unknown.name
        val granted = when (permission) {
            Manifest.permission.SYSTEM_ALERT_WINDOW -> Settings.canDrawOverlays(context)
            Manifest.permission.WRITE_SETTINGS -> Settings.System.canWrite(context)
            else -> return PermissionState.Unknown.name
        }
        return if (granted) PermissionState.Granted.name else PermissionState.SettingsRequired.name
    }

    override fun requestUsbPermission(deviceKey: String, attempt: String): Boolean {
        enforceCaller()
        return active() && deviceKey.isNotBlank() && attempt.isNotBlank() &&
            instance.requestUsbPermission(deviceKey, attempt)
    }

    override fun refreshUsbPermission(deviceKey: String) {
        enforceCaller()
        if (active()) instance.refreshUsbPermission(deviceKey)
    }
}
