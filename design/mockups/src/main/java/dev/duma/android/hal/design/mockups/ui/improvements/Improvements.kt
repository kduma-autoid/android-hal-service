@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.duma.android.hal.design.mockups.ui.improvements

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.duma.android.hal.design.mockups.fake.FakeData
import dev.duma.android.hal.design.mockups.fake.GrantRequest
import dev.duma.android.hal.design.mockups.ui.components.Banner
import dev.duma.android.hal.design.mockups.ui.components.CenteredColumn
import dev.duma.android.hal.design.mockups.ui.components.CodeBlock
import dev.duma.android.hal.design.mockups.ui.components.CopyableRow
import dev.duma.android.hal.design.mockups.ui.components.LabeledValue
import dev.duma.android.hal.design.mockups.ui.components.NavDest
import dev.duma.android.hal.design.mockups.ui.components.ScrimOverlay
import dev.duma.android.hal.design.mockups.ui.components.SectionHeader
import dev.duma.android.hal.design.mockups.ui.components.Status
import dev.duma.android.hal.design.mockups.ui.components.StatusLabel
import dev.duma.android.hal.design.mockups.ui.screens.permissionInfo
import dev.duma.android.hal.design.mockups.ui.theme.HalTheme
import dev.duma.android.hal.design.mockups.ui.theme.HalType
import dev.duma.android.hal.design.mockups.ui.v2.V2AttentionCard
import dev.duma.android.hal.design.mockups.ui.v2.V2NavFrame
import dev.duma.android.hal.design.mockups.ui.v2.V2TopBar

private val clear = Color.Transparent

// ============================================================ I-01 Diagnostics report

private const val REPORT_JSON = """{
  "app": { "version": "0.0.13", "code": 16, "flavor": "genericDevelopment" },
  "device": { "android": 14, "model": "sdk_gphone64" },
  "service": { "state": "running", "host": "127.0.0.1", "port": 8400 },
  "setup": { "notifications": true, "overlay": true, "keyboardFilter": false },
  "plugins": [
    { "id": "sunmi.printer", "version": 3, "source": "built-in", "state": "active" },
    { "id": "legacy.printer", "version": 1, "source": "built-in", "state": "notConnected" },
    { "id": "sunmi.nfc", "version": 1, "source": "built-in", "state": "notSupported" }
  ],
  "interfaces": [
    { "id": "printer", "providers": ["sunmi.printer", "bt.printer", "usb.printer", "legacy.printer"], "default": "sunmi.printer" },
    { "id": "light", "providers": ["sunmi.statuslight"], "default": null }
  ],
  "tokens": { "count": 4, "fullAccess": 1 }
}"""

@Composable
fun DiagnosticsReportScreen() {
    Scaffold(
        topBar = { V2TopBar("Diagnostics report", showDev = false, back = true) },
        bottomBar = {
            Surface(tonalElevation = 3.dp, color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    OutlinedButton(onClick = {}) {
                        Icon(Icons.Outlined.ContentCopy, null, Modifier.size(18.dp)); Text("Copy", Modifier.padding(start = 8.dp))
                    }
                    Button(onClick = {}) {
                        Icon(Icons.Outlined.Share, null, Modifier.size(18.dp)); Text("Share", Modifier.padding(start = 8.dp))
                    }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Banner(
                    Status.Neutral, "No secrets included",
                    "The report leaves out the device key, tokens and certificates.", icon = Icons.Outlined.Info,
                )
            }
            item {
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(vertical = 8.dp)) {
                        LabeledValue("App") { Text("HAL Service ${FakeData.VERSION} · Generic · Development", style = MaterialTheme.typography.bodyLarge) }
                        LabeledValue("Device") { Text("Android 14 · sdk_gphone64", style = MaterialTheme.typography.bodyLarge) }
                        LabeledValue("Service") { Text("Running · ${FakeData.LOCAL_ADDRESS}", style = MaterialTheme.typography.bodyLarge) }
                        LabeledValue("Hardware") { Text("17 plugins · 4 with issues · 6 interfaces", style = MaterialTheme.typography.bodyLarge) }
                    }
                }
            }
            item { CodeBlock("Report (JSON)", REPORT_JSON) }
        }
    }
}

// ============================================================ I-02 Stopped unexpectedly

@Composable
fun OverviewStoppedUnexpectedlyScreen() {
    V2NavFrame(NavDest.Overview, mapOf(NavDest.Overview to "")) {
        Scaffold(topBar = { V2TopBar("HAL Service", showDev = true) }, containerColor = MaterialTheme.colorScheme.surface) { pad ->
            LazyColumn(
                Modifier.padding(pad).fillMaxSize(),
                contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    val s = MaterialTheme.colorScheme
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = s.errorContainer, contentColor = s.onErrorContainer)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Icon(Icons.Outlined.Error, null, Modifier.size(40.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("Stopped unexpectedly", style = MaterialTheme.typography.headlineSmall)
                                    Text("Today at 08:52. Apps can't reach hardware.", style = MaterialTheme.typography.bodyMedium)
                                    Text("Address already in use: 127.0.0.1:8400", style = HalType.monoSmall, maxLines = 2)
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                Button(onClick = {}) {
                                    Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp)); Text("Start service", Modifier.padding(start = 8.dp))
                                }
                            }
                        }
                    }
                }
                item {
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = clear),
                            leadingContent = { Icon(Icons.Outlined.Description, null) },
                            headlineContent = { Text("Diagnostics report") },
                            supportingContent = { Text("Copy or share the device state for support.") },
                            trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
                        )
                    }
                }
                item {
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(bottom = 4.dp)) {
                            SectionHeader("Needs attention", top = 16.dp)
                            ListItem(
                                colors = ListItemDefaults.colors(containerColor = clear),
                                leadingContent = { Icon(Icons.Outlined.Warning, null, tint = HalTheme.colors.warning) },
                                headlineContent = { Text("Keyboard filter is off") },
                                supportingContent = { Text("MSR605X Card Reader/Writer and 1 more may type into other apps.") },
                                trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
                            )
                        }
                    }
                }
            }
        }
    }
}

// ============================================================ I-03 Grant request (Polish)

private val request = FakeData.requestApp

private fun plName(permission: String) = when {
    permission.startsWith("printer") -> "Drukarka"
    permission.startsWith("barcodeScanner") -> "Skaner kodów"
    permission.startsWith("magneticCardReader") -> "Czytnik kart magnetycznych"
    else -> permission.substringBefore('.')
}

@Composable
fun GrantRequestPolishScreen() {
    val req: GrantRequest = request
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        ScrimOverlay(scrim = Color.Black.copy(alpha = 0.6f)) {
            Surface(
                Modifier.widthIn(min = 280.dp, max = 560.dp).padding(horizontal = 24.dp),
                shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = 6.dp,
            ) {
                Column {
                    LinearProgressIndicator(progress = { req.secondsLeft / 60f }, Modifier.fillMaxWidth(), trackColor = MaterialTheme.colorScheme.surfaceContainerHighest)
                    Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.tertiaryContainer, CircleShape), Alignment.Center) {
                            Text("A", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onTertiaryContainer)
                        }
                        Text(
                            "Zezwolić aplikacji ${req.clientName} na korzystanie ze sprzętu?",
                            style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center,
                        )
                        Text(req.identity, style = HalType.monoBody, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                        Column(Modifier.fillMaxWidth()) {
                            Text("Aplikacja będzie mogła używać:", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(bottom = 4.dp))
                            req.permissions.forEach { p ->
                                ListItem(
                                    colors = ListItemDefaults.colors(containerColor = clear),
                                    leadingContent = { Icon(permissionInfo(p).second, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                    headlineContent = { Text(plName(p)) },
                                    supportingContent = { Text(p, style = HalType.monoSmall) },
                                )
                            }
                        }
                        Text(
                            "Automatyczna odmowa za ${req.secondsLeft} s",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = {}, Modifier.fillMaxWidth()) { Text("Zezwól tylko na dziś") }
                            FilledTonalButton(onClick = {}, Modifier.fillMaxWidth()) { Text("Zawsze zezwalaj") }
                            OutlinedButton(onClick = {}, Modifier.fillMaxWidth()) { Text("Nie zezwalaj") }
                        }
                    }
                }
            }
        }
    }
}

// ============================================================ I-04 Device setup: restricted (FLEX 3)

@Composable
fun DeviceSetupRestrictedScreen() {
    Box(Modifier.fillMaxSize()) {
        Scaffold(topBar = { V2TopBar("Settings", showDev = false, back = true) }, containerColor = MaterialTheme.colorScheme.surface) { pad ->
            CenteredColumn(840.dp, Modifier.padding(pad)) {
                Column {
                    SectionHeader("Device setup", top = 8.dp)
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = clear),
                        leadingContent = { Icon(Icons.Outlined.Notifications, null) },
                        headlineContent = { Text("Notifications") },
                        supportingContent = { Text("Shows access requests and service status.") },
                        trailingContent = { StatusLabel(Status.Ok, "Allowed") },
                    )
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = clear),
                        leadingContent = { Icon(Icons.Outlined.Layers, null) },
                        headlineContent = { Text("Show over other apps") },
                        supportingContent = {
                            Text("This device doesn't let apps open this setting. Access requests arrive as notifications until an administrator allows it.")
                        },
                        trailingContent = { StatusLabel(Status.Neutral, "Restricted", Icons.Outlined.Lock) },
                    )
                    ListItem(
                        modifier = Modifier.clickableLink(),
                        colors = ListItemDefaults.colors(containerColor = clear),
                        leadingContent = { Spacer(Modifier.size(24.dp)) },
                        headlineContent = { Text("How to turn it on") },
                        trailingContent = { Icon(Icons.Outlined.ChevronRight, null) },
                    )
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = clear),
                        leadingContent = { Icon(Icons.Outlined.Keyboard, null) },
                        headlineContent = { Text("Keyboard filter") },
                        supportingContent = { Text("Stops scanners and card readers from typing into other apps. Used by 3 plugins.") },
                        trailingContent = { FilledTonalButton(onClick = {}) { Text("Turn on") } },
                    )
                    SectionHeader("About")
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = clear),
                        headlineContent = { Text("HAL Service") },
                        supportingContent = { Text("Version ${FakeData.VERSION}") },
                    )
                }
            }
        }
        // ModalBottomSheet drawn as scrim + bottom-aligned Surface (spec 10.5)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)), Alignment.BottomCenter) {
            Surface(
                Modifier.widthIn(max = 640.dp).fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge.copy(bottomStart = CornerSize(0.dp), bottomEnd = CornerSize(0.dp)),
                color = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 1.dp,
            ) {
                Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), Alignment.Center) {
                        Box(Modifier.width(32.dp).height(4.dp).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(2.dp)))
                    }
                    Text("Allow showing over other apps", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 8.dp))
                    Text(
                        "Ask the device administrator to grant this permission, or run this command from a computer:",
                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 12.dp),
                    )
                    CodeBlock("Command", "adb shell appops set dev.duma.android.hal.service SYSTEM_ALERT_WINDOW allow")
                    CopyableRow("Package", "dev.duma.android.hal.service")
                    TextButton(onClick = {}) { Text("Try opening settings again") }
                }
            }
        }
    }
}

private fun Modifier.clickableLink(): Modifier = this

// ============================================================ I-05 Quick Settings tile (ILLUSTRATION)

private val qsBlack = Color(0xFF000000)
private val qsInactive = Color(0xFF2A2A2E)

@Composable
private fun QsTile(
    title: String, subtitle: String, active: Boolean, activeColor: Color, activeContent: Color,
    modifier: Modifier = Modifier, icon: @Composable (Color) -> Unit,
) {
    val bg = if (active) activeColor else qsInactive
    val fg = if (active) activeContent else Color(0xFFE4E1E9)
    Surface(modifier.heightIn(min = 72.dp), shape = RoundedCornerShape(28.dp), color = bg, contentColor = fg) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            icon(fg)
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 3)
            }
        }
    }
}

@Composable
private fun HalMark(color: Color, letter: Color) {
    // monochrome "H" chip mark (stands in for ic_hal_mark)
    Box(Modifier.size(24.dp).background(color, RoundedCornerShape(6.dp)), Alignment.Center) {
        Text("H", color = letter, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

/** Static illustration that imitates the Android 14 Quick Settings panel. Not an app screen. */
@Composable
fun QuickSettingsTileIllustration() {
    val s = MaterialTheme.colorScheme
    val muted = Color(0xFFC7C5D0)
    Box(Modifier.fillMaxSize().background(qsBlack)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("9:15  Mon, 30 Nov", style = MaterialTheme.typography.titleMedium, color = Color.White, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                QsTile("Internet", "Wi-Fi", true, s.primaryContainer, s.onPrimaryContainer, Modifier.weight(1f)) { Icon(Icons.Outlined.Wifi, null) }
                QsTile("Bluetooth", "Off", false, s.primaryContainer, s.onPrimaryContainer, Modifier.weight(1f)) { Icon(Icons.Outlined.Bluetooth, null) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // main state of the illustration: the service is stopped, tap starts it
                QsTile("HAL Service", "Tap to start", false, s.primary, s.onPrimary, Modifier.weight(1f)) { HalMark(it, qsInactive) }
                QsTile("Flashlight", "Off", false, s.primaryContainer, s.onPrimaryContainer, Modifier.weight(1f)) { Icon(Icons.Outlined.FlashlightOn, null) }
            }
            Text("Illustration — not an app screen", style = MaterialTheme.typography.labelMedium, color = muted, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Running", style = MaterialTheme.typography.labelMedium, color = muted)
                    QsTile("HAL Service", "Running · 8400", true, s.primary, s.onPrimary, Modifier.fillMaxWidth()) { HalMark(it, s.primary) }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("After a crash", style = MaterialTheme.typography.labelMedium, color = muted)
                    QsTile("HAL Service", "Stopped unexpectedly · Tap to start", false, s.primary, s.onPrimary, Modifier.fillMaxWidth()) { HalMark(it, qsInactive) }
                }
            }
        }
    }
}
