@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.service.ui.hardware

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Schema
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.components.EmptyState
import dev.duma.android.hal.service.ui.components.IconCircle
import dev.duma.android.hal.service.ui.components.SectionHeader
import dev.duma.android.hal.service.ui.components.ServiceStoppedState
import dev.duma.android.hal.service.ui.components.Status
import dev.duma.android.hal.service.ui.components.StatusLabel
import dev.duma.android.hal.service.ui.components.deviceIcon
import dev.duma.android.hal.service.ui.shell.LocalComfortable
import dev.duma.android.hal.service.ui.theme.HalType

/**
 * The list half of Hardware: Plugins | Interfaces tabs over a list. Full width on narrow windows, the
 * 360dp pane on wide ones ([inset] then pads rows so the selected row's rounded background has room).
 */
@Composable
fun HardwareListPane(
    tab: HardwareTab,
    state: HardwareUiState,
    selected: HardwareRef?,
    callbacks: HardwareCallbacks,
    modifier: Modifier = Modifier,
    inset: Boolean = false,
) {
    val initial = LocalHardwareInitial.current
    var filter by rememberSaveable(initial.filterNonce) { mutableStateOf(initial.filter) }
    val lists = state.lists
    Column(modifier) {
        PrimaryTabRow(
            selectedTabIndex = tab.ordinal,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ) {
            Tab(
                selected = tab == HardwareTab.Plugins,
                onClick = { callbacks.onSelectTab(HardwareTab.Plugins) },
                text = {
                    Text(if (lists != null) stringResource(R.string.hw_tab_plugins, lists.plugins.items.size) else stringResource(R.string.hw_tab_plugins_plain))
                },
            )
            Tab(
                selected = tab == HardwareTab.Interfaces,
                onClick = { callbacks.onSelectTab(HardwareTab.Interfaces) },
                text = {
                    Text(if (lists != null) stringResource(R.string.hw_tab_interfaces, lists.interfaces.items.size) else stringResource(R.string.hw_tab_interfaces_plain))
                },
            )
        }
        Box(Modifier.weight(1f).fillMaxSize()) {
            when {
                !state.loaded -> Unit
                lists == null -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                    ServiceStoppedState(callbacks.onStart, body = stringResource(R.string.hw_stopped_body))
                }
                tab == HardwareTab.Plugins -> PluginList(lists.plugins, filter, { filter = it }, selected, callbacks, inset)
                else -> InterfaceList(lists.interfaces, selected, callbacks, inset)
            }
        }
    }
}

private val listBottomPadding = PaddingValues(bottom = 16.dp)

@Composable
private fun PluginList(
    plugins: PluginListUi,
    filter: PluginFilter,
    onFilter: (PluginFilter) -> Unit,
    selected: HardwareRef?,
    callbacks: HardwareCallbacks,
    inset: Boolean,
) {
    if (plugins.items.isEmpty() && plugins.apps.isEmpty()) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            EmptyState(Icons.Outlined.Memory, stringResource(R.string.hw_plugins_empty_title), stringResource(R.string.hw_plugins_empty_body))
        }
        return
    }
    val sections = plugins.sections(filter)
    val apps = plugins.appsFor(filter)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = listBottomPadding) {
        item(key = "chips") { PluginFilterChips(plugins, filter, onFilter) }
        if (sections.isEmpty() && apps.isEmpty()) {
            item(key = "none") {
                EmptyState(
                    Icons.Outlined.Memory, stringResource(R.string.hw_plugins_filter_empty), "",
                    action = { TextButton({ onFilter(PluginFilter.All) }) { Text(stringResource(R.string.hw_show_all)) } },
                )
            }
        }
        sections.forEach { section ->
            item(key = "h-${section.group}") { SectionHeader(groupTitle(section.group, section.items.size), top = 16.dp) }
            items(section.items, key = { it.id }) { item ->
                PluginRow(item, selected = (selected as? HardwareRef.Plugin)?.id == item.id, inset = inset) {
                    callbacks.onOpen(HardwareRef.Plugin(item.id))
                }
            }
        }
        if (apps.isNotEmpty()) {
            item(key = "apps-h") { SectionHeader(stringResource(R.string.hw_apps_header, apps.size), top = 16.dp) }
            items(apps, key = { "app-" + it.packageName }) { app -> BundleAppRow(app, inset, callbacks.onOpenAppInfo) }
        }
    }
}

@Composable
private fun groupTitle(group: PluginGroup, count: Int) = stringResource(
    when (group) {
        PluginGroup.Active -> R.string.hw_group_active
        PluginGroup.Experimental -> R.string.hw_group_experimental
        PluginGroup.ContractIgnored -> R.string.hw_group_contract_ignored
        PluginGroup.NotConnected -> R.string.hw_group_not_connected
        PluginGroup.NotSupported -> R.string.hw_group_not_supported
    },
    count,
)

@Composable
private fun PluginFilterChips(plugins: PluginListUi, filter: PluginFilter, onFilter: (PluginFilter) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PluginFilter.entries.forEach { f ->
            val label = stringResource(
                when (f) {
                    PluginFilter.All -> R.string.hw_filter_all
                    PluginFilter.Active -> R.string.hw_filter_active
                    PluginFilter.Issues -> R.string.hw_filter_issues
                    PluginFilter.Experimental -> R.string.hw_filter_experimental
                },
                plugins.count(f),
            )
            FilterChip(
                selected = filter == f,
                onClick = { onFilter(f) },
                label = { Text(label) },
                leadingIcon = if (filter == f) ({ Icon(Icons.Outlined.Check, null) }) else null,
            )
        }
    }
}

@Composable
internal fun rowModifier(selected: Boolean, inset: Boolean): Modifier {
    val comfortable = LocalComfortable.current
    return Modifier
        .then(if (inset) Modifier.padding(horizontal = 8.dp).clip(MaterialTheme.shapes.large) else Modifier)
        .defaultMinSize(minHeight = if (comfortable) 72.dp else 56.dp)
}

@Composable
private fun rowColors(selected: Boolean) = ListItemDefaults.colors(
    containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
)

@Composable
fun PluginRow(item: PluginListItem, selected: Boolean, inset: Boolean, onClick: () -> Unit) {
    val source = sourceText(item.source)
    val status = pluginStatusText(item.status)
    val counts = countsText(item.methods, item.events)
    val meta = if (counts != null) stringResource(R.string.hw_row_meta_counts, item.version, source, counts)
    else stringResource(R.string.hw_row_meta, item.version, source)
    val spoken = buildString {
        append(item.name).append(", ").append(item.id).append(", ").append(meta)
        if (item.status != PluginStatus.Active) append(", ").append(status)
        if (item.keyboardFilterOff) append(", ").append(stringResource(R.string.hw_filter_off))
    }
    val kindCd = stringResource(if (item.source == SourceKind.External) R.string.hw_plugin_external_cd else R.string.hw_plugin_builtin_cd)
    ListItem(
        modifier = rowModifier(selected, inset)
            .clickable(onClickLabel = stringResource(R.string.hw_open_plugin_details), onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = spoken },
        colors = rowColors(selected),
        leadingContent = {
            Box(Modifier.semantics { contentDescription = kindCd }) {
                IconCircle(if (item.source == SourceKind.External) Icons.Outlined.Extension else Icons.Outlined.Memory)
            }
        },
        headlineContent = { Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.id, style = HalType.monoSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(meta)
                if (item.status != PluginStatus.Active || item.keyboardFilterOff) {
                    LabelRow(Modifier.padding(top = 4.dp)) {
                        if (item.status != PluginStatus.Active) PluginStatusLabel(item.status)
                        if (item.keyboardFilterOff) {
                            StatusLabel(Status.Warning, stringResource(R.string.hw_filter_off), icon = Icons.Outlined.Keyboard)
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun InterfaceList(interfaces: InterfaceListUi, selected: HardwareRef?, callbacks: HardwareCallbacks, inset: Boolean) {
    if (interfaces.items.isEmpty()) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            EmptyState(Icons.Outlined.Schema, stringResource(R.string.hw_interfaces_empty_title), stringResource(R.string.hw_interfaces_empty_body))
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp)) {
        items(interfaces.items, key = { it.id }) { item ->
            InterfaceRow(item, selected = (selected as? HardwareRef.Interface)?.id == item.id, inset = inset) {
                callbacks.onOpen(HardwareRef.Interface(item.id))
            }
        }
    }
}

@Composable
fun InterfaceRow(item: InterfaceListItem, selected: Boolean, inset: Boolean, onClick: () -> Unit) {
    val ready = androidx.compose.ui.res.pluralStringResource(R.plurals.hw_providers_ready, item.total, item.ready, item.total)
    val text = if (item.defaultProviderName != null) stringResource(R.string.hw_interface_default, item.defaultProviderName, ready) else ready
    val noProvider = item.ready == 0
    val spoken = buildString {
        append(item.name).append(", ").append(item.id).append(", ").append(text)
        if (noProvider) append(", ").append(stringResource(R.string.hw_interface_no_provider))
    }
    ListItem(
        modifier = rowModifier(selected, inset)
            .clickable(onClickLabel = stringResource(R.string.hw_open_interface_details), onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = spoken },
        colors = rowColors(selected),
        leadingContent = {
            IconCircle(
                deviceIcon(item.id),
                container = if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.secondaryContainer,
            )
        },
        headlineContent = { Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    buildAnnotatedString { withStyle(HalType.monoSmall.toSpanStyle()) { append(item.id) } },
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(text)
                if (noProvider) {
                    StatusLabel(Status.Error, stringResource(R.string.hw_interface_no_provider), icon = Icons.Outlined.Block, modifier = Modifier.padding(top = 4.dp))
                }
            }
        },
    )
}
