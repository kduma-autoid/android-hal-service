package dev.duma.android.hal.design.mockups.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyOff
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * Recreates the anatomy of an M3 basic AlertDialog (icon, headline, supporting text, actions) as a plain
 * Surface so it can be drawn inside a scrim Box (spec 10.5).
 */
@Composable
fun HalAlertDialog(
    icon: ImageVector,
    title: String,
    text: String,
    confirm: String,
    dismiss: String,
    destructive: Boolean = false,
) {
    Surface(
        Modifier.padding(horizontal = 24.dp).widthIn(min = 280.dp, max = 560.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
    ) {
        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.secondary)
            Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(onClick = {}) { Text(dismiss) }
                TextButton(
                    onClick = {},
                    colors = if (destructive) ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error) else ButtonDefaults.textButtonColors(),
                ) { Text(confirm) }
            }
        }
    }
}

@Composable
fun RevokeDialog(clientName: String) = HalAlertDialog(
    Icons.Outlined.KeyOff, "Revoke access for $clientName?",
    "It will lose access to hardware right away and will have to ask again.", "Revoke", "Cancel", destructive = true,
)

@Composable
fun StopDialog() = HalAlertDialog(
    Icons.Outlined.StopCircle, "Stop HAL Service?",
    "Apps lose access to hardware until you start it again. It starts automatically after a restart of the device.",
    "Stop", "Cancel",
)
