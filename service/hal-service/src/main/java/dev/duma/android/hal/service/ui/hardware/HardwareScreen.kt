package dev.duma.android.hal.service.ui.hardware

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Error
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Schema
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.components.EmptyState
import dev.duma.android.hal.service.ui.components.ServiceStoppedState
import dev.duma.android.hal.service.ui.shell.Breakpoints

/** Width of the list pane next to the detail pane (spec 5.4). */
val ListPaneWidth = 360.dp

/** Widest the content of a detail pane gets (spec 5.4); it stays at the pane's left edge. */
val DetailPaneMaxWidth = 840.dp

/** From this window width Hardware shows the list and the detail side by side. */
const val ListDetailBreakpoint = Breakpoints.AppBarStatus

/**
 * What a wide window shows in its detail pane: the page the user opened, else the first entry of the
 * tab's list (so the pane is never empty while something exists). Null on a narrow window without a
 * page, and while there is nothing to show.
 */
fun effectiveRef(tab: HardwareTab, top: HardwareRef?, lists: HardwareListsUi?, wide: Boolean): HardwareRef? = when {
    top != null -> top
    !wide || lists == null -> null
    tab == HardwareTab.Plugins -> lists.plugins.sections(PluginFilter.All).firstOrNull()?.items?.firstOrNull()?.let { HardwareRef.Plugin(it.id) }
    else -> lists.interfaces.items.firstOrNull()?.let { HardwareRef.Interface(it.id) }
}

/**
 * The Hardware destination inside the main scaffold. Narrow windows get the list only (a detail page is
 * a full screen of its own, see [HardwareDetailScreen]); wide ones list-detail: 360dp list, divider,
 * detail whose content is left-aligned on one 24dp edge and at most 840dp wide.
 */
@Composable
fun HardwareScreen(
    tab: HardwareTab,
    state: HardwareUiState,
    detail: HardwareDetail,
    selected: HardwareRef?,
    wide: Boolean,
    callbacks: HardwareCallbacks,
    padding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    if (!wide) {
        HardwareListPane(tab, state, selected, callbacks, modifier.fillMaxSize().padding(padding))
        return
    }
    Row(modifier.fillMaxSize().padding(padding)) {
        HardwareListPane(tab, state, selected, callbacks, Modifier.width(ListPaneWidth).fillMaxHeight(), inset = true)
        VerticalDivider()
        // The page's own 16dp content padding plus this 8dp gives the 24dp edge.
        Box(Modifier.weight(1f).fillMaxHeight().padding(start = 8.dp)) {
            HardwareDetailPage(tab, state, detail, callbacks, Modifier.widthIn(max = DetailPaneMaxWidth), titleInPane = true)
        }
    }
}

/** A detail page for [detail], or what explains why there is none. */
@Composable
fun HardwareDetailPage(
    tab: HardwareTab,
    state: HardwareUiState,
    detail: HardwareDetail,
    callbacks: HardwareCallbacks,
    modifier: Modifier = Modifier,
    titleInPane: Boolean,
) {
    when (detail) {
        HardwareDetail.None -> {
            if (state.loaded && state.lists == null) {
                Centered(modifier) { ServiceStoppedState(callbacks.onStart, body = stringResource(R.string.hw_stopped_body)) }
            } else {
                Centered(modifier) {
                    if (tab == HardwareTab.Plugins) {
                        EmptyState(Icons.Outlined.Memory, stringResource(R.string.hw_select_plugin), stringResource(R.string.hw_select_body))
                    } else {
                        EmptyState(Icons.Outlined.Schema, stringResource(R.string.hw_select_interface), stringResource(R.string.hw_select_body))
                    }
                }
            }
        }
        is HardwareDetail.Plugin -> DetailStateContent(
            detail.state, callbacks, modifier,
            titleRes = R.string.hw_plugin_unavailable_title, bodyRes = R.string.hw_plugin_unavailable_body, backRes = R.string.hw_back_to_plugins,
        ) { PluginDetailContent(it, callbacks, modifier, titleInPane) }
        is HardwareDetail.Interface -> DetailStateContent(
            detail.state, callbacks, modifier,
            titleRes = R.string.hw_interface_unavailable_title, bodyRes = R.string.hw_interface_unavailable_body, backRes = R.string.hw_back_to_interfaces,
        ) { InterfaceDetailContent(it, callbacks, modifier, titleInPane) }
    }
}

@Composable
private fun <T> DetailStateContent(
    state: DetailState<T>,
    callbacks: HardwareCallbacks,
    modifier: Modifier,
    titleRes: Int,
    bodyRes: Int,
    backRes: Int,
    content: @Composable (T) -> Unit,
) {
    when (state) {
        DetailState.Loading -> Box(modifier.fillMaxSize())
        DetailState.ServiceStopped -> Centered(modifier) { ServiceStoppedState(callbacks.onStart, body = stringResource(R.string.hw_stopped_body)) }
        // Unknown or gone: the raw id never reaches the title (spec 6.4); say what to do instead.
        DetailState.NotFound -> Centered(modifier) {
            EmptyState(
                Icons.Outlined.Error, stringResource(titleRes), stringResource(bodyRes),
                action = { Button(callbacks.onCloseDetail) { Text(stringResource(backRes)) } },
            )
        }
        is DetailState.Ready -> content(state.value)
    }
}

@Composable
private fun Centered(modifier: Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxSize(), Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { content() }
    }
}

/**
 * A detail page on its own screen (narrow windows): app bar with back arrow and the page's name, no
 * navigation bar. The name comes from the page; while it loads or is gone the generic title is used so
 * a raw id never shows (spec 2.5).
 */
@Composable
fun HardwareDetailScreen(
    detail: HardwareDetail,
    state: HardwareUiState,
    shell: dev.duma.android.hal.service.ui.shell.ShellUiState,
    shellCallbacks: dev.duma.android.hal.service.ui.shell.ShellCallbacks,
    callbacks: HardwareCallbacks,
    modifier: Modifier = Modifier,
    snackbarHostState: androidx.compose.material3.SnackbarHostState = androidx.compose.material3.SnackbarHostState(),
) {
    val (title, icon) = when (detail) {
        is HardwareDetail.Plugin -> ((detail.state as? DetailState.Ready)?.value?.name ?: stringResource(R.string.hw_title_plugin)) to null
        is HardwareDetail.Interface -> {
            val ready = (detail.state as? DetailState.Ready)?.value
            (ready?.name ?: stringResource(R.string.hw_title_interface)) to ready?.let { dev.duma.android.hal.service.ui.components.deviceIcon(it.id) }
        }
        HardwareDetail.None -> "" to null
    }
    androidx.compose.runtime.CompositionLocalProvider(
        dev.duma.android.hal.service.ui.shell.LocalComfortable provides dev.duma.android.hal.service.ui.shell.isComfortable(),
    ) {
        androidx.compose.material3.Scaffold(
            modifier = modifier,
            containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surface,
            topBar = {
                dev.duma.android.hal.service.ui.shell.HalTopBar(title, shell, shellCallbacks, back = callbacks.onBack, titleIcon = icon)
            },
            snackbarHost = { androidx.compose.material3.SnackbarHost(snackbarHostState) },
        ) { padding ->
            HardwareDetailPage(HardwareTab.Plugins.takeIf { detail is HardwareDetail.Plugin } ?: HardwareTab.Interfaces, state, detail, callbacks, Modifier.padding(padding), titleInPane = false)
        }
    }
}
