package dev.duma.android.hal.service.ui.hardware

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.UsbOff
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.components.Status
import dev.duma.android.hal.service.ui.components.StatusLabel

/**
 * Where a page starts: the tab, filter, query and open cards. Real use never sets it (state is the user's);
 * previews and screenshot tests provide it to render a given state without driving the UI.
 */
data class HardwareInitialState(
    val pluginTab: PluginTab = PluginTab.Overview,
    val interfaceTab: InterfaceTab = InterfaceTab.Providers,
    val filter: PluginFilter = PluginFilter.All,
    /** Changes when a link asks for [filter] again, so the list applies it even if the user changed the chips since. */
    val filterNonce: Int = 0,
    val query: String = "",
    val expanded: List<String> = emptyList(),
)

val LocalHardwareInitial = androidx.compose.runtime.staticCompositionLocalOf { HardwareInitialState() }

/** Everything the Hardware screens can ask of their host. Defaults make previews and tests terse. */
data class HardwareCallbacks(
    val onSelectTab: (HardwareTab) -> Unit = {},
    /** A row of a list was picked. */
    val onOpen: (HardwareRef) -> Unit = {},
    /** A link inside a detail page (interface -> plugin, plugin -> interface). */
    val onLink: (HardwareRef) -> Unit = {},
    /** Back arrow of a full-screen detail page. */
    val onBack: () -> Unit = {},
    /** "Back to plugins" of an error page: leave the detail for the list. */
    val onCloseDetail: () -> Unit = {},
    val onStart: () -> Unit = {},
    val onPluginSetting: (pluginId: String, key: String, value: Boolean) -> Unit = { _, _, _ -> },
    val onExperimental: (pluginId: String, enabled: Boolean) -> Unit = { _, _ -> },
    val onKeyboardSettings: () -> Unit = {},
    /** Open the system "App info" page of a plugin app. */
    val onOpenAppInfo: (packageName: String) -> Unit = {},
    val onProviderEnabled: (interfaceId: String, pluginId: String, enabled: Boolean) -> Unit = { _, _, _ -> },
    val onMove: (interfaceId: String, pluginId: String, delta: Int) -> Unit = { _, _, _ -> },
    /** The user picked a row of "Implementation source". */
    val onImplementation: (pluginId: String, choice: ImplementationChoice) -> Unit = { _, _ -> },
)

@Composable
fun sourceText(kind: SourceKind): String = stringResource(
    when (kind) {
        SourceKind.BuiltIn -> R.string.hw_source_builtin
        SourceKind.External -> R.string.hw_source_external
        SourceKind.AppEmbedded -> R.string.hw_source_app_embedded
        SourceKind.Unknown -> R.string.hw_source_unknown
    },
)

@Composable
fun pluginStatusText(status: PluginStatus): String = stringResource(
    when (status) {
        PluginStatus.Active -> R.string.hw_status_active
        PluginStatus.Experimental -> R.string.hw_status_experimental
        PluginStatus.ExperimentalOff -> R.string.hw_status_experimental_off
        PluginStatus.NotConnected -> R.string.hw_status_not_connected
        PluginStatus.NotSupported -> R.string.hw_status_not_supported
        PluginStatus.ContractIgnored -> R.string.hw_status_contract_ignored
        PluginStatus.PermissionMissing -> R.string.permission_missing
        PluginStatus.PermissionPending -> R.string.permission_waiting
        PluginStatus.PermissionDenied -> R.string.permission_denied
        PluginStatus.PermissionBlocked -> R.string.permission_settings_required
        PluginStatus.PermissionTimedOut -> R.string.permission_timed_out
        PluginStatus.DriverError -> R.string.permission_driver_error
    },
)

/** The label of a plugin state. Active has one too; lists leave it out (exceptions only, spec 6.3). */
@Composable
fun PluginStatusLabel(status: PluginStatus, modifier: Modifier = Modifier) {
    val text = pluginStatusText(status)
    when (status) {
        PluginStatus.Active -> StatusLabel(Status.Ok, text, modifier)
        PluginStatus.Experimental -> StatusLabel(Status.Info, text, modifier, icon = Icons.Outlined.Science)
        PluginStatus.ExperimentalOff -> StatusLabel(Status.Neutral, text, modifier, icon = Icons.Outlined.Science)
        PluginStatus.NotConnected -> StatusLabel(Status.Neutral, text, modifier, icon = Icons.Outlined.UsbOff)
        PluginStatus.NotSupported -> StatusLabel(Status.Neutral, text, modifier, icon = Icons.Outlined.Block)
        PluginStatus.PermissionPending, PluginStatus.PermissionMissing -> StatusLabel(Status.Neutral, text, modifier)
        PluginStatus.PermissionDenied, PluginStatus.PermissionBlocked, PluginStatus.PermissionTimedOut, PluginStatus.DriverError,
        PluginStatus.ContractIgnored -> StatusLabel(Status.Warning, text, modifier)
    }
}

@Composable
fun countsText(methods: Int, events: Int): String? {
    val parts = buildList {
        if (methods > 0) add(pluralStringResource(R.plurals.hw_methods_count, methods, methods))
        if (events > 0) add(pluralStringResource(R.plurals.hw_events_count, events, events))
    }
    return parts.joinToString(", ").takeIf { it.isNotEmpty() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LabelRow(
    modifier: Modifier = Modifier,
    verticalAlignmentCenter: Boolean = false,
    content: @Composable () -> Unit,
) {
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = if (verticalAlignmentCenter) androidx.compose.ui.Alignment.CenterVertically else androidx.compose.ui.Alignment.Top,
    ) { content() }
}
