@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.design.mockups.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.design.mockups.fake.FakeData
import dev.duma.android.hal.design.mockups.ui.components.BrandTile
import dev.duma.android.hal.design.mockups.ui.components.CenteredColumn
import dev.duma.android.hal.design.mockups.ui.components.DevBadge
import dev.duma.android.hal.design.mockups.ui.components.HalTopBar
import dev.duma.android.hal.design.mockups.ui.components.SectionHeader
import dev.duma.android.hal.design.mockups.ui.components.Status
import dev.duma.android.hal.design.mockups.ui.components.StatusLabel
import dev.duma.android.hal.design.mockups.ui.components.isExpanded

data class DeviceSetupState(val notifications: Boolean, val overlay: Boolean, val keyboardFilter: Boolean)

private val clear = Color.Transparent

@Composable
private fun SetupRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    body: String,
    granted: Boolean,
    okText: String,
    action: String,
    tonal: Boolean = true,
) {
    val wide = isExpanded()
    val button = @Composable {
        if (tonal) FilledTonalButton(onClick = {}) { Text(action) } else OutlinedButton(onClick = {}) { Text(action) }
    }
    ListItem(
        colors = ListItemDefaults.colors(containerColor = clear),
        leadingContent = { Icon(icon, null) },
        headlineContent = { Text(title) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(body)
                // compact: the action goes under the supporting text so the text keeps the full width
                if (!granted && !wide) button()
            }
        },
        trailingContent = {
            if (granted) StatusLabel(Status.Ok, okText) else if (wide) button()
        },
    )
}

@Composable
fun SettingsScreen(state: DeviceSetupState) {
    Scaffold(topBar = { HalTopBar("Settings", showDev = false, back = true) }, containerColor = MaterialTheme.colorScheme.surface) { pad ->
        CenteredColumn(840.dp, Modifier.padding(pad)) {
            LazyColumn(Modifier.fillMaxSize()) {
                item { SectionHeader("Device setup", top = 8.dp) }
                item {
                    SetupRow(Icons.Outlined.Notifications, "Notifications", "Shows access requests and service status.", state.notifications, "Allowed", "Allow")
                }
                item {
                    SetupRow(
                        Icons.Outlined.Layers, "Show over other apps",
                        "Shows access requests on top of the app that asks. Without it they arrive as notifications.",
                        state.overlay, "Allowed", "Allow",
                    )
                }
                item {
                    SetupRow(
                        Icons.Outlined.Keyboard, "Keyboard filter",
                        "Stops scanners and card readers from typing into other apps. Used by MSR605X Card Reader/Writer, Sunmi Card Reader.",
                        state.keyboardFilter, "On", "Turn on",
                    )
                }
                item { SectionHeader("About") }
                item {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = clear),
                        leadingContent = { BrandTile(40.dp) },
                        headlineContent = { Text("HAL Service") },
                        supportingContent = { Text("Version ${FakeData.VERSION}") },
                    )
                }
                item {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = clear),
                        overlineContent = { Text("Build") },
                        headlineContent = { Text("Generic · Development") },
                        trailingContent = { DevBadge() },
                    )
                }
                item {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = clear),
                        leadingContent = { Icon(Icons.Outlined.OpenInNew, null) },
                        headlineContent = { Text("Open web demo") },
                        supportingContent = { Text("hal.duma.dev") },
                    )
                }
                item {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = clear),
                        leadingContent = { Icon(Icons.Outlined.Description, null) },
                        headlineContent = { Text("Open-source licenses") },
                    )
                }
            }
        }
    }
}

@Composable
fun OnboardingScreen() {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        bottomBar = {
            CenteredColumn(560.dp) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {}) { Text("Skip for now") }
                    Box(Modifier.weight(1f))
                    Button(onClick = {}) { Text("Continue") }
                }
            }
        },
    ) { pad ->
        CenteredColumn(560.dp, Modifier.padding(pad)) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                BrandTile(72.dp)
                Text("Set up this device", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                Text(
                    "HAL Service runs in the background and lets apps use this device's hardware. Two permissions make access requests work.",
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                )
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column {
                        SetupRow(
                            Icons.Outlined.Notifications, "Notifications",
                            "To show access requests and that the service is running.", false, "Allowed", "Allow",
                        )
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        SetupRow(
                            Icons.Outlined.Layers, "Show over other apps",
                            "To show access requests on top of the app that asks. Opens Android settings.", false, "Allowed", "Allow",
                        )
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        SetupRow(
                            Icons.Outlined.Keyboard, "Keyboard filter (optional)",
                            "Stops scanners and card readers from typing into other apps. Opens accessibility settings.",
                            false, "On", "Set up", tonal = false,
                        )
                    }
                }
            }
        }
    }
}
