@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.service.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Construction
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.components.EmptyState

/** Stop confirmation (spec 6.12). */
@Composable
fun StopServiceDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    BasicAlertDialog(onDismissRequest = onDismiss) { StopDialogCard(onConfirm, onDismiss) }
}

/** The visuals of the dialog, separate from the window so screenshot tests can draw it on a scrim. */
@Composable
fun StopDialogCard(onConfirm: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier.widthIn(min = 280.dp, max = 560.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
    ) {
        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(Icons.Outlined.StopCircle, null, tint = MaterialTheme.colorScheme.secondary)
            Text(stringResource(R.string.shell_stop_title), style = MaterialTheme.typography.headlineSmall)
            Text(
                stringResource(R.string.shell_stop_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.shell_cancel)) }
                TextButton(onClick = onConfirm) { Text(stringResource(R.string.shell_action_stop)) }
            }
        }
    }
}

/** Scrim + dialog card, for previews and screenshots. */
@Composable
fun StopDialogPreview() {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)), Alignment.Center) {
        StopDialogCard({}, {}, Modifier.padding(24.dp))
    }
}

/** Hardware, Connections and Access until their stages land. */
@Composable
fun ComingSoonScreen(destination: MainDestination, padding: PaddingValues, modifier: Modifier = Modifier) {
    val icon = when (destination) {
        MainDestination.Hardware -> Icons.Outlined.Memory
        MainDestination.Connections -> Icons.Outlined.Lan
        MainDestination.Access -> Icons.Outlined.Key
        MainDestination.Overview -> Icons.Outlined.Construction
    }
    Box(modifier.fillMaxSize().padding(padding), Alignment.Center) {
        EmptyState(icon, stringResource(R.string.shell_coming_soon_title), stringResource(R.string.shell_coming_soon_body))
    }
}
