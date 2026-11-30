@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.service.ui.connections

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.CellTower
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Http
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.components.CenteredColumn
import dev.duma.android.hal.service.ui.components.DevBadge
import dev.duma.android.hal.service.ui.components.EmptyState
import dev.duma.android.hal.service.ui.components.SectionHeader
import dev.duma.android.hal.service.ui.components.ServiceStoppedState
import dev.duma.android.hal.service.ui.components.Status
import dev.duma.android.hal.service.ui.components.StatusLabel
import dev.duma.android.hal.service.ui.shell.Breakpoints
import dev.duma.android.hal.service.ui.shell.LocalComfortable
import dev.duma.android.hal.service.ui.shell.windowWidthDp

/** Widest the two-column Connections layout gets (spec 6.2, expanded). */
private val MaxWidth = 1040.dp

/**
 * Connections (spec 6.2): transports split into Commands and Events, the toggles that exist, and in
 * development builds the Development section. One column below 840dp; from there two cards side by side.
 * While the service is stopped the lists are replaced by [ServiceStoppedState], but the Development rows
 * stay: a bad port is fixed there, and it is why the service may not start.
 */
@Composable
fun ConnectionsScreen(
    state: ConnectionsUiState,
    callbacks: ConnectionsCallbacks,
    padding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val wide = windowWidthDp() >= Breakpoints.AppBarStatus
    Box(modifier.fillMaxSize().padding(padding)) {
        when {
            !state.loaded -> Unit
            wide && state.running && !state.isEmpty -> CenteredColumn(MaxWidth) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        OutlinedCard(Modifier.weight(1f).fillMaxHeight()) {
                            Column(Modifier.padding(bottom = 8.dp)) {
                                SectionHeader(stringResource(R.string.conn_commands), top = 16.dp)
                                Hint(stringResource(R.string.conn_commands_hint))
                                state.commands.forEach { TransportRow(it, state, callbacks, commands = true) }
                            }
                        }
                        OutlinedCard(Modifier.weight(1f).fillMaxHeight()) {
                            Column(Modifier.padding(bottom = 8.dp)) {
                                SectionHeader(stringResource(R.string.conn_events), top = 16.dp)
                                Hint(stringResource(R.string.conn_events_hint))
                                state.events.forEach { TransportRow(it, state, callbacks, commands = false) }
                            }
                        }
                    }
                    if (state.development) {
                        OutlinedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(bottom = 8.dp)) {
                                SectionHeader(stringResource(R.string.conn_development), top = 16.dp) { DevBadge() }
                                DevelopmentRows(state, callbacks)
                            }
                        }
                    }
                }
            }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                when {
                    !state.running -> item {
                        ServiceStoppedState(callbacks.onStart, Modifier.padding(vertical = 24.dp), body = stringResource(R.string.conn_stopped_body))
                    }
                    state.isEmpty -> item {
                        EmptyState(Icons.Outlined.Lan, stringResource(R.string.conn_empty_title), stringResource(R.string.conn_empty_body))
                    }
                    else -> {
                        if (state.commands.isNotEmpty()) {
                            item { SectionHeader(stringResource(R.string.conn_commands), top = 8.dp) }
                            state.commands.forEach { row -> item(key = "c-${row.id}") { TransportRow(row, state, callbacks, commands = true) } }
                        }
                        if (state.events.isNotEmpty()) {
                            item { SectionHeader(stringResource(R.string.conn_events)) }
                            state.events.forEach { row -> item(key = "e-${row.id}") { TransportRow(row, state, callbacks, commands = false) } }
                        }
                    }
                }
                if (state.development) {
                    item { SectionHeader(stringResource(R.string.conn_development)) { DevBadge() } }
                    item { Column { DevelopmentRows(state, callbacks) } }
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) =
    Text(text, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun DevelopmentRows(state: ConnectionsUiState, callbacks: ConnectionsCallbacks) {
    val summary = if (state.server.networkAccess) R.string.conn_server_summary_network else R.string.conn_server_summary_local
    ListItem(
        modifier = Modifier.rowHeight().clickable(onClick = callbacks.onOpenServerSettings),
        colors = transparent(),
        leadingContent = { Icon(Icons.Outlined.Tune, null) },
        headlineContent = { Text(stringResource(R.string.conn_server_settings)) },
        supportingContent = { Text(stringResource(summary, state.server.port)) },
        trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
    )
    ListItem(
        modifier = Modifier.rowHeight().clickable(onClick = callbacks.onOpenWebDemo),
        colors = transparent(),
        leadingContent = { Icon(Icons.Outlined.OpenInNew, null) },
        headlineContent = { Text(stringResource(R.string.conn_web_demo)) },
        supportingContent = { Text(stringResource(R.string.conn_web_demo_host)) },
    )
}

@Composable
private fun transparent() = ListItemDefaults.colors(containerColor = Color.Transparent)

@Composable
private fun Modifier.rowHeight(): Modifier = defaultMinSize(minHeight = if (LocalComfortable.current) 72.dp else 56.dp)

private fun TransportKind.icon(): ImageVector = when (this) {
    TransportKind.Aidl -> Icons.Outlined.Link
    TransportKind.WebSocket -> Icons.Outlined.SwapHoriz
    TransportKind.Http -> Icons.Outlined.Http
    TransportKind.Intent -> Icons.AutoMirrored.Outlined.Send
    TransportKind.Broadcast -> Icons.Outlined.CellTower
    TransportKind.Other -> Icons.Outlined.Lan
}

@Composable
private fun transportName(row: TransportRowUi): String = when (row.kind) {
    TransportKind.Aidl -> stringResource(R.string.conn_t_aidl)
    TransportKind.WebSocket -> stringResource(R.string.conn_t_ws)
    TransportKind.Http -> stringResource(R.string.conn_t_http)
    TransportKind.Intent -> stringResource(R.string.conn_t_intent)
    TransportKind.Broadcast -> stringResource(R.string.conn_t_broadcast)
    TransportKind.Other -> row.displayName
}

private fun join(context: List<String>) = context.joinToString(" · ")

/** Status line under a transport's name. */
@Composable
private fun supporting(row: TransportRowUi, state: ConnectionsUiState, commands: Boolean): String {
    val always = stringResource(R.string.conn_always_on)
    val status = stringResource(
        when {
            row.toggleable && !row.enabled -> R.string.conn_off
            row.running -> R.string.conn_running
            else -> R.string.conn_stopped
        },
    )
    return when {
        row.kind == TransportKind.Broadcast ->
            join(listOf(status, pluralStringResource(R.plurals.conn_events_selected, state.broadcastSelected, state.broadcastSelected)))
        row.kind == TransportKind.Aidl && commands -> join(listOf(stringResource(R.string.conn_t_aidl_apps), always))
        row.kind == TransportKind.Http -> row.url.orEmpty()
        row.kind == TransportKind.WebSocket && commands -> join(listOfNotNull(row.url, always))
        row.toggleable -> status
        else -> always
    }
}

@Composable
private fun TransportRow(row: TransportRowUi, state: ConnectionsUiState, callbacks: ConnectionsCallbacks, commands: Boolean) {
    val name = transportName(row)
    val text = supporting(row, state, commands)
    val colors = transparent()
    val leading = @Composable { Icon(row.kind.icon(), null) }
    when {
        row.kind == TransportKind.Broadcast && row.toggleable -> {
            // Split item: the text opens the event list, the switch is a target of its own.
            val openCd = stringResource(R.string.conn_open_broadcast_cd)
            val switchCd = stringResource(R.string.conn_broadcast_switch_cd, name)
            Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                ListItem(
                    modifier = Modifier.weight(1f).rowHeight().clickable(onClickLabel = openCd, onClick = callbacks.onOpenBroadcast),
                    colors = colors,
                    leadingContent = leading,
                    headlineContent = { Text(name) },
                    supportingContent = { Text(text) },
                )
                Box(Modifier.fillMaxHeight().padding(vertical = 16.dp).width(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
                Box(
                    Modifier.fillMaxHeight()
                        .toggleable(value = row.enabled, role = Role.Switch, onValueChange = { callbacks.onToggle(row, it) })
                        .padding(horizontal = 16.dp)
                        .semantics { contentDescription = switchCd },
                    Alignment.Center,
                ) { Switch(checked = row.enabled, onCheckedChange = null) }
            }
        }
        row.toggleable -> ListItem(
            modifier = Modifier.rowHeight()
                .toggleable(value = row.enabled, role = Role.Switch, onValueChange = { callbacks.onToggle(row, it) })
                .semantics { contentDescription = "$name, $text" },
            colors = colors,
            leadingContent = leading,
            headlineContent = { Text(name) },
            supportingContent = { Text(text) },
            trailingContent = { Switch(checked = row.enabled, onCheckedChange = null) },
        )
        row.kind == TransportKind.Http -> ListItem(
            modifier = Modifier.rowHeight().clickable(onClick = callbacks.onOpenEndpoints),
            colors = colors,
            leadingContent = leading,
            headlineContent = { Text(name) },
            supportingContent = { Text(text) },
            trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
        )
        else -> ListItem(
            modifier = Modifier.rowHeight(),
            colors = colors,
            leadingContent = leading,
            headlineContent = { Text(name) },
            supportingContent = { Text(text) },
            trailingContent = {
                if (row.running) StatusLabel(Status.Ok, stringResource(R.string.conn_running))
                else StatusLabel(Status.Neutral, stringResource(R.string.conn_stopped))
            },
        )
    }
}
