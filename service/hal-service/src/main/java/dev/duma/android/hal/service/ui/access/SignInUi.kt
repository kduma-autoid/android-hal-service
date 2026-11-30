package dev.duma.android.hal.service.ui.access

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.components.CenteredColumn
import dev.duma.android.hal.service.ui.components.SectionHeader
import dev.duma.android.hal.service.ui.shell.LocalComfortable
import dev.duma.android.hal.service.ui.theme.HalType

private const val MASK = "••••••••••••••••••••••"

/**
 * Access -> Sign-in (spec 6.8): super permissions in requests, and the device key. Works while the service
 * is stopped. Turning super permissions on is confirmed by [confirmSuper] (shown by the host through
 * [SuperPermissionsDialog]); turning it off is not.
 */
@Composable
fun SignInContent(state: SignInUiState, callbacks: AccessCallbacks, modifier: Modifier = Modifier) {
    val min = if (LocalComfortable.current) 72.dp else 56.dp
    CenteredColumn(840.dp, modifier) {
        LazyColumn(Modifier.fillMaxSize()) {
            item { SectionHeader(stringResource(R.string.access_si_requests), top = 8.dp) }
            item {
                ListItem(
                    modifier = Modifier.defaultMinSize(minHeight = min)
                        .toggleable(value = state.superAllowed, role = Role.Switch, onValueChange = callbacks.onSuperAllowed),
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = { Icon(Icons.Outlined.AdminPanelSettings, null) },
                    headlineContent = { Text(stringResource(R.string.access_si_super_title)) },
                    supportingContent = { Text(stringResource(R.string.access_si_super_body)) },
                    trailingContent = { Switch(checked = state.superAllowed, onCheckedChange = null) },
                )
            }
            item { SectionHeader(stringResource(R.string.access_si_device_key)) }
            item {
                ListItem(
                    modifier = Modifier.defaultMinSize(minHeight = min)
                        .toggleable(value = state.deviceKeyEnabled, role = Role.Switch, onValueChange = callbacks.onDeviceKeyEnabled),
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = { Icon(Icons.Outlined.Key, null) },
                    headlineContent = { Text(stringResource(R.string.access_si_device_key_title)) },
                    supportingContent = { Text(stringResource(R.string.access_si_device_key_body)) },
                    trailingContent = { Switch(checked = state.deviceKeyEnabled, onCheckedChange = null) },
                )
            }
            if (state.deviceKeyEnabled) item { DeviceKeyCard(state, callbacks) }
        }
    }
}

@Composable
private fun DeviceKeyCard(state: SignInUiState, callbacks: AccessCallbacks) {
    val masked = stringResource(R.string.access_si_key_masked)
    OutlinedCard(Modifier.padding(16.dp).fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.access_si_key_label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (state.keyShown && state.deviceKey != null) {
                    SelectionContainer(Modifier.weight(1f)) { Text(state.deviceKey, style = HalType.monoBody) }
                } else {
                    Text(MASK, Modifier.weight(1f).semantics { contentDescription = masked }, style = HalType.monoBody)
                }
                IconButton(callbacks.onToggleKey) {
                    Icon(
                        if (state.keyShown) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        stringResource(if (state.keyShown) R.string.access_si_key_hide else R.string.access_si_key_show),
                    )
                }
                IconButton(callbacks.onCopyKey) { Icon(Icons.Outlined.ContentCopy, stringResource(R.string.access_si_key_copy)) }
            }
            Text(stringResource(R.string.access_si_key_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Confirmation before super permissions can be approved in the dialog (spec 6.8). */
@Composable
fun SuperPermissionsDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.AdminPanelSettings, null) },
        title = { Text(stringResource(R.string.access_si_super_dialog_title)) },
        text = { Text(stringResource(R.string.access_si_super_dialog_body)) },
        confirmButton = { TextButton(onConfirm) { Text(stringResource(R.string.access_si_super_allow)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.shell_cancel)) } },
    )
}

/** The dialog's visuals on a scrim, for screenshots (a real dialog lives in its own window). */
@Composable
fun SuperPermissionsDialogPreview() {
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().androidx_background(), Alignment.Center) {
        androidx.compose.material3.Surface(
            Modifier.padding(24.dp).defaultMinSize(minWidth = 280.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Icon(Icons.Outlined.AdminPanelSettings, null, tint = MaterialTheme.colorScheme.secondary)
                Text(stringResource(R.string.access_si_super_dialog_title), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.access_si_super_dialog_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    TextButton({}) { Text(stringResource(R.string.shell_cancel)) }
                    TextButton({}) { Text(stringResource(R.string.access_si_super_allow)) }
                }
            }
        }
    }
}

private fun Modifier.androidx_background(): Modifier = this.then(Modifier.background(Color.Black.copy(alpha = 0.32f)))
