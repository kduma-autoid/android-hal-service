@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.design.mockups.ui.round9

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.design.mockups.ui.components.DevBadge
import dev.duma.android.hal.design.mockups.ui.components.IconCircle
import dev.duma.android.hal.design.mockups.ui.components.ListDetailRow
import dev.duma.android.hal.design.mockups.ui.components.ScrimOverlay
import dev.duma.android.hal.design.mockups.ui.components.SectionHeader

enum class SettingsGroup(val title: String, val summary: String, val icon: ImageVector, val dev: Boolean = false) {
    Device("Urządzenie i uprawnienia", "Wszystko przyznane", Icons.Outlined.PhoneAndroid),
    Security("Bezpieczeństwo", "Super: wył. · Klucz: wył.", Icons.Outlined.Shield),
    Widget("Widżet i kafel", "Prośby na widżecie: wł.", Icons.Outlined.Widgets),
    Developer("Dla programistów", "Port 8400 · tylko lokalne", Icons.Outlined.Code, dev = true),
    About("O aplikacji", "0.0.14-ui-preview8 (24)", Icons.Outlined.Info),
}

/** R9-07: phone, five groups with a state summary on each row. */
@Composable
fun SettingsHubPhone() {
    Scaffold(topBar = { R9TopBar("Ustawienia", dev = false, back = true, settings = false) }, containerColor = MaterialTheme.colorScheme.surface) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) { GroupList(selected = null) }
    }
}

/** R9-08 / R9-10 background: two panes, group list | selected group. */
@Composable
fun SettingsTwoPane(selected: SettingsGroup) {
    Scaffold(topBar = { R9TopBar("Ustawienia", dev = false, back = true, settings = false) }, containerColor = MaterialTheme.colorScheme.surface) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            ListDetailRow(
                list = { Column(Modifier.fillMaxSize()) { GroupList(selected) } },
                detail = {
                    when (selected) {
                        SettingsGroup.Security -> SecurityDetail()
                        SettingsGroup.Developer -> DeveloperDetail()
                        else -> Box(Modifier.fillMaxSize())
                    }
                },
            )
        }
    }
}

@Composable
private fun GroupList(selected: SettingsGroup?) {
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SettingsGroup.entries.forEach { g ->
            val sel = g == selected
            ListItem(
                modifier = if (sel) Modifier.padding(horizontal = 8.dp).clip(MaterialTheme.shapes.large) else Modifier,
                colors = ListItemDefaults.colors(containerColor = if (sel) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent),
                leadingContent = {
                    if (sel) IconCircle(g.icon, container = MaterialTheme.colorScheme.surface, content = MaterialTheme.colorScheme.onSurface)
                    else Icon(g.icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                },
                headlineContent = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(g.title, Modifier.weight(1f, fill = false))
                        if (g.dev) DevBadge()
                    }
                },
                supportingContent = { Text(g.summary) },
                trailingContent = if (selected == null) ({ Icon(Icons.Outlined.ChevronRight, null) }) else null,
            )
        }
    }
}

@Composable
private fun SecurityDetail() {
    Column(Modifier.fillMaxSize().padding(start = 8.dp).verticalScroll(rememberScrollState())) {
        Text("Bezpieczeństwo", Modifier.padding(16.dp), style = MaterialTheme.typography.headlineSmall)
        SectionHeader("Prośby o dostęp", top = 8.dp)
        PolicySwitchRow(SUPER_TITLE, SUPER_BODY, Icons.Outlined.AdminPanelSettings)
        SectionHeader("Klucz urządzenia")
        PolicySwitchRow(KEY_TITLE, KEY_BODY, Icons.Outlined.Key)
    }
}

@Composable
private fun DeveloperDetail() {
    Column(Modifier.fillMaxSize().padding(start = 8.dp).verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Dla programistów", style = MaterialTheme.typography.headlineSmall)
            DevBadge()
        }
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text("Ustawienia serwera") },
            supportingContent = { Text("Port 8400 · tylko lokalne") },
            trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
        )
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text("Dokumentacja API") },
            supportingContent = { Text("Otwiera opis API w przeglądarce") },
            trailingContent = { Icon(Icons.Outlined.OpenInNew, null) },
        )
    }
}

@Composable
private fun ServerForm() {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = { Checkbox(checked = false, onCheckedChange = null) },
            headlineContent = { Text("Użyj własnego portu") },
            supportingContent = { Text("Domyślnie 8400") },
        )
        OutlinedTextField(
            value = "8400", onValueChange = {}, enabled = false, label = { Text("Port") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = { Checkbox(checked = false, onCheckedChange = null) },
            headlineContent = { Text("Zezwalaj na połączenia z sieci") },
            supportingContent = { Text("Inne urządzenia w tej sieci będą mogły się połączyć.") },
        )
        Text(
            "Zapis restartuje serwer. Aplikacje stracą połączenie na kilka sekund.",
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** R9-09: full-screen dialog on a phone: close, title, Save (disabled until something changes). */
@Composable
fun ServerSettingsFullScreen() {
    Scaffold(
        topBar = {
            R9TopBar(
                "Ustawienia serwera", close = true, settings = false, compactTitle = true,
                action = { TextButton(onClick = {}, enabled = false) { Text("Zapisz") } },
            )
        },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { pad -> Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())) { ServerForm() } }
}

/** R9-10: 560dp dialog on a scrim above Settings > Dla programistów. */
@Composable
fun ServerSettingsDialogTablet() {
    Box(Modifier.fillMaxSize()) {
        SettingsTwoPane(SettingsGroup.Developer)
        ScrimOverlay {
            Surface(
                Modifier.width(560.dp), shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = 6.dp,
            ) {
                Column(Modifier.padding(vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Ustawienia serwera", style = MaterialTheme.typography.headlineSmall)
                        DevBadge()
                    }
                    ServerForm()
                    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        TextButton(onClick = {}) { Text("Anuluj") }
                        TextButton(onClick = {}) { Text("Zapisz i uruchom ponownie") }
                    }
                }
            }
        }
    }
}
