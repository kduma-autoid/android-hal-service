package dev.duma.android.hal.service.ui.settings

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.ActivityCompat
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.components.LocalShowMessage
import dev.duma.android.hal.service.ui.state.SetupRow

/** Opens the Android screens behind the Device setup rows. Every call is guarded (kiosk/MDM, improvement #4). */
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

    fun overlay(context: Context) =
        launch(context, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))

    fun accessibility(context: Context) = launch(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    fun appNotifications(context: Context) = launch(
        context,
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Returns the click handler for a Device setup row, shared by Settings and Onboarding. Notifications use
 * the runtime permission dialog; after a permanent denial (no dialog shown any more) it falls back to the
 * app's notification settings. A launch that fails calls [onRestricted] and shows a snackbar.
 */
@Composable
fun rememberDeviceSetupActions(onRestricted: (SetupRow) -> Unit, onResult: () -> Unit = {}): (SetupRow) -> Unit {
    val context = LocalContext.current
    val show = LocalShowMessage.current
    val cantOpen = stringResource(R.string.settings_cant_open)
    val restricted = rememberUpdatedState(onRestricted)
    val result = rememberUpdatedState(onResult)

    fun failed(row: SetupRow) {
        restricted.value(row)
        show(cantOpen)
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val activity = context.findActivity()
        if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && activity != null &&
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
        ) {
            // Denied for good: Android won't show the dialog again, so send the user to the settings page.
            if (!SystemSettingsLauncher.appNotifications(context)) failed(SetupRow.Notifications)
        }
        result.value()
    }

    return remember(context) {
        { row: SetupRow ->
            when (row) {
                SetupRow.Notifications ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        try {
                            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } catch (_: ActivityNotFoundException) {
                            failed(row)
                        }
                    } else if (!SystemSettingsLauncher.appNotifications(context)) failed(row)
                SetupRow.Overlay -> if (!SystemSettingsLauncher.overlay(context)) failed(row)
                SetupRow.KeyboardFilter -> if (!SystemSettingsLauncher.accessibility(context)) failed(row)
            }
        }
    }
}
