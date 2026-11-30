@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.duma.android.hal.design.mockups.ui.v2

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.design.mockups.fake.FakeData
import dev.duma.android.hal.design.mockups.fake.Provider
import dev.duma.android.hal.design.mockups.fake.ProviderState
import dev.duma.android.hal.design.mockups.ui.components.BrandTile
import dev.duma.android.hal.design.mockups.ui.components.CopyableRow
import dev.duma.android.hal.design.mockups.ui.components.DevBadge
import dev.duma.android.hal.design.mockups.ui.components.IconCircle
import dev.duma.android.hal.design.mockups.ui.components.NavDest
import dev.duma.android.hal.design.mockups.ui.components.SectionHeader
import dev.duma.android.hal.design.mockups.ui.components.Status
import dev.duma.android.hal.design.mockups.ui.components.StatusLabel
import dev.duma.android.hal.design.mockups.ui.components.isExpanded
import dev.duma.android.hal.design.mockups.ui.screens.ProviderRow
import dev.duma.android.hal.design.mockups.ui.theme.HalTheme
import dev.duma.android.hal.design.mockups.ui.theme.HalType

private val clear = Color.Transparent

/** interfaceId -> icon (fable-v2.md 0.2); unknown -> schema. */
fun deviceIcon(id: String): ImageVector = when (id) {
    "printer" -> Icons.Outlined.Print
    "barcodeScanner" -> Icons.Outlined.QrCodeScanner
    "magneticCardReader" -> Icons.Outlined.CreditCard
    "scale" -> Icons.Outlined.Scale
    "light" -> Icons.Outlined.Lightbulb
    "demo" -> Icons.Outlined.Science
    else -> Icons.Outlined.Schema
}

// ------------------------------------------------------------------ navigation with badges

/** Badge on a destination: null = none, "" = dot, otherwise a number. */
typealias NavBadges = Map<NavDest, String?>

@Composable
fun V2NavFrame(selected: NavDest, badges: NavBadges, content: @Composable () -> Unit) {
    @Composable
    fun Ic(d: NavDest) {
        val icon = @Composable { Icon(if (d == selected) d.selectedIcon else d.icon, null) }
        when (val b = badges[d]) {
            null -> icon()
            "" -> BadgedBox(badge = { Badge() }) { icon() }
            else -> BadgedBox(badge = { Badge { Text(b) } }) { icon() }
        }
    }
    if (isExpanded()) {
        Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            NavigationRail(
                header = {
                    Column(Modifier.padding(top = 12.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        BrandTile(48.dp); DevBadge()
                    }
                },
            ) {
                NavDest.entries.forEach { d ->
                    NavigationRailItem(selected = d == selected, onClick = {}, icon = { Ic(d) }, label = { Text(d.label) })
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight()) { content() }
        }
    } else {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            Box(Modifier.weight(1f)) { content() }
            NavigationBar {
                NavDest.entries.forEach { d ->
                    NavigationBarItem(selected = d == selected, onClick = {}, icon = { Ic(d) }, label = { Text(d.label) })
                }
            }
        }
    }
}

/** App bar: compact = title + DEV + settings; expanded = + StatusLabel(Running) + Stop (0.3). */
@Composable
fun V2TopBar(title: String, showDev: Boolean, back: Boolean = false, leadingIcon: ImageVector? = null, hideDevWhenWide: Boolean = false) {
    val wide = isExpanded()
    TopAppBar(
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (leadingIcon != null) Icon(leadingIcon, null, Modifier.size(24.dp))
                Text(title, maxLines = 1)
                if (showDev && !(wide && hideDevWhenWide)) DevBadge()
            }
        },
        navigationIcon = { if (back) IconButton(onClick = {}) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } },
        actions = {
            if (wide) {
                StatusLabel(Status.Ok, "Running")
                OutlinedButton(onClick = {}, Modifier.padding(horizontal = 8.dp)) {
                    Icon(Icons.Outlined.Stop, null, Modifier.size(18.dp)); Text("Stop", Modifier.padding(start = 8.dp))
                }
            }
            if (!back) IconButton(onClick = {}) { Icon(Icons.Outlined.Settings, "Settings") }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
    )
}

// ------------------------------------------------------------------ Overview cards

/** "Needs attention": every row is a link with a chevron, no buttons (0.1). */
@Composable
fun V2AttentionCard(modifier: Modifier = Modifier) {
    OutlinedCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(bottom = 4.dp)) {
            SectionHeader("Needs attention", top = 16.dp)
            linkRow("Keyboard filter is off", "MSR605X Card Reader/Writer and 1 more may type into other apps.")
            linkRow("Light has no working provider", "Sunmi Status Light is not connected. Apps calling light.* will fail.")
        }
    }
}

@Composable
private fun linkRow(title: String, body: String) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = clear),
        leadingContent = { Icon(Icons.Outlined.Warning, null, tint = HalTheme.colors.warning) },
        headlineContent = { Text(title) },
        supportingContent = { Text(body) },
        trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
    )
}

@Composable
fun V2ConnectCard(showListening: Boolean, modifier: Modifier = Modifier) {
    OutlinedCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(bottom = 4.dp)) {
            SectionHeader("Connect", top = 16.dp)
            if (showListening) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text("Listening on ", style = MaterialTheme.typography.bodyMedium)
                    Text(FakeData.LOCAL_ADDRESS, style = HalType.monoBody)
                }
            }
            CopyableRow("WebSocket", FakeData.WS_URL)
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            CopyableRow("HTTP API", FakeData.HTTP_URL)
        }
    }
}

data class SummaryRow(val icon: ImageVector, val title: String, val body: String)

val pluginsSummary = SummaryRow(
    Icons.Outlined.Memory, "Plugins", "11 active · 2 experimental · 2 not connected · 2 not supported",
)
val interfacesSummary = SummaryRow(Icons.Outlined.Schema, "Interfaces", "5 of 6 ready · Light has no provider")
val accessSummary = SummaryRow(Icons.Outlined.Key, "Access", "4 tokens · 1 with full access")
val connectionsSummary = SummaryRow(Icons.Outlined.Lan, "Connections", "6 of 7 transports on · Broadcast off")

@Composable
fun V2SummaryCard(rows: List<SummaryRow>, modifier: Modifier = Modifier) {
    OutlinedCard(modifier.fillMaxWidth()) {
        Column {
            rows.forEachIndexed { i, r ->
                if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = clear),
                    leadingContent = { Icon(r.icon, null) },
                    headlineContent = { Text(r.title) },
                    supportingContent = { Text(r.body) },
                    trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
                )
            }
        }
    }
}

/** Interfaces shown as named devices (icon in a circle, name, default provider, readiness). */
@Composable
fun V2InterfacesCard(modifier: Modifier = Modifier) {
    OutlinedCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(bottom = 4.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Interfaces", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                TextButton(onClick = {}) { Text("See all") }
            }
            FakeData.interfaces.sortedWith(compareBy({ it.ready > 0 }, { it.name })).forEach { i ->
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = clear),
                    leadingContent = { IconCircle(deviceIcon(i.id)) },
                    headlineContent = { Text(i.name, maxLines = 1) },
                    supportingContent = {
                        Text(
                            if (i.ready == 0) "Sunmi Status Light · not connected"
                            else "${i.defaultProvider} · ${i.ready} of ${i.total} ready",
                            maxLines = 2,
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

// ------------------------------------------------------------------ provider screens

/** "Defined by interface.printer" line. */
@Composable
fun DefinedBy(interfaceId: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Defined by ", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = {}, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("interface.$interfaceId", style = HalType.monoBody) }
    }
}

@Composable
fun V2ProviderRows() {
    val provs = FakeData.printerProviders
    val order = provs.filter { it.state != ProviderState.NotSupported }
    order.forEachIndexed { i, p -> ProviderRow(p, first = i == 0, last = i == order.lastIndex) }
}

@Composable
fun V2UnsupportedRows() {
    FakeData.printerProviders.filter { it.state == ProviderState.NotSupported }.forEach { p ->
        ListItem(
            colors = ListItemDefaults.colors(containerColor = clear),
            headlineContent = { Text(p.name) },
            supportingContent = { Text(p.id, style = HalType.monoSmall) },
            trailingContent = { StatusLabel(Status.Error, "Not supported", Icons.Outlined.Block) },
        )
    }
}
