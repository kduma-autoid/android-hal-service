@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.design.mockups.ui.spikes.s1

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CellTower
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.Schema
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.design.mockups.fake.FakeData
import dev.duma.android.hal.design.mockups.ui.components.BrandTile
import dev.duma.android.hal.design.mockups.ui.components.DevBadge
import dev.duma.android.hal.design.mockups.ui.components.IconCircle
import dev.duma.android.hal.design.mockups.ui.components.SectionHeader
import dev.duma.android.hal.design.mockups.ui.components.Status
import dev.duma.android.hal.design.mockups.ui.components.StatusLabel
import dev.duma.android.hal.design.mockups.ui.theme.HalTheme
import dev.duma.android.hal.design.mockups.ui.theme.HalType

private val clear = Color.Transparent

// ------------------------------------------------------------------ list content shared by phone and two-pane

@Composable
private fun StatusCardCompact(narrow: Boolean = false) {
    val h = HalTheme.colors
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = h.successContainer, contentColor = h.onSuccessContainer),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.CheckCircle, null, Modifier.size(32.dp))
            Column(Modifier.weight(1f)) {
                Text("Running", style = MaterialTheme.typography.titleLarge)
                if (narrow) Text(FakeData.LOCAL_ADDRESS, style = HalType.monoSmall)
                else Row {
                    Text("Listening on ", style = MaterialTheme.typography.bodyMedium)
                    Text(FakeData.LOCAL_ADDRESS, style = HalType.monoBody)
                }
            }
            OutlinedButton(
                onClick = {},
                colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = h.onSuccessContainer),
                border = androidx.compose.foundation.BorderStroke(1.dp, h.onSuccessContainer),
            ) { Text("Stop") }
        }
    }
}

private data class Row1(
    val id: String,
    val icon: ImageVector,
    val title: String,
    val supporting: String,
    val dev: Boolean = false,
    val trailing: (@Composable () -> Unit)? = null,
)

@Composable
private fun SettingsRow(r: Row1, selected: Boolean, oneLine: Boolean) {
    ListItem(
        modifier = if (selected) Modifier.padding(horizontal = 8.dp).clip(MaterialTheme.shapes.large) else Modifier,
        colors = ListItemDefaults.colors(containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else clear),
        leadingContent = { Icon(r.icon, null) },
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(r.title)
                if (r.dev) DevBadge()
            }
        },
        supportingContent = { Text(r.supporting, maxLines = if (oneLine) 1 else 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
        trailingContent = r.trailing,
    )
}

@Composable
private fun AttentionRow(title: String, body: String, oneLine: Boolean) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = clear),
        leadingContent = { Icon(Icons.Outlined.Warning, null, tint = HalTheme.colors.warning) },
        headlineContent = { Text(title) },
        supportingContent = { Text(body, maxLines = if (oneLine) 1 else 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
        trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
    )
}

private val groups: List<Pair<String, List<Row1>>> = listOf(
    "Service" to listOf(
        Row1("connections", Icons.Outlined.Lan, "Connections", "${FakeData.WS_URL} · 6 of 7 transports on"),
        Row1("broadcast", Icons.Outlined.CellTower, "Broadcast events", "Off · 3 events selected"),
        Row1("server", Icons.Outlined.Tune, "Server settings", "Port 8400 · Local only", dev = true),
    ),
    "Hardware" to listOf(
        Row1("plugins", Icons.Outlined.Memory, "Plugins", "11 active · 4 with issues · 2 experimental"),
        Row1("interfaces", Icons.Outlined.Schema, "Interfaces", "6 interfaces · 1 without a provider"),
    ),
    "Access" to listOf(
        Row1("tokens", Icons.Outlined.Key, "Tokens", "4 active · 1 with full access"),
        Row1("requests", Icons.Outlined.AdminPanelSettings, "Access requests", "Super permissions: allowed"),
        Row1("devicekey", Icons.Outlined.Password, "Device key", "On"),
    ),
    "This device" to listOf(
        Row1("notifications", Icons.Outlined.Notifications, "Notifications", "Allowed"),
        Row1("overlay", Icons.Outlined.Layers, "Show over other apps", "Allowed"),
        Row1("keyboard", Icons.Outlined.Keyboard, "Keyboard filter", "Off", trailing = { StatusLabel(Status.Warning, "Off") }),
        Row1("about", Icons.Outlined.Info, "About", "Version ${FakeData.VERSION} · Generic · Development"),
    ),
)

private fun androidx.compose.foundation.lazy.LazyListScope.listBody(selectedId: String?, horizontal: androidx.compose.ui.unit.Dp, narrow: Boolean = false) {
    item { Column(Modifier.padding(horizontal = horizontal)) { StatusCardCompact(narrow) } }
    item { SectionHeader("Needs attention", horizontal = horizontal) }
    item { AttentionRow("Keyboard filter is off", "MSR605X Card Reader/Writer and 1 more may type into other apps.", narrow) }
    item { AttentionRow("No provider for \"light\"", "Apps calling light.* will fail.", narrow) }
    groups.forEach { (title, rows) ->
        item { SectionHeader(title, horizontal = horizontal) }
        rows.forEach { r -> item { SettingsRow(r, selected = r.id == selectedId, oneLine = narrow) } }
    }
}

// ------------------------------------------------------------------ S1-01 phone

@Composable
fun SettingsHomeScreen() {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("HAL Service")
                        DevBadge()
                    }
                },
                scrollBehavior = scroll,
                colors = TopAppBarDefaults.largeTopAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(bottom = 16.dp)) {
            listBody(selectedId = null, horizontal = 16.dp)
        }
    }
}

// ------------------------------------------------------------------ S1-02 two-pane pos

@Composable
fun SettingsTwoPaneScreen() {
    Row(Modifier.fillMaxSize()) {
        Surface(Modifier.width(360.dp).fillMaxHeight(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column {
                Row(
                    Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("HAL Service", style = MaterialTheme.typography.titleLarge)
                    DevBadge()
                }
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                    listBody(selectedId = "interfaces", horizontal = 16.dp, narrow = true)
                }
            }
        }
        androidx.compose.foundation.layout.Box(
            Modifier.width(1.dp).fillMaxHeight().androidxBg(MaterialTheme.colorScheme.outlineVariant),
        )
        Surface(Modifier.weight(1f).fillMaxHeight(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(24.dp).widthIn(max = 840.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Interfaces", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Contracts that several plugins can implement. The top provider that is on and ready handles calls.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                FakeData.interfaces.sortedWith(compareBy({ it.ready > 0 }, { it.name })).forEach { i ->
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = clear),
                        leadingContent = { IconCircle(Icons.Outlined.Schema) },
                        headlineContent = { Text(i.name) },
                        supportingContent = {
                            Column {
                                Text(i.id, style = HalType.monoSmall)
                                Text(
                                    (i.defaultProvider?.let { "Default: $it · " } ?: "") +
                                        "${i.ready} of ${if (i.total == 1) "1 provider" else "${i.total} providers"} ready",
                                )
                            }
                        },
                        trailingContent = if (i.ready == 0) ({ StatusLabel(Status.Error, "No provider", Icons.Outlined.Block) }) else null,
                    )
                }
            }
        }
    }
}

private fun Modifier.androidxBg(c: Color) = this.then(Modifier.background(c))
