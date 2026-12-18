package dev.duma.android.hal.service.ui.overview

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.ui.text.style.TextAlign
import dev.duma.android.hal.service.ui.state.InterfaceHintKind
import dev.duma.android.hal.service.ui.state.Severity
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
import androidx.compose.material.icons.outlined.Error
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PlayArrow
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
        if (!state.running) {
            NotRunning(state, callbacks)
            return@CenteredColumn
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { StatusCard(state, callbacks) }
            if (state.attention.isNotEmpty()) item { AttentionCard(state.attention, callbacks) }
            item { ConnectCard(state, showListening = false, onOpenDemo = callbacks.onOpenDemo) }
            item { SummaryCard(state.summary, callbacks, includeInterfaces = true) }
        }
    }
}

/**
 * Round 9, variant A: every state but Running is one centred hero (the column is at most 480dp wide, also on a
 * tablet). What does not depend on the service (permissions) follows below it; with nothing to say the hero is
 * centred in the window.
 */
@Composable
private fun NotRunning(state: OverviewUiState, callbacks: OverviewCallbacks) {
    if (state.attention.isEmpty()) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            ServiceHero(state, callbacks, Modifier.widthIn(max = 480.dp))
        }
    } else {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ServiceHero(state, callbacks, Modifier.widthIn(max = 480.dp).padding(top = 24.dp))
            AttentionCard(state.attention, callbacks, Modifier.widthIn(max = 480.dp))
        }
    }
}

@Composable
private fun TwoColumns(state: OverviewUiState, callbacks: OverviewCallbacks, padding: PaddingValues, modifier: Modifier) {
    CenteredColumn(1040.dp, modifier.padding(padding)) {
        if (!state.running) {
            NotRunning(state, callbacks)
            return@CenteredColumn
        }
        Row(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                StatusCard(state, callbacks)
                if (state.attention.isNotEmpty()) AttentionCard(state.attention, callbacks)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ConnectCard(state, showListening = false, onOpenDemo = callbacks.onOpenDemo)
                SummaryCard(state.summary, callbacks, includeInterfaces = true)
            }
        }
    }
}

/** v2/A: Connect + Summary | Needs attention | Interfaces. Status is in the app bar while running. */
@Composable
private fun ThreeColumns(state: OverviewUiState, callbacks: OverviewCallbacks, padding: PaddingValues, modifier: Modifier) {
    CenteredColumn(1320.dp, modifier.padding(padding)) {
        if (!state.running) {
            NotRunning(state, callbacks)
            return@CenteredColumn
        }
        Row(Modifier.fillMaxSize().padding(24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ConnectCard(state, showListening = true, onOpenDemo = callbacks.onOpenDemo)
                SummaryCard(state.summary, callbacks, includeInterfaces = false)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (state.attention.isNotEmpty()) AttentionCard(state.attention, callbacks) else NothingToAttendCard()
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                InterfacesCard(state.interfaces, callbacks)
            }
        }
    }
}

// ------------------------------------------------------------------ status

/** The running state: green card with the address and Stop. Every other state is a [ServiceHero]. */
@Composable
internal fun StatusCard(state: OverviewUiState, callbacks: OverviewCallbacks, modifier: Modifier = Modifier) {
    val hal = HalTheme.colors
    val container = hal.successContainer
    val content = hal.onSuccessContainer
    Card(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.CheckCircle, null, Modifier.size(40.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.shell_status_running), style = MaterialTheme.typography.headlineSmall)
                    val text = stringResource(R.string.overview_listening, state.address)
                    Text(monoSpan(text, state.address), style = MaterialTheme.typography.bodyMedium)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                OutlinedButton(
                    onClick = callbacks.onStop,
                    modifier = Modifier.heightIn(min = if (LocalComfortable.current) 56.dp else 40.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = content),
                    border = BorderStroke(1.dp, content),
                ) {
                    Icon(Icons.Filled.Stop, null, Modifier.size(ButtonDefaults.IconSize))
                    Text(stringResource(R.string.shell_action_stop), Modifier.padding(start = ButtonDefaults.IconSpacing))
                }
            }
        }
    }
}

/**
 * Stopped, starting, failed and stopped-unexpectedly (round 9, variant A): a large icon in a circle, a title, one
 * sentence, the Start button in the middle and the cause with its time from the stop log. An unexpected stop or a
 * failed start uses the same layout in the error tone, with the stored message and a link to the diagnostics report.
 */
@Composable
internal fun ServiceHero(state: OverviewUiState, callbacks: OverviewCallbacks, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val error = state.service == OverviewService.StoppedUnexpectedly || state.service == OverviewService.Failed
    val starting = state.service == OverviewService.Starting
    val tint = if (error) scheme.error else scheme.onSurfaceVariant
    val title = stringResource(
        when (state.service) {
            OverviewService.StoppedUnexpectedly -> R.string.overview_hero_unexpected_title
            OverviewService.Failed -> R.string.shell_status_failed
            OverviewService.Starting -> R.string.shell_status_starting
            else -> R.string.overview_hero_stopped_title
        },
    )
    val body = stringResource(
        when (state.service) {
            OverviewService.Failed -> R.string.overview_failed_body
            OverviewService.Starting -> R.string.overview_starting_body
            else -> R.string.overview_stopped_body
        },
    )
    Column(
        modifier.fillMaxWidth().padding(horizontal = 24.dp).semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(96.dp).background(scheme.surfaceContainerHigh, CircleShape), Alignment.Center) {
            Icon(
                when {
                    error -> Icons.Outlined.Error
                    starting -> Icons.Outlined.PlayArrow
                    else -> Icons.Filled.Stop
                },
                null, Modifier.size(64.dp), tint = tint,
            )
        }
        Text(title, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
        val stop = state.lastStop
        if (state.service == OverviewService.StoppedUnexpectedly && stop?.error != null) {
            Text(stop.error, style = HalType.monoSmall, color = scheme.error, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (starting) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
        } else {
            val retry = state.service == OverviewService.Failed
            Button(
                onClick = callbacks.onStart,
                modifier = Modifier.padding(top = 8.dp).heightIn(min = 56.dp).widthIn(min = 220.dp),
            ) {
                if (!retry) Icon(Icons.Filled.PlayArrow, null, Modifier.size(ButtonDefaults.IconSize))
                Text(
                    stringResource(if (retry) R.string.shell_action_retry else R.string.ui_service_start),
                    Modifier.padding(start = if (retry) 0.dp else ButtonDefaults.IconSpacing),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
        if (state.service == OverviewService.StoppedUnexpectedly || state.service == OverviewService.Failed) {
            TextButton(onClick = callbacks.onOpenDiagnostics) {
                Text(stringResource(R.string.overview_hero_diagnostics))
                Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp))
            }
        }
        if (stop != null && state.service != OverviewService.Starting) {
            Text(stopLine(state.service, stop), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        if (state.service != OverviewService.Starting) {
            Text(stringResource(R.string.overview_hero_autostart), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun stopLine(service: OverviewService, stop: LastStopUi): String {
    val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(stop.atMillis))
    val dateTime = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(stop.atMillis))
    return when {
        stop.byUser && stop.today -> stringResource(R.string.overview_stopped_by_you_today, time)
        stop.byUser -> stringResource(R.string.overview_stopped_by_you_at, dateTime)
        stop.today -> stringResource(R.string.overview_stopped_at_today, time)
        else -> stringResource(R.string.overview_stopped_at, dateTime)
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
                        is NavTarget.DeviceSetup, is NavTarget.Settings -> R.string.attention_target_device_setup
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
    AttentionKind.InterfaceProviderOff -> stringResource(R.string.attention_interface_off_title, item.args[0]) to
        stringResource(R.string.attention_interface_off_body, item.args[1], item.args[2])
    AttentionKind.InterfaceWanted -> stringResource(R.string.attention_interface_wanted_title, item.args[0]) to
        stringResource(R.string.attention_interface_wanted_body, item.args[1], item.args[2])
    AttentionKind.PermissionDenied -> stringResource(R.string.permission_denied) to item.args.joinToString(" · ")
    AttentionKind.PermissionBlocked -> stringResource(R.string.permission_settings_required) to item.args.joinToString(" · ")
    AttentionKind.PermissionTimedOut -> stringResource(R.string.permission_timed_out) to item.args.joinToString(" · ")
    AttentionKind.DriverError -> stringResource(R.string.permission_driver_error) to item.args.first()
    AttentionKind.PluginProblems -> {
        val n = item.args[0].toInt()
        pluralStringResource(R.plurals.attention_plugins_title, n, n) to stringResource(R.string.attention_plugins_body)
    }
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
private fun ConnectCard(state: OverviewUiState, showListening: Boolean, onOpenDemo: () -> Unit, modifier: Modifier = Modifier) {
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
            HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            DemoRow(onOpenDemo)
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

/** The web demo is a test tool, not a developer feature, so it sits next to the addresses it uses (round 9). */
@Composable
private fun DemoRow(onClick: () -> Unit) {
    LinkRow(
        Icons.AutoMirrored.Outlined.OpenInNew,
        stringResource(R.string.overview_demo_title),
        stringResource(R.string.overview_demo_host),
        onClick = onClick,
        onClickLabel = stringResource(R.string.overview_demo_open),
        iconTint = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun SubLabel(text: String) =
    Text(text, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

// ------------------------------------------------------------------ summary

@Composable
private fun SummaryCard(summary: SummaryUi, callbacks: OverviewCallbacks, includeInterfaces: Boolean, modifier: Modifier = Modifier) {
    OutlinedCard(modifier.fillMaxWidth()) {
        Column {
            SummaryRow(Icons.Outlined.Memory, R.string.summary_hardware, hardwareText(summary, includeInterfaces)) {
                callbacks.onNavigate(NavTarget.Hardware(HardwareTab.Plugins))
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

/** "2 of 6 interfaces available · 7 plugins working"; a problem count is added only when there is one. */
@Composable
private fun hardwareText(s: SummaryUi, includeInterfaces: Boolean): String {
    val parts = buildList {
        if (includeInterfaces && s.interfacesTotal > 0) add(stringResource(R.string.summary_interfaces_available, s.interfacesAvailable, s.interfacesTotal))
        if (s.plugins.working > 0) add(pluralStringResource(R.plurals.summary_plugins_working, s.plugins.working, s.plugins.working))
        val problems = s.plugins.problems + s.interfaceProblems.size
        if (problems > 0) add(pluralStringResource(R.plurals.summary_problems, problems, problems))
    }
    return if (parts.isEmpty()) stringResource(R.string.summary_plugins_none) else parts.joinToString(" · ")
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
                val support = when (row.hint.kind) {
                    InterfaceHintKind.None -> stringResource(R.string.interfaces_ready, row.defaultProviderName ?: row.id, row.ready, row.total)
                    InterfaceHintKind.Connect -> stringResource(R.string.interfaces_hint_connect, row.hint.providerName.orEmpty())
                    InterfaceHintKind.SwitchedOff -> stringResource(R.string.interfaces_hint_switched_off, row.hint.providerName.orEmpty())
                    InterfaceHintKind.NothingProvides -> stringResource(R.string.interfaces_hint_nothing)
                }
                val muted = row.severity == Severity.State
                ListItem(
                    modifier = Modifier
                        .defaultMinSize(minHeight = if (LocalComfortable.current) 72.dp else 56.dp)
                        .clickable(onClickLabel = stringResource(R.string.attention_open, row.name)) {
                            callbacks.onNavigate(NavTarget.Hardware(HardwareTab.Interfaces, HardwareRef.Interface(row.id)))
                        },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = {
                        if (muted) {
                            IconCircle(deviceIcon(row.id), container = MaterialTheme.colorScheme.surfaceContainerHigh, content = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else IconCircle(deviceIcon(row.id))
                    },
                    headlineContent = { Text(row.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(support, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (row.severity == Severity.Problem) {
                                StatusLabel(Status.Warning, stringResource(R.string.interfaces_provider_off), icon = Icons.Outlined.Warning)
                            }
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
