package dev.duma.android.hal.service.ui.overview

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Error
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Schema
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.components.CenteredColumn
import dev.duma.android.hal.service.ui.components.CopyableRow
import dev.duma.android.hal.service.ui.components.EmptyState
import dev.duma.android.hal.service.ui.components.IconCircle
import dev.duma.android.hal.service.ui.components.SectionHeader
import dev.duma.android.hal.service.ui.components.Status
import dev.duma.android.hal.service.ui.components.StatusLabel
import dev.duma.android.hal.service.ui.components.deviceIcon
import dev.duma.android.hal.service.ui.components.rememberCopyWithMessage
import dev.duma.android.hal.service.ui.shell.Breakpoints
import dev.duma.android.hal.service.ui.shell.LocalComfortable
import dev.duma.android.hal.service.ui.shell.MainDestination
import dev.duma.android.hal.service.ui.hardware.HardwareRef
import dev.duma.android.hal.service.ui.hardware.HardwareTab
import dev.duma.android.hal.service.ui.shell.NavTarget
import dev.duma.android.hal.service.ui.shell.windowWidthDp
import dev.duma.android.hal.service.ui.theme.HalTheme
import dev.duma.android.hal.service.ui.theme.HalType
import java.text.DateFormat
import java.util.Date

private const val MAX_INTERFACE_ROWS = 8

/**
 * Overview content (the shell supplies bar, rail and app bar). Layout follows the window width:
 * one column below 840dp, two from 840dp, three from 1200dp where status and Stop live in the app bar.
 */
@Composable
fun OverviewScreen(
    state: OverviewUiState,
    callbacks: OverviewCallbacks,
    padding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val width = windowWidthDp()
    when {
        width >= Breakpoints.ThreeColumns -> ThreeColumns(state, callbacks, padding, modifier)
        width >= Breakpoints.AppBarStatus -> TwoColumns(state, callbacks, padding, modifier)
        else -> OneColumn(state, callbacks, padding, modifier)
    }
}

@Composable
private fun OneColumn(state: OverviewUiState, callbacks: OverviewCallbacks, padding: PaddingValues, modifier: Modifier) {
    CenteredColumn(720.dp, modifier.padding(padding)) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { StatusCard(state, callbacks) }
            if (state.service == OverviewService.StoppedUnexpectedly) item { DiagnosticsLink(callbacks) }
            if (state.attention.isNotEmpty()) item { AttentionCard(state.attention, callbacks) }
            if (state.running) {
                item { ConnectCard(state, showListening = false) }
                item { SummaryCard(state.summary, callbacks, includeInterfaces = true) }
            }
        }
    }
}

@Composable
private fun TwoColumns(state: OverviewUiState, callbacks: OverviewCallbacks, padding: PaddingValues, modifier: Modifier) {
    CenteredColumn(1040.dp, modifier.padding(padding)) {
        Row(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                StatusCard(state, callbacks)
                if (state.service == OverviewService.StoppedUnexpectedly) DiagnosticsLink(callbacks)
                if (state.attention.isNotEmpty()) AttentionCard(state.attention, callbacks)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (state.running) {
                    ConnectCard(state, showListening = false)
                    SummaryCard(state.summary, callbacks, includeInterfaces = true)
                }
            }
        }
    }
}

/** v2/A: Connect + Summary | Needs attention | Interfaces. Status is in the app bar while running. */
@Composable
private fun ThreeColumns(state: OverviewUiState, callbacks: OverviewCallbacks, padding: PaddingValues, modifier: Modifier) {
    CenteredColumn(1320.dp, modifier.padding(padding)) {
        Row(Modifier.fillMaxSize().padding(24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                // The app bar says "Stopped"/"Couldn't start" but not why, so those states keep their card.
                if (!state.running) {
                    StatusCard(state, callbacks)
                    if (state.service == OverviewService.StoppedUnexpectedly) DiagnosticsLink(callbacks)
                } else {
                    ConnectCard(state, showListening = true)
                    SummaryCard(state.summary, callbacks, includeInterfaces = false)
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (state.attention.isNotEmpty()) AttentionCard(state.attention, callbacks) else NothingToAttendCard()
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (state.running) InterfacesCard(state.interfaces, callbacks)
            }
        }
    }
}

// ------------------------------------------------------------------ status

@Composable
internal fun StatusCard(state: OverviewUiState, callbacks: OverviewCallbacks, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val hal = HalTheme.colors
    val (container, content) = when (state.service) {
        OverviewService.Running -> hal.successContainer to hal.onSuccessContainer
        OverviewService.Stopped -> scheme.surfaceContainerHighest to scheme.onSurface
        OverviewService.StoppedUnexpectedly, OverviewService.Failed -> scheme.errorContainer to scheme.onErrorContainer
        OverviewService.Starting -> scheme.surfaceContainerHigh to scheme.onSurface
    }
    val icon = when (state.service) {
        OverviewService.Running -> Icons.Outlined.CheckCircle
        OverviewService.Stopped -> Icons.Outlined.StopCircle
        OverviewService.Starting -> Icons.Outlined.PlayArrow
        OverviewService.Failed, OverviewService.StoppedUnexpectedly -> Icons.Outlined.Error
    }
    val title = stringResource(
        when (state.service) {
            OverviewService.Running -> R.string.shell_status_running
            OverviewService.Stopped -> R.string.shell_status_stopped
            OverviewService.Starting -> R.string.shell_status_starting
            OverviewService.Failed -> R.string.shell_status_failed
            OverviewService.StoppedUnexpectedly -> R.string.shell_status_unexpected
        },
    )
    Card(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(40.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.headlineSmall)
                    StatusBody(state)
                }
            }
            if (state.service == OverviewService.Starting) {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = content, trackColor = content.copy(alpha = 0.2f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                val button = Modifier.heightIn(min = if (LocalComfortable.current) 56.dp else 40.dp)
                when (state.service) {
                    OverviewService.Running -> OutlinedButton(
                        onClick = callbacks.onStop,
                        modifier = button,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = content),
                        border = BorderStroke(1.dp, content),
                    ) {
                        Icon(Icons.Filled.Stop, null, Modifier.size(ButtonDefaults.IconSize))
                        Text(stringResource(R.string.shell_action_stop), Modifier.padding(start = ButtonDefaults.IconSpacing))
                    }
                    OverviewService.Stopped, OverviewService.StoppedUnexpectedly -> Button(onClick = callbacks.onStart, modifier = button) {
                        Icon(Icons.Filled.PlayArrow, null, Modifier.size(ButtonDefaults.IconSize))
                        Text(stringResource(R.string.ui_service_start), Modifier.padding(start = ButtonDefaults.IconSpacing))
                    }
                    OverviewService.Starting -> Button(onClick = {}, enabled = false, modifier = button) {
                        Text(stringResource(R.string.shell_status_starting))
                    }
                    OverviewService.Failed -> Button(onClick = callbacks.onStart, modifier = button) {
                        Text(stringResource(R.string.shell_action_retry))
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBody(state: OverviewUiState) {
    when (state.service) {
        OverviewService.Running -> {
            val text = stringResource(R.string.overview_listening, state.address)
            Text(monoSpan(text, state.address), style = MaterialTheme.typography.bodyMedium)
        }
        OverviewService.Stopped -> Text(stringResource(R.string.overview_stopped_body), style = MaterialTheme.typography.bodyMedium)
        OverviewService.Starting -> Text(stringResource(R.string.overview_starting_body), style = MaterialTheme.typography.bodyMedium)
        OverviewService.Failed -> Text(stringResource(R.string.overview_failed_body), style = MaterialTheme.typography.bodyMedium)
        OverviewService.StoppedUnexpectedly -> {
            val stop = state.lastStop
            if (stop != null) {
                val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(stop.atMillis))
                val text = if (stop.today) stringResource(R.string.overview_unexpected_today, time)
                else stringResource(
                    R.string.overview_unexpected_at,
                    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(stop.atMillis)),
                )
                Text(text, style = MaterialTheme.typography.bodyMedium)
                if (stop.error != null) {
                    Text(stop.error, style = HalType.monoSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            } else {
                Text(stringResource(R.string.overview_stopped_body), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun monoSpan(text: String, mono: String): AnnotatedString {
    val style = HalType.monoBody.toSpanStyle()
    return buildAnnotatedString {
    val i = text.indexOf(mono)
    if (i < 0) append(text) else {
        append(text.substring(0, i))
        withStyle(style) { append(mono) }
        append(text.substring(i + mono.length))
    }
    }
}

@Composable
private fun DiagnosticsLink(callbacks: OverviewCallbacks) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        LinkRow(
            Icons.Outlined.Description,
            stringResource(R.string.settings_diagnostics_title),
            stringResource(R.string.settings_diagnostics_body),
            onClick = callbacks.onOpenDiagnostics,
            onClickLabel = stringResource(R.string.attention_open, stringResource(R.string.settings_diagnostics_title)),
        )
    }
}

// ------------------------------------------------------------------ attention

/** A whole-row link with a chevron and no buttons (v2 0.1). */
@Composable
internal fun LinkRow(
    icon: ImageVector,
    title: String,
    body: String?,
    onClick: () -> Unit,
    onClickLabel: String,
    iconTint: Color = LocalContentColorOrDefault(),
    modifier: Modifier = Modifier,
) {
    ListItem(
        modifier = modifier
            .defaultMinSize(minHeight = if (LocalComfortable.current) 72.dp else 56.dp)
            .clickable(onClickLabel = onClickLabel, onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { Icon(icon, null, tint = iconTint) },
        headlineContent = { Text(title) },
        supportingContent = body?.let { { Text(it) } },
        trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
    )
}

@Composable
private fun LocalContentColorOrDefault(): Color = androidx.compose.material3.LocalContentColor.current

@Composable
private fun AttentionCard(items: List<AttentionItem>, callbacks: OverviewCallbacks, modifier: Modifier = Modifier) {
    OutlinedCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(bottom = 4.dp)) {
            SectionHeader(stringResource(R.string.attention_title), top = 16.dp)
            items.forEach { item ->
                val (title, body) = attentionTexts(item)
                val target = stringResource(
                    when (item.target) {
                        is NavTarget.DeviceSetup -> R.string.attention_target_device_setup
                        is NavTarget.Hardware -> R.string.attention_target_hardware
                        is NavTarget.Destination ->
                            if ((item.target as NavTarget.Destination).destination == MainDestination.Connections) R.string.attention_target_connections
                            else R.string.attention_target_hardware
                        NavTarget.ServerSettings -> R.string.attention_target_server_settings
                        is NavTarget.Access -> R.string.attention_target_requests
                    },
                )
                LinkRow(
                    Icons.Outlined.Warning, title, body,
                    onClick = { callbacks.onNavigate(item.target) },
                    onClickLabel = stringResource(R.string.attention_open, target),
                    iconTint = HalTheme.colors.warning,
                )
            }
        }
    }
}

@Composable
private fun attentionTexts(item: AttentionItem): Pair<String, String> = when (item.kind) {
    AttentionKind.NotificationsOff -> stringResource(R.string.attention_notifications_title) to restrictedOr(item, R.string.attention_notifications_body)
    AttentionKind.OverlayOff -> stringResource(R.string.attention_overlay_title) to restrictedOr(item, R.string.attention_overlay_body)
    AttentionKind.KeyboardFilterOff -> stringResource(R.string.attention_keyboard_title) to
        if (item.restricted) stringResource(R.string.attention_restricted)
        else if (item.extraCount == 0) stringResource(R.string.attention_keyboard_one, item.args[0])
        else pluralStringResource(R.plurals.attention_keyboard_more, item.extraCount, item.args[0], item.extraCount)
    AttentionKind.InterfaceNoProvider -> stringResource(R.string.attention_interface_title, item.args[0]) to
        if (item.args[1].isEmpty()) stringResource(R.string.attention_interface_body_none, item.args[2])
        else stringResource(R.string.attention_interface_body, item.args[1], item.args[2])
    AttentionKind.LanReachable -> stringResource(R.string.attention_lan_title) to stringResource(R.string.attention_lan_body)
    AttentionKind.RequestsNotShown -> {
        val n = item.args[0].toInt()
        pluralStringResource(R.plurals.attention_requests_title, n, n) to stringResource(R.string.attention_requests_body)
    }
}

@Composable
private fun restrictedOr(item: AttentionItem, body: Int) =
    stringResource(if (item.restricted) R.string.attention_restricted else body)

@Composable
private fun NothingToAttendCard() {
    OutlinedCard(Modifier.fillMaxWidth()) {
        EmptyState(Icons.Outlined.CheckCircle, stringResource(R.string.attention_empty), "", Modifier.padding(vertical = 16.dp))
    }
}

// ------------------------------------------------------------------ connect

@Composable
private fun ConnectCard(state: OverviewUiState, showListening: Boolean, modifier: Modifier = Modifier) {
    val copy = rememberCopyWithMessage()
    OutlinedCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(bottom = 4.dp)) {
            SectionHeader(stringResource(R.string.connect_title), top = 16.dp)
            if (showListening) {
                val text = stringResource(R.string.overview_listening, state.address)
                Text(
                    monoSpan(text, state.address),
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            val lan = state.connect.network.isNotEmpty()
            if (lan) SubLabel(stringResource(R.string.connect_this_device))
            EndpointRows(state.connect.thisDevice, copy)
            if (lan) {
                HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                SubLabel(stringResource(R.string.connect_on_network))
                EndpointRows(state.connect.network, copy)
            }
        }
    }
}

@Composable
private fun EndpointRows(endpoints: List<Endpoint>, copy: (String) -> Unit) {
    endpoints.forEachIndexed { i, e ->
        if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        CopyableRow(
            label = stringResource(if (e.kind == EndpointKind.WebSocket) R.string.connect_websocket else R.string.connect_http),
            value = e.url,
            onCopy = copy,
        )
    }
}

@Composable
private fun SubLabel(text: String) =
    Text(text, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

// ------------------------------------------------------------------ summary

@Composable
private fun SummaryCard(summary: SummaryUi, callbacks: OverviewCallbacks, includeInterfaces: Boolean, modifier: Modifier = Modifier) {
    OutlinedCard(modifier.fillMaxWidth()) {
        Column {
            SummaryRow(Icons.Outlined.Memory, R.string.summary_plugins, pluginsText(summary.plugins)) {
                callbacks.onNavigate(NavTarget.Hardware(HardwareTab.Plugins))
            }
            if (includeInterfaces) {
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                SummaryRow(Icons.Outlined.Schema, R.string.summary_interfaces, interfacesText(summary)) {
                    callbacks.onNavigate(NavTarget.Hardware(HardwareTab.Interfaces))
                }
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            SummaryRow(Icons.Outlined.Key, R.string.summary_access, accessText(summary)) {
                callbacks.onNavigate(NavTarget.Destination(MainDestination.Access))
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            SummaryRow(Icons.Outlined.Lan, R.string.summary_connections, connectionsText(summary)) {
                callbacks.onNavigate(NavTarget.Destination(MainDestination.Connections))
            }
        }
    }
}

@Composable
private fun SummaryRow(icon: ImageVector, title: Int, body: String, onClick: () -> Unit) {
    val name = stringResource(title)
    LinkRow(icon, name, body, onClick, stringResource(R.string.attention_open, name))
}

@Composable
private fun pluginsText(c: PluginCounts): String {
    val parts = buildList {
        if (c.active > 0) add(pluralStringResource(R.plurals.summary_plugins_active, c.active, c.active))
        if (c.experimental > 0) add(pluralStringResource(R.plurals.summary_plugins_experimental, c.experimental, c.experimental))
        if (c.notConnected > 0) add(pluralStringResource(R.plurals.summary_plugins_not_connected, c.notConnected, c.notConnected))
        if (c.notSupported > 0) add(pluralStringResource(R.plurals.summary_plugins_not_supported, c.notSupported, c.notSupported))
    }
    return if (parts.isEmpty()) stringResource(R.string.summary_plugins_none) else parts.joinToString(" · ")
}

@Composable
private fun interfacesText(s: SummaryUi): String {
    if (s.interfacesTotal == 0) return stringResource(R.string.summary_interfaces_none)
    val ready = stringResource(R.string.summary_interfaces_ready, s.interfacesReady, s.interfacesTotal)
    val problems = when (s.interfaceProblems.size) {
        0 -> null
        1 -> stringResource(R.string.summary_interface_problem, s.interfaceProblems[0])
        else -> pluralStringResource(R.plurals.summary_interface_problems, s.interfaceProblems.size, s.interfaceProblems.size)
    }
    return listOfNotNull(ready, problems).joinToString(" · ")
}

@Composable
private fun accessText(s: SummaryUi): String {
    val tokens = pluralStringResource(R.plurals.summary_tokens, s.tokens, s.tokens)
    val full = if (s.fullAccessTokens > 0) pluralStringResource(R.plurals.summary_tokens_full, s.fullAccessTokens, s.fullAccessTokens) else null
    return listOfNotNull(tokens, full).joinToString(" · ")
}

@Composable
private fun connectionsText(s: SummaryUi): String {
    val on = pluralStringResource(R.plurals.summary_transports_on, s.transportsTotal, s.transportsOn, s.transportsTotal)
    return listOfNotNull(on, if (s.broadcastOff) stringResource(R.string.summary_broadcast_off) else null).joinToString(" · ")
}

// ------------------------------------------------------------------ interfaces (3 columns)

@Composable
private fun InterfacesCard(rows: List<InterfaceRowUi>, callbacks: OverviewCallbacks, modifier: Modifier = Modifier) {
    OutlinedCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(bottom = 4.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.interfaces_title), Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                )
                TextButton(onClick = { callbacks.onNavigate(NavTarget.Hardware(HardwareTab.Interfaces)) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.interfaces_see_all))
                }
            }
            rows.take(MAX_INTERFACE_ROWS).forEach { row ->
                val support = when {
                    row.ready == 0 && row.brokenProviderName != null -> stringResource(R.string.interfaces_not_connected, row.brokenProviderName)
                    row.ready == 0 -> stringResource(R.string.interfaces_nothing_provides)
                    else -> stringResource(R.string.interfaces_ready, row.defaultProviderName ?: row.id, row.ready, row.total)
                }
                ListItem(
                    modifier = Modifier
                        .defaultMinSize(minHeight = if (LocalComfortable.current) 72.dp else 56.dp)
                        .clickable(onClickLabel = stringResource(R.string.attention_open, row.name)) {
                            callbacks.onNavigate(NavTarget.Hardware(HardwareTab.Interfaces, HardwareRef.Interface(row.id)))
                        },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = { IconCircle(deviceIcon(row.id)) },
                    headlineContent = { Text(row.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(support, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (row.ready == 0) StatusLabel(Status.Error, stringResource(R.string.interfaces_no_provider), icon = Icons.Outlined.Block)
                        }
                    },
                    trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
                )
            }
            val more = rows.size - MAX_INTERFACE_ROWS
            if (more > 0) {
                Text(
                    pluralStringResource(R.plurals.interfaces_more, more, more),
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
