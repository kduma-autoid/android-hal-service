@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.duma.android.hal.design.mockups.ui.spikes.s3

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.KeyOff
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Scale
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.UsbOff
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.design.mockups.fake.ClientType
import dev.duma.android.hal.design.mockups.fake.FakeData
import dev.duma.android.hal.design.mockups.fake.PluginState
import dev.duma.android.hal.design.mockups.ui.components.BrandTile
import dev.duma.android.hal.design.mockups.ui.components.CopyableRow
import dev.duma.android.hal.design.mockups.ui.components.DevBadge
import dev.duma.android.hal.design.mockups.ui.components.IconCircle
import dev.duma.android.hal.design.mockups.ui.components.Status
import dev.duma.android.hal.design.mockups.ui.components.StatusLabel
import dev.duma.android.hal.design.mockups.ui.theme.HalTheme
import dev.duma.android.hal.design.mockups.ui.theme.HalType

private val clear = Color.Transparent

@Composable
private fun CardTitle(title: String, color: Color = Color.Unspecified, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).padding(top = 8.dp, bottom = 8.dp), style = MaterialTheme.typography.titleSmall, color = if (color == Color.Unspecified) MaterialTheme.colorScheme.primary else color)
        trailing?.invoke()
    }
}

// ---------------------------------------------------------------- cards

@Composable
private fun ServiceCard(compact: Boolean) {
    val h = HalTheme.colors
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = h.successContainer, contentColor = h.onSuccessContainer)) {
        Column(Modifier.padding(bottom = 8.dp)) {
            if (compact) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Outlined.CheckCircle, null, Modifier.size(32.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Running", style = MaterialTheme.typography.titleLarge)
                        Row {
                            Text("Listening on ", style = MaterialTheme.typography.bodyMedium)
                            Text(FakeData.LOCAL_ADDRESS, style = HalType.monoSmall)
                        }
                    }
                    StopButton()
                }
            } else {
                CardTitle("Service", color = h.onSuccessContainer)
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text("Running", style = MaterialTheme.typography.headlineSmall)
                    Row {
                        Text("Listening on ", style = MaterialTheme.typography.bodyMedium)
                        Text(FakeData.LOCAL_ADDRESS, style = HalType.monoBody)
                    }
                }
            }
            CopyableRow("WebSocket", FakeData.WS_URL)
            CopyableRow("HTTP API", FakeData.HTTP_URL)
        }
    }
}

@Composable
private fun StopButton() {
    val c = HalTheme.colors.onSuccessContainer
    OutlinedButton(
        onClick = {},
        colors = ButtonDefaults.outlinedButtonColors(contentColor = c),
        border = androidx.compose.foundation.BorderStroke(1.dp, c),
    ) { Text("Stop") }
}

@Composable
private fun AttentionCard(buttonBelow: Boolean) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(bottom = 4.dp)) {
            CardTitle("Needs attention · 2")
            ListItem(
                colors = ListItemDefaults.colors(containerColor = clear),
                leadingContent = { Icon(Icons.Outlined.Warning, null, tint = HalTheme.colors.warning) },
                headlineContent = { Text("Keyboard filter is off") },
                supportingContent = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("MSR605X Card Reader/Writer and 1 more may type into other apps.")
                        if (buttonBelow) FilledTonalButton(onClick = {}) { Text("Turn on") }
                    }
                },
                trailingContent = if (buttonBelow) null else ({ FilledTonalButton(onClick = {}) { Text("Turn on") } }),
            )
            ListItem(
                colors = ListItemDefaults.colors(containerColor = clear),
                leadingContent = { Icon(Icons.Outlined.Warning, null, tint = HalTheme.colors.warning) },
                headlineContent = { Text("No provider for \"light\"") },
                supportingContent = { Text("Apps calling light.* will fail.") },
                trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
            )
        }
    }
}

private fun ifaceIcon(id: String): ImageVector = when (id) {
    "printer" -> Icons.Outlined.Print
    "barcodeScanner" -> Icons.Outlined.QrCodeScanner
    "magneticCardReader" -> Icons.Outlined.CreditCard
    "scale" -> Icons.Outlined.Scale
    "light" -> Icons.Outlined.Lightbulb
    else -> Icons.Outlined.Science
}

@Composable
private fun HardwareCard() {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(bottom = 4.dp)) {
            CardTitle("Hardware", trailing = { TextButton(onClick = {}) { Text("All 17 plugins") } })
            FlowRow(
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val pl = FakeData.plugins
                StatusLabel(Status.Ok, "${pl.count { it.state == PluginState.Active }} active")
                StatusLabel(Status.Warning, "${pl.count { it.state == PluginState.Experimental || it.state == PluginState.ExperimentalOff }} experimental", Icons.Outlined.Science)
                StatusLabel(Status.Neutral, "${pl.count { it.state == PluginState.NotConnected }} not connected", Icons.Outlined.UsbOff)
                StatusLabel(Status.Error, "${pl.count { it.state == PluginState.NotSupported }} not supported", Icons.Outlined.Block)
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            // interfaces with problems first, then alphabetical (as in 6.5)
            FakeData.interfaces.sortedWith(compareBy({ it.ready > 0 }, { it.name })).forEach { i ->
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = clear),
                    leadingContent = { IconCircle(ifaceIcon(i.id), size = 40.dp) },
                    headlineContent = { Text(i.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        Text(
                            (i.defaultProvider?.let { "$it · " } ?: "") + "${i.ready} of ${i.total} ready",
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    },
                    trailingContent = {
                        if (i.ready == 0) StatusLabel(Status.Error, "No provider", Icons.Outlined.Block)
                        else Icon(Icons.Outlined.ChevronRight, null)
                    },
                )
            }
        }
    }
}

@Composable
private fun AccessCard() {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(bottom = 4.dp)) {
            CardTitle("Access · 4 tokens", trailing = { TextButton(onClick = {}) { Text("Sign-in settings") } })
            FakeData.tokens.forEach { t ->
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = clear),
                    leadingContent = {
                        IconCircle(
                            when (t.type) { ClientType.Web -> Icons.Outlined.Language; ClientType.Android -> Icons.Outlined.Android; ClientType.Service -> Icons.Outlined.Dns },
                            size = 40.dp,
                        )
                    },
                    headlineContent = { Text(t.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        Text(
                            when {
                                t.fullAccess -> "Full access · never expires"
                                t.serviceOnly -> "Service methods only · 1 h"
                                else -> "${t.permissions.size} permissions · ${t.expiresIn?.removePrefix("in ")}"
                            },
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    },
                    trailingContent = { IconButton(onClick = {}) { Icon(Icons.Outlined.KeyOff, "Revoke access for ${t.name}") } },
                )
            }
        }
    }
}

@Composable
private fun ConnectionsCard(twoColumns: Boolean) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(bottom = 8.dp)) {
            CardTitle("Connections")
            val items: List<@Composable () -> Unit> = listOf(
                { ConnRow("AIDL") { OkMark() } },
                { ConnRow("WebSocket") { OkMark() } },
                { ConnRow("HTTP REST") { OkMark() } },
                { ConnRow("Android Intent") { Switch(checked = true, onCheckedChange = null) } },
                { ConnRow("WebSocket events") { Switch(checked = true, onCheckedChange = null) } },
                {
                    ConnRow("Android Broadcast") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = {}) { Text("3 events") }
                            Switch(checked = false, onCheckedChange = null)
                        }
                    }
                },
            )
            if (twoColumns) {
                // five compact toggles/status in two columns; Android Broadcast (has an extra action) gets a full row
                items.dropLast(1).chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        pair.forEach { Box(Modifier.weight(1f).padding(horizontal = 8.dp)) { it() } }
                        if (pair.size == 1) Box(Modifier.weight(1f))
                    }
                }
                Box(Modifier.padding(horizontal = 24.dp)) { items.last()() }
            } else {
                items.forEach { Box(Modifier.padding(horizontal = 16.dp)) { it() } }
            }
        }
    }
}

@Composable
private fun OkMark() = Icon(Icons.Outlined.CheckCircle, "Running", tint = HalTheme.colors.success, modifier = Modifier.size(20.dp))

@Composable
private fun ConnRow(label: String, control: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        control()
    }
}

// ---------------------------------------------------------------- S3-01 FLEX 3

@Composable
fun ControlRoomWideScreen() {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        BrandTile(32.dp); Text("HAL Service"); DevBadge()
                    }
                },
                actions = {
                    StatusLabel(Status.Ok, "Running")
                    OutlinedButton(onClick = {}, Modifier.padding(horizontal = 8.dp)) {
                        Icon(Icons.Outlined.Stop, null, Modifier.size(18.dp)); Text("Stop", Modifier.padding(start = 8.dp))
                    }
                    IconButton(onClick = {}) { Icon(Icons.Outlined.MoreVert, "More") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { pad ->
        Row(Modifier.padding(pad).fillMaxSize().padding(horizontal = 24.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ServiceCard(compact = false)
                AttentionCard(buttonBelow = false)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                HardwareCard()
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                AccessCard()
                ConnectionsCard(twoColumns = true)
            }
        }
    }
}

// ---------------------------------------------------------------- S3-02 phone (faithfully shows the weakness)

@Composable
fun ControlRoomPhoneScreen() {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("HAL Service"); DevBadge()
                    }
                },
                actions = { IconButton(onClick = {}) { Icon(Icons.Outlined.MoreVert, "More") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { pad ->
        LazyColumn(
            Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { ServiceCard(compact = true) }
            item { AttentionCard(buttonBelow = true) }
            item { HardwareCard() }
            item { AccessCard() }
            item { ConnectionsCard(twoColumns = false) }
        }
    }
}
