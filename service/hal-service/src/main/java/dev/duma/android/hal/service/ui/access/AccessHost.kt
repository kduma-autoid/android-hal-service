package dev.duma.android.hal.service.ui.access

import android.app.Activity
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.PersistableBundle
import android.view.WindowManager
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.shell.AppNavState
import dev.duma.android.hal.service.ui.shell.ShellCallbacks
import dev.duma.android.hal.service.ui.shell.ShellUiState
import kotlinx.coroutines.delay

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

@Composable
private fun rememberAccessCallbacks(
    nav: AppNavState,
    vm: AccessViewModel,
    onStart: () -> Unit,
    onOpenDeviceSetup: () -> Unit,
    onSuper: (Boolean) -> Unit,
    onToggleKey: () -> Unit,
    onCopyKey: () -> Unit,
): AccessCallbacks {
    val start = rememberUpdatedState(onStart)
    val setup = rememberUpdatedState(onOpenDeviceSetup)
    val superCb = rememberUpdatedState(onSuper)
    val toggle = rememberUpdatedState(onToggleKey)
    val copy = rememberUpdatedState(onCopyKey)
    return remember(nav, vm) {
        AccessCallbacks(
            onSelectTab = nav::selectAccessTab,
            onOpenToken = { nav.showAccess(AccessRef.Token(it)) },
            onOpenRequest = { nav.showAccess(AccessRef.Request(it)) },
            onFilter = nav::filterRequests,
            onRevoke = vm::requestRevoke,
            onStart = { start.value() },
            onBack = { nav.closeAccess() },
            onCloseDetail = nav::closeAccess,
            onSuperAllowed = { superCb.value(it) },
            onDeviceKeyEnabled = vm::setDeviceKeyEnabled,
            onToggleKey = { toggle.value() },
            onCopyKey = { copy.value() },
            onOpenDeviceSetup = { setup.value() },
        )
    }
}

/** The Access destination in the main scaffold: tabs, and list-detail for Tokens and Requests on wide windows. */
@Composable
fun AccessListHost(
    nav: AppNavState,
    vm: AccessViewModel,
    padding: PaddingValues,
    wide: Boolean,
    showMessage: (String) -> Unit,
    onStart: () -> Unit,
    onOpenDeviceSetup: () -> Unit,
) {
    val context = LocalContext.current
    val tokens by vm.tokens.collectAsStateWithLifecycle()
    val requests by vm.requests.collectAsStateWithLifecycle()
    val signIn by vm.signIn.collectAsStateWithLifecycle()
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(30_000); value = System.currentTimeMillis() } }
    var confirmSuper by rememberSaveable { mutableStateOf(false) }
    var previous by remember { mutableStateOf<List<TokenUi>?>(null) }
    val copied = stringResource(R.string.access_si_key_copied)

    LaunchedEffect(Unit) { vm.refreshSignIn() }
    // The key is masked again whenever the app goes to the background, and the window cannot be captured while it shows.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.hideKey() }
    val window = context.activity()?.window
    DisposableEffect(signIn.keyShown, window) {
        if (signIn.keyShown) window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if (signIn.keyShown) window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }

    val effective = effectiveAccessRef(nav.accessTab, nav.accessOpened, tokens, requests, nav.requestFilter, previous)
    val readyTokens = (tokens as? TokensUiState.Ready)?.items
    LaunchedEffect(readyTokens) { previous = readyTokens }
    // A revoked selection hands over to its neighbour for good, so the pane does not jump when the list changes again.
    LaunchedEffect(effective) {
        if (wide && nav.accessOpened != null && effective != null && effective != nav.accessOpened) nav.showAccess(effective)
    }

    val callbacks = rememberAccessCallbacks(
        nav, vm, onStart, onOpenDeviceSetup,
        onSuper = { on -> if (on) confirmSuper = true else vm.setSuperAllowed(false) },
        onToggleKey = { if (vm.signIn.value.keyShown) vm.hideKey() else vm.showKey() },
        onCopyKey = { if (copySensitive(context, "HAL Device Key", vm.deviceKeyForCopy())) showMessage(copied) },
    )
    AccessScreen(
        tab = nav.accessTab, tokens = tokens, requests = requests, signIn = signIn, filter = nav.requestFilter,
        selected = effective.takeIf { wide }, wide = wide, now = now, callbacks = callbacks, padding = padding,
    )
    if (confirmSuper) {
        SuperPermissionsDialog(onConfirm = { confirmSuper = false; vm.setSuperAllowed(true) }, onDismiss = { confirmSuper = false })
    }
}

/** A token or request detail on its own screen, for narrow windows. */
@Composable
fun AccessDetailHost(
    nav: AppNavState,
    vm: AccessViewModel,
    shell: ShellUiState,
    shellCallbacks: ShellCallbacks,
    snackbarHostState: SnackbarHostState,
    onStart: () -> Unit,
    onOpenDeviceSetup: () -> Unit,
) {
    val tokens by vm.tokens.collectAsStateWithLifecycle()
    val requests by vm.requests.collectAsStateWithLifecycle()
    val ref = nav.accessOpened ?: return
    val callbacks = rememberAccessCallbacks(nav, vm, onStart, onOpenDeviceSetup, {}, {}, {})
    AccessDetailScreen(ref, tokens, requests, shell, shellCallbacks, callbacks, snackbarHostState = snackbarHostState)
}

/** The revoke confirmation, shared by the list (swipe, custom action) and the detail's button. */
@Composable
fun AccessDialogs(vm: AccessViewModel) {
    val pending by vm.pendingRevoke.collectAsStateWithLifecycle()
    val tokens by vm.tokens.collectAsStateWithLifecycle()
    val id = pending ?: return
    val name = (tokens as? TokensUiState.Ready)?.items?.firstOrNull { it.id == id }?.name
    if (name == null) {
        LaunchedEffect(id) { vm.dismissRevoke() }
        return
    }
    RevokeDialog(name, onConfirm = vm::confirmRevoke, onDismiss = vm::dismissRevoke)
}

/** Snackbars for revoke results; a token revoked from its own full-screen detail returns to the list. */
@Composable
fun AccessMessages(vm: AccessViewModel, nav: AppNavState, wide: Boolean, showMessage: (String) -> Unit) {
    val context = LocalContext.current
    val show = rememberUpdatedState(showMessage)
    val isWide = rememberUpdatedState(wide)
    LaunchedEffect(vm) {
        vm.messages.collect { m ->
            when (m) {
                is AccessMessage.Revoked -> {
                    if (!isWide.value && (nav.accessOpened as? AccessRef.Token)?.id == m.id) nav.closeAccess()
                    show.value(context.getString(R.string.access_revoked, m.name))
                }
                is AccessMessage.RevokeFailed -> show.value(context.getString(R.string.access_revoke_failed, m.name))
            }
        }
    }
}
