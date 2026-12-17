package dev.duma.android.hal.service.ui.permissions

import android.Manifest
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.contract.PermissionState
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.permissions.DevicePermissions
import dev.duma.android.hal.service.permissions.PermissionRow
import dev.duma.android.hal.service.ui.components.SectionHeader
import dev.duma.android.hal.service.ui.settings.SettingsUiState
import dev.duma.android.hal.service.ui.settings.SetupRowUi
import dev.duma.android.hal.service.ui.settings.SetupStatus
import dev.duma.android.hal.service.ui.shell.LocalComfortable
import dev.duma.android.hal.service.ui.state.SetupRow
import dev.duma.android.hal.service.ui.theme.HalTheme

@Composable
internal fun QueueControls(state: SettingsUiState) {
    val modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).heightIn(min = 48.dp)
    if (state.hasQueued) {
        OutlinedButton(onClick = { DevicePermissions.stop() }, modifier = modifier) {
            Text(stringResource(R.string.permission_stop))
        }
    } else if (!state.queueActive && state.canRequestAll) {
        Button(onClick = { DevicePermissions.requestAll() }, modifier = modifier) {
            Text(stringResource(R.string.permission_request_all))
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
internal fun PermissionFilters(state: SettingsUiState, missingOnly: Boolean, onChange: (Boolean) -> Unit) {
    FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (missing in listOf(false, true)) {
            val selected = missing == missingOnly
            val label = if (missing) stringResource(R.string.permission_filter_missing, state.missing)
                else stringResource(R.string.hw_chip_group_all, state.rows.size + state.permissions.size)
            FilterChip(
                selected = selected,
                onClick = { onChange(missing) },
                label = { Text(label) },
                leadingIcon = if (selected) ({ Icon(Icons.Outlined.Check, null, Modifier.size(18.dp)) }) else null,
            )
        }
    }
}

@Composable
internal fun SetupPermission(
    ui: SetupRowUi,
    state: SettingsUiState,
    onSetup: (SetupRow) -> Unit,
    onHowTo: ((SetupRow) -> Unit)? = null,
    highlighted: Boolean = false,
) {
    val notification = ui.row == SetupRow.Notifications
    val keyboard = ui.row == SetupRow.KeyboardFilter
    val status = when (ui.status) {
        SetupStatus.Granted -> PermissionState.Granted
        SetupStatus.Restricted -> PermissionState.Restricted
        SetupStatus.Missing -> if (notification && state.notificationState != PermissionState.Granted &&
            state.notificationState != PermissionState.Unknown) state.notificationState else PermissionState.Missing
    }
    val title = when (ui.row) {
        SetupRow.Notifications -> R.string.settings_notifications_title
        SetupRow.Overlay -> R.string.settings_overlay_title
        SetupRow.KeyboardFilter -> R.string.settings_keyboard_title
    }
    val body = when {
        ui.status == SetupStatus.Restricted && ui.row == SetupRow.Overlay -> R.string.settings_restricted_overlay_body
        ui.status == SetupStatus.Restricted -> R.string.settings_restricted_body
        notification -> R.string.settings_notifications_body
        keyboard -> R.string.settings_keyboard_body
        else -> R.string.settings_overlay_body
    }
    val action = when {
        ui.status == SetupStatus.Restricted -> onHowTo?.let { R.string.settings_how_to }
        status == PermissionState.Granted || status == PermissionState.Pending -> null
        status == PermissionState.Queued -> R.string.permission_skip
        keyboard -> R.string.settings_action_turn_on
        else -> permissionAction(status)
    }
    PermissionItem(
        title = stringResource(title), state = status, action = action, highlighted = highlighted,
        warning = status == PermissionState.Restricted,
        subtitle = if (keyboard) state.keyboardPlugins.joinToString() else "",
        onClick = {
            when {
                ui.status == SetupStatus.Restricted -> onHowTo?.invoke(ui.row)
                status == PermissionState.Queued -> DevicePermissions.skip(Manifest.permission.POST_NOTIFICATIONS)
                else -> onSetup(ui.row)
            }
        },
    ) {
        Text(stringResource(body))
    }
}

/** Settings and onboarding have already opened the HAL section for the built-in setup rows. */
@Composable
internal fun PermissionList(rows: List<PermissionRow>, hostSectionOpen: Boolean = false) {
    val host = LocalContext.current.packageName
    Column(Modifier.fillMaxWidth()) {
        for ((index, group) in permissionGroups(rows, host).withIndex()) {
            val first = group.first()
            val usb = first.permission == "usb"
            if (usb || first.owner != host || !hostSectionOpen) {
                if (hostSectionOpen || index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                SectionHeader(if (usb) stringResource(R.string.permission_usb_devices) else first.ownerLabel, top = 14.dp)
            }
            for (row in group) key(row.key) {
                PluginPermission(row, host)
            }
        }
    }
}

@Composable
private fun PluginPermission(row: PermissionRow, host: String) {
    val usb = row.permission == "usb"
    val purpose = when (row.purpose) {
        "camera_scan" -> stringResource(R.string.permission_camera_scan)
        "camera_preview" -> stringResource(R.string.permission_camera_preview)
        "usb" -> stringResource(R.string.permission_usb_purpose)
        else -> row.purpose
    }
    val action = when {
        row.state == PermissionState.Queued -> R.string.permission_skip
        row.actionable -> permissionAction(row.state, row.settingsOnly)
        else -> null
    }
    val subtitle = buildList {
        if (usb && row.owner != host) add(row.ownerLabel)
        if (row.plugins.isNotEmpty() && row.plugins.singleOrNull() != row.label) add(row.plugins.joinToString())
        if (!row.required) add(stringResource(R.string.permission_optional))
    }.joinToString(" · ")
    PermissionItem(
        title = row.label, state = row.state, subtitle = subtitle, action = action, owner = row.ownerLabel, warning = row.problem,
        onClick = {
            if (row.state == PermissionState.Queued) DevicePermissions.skip(row.key)
            else DevicePermissions.request(row.key)
        },
    ) {
        if (purpose.isNotBlank()) Text(purpose)
        when (row.state) {
            PermissionState.Restricted -> Text(stringResource(R.string.settings_restricted_body))
            PermissionState.TimedOut -> Text(stringResource(R.string.permission_timeout_help))
            else -> Unit
        }
        val owner = if (row.required) stringResource(R.string.permission_required) + " · " + row.owner else row.owner
        Text(owner, style = MaterialTheme.typography.bodySmall)
    }
}

/** The row toggles details. Only the separate action can open a system prompt. */
@Composable
private fun PermissionItem(
    title: String,
    state: PermissionState,
    subtitle: String,
    warning: Boolean,
    action: Int?,
    onClick: () -> Unit,
    owner: String = "",
    highlighted: Boolean = false,
    details: @Composable () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val background by animateColorAsState(if (highlighted) scheme.secondaryContainer else Color.Transparent, label = "highlight")
    val waiting = state == PermissionState.Queued || state == PermissionState.Pending
    val (icon, tint) = when {
        state == PermissionState.Granted -> Icons.Outlined.CheckCircle to HalTheme.colors.success
        waiting -> Icons.Outlined.Schedule to scheme.primary
        warning -> Icons.Outlined.Warning to HalTheme.colors.warning
        else -> Icons.Outlined.RadioButtonUnchecked to scheme.outline
    }
    val status = stringResource(state.label())
    val showStatus = state != PermissionState.Granted && state != PermissionState.Missing
    val label = action?.let { stringResource(it) }
    val button = @Composable {
        if (label != null) FilledTonalButton(
            onClick, Modifier.heightIn(min = 48.dp).semantics {
                contentDescription = listOf(label, title, owner).filter { it.isNotEmpty() }.joinToString(", ")
            },
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        ) { Text(label) }
    }
    val toggle = stringResource(if (expanded) R.string.ui_collapse else R.string.ui_expand)
    Column(Modifier.fillMaxWidth().background(background).clickable(onClickLabel = toggle) { expanded = !expanded }) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stack = maxWidth < 360.dp || LocalDensity.current.fontScale > 1.25f || (label?.length ?: 0) > 15
            Row(
                Modifier.fillMaxWidth().heightIn(min = if (LocalComfortable.current) 72.dp else 56.dp)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(icon, if (showStatus) null else status, tint = tint)
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.bodyLarge)
                    if (showStatus) Text(status, style = MaterialTheme.typography.bodyMedium,
                        color = if (warning || waiting) tint else scheme.onSurfaceVariant)
                    if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    if (stack) button()
                }
                if (!stack) button()
                Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = scheme.onSurfaceVariant)
            }
        }
        if (expanded) {
            Column(
                Modifier.padding(start = 52.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ProvideTextStyle(MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurfaceVariant)) {
                    details()
                }
            }
        }
    }
}

internal fun permissionAction(state: PermissionState, settingsOnly: Boolean = false) = when {
    settingsOnly || state == PermissionState.SettingsRequired -> R.string.permission_settings
    state == PermissionState.Denied || state == PermissionState.TimedOut || state == PermissionState.Restricted -> R.string.permission_retry
    else -> R.string.settings_action_allow
}

internal fun permissionGroups(rows: List<PermissionRow>, host: String): List<List<PermissionRow>> =
    rows.groupBy { if (it.permission == "usb") null else it.owner }.entries
        .sortedBy {
            when (it.key) {
                host -> 0
                null -> 1
                else -> 2
            }
        }
        .map { it.value }

private fun PermissionState.label() = when (this) {
    PermissionState.Granted -> R.string.settings_state_allowed
    PermissionState.Missing -> R.string.permission_missing
    PermissionState.Queued -> R.string.permission_queued
    PermissionState.Pending -> R.string.permission_waiting
    PermissionState.Denied -> R.string.permission_denied
    PermissionState.SettingsRequired -> R.string.permission_settings_required
    PermissionState.TimedOut -> R.string.permission_timed_out
    PermissionState.Restricted -> R.string.settings_restricted
    PermissionState.NotApplicable -> R.string.permission_not_applicable
    PermissionState.Unknown -> R.string.permission_unknown
}
