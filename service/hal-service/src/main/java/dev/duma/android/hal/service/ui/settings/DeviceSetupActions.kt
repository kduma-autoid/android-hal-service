package dev.duma.android.hal.service.ui.settings

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import dev.duma.android.hal.service.permissions.DevicePermissions
import dev.duma.android.hal.service.ui.state.SetupRow

/** Guard external links and sharing when kiosk policy or MDM blocks the destination. */
object SystemSettingsLauncher {

    /** Runs [intent]; false when no activity handles it or the launch is refused. */
    fun launch(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK.takeIf { context !is Activity } ?: 0))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}

/** Use the same queue key to request and to skip each built-in action. */
internal val SetupRow.requestKey: String
    get() = when (this) {
        SetupRow.Notifications -> Manifest.permission.POST_NOTIFICATIONS
        SetupRow.Overlay -> Manifest.permission.SYSTEM_ALERT_WINDOW
        SetupRow.KeyboardFilter -> "keyboard"
    }

fun requestSetup(row: SetupRow) {
    DevicePermissions.request(row.requestKey)
}
