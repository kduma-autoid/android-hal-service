@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.service.ui.hardware

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Warning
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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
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
import dev.duma.android.hal.service.ui.state.InterfaceHintKind
import dev.duma.android.hal.service.ui.state.Severity
import dev.duma.android.hal.service.ui.theme.HalTheme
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
    // One saved state per tab, so switching Plugins <-> Interfaces keeps each list's scroll position.
    val tabStates = rememberSaveableStateHolder()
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
          tabStates.SaveableStateProvider(tab.name) {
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
    // "Not for this device" is collapsed until asked for; the state survives rotation but not a new visit.
    var notApplicableOpen by rememberSaveable { mutableStateOf(false) }
    val sections = plugins.sections(filter)
    val problemApps = plugins.problemApps(filter)
    val otherApps = plugins.otherApps(filter)
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = listBottomPadding) {
            if (sections.isEmpty() && problemApps.isEmpty() && otherApps.isEmpty()) {
                item(key = "none") {
                    EmptyState(
                        Icons.Outlined.Memory, stringResource(R.string.hw_plugins_filter_empty), "",
                        action = { TextButton({ onFilter(PluginFilter.All) }) { Text(stringResource(R.string.hw_show_all)) } },
                    )
                }
            }
            sections.forEach { section ->
                val count = section.items.size + if (section.group == PluginGroup.Problem) problemApps.size else 0
                if (section.group == PluginGroup.NotApplicable) {
                    item(key = "h-${section.group}") {
                        CollapsibleHeader(groupTitle(section.group, count), notApplicableOpen) { notApplicableOpen = !notApplicableOpen }
                    }
                    if (!notApplicableOpen) return@forEach
                } else {
                    item(key = "h-${section.group}") {
                        SectionHeader(groupTitle(section.group, count), top = 16.dp, color = if (section.group == PluginGroup.Problem) HalTheme.colors.warning else MaterialTheme.colorScheme.primary)
                    }
                }
                items(section.items, key = { it.id }) { item ->
                    PluginRow(item, selected = (selected as? HardwareRef.Plugin)?.id == item.id, inset = inset) {
                        callbacks.onOpen(HardwareRef.Plugin(item.id))
                    }
                }
                if (section.group == PluginGroup.Problem) {
                    items(problemApps, key = { "app-" + it.packageName }) { app -> BundleAppRow(app, inset, callbacks.onOpenAppInfo) }
                }
            }
            // Apps with a problem but no plugin problem still need their section.
            if (problemApps.isNotEmpty() && sections.none { it.group == PluginGroup.Problem }) {
                item(key = "h-apps-problem") { SectionHeader(groupTitle(PluginGroup.Problem, problemApps.size), top = 16.dp, color = HalTheme.colors.warning) }
                items(problemApps, key = { "app-" + it.packageName }) { app -> BundleAppRow(app, inset, callbacks.onOpenAppInfo) }
            }
            if (otherApps.isNotEmpty()) {
                item(key = "apps-h") { SectionHeader(stringResource(R.string.hw_apps_header, otherApps.size), top = 16.dp) }
                items(otherApps, key = { "app-" + it.packageName }) { app -> BundleAppRow(app, inset, callbacks.onOpenAppInfo) }
            }
        }
        if (plugins.experimental > 0) PluginFilterChips(plugins, filter, onFilter)
    }
}

@Composable
private fun CollapsibleHeader(text: String, open: Boolean, onToggle: () -> Unit) {
    val state = stringResource(if (open) R.string.hw_collapse else R.string.hw_expand)
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClickLabel = state, role = Role.Button, onClick = onToggle)
            .defaultMinSize(minHeight = 48.dp)
            .padding(start = 16.dp, end = 16.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun groupTitle(group: PluginGroup, count: Int) = stringResource(
    when (group) {
        PluginGroup.Problem -> R.string.hw_group_problem
        PluginGroup.Working -> R.string.hw_group_working
        PluginGroup.Connectable -> R.string.hw_group_connectable
        PluginGroup.NotApplicable -> R.string.hw_group_not_applicable
        PluginGroup.Experimental -> R.string.hw_group_experimental
    },
    count,
)

/** The one chip: experimental plugins are hidden unless asked for (pinned under the list, spec 2B). */
@Composable
private fun PluginFilterChips(plugins: PluginListUi, filter: PluginFilter, onFilter: (PluginFilter) -> Unit) {
    val on = filter == PluginFilter.Experimental
    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = on,
            onClick = { onFilter(if (on) PluginFilter.All else PluginFilter.Experimental) },
            label = { Text(stringResource(R.string.hw_filter_experimental, plugins.experimental)) },
            leadingIcon = if (on) ({ Icon(Icons.Outlined.Check, null) }) else null,
        )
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
    val muted = item.status.severity == Severity.NotApplicable
    val quiet = muted || item.status.severity == Severity.State
    val subColor = MaterialTheme.colorScheme.onSurfaceVariant
    val spoken = buildString {
        append(item.name)
        item.description?.let { append(", ").append(it) }
        append(", ").append(item.id).append(", ").append(meta)
        if (item.status != PluginStatus.Active) append(", ").append(status)
        if (item.keyboardFilterOff) append(", ").append(stringResource(R.string.hw_filter_off))
        if (item.errorNotices > 0) append(", ").append(pluralStringResource(R.plurals.hw_notice_errors, item.errorNotices, item.errorNotices))
        if (item.warningNotices > 0) append(", ").append(pluralStringResource(R.plurals.hw_notice_warnings, item.warningNotices, item.warningNotices))
    }
    val kindCd = stringResource(when (item.source) {
        SourceKind.External -> R.string.hw_plugin_external_cd
        SourceKind.AppEmbedded -> R.string.hw_plugin_app_embedded_cd
        else -> R.string.hw_plugin_builtin_cd
    })
    ListItem(
        modifier = rowModifier(selected, inset)
            .clickable(onClickLabel = stringResource(R.string.hw_open_plugin_details), onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = spoken },
        colors = rowColors(selected),
        leadingContent = {
            Box(Modifier.semantics { contentDescription = kindCd }) {
                IconCircle(
                    if (item.source == SourceKind.External || item.source == SourceKind.AppEmbedded) Icons.Outlined.Extension else Icons.Outlined.Memory,
                    container = if (muted) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.secondaryContainer,
                    content = if (muted) subColor else MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        },
        headlineContent = { Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis, color = if (muted) subColor else Color.Unspecified) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                item.description?.let { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                if (item.status == PluginStatus.NotConnected) {
                    // The id and the neutral label share one line; there is nothing to say about methods of an absent device.
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(item.id, Modifier.weight(1f), style = HalType.monoSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        PluginStatusLabel(item.status)
                    }
                    if (item.alertNotices > 0) {
                        LabelRow(Modifier.padding(top = 4.dp)) { NoticeCountLabels(item.warningNotices, item.errorNotices) }
                    }
                } else {
                    Text(item.id, style = HalType.monoSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!quiet || muted) Text(meta)
                    val exceptional = (item.status != PluginStatus.Active && !muted) || item.keyboardFilterOff || item.alertNotices > 0
                    if (exceptional) {
                        LabelRow(Modifier.padding(top = 4.dp)) {
                            if (item.status != PluginStatus.Active) PluginStatusLabel(item.status)
                            if (item.keyboardFilterOff) {
                                StatusLabel(Status.Warning, stringResource(R.string.hw_filter_off), icon = Icons.Outlined.Keyboard)
                            }
                            NoticeCountLabels(item.warningNotices, item.errorNotices)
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
    val available = interfaces.items.filter { it.available }
    val unavailable = interfaces.items.filter { !it.available }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        if (available.isNotEmpty()) {
            item(key = "h-available") { SectionHeader(stringResource(R.string.hw_if_group_available, available.size), top = 12.dp) }
            items(available, key = { it.id }) { item ->
                InterfaceRow(item, selected = (selected as? HardwareRef.Interface)?.id == item.id, inset = inset) {
                    callbacks.onOpen(HardwareRef.Interface(item.id))
                }
            }
        }
        if (unavailable.isNotEmpty()) {
            item(key = "h-unavailable") { SectionHeader(stringResource(R.string.hw_if_group_unavailable, unavailable.size), top = 16.dp) }
            items(unavailable, key = { it.id }) { item ->
                InterfaceRow(item, selected = (selected as? HardwareRef.Interface)?.id == item.id, inset = inset) {
                    callbacks.onOpen(HardwareRef.Interface(item.id))
                }
            }
        }
    }
}

/** An unavailable interface is muted and says what would make it available, in neutral words; no red. */
@Composable
fun InterfaceRow(item: InterfaceListItem, selected: Boolean, inset: Boolean, onClick: () -> Unit) {
    val ready = androidx.compose.ui.res.pluralStringResource(R.plurals.hw_providers_ready, item.total, item.ready, item.total)
    val text = when (item.hint.kind) {
        InterfaceHintKind.None ->
            if (item.defaultProviderName != null) stringResource(R.string.hw_interface_default, item.defaultProviderName, ready) else ready
        InterfaceHintKind.Connect -> stringResource(R.string.interfaces_hint_connect, item.hint.providerName.orEmpty())
        InterfaceHintKind.SwitchedOff -> stringResource(R.string.interfaces_hint_switched_off, item.hint.providerName.orEmpty())
        InterfaceHintKind.NothingProvides -> stringResource(R.string.interfaces_hint_nothing)
    }
    val problem = item.severity == Severity.Problem
    val muted = !item.available
    val subColor = MaterialTheme.colorScheme.onSurfaceVariant
    val spoken = buildString {
        append(item.name)
        item.description?.let { append(", ").append(it) }
        append(", ").append(item.id).append(", ").append(text)
        if (problem) append(", ").append(stringResource(R.string.interfaces_provider_off))
    }
    ListItem(
        modifier = rowModifier(selected, inset)
            .clickable(onClickLabel = stringResource(R.string.hw_open_interface_details), onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = spoken },
        colors = rowColors(selected),
        leadingContent = {
            IconCircle(
                deviceIcon(item.id),
                container = when {
                    selected -> MaterialTheme.colorScheme.surface
                    muted -> MaterialTheme.colorScheme.surfaceContainerHigh
                    else -> MaterialTheme.colorScheme.secondaryContainer
                },
                content = if (muted) subColor else MaterialTheme.colorScheme.onSecondaryContainer,
            )
        },
        headlineContent = { Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                item.description?.let { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                Text(
                    buildAnnotatedString { withStyle(HalType.monoSmall.toSpanStyle()) { append(item.id) } },
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(text)
                if (problem) {
                    StatusLabel(Status.Warning, stringResource(R.string.interfaces_provider_off), icon = Icons.Outlined.Warning, modifier = Modifier.padding(top = 4.dp))
                }
            }
        },
    )
}
