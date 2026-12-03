@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.design.mockups.ui.round9

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoMode
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Error
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.design.mockups.ui.components.CenteredColumn
import dev.duma.android.hal.design.mockups.ui.components.SectionHeader
import dev.duma.android.hal.design.mockups.ui.components.isExpanded
import dev.duma.android.hal.design.mockups.ui.theme.HalTheme
import dev.duma.android.hal.design.mockups.ui.theme.HalType

private val clear = Color.Transparent

/** What the stopped Overview shows (1A recommended, 1B and 1C alternatives; [A] with unexpected = error tone). */
enum class StoppedVariant { A, AUnexpected, B, C }

@Composable
fun OverviewStoppedScreen(variant: StoppedVariant = StoppedVariant.A) {
    PlNavFrame(PlNav.Overview) {
        Scaffold(topBar = { R9TopBar("HAL Service", running = false) }, containerColor = MaterialTheme.colorScheme.surface) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                when (variant) {
                    StoppedVariant.B -> StoppedCardVariant()
                    else -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                        StoppedHero(
                            unexpected = variant == StoppedVariant.AUnexpected,
                            autostartContext = variant == StoppedVariant.C,
                            modifier = Modifier.widthIn(max = 480.dp),
                        )
                    }
                }
            }
        }
    }
}

/** 1A: one centred empty state; icon 64dp in a 96dp circle, filled 56dp button, cause and time underneath. */
@Composable
fun StoppedHero(unexpected: Boolean, autostartContext: Boolean, modifier: Modifier = Modifier) {
    val s = MaterialTheme.colorScheme
    val circle = s.surfaceContainerHigh
    val iconTint = if (unexpected) s.error else s.onSurfaceVariant
    Column(
        modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(96.dp).background(circle, CircleShape), Alignment.Center) {
            Icon(if (unexpected) Icons.Outlined.Error else Icons.Outlined.Stop, null, Modifier.size(64.dp), tint = iconTint)
        }
        Text(
            if (unexpected) "Serwis zatrzymał się nieoczekiwanie" else "Serwis jest zatrzymany",
            style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            "Aplikacje nie mają dostępu do sprzętu, dopóki go nie uruchomisz.",
            style = MaterialTheme.typography.bodyMedium, color = s.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        if (unexpected) {
            Text(
                "Address already in use: 127.0.0.1:8400", style = HalType.monoSmall, color = s.error,
                textAlign = TextAlign.Center,
            )
        }
        Button(onClick = {}, Modifier.padding(top = 8.dp).heightIn(min = 56.dp).widthIn(min = 220.dp)) {
            Icon(Icons.Outlined.PlayArrow, null, Modifier.size(20.dp))
            Text("Uruchom serwis", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge)
        }
        if (unexpected) {
            TextButton(onClick = {}) { Text("Raport diagnostyczny"); Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp)) }
            Text("Dziś o 08:52", style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant)
        } else {
            Text("Zatrzymany przez Ciebie dziś o 16:12", style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        Text(
            "Po restarcie urządzenia uruchomi się sam.", style = MaterialTheme.typography.bodySmall,
            color = s.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        if (autostartContext) AutostartContext()
    }
}

/** 1C: extra information block under the button. */
@Composable
private fun ColumnScope.AutostartContext() {
    HorizontalDivider(Modifier.padding(top = 12.dp))
    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Icon(Icons.Outlined.AutoMode, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Autostart", style = MaterialTheme.typography.titleSmall)
            Text(
                "Serwis uruchamia się sam: po restarcie urządzenia · po aktualizacji aplikacji.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    TextButton(onClick = {}) { Text("Dlaczego się zatrzymał?"); Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp)) }
}

/** 1B: status card stays on top, list of what still makes sense below it. */
@Composable
private fun StoppedCardVariant() {
    val s = MaterialTheme.colorScheme
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = s.surfaceContainerHighest, contentColor = s.onSurface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Stop, null, Modifier.size(40.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Zatrzymany", style = MaterialTheme.typography.headlineSmall)
                            Text("Aplikacje nie mają dostępu do sprzętu, dopóki nie uruchomisz serwisu.", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Button(onClick = {}) {
                            Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp)); Text("Uruchom serwis", Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        }
        item {
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(bottom = 4.dp)) {
                    SectionHeader("Ostatnio", top = 16.dp)
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = clear),
                        leadingContent = { Icon(Icons.Outlined.Lan, null) },
                        headlineContent = { Text("Port 8400 · 25 pluginów") },
                        supportingContent = { Text("Ostatni znany stan, dziś o 16:12") },
                    )
                }
            }
        }
        item {
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(bottom = 4.dp)) {
                    SectionHeader("Dostępne bez serwisu", top = 16.dp)
                    linkRow(Icons.Outlined.Key, "Tokeny", "Brak aktywnych tokenów")
                    linkRow(Icons.Outlined.Shield, "Bezpieczeństwo", "Super: wył. · Klucz: wył.")
                    linkRow(Icons.Outlined.Description, "Raport diagnostyczny", "Skopiuj lub udostępnij stan urządzenia")
                }
            }
        }
    }
}

@Composable
private fun linkRow(icon: ImageVector, title: String, body: String) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = clear),
        leadingContent = { Icon(icon, null) },
        headlineContent = { Text(title) },
        supportingContent = { Text(body) },
        trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
    )
}

/** R9-03: running Overview after the new severity model, with the demo row (6A) and the hardware summary. */
@Composable
fun OverviewRunningScreen() {
    val h = HalTheme.colors
    PlNavFrame(PlNav.Overview) {
        Scaffold(topBar = { R9TopBar("HAL Service", running = true) }, containerColor = MaterialTheme.colorScheme.surface) { pad ->
            val content: @Composable () -> Unit = {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = h.successContainer, contentColor = h.onSuccessContainer)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.CheckCircle, null, Modifier.size(40.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("Działa", style = MaterialTheme.typography.headlineSmall)
                                    Row {
                                        Text("Nasłuchuje na ", style = MaterialTheme.typography.bodyMedium)
                                        Text("127.0.0.1:8400", style = HalType.monoBody)
                                    }
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                OutlinedButton(
                                    onClick = {},
                                    colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = h.onSuccessContainer),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, h.onSuccessContainer),
                                ) { Icon(Icons.Outlined.Stop, null, Modifier.size(18.dp)); Text("Stop", Modifier.padding(start = 8.dp)) }
                            }
                        }
                    }
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(bottom = 4.dp)) {
                            SectionHeader("Połącz", top = 8.dp)
                            urlRow("WebSocket", "ws://127.0.0.1:8400/ws")
                            urlRow("HTTP API", "http://127.0.0.1:8400/api")
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = clear),
                                leadingContent = { Icon(Icons.Outlined.OpenInNew, null, tint = MaterialTheme.colorScheme.primary) },
                                headlineContent = { Text("Wypróbuj w demo") },
                                supportingContent = { Text("hal.duma.dev") },
                                trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
                            )
                        }
                    }
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Column {
                            compactSummary(Icons.Outlined.Memory, "Sprzęt", "2 z 6 interfejsów dostępne · 7 pluginów działa")
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                            compactSummary(Icons.Outlined.Key, "Dostęp", "Brak tokenów")
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                            compactSummary(Icons.Outlined.Lan, "Połączenia", "WebSocket i HTTP REST")
                        }
                    }
                }
            }
            if (isExpanded()) {
                CenteredColumn(560.dp, Modifier.padding(pad)) { Box(Modifier.padding(16.dp)) { content() } }
            } else Box(Modifier.padding(pad).padding(horizontal = 16.dp, vertical = 8.dp)) { content() }
        }
    }
}

@Composable
private fun urlRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = HalType.monoBody)
        }
        IconButton(onClick = {}) { Icon(Icons.Outlined.ContentCopy, "Kopiuj $label") }
    }
}

@Composable
private fun compactSummary(icon: ImageVector, title: String, body: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(icon, null)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Outlined.ChevronRight, null)
    }
}
