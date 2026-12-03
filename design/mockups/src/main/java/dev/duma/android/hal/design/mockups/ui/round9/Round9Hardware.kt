@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.design.mockups.ui.round9

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Schema
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Scale
import androidx.compose.material.icons.outlined.UsbOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.design.mockups.ui.components.IconCircle
import dev.duma.android.hal.design.mockups.ui.components.SectionHeader
import dev.duma.android.hal.design.mockups.ui.components.Status
import dev.duma.android.hal.design.mockups.ui.components.StatusLabel
import dev.duma.android.hal.design.mockups.ui.theme.HalType

/** Which Hardware list is rendered. B/C are the recommended pair (R9-04, R9-05); A and CFirst are the alternatives. */
enum class HwVariant { PluginsB, InterfacesC, PluginsA, InterfacesFirst }

@Composable
fun HardwareScreenR9(variant: HwVariant) {
    PlNavFrame(PlNav.Hardware) {
        Scaffold(topBar = { R9TopBar("Sprzęt", running = true) }, containerColor = MaterialTheme.colorScheme.surface) { pad ->
            Column(Modifier.padding(pad)) {
                when (variant) {
                    HwVariant.PluginsB -> {
                        R9Tabs(listOf("Pluginy 25", "Interfejsy 6"), 0)
                        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 4.dp)) { pluginSectionsB() }
                        // The only chip sits under the list (spec 2B), pinned so it is visible without scrolling.
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = false, onClick = {}, label = { Text("Eksperymentalne ${R9Data.EXPERIMENTAL}") })
                        }
                    }
                    HwVariant.InterfacesC -> {
                        R9Tabs(listOf("Pluginy 25", "Interfejsy 6"), 1)
                        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 8.dp)) { interfaceGroups(icons = false) }
                    }
                    HwVariant.PluginsA -> {
                        R9Tabs(listOf("Pluginy 25", "Interfejsy 6"), 0)
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = true, onClick = {}, label = { Text("Na tym urządzeniu 7") },
                                leadingIcon = { Icon(Icons.Outlined.Check, null) },
                            )
                            FilterChip(selected = false, onClick = {}, label = { Text("Można podłączyć 3") })
                            FilterChip(selected = false, onClick = {}, label = { Text("Nie dla tego urządzenia ${R9Data.NOT_SUPPORTED}") })
                            FilterChip(selected = false, onClick = {}, label = { Text("Eksperymentalne ${R9Data.EXPERIMENTAL}") })
                        }
                        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 8.dp)) {
                            R9Data.active.forEach { p -> item { PluginRow(p) } }
                        }
                    }
                    HwVariant.InterfacesFirst -> {
                        R9Tabs(listOf("Interfejsy 6", "Pluginy 25"), 0)
                        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 8.dp)) { interfaceGroups(icons = true) }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.pluginSectionsB() {
    item { SectionHeader("Działa · ${R9Data.active.size}", top = 12.dp) }
    R9Data.active.take(2).forEach { p -> item { PluginRow(p) } }
    item { SectionHeader("Można podłączyć · ${R9Data.connectable.size}", top = 8.dp) }
    R9Data.connectable.forEach { p -> item { PluginRow(p, neutralLabel = "Niepodłączony") } }
    item { CollapsedHeader("Nie dla tego urządzenia · ${R9Data.NOT_SUPPORTED}") }
}

@Composable
private fun CollapsedHeader(text: String) {
    Row(
        Modifier.fillMaxWidth().clickable {}.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Icon(Icons.Outlined.ExpandMore, "Rozwiń", tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Dense list row (76dp for three lines): the 360dp phone budget needs it, ListItem's 12dp padding does not fit. */
@Composable
private fun DenseRow(leading: @Composable () -> Unit, headline: String, lines: @Composable ColumnScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        leading()
        Column(Modifier.weight(1f)) {
            Text(headline, style = MaterialTheme.typography.bodyLarge)
            lines()
        }
    }
}

@Composable
private fun PluginRow(p: R9Plugin, neutralLabel: String? = null) {
    DenseRow({ IconCircle(Icons.Outlined.Memory) }, p.name) {
        if (neutralLabel != null) {
            // Not-connected rows: the id and the neutral label share one line, no meta line.
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(p.id, Modifier.weight(1f), style = HalType.monoSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                StatusLabel(Status.Neutral, neutralLabel, Icons.Outlined.UsbOff)
            }
        } else {
            Text(p.id, style = HalType.monoSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(p.meta, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private class Iface(
    val name: String, val id: String, val icon: ImageVector, val support: String, val available: Boolean,
)

private val interfaces = listOf(
    Iface("Skaner kodów kreskowych", "barcodeScanner", Icons.Outlined.QrCodeScanner, "Sunmi: Scanner (Built In) · 1 z 3 gotowy", true),
    Iface("Demo", "demo", Icons.Outlined.Science, "[Demo] Alpha (uppercase) · 2 z 2 gotowe", true),
    Iface("Czytnik kart magnetycznych", "magneticCardReader", Icons.Outlined.CreditCard, "Podłącz MSR605X: Magnetic Card Reader/Writer", false),
    Iface("Drukarka", "printer", Icons.Outlined.Print, "Nic jej nie dostarcza na tym urządzeniu", false),
    Iface("Waga", "scale", Icons.Outlined.Scale, "Podłącz Dymo M10: USB Scale", false),
    Iface("Światło", "light", Icons.Outlined.Lightbulb, "Podłącz Sunmi: Status Light (FLEX 3)", false),
)

private fun LazyListScope.interfaceGroups(icons: Boolean) {
    item { SectionHeader("Dostępne · 2", top = 12.dp) }
    interfaces.filter { it.available }.forEach { i -> item { InterfaceRow(i, icons) } }
    item { SectionHeader("Niedostępne na tym urządzeniu · 4", top = 16.dp) }
    interfaces.filter { !it.available }.forEach { i -> item { InterfaceRow(i, icons) } }
}

@Composable
private fun InterfaceRow(i: Iface, icons: Boolean) {
    val muted = !i.available
    DenseRow(
        {
            if (muted) IconCircle(
                if (icons) i.icon else Icons.Outlined.Schema,
                container = MaterialTheme.colorScheme.surfaceContainerHigh, content = MaterialTheme.colorScheme.onSurfaceVariant,
            ) else IconCircle(if (icons) i.icon else Icons.Outlined.Schema)
        },
        i.name,
    ) {
        Text(i.id, style = HalType.monoSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(i.support, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
