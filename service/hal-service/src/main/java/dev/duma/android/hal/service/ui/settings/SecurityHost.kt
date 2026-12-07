package dev.duma.android.hal.service.ui.settings

import android.app.Activity
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.PersistableBundle
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.duma.android.hal.service.R

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/**
 * Puts the device key on the clipboard marked sensitive (`EXTRA_IS_SENSITIVE`, API 33+; older versions
 * use the same extra as a plain key, which keyboards that know it respect). Android 13+ confirms by itself.
 */
fun copySensitive(context: Context, label: String, text: String): Boolean {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText(label, text)
    clip.description.extras = PersistableBundle().apply {
        putBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
    }
    cm.setPrimaryClip(clip)
    return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
}

/**
 * Everything Settings -> Security needs from the window and the clipboard, around the pure [SecurityContent]:
 * the key is masked again whenever the app stops and the window cannot be captured (`FLAG_SECURE`) while it
 * shows, copying uses [copySensitive], and turning super permissions on asks first ([SuperPermissionsDialog]).
 */
@Composable
fun SecurityHost(
    vm: SecurityViewModel,
    showMessage: (String) -> Unit,
    content: @Composable (SecurityUiState, SecurityCallbacks) -> Unit,
) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    var confirmSuper by rememberSaveable { mutableStateOf(false) }
    val copied = stringResource(R.string.settings_sec_key_copied)
    val show = rememberUpdatedState(showMessage)

    LaunchedEffect(Unit) { vm.refresh() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.hideKey() }
    // The view model outlives this screen (it belongs to the activity): leaving Settings must mask the key too,
    // or it would be visible again on return.
    DisposableEffect(vm) { onDispose { vm.hideKey() } }
    val window = context.activity()?.window
    DisposableEffect(state.keyShown, window) {
        // Captured now: when the effect is disposed because the key was hidden, `state.keyShown` already reads false.
        val secured = state.keyShown && window != null
        if (secured) window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if (secured) window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }

    val callbacks = remember(vm) {
        SecurityCallbacks(
            onSuperAllowed = { on -> if (on) confirmSuper = true else vm.setSuperAllowed(false) },
            onDeviceKeyEnabled = vm::setDeviceKeyEnabled,
            onToggleKey = { if (vm.state.value.keyShown) vm.hideKey() else vm.showKey() },
            onCopyKey = { if (copySensitive(context, "HAL Device Key", vm.deviceKeyForCopy())) show.value(copied) },
        )
    }
    content(state, callbacks)
    if (confirmSuper) {
        SuperPermissionsDialog(onConfirm = { confirmSuper = false; vm.setSuperAllowed(true) }, onDismiss = { confirmSuper = false })
    }
}
