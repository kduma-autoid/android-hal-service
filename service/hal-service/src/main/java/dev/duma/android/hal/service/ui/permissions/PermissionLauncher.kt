package dev.duma.android.hal.service.ui.permissions

import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.SYSTEM_ALERT_WINDOW
import android.Manifest.permission.WRITE_SETTINGS
import android.app.ActivityOptions
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.ViewTreeObserver
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.duma.android.hal.contract.PermissionState
import dev.duma.android.hal.contract.PluginPermissionActivity
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.permissions.DevicePermissions
import dev.duma.android.hal.service.permissions.Prompt
import dev.duma.android.hal.service.ui.components.LocalShowMessage
import dev.duma.android.hal.service.ui.onboarding.OnboardingPrefs
import dev.duma.android.hal.service.ui.state.SetupRow

private fun Prompt.settings(): Intent {
    val row = target.row
    val uri = Uri.fromParts("package", row.owner, null)
    return when (row.permission) {
        SYSTEM_ALERT_WINDOW -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, uri)
        WRITE_SETTINGS -> Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, uri)
        "keyboard" -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        POST_NOTIFICATIONS -> if (Build.VERSION.SDK_INT >= 26) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, row.owner)
        } else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri)
        else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri)
    }
}

/** Keep launchers registered across navigation and keyboard-induced Activity recreation. */
@Composable
fun PermissionLauncher(onboarding: Boolean, onRestricted: (SetupRow) -> Unit, onResult: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val view = LocalView.current
    val show = LocalShowMessage.current
    val restricted by rememberUpdatedState(onRestricted)
    val refresh by rememberUpdatedState(onResult)
    var pending by rememberSaveable { mutableStateOf<String?>(null) }

    fun complete(id: String?, state: PermissionState) {
        if (id == null || id != pending) return
        pending = null
        DevicePermissions.result(id, state)
        refresh()
    }

    val runtime = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val data = result.data
        val attempt = data?.getStringExtra(PluginPermissionActivity.EXTRA_ATTEMPT)
        val state = PermissionState.fromWire(data?.getStringExtra(PluginPermissionActivity.EXTRA_STATE))
        complete(attempt ?: pending, if (attempt == null) PermissionState.Missing else state)
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        complete(pending, PermissionState.Missing)
    }

    LifecycleResumeEffect(view, onboarding) {
        val launch: (Prompt) -> Unit = { prompt ->
            pending = prompt.attempt
            try {
                val token = prompt.intent
                if (token == null) settings.launch(prompt.settings()) else {
                    val request = IntentSenderRequest.Builder(token).build()
                    runtime.launch(request, visibleSenderOptions())
                }
            } catch (_: Exception) {
                val setup = when (prompt.target.key) {
                    POST_NOTIFICATIONS -> SetupRow.Notifications
                    SYSTEM_ALERT_WINDOW -> SetupRow.Overlay
                    "keyboard" -> SetupRow.KeyboardFilter
                    else -> null
                }
                if (setup != null) restricted(setup) else show(app.getString(R.string.settings_cant_open))
                complete(prompt.attempt, PermissionState.Restricted)
            }
        }
        fun onFocus() {
            DevicePermissions.focus(app, launch)
            if (onboarding && OnboardingPrefs.claimPrompts(app)) DevicePermissions.beginSetup()
        }
        val focus = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
            if (focused) onFocus() else DevicePermissions.blur(launch)
        }
        view.viewTreeObserver.addOnWindowFocusChangeListener(focus)
        if (view.hasWindowFocus()) onFocus()
        onPauseOrDispose {
            view.viewTreeObserver.removeOnWindowFocusChangeListener(focus)
            DevicePermissions.blur(launch)
        }
    }
}

@Suppress("DEPRECATION")
private fun visibleSenderOptions(): ActivityOptionsCompat? {
    if (Build.VERSION.SDK_INT < 34) return null
    val options = ActivityOptions.makeBasic()
    options.pendingIntentBackgroundActivityStartMode = if (Build.VERSION.SDK_INT >= 36)
        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE else ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
    return object : ActivityOptionsCompat() {
        override fun toBundle() = options.toBundle()
    }
}
