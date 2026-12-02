@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.service.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Switch
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.components.BrandTile
import dev.duma.android.hal.service.ui.components.CenteredColumn
import dev.duma.android.hal.service.ui.components.DevBadge
import dev.duma.android.hal.service.ui.components.SectionHeader
import dev.duma.android.hal.service.ui.components.Status
import dev.duma.android.hal.service.ui.components.StatusLabel
import dev.duma.android.hal.service.ui.shell.Breakpoints
import dev.duma.android.hal.service.ui.shell.HalTopBar
import dev.duma.android.hal.service.ui.shell.LocalComfortable
import dev.duma.android.hal.service.ui.shell.ShellCallbacks
import dev.duma.android.hal.service.ui.shell.ShellUiState
import dev.duma.android.hal.service.ui.shell.isComfortable
import dev.duma.android.hal.service.ui.shell.windowWidthDp
import dev.duma.android.hal.service.ui.state.SetupRow
import kotlinx.coroutines.delay

/**
 * Settings (spec 6.9): Device setup, About, web demo and diagnostics. Full screen over the navigation.
 * [highlight] is the row a "Needs attention" link pointed at: scrolled into view and tinted for 2 s.
 * [helpRow] shows the "How to turn it on" sheet.
 */
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    callbacks: SettingsCallbacks,
    shell: ShellUiState,
    shellCallbacks: ShellCallbacks,
    modifier: Modifier = Modifier,
    highlight: SetupRow? = null,
    helpRow: SetupRow? = null,
    packageName: String = "dev.duma.android.hal.service",
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    showSheet: Boolean = true,
) {
    CompositionLocalProvider(LocalComfortable provides isComfortable()) {
        Scaffold(
            modifier = modifier,
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = { HalTopBar(stringResource(R.string.settings_title), shell, shellCallbacks, back = callbacks.onBack) },
            snackbarHost = { SnackbarHost(snackbarHostState) },
        ) { pad ->
            CenteredColumn(840.dp, Modifier.padding(pad)) {
                val rows = state.rows
                val listState = rememberLazyListState()
                var highlighted by remember(highlight) { mutableStateOf(highlight) }
                LaunchedEffect(highlight) {
                    if (highlight != null) {
                        val index = rows.indexOfFirst { it.row == highlight }
                        if (index >= 0) listState.animateScrollToItem(index + 1)
                        delay(2_000)
                        highlighted = null
                    }
                }
                LazyColumn(Modifier.fillMaxSize(), state = listState) {
                    item { SectionHeader(stringResource(R.string.settings_device_setup), top = 8.dp) }
                    rows.forEach { ui ->
                        item(key = ui.row) {
                            SetupRowItem(ui, state, callbacks, highlighted == ui.row)
                        }
                    }
                    item { SectionHeader(stringResource(R.string.settings_widget)) }
                    item { WidgetRequestsRow(state.widgetShowRequests, callbacks.onWidgetShowRequests) }
                    item { SectionHeader(stringResource(R.string.settings_about)) }
                    item { AboutRows(state.about, callbacks) }
                }
            }
        }
        if (helpRow != null && showSheet) {
            HowToSheet(helpRow, packageName, callbacks.onDismissHelp) { callbacks.onTryAgain(helpRow) }
        }
    }
}

private data class SetupTexts(val icon: ImageVector, val title: Int, val okText: Int, val action: Int)

private fun SetupRow.texts() = when (this) {
    SetupRow.Notifications -> SetupTexts(Icons.Outlined.Notifications, R.string.settings_notifications_title, R.string.settings_state_allowed, R.string.settings_action_allow)
    SetupRow.Overlay -> SetupTexts(Icons.Outlined.Layers, R.string.settings_overlay_title, R.string.settings_state_allowed, R.string.settings_action_allow)
    SetupRow.KeyboardFilter -> SetupTexts(Icons.Outlined.Keyboard, R.string.settings_keyboard_title, R.string.settings_state_on, R.string.settings_action_turn_on)
}

@Composable
private fun SetupRowItem(ui: SetupRowUi, state: SettingsUiState, callbacks: SettingsCallbacks, highlighted: Boolean) {
    val t = ui.row.texts()
    val wide = windowWidthDp() >= Breakpoints.AppBarStatus
    val container by animateColorAsState(
        if (highlighted) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        label = "highlight",
    )
    val body = when (ui.row) {
        SetupRow.Notifications -> stringResource(R.string.settings_notifications_body)
        SetupRow.Overlay ->
            if (ui.status == SetupStatus.Restricted) stringResource(R.string.settings_restricted_overlay_body)
            else stringResource(R.string.settings_overlay_body)
        SetupRow.KeyboardFilter -> keyboardBody(state)
    }.let { if (ui.status == SetupStatus.Restricted && ui.row != SetupRow.Overlay) stringResource(R.string.settings_restricted_body) else it }

    val title = stringResource(t.title)
    val button = @Composable {
        FilledTonalButton(
            onClick = { callbacks.onSetup(ui.row) },
            modifier = Modifier.heightIn(min = if (LocalComfortable.current) 56.dp else 40.dp),
        ) { Text(stringResource(t.action)) }
    }
    ListItem(
        modifier = Modifier.defaultMinSize(minHeight = if (LocalComfortable.current) 72.dp else 56.dp),
        colors = ListItemDefaults.colors(containerColor = container),
        leadingContent = { Icon(t.icon, null) },
        headlineContent = { Text(title) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(body)
                // Compact: the action sits under the text so the text keeps the full width.
                if (ui.status == SetupStatus.Missing && !wide) button()
            }
        },
        trailingContent = {
            when (ui.status) {
                SetupStatus.Granted -> StatusLabel(Status.Ok, stringResource(t.okText))
                SetupStatus.Restricted -> StatusLabel(Status.Neutral, stringResource(R.string.settings_restricted), icon = Icons.Outlined.Lock)
                SetupStatus.Missing -> if (wide) button()
            }
        },
    )
    if (ui.status == SetupStatus.Restricted) {
        ListItem(
            modifier = Modifier.clickable(onClickLabel = stringResource(R.string.settings_how_to)) { callbacks.onHowTo(ui.row) },
            colors = ListItemDefaults.colors(containerColor = container),
            leadingContent = { Spacer(Modifier.size(24.dp)) },
            headlineContent = { Text(stringResource(R.string.settings_how_to), color = MaterialTheme.colorScheme.primary) },
            trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
        )
    }
}

/** Privacy switch: the widget shows client names and decisions on the home screen, which may be public. */
@Composable
private fun WidgetRequestsRow(checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        modifier = Modifier
            .defaultMinSize(minHeight = if (LocalComfortable.current) 72.dp else 56.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { Icon(Icons.Outlined.Widgets, null) },
        headlineContent = { Text(stringResource(R.string.settings_widget_requests_title)) },
        supportingContent = { Text(stringResource(R.string.settings_widget_requests_body)) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
    )
}

@Composable
private fun keyboardBody(state: SettingsUiState): String {
    val base = stringResource(R.string.settings_keyboard_body)
    val names = state.keyboardPlugins
    val used = when {
        names.isEmpty() -> ""
        names.size <= 2 -> " " + stringResource(R.string.settings_keyboard_used_by, names.joinToString(", "))
        else -> " " + pluralStringResource(R.plurals.settings_keyboard_used_by_count, names.size, names.size)
    }
    return base + used
}

@Composable
private fun AboutRows(about: AboutInfo, callbacks: SettingsCallbacks) {
    val clear = ListItemDefaults.colors(containerColor = Color.Transparent)
    val comfortable = LocalComfortable.current
    val minRow = Modifier.defaultMinSize(minHeight = if (comfortable) 72.dp else 56.dp)
    Column {
        ListItem(
            colors = clear,
            leadingContent = { BrandTile(size = 40.dp) },
            headlineContent = { Text(stringResource(R.string.shell_app_title)) },
            supportingContent = { Text(stringResource(R.string.settings_about_version, about.version)) },
        )
        val device = stringResource(if (about.variantIsSunmi) R.string.settings_variant_sunmi else R.string.settings_variant_generic)
        val stability = stringResource(if (about.development) R.string.settings_variant_development else R.string.settings_variant_stable)
        ListItem(
            colors = clear,
            overlineContent = { Text(stringResource(R.string.settings_about_build)) },
            headlineContent = { Text(stringResource(R.string.settings_variant_format, device, stability)) },
            trailingContent = { if (about.development) DevBadge() },
        )
        ListItem(
            modifier = minRow.clickable(onClick = callbacks.onOpenWebDemo),
            colors = clear,
            leadingContent = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null) },
            headlineContent = { Text(stringResource(R.string.settings_web_demo)) },
            supportingContent = { Text(stringResource(R.string.settings_web_demo_host)) },
        )
        ListItem(
            modifier = minRow.clickable(onClick = callbacks.onOpenDiagnostics),
            colors = clear,
            leadingContent = { Icon(Icons.Outlined.Description, null) },
            headlineContent = { Text(stringResource(R.string.settings_diagnostics_title)) },
            supportingContent = { Text(stringResource(R.string.settings_diagnostics_body)) },
            trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
        )
    }
}
