package dev.duma.android.hal.service.ui.access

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PhonelinkErase
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.auth.AccessDecision
import dev.duma.android.hal.service.auth.AccessRequestLog
import dev.duma.android.hal.service.auth.GrantChannel
import dev.duma.android.hal.service.ui.components.Banner
import dev.duma.android.hal.service.ui.components.CopyableRow
import dev.duma.android.hal.service.ui.components.EmptyState
import dev.duma.android.hal.service.ui.components.IconCircle
import dev.duma.android.hal.service.ui.components.SectionHeader
import dev.duma.android.hal.service.ui.components.Status
import dev.duma.android.hal.service.ui.components.rememberCopyWithMessage
import dev.duma.android.hal.service.ui.shell.LocalComfortable
import dev.duma.android.hal.service.ui.theme.HalTheme
import dev.duma.android.hal.service.ui.theme.HalType
import java.util.concurrent.TimeUnit

@Composable
fun decisionText(d: AccessDecision): String = stringResource(
    when (d) {
        AccessDecision.AllowedAlways -> R.string.access_rq_allowed_always
        AccessDecision.AllowedToday -> R.string.access_rq_allowed_today
        AccessDecision.Denied -> R.string.access_rq_denied
        AccessDecision.TimedOut -> R.string.access_rq_timed_out
        AccessDecision.Cancelled -> R.string.access_rq_cancelled
        AccessDecision.NotShown -> R.string.access_rq_not_shown
    },
)

private fun AccessDecision.icon(): ImageVector = when (this) {
    AccessDecision.AllowedAlways, AccessDecision.AllowedToday -> Icons.Outlined.Check
    AccessDecision.Denied -> Icons.Outlined.Block
    AccessDecision.TimedOut -> Icons.Outlined.HourglassEmpty
    AccessDecision.Cancelled -> Icons.Outlined.Close
    AccessDecision.NotShown -> Icons.Outlined.NotificationsOff
}

/** Status role of a decision: allowed is green, denied red, "nobody answered" amber, cancelled neutral. */
@Composable
private fun decisionColors(d: AccessDecision): Pair<Color, Color> {
    val hal = HalTheme.colors
    val scheme = MaterialTheme.colorScheme
    return when (d) {
        AccessDecision.AllowedAlways, AccessDecision.AllowedToday -> hal.successContainer to hal.onSuccessContainer
        AccessDecision.Denied -> scheme.errorContainer to scheme.onErrorContainer
        AccessDecision.TimedOut, AccessDecision.NotShown -> hal.warningContainer to hal.onWarningContainer
        AccessDecision.Cancelled -> scheme.surfaceContainerHighest to scheme.onSurfaceVariant
    }
}

@Composable
private fun dayTitle(day: DayLabel): String = when (day) {
    DayLabel.Today -> stringResource(R.string.access_rq_today)
    DayLabel.Yesterday -> stringResource(R.string.access_rq_yesterday)
    is DayLabel.Date -> formatDateTime(
        day.startMillis,
        android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_SHOW_WEEKDAY or android.text.format.DateUtils.FORMAT_SHOW_YEAR or android.text.format.DateUtils.FORMAT_ABBREV_ALL,
    )
}

/** The Requests tab: filter chips, then the requests grouped by day, newest first. */
@Composable
fun RequestList(
    state: RequestsUiState,
    filter: RequestFilter,
    selected: Long?,
    inset: Boolean,
    now: Long,
    callbacks: AccessCallbacks,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize()) {
        if (!state.loaded) return@Box
        if (state.items.isEmpty()) {
            Box(Modifier.fillMaxSize(), Alignment.Center) {
                EmptyState(Icons.Outlined.History, stringResource(R.string.access_rq_empty_title), stringResource(R.string.access_rq_empty_body))
            }
            return@Box
        }
        val groups = remember(state.items, filter, now / 60_000) { RequestMapper.groups(state.items, filter, now) }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            item(key = "chips") { RequestFilterChips(state, filter, callbacks.onFilter) }
            if (groups.isEmpty()) item(key = "none") {
                EmptyState(
                    Icons.Outlined.History, stringResource(R.string.access_rq_filter_empty), "",
                    action = { TextButton({ callbacks.onFilter(RequestFilter.All) }) { Text(stringResource(R.string.access_rq_show_all)) } },
                )
            }
            groups.forEach { group ->
                item(key = "d-${group.day}") { SectionHeader(dayTitle(group.day), top = 16.dp) }
                items(group.items.size, key = { group.items[it].id }) { i ->
                    RequestRow(group.items[i], selected = group.items[i].id == selected, inset = inset, onClick = { callbacks.onOpenRequest(group.items[i].id) })
                }
            }
            item(key = "retention") {
                Text(
                    stringResource(R.string.access_rq_retention, AccessRequestLog.MAX_ENTRIES, TimeUnit.MILLISECONDS.toDays(AccessRequestLog.MAX_AGE_MS).toInt()),
                    Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun RequestFilterChips(state: RequestsUiState, filter: RequestFilter, onFilter: (RequestFilter) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RequestFilter.entries.forEach { f ->
            val label = stringResource(
                when (f) {
                    RequestFilter.All -> R.string.access_rq_filter_all
                    RequestFilter.Allowed -> R.string.access_rq_filter_allowed
                    RequestFilter.Denied -> R.string.access_rq_filter_denied
                    RequestFilter.TimedOut -> R.string.access_rq_filter_timed_out
                    RequestFilter.NotShown -> R.string.access_rq_filter_not_shown
                },
                state.count(f),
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
private fun RequestRow(r: RequestUi, selected: Boolean, inset: Boolean, onClick: () -> Unit) {
    val (container, content) = decisionColors(r.decision)
    val decision = decisionText(r.decision)
    val time = formatDateTime(r.atMillis, TimeFlags)
    val meta = stringResource(R.string.access_rq_row_meta, decision, time)
    ListItem(
        modifier = Modifier
            .then(if (inset) Modifier.padding(horizontal = 8.dp).clip(MaterialTheme.shapes.large) else Modifier)
            .defaultMinSize(minHeight = if (LocalComfortable.current) 72.dp else 56.dp)
            .clickable(onClickLabel = stringResource(R.string.access_open_token), onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "${r.clientId}, ${r.identity.orEmpty()}, $meta" },
        colors = ListItemDefaults.colors(containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent),
        leadingContent = { IconCircle(r.decision.icon(), container = container, content = content) },
        headlineContent = { Text(r.clientId, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (r.identity != null) Text(r.identity, style = HalType.monoSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(meta)
            }
        },
    )
}

@Composable
private fun channelText(c: GrantChannel) = stringResource(
    when (c) {
        GrantChannel.Overlay -> R.string.access_rq_channel_overlay
        GrantChannel.Activity -> R.string.access_rq_channel_activity
        GrantChannel.Notification -> R.string.access_rq_channel_notification
        GrantChannel.None -> R.string.access_rq_channel_none
    },
)

/** The details of one request: who, what was asked, what happened, and why when nobody answered. */
@Composable
fun RequestDetailContent(r: RequestUi, onOpenDeviceSetup: () -> Unit, modifier: Modifier = Modifier, titleInPane: Boolean) {
    val copy = rememberCopyWithMessage()
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        if (titleInPane) item {
            Text(r.clientId, Modifier.padding(16.dp), style = MaterialTheme.typography.headlineSmall)
        }
        val why = when (r.decision) {
            AccessDecision.TimedOut -> R.string.access_rq_why_timed_out
            AccessDecision.Cancelled -> R.string.access_rq_why_cancelled
            else -> null
        }
        if (r.decision == AccessDecision.NotShown) item {
            Banner(
                Status.Warning, stringResource(R.string.access_rq_why_not_shown_title), stringResource(R.string.access_rq_why_not_shown_body),
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                icon = Icons.Outlined.NotificationsOff,
                actionLabel = stringResource(R.string.access_rq_open_setup), onAction = onOpenDeviceSetup,
            )
        } else if (why != null) item {
            Banner(Status.Info, decisionText(r.decision), stringResource(why), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), icon = Icons.Outlined.HourglassEmpty)
        }
        item { SectionHeader(stringResource(R.string.access_section_client)) }
        item { CopyableRow(stringResource(R.string.access_rq_field_client_id), r.clientId, onCopy = copy) }
        r.identity?.let { id ->
            item { CopyableRow(stringResource(if (r.identityIsOrigin) R.string.access_field_origin else R.string.access_field_package), id, onCopy = copy) }
        }
        item { SectionHeader(stringResource(R.string.access_rq_section_asked)) }
        item { PermissionRows(r.permissionRows) }
        item { SectionHeader(stringResource(R.string.access_rq_section_outcome)) }
        item { Field(stringResource(R.string.access_rq_field_result), decisionText(r.decision)) }
        item { Field(stringResource(R.string.access_rq_field_time), formatDateTime(r.atMillis, DateTimeFlags)) }
        item { Field(stringResource(R.string.access_rq_field_shown), channelText(r.channel)) }
        if (r.decision != AccessDecision.NotShown) item {
            val seconds = TimeUnit.MILLISECONDS.toSeconds(r.waitedMs).toInt()
            Field(stringResource(R.string.access_rq_field_wait), pluralStringResource(R.plurals.access_rq_seconds, seconds, seconds))
        }
    }
}
