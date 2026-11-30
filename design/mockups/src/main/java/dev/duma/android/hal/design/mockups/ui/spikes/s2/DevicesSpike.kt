@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.duma.android.hal.design.mockups.ui.spikes.s2

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.DevicesOther
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Scale
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.UsbOff
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import dev.duma.android.hal.design.mockups.fake.FakeData
import dev.duma.android.hal.design.mockups.fake.PluginState
import dev.duma.android.hal.design.mockups.fake.ProviderState
import dev.duma.android.hal.design.mockups.ui.components.BrandTile
import dev.duma.android.hal.design.mockups.ui.components.DevBadge
import dev.duma.android.hal.design.mockups.ui.components.IconCircle
import dev.duma.android.hal.design.mockups.ui.components.SectionHeader
import dev.duma.android.hal.design.mockups.ui.components.Status
import dev.duma.android.hal.design.mockups.ui.components.StatusLabel
import dev.duma.android.hal.design.mockups.ui.components.isExpanded
import dev.duma.android.hal.design.mockups.ui.screens.ProviderRow
import dev.duma.android.hal.design.mockups.ui.theme.HalTheme
import dev.duma.android.hal.design.mockups.ui.theme.HalType

private val clear = Color.Transparent

private enum class SDest(val label: String, val icon: ImageVector) {
    Devices("Devices", Icons.Outlined.DevicesOther),
    Connections("Connections", Icons.Outlined.Lan),
    Access("Access", Icons.Outlined.Key),
}

/** A device tile: one per interface (heuristic from the spike: the backend has no "device" entity). */
internal data class Tile(
    val id: String,
    val name: String,
    val icon: ImageVector,
    val provider: String,
    val more: Int,
    val status: Status,
    val statusText: String,
    val filterOff: Boolean = false,
    val summary: String,
)

internal val tiles = listOf(
    Tile("light", "Light", Icons.Outlined.Lightbulb, "Sunmi Status Light not connected", 0, Status.Error, "No provider", summary = "0 of 1 providers"),
    Tile("printer", "Printer", Icons.Outlined.Print, "Sunmi Printer", 2, Status.Ok, "Ready", summary = "3 of 5 providers"),
    Tile("barcodeScanner", "Barcode Scanner", Icons.Outlined.QrCodeScanner, "Sunmi Scanner", 0, Status.Ok, "Ready", summary = "1 of 1 provider"),
    Tile("magneticCardReader", "Magnetic Card Reader", Icons.Outlined.CreditCard, "MSR605X Card Reader/Writer", 1, Status.Ok, "Ready", filterOff = true, summary = "2 of 2 providers"),
    Tile("scale", "Scale", Icons.Outlined.Scale, "Dymo M10 Postal Scale", 0, Status.Ok, "Ready", summary = "1 of 1 provider"),
    Tile("demo", "Demo", Icons.Outlined.Science, "[Demo] Alpha (uppercase)", 1, Status.Ok, "Ready", summary = "2 of 2 providers"),
)

private val otherHardware = listOf("sunmi.device", "sunmi.scanner.ss2222", "sunmi.kiosk", "sunmi.network", "sunmi.nfc").map { FakeData.plugin(it) }

@Composable
private fun ServiceStrip(modifier: Modifier = Modifier) {
    val h = HalTheme.colors
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = h.successContainer, contentColor = h.onSuccessContainer) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.CheckCircle, null)
            Row(Modifier.weight(1f)) {
                Text("Running · ", style = MaterialTheme.typography.titleMedium, modifier = Modifier.alignByBaseline())
                Text(FakeData.LOCAL_ADDRESS, style = HalType.monoBody, modifier = Modifier.alignByBaseline())
            }
            TextButton(onClick = {}, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = h.onSuccessContainer)) { Text("Stop") }
        }
    }
}

@Composable
internal fun DeviceTile(t: Tile, selected: Boolean) {
    OutlinedCard(
        onClick = {},
        Modifier.fillMaxWidth().heightIn(min = 132.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface),
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else CardDefaults.outlinedCardBorder(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            IconCircle(
                t.icon, size = 48.dp,
                container = if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.secondaryContainer,
            )
            Text(t.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp), maxLines = 2)
            Text(
                t.provider + if (t.more > 0) " +${t.more} more" else "",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                StatusLabel(t.status, t.statusText, if (t.status == Status.Error) Icons.Outlined.Block else null)
                if (t.filterOff) StatusLabel(Status.Warning, "Filter off", Icons.Outlined.Keyboard)
            }
        }
    }
}

@Composable
private fun OtherRow(p: dev.duma.android.hal.design.mockups.fake.Plugin) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = clear),
        leadingContent = { IconCircle(if (p.isExternal) Icons.Outlined.Extension else Icons.Outlined.Memory) },
        headlineContent = { Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            when (p.state) {
                PluginState.Experimental -> StatusLabel(Status.Warning, "Experimental", Icons.Outlined.Science)
                PluginState.ExperimentalOff -> StatusLabel(Status.Warning, "Experimental · off", Icons.Outlined.Science)
                PluginState.NotSupported -> StatusLabel(Status.Error, "Not supported", Icons.Outlined.Block)
                PluginState.NotConnected -> StatusLabel(Status.Neutral, "Not connected", Icons.Outlined.UsbOff)
                PluginState.Active -> {}
            }
        },
    )
}

@Composable
private fun DevicesGrid(columns: Int, otherSpan: Int, selectedId: String?, modifier: Modifier = Modifier) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { ServiceStrip() }
        item(span = { GridItemSpan(maxLineSpan) }) { SectionHeader("Devices", top = 8.dp, horizontal = 0.dp) }
        items(tiles) { DeviceTile(it, selected = it.id == selectedId) }
        item(span = { GridItemSpan(maxLineSpan) }) { SectionHeader("Other hardware", top = 8.dp, horizontal = 0.dp) }
        items(otherHardware, span = { GridItemSpan(otherSpan) }) { OtherRow(it) }
    }
}

// ------------------------------------------------------------------ S2-01 phone

@Composable
fun DevicesPhoneScreen() {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Scaffold(
            modifier = Modifier.weight(1f),
            topBar = {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Devices"); DevBadge()
                        }
                    },
                    actions = {
                        IconButton(onClick = {}) { Icon(Icons.AutoMirrored.Outlined.List, "All plugins") }
                        IconButton(onClick = {}) { Icon(Icons.Outlined.Settings, "Settings") }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                )
            },
            containerColor = MaterialTheme.colorScheme.surface,
        ) { pad -> DevicesGrid(columns = 2, otherSpan = 2, selectedId = null, Modifier.padding(pad)) }
        NavigationBar {
            SDest.entries.forEach { d ->
                NavigationBarItem(selected = d == SDest.Devices, onClick = {}, icon = { Icon(d.icon, null) }, label = { Text(d.label) })
            }
        }
    }
}

// ------------------------------------------------------------------ S2-02 FLEX 3 supporting pane

@Composable
fun DevicesSupportingPaneScreen() {
    Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        NavigationRail(
            header = {
                Column(Modifier.padding(top = 12.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BrandTile(48.dp); DevBadge()
                }
            },
        ) {
            SDest.entries.forEach { d ->
                NavigationRailItem(selected = d == SDest.Devices, onClick = {}, icon = { Icon(d.icon, null) }, label = { Text(d.label) })
            }
        }
        Scaffold(
            modifier = Modifier.weight(1f),
            topBar = {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Devices"); DevBadge()
                        }
                    },
                    actions = {
                        IconButton(onClick = {}) { Icon(Icons.AutoMirrored.Outlined.List, "All plugins") }
                        IconButton(onClick = {}) { Icon(Icons.Outlined.Settings, "Settings") }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                )
            },
            containerColor = MaterialTheme.colorScheme.surface,
        ) { pad -> DevicesGrid(columns = 4, otherSpan = 2, selectedId = "printer", Modifier.padding(pad)) }
        Surface(Modifier.width(480.dp).fillMaxHeight(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            DevicePane()
        }
    }
}

@Composable
private fun DevicePane() {
    val provs = FakeData.printerProviders
    val order = provs.filter { it.state != ProviderState.NotSupported }
    val unsupported = provs.filter { it.state == ProviderState.NotSupported }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 16.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Outlined.Print, null, Modifier.size(40.dp).padding(top = 2.dp))
                Column(Modifier.weight(1f)) {
                    Text("Printer", style = MaterialTheme.typography.headlineSmall)
                    Text("printer · v1", style = HalType.monoBody, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = {}) { Icon(Icons.Outlined.Close, "Close") }
            }
        }
        item {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatusLabel(Status.Ok, "Ready")
                Text("3 of 5 providers ready", style = MaterialTheme.typography.bodyMedium)
            }
        }
        item { SectionHeader("Used for printing", top = 8.dp) }
        item {
            Text(
                "Apps print on the first one that is on and connected.",
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        order.forEachIndexed { i, p -> item { ProviderRow(p, first = i == 0, last = i == order.lastIndex) } }
        item { SectionHeader("Not supported on this device") }
        unsupported.forEach { p -> item { ProviderRow(p, first = true, last = true) } }
        item {
            ListItem(
                colors = ListItemDefaults.colors(containerColor = clear),
                leadingContent = { Icon(Icons.Outlined.Code, null) },
                headlineContent = { Text("API reference") },
                supportingContent = { Text("5 methods · escpos, tspl, zpl, image, cut") },
                trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
            )
        }
    }
}
