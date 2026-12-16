package dev.duma.android.hal.service.ui.hardware

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.duma.android.hal.service.ui.shell.AppNavState
import dev.duma.android.hal.service.ui.shell.ShellCallbacks
import dev.duma.android.hal.service.ui.shell.ShellUiState
import dev.duma.android.hal.service.ui.shell.windowWidthDp

/** The system App info page of [packageName]; nothing happens when the device has no such screen. */
private fun openAppInfo(context: android.content.Context, packageName: String) {
    val intent = android.content.Intent(
        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        android.net.Uri.fromParts("package", packageName, null),
    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    try { context.startActivity(intent) } catch (_: android.content.ActivityNotFoundException) { }
}

@Composable
private fun rememberHardwareCallbacks(
    nav: AppNavState,
    vm: HardwareViewModel,
    onStart: () -> Unit,
    onKeyboardSettings: () -> Unit,
): HardwareCallbacks {
    val start = rememberUpdatedState(onStart)
    val keyboard = rememberUpdatedState(onKeyboardSettings)
    val context = LocalContext.current
    return remember(nav, vm) {
        HardwareCallbacks(
            onSelectTab = nav::selectHardwareTab,
            onOpen = nav::showHardware,
            onLink = nav::pushHardware,
            onBack = { nav.goBack(wide = false) },
            onCloseDetail = { nav.selectHardwareTab(nav.hardwareTop?.tab ?: nav.hardwareTab) },
            onStart = { start.value() },
            onPluginSetting = vm::setPluginSetting,
            onExperimental = vm::setExperimental,
            onKeyboardSettings = { keyboard.value() },
            onOpenAppInfo = { pkg -> openAppInfo(context, pkg) },
            onProviderEnabled = vm::setProviderEnabled,
            onMove = vm::moveProvider,
            onImplementation = vm::setImplementation,
        )
    }
}

/** The Hardware destination in the main scaffold: list on narrow windows, list-detail on wide ones. */
@Composable
fun HardwareListHost(
    nav: AppNavState,
    vm: HardwareViewModel,
    padding: PaddingValues,
    onStart: () -> Unit,
    onKeyboardSettings: () -> Unit,
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val detail by vm.detail.collectAsStateWithLifecycle()
    val wide = windowWidthDp() >= ListDetailBreakpoint
    val ref = effectiveRef(nav.hardwareTab, nav.hardwareTop, state.lists, wide).takeIf { wide }
    LaunchedEffect(ref) { vm.show(ref) }
    DisposableEffect(vm) { onDispose { vm.show(null) } }
    HardwareScreen(
        tab = nav.hardwareTab, state = state, detail = detail, selected = ref, wide = wide,
        callbacks = rememberHardwareCallbacks(nav, vm, onStart, onKeyboardSettings), padding = padding,
    )
}

/** A detail page on its own screen, for narrow windows. */
@Composable
fun HardwareDetailHost(
    nav: AppNavState,
    vm: HardwareViewModel,
    shell: ShellUiState,
    shellCallbacks: ShellCallbacks,
    snackbarHostState: SnackbarHostState,
    onStart: () -> Unit,
    onKeyboardSettings: () -> Unit,
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val detail by vm.detail.collectAsStateWithLifecycle()
    val top = nav.hardwareTop
    LaunchedEffect(top) { vm.show(top) }
    DisposableEffect(vm) { onDispose { vm.show(null) } }
    HardwareDetailScreen(
        detail = detail, state = state, shell = shell, shellCallbacks = shellCallbacks,
        callbacks = rememberHardwareCallbacks(nav, vm, onStart, onKeyboardSettings),
        snackbarHostState = snackbarHostState,
    )
}
