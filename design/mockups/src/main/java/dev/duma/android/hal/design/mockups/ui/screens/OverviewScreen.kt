@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.design.mockups.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Error
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Schema
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.design.mockups.fake.AttentionItem
import dev.duma.android.hal.design.mockups.fake.FakeData
import dev.duma.android.hal.design.mockups.fake.PluginState
import dev.duma.android.hal.design.mockups.ui.components.Banner
import dev.duma.android.hal.design.mockups.ui.components.CenteredColumn
import dev.duma.android.hal.design.mockups.ui.components.CopyableRow
import dev.duma.android.hal.design.mockups.ui.components.HalNavFrame
import dev.duma.android.hal.design.mockups.ui.components.IndeterminateStill
import dev.duma.android.hal.design.mockups.ui.components.HalTopBar
import dev.duma.android.hal.design.mockups.ui.components.NavDest
import dev.duma.android.hal.design.mockups.ui.components.SectionHeader
import dev.duma.android.hal.design.mockups.ui.components.Status
import dev.duma.android.hal.design.mockups.ui.components.isExpanded
import dev.duma.android.hal.design.mockups.ui.theme.HalTheme
import dev.duma.android.hal.design.mockups.ui.theme.HalType

enum class ServiceState { Running, Stopped, Starting, Failed }

data class OverviewUiState(
    val service: ServiceState,
    val attention: List<AttentionItem>,
    val lan: Boolean = false,
    val bodyOverride: String? = null,
)

@Composable
fun OverviewScreen(state: OverviewUiState) {
    HalNavFrame(NavDest.Overview, attentionBadge = state.attention.isNotEmpty()) {
        Scaffold(topBar = { HalTopBar("HAL Service", settings = true) }, containerColor = MaterialTheme.colorScheme.surface) { pad ->
            val running = state.service == ServiceState.Running
            if (isExpanded()) {
                CenteredColumn(1040.dp, Modifier.padding(pad)) {
                    Row(
                        Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                    ) {
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            StatusCard(state)
                            if (state.attention.isNotEmpty()) AttentionCard(state.attention)
                        }
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            if (running) {
                                EndpointsCard(state.lan)
                                SummaryCard()
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize().padding(pad),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item { StatusCard(state) }
                    if (state.attention.isNotEmpty()) item { AttentionCard(state.attention) }
                    if (running) {
                        item { EndpointsCard(state.lan) }
                        item { SummaryCard() }
                    }
                }
            }
        }
    }
}

@Composable
internal fun StatusCard(state: OverviewUiState) {
    val s = MaterialTheme.colorScheme
    val h = HalTheme.colors
    val (container, content) = when (state.service) {
        ServiceState.Running -> h.successContainer to h.onSuccessContainer
        ServiceState.Stopped -> s.surfaceContainerHighest to s.onSurface
        ServiceState.Failed -> s.errorContainer to s.onErrorContainer
        ServiceState.Starting -> s.surfaceContainerHigh to s.onSurface
    }
    val (icon, title, body) = when (state.service) {
        ServiceState.Running -> Triple(Icons.Outlined.CheckCircle, "Running", "Listening on " + if (state.lan) "0.0.0.0:8400" else FakeData.LOCAL_ADDRESS)
        ServiceState.Stopped -> Triple(Icons.Outlined.StopCircle, "Stopped", "Apps can't reach hardware until you start the service.")
        ServiceState.Starting -> Triple(Icons.Outlined.PlayArrow, "Starting…", "Waiting for the service to respond.")
        ServiceState.Failed -> Triple(Icons.Outlined.Error, "Couldn't start", "The service didn't respond. Try again.")
    }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = container, contentColor = content)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(40.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.headlineSmall)
                    val text = state.bodyOverride ?: body
                    if (state.service == ServiceState.Running) {
                        Row {
                            Text("Listening on ", style = MaterialTheme.typography.bodyMedium)
                            Text(text.removePrefix("Listening on "), style = HalType.monoBody)
                        }
                    } else Text(text, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (state.service == ServiceState.Starting) IndeterminateStill()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                when (state.service) {
                    ServiceState.Running -> OutlinedButton(
                        onClick = {},
                        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = content),
                        border = androidx.compose.foundation.BorderStroke(1.dp, content),
                    ) {
                        Icon(Icons.Outlined.Stop, null, Modifier.size(18.dp)); Text("Stop", Modifier.padding(start = 8.dp))
                    }
                    ServiceState.Stopped -> Button(onClick = {}) {
                        Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp)); Text("Start service", Modifier.padding(start = 8.dp))
                    }
                    ServiceState.Starting -> Button(onClick = {}, enabled = false) { Text("Starting…") }
                    ServiceState.Failed -> Button(onClick = {}) { Text("Try again") }
                }
            }
        }
    }
}

@Composable
private fun AttentionCard(items: List<AttentionItem>) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(bottom = 4.dp)) {
            SectionHeader("Needs attention", top = 16.dp)
            items.forEach { a ->
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = { Icon(Icons.Outlined.Warning, null, tint = HalTheme.colors.warning) },
                    headlineContent = { Text(a.title) },
                    supportingContent = { Text(a.body) },
                    trailingContent = {
                        Icon(Icons.Outlined.ChevronRight, null)
                    },
                )
            }
        }
    }
}

@Composable
private fun EndpointsCard(lan: Boolean) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(bottom = 4.dp)) {
            SectionHeader("Connect", top = 16.dp)
            if (lan) {
                SubLabel("This device")
                CopyableRow("WebSocket", "ws://localhost:8400/ws")
                CopyableRow("HTTP API", "http://localhost:8400/api")
                HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                SubLabel("On the network")
                CopyableRow("WebSocket", "ws://${FakeData.LAN_ADDRESS}:8400/ws")
                CopyableRow("HTTP API", "http://${FakeData.LAN_ADDRESS}:8400/api")
            } else {
                CopyableRow("WebSocket", FakeData.WS_URL)
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                CopyableRow("HTTP API", FakeData.HTTP_URL)
            }
        }
    }
}

@Composable
private fun SubLabel(text: String) =
    Text(text, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun SummaryCard() {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column {
            summaryRow(Icons.Outlined.Memory, "Plugins", FakeData.plugins.let { l ->
                "${l.count { it.state == PluginState.Active }} active · ${l.count { it.state == PluginState.Experimental || it.state == PluginState.ExperimentalOff }} experimental · " +
                    "${l.count { it.state == PluginState.NotConnected }} not connected · ${l.count { it.state == PluginState.NotSupported }} not supported"
            })
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            summaryRow(Icons.Outlined.Schema, "Interfaces", "6 interfaces · 1 without a provider")
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            summaryRow(Icons.Outlined.Key, "Access", "4 active tokens")
        }
    }
}

@Composable
private fun summaryRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { Icon(icon, null) },
        headlineContent = { Text(title) },
        supportingContent = { Text(body) },
        trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
    )
}
