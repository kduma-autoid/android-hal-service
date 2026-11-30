@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.duma.android.hal.design.mockups.ui.v2.a

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.design.mockups.fake.FakeData
import dev.duma.android.hal.design.mockups.ui.components.CenteredColumn
import dev.duma.android.hal.design.mockups.ui.components.DetailPaneFrame
import dev.duma.android.hal.design.mockups.ui.components.IconCircle
import dev.duma.android.hal.design.mockups.ui.components.ListDetailRow
import dev.duma.android.hal.design.mockups.ui.components.NavDest
import dev.duma.android.hal.design.mockups.ui.components.SectionHeader
import dev.duma.android.hal.design.mockups.ui.components.Status
import dev.duma.android.hal.design.mockups.ui.components.StatusLabel
import dev.duma.android.hal.design.mockups.ui.screens.OverviewUiState
import dev.duma.android.hal.design.mockups.ui.screens.ServiceState
import dev.duma.android.hal.design.mockups.ui.screens.StatusCard
import dev.duma.android.hal.design.mockups.ui.theme.HalType
import dev.duma.android.hal.design.mockups.ui.v2.*

private val clear = Color.Transparent
private val aBadges: NavBadges = mapOf(NavDest.Overview to "")
private val running = OverviewUiState(ServiceState.Running, emptyList())

// ------------------------------------------------------------------ V2A-01 / 02 / 05 Overview

@Composable
fun V2AOverviewScreen() {
    V2NavFrame(NavDest.Overview, aBadges) {
        Scaffold(topBar = { V2TopBar("HAL Service", showDev = true, hideDevWhenWide = true) }, containerColor = MaterialTheme.colorScheme.surface) { pad ->
            if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 1200) {
                CenteredColumn(1320.dp, Modifier.padding(pad)) {
                    Row(Modifier.fillMaxSize().padding(24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            V2ConnectCard(showListening = true)
                            V2SummaryCard(listOf(pluginsSummary, accessSummary, connectionsSummary))
                        }
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            V2AttentionCard()
                        }
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            V2InterfacesCard()
                        }
                    }
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize().padding(pad),
                    contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item { StatusCard(running) }
                    item { V2AttentionCard() }
                    item { V2ConnectCard(showListening = false) }
                    item { V2SummaryCard(listOf(pluginsSummary, interfacesSummary, accessSummary, connectionsSummary)) }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ V2A-03 Hardware > Interfaces list-detail (FLEX 3)

@Composable
fun V2AHardwareInterfacesScreen() {
    V2NavFrame(NavDest.Hardware, mapOf(NavDest.Overview to "")) {
        Column(Modifier.fillMaxSize()) {
            V2TopBar("Hardware", showDev = true)
            ListDetailRow(
                list = { InterfacesListPane(selectedId = "printer") },
                detail = { DetailPaneFrame { PrinterDetailA(Modifier.fillMaxSize()) } },
            )
        }
    }
}

@Composable
private fun InterfacesListPane(selectedId: String?) {
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = 1, containerColor = MaterialTheme.colorScheme.surface) {
            Tab(selected = false, onClick = {}, text = { Text("Plugins 17") }, unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant)
            Tab(selected = true, onClick = {}, text = { Text("Interfaces 6") })
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
            interfaceRows(selectedId)
        }
    }
}

private fun LazyListScope.interfaceRows(selectedId: String?) {
    FakeData.interfaces.sortedWith(compareBy({ it.ready > 0 }, { it.name })).forEach { i ->
        item {
            val sel = i.id == selectedId
            ListItem(
                modifier = if (sel) Modifier.padding(horizontal = 8.dp).clip(MaterialTheme.shapes.large) else Modifier,
                colors = ListItemDefaults.colors(containerColor = if (sel) MaterialTheme.colorScheme.secondaryContainer else clear),
                leadingContent = {
                    if (sel) IconCircle(deviceIcon(i.id), container = MaterialTheme.colorScheme.surface, content = MaterialTheme.colorScheme.onSurface)
                    else IconCircle(deviceIcon(i.id))
                },
                headlineContent = { Text(i.name) },
                supportingContent = {
                    Column {
                        Text(i.id, style = HalType.monoSmall)
                        Text(
                            (i.defaultProvider?.let { "Default: $it · " } ?: "") +
                                "${i.ready} of ${if (i.total == 1) "1 provider" else "${i.total} providers"} ready",
                        )
                    }
                },
                trailingContent = if (i.ready == 0) ({ StatusLabel(Status.Error, "No provider", Icons.Outlined.Block) }) else null,
            )
        }
    }
}

@Composable
private fun PrinterDetailA(modifier: Modifier = Modifier) {
    Column(modifier) {
        Row(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            IconCircle(deviceIcon("printer"), size = 48.dp)
            Column {
                Text("Printer", style = MaterialTheme.typography.headlineSmall)
                Text("printer · v1 · escpos, tspl, zpl, image, cut", style = HalType.monoBody, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Box(Modifier.padding(start = 16.dp)) { DefinedBy("printer") }
        ProvidersTabs(first = "Providers 5", second = "Methods 5")
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 16.dp)) {
            item { ProvidersIntroA() }
            item { SectionHeader("Preferred order", top = 8.dp) }
            item { Column { V2ProviderRows() } }
            item { SectionHeader("Not supported on this device") }
            item { Column { V2UnsupportedRows() } }
        }
    }
}

@Composable
private fun ProvidersTabs(first: String, second: String) {
    SecondaryScrollableTabRow(selectedTabIndex = 0, containerColor = MaterialTheme.colorScheme.surface, edgePadding = 16.dp) {
        Tab(selected = true, onClick = {}, text = { Text(first) })
        Tab(selected = false, onClick = {}, text = { Text(second) }, unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ProvidersIntroA() {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Apps that use Printer get the first one that is on and connected. Move one up to prefer it.", style = MaterialTheme.typography.bodyMedium)
        Text(
            "Calls to printer.* without @pluginId go to the default.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ------------------------------------------------------------------ V2A-04 Interface providers (phone)

@Composable
fun V2AInterfaceProvidersPhoneScreen() {
    Scaffold(
        topBar = { V2TopBar("Printer", showDev = false, back = true, leadingIcon = deviceIcon("printer")) },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { pad ->
        Column(Modifier.padding(pad)) {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("printer", style = HalType.monoBody, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("v1 · escpos, tspl, zpl, image, cut", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Box(Modifier.padding(start = 16.dp)) { DefinedBy("printer") }
            ProvidersTabs(first = "Providers 5", second = "Methods 5")
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 16.dp)) {
                item { ProvidersIntroA() }
                item { SectionHeader("Preferred order", top = 8.dp) }
                item { Column { V2ProviderRows() } }
                item { SectionHeader("Not supported on this device") }
                item { Column { V2UnsupportedRows() } }
            }
        }
    }
}
