@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.design.mockups.ui.round9

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.design.mockups.ui.components.BrandTile
import dev.duma.android.hal.design.mockups.ui.components.DevBadge
import dev.duma.android.hal.design.mockups.ui.components.Status
import dev.duma.android.hal.design.mockups.ui.components.StatusLabel
import dev.duma.android.hal.design.mockups.ui.components.isExpanded

/** Round 9 mockups are in Polish, like the app on the owner's devices. */
enum class PlNav(val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    Overview("Przegląd", Icons.Outlined.Dashboard, Icons.Filled.Dashboard),
    Hardware("Sprzęt", Icons.Outlined.Memory, Icons.Filled.Memory),
    Connections("Połączenia", Icons.Outlined.Lan, Icons.Filled.Lan),
    Access("Dostęp", Icons.Outlined.Key, Icons.Filled.Key),
}

/** NavigationBar (compact) or NavigationRail (expanded) with Polish labels. */
@Composable
fun PlNavFrame(selected: PlNav, content: @Composable () -> Unit) {
    if (isExpanded()) {
        Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            NavigationRail(
                header = {
                    Column(
                        Modifier.padding(top = 12.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) { BrandTile(48.dp); DevBadge() }
                },
            ) {
                PlNav.entries.forEach { d ->
                    NavigationRailItem(
                        selected = d == selected, onClick = {}, label = { Text(d.label) },
                        icon = { Icon(if (d == selected) d.selectedIcon else d.icon, null) },
                    )
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight()) { content() }
        }
    } else {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            Box(Modifier.weight(1f)) { content() }
            NavigationBar {
                PlNav.entries.forEach { d ->
                    NavigationBarItem(
                        selected = d == selected, onClick = {}, label = { Text(d.label, maxLines = 1) },
                        icon = { Icon(if (d == selected) d.selectedIcon else d.icon, null) },
                    )
                }
            }
        }
    }
}

/**
 * Top app bar. [running] != null adds the service status chip and Start/Stop button on expanded windows
 * (the status lives in the app bar on tablets).
 */
@Composable
fun R9TopBar(
    title: String,
    dev: Boolean = true,
    compactTitle: Boolean = false,
    back: Boolean = false,
    close: Boolean = false,
    settings: Boolean = true,
    running: Boolean? = null,
    action: (@Composable () -> Unit)? = null,
) {
    TopAppBar(
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    style = if (compactTitle) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                )
                if (dev) DevBadge()
            }
        },
        navigationIcon = {
            if (back) IconButton(onClick = {}) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Wstecz") }
            if (close) IconButton(onClick = {}) { Icon(Icons.Outlined.Close, "Zamknij") }
        },
        actions = {
            if (running != null && isExpanded()) {
                if (running) {
                    StatusLabel(Status.Ok, "Działa")
                    OutlinedButton(onClick = {}, Modifier.padding(horizontal = 8.dp)) {
                        Icon(Icons.Outlined.Stop, null, Modifier.size(18.dp)); Text("Zatrzymaj", Modifier.padding(start = 8.dp))
                    }
                } else {
                    StatusLabel(Status.Neutral, "Zatrzymany", Icons.Outlined.Stop)
                    Button(onClick = {}, Modifier.padding(horizontal = 8.dp)) {
                        Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp)); Text("Uruchom serwis", Modifier.padding(start = 8.dp))
                    }
                }
            }
            action?.invoke()
            if (settings) IconButton(onClick = {}) { Icon(Icons.Outlined.Settings, "Ustawienia") }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
    )
}

/** Tabs with counts, e.g. `Pluginy 25 | Interfejsy 6`. */
@Composable
fun R9Tabs(labels: List<String>, selected: Int) {
    PrimaryTabRow(selectedTabIndex = selected, containerColor = MaterialTheme.colorScheme.surface) {
        labels.forEachIndexed { i, l ->
            Tab(
                selected = i == selected, onClick = {}, text = { Text(l, maxLines = 1) },
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Real-device plugin rows (screenshots a0855c7a, f0e1fcaf): 25 plugins, 7 active, 3 not connected, 7 not supported, 8 experimental. */
data class R9Plugin(val name: String, val id: String, val meta: String, val hint: String? = null)

object R9Data {
    /** Only the three not-connected and two not-supported names are known from the screenshots; the active seven are plausible. */
    val active = listOf(
        R9Plugin("Sunmi: Scanner (Built In)", "sunmi.scanner.inner", "v1 · Wbudowany · 2 metody, 1 zdarzenie"),
        R9Plugin("[Demo] Alpha (uppercase)", "demo.alpha", "v1 · Wbudowany · 3 metody, 1 zdarzenie"),
        R9Plugin("[Demo] Beta (reverse)", "demo.beta", "v1 · Wbudowany · 3 metody, 1 zdarzenie"),
        R9Plugin("Sunmi: Card Reader", "sunmi.card", "v1 · Wbudowany · 3 metody, 2 zdarzenia"),
        R9Plugin("Sunmi: Device Info", "sunmi.device", "v1 · Wbudowany · 1 metoda"),
        R9Plugin("Sunmi: Printer", "sunmi.printer", "v1 · Wbudowany · 4 metody, 2 zdarzenia"),
        R9Plugin("Sunmi: Network Config", "sunmi.network", "v1 · Wbudowany · 1 metoda"),
    )
    val connectable = listOf(
        R9Plugin("Dymo M10: USB Scale", "dymo.m10", "v1 · Wbudowany · 2 metody, 4 zdarzenia"),
        R9Plugin("MSR605X: Magnetic Card Reader/Writer", "msr605x", "v1 · Wbudowany · 17 metod, 3 zdarzenia"),
        R9Plugin("Sunmi: Status Light (FLEX 3)", "sunmi.statuslight", "v1 · Wbudowany · 4 metody"),
    )
    const val NOT_SUPPORTED = 7
    const val EXPERIMENTAL = 8
}

/** Polish plural: 1 form, 2-4 few form, otherwise many form (12-14 are "many"). */
fun pl(n: Int, one: String, few: String, many: String): String {
    val form = when {
        n == 1 -> one
        n % 10 in 2..4 && n % 100 !in 12..14 -> few
        else -> many
    }
    return "$n $form"
}
