package dev.duma.android.hal.design.mockups

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

private data class Dest(val label: String, val icon: ImageVector)
private data class Row3(val title: String, val sub: String, val icon: ImageVector, val on: Boolean)

/** Throwaway proof screen exercising the theme, adaptive navigation and common M3 components. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SampleScreen(showDialog: Boolean = false) {
    val dests = listOf(
        Dest("Dashboard", Icons.Filled.Dashboard),
        Dest("Plugins", Icons.Filled.Extension),
        Dest("Clients", Icons.Filled.Key),
        Dest("Settings", Icons.Filled.Settings),
    )
    var selected by remember { mutableStateOf(0) }
    NavigationSuiteScaffold(
        navigationSuiteItems = {
            dests.forEachIndexed { i, d ->
                item(
                    selected = i == selected,
                    onClick = { selected = i },
                    icon = { Icon(d.icon, contentDescription = d.label) },
                    label = { Text(d.label) },
                )
            }
        },
    ) {
        Scaffold(
            topBar = { TopAppBar(title = { Text("Dashboard") }) },
            floatingActionButton = {
                ExtendedFloatingActionButton(
                    onClick = {},
                    icon = { Icon(Icons.Filled.Add, null) },
                    text = { Text("Grant access") },
                )
            },
        ) { pad ->
            LazyColumn(
                Modifier.fillMaxSize().padding(pad),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    ElevatedCard(Modifier.fillMaxWidth(), elevation = CardDefaults.elevatedCardElevation()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Service status", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Listening on 127.0.0.1:8080 with 5 interfaces.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val x = HalTheme.extended
                                AssistChip(
                                    onClick = {},
                                    label = { Text("Running") },
                                    leadingIcon = { Icon(Icons.Filled.CheckCircle, null) },
                                    colors = AssistChipDefaults.assistChipColors(
                                        containerColor = x.successContainer,
                                        labelColor = x.onSuccessContainer,
                                        leadingIconContentColor = x.onSuccessContainer,
                                    ),
                                    border = null,
                                )
                                AssistChip(
                                    onClick = {},
                                    label = { Text("1 warning") },
                                    colors = AssistChipDefaults.assistChipColors(
                                        containerColor = x.warningContainer,
                                        labelColor = x.onWarningContainer,
                                    ),
                                    border = null,
                                )
                            }
                        }
                    }
                }
                items(
                    listOf(
                        Row3("Barcode scanner", "Sunmi built-in", Icons.Filled.QrCodeScanner, true),
                        Row3("Receipt printer", "USB, connected", Icons.Filled.Print, true),
                        Row3("MSR605X reader", "Not attached", Icons.Filled.Usb, false),
                        Row3("WebSocket transport", "ws://127.0.0.1:8080", Icons.Filled.Wifi, true),
                    ),
                ) { r ->
                    var on by remember { mutableStateOf(r.on) }
                    ListItem(
                        headlineContent = { Text(r.title) },
                        supportingContent = { Text(r.sub) },
                        leadingContent = { Icon(r.icon, null) },
                        trailingContent = { Switch(checked = on, onCheckedChange = { on = it }) },
                    )
                }
            }
        }
    }
    if (showDialog) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Revoke access?") },
            text = { Text("The client will have to request permission again.") },
            confirmButton = { TextButton(onClick = {}) { Text("Revoke") } },
            dismissButton = { TextButton(onClick = {}) { Text("Cancel") } },
        )
    }
}
