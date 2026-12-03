@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.service.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.VerticalDivider
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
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
 * Settings (round 9, 7A): a hub of five groups, each row with a summary of its state. A phone shows the hub, or one
 * group's page when [group] is set; from [Breakpoints.AppBarStatus] up both are on screen, the hub as a 360dp list
 * and the selected group (default Device and permissions) beside it. Full screen over the navigation.
 * [highlight] is the row a "Needs attention" link pointed at: scrolled into view and tinted for 2 s.
 * [helpRow] shows the "How to turn it on" sheet.
 */
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    security: SecurityUiState,
    callbacks: SettingsCallbacks,
    securityCallbacks: SecurityCallbacks,
    shell: ShellUiState,
    shellCallbacks: ShellCallbacks,
    modifier: Modifier = Modifier,
    group: SettingsGroup? = null,
    highlight: SetupRow? = null,
    helpRow: SetupRow? = null,
    packageName: String = "dev.duma.android.hal.service",
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    showSheet: Boolean = true,
) {
    val wide = windowWidthDp() >= Breakpoints.AppBarStatus
    val groups = SettingsGroup.visible(state.about.development)
    // A phone with a group open is on that group's page; a wide window always shows one.
    val page = group?.takeIf { it in groups } ?: if (wide) groups.first() else null
    CompositionLocalProvider(LocalComfortable provides isComfortable()) {
        Scaffold(
            modifier = modifier,
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                HalTopBar(
                    if (!wide && page != null) stringResource(page.title()) else stringResource(R.string.settings_title),
                    shell, shellCallbacks, back = callbacks.onBack,
                )
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
        ) { pad ->
            if (wide) {
                Row(Modifier.padding(pad).fillMaxSize()) {
                    Column(Modifier.width(SettingsListPaneWidth).fillMaxHeight()) {
                        SettingsHub(groups, page, state, security, callbacks, inset = true)
                    }
                    VerticalDivider()
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        if (page != null) {
                            SettingsPage(page, state, security, callbacks, securityCallbacks, highlight, titleInPane = true, Modifier.widthIn(max = 840.dp))
                        }
                    }
                }
            } else if (page == null) {
                SettingsHub(groups, null, state, security, callbacks, inset = false, Modifier.padding(pad))
            } else {
                SettingsPage(page, state, security, callbacks, securityCallbacks, highlight, titleInPane = false, Modifier.padding(pad))
            }
        }
        if (helpRow != null && showSheet) {
            HowToSheet(helpRow, packageName, callbacks.onDismissHelp) { callbacks.onTryAgain(helpRow) }
        }
    }
}

/** Width of the hub next to the page on a wide window, as the list panes of Hardware and Access. */
val SettingsListPaneWidth = 360.dp

private fun SettingsGroup.title(): Int = when (this) {
    SettingsGroup.DeviceSetup -> R.string.settings_group_device
    SettingsGroup.Security -> R.string.settings_group_security
    SettingsGroup.Widget -> R.string.settings_group_widget
    SettingsGroup.Developer -> R.string.settings_group_developer
    SettingsGroup.About -> R.string.settings_about
}

private fun SettingsGroup.icon(): ImageVector = when (this) {
    SettingsGroup.DeviceSetup -> Icons.Outlined.PhoneAndroid
    SettingsGroup.Security -> Icons.Outlined.Shield
    SettingsGroup.Widget -> Icons.Outlined.Widgets
    SettingsGroup.Developer -> Icons.Outlined.Code
    SettingsGroup.About -> Icons.Outlined.Info
}

@Composable
private fun SettingsGroup.summary(state: SettingsUiState, security: SecurityUiState): String {
    val on = stringResource(R.string.settings_on_short)
    val off = stringResource(R.string.settings_off_short)
    return when (this) {
        SettingsGroup.DeviceSetup ->
            if (state.missing == 0) stringResource(R.string.settings_summary_device_ok)
            else pluralStringResource(R.plurals.settings_summary_device_missing, state.missing, state.missing)
        SettingsGroup.Security -> stringResource(R.string.settings_summary_security, if (security.superAllowed) on else off, if (security.deviceKeyEnabled) on else off)
        SettingsGroup.Widget -> stringResource(R.string.settings_summary_widget, if (state.widgetShowRequests) on else off)
        SettingsGroup.Developer ->
            stringResource(if (state.serverNetwork) R.string.settings_dev_summary_network else R.string.settings_dev_summary_local, state.serverPort)
        SettingsGroup.About -> state.about.version
    }
}

@Composable
private fun SettingsHub(
    groups: List<SettingsGroup>,
    selected: SettingsGroup?,
    state: SettingsUiState,
    security: SecurityUiState,
    callbacks: SettingsCallbacks,
    inset: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
        groups.forEach { g ->
            val isSelected = selected == g && inset
            val title = stringResource(g.title())
            ListItem(
                modifier = Modifier
                    .then(if (inset) Modifier.padding(horizontal = 8.dp).clip(MaterialTheme.shapes.large) else Modifier)
                    .defaultMinSize(minHeight = if (LocalComfortable.current) 72.dp else 56.dp)
                    .clickable(onClickLabel = stringResource(R.string.settings_group_open, title)) { callbacks.onSelectGroup(g) },
                colors = ListItemDefaults.colors(
                    containerColor = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                ),
                leadingContent = { Icon(g.icon(), null) },
                headlineContent = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (g == SettingsGroup.Developer) DevBadge()
                    }
                },
                supportingContent = { Text(g.summary(state, security), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                trailingContent = if (inset) null else ({ Icon(Icons.Outlined.ChevronRight, null) }),
            )
        }
    }
}

/** One group's content. [titleInPane] repeats the group's name as a heading (the app bar names it on a phone). */
@Composable
private fun SettingsPage(
    group: SettingsGroup,
    state: SettingsUiState,
    security: SecurityUiState,
    callbacks: SettingsCallbacks,
    securityCallbacks: SecurityCallbacks,
    highlight: SetupRow?,
    titleInPane: Boolean,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    var highlighted by remember(highlight) { mutableStateOf(highlight) }
    val rows = state.rows
    LaunchedEffect(highlight, group) {
        if (highlight != null && group == SettingsGroup.DeviceSetup) {
            val index = rows.indexOfFirst { it.row == highlight }
            if (index >= 0) listState.animateScrollToItem(index + if (titleInPane) 1 else 0)
            delay(2_000)
            highlighted = null
        }
    }
    LazyColumn(modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 16.dp)) {
        if (titleInPane) {
            item(key = "title") {
                Text(
                    stringResource(group.title()),
                    Modifier.padding(horizontal = 24.dp, vertical = 16.dp).semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall,
                )
            }
        }
        when (group) {
            SettingsGroup.DeviceSetup -> rows.forEach { ui ->
                item(key = ui.row) { SetupRowItem(ui, state, callbacks, highlighted == ui.row) }
            }
            SettingsGroup.Security -> item(key = "security") { SecurityContent(security, securityCallbacks) }
            SettingsGroup.Widget -> {
                item(key = "widget-requests") { WidgetRequestsRow(state.widgetShowRequests, callbacks.onWidgetShowRequests) }
                item(key = "tile") { TileInfoRow() }
            }
            SettingsGroup.Developer -> item(key = "developer") { DeveloperRows(state, callbacks) }
            SettingsGroup.About -> item(key = "about") { AboutRows(state.about, callbacks) }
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

/** Information only: the tile is added from the system's Quick Settings editor, not from the app. */
@Composable
private fun TileInfoRow() {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { Icon(Icons.Outlined.Dashboard, null) },
        headlineContent = { Text(stringResource(R.string.settings_tile_title)) },
        supportingContent = { Text(stringResource(R.string.settings_tile_body)) },
    )
}

/** Server settings (a screen of its own) and the API documentation; development builds only. */
@Composable
private fun DeveloperRows(state: SettingsUiState, callbacks: SettingsCallbacks) {
    val clear = ListItemDefaults.colors(containerColor = Color.Transparent)
    val minRow = Modifier.defaultMinSize(minHeight = if (LocalComfortable.current) 72.dp else 56.dp)
    Column {
        ListItem(
            modifier = minRow.clickable(onClick = callbacks.onOpenServerSettings),
            colors = clear,
            leadingContent = { Icon(Icons.Outlined.Tune, null) },
            headlineContent = { Text(stringResource(R.string.settings_server_title)) },
            supportingContent = {
                Text(stringResource(if (state.serverNetwork) R.string.settings_dev_summary_network else R.string.settings_dev_summary_local, state.serverPort))
            },
            trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
        )
        ListItem(
            modifier = minRow.clickable(onClick = callbacks.onOpenApiDocs),
            colors = clear,
            leadingContent = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null) },
            headlineContent = { Text(stringResource(R.string.settings_api_docs_title)) },
            supportingContent = { Text(stringResource(R.string.settings_api_docs_body)) },
        )
    }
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
            modifier = minRow.clickable(onClick = callbacks.onOpenDiagnostics),
            colors = clear,
            leadingContent = { Icon(Icons.Outlined.Description, null) },
            headlineContent = { Text(stringResource(R.string.settings_diagnostics_title)) },
            supportingContent = { Text(stringResource(R.string.settings_diagnostics_body)) },
            trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
        )
    }
}
