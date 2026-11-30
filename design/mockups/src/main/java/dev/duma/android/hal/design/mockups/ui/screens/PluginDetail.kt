@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.duma.android.hal.design.mockups.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Error
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Schema
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.UsbOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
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
import dev.duma.android.hal.design.mockups.fake.Plugin
import dev.duma.android.hal.design.mockups.fake.PluginState
import dev.duma.android.hal.design.mockups.fake.Source
import dev.duma.android.hal.design.mockups.ui.components.Banner
import dev.duma.android.hal.design.mockups.ui.components.CenteredColumn
import dev.duma.android.hal.design.mockups.ui.components.CopyableRow
import dev.duma.android.hal.design.mockups.ui.components.EmptyState
import dev.duma.android.hal.design.mockups.ui.components.EventCard
import dev.duma.android.hal.design.mockups.ui.components.HalTopBar
import dev.duma.android.hal.design.mockups.ui.components.MethodCard
import dev.duma.android.hal.design.mockups.ui.components.SectionHeader
import dev.duma.android.hal.design.mockups.ui.components.ServiceStoppedState
import dev.duma.android.hal.design.mockups.ui.components.Status
import dev.duma.android.hal.design.mockups.ui.components.StatusLabel
import dev.duma.android.hal.design.mockups.ui.components.plural
import dev.duma.android.hal.design.mockups.ui.theme.HalTheme
import dev.duma.android.hal.design.mockups.ui.theme.HalType

enum class PluginTab(val label: String) { Overview("Overview"), Methods("Methods"), Events("Events"), Interfaces("Interfaces") }

data class PluginDetailState(
    val pluginId: String?,
    val tab: PluginTab = PluginTab.Overview,
    val expanded: Set<String> = emptySet(),
    val keyboardFilterOn: Boolean = false,
    val notFound: Boolean = false,
)

/** Phone: full-screen plugin detail (no bottom navigation, back arrow). */
@Composable
fun PluginDetailScreen(state: PluginDetailState) {
    Scaffold(
        topBar = { HalTopBar(state.pluginId?.let { FakeData.plugin(it).name } ?: "Plugin", showDev = false, back = true) },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { pad -> Column(Modifier.padding(pad)) { PluginDetailBody(state, Modifier.weight(1f)) } }
}

@Composable
fun PluginDetailBody(state: PluginDetailState, modifier: Modifier = Modifier, paneTitle: Boolean = false) {
    if (state.notFound || state.pluginId == null) {
        EmptyState(
            Icons.Outlined.Error, "Plugin not available", "It may have been uninstalled or the service restarted.", modifier,
        ) { Button(onClick = {}) { Text("Back to plugins") } }
        return
    }
    val p = FakeData.plugin(state.pluginId)
    Column(modifier) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = if (paneTitle) 16.dp else 0.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (paneTitle) Text(p.name, style = MaterialTheme.typography.headlineSmall)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(p.id, style = HalType.monoBody, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("v${p.version} · ${p.sourceLabel}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (p.state == PluginState.Active) StatusLabel(Status.Ok, "Active", modifier = Modifier.padding(top = 4.dp))
        }
        val tabs = buildList {
            add(PluginTab.Overview to "Overview")
            if (p.methods > 0) add(PluginTab.Methods to "Methods ${p.methods}")
            if (p.events > 0) add(PluginTab.Events to "Events ${p.events}")
            if (p.providesInterface != null) add(PluginTab.Interfaces to "Interfaces 1")
        }
        SecondaryTabRow(selectedTabIndex = tabs.indexOfFirst { it.first == state.tab }.coerceAtLeast(0), containerColor = MaterialTheme.colorScheme.surface) {
            tabs.forEach { (t, label) -> Tab(selected = t == state.tab, onClick = {}, text = { Text(label, maxLines = 1) }) }
        }
        CenteredColumn(840.dp, Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (state.tab) {
                    PluginTab.Overview -> overview(p, state)
                    PluginTab.Methods -> methods(p, state)
                    PluginTab.Events -> events(p, state)
                    PluginTab.Interfaces -> interfaces(p)
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.overview(p: Plugin, state: PluginDetailState) {
    val fullyExperimental = p.state == PluginState.Experimental || p.state == PluginState.ExperimentalOff
    if (p.state == PluginState.NotConnected) item {
        Banner(Status.Neutral, "Hardware not connected", "This plugin starts working when its device is attached.", Modifier.padding(horizontal = 16.dp), icon = Icons.Outlined.UsbOff)
    }
    if (p.state == PluginState.NotSupported) item {
        Banner(
            Status.Error, "Not supported on this device",
            "This device doesn't have the hardware this plugin needs. Its methods can't be called.", Modifier.padding(horizontal = 16.dp),
            icon = Icons.Outlined.Block,
        )
    }
    if (fullyExperimental) item {
        Banner(Status.Warning, "Experimental plugin", "Its methods may change or fail. They are off until you turn them on.", Modifier.padding(horizontal = 16.dp), icon = Icons.Outlined.Science)
    }
    if (p.keyboardRules.isNotEmpty()) item { KeyboardFilterCard(p, state.keyboardFilterOn) }
    val expN = p.experimentalMethods + p.experimentalEvents
    if (expN > 0) item {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = { Icon(Icons.Outlined.Science, null) },
            headlineContent = { Text("Experimental methods") },
            supportingContent = {
                Text(
                    buildString {
                        append(plural(p.experimentalMethods, "method"))
                        if (p.experimentalEvents > 0) append(" and ${plural(p.experimentalEvents, "event")}")
                        append(" that may change or fail.")
                    },
                )
            },
            trailingContent = { Switch(checked = p.experimentalOptIn, onCheckedChange = null) },
        )
    }
    if (p.settings.isNotEmpty()) {
        item { SectionHeader("Settings", top = 12.dp) }
        items(p.settings.size) { i ->
            val s = p.settings[i]
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                headlineContent = { Text(s.title) },
                supportingContent = s.description?.let { d -> { Text(d) } },
                trailingContent = { Switch(checked = s.on, onCheckedChange = null) },
            )
        }
    }
    item { SectionHeader("About", top = 12.dp) }
    item {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            overlineContent = { Text("Source") },
            headlineContent = { Text(if (p.source is Source.External) "External app" else "Built-in") },
            supportingContent = (p.source as? Source.External)?.let { s -> { Text(s.pkg, style = HalType.monoSmall) } },
        )
    }
    if (p.capabilities.isNotEmpty()) item {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            overlineContent = { Text("Capabilities") },
            headlineContent = {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    p.capabilities.forEach { StatusLabel(Status.Info, it, null) }
                }
            },
        )
    }
}

@Composable
private fun KeyboardFilterCard(p: Plugin, on: Boolean) {
    OutlinedCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
        Column(Modifier.padding(bottom = 16.dp)) {
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                leadingContent = { Icon(Icons.Outlined.Keyboard, null) },
                headlineContent = { Text("Keyboard filter") },
                supportingContent = { Text("Stops this device from typing into other apps.") },
                trailingContent = { if (on) StatusLabel(Status.Ok, "On") else StatusLabel(Status.Warning, "Off") },
            )
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column {
                    Text("Matches", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(p.keyboardRules.joinToString(" · "), style = HalType.monoBody)
                }
                if (!on) FilledTonalButton(onClick = {}) {
                    Icon(Icons.Outlined.OpenInNew, null, Modifier.padding(end = 8.dp).then(Modifier))
                    Text("Open accessibility settings")
                }
                Text(
                    "Shows the Android setting only. Test with the device to confirm.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.methods(p: Plugin, state: PluginDetailState) {
    if (p.experimentalMethods > 0) item {
        Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = true, onClick = {}, label = { Text("Experimental ${p.experimentalMethods}") }, leadingIcon = { Icon(Icons.Outlined.Science, null, Modifier.padding(0.dp)) })
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            TextButton(onClick = {}) { Text("Expand all") }
        }
    } else item {
        Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), horizontalArrangement = Arrangement.End) { TextButton(onClick = {}) { Text("Expand all") } }
    }
    p.methodDocs.groupBy { it.group }.forEach { (group, docs) ->
        item { SectionHeader(group, top = 4.dp) }
        docs.forEach { m -> item { MethodCard(m, m.id in state.expanded, Modifier.padding(horizontal = 16.dp)) } }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.events(p: Plugin, state: PluginDetailState) {
    p.eventDocs.forEach { e -> item { EventCard(e, e.id in state.expanded, Modifier.padding(horizontal = 16.dp)) } }
}

private fun androidx.compose.foundation.lazy.LazyListScope.interfaces(p: Plugin) {
    item { SectionHeader("Provides", top = 8.dp) }
    item {
        OutlinedCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
            Column(Modifier.padding(bottom = 16.dp)) {
                val iface = FakeData.interfaces.first { it.id == p.providesInterface }
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = { Icon(Icons.Outlined.Schema, null) },
                    headlineContent = { Text(iface.name) },
                    supportingContent = { Row { Text(iface.id, style = HalType.monoSmall); Text(" · v${iface.version} · priority 100") } },
                    trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
                )
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Advertised features", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("escpos", "tspl", "image", "cut").forEach { StatusLabel(Status.Info, it, null) }
                    }
                    if (iface.id == "printer") {
                        Text("Supports 4 of 5 methods", style = MaterialTheme.typography.bodyMedium)
                        Text("Not supported: printer.printZpl (needs zpl)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
