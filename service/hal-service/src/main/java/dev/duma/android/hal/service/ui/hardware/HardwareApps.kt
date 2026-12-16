package dev.duma.android.hal.service.ui.hardware

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Sync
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.plugin.BundleErrorKind
import dev.duma.android.hal.service.ui.components.IconCircle
import dev.duma.android.hal.service.ui.components.Status
import dev.duma.android.hal.service.ui.components.StatusLabel
import dev.duma.android.hal.service.ui.theme.HalType

/** The state of a plugin bundle app as a label; Connected counts the plugins it serves. */
@Composable
fun BundleAppStatusLabel(app: BundleAppUi, modifier: Modifier = Modifier) {
    val text = bundleStateText(app)
    if (app.isPartial) return StatusLabel(Status.Warning, text, modifier)
    when (app.state) {
        BundleAppState.Connected -> StatusLabel(Status.Ok, text, modifier)
        BundleAppState.Connecting -> StatusLabel(Status.Info, text, modifier, icon = Icons.Outlined.Sync)
        BundleAppState.Detected, BundleAppState.Standby -> StatusLabel(Status.Neutral, text, modifier)
        BundleAppState.Failed -> StatusLabel(Status.Error, text, modifier)
        BundleAppState.Disconnected, BundleAppState.NoPlugin -> StatusLabel(Status.Warning, text, modifier)
    }
}

@Composable
fun bundleStateText(app: BundleAppUi): String = if (app.isPartial) {
    stringResource(R.string.hw_app_state_partial, app.connectedPlugins, app.totalServices) + " · " +
        pluralStringResource(R.plurals.hw_app_state_problems, app.problemServices, app.problemServices)
} else if (app.state == BundleAppState.Failed && app.error == BundleErrorKind.NotKept) {
    stringResource(R.string.hw_app_state_not_compatible)
} else when (app.state) {
    BundleAppState.Connected -> pluralStringResource(R.plurals.hw_app_state_connected, app.connectedPlugins, app.connectedPlugins)
    BundleAppState.Connecting -> stringResource(R.string.hw_app_state_connecting)
    BundleAppState.Detected -> stringResource(R.string.hw_app_state_detected)
    BundleAppState.Standby -> stringResource(R.string.hw_app_state_standby)
    BundleAppState.Failed -> stringResource(R.string.hw_app_state_failed)
    BundleAppState.Disconnected -> stringResource(R.string.hw_app_state_disconnected)
    BundleAppState.NoPlugin -> stringResource(R.string.hw_app_state_no_plugin)
}

/** The explanation under an app's state; null when the state needs none (Connected, Connecting). */
@Composable
fun bundleExplanation(app: BundleAppUi): String? = when {
    app.state == BundleAppState.Failed || (app.isPartial && app.error != null) -> when (app.error) {
        BundleErrorKind.BindRefused -> stringResource(R.string.hw_app_error_bind_refused)
        // The system's own message ([BundleAppUi.errorDetail]) is long and repeats this; it stays in the record for diagnostics.
        BundleErrorKind.BindDenied -> stringResource(R.string.hw_app_error_bind_denied)
        BundleErrorKind.NullBinding -> stringResource(R.string.hw_app_error_null_binding)
        BundleErrorKind.BindingDied -> stringResource(R.string.hw_app_error_binding_died)
        BundleErrorKind.NotKept -> stringResource(R.string.hw_app_error_not_kept)
        BundleErrorKind.StartFailed -> stringResource(R.string.hw_app_error_start_failed)
        null -> null
    }
    app.state == BundleAppState.NoPlugin -> stringResource(R.string.hw_app_no_plugin_body)
    app.state == BundleAppState.Disconnected -> stringResource(R.string.hw_app_disconnected_body)
    app.state == BundleAppState.Detected -> stringResource(R.string.hw_app_detected_body)
    else -> null
}

@Composable
fun lastConnectedText(millis: Long): String =
    stringResource(
        R.string.hw_about_last_connected,
        DateUtils.formatDateTime(
            LocalContext.current, millis,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
        ),
    )

/** One row of "Plugin apps": name, package, version, state label and, for a problem, what happened. Opens the app's system info page. */
@Composable
fun BundleAppRow(app: BundleAppUi, inset: Boolean, onOpenAppInfo: (String) -> Unit) {
    val explanation = bundleExplanation(app)
    val state = bundleStateText(app)
    val spoken = buildString {
        append(app.name).append(", ").append(app.packageName).append(", ").append(state)
        explanation?.let { append(", ").append(it) }
    }
    ListItem(
        modifier = rowModifier(selected = false, inset = inset)
            .clickable(onClickLabel = stringResource(R.string.hw_open_app_info)) { onOpenAppInfo(app.packageName) }
            .semantics(mergeDescendants = true) { contentDescription = spoken },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { IconCircle(Icons.Outlined.Apps) },
        headlineContent = { Text(app.name) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(app.packageName, style = HalType.monoSmall)
                app.versionName?.let { Text(stringResource(R.string.hw_app_meta, it)) }
                BundleAppStatusLabel(app, Modifier.padding(top = 4.dp))
                explanation?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
    )
}
