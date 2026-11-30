@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.design.mockups.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Error
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.UsbOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.design.mockups.fake.FakeData
import dev.duma.android.hal.design.mockups.fake.Provider
import dev.duma.android.hal.design.mockups.fake.ProviderState
import dev.duma.android.hal.design.mockups.fake.Source
import dev.duma.android.hal.design.mockups.ui.components.isExpanded
import dev.duma.android.hal.design.mockups.ui.components.CopyableRow
import dev.duma.android.hal.design.mockups.ui.components.EmptyState
import dev.duma.android.hal.design.mockups.ui.components.HalTopBar
import dev.duma.android.hal.design.mockups.ui.components.MethodCard
import dev.duma.android.hal.design.mockups.ui.components.SectionHeader
import dev.duma.android.hal.design.mockups.ui.components.Status
import dev.duma.android.hal.design.mockups.ui.components.StatusLabel
import dev.duma.android.hal.design.mockups.ui.theme.HalType

enum class IfaceTab { Providers, Methods }

data class InterfaceDetailState(
    val interfaceId: String?,
    val tab: IfaceTab = IfaceTab.Providers,
    val expanded: Set<String> = emptySet(),
)

@Composable
fun InterfaceDetailScreen(state: InterfaceDetailState) {
    Scaffold(
        topBar = {
            HalTopBar(state.interfaceId?.let { id -> FakeData.interfaces.first { it.id == id }.name } ?: "Interface", showDev = false, back = true)
        },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { pad -> Column(Modifier.padding(pad)) { InterfaceDetailBody(state, Modifier.weight(1f)) } }
}

private fun providersOf(id: String): List<Provider> = when (id) {
    "printer" -> FakeData.printerProviders
    "magneticCardReader" -> FakeData.cardReaderProviders
    else -> emptyList()
}

@Composable
fun InterfaceDetailBody(state: InterfaceDetailState, modifier: Modifier = Modifier, paneTitle: Boolean = false) {
    if (state.interfaceId == null) {
        EmptyState(Icons.Outlined.Error, "Interface not available", "It may have been uninstalled or the service restarted.", modifier) {
            Button(onClick = {}) { Text("Back to interfaces") }
        }
        return
    }
    val iface = FakeData.interfaces.first { it.id == state.interfaceId }
    val providers = providersOf(iface.id)
    Column(modifier) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = if (paneTitle) 16.dp else 0.dp, bottom = 4.dp)) {
            if (paneTitle) Text(iface.name, style = MaterialTheme.typography.headlineSmall)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(iface.id, style = HalType.monoBody, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    "v${iface.version}" + if (iface.features.isNotEmpty()) " · " + iface.features.joinToString(", ") else "",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Defined by ", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = {}, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("interface.${iface.id}", style = HalType.monoBody) }
            }
        }
        SecondaryScrollableTabRow(
            selectedTabIndex = state.tab.ordinal, containerColor = MaterialTheme.colorScheme.surface, edgePadding = 16.dp,
        ) {
            Tab(
                selected = state.tab == IfaceTab.Providers, onClick = {}, text = { Text("Providers ${providers.size}") },
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Tab(
                selected = state.tab == IfaceTab.Methods, onClick = {}, text = { Text("Methods ${iface.methods}") },
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.tab == IfaceTab.Providers) {
                    item {
                        Text(
                            "Calls to ${iface.id}.* go to the first provider that is on and ready. Move a provider up to prefer it.",
                            Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    if (providers.isEmpty()) item {
                        Text("No providers. Calls to ${iface.id}.* will fail.", Modifier.padding(16.dp))
                    }
                    val order = providers.filter { it.state != ProviderState.NotSupported }
                    val unsupported = providers.filter { it.state == ProviderState.NotSupported }
                    item { SectionHeader("Order", top = 4.dp) }
                    order.forEachIndexed { i, p -> item { ProviderRow(p, first = i == 0, last = i == order.lastIndex) } }
                    if (unsupported.isNotEmpty()) {
                        item { SectionHeader("Not supported on this device") }
                        unsupported.forEach { p -> item { ProviderRow(p, first = true, last = true) } }
                    }
                } else {
                    item {
                        CopyableRow("Permission for all methods", iface.id)
                    }
                    FakeData.printerInterfaceMethods.forEach { m ->
                        item { MethodCard(m, m.id in state.expanded, Modifier.padding(horizontal = 16.dp), hidePermission = true) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ProviderRow(p: Provider, first: Boolean, last: Boolean) {
    val unsupported = p.state == ProviderState.NotSupported
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = if (unsupported) null else ({
            val up = @Composable { IconButton(onClick = {}, enabled = !first) { Icon(Icons.Outlined.ArrowUpward, "Move ${p.name} up") } }
            val down = @Composable { IconButton(onClick = {}, enabled = !last) { Icon(Icons.Outlined.ArrowDownward, "Move ${p.name} down") } }
            // compact: stacked vertically (frees width for the name); expanded: side by side
            if (isExpanded()) Row { up(); down() } else Column { up(); down() }
        }),
        overlineContent = if (p.isDefault) ({ StatusLabel(Status.Info, "Default", Icons.Outlined.Star, primary = true) }) else null,
        headlineContent = { Text(p.name) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(p.id, style = HalType.monoSmall)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val src = if (p.source is Source.External) "External" else "Built-in"
                    when (p.state) {
                        ProviderState.Ready -> Text("$src · Ready")
                        ProviderState.NotConnected -> {
                            Text(src)
                            StatusLabel(Status.Neutral, "Not connected", Icons.Outlined.UsbOff)
                        }
                        ProviderState.NotSupported -> Text(src)
                    }
                }
            }
        },
        trailingContent = {
            if (unsupported) StatusLabel(Status.Error, "Not supported", Icons.Outlined.Block)
            else Switch(
                checked = p.on, onCheckedChange = null,
                thumbContent = if (p.on) ({ Icon(Icons.Outlined.Check, null, Modifier.padding(2.dp)) }) else null,
            )
        },
    )
}
