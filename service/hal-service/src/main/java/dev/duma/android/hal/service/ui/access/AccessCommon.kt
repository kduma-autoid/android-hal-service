package dev.duma.android.hal.service.ui.access

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AllInclusive
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.components.deviceIcon
import dev.duma.android.hal.service.ui.grant.GrantPermissionRow
import dev.duma.android.hal.service.ui.theme.HalTheme
import dev.duma.android.hal.service.ui.theme.HalType

/** Date and time in the device's locale and time zone. */
@Composable
fun formatDateTime(millis: Long, flags: Int): String {
    val context = LocalContext.current
    return DateUtils.formatDateTime(context, millis, flags)
}

const val DateTimeFlags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH
const val TimeFlags = DateUtils.FORMAT_SHOW_TIME

@Composable
fun durationText(unit: ExpiryUnit, amount: Int): String = when (unit) {
    ExpiryUnit.Minutes -> pluralStringResource(R.plurals.access_dur_minutes, amount, amount)
    ExpiryUnit.Hours -> pluralStringResource(R.plurals.access_dur_hours, amount, amount)
    ExpiryUnit.Days -> pluralStringResource(R.plurals.access_dur_days, amount, amount)
}

@Composable
fun ExpiryUi.relative(): String? = (this as? ExpiryUi.In)?.let { durationText(it.unit, it.amount) }

/** One row per interface of a permission set, or the "Everything" row, or the service-methods-only note. */
@Composable
fun PermissionRows(rows: List<GrantPermissionRow>, modifier: Modifier = Modifier) {
    val none = Color.Transparent
    Column(modifier) {
        if (rows.isEmpty()) {
            ListItem(
                colors = ListItemDefaults.colors(containerColor = none),
                headlineContent = { Text(stringResource(R.string.access_perm_service_title)) },
                supportingContent = { Text(stringResource(R.string.access_perm_service_body)) },
            )
        }
        rows.forEach { row ->
            if (row.isEverything) {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = none),
                    leadingContent = { Icon(Icons.Outlined.AllInclusive, null, tint = HalTheme.colors.warning) },
                    headlineContent = { Text(stringResource(R.string.access_perm_everything)) },
                    supportingContent = { Text(stringResource(R.string.access_perm_everything_body)) },
                )
            } else {
                val name = if (row.nameRes != null) stringResource(row.nameRes) else row.name.orEmpty()
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = none),
                    leadingContent = { Icon(deviceIcon(row.interfaceId.orEmpty()), null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                    headlineContent = { Text(name) },
                    supportingContent = {
                        Text(
                            if (row.allMethods) stringResource(R.string.access_perm_all_methods) + " · " + row.permissions.joinToString(", ")
                            else row.permissions.joinToString(", "),
                            style = HalType.monoSmall,
                        )
                    },
                )
            }
        }
    }
}

/** Label over a value, like the Hardware detail fields. [mono] for ids and hashes. */
@Composable
fun Field(label: String, value: String, mono: Boolean = false, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = if (mono) HalType.monoBody else MaterialTheme.typography.bodyLarge)
    }
}
