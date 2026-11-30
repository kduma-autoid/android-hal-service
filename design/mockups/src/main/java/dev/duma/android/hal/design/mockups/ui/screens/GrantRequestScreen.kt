package dev.duma.android.hal.design.mockups.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AllInclusive
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Help
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Scale
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.design.mockups.fake.GrantRequest
import dev.duma.android.hal.design.mockups.ui.components.Banner
import dev.duma.android.hal.design.mockups.ui.components.IconCircle
import dev.duma.android.hal.design.mockups.ui.components.ScrimOverlay
import dev.duma.android.hal.design.mockups.ui.components.Status
import dev.duma.android.hal.design.mockups.ui.components.StatusLabel
import dev.duma.android.hal.design.mockups.ui.theme.HalType

internal fun permissionInfo(p: String): Pair<String, ImageVector> = when {
    p == "*" -> "Everything" to Icons.Outlined.AllInclusive
    p.startsWith("printer") -> "Printer" to Icons.Outlined.Print
    p.startsWith("barcodeScanner") -> "Barcode Scanner" to Icons.Outlined.QrCodeScanner
    p.startsWith("magneticCardReader") -> "Magnetic Card Reader" to Icons.Outlined.CreditCard
    p.startsWith("scale") -> "Scale" to Icons.Outlined.Scale
    else -> p.substringBefore('.').replaceFirstChar { it.uppercase() } to Icons.Outlined.Memory
}

/** The single consent composable shared by the overlay window and the Activity (spec 6.10 / 7.3). */
@Composable
fun GrantRequestContent(req: GrantRequest) {
    val full = req.permissions == listOf("*")
    val unknown = !req.installed
    val risky = full || unknown
    val maxH = LocalConfiguration.current.screenHeightDp.dp - 32.dp
    Surface(
        Modifier.widthIn(min = 280.dp, max = 560.dp).heightIn(max = maxH).padding(horizontal = 24.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            LinearProgressIndicator(progress = { req.secondsLeft / 60f }, Modifier.fillMaxWidth(), trackColor = MaterialTheme.colorScheme.surfaceContainerHighest)
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    unknown -> IconCircle(Icons.Outlined.Help, container = MaterialTheme.colorScheme.errorContainer, content = MaterialTheme.colorScheme.onErrorContainer)
                    req.identityIsOrigin -> IconCircle(Icons.Outlined.Language)
                    else -> Box(
                        Modifier.size(40.dp).background(MaterialTheme.colorScheme.tertiaryContainer, CircleShape),
                        Alignment.Center,
                    ) { Text(req.clientName.first().toString(), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onTertiaryContainer) }
                }
                Text(
                    "Allow ${req.clientName} to use hardware?",
                    style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center,
                )
                if (unknown) StatusLabel(Status.Error, "Unknown app")
                Text(req.identity, style = HalType.monoBody, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                when {
                    full -> Banner(Status.Error, "Full access requested", "This app could use every device connected to this terminal.")
                    unknown -> Banner(Status.Error, "Unknown app", "HAL Service can't verify which app is asking.")
                }
                Column(Modifier.fillMaxWidth()) {
                    Text("It will be able to use:", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(bottom = 4.dp))
                    req.permissions.forEach { p ->
                        val (name, icon) = permissionInfo(p)
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.padding(0.dp),
                            leadingContent = {
                                Icon(icon, null, tint = if (full) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                            },
                            headlineContent = { Text(name) },
                            supportingContent = {
                                if (p == "*") Text("All hardware and methods (*)") else Text(p, style = HalType.monoSmall)
                            },
                        )
                    }
                }
                Text(
                    "Denies automatically in ${req.secondsLeft} s",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    FilledTonalButton(onClick = {}, Modifier.fillMaxWidth()) { Text("Allow for today") }
                    if (risky) TextButton(onClick = {}) { Text("Always allow") }
                    else FilledTonalButton(onClick = {}, Modifier.fillMaxWidth()) { Text("Always allow") }
                    OutlinedButton(onClick = {}, Modifier.fillMaxWidth()) { Text("Don't allow") }
                }
            }
        }
    }
}

/** Grant request over a neutral "foreground app" backdrop dimmed by 60% black, like the current screenshots. */
@Composable
fun GrantRequestScreen(req: GrantRequest) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        ScrimOverlay(scrim = Color.Black.copy(alpha = 0.6f)) { GrantRequestContent(req) }
    }
}
