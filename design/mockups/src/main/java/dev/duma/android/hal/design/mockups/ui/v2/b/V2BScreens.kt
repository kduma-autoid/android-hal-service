@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.duma.android.hal.design.mockups.ui.v2.b

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalConfiguration
import dev.duma.android.hal.design.mockups.fake.ClientType
import dev.duma.android.hal.design.mockups.fake.FakeData
import dev.duma.android.hal.design.mockups.fake.Plugin
import dev.duma.android.hal.design.mockups.fake.PluginState
import dev.duma.android.hal.design.mockups.ui.components.CenteredColumn
import dev.duma.android.hal.design.mockups.ui.components.IconCircle
import dev.duma.android.hal.design.mockups.ui.components.NavDest
import dev.duma.android.hal.design.mockups.ui.components.SectionHeader
import dev.duma.android.hal.design.mockups.ui.components.Status
import dev.duma.android.hal.design.mockups.ui.components.StatusLabel
import dev.duma.android.hal.design.mockups.ui.screens.OverviewUiState
import dev.duma.android.hal.design.mockups.ui.screens.ServiceState
import dev.duma.android.hal.design.mockups.ui.screens.StatusCard
import dev.duma.android.hal.design.mockups.ui.spikes.s2.DeviceTile
import dev.duma.android.hal.design.mockups.ui.spikes.s2.Tile
import dev.duma.android.hal.design.mockups.ui.spikes.s2.tiles
import dev.duma.android.hal.design.mockups.ui.theme.HalType
import dev.duma.android.hal.design.mockups.ui.v2.*

private val clear = Color.Transparent
private val bBadges: NavBadges = mapOf(NavDest.Overview to "2", NavDest.Hardware to "")
private val running = OverviewUiState(ServiceState.Running, emptyList())

private val otherHardware: List<Plugin> =
    listOf("sunmi.device", "sunmi.scanner.ss2222", "sunmi.kiosk", "sunmi.network", "sunmi.nfc").map { FakeData.plugin(it) }

// ------------------------------------------------------------------ tiles

@Composable
private fun DeviceTileCompact(t: Tile, modifier: Modifier = Modifier) {
    OutlinedCard(onClick = {}, modifier.heightIn(min = 88.dp)) {
        Column(Modifier.padding(12.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(t.icon, null, Modifier.size(24.dp))
                Text(t.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            StatusLabel(t.status, t.statusText, if (t.status == Status.Error) Icons.Outlined.Block else null)
        }
    }
}

@Composable
private fun DevicesHeader(modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Devices", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        TextButton(onClick = {}) { Text("See all") }
    }
}

@Composable
private fun OtherRow(p: Plugin) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = clear),
        leadingContent = { IconCircle(if (p.isExternal) Icons.Outlined.Extension else Icons.Outlined.Memory) },
        headlineContent = { Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            val filterOff = p.keyboardRules.isNotEmpty() && !p.keyboardFilterOn
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (filterOff) StatusLabel(Status.Warning, "Filter off", Icons.Outlined.Keyboard)
                when (p.state) {
                    PluginState.Experimental -> StatusLabel(Status.Warning, "Experimental", Icons.Outlined.Science)
                    PluginState.ExperimentalOff -> StatusLabel(Status.Warning, "Experimental · off", Icons.Outlined.Science)
                    PluginState.NotSupported -> StatusLabel(Status.Error, "Not supported", Icons.Outlined.Block)
                    PluginState.NotConnected -> StatusLabel(Status.Neutral, "Not connected", Icons.Outlined.UsbOff)
                    PluginState.Active -> {}
                }
            }
        },
    )
}

// ------------------------------------------------------------------ V2B-01 / 02 Overview

@Composable
fun V2BOverviewScreen() {
    V2NavFrame(NavDest.Overview, bBadges) {
        Scaffold(topBar = { V2TopBar("HAL Service", showDev = true, hideDevWhenWide = true) }, containerColor = MaterialTheme.colorScheme.surface) { pad ->
            if (LocalConfiguration.current.screenWidthDp >= 1200) WideOverview(Modifier.padding(pad)) else CompactOverview(Modifier.padding(pad))
        }
    }
}

@Composable
private fun CompactOverview(modifier: Modifier) {
    LazyColumn(
        modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { StatusCard(running) }
        item { V2AttentionCard() }
        item { DevicesHeader(Modifier.padding(top = 4.dp)) }
        tiles.chunked(2).forEach { pair ->
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { DeviceTileCompact(it, Modifier.weight(1f)) }
                }
            }
        }
        item { V2ConnectCard(showListening = false) }
        item { V2SummaryCard(listOf(pluginsSummary, accessSummary, connectionsSummary)) }
    }
}

@Composable
private fun AccessTokensCard() {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(bottom = 4.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Access · 4 tokens", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                TextButton(onClick = {}) { Text("See all") }
            }
            FakeData.tokens.forEach { t ->
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = clear),
                    leadingContent = {
                        IconCircle(when (t.type) { ClientType.Web -> Icons.Outlined.Language; ClientType.Android -> Icons.Outlined.Android; ClientType.Service -> Icons.Outlined.Dns })
                    },
                    headlineContent = { Text(t.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        Text(
                            when {
                                t.fullAccess -> "Full access · never expires"
                                t.serviceOnly -> "Service methods only · expires in 1 h"
                                else -> "${t.permissions.size} permissions · expires ${t.expiresIn}"
                            },
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    },
                    trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
                )
            }
        }
    }
}

@Composable
private fun WideOverview(modifier: Modifier) {
    CenteredColumn(1320.dp, modifier) {
        Row(Modifier.fillMaxSize().padding(24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                V2ConnectCard(showListening = true)
                V2SummaryCard(listOf(pluginsSummary, connectionsSummary))
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                V2AttentionCard()
                AccessTokensCard()
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DevicesHeader(Modifier.padding(start = 4.dp))
                tiles.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        pair.forEach { Box(Modifier.weight(1f)) { DeviceTile(it, selected = false) } }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ V2B-03 / 05 Hardware > Devices

@Composable
fun V2BHardwareDevicesWideScreen() {
    V2NavFrame(NavDest.Hardware, bBadges) {
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f)) {
                V2TopBar("Hardware", showDev = true)
                DevicesTabs()
                DevicesGrid(columns = 4, selectedId = "printer", Modifier.weight(1f), padding = 24.dp, gap = 16.dp)
            }
            Surface(Modifier.width(480.dp).fillMaxHeight(), color = MaterialTheme.colorScheme.surfaceContainerLow) { DevicePaneB() }
        }
    }
}

@Composable
fun V2BHardwareDevicesPhoneScreen() {
    V2NavFrame(NavDest.Hardware, bBadges) {
        Column(Modifier.fillMaxSize()) {
            V2TopBar("Hardware", showDev = true)
            DevicesTabs()
            DevicesGrid(columns = 2, selectedId = null, Modifier.weight(1f), padding = 16.dp, gap = 12.dp)
        }
    }
}

@Composable
private fun DevicesTabs() {
    PrimaryTabRow(selectedTabIndex = 0, containerColor = MaterialTheme.colorScheme.surface) {
        Tab(selected = true, onClick = {}, text = { Text("Devices 6") })
        Tab(selected = false, onClick = {}, text = { Text("Plugins 17") }, unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DevicesGrid(columns: Int, selectedId: String?, modifier: Modifier, padding: androidx.compose.ui.unit.Dp, gap: androidx.compose.ui.unit.Dp) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns), modifier = modifier,
        contentPadding = PaddingValues(padding),
        horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        items(tiles) { DeviceTile(it, selected = it.id == selectedId) }
        item(span = { GridItemSpan(maxLineSpan) }) { SectionHeader("Other hardware", top = 8.dp, horizontal = 0.dp) }
        items(otherHardware, span = { GridItemSpan(if (columns == 2) 2 else 2) }) { OtherRow(it) }
    }
}

@Composable
private fun DevicePaneB() {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 16.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(deviceIcon("printer"), null, Modifier.size(40.dp).padding(top = 2.dp))
                Column(Modifier.weight(1f)) {
                    Text("Printer", style = MaterialTheme.typography.headlineSmall)
                    Text("printer · v1", style = HalType.monoBody, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = {}) { Icon(Icons.Outlined.Close, "Close") }
            }
        }
        item {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatusLabel(Status.Ok, "Ready")
                Text("3 of 5 providers ready", style = MaterialTheme.typography.bodyMedium)
            }
        }
        item { ProviderTabsB() }
        item { SectionHeader("Used for printing", top = 12.dp) }
        item {
            Text(
                "Apps print on the first one that is on and connected.",
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item { Column { V2ProviderRows() } }
        item { SectionHeader("Not supported on this device") }
        item { Column { V2UnsupportedRows() } }
        item {
            Text(
                "Defined by interface.printer",
                Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ProviderTabsB() {
    SecondaryScrollableTabRow(selectedTabIndex = 0, containerColor = Color.Transparent, edgePadding = 16.dp) {
        Tab(selected = true, onClick = {}, text = { Text("Providers 5") })
        Tab(selected = false, onClick = {}, text = { Text("API 5") }, unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ------------------------------------------------------------------ V2B-04 Device providers (phone)

@Composable
fun V2BDeviceProvidersPhoneScreen() {
    Scaffold(
        topBar = { V2TopBar("Printer", showDev = false, back = true, leadingIcon = deviceIcon("printer")) },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { pad ->
        Column(Modifier.padding(pad)) {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("printer · v1", style = HalType.monoBody, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatusLabel(Status.Ok, "Ready")
                    Text("3 of 5 providers ready", style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(Modifier.height(8.dp))
            ProviderTabsB()
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 16.dp)) {
                item { SectionHeader("Used for printing", top = 12.dp) }
                item {
                    Text(
                        "Apps print on the first one that is on and connected. Move one up to prefer it.",
                        Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium,
                    )
                }
                item { Column { V2ProviderRows() } }
                item { SectionHeader("Not supported on this device") }
                item { Column { V2UnsupportedRows() } }
                item {
                    Text(
                        "Defined by interface.printer · escpos, tspl, zpl, image, cut",
                        Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
