package dev.duma.android.hal.service.ui.connections

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.shell.AppNavState
import dev.duma.android.hal.service.ui.shell.Screen
import dev.duma.android.hal.service.ui.shell.ShellCallbacks
import dev.duma.android.hal.service.ui.shell.ShellUiState

/** The Connections destination inside the main scaffold, with the HTTP endpoints sheet. */
@Composable
fun ConnectionsListHost(
    nav: AppNavState,
    vm: ConnectionsViewModel,
    padding: PaddingValues,
    onStart: () -> Unit,
    onOpenWebDemo: () -> Unit,
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    var sheet by rememberSaveable { mutableStateOf(false) }
    val start = rememberUpdatedState(onStart)
    val demo = rememberUpdatedState(onOpenWebDemo)
    val callbacks = remember(nav, vm) {
        ConnectionsCallbacks(
            onStart = { start.value() },
            onToggle = vm::toggle,
            onOpenEndpoints = { sheet = true },
            onOpenBroadcast = { nav.push(Screen.BroadcastEvents) },
            onOpenServerSettings = { nav.push(Screen.ServerSettings) },
            onOpenWebDemo = { demo.value() },
        )
    }
    ConnectionsScreen(state, callbacks, padding)
    if (sheet) HttpEndpointsSheet(state.httpBaseUrl, onDismiss = { sheet = false })
}

@Composable
fun BroadcastEventsHost(
    nav: AppNavState,
    vm: ConnectionsViewModel,
    shell: ShellUiState,
    shellCallbacks: ShellCallbacks,
    snackbarHostState: SnackbarHostState,
    onStart: () -> Unit,
) {
    val state by vm.broadcast.collectAsStateWithLifecycle()
    val start = rememberUpdatedState(onStart)
    BroadcastEventsScreen(
        state, shell, shellCallbacks,
        BroadcastCallbacks(onBack = { nav.back() }, onStart = { start.value() }, onMaster = vm::setBroadcastMaster, onEvent = vm::setBroadcastEvent),
        snackbarHostState = snackbarHostState,
    )
}

@Composable
fun ServerSettingsHost(
    nav: AppNavState,
    vm: ConnectionsViewModel,
    shell: ShellUiState,
    shellCallbacks: ShellCallbacks,
    snackbarHostState: SnackbarHostState,
) {
    val state by vm.server.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.openServerSettings() }
    ServerSettingsScreen(
        state, shell, shellCallbacks,
        ServerSettingsCallbacks(
            onBack = { nav.back() }, onCustomPort = vm::setCustomPort, onPortText = vm::setPortText, onLan = vm::setLan, onSave = vm::saveServer,
        ),
        snackbarHostState = snackbarHostState,
    )
}

/** Shows what the Connections view model reports once; leaves Server settings after a save. */
@Composable
fun ConnectionsMessages(vm: ConnectionsViewModel, nav: AppNavState, showMessage: (String) -> Unit) {
    val context = LocalContext.current
    val show = rememberUpdatedState(showMessage)
    LaunchedEffect(vm) {
        vm.messages.collect { m ->
            show.value(
                when (m) {
                    is ConnectionsMessage.ToggleFailed -> context.getString(R.string.conn_toggle_failed, m.name)
                    ConnectionsMessage.BroadcastFailed -> context.getString(R.string.conn_broadcast_failed)
                    ConnectionsMessage.SaveFailed -> context.getString(R.string.conn_save_failed)
                    ConnectionsMessage.SavedRestarting -> context.getString(R.string.conn_saved_restarting)
                },
            )
            if (m == ConnectionsMessage.SavedRestarting && nav.top == Screen.ServerSettings) nav.back()
        }
    }
}
