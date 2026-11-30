@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.design.mockups.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.CellTower
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Http
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.design.mockups.fake.FakeData
import dev.duma.android.hal.design.mockups.ui.components.Banner
import dev.duma.android.hal.design.mockups.ui.components.CenteredColumn
import dev.duma.android.hal.design.mockups.ui.components.CopyableRow
import dev.duma.android.hal.design.mockups.ui.components.DevBadge
import dev.duma.android.hal.design.mockups.ui.components.HalNavFrame
import dev.duma.android.hal.design.mockups.ui.components.HalTopBar
import dev.duma.android.hal.design.mockups.ui.components.NavDest
import dev.duma.android.hal.design.mockups.ui.components.SectionHeader
import dev.duma.android.hal.design.mockups.ui.components.ServiceStoppedState
import dev.duma.android.hal.design.mockups.ui.components.Status
import dev.duma.android.hal.design.mockups.ui.components.StatusLabel
import dev.duma.android.hal.design.mockups.ui.components.isExpanded
import dev.duma.android.hal.design.mockups.ui.theme.HalType

data class ConnectionsUiState(val running: Boolean = true, val broadcastOn: Boolean = false)

private val transparent = Color.Transparent

@Composable
private fun TransportRow(icon: ImageVector, title: String, supporting: String, trailing: @Composable (() -> Unit)? = null) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = transparent),
        leadingContent = { Icon(icon, null) },
        headlineContent = { Text(title) },
        supportingContent = { Text(supporting) },
        trailingContent = trailing,
    )
}

@Composable
private fun RunningLabel() = StatusLabel(Status.Ok, "Running")

@Composable
private fun CommandsRows() {
    TransportRow(Icons.Outlined.Link, "AIDL (Binder)", "Android apps · Always on") { RunningLabel() }
    TransportRow(Icons.Outlined.SwapHoriz, "WebSocket", "${FakeData.WS_URL} · Always on") { RunningLabel() }
    TransportRow(Icons.Outlined.Http, "HTTP REST", FakeData.HTTP_URL) { Icon(Icons.Outlined.ChevronRight, null) }
    TransportRow(Icons.AutoMirrored.Outlined.Send, "Android Intent", "Running") { Switch(checked = true, onCheckedChange = null) }
}

@Composable
private fun EventsRows(broadcastOn: Boolean) {
    TransportRow(Icons.Outlined.Link, "AIDL (Binder)", "Always on") { RunningLabel() }
    TransportRow(Icons.Outlined.SwapHoriz, "WebSocket", "Running") { Switch(checked = true, onCheckedChange = null) }
    // split list item: tap the text for the sub-screen, the switch is a separate target
    Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
        ListItem(
            modifier = Modifier.weight(1f),
            colors = ListItemDefaults.colors(containerColor = transparent),
            leadingContent = { Icon(Icons.Outlined.CellTower, null) },
            headlineContent = { Text("Android Broadcast") },
            supportingContent = { Text(if (broadcastOn) "Running · 3 events selected" else "Off · 3 events selected") },
        )
        Box(Modifier.fillMaxHeight().padding(vertical = 16.dp).width(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
        Box(Modifier.padding(horizontal = 16.dp)) { Switch(checked = broadcastOn, onCheckedChange = null) }
    }
}

@Composable
private fun DevRows() {
    TransportRow(Icons.Outlined.Tune, "Server settings", "Port 8400 · Local only") { Icon(Icons.Outlined.ChevronRight, null) }
    TransportRow(Icons.Outlined.OpenInNew, "Open web demo", "hal.duma.dev")
}

@Composable
private fun Hint(text: String) =
    Text(text, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun ConnectionsScreen(state: ConnectionsUiState) {
    HalNavFrame(NavDest.Connections, attentionBadge = true) {
        Scaffold(topBar = { HalTopBar("Connections", settings = true) }, containerColor = MaterialTheme.colorScheme.surface) { pad ->
            when {
                !state.running -> ServiceStoppedState("Start the service to manage connections.", Modifier.padding(pad))
                isExpanded() -> CenteredColumn(1040.dp, Modifier.padding(pad)) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            OutlinedCard(Modifier.weight(1f)) {
                                Column(Modifier.padding(bottom = 8.dp)) {
                                    SectionHeader("Commands", top = 16.dp)
                                    Hint("How apps call hardware")
                                    CommandsRows()
                                }
                            }
                            OutlinedCard(Modifier.weight(1f)) {
                                Column(Modifier.padding(bottom = 8.dp)) {
                                    SectionHeader("Events", top = 16.dp)
                                    Hint("How apps receive hardware events")
                                    EventsRows(state.broadcastOn)
                                }
                            }
                        }
                        OutlinedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(bottom = 8.dp)) {
                                SectionHeader("Development", top = 16.dp) { DevBadge() }
                                DevRows()
                            }
                        }
                    }
                }
                else -> LazyColumn(Modifier.padding(pad).fillMaxSize()) {
                    item { SectionHeader("Commands", top = 8.dp) }
                    item { Column { CommandsRows() } }
                    item { SectionHeader("Events") }
                    item { Column { EventsRows(state.broadcastOn) } }
                    item { SectionHeader("Development") { DevBadge() } }
                    item { Column { DevRows() } }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Broadcast events

data class BroadcastUiState(val mainOn: Boolean)

@Composable
fun BroadcastEventsScreen(state: BroadcastUiState) {
    Scaffold(topBar = { HalTopBar("Broadcast events", showDev = false, back = true) }, containerColor = MaterialTheme.colorScheme.surface) { pad ->
        CenteredColumn(840.dp, Modifier.padding(pad)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                item {
                    Surface(
                        Modifier.padding(16.dp).fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
                        color = if (state.mainOn) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                    ) {
                        Row(Modifier.padding(horizontal = 24.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Send events as Android broadcasts", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Switch(checked = state.mainOn, onCheckedChange = null)
                        }
                    }
                }
                item {
                    Text(
                        "Any app on this device can receive the selected events without a token.",
                        Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FakeData.broadcastEvents.groupBy { it.plugin }.forEach { (plugin, events) ->
                    item { SectionHeader(plugin) }
                    events.forEach { e ->
                        item {
                            val a = if (state.mainOn) 1f else 0.38f
                            ListItem(
                                colors = ListItemDefaults.colors(
                                    containerColor = transparent,
                                    headlineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = a),
                                    supportingColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = a),
                                ),
                                headlineContent = { Text(e.id, style = HalType.monoBody) },
                                supportingContent = { Text(e.description) },
                                trailingContent = { Switch(checked = e.on, onCheckedChange = null, enabled = state.mainOn) },
                            )
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Server settings (DEV)

data class ServerSettingsUiState(val customPort: Boolean, val portText: String, val portError: Boolean, val lan: Boolean)

@Composable
fun ServerSettingsScreen(state: ServerSettingsUiState) {
    Scaffold(topBar = { HalTopBar("Server settings", back = true) }, containerColor = MaterialTheme.colorScheme.surface) { pad ->
        Column(Modifier.padding(pad).padding(16.dp).widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ListItem(
                colors = ListItemDefaults.colors(containerColor = transparent),
                leadingContent = { Checkbox(checked = state.customPort, onCheckedChange = null) },
                headlineContent = { Text("Use a custom port") },
                supportingContent = { Text("Default is 8400") },
            )
            OutlinedTextField(
                value = state.portText, onValueChange = {}, label = { Text("Port") }, enabled = state.customPort,
                singleLine = true, isError = state.portError, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                supportingText = if (state.portError) ({ Text("Enter a number from 1 to 65535") }) else null,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            ListItem(
                colors = ListItemDefaults.colors(containerColor = transparent),
                leadingContent = { Checkbox(checked = state.lan, onCheckedChange = null) },
                headlineContent = { Text("Allow connections from the network") },
                supportingContent = { Text("Listens on 0.0.0.0 and treats network clients like local ones.") },
            )
            if (state.lan) Banner(Status.Warning, "Anyone on this network can reach the service", "Use only on a trusted network.", Modifier.padding(horizontal = 16.dp))
            Button(onClick = {}, enabled = !state.portError, modifier = Modifier.padding(start = 16.dp, top = 8.dp)) { Text("Save and restart") }
            Text(
                "Saving restarts the server. Connected apps are disconnected briefly.",
                Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ---------------------------------------------------------------- HTTP endpoints bottom sheet

/** Drawn over [ConnectionsScreen]: scrim + bottom-aligned Surface with the extraLarge top corners. */
@Composable
fun HttpEndpointsSheet() {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)), Alignment.BottomCenter) {
        Surface(
            Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge.copy(bottomStart = CornerSize(0.dp), bottomEnd = CornerSize(0.dp)),
            color = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 1.dp,
        ) {
            Column(Modifier.padding(bottom = 16.dp)) {
                Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), Alignment.Center) {
                    Box(Modifier.width(32.dp).height(4.dp).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(2.dp)))
                }
                Text("HTTP endpoints", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.titleLarge)
                FakeData.httpEndpoints.forEach { (verb, path, desc) ->
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = transparent),
                        overlineContent = { Text(verb) },
                        headlineContent = { Text(path, style = HalType.monoBody) },
                        supportingContent = { Text(desc) },
                    )
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                CopyableRow("Base URL", FakeData.HTTP_URL)
            }
        }
    }
}
