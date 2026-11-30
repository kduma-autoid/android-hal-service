@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.design.mockups.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Schema
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.UsbOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.design.mockups.fake.FakeData
import dev.duma.android.hal.design.mockups.fake.InterfaceInfo
import dev.duma.android.hal.design.mockups.fake.Plugin
import dev.duma.android.hal.design.mockups.fake.PluginState
import dev.duma.android.hal.design.mockups.ui.components.EmptyState
import dev.duma.android.hal.design.mockups.ui.components.HalNavFrame
import dev.duma.android.hal.design.mockups.ui.components.HalTopBar
import dev.duma.android.hal.design.mockups.ui.components.IconCircle
import dev.duma.android.hal.design.mockups.ui.components.ListDetailRow
import dev.duma.android.hal.design.mockups.ui.components.NavDest
import dev.duma.android.hal.design.mockups.ui.components.SectionHeader
import dev.duma.android.hal.design.mockups.ui.components.ServiceStoppedState
import dev.duma.android.hal.design.mockups.ui.components.Status
import dev.duma.android.hal.design.mockups.ui.components.StatusLabel
import dev.duma.android.hal.design.mockups.ui.components.isExpanded
import dev.duma.android.hal.design.mockups.ui.components.plural
import dev.duma.android.hal.design.mockups.ui.theme.HalType

enum class HwTab { Plugins, Interfaces }
enum class PluginFilter(val label: String) { All("All"), Active("Active"), Issues("Issues"), Experimental("Experimental") }

data class HardwareUiState(
    val tab: HwTab = HwTab.Plugins,
    val filter: PluginFilter = PluginFilter.All,
    val running: Boolean = true,
    val selectedPlugin: PluginDetailState? = null,
    val selectedInterface: InterfaceDetailState? = null,
)

private fun Plugin.isIssue() = state == PluginState.NotConnected || state == PluginState.NotSupported
private fun Plugin.isExperimental() = state == PluginState.Experimental || state == PluginState.ExperimentalOff

@Composable
fun HardwareScreen(state: HardwareUiState) {
    HalNavFrame(NavDest.Hardware, attentionBadge = true) {
        if (isExpanded()) {
            ListDetailRow(
                list = { HardwareListPane(state, selectedId = state.selectedPlugin?.pluginId ?: state.selectedInterface?.interfaceId) },
                detail = {
                    when {
                        state.tab == HwTab.Plugins && state.selectedPlugin != null ->
                            PluginDetailBody(state.selectedPlugin, Modifier.fillMaxSize(), paneTitle = true)
                        state.tab == HwTab.Interfaces && state.selectedInterface != null ->
                            InterfaceDetailBody(state.selectedInterface, Modifier.fillMaxSize(), paneTitle = true)
                        else -> EmptyState(Icons.Outlined.Memory, "Select a plugin", "Choose an item to see its details.")
                    }
                },
            )
        } else HardwareListPane(state, selectedId = null)
    }
}

@Composable
fun HardwareListPane(state: HardwareUiState, selectedId: String?) {
    Scaffold(topBar = { HalTopBar("Hardware", settings = true) }, containerColor = MaterialTheme.colorScheme.surface) { pad ->
        Column(Modifier.padding(pad)) {
            PrimaryTabRow(selectedTabIndex = state.tab.ordinal, containerColor = MaterialTheme.colorScheme.surface) {
                Tab(selected = state.tab == HwTab.Plugins, onClick = {}, text = { Text("Plugins") })
                Tab(selected = state.tab == HwTab.Interfaces, onClick = {}, text = { Text("Interfaces") })
            }
            if (!state.running) {
                ServiceStoppedState(modifier = Modifier.weight(1f))
            } else LazyColumn(Modifier.weight(1f).fillMaxSize(), contentPadding = PaddingValues(bottom = 8.dp)) {
                if (state.tab == HwTab.Plugins) pluginItems(state.filter, selectedId) else interfaceItems(selectedId)
            }
        }
    }
}

private fun LazyListScope.pluginItems(filter: PluginFilter, selectedId: String?) {
    val all = FakeData.plugins
    val counts = mapOf(
        PluginFilter.All to all.size,
        PluginFilter.Active to all.count { it.state == PluginState.Active },
        PluginFilter.Issues to all.count { it.isIssue() },
        PluginFilter.Experimental to all.count { it.isExperimental() },
    )
    item {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PluginFilter.entries.forEach { f ->
                val sel = f == filter
                FilterChip(
                    selected = sel, onClick = {}, label = { Text("${f.label} ${counts[f]}") },
                    leadingIcon = if (sel) ({ Icon(Icons.Outlined.Check, null, Modifier.padding(0.dp)) }) else null,
                )
            }
        }
    }
    val groups = listOf(
        "Active" to all.filter { it.state == PluginState.Active },
        "Experimental" to all.filter { it.isExperimental() },
        "Not connected" to all.filter { it.state == PluginState.NotConnected },
        "Not supported on this device" to all.filter { it.state == PluginState.NotSupported },
    )
    groups.forEach { (title, list) ->
        val shown = when (filter) {
            PluginFilter.All -> list
            PluginFilter.Active -> list.filter { it.state == PluginState.Active }
            PluginFilter.Issues -> list.filter { it.isIssue() }
            PluginFilter.Experimental -> list.filter { it.isExperimental() }
        }
        if (shown.isNotEmpty()) {
            item { SectionHeader("$title · ${shown.size}", top = 16.dp) }
            shown.forEach { p -> item { PluginRow(p, selected = p.id == selectedId) } }
        }
    }
}

@Composable
private fun PluginRow(p: Plugin, selected: Boolean) {
    ListItem(
        modifier = if (selected) Modifier.padding(horizontal = 8.dp).clip(MaterialTheme.shapes.large) else Modifier,
        colors = ListItemDefaults.colors(containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent),
        leadingContent = {
            val ic = if (p.isExternal) Icons.Outlined.Extension else Icons.Outlined.Memory
            if (selected) IconCircle(ic, container = MaterialTheme.colorScheme.surface, content = MaterialTheme.colorScheme.onSurface) else IconCircle(ic)
        },
        headlineContent = { Text(p.name) },
        supportingContent = {
            Column {
                Text(p.id, style = HalType.monoSmall)
                Text("v${p.version} · ${p.sourceLabel} · ${plural(p.methods, "method")}, ${plural(p.events, "event")}")
            }
        },
        trailingContent = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                if (p.keyboardRules.isNotEmpty()) Icon(Icons.Outlined.Keyboard, "Keyboard filter is off", tint = dev.duma.android.hal.design.mockups.ui.theme.HalTheme.colors.warning)
                when (p.state) {
                    PluginState.Active -> {}
                    PluginState.Experimental -> StatusLabel(Status.Warning, "Experimental", Icons.Outlined.Science)
                    PluginState.ExperimentalOff -> StatusLabel(Status.Warning, "Experimental · off", Icons.Outlined.Science)
                    PluginState.NotConnected -> StatusLabel(Status.Neutral, "Not connected", Icons.Outlined.UsbOff)
                    PluginState.NotSupported -> StatusLabel(Status.Error, "Not supported", Icons.Outlined.Block)
                }
            }
        },
    )
}

private fun LazyListScope.interfaceItems(selectedId: String?) {
    val sorted = FakeData.interfaces.sortedWith(compareBy<InterfaceInfo> { it.ready > 0 }.thenBy { it.name })
    sorted.forEach { i ->
        item {
            ListItem(
                modifier = if (i.id == selectedId) Modifier.padding(horizontal = 8.dp).clip(MaterialTheme.shapes.large) else Modifier,
                colors = ListItemDefaults.colors(containerColor = if (i.id == selectedId) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent),
                leadingContent = {
                    if (i.id == selectedId) IconCircle(Icons.Outlined.Schema, container = MaterialTheme.colorScheme.surface, content = MaterialTheme.colorScheme.onSurface)
                    else IconCircle(Icons.Outlined.Schema)
                },
                headlineContent = { Text(i.name) },
                supportingContent = {
                    Column {
                        Text(i.id, style = HalType.monoSmall)
                        Text(
                            (i.defaultProvider?.let { "Default: $it · " } ?: "") + "${i.ready} of ${i.total} providers ready",
                        )
                    }
                },
                trailingContent = if (i.ready == 0) ({ StatusLabel(Status.Error, "No provider", Icons.Outlined.Block) }) else null,
            )
        }
    }
}
