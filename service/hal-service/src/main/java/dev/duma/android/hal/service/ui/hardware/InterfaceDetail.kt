@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.service.ui.hardware

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.UsbOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.components.EmptyState
import dev.duma.android.hal.service.ui.components.IconCircle
import dev.duma.android.hal.service.ui.components.SectionHeader
import dev.duma.android.hal.service.ui.components.Status
import dev.duma.android.hal.service.ui.components.StatusLabel
import dev.duma.android.hal.service.ui.components.deviceIcon
import dev.duma.android.hal.service.ui.shell.LocalComfortable
import dev.duma.android.hal.service.ui.shell.windowWidthDp
import dev.duma.android.hal.service.ui.theme.HalType

enum class InterfaceTab { Providers, Methods, Events }

/**
 * Interface detail: who provides it (in preferred order, with on/off) and the contract as documentation.
 * [titleInPane] draws icon and name in the page (wide windows).
 */
@Composable
fun InterfaceDetailContent(
    ui: InterfaceDetailUi,
    callbacks: HardwareCallbacks,
    modifier: Modifier = Modifier,
    titleInPane: Boolean = false,
    /** Arrow buttons side by side instead of stacked. Defaults to "the window is wide". */
    arrowsInRow: Boolean = windowWidthDp() >= 840,
) {
    val tabs = buildList {
        add(InterfaceTab.Providers)
        add(InterfaceTab.Methods)
        if (ui.events.isNotEmpty()) add(InterfaceTab.Events)
    }
    val initialTab0 = LocalHardwareInitial.current.interfaceTab
    var selected by rememberSaveable(ui.id) { mutableStateOf(initialTab0) }
    val tab = selected.takeIf { it in tabs } ?: InterfaceTab.Providers

    Column(modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (titleInPane) {
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    IconCircle(deviceIcon(ui.id), size = 48.dp)
                    Column {
                        Text(ui.name, style = MaterialTheme.typography.headlineSmall)
                        InterfaceMeta(ui)
                    }
                }
            } else {
                InterfaceMeta(ui)
            }
            ui.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp)) }
            ui.definedBy?.let { definer ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.hw_defined_by), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton({ callbacks.onLink(HardwareRef.Plugin(definer.pluginId)) }) {
                        Text(definer.pluginId, style = HalType.monoBody)
                    }
                }
            }
        }
        SecondaryScrollableTabRow(
            selectedTabIndex = tabs.indexOf(tab),
            modifier = Modifier.padding(top = 4.dp),
            edgePadding = 16.dp,
            containerColor = Color.Transparent,
        ) {
            tabs.forEach { t ->
                val label = when (t) {
                    InterfaceTab.Providers -> stringResource(R.string.hw_tab_providers, ui.providerCount)
                    InterfaceTab.Methods -> stringResource(R.string.hw_tab_methods, ui.methods.size)
                    InterfaceTab.Events -> stringResource(R.string.hw_tab_events, ui.events.size)
                }
                Tab(selected = t == tab, onClick = { selected = t }, text = { Text(label, maxLines = 1) })
            }
        }
        when (tab) {
            InterfaceTab.Providers -> ProvidersTab(ui, callbacks, arrowsInRow, Modifier.weight(1f))
            InterfaceTab.Methods -> DocList(
                rows = remember(ui.methods) { methodRows(ui.methods, ui.commonPermission) },
                stateKey = "${ui.id}/imethods",
                filterLabel = stringResource(R.string.hw_filter_methods),
                emptyText = stringResource(R.string.hw_no_methods),
                modifier = Modifier.weight(1f),
                commonPermission = ui.commonPermission,
            )
            InterfaceTab.Events -> DocList(
                rows = remember(ui.events) { eventRows(ui.events) },
                stateKey = "${ui.id}/ievents",
                filterLabel = stringResource(R.string.hw_filter_events),
                emptyText = stringResource(R.string.hw_no_events),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun InterfaceMeta(ui: InterfaceDetailUi) {
    val meta = if (ui.features.isEmpty()) stringResource(R.string.hw_header_interface, ui.version)
    else stringResource(R.string.hw_header_interface_features, ui.version, ui.features.joinToString(", "))
    val mono = HalType.monoBody.toSpanStyle()
    Text(
        buildAnnotatedString {
            withStyle(mono) { append(ui.id) }
            append(" · ")
            append(meta)
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ProvidersTab(ui: InterfaceDetailUi, callbacks: HardwareCallbacks, arrowsInRow: Boolean, modifier: Modifier) {
    if (ui.providerCount == 0) {
        EmptyState(Icons.Outlined.Extension, stringResource(R.string.hw_no_providers_title), stringResource(R.string.hw_no_providers_body, ui.id), modifier.padding(top = 16.dp))
        return
    }
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp)) {
        item(key = "intro") {
            Column(Modifier.padding(horizontal = 16.dp).widthIn(max = DetailTextMaxWidth), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.hw_providers_intro, ui.name), style = MaterialTheme.typography.bodyMedium)
                Text(
                    stringResource(R.string.hw_providers_default_note, ui.id),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (ui.order.isNotEmpty()) {
            item(key = "order-h") { SectionHeader(stringResource(R.string.hw_preferred_order), top = 16.dp) }
            items(ui.order.size, key = { "o-" + ui.order[it].pluginId }) { i ->
                ProviderRow(ui, ui.order[i], first = i == 0, last = i == ui.order.lastIndex, arrowsInRow = arrowsInRow, callbacks = callbacks)
            }
        }
        if (ui.unsupported.isNotEmpty()) {
            item(key = "unsupported-h") { SectionHeader(stringResource(R.string.hw_not_supported_section), top = 24.dp) }
            items(ui.unsupported.size, key = { "u-" + ui.unsupported[it].pluginId }) { i ->
                ProviderRow(ui, ui.unsupported[i], first = true, last = true, arrowsInRow = arrowsInRow, callbacks = callbacks)
            }
        }
    }
}

/**
 * One provider. Two independent axes (spec 6.6): the hardware ("Ready" / "Not connected" label) and the
 * user's preference (the switch). Unsupported providers have neither arrows nor switch.
 */
@Composable
fun ProviderRow(
    ui: InterfaceDetailUi,
    p: ProviderUi,
    first: Boolean,
    last: Boolean,
    arrowsInRow: Boolean,
    callbacks: HardwareCallbacks,
) {
    val upLabel = stringResource(R.string.hw_move_up, p.name)
    val downLabel = stringResource(R.string.hw_move_down, p.name)
    val toggleLabel = stringResource(if (p.enabled) R.string.hw_provider_state_off else R.string.hw_provider_state_on)
    val openLabel = stringResource(R.string.hw_provider_open_plugin)
    val stateText = stringResource(if (p.enabled) R.string.hw_provider_state_on else R.string.hw_provider_state_off)
    val actions = buildList {
        if (p.supported) {
            if (!first) add(CustomAccessibilityAction(upLabel) { callbacks.onMove(ui.id, p.pluginId, -1); true })
            if (!last) add(CustomAccessibilityAction(downLabel) { callbacks.onMove(ui.id, p.pluginId, +1); true })
            add(CustomAccessibilityAction(toggleLabel) { callbacks.onProviderEnabled(ui.id, p.pluginId, !p.enabled); true })
        }
        add(CustomAccessibilityAction(openLabel) { callbacks.onLink(HardwareRef.Plugin(p.pluginId)); true })
    }
    ListItem(
        modifier = Modifier.semantics { customActions = actions; if (p.supported) stateDescription = stateText },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = if (p.supported) {
            {
                val up = @Composable {
                    IconButton({ callbacks.onMove(ui.id, p.pluginId, -1) }, enabled = !first) { Icon(Icons.Outlined.ArrowUpward, upLabel) }
                }
                val down = @Composable {
                    IconButton({ callbacks.onMove(ui.id, p.pluginId, +1) }, enabled = !last) { Icon(Icons.Outlined.ArrowDownward, downLabel) }
                }
                // Stacked on a phone: side by side they cost 96dp of width and break provider names onto two lines.
                if (arrowsInRow) Row { up(); down() } else Column { up(); down() }
            }
        } else null,
        overlineContent = if (p.isDefault) {
            { StatusLabel(Status.Info, stringResource(R.string.hw_provider_default), icon = Icons.Outlined.Star, primary = true) }
        } else null,
        headlineContent = { Text(p.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(p.pluginId, style = HalType.monoSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!p.supported) {
                    StatusLabel(Status.Neutral, stringResource(R.string.hw_status_not_supported), icon = Icons.Outlined.Block, modifier = Modifier.padding(top = 4.dp))
                }
                if (p.supported) {
                    LabelRow(verticalAlignmentCenter = true) {
                        if (p.available) Text(stringResource(R.string.hw_provider_meta, sourceText(p.source), stringResource(R.string.hw_provider_ready)))
                        else {
                            Text(sourceText(p.source))
                            StatusLabel(Status.Neutral, stringResource(R.string.hw_status_not_connected), icon = Icons.Outlined.UsbOff)
                        }
                        if (p.experimentalOff) {
                            StatusLabel(Status.Warning, stringResource(R.string.hw_status_experimental_off), icon = Icons.Outlined.Science)
                        }
                    }
                }
            }
        },
        trailingContent = if (!p.supported) null else ({
            run {
                Switch(
                    checked = p.enabled,
                    onCheckedChange = { callbacks.onProviderEnabled(ui.id, p.pluginId, it) },
                    modifier = Modifier.semantics { contentDescription = p.name },
                    thumbContent = if (p.enabled) ({ Icon(Icons.Outlined.Check, null, Modifier.padding(2.dp)) }) else null,
                )
            }
        }),
    )
}
