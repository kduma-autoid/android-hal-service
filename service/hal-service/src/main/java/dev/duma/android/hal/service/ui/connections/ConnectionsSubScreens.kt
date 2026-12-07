@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package dev.duma.android.hal.service.ui.connections

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CellTower
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.components.Banner
import dev.duma.android.hal.service.ui.components.CenteredColumn
import dev.duma.android.hal.service.ui.components.EmptyState
import dev.duma.android.hal.service.ui.components.SectionHeader
import dev.duma.android.hal.service.ui.components.ServiceStoppedState
import dev.duma.android.hal.service.ui.components.Status
import dev.duma.android.hal.service.ui.components.StatusLabel
import dev.duma.android.hal.service.ui.shell.HalTopBar
import dev.duma.android.hal.service.ui.shell.LocalComfortable
import dev.duma.android.hal.service.ui.shell.ShellCallbacks
import dev.duma.android.hal.service.ui.shell.ShellUiState
import dev.duma.android.hal.service.ui.shell.isComfortable
import dev.duma.android.hal.service.ui.theme.HalType

data class BroadcastCallbacks(
    val onBack: () -> Unit = {},
    val onStart: () -> Unit = {},
    val onMaster: (Boolean) -> Unit = {},
    val onEvent: (name: String, enabled: Boolean) -> Unit = { _, _ -> },
)

data class ServerSettingsCallbacks(
    val onBack: () -> Unit = {},
    val onCustomPort: (Boolean) -> Unit = {},
    val onPortText: (String) -> Unit = {},
    val onLan: (Boolean) -> Unit = {},
    val onSave: () -> Unit = {},
)

/** Broadcast events (spec 6.2.1): a main switch, the notice that broadcasts are public, and the events per plugin. */
@Composable
fun BroadcastEventsScreen(
    state: BroadcastUiState,
    shell: ShellUiState,
    shellCallbacks: ShellCallbacks,
    callbacks: BroadcastCallbacks,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    CompositionLocalProvider(LocalComfortable provides isComfortable()) {
        Scaffold(
            modifier = modifier,
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = { HalTopBar(stringResource(R.string.conn_bc_title), shell, shellCallbacks, back = callbacks.onBack) },
            snackbarHost = { SnackbarHost(snackbarHostState) },
        ) { pad ->
            CenteredColumn(840.dp, Modifier.padding(pad)) {
                val master = state.masterOn
                when {
                    !state.loaded -> Unit
                    !state.running -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                        ServiceStoppedState(callbacks.onStart, body = stringResource(R.string.conn_bc_stopped_body))
                    }
                    master == null -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                        EmptyState(Icons.Outlined.CellTower, stringResource(R.string.conn_bc_unavailable_title), stringResource(R.string.conn_bc_unavailable_body))
                    }
                    else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                        item {
                            val master = master
                            Surface(
                                Modifier.padding(16.dp).fillMaxWidth(),
                                shape = MaterialTheme.shapes.extraLarge,
                                color = if (master) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                            ) {
                                Row(
                                    Modifier
                                        .defaultMinSize(minHeight = if (LocalComfortable.current) 72.dp else 56.dp)
                                        .toggleable(value = master, role = Role.Switch, onValueChange = callbacks.onMaster)
                                        .padding(horizontal = 24.dp, vertical = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(stringResource(R.string.conn_bc_master), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                    Switch(checked = master, onCheckedChange = null)
                                }
                            }
                        }
                        item {
                            Text(
                                stringResource(R.string.conn_bc_public),
                                Modifier.padding(horizontal = 24.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (state.groups.isEmpty()) {
                            item {
                                EmptyState(Icons.Outlined.CellTower, stringResource(R.string.conn_bc_empty_title), stringResource(R.string.conn_bc_empty_body))
                            }
                        }
                        state.groups.forEachIndexed { index, group ->
                            // Two plugins can share a display name; the index keeps the keys unique.
                            stickyHeader(key = "h-$index-${group.pluginName}") {
                                Surface(color = MaterialTheme.colorScheme.surface) { SectionHeader(group.pluginName) }
                            }
                            group.events.forEach { e ->
                                item(key = e.name) {
                                    val alpha = if (master) 1f else 0.38f
                                    ListItem(
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = if (LocalComfortable.current) 72.dp else 56.dp)
                                            .toggleable(value = e.enabled, enabled = master, role = Role.Switch, onValueChange = { callbacks.onEvent(e.name, it) }),
                                        colors = ListItemDefaults.colors(
                                            containerColor = Color.Transparent,
                                            headlineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
                                            supportingColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
                                        ),
                                        headlineContent = { Text(e.name, style = HalType.monoBody) },
                                        supportingContent = {
                                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Text(e.description)
                                                if (e.experimental) StatusLabel(Status.Warning, stringResource(R.string.conn_bc_experimental), icon = Icons.Outlined.Science)
                                            }
                                        },
                                        trailingContent = { Switch(checked = e.enabled, onCheckedChange = null, enabled = master) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Server settings (spec 6.2.2, development builds): a form that is saved explicitly, so checkboxes, not switches. */
@Composable
fun ServerSettingsScreen(
    state: ServerSettingsUiState,
    shell: ShellUiState,
    shellCallbacks: ShellCallbacks,
    callbacks: ServerSettingsCallbacks,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    CompositionLocalProvider(LocalComfortable provides isComfortable()) {
        Scaffold(
            modifier = modifier,
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = { HalTopBar(stringResource(R.string.conn_srv_title), shell, shellCallbacks, showDev = true, back = callbacks.onBack) },
            snackbarHost = { SnackbarHost(snackbarHostState) },
        ) { pad ->
            Column(
                Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).imePadding(),
            ) {
                Column(Modifier.padding(vertical = 8.dp).widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val f = state.form
                    val min = if (LocalComfortable.current) 72.dp else 56.dp
                    ListItem(
                        modifier = Modifier.defaultMinSize(minHeight = min).toggleable(value = f.customPort, role = Role.Checkbox, onValueChange = callbacks.onCustomPort),
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { Checkbox(checked = f.customPort, onCheckedChange = null) },
                        headlineContent = { Text(stringResource(R.string.conn_srv_custom_port)) },
                        supportingContent = { Text(stringResource(R.string.conn_srv_custom_port_hint, 8400)) },
                    )
                    OutlinedTextField(
                        value = f.portText,
                        onValueChange = callbacks.onPortText,
                        label = { Text(stringResource(R.string.conn_srv_port)) },
                        enabled = f.customPort,
                        singleLine = true,
                        isError = state.portError || state.portBusy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        supportingText = when {
                            state.portError -> ({ Text(stringResource(R.string.conn_srv_port_error)) })
                            state.portBusy -> ({ Text(stringResource(R.string.conn_srv_port_busy)) })
                            else -> null
                        },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    )
                    ListItem(
                        modifier = Modifier.defaultMinSize(minHeight = min).toggleable(value = f.lan, role = Role.Checkbox, onValueChange = callbacks.onLan),
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = { Checkbox(checked = f.lan, onCheckedChange = null) },
                        headlineContent = { Text(stringResource(R.string.conn_srv_lan)) },
                        supportingContent = { Text(stringResource(R.string.conn_srv_lan_hint)) },
                    )
                    if (f.lan) {
                        Banner(
                            Status.Warning,
                            stringResource(R.string.conn_srv_lan_warning_title),
                            stringResource(R.string.conn_srv_lan_warning_body),
                            Modifier.padding(horizontal = 16.dp),
                        )
                    }
                    Button(
                        onClick = callbacks.onSave,
                        enabled = state.canSave,
                        modifier = Modifier.padding(start = 16.dp, top = 8.dp).defaultMinSize(minHeight = if (LocalComfortable.current) 56.dp else 40.dp),
                    ) { Text(stringResource(if (state.saving) R.string.conn_srv_saving else R.string.conn_srv_save)) }
                    Text(
                        stringResource(R.string.conn_srv_note),
                        Modifier.padding(horizontal = 16.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
