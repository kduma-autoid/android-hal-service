@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)

package dev.duma.android.hal.design.mockups.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Error
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Schema
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Search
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
import androidx.compose.material3.OutlinedTextField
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
import dev.duma.android.hal.design.mockups.fake.Plugin
import dev.duma.android.hal.design.mockups.fake.PluginState
import dev.duma.android.hal.design.mockups.fake.Source
import dev.duma.android.hal.design.mockups.ui.components.Banner
import dev.duma.android.hal.design.mockups.ui.components.CopyableRow
import dev.duma.android.hal.design.mockups.ui.components.EmptyState
import dev.duma.android.hal.design.mockups.ui.components.EventCard
import dev.duma.android.hal.design.mockups.ui.components.HalTopBar
import dev.duma.android.hal.design.mockups.ui.components.LabeledValue
import dev.duma.android.hal.design.mockups.ui.components.MethodCard
import dev.duma.android.hal.design.mockups.ui.components.SectionHeader
import dev.duma.android.hal.design.mockups.ui.components.Status
import dev.duma.android.hal.design.mockups.ui.components.StatusLabel
import dev.duma.android.hal.design.mockups.ui.components.plural
import dev.duma.android.hal.design.mockups.ui.theme.HalType

enum class PluginTab(val label: String) { Overview("Overview"), Methods("Methods"), Events("Events"), Interfaces("Interfaces") }

data class PluginDetailState(
    val pluginId: String?,
    val tab: PluginTab = PluginTab.Overview,
    val expanded: Set<String> = emptySet(),
    val notFound: Boolean = false,
    /** Selected group chip on the Methods tab (null = All). */
    val group: String? = null,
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
    val fullyExperimental = p.state == PluginState.Experimental || p.state == PluginState.ExperimentalOff
    Column(modifier) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = if (paneTitle) 16.dp else 0.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (paneTitle) Text(p.name, style = MaterialTheme.typography.headlineSmall)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(p.id, style = HalType.monoBody, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("v${p.version} · ${p.sourceLabel}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (p.state == PluginState.Active) StatusLabel(Status.Ok, "Active", modifier = Modifier.padding(top = 4.dp))
            if (fullyExperimental) StatusLabel(Status.Warning, "Experimental", Icons.Outlined.Science, modifier = Modifier.padding(top = 4.dp))
        }
        val ifaceCount = (if (p.providesInterface != null) 1 else 0) + p.contractIgnored.size
        val tabs = buildList {
            add(PluginTab.Overview to "Overview")
            if (p.methods > 0) add(PluginTab.Methods to "Methods ${p.methods}")
            if (p.events > 0) add(PluginTab.Events to "Events ${p.events}")
            if (ifaceCount > 0) add(PluginTab.Interfaces to "Interfaces $ifaceCount")
        }
        SecondaryScrollableTabRow(
            selectedTabIndex = tabs.indexOfFirst { it.first == state.tab }.coerceAtLeast(0),
            containerColor = MaterialTheme.colorScheme.surface,
            edgePadding = 16.dp,
        ) {
            tabs.forEach { (t, label) ->
                Tab(
                    selected = t == state.tab, onClick = {}, text = { Text(label, maxLines = 1) },
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxSize(), contentPadding = PaddingValues(top = 12.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (state.tab) {
                PluginTab.Overview -> overview(p, fullyExperimental)
                PluginTab.Methods -> methods(p, state)
                PluginTab.Events -> events(p, state)
                PluginTab.Interfaces -> interfaces(p)
            }
        }
    }
}

private fun LazyListScope.overview(p: Plugin, fullyExperimental: Boolean) {
    // 1. status banner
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
        Banner(
            Status.Warning, "Experimental plugin",
            if (p.experimentalOptIn) "Its methods may change or fail. You turned them on for this device."
            else "Its methods may change or fail. They are off until you turn them on.",
            Modifier.padding(horizontal = 16.dp), icon = Icons.Outlined.Science,
        )
    }
    // 2. settings (they are the point of the visit, so above the system cards)
    if (p.settings.isNotEmpty()) {
        item { SectionHeader("Settings", top = 0.dp) }
        p.settings.forEach { s ->
            item {
                ListItem(
                    modifier = Modifier.widthIn(max = 720.dp + 16.dp),
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text(s.title) },
                    supportingContent = s.description?.let { d -> { Text(d) } },
                    trailingContent = { Switch(checked = s.on, onCheckedChange = null) },
                )
            }
        }
    }
    // 3. keyboard filter
    if (p.keyboardRules.isNotEmpty()) item { KeyboardFilterCard(p) }
    // 4. experimental opt-in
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
    // 5. about
    item { SectionHeader("About", top = 12.dp) }
    item {
        LabeledValue("Source") {
            Text(if (p.source is Source.External) "External app" else "Built-in", style = MaterialTheme.typography.bodyLarge)
            (p.source as? Source.External)?.let { Text(it.pkg, style = HalType.monoSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
    // capabilities that only repeat the plugin id are noise (real Sunmi plugins)
    if (p.capabilities.isNotEmpty() && p.capabilities != listOf(p.id)) item {
        LabeledValue("Capabilities") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                p.capabilities.forEach { StatusLabel(Status.Info, it, null) }
            }
        }
    }
}

@Composable
private fun KeyboardFilterCard(p: Plugin) {
    OutlinedCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
        if (p.keyboardFilterOn) {
            // collapsed: nothing needs doing
            Column(Modifier.padding(bottom = 4.dp)) {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = { Icon(Icons.Outlined.Keyboard, null) },
                    headlineContent = { Text("Keyboard filter") },
                    supportingContent = { Text(p.keyboardRules.joinToString(" · "), style = HalType.monoSmall) },
                    trailingContent = { StatusLabel(Status.Ok, "On") },
                )
                TextButton(onClick = {}, Modifier.padding(start = 8.dp)) { Text("Accessibility settings") }
            }
        } else {
            Column(Modifier.padding(bottom = 16.dp)) {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = { Icon(Icons.Outlined.Keyboard, null) },
                    headlineContent = { Text("Keyboard filter") },
                    supportingContent = { Text("Stops this device from typing into other apps.") },
                    trailingContent = { StatusLabel(Status.Warning, "Off") },
                )
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column {
                        Text("Matches", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(p.keyboardRules.joinToString(" · "), style = HalType.monoBody)
                    }
                    FilledTonalButton(onClick = {}) {
                        Icon(Icons.Outlined.OpenInNew, null, Modifier.padding(end = 8.dp))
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
}

private fun LazyListScope.methods(p: Plugin, state: PluginDetailState) {
    val many = p.methodDocs.size >= 10
    val groups = p.methodDocs.map { it.group }.distinct()
    val permissions = p.methodDocs.map { it.permission }.distinct()
    if (permissions.size == 1) item { CopyableRow("Permission for all methods", permissions.first()) }
    if (groups.size >= 2 && many) item {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(selected = state.group == null, onClick = {}, label = { Text("All ${p.methodDocs.size}") })
            groups.forEach { g ->
                FilterChip(selected = state.group == g, onClick = {}, label = { Text("$g ${p.methodDocs.count { it.group == g }}") })
            }
        }
    }
    if (many) item {
        OutlinedTextField(
            value = "", onValueChange = {}, singleLine = true,
            placeholder = { Text("Filter methods") },
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
        )
    }
    if (!many) item {
        Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (p.experimentalMethods > 0) FilterChip(
                selected = true, onClick = {}, label = { Text("Experimental ${p.experimentalMethods}") },
                leadingIcon = { Icon(Icons.Outlined.Science, null) },
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = {}) { Text("Expand all") }
        }
    }
    p.methodDocs.filter { state.group == null || it.group == state.group }.groupBy { it.group }.forEach { (group, docs) ->
        stickyHeader {
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) { SectionHeader(group, top = 4.dp) }
        }
        docs.forEach { m ->
            item {
                MethodCard(
                    m, m.id in state.expanded, Modifier.padding(horizontal = 16.dp),
                    hidePermission = permissions.size == 1, title = m.id.removePrefix(p.id + "."),
                )
            }
        }
    }
}

private fun LazyListScope.events(p: Plugin, state: PluginDetailState) {
    p.eventDocs.forEach { e ->
        item { EventCard(e, e.id in state.expanded, Modifier.padding(horizontal = 16.dp), title = e.id.removePrefix(p.id + ".")) }
    }
}

private fun LazyListScope.interfaces(p: Plugin) {
    if (p.providesInterface != null) {
        item { SectionHeader("Provides", top = 0.dp) }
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
                        val features = if (iface.id == "printer") listOf("escpos", "tspl", "image", "cut") else iface.features
                        if (features.isNotEmpty()) {
                            Text("Advertised features", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                features.forEach { StatusLabel(Status.Info, it, null) }
                            }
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
    if (p.contractIgnored.isNotEmpty()) {
        item { SectionHeader("Defines", top = 12.dp) }
        p.contractIgnored.forEach { (id, holder) ->
            item {
                OutlinedCard(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Outlined.Schema, null)
                            Column(Modifier.weight(1f)) {
                                Text(FakeData.interfaces.firstOrNull { it.id == id }?.name ?: id, style = MaterialTheme.typography.bodyLarge)
                                Text(id, style = HalType.monoSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            StatusLabel(Status.Warning, "Contract ignored")
                        }
                        Text("$id is already defined by $holder.", style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = {}) { Text("Open $holder") }
                    }
                }
            }
        }
    }
}
