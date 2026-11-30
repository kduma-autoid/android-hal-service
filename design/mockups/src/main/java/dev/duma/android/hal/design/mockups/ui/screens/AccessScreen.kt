@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.design.mockups.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.AllInclusive
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.KeyOff
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.design.mockups.fake.ClientType
import dev.duma.android.hal.design.mockups.fake.FakeData
import dev.duma.android.hal.design.mockups.fake.Token
import dev.duma.android.hal.design.mockups.ui.components.Banner
import dev.duma.android.hal.design.mockups.ui.components.CenteredColumn
import dev.duma.android.hal.design.mockups.ui.components.CopyableRow
import dev.duma.android.hal.design.mockups.ui.components.EmptyState
import dev.duma.android.hal.design.mockups.ui.components.HalNavFrame
import dev.duma.android.hal.design.mockups.ui.components.HalTopBar
import dev.duma.android.hal.design.mockups.ui.components.IconCircle
import dev.duma.android.hal.design.mockups.ui.components.ListDetailRow
import dev.duma.android.hal.design.mockups.ui.components.NavDest
import dev.duma.android.hal.design.mockups.ui.components.SectionHeader
import dev.duma.android.hal.design.mockups.ui.components.ServiceStoppedState
import dev.duma.android.hal.design.mockups.ui.components.Status
import dev.duma.android.hal.design.mockups.ui.components.StatusLabel
import dev.duma.android.hal.design.mockups.ui.components.isExpanded
import dev.duma.android.hal.design.mockups.ui.components.plural
import dev.duma.android.hal.design.mockups.ui.theme.HalType

enum class AccessTab { Tokens, SignIn }

data class SignInUiState(val superOn: Boolean, val deviceKeyOn: Boolean, val keyShown: Boolean = false)

data class AccessUiState(
    val tab: AccessTab = AccessTab.Tokens,
    val tokens: List<Token> = FakeData.tokens,
    val selected: Int? = null,
    val running: Boolean = true,
    val signIn: SignInUiState = SignInUiState(superOn = true, deviceKeyOn = true),
)

@Composable
fun AccessScreen(state: AccessUiState) {
    HalNavFrame(NavDest.Access, attentionBadge = true) {
        if (isExpanded() && state.tab == AccessTab.Tokens) {
            ListDetailRow(
                list = { AccessPane(state, selectedIndex = state.selected) },
                detail = {
                    val t = state.selected?.let { state.tokens[it] }
                    if (t != null) TokenDetailBody(t, Modifier.fillMaxSize(), paneTitle = true)
                    else EmptyState(Icons.Outlined.Key, "Select a token", "Choose a token to see who it belongs to.")
                },
            )
        } else AccessPane(state, selectedIndex = null)
    }
}

@Composable
private fun AccessPane(state: AccessUiState, selectedIndex: Int?) {
    Scaffold(topBar = { HalTopBar("Access", settings = true) }, containerColor = MaterialTheme.colorScheme.surface) { pad ->
        Column(Modifier.padding(pad)) {
            PrimaryTabRow(selectedTabIndex = state.tab.ordinal, containerColor = MaterialTheme.colorScheme.surface) {
                Tab(selected = state.tab == AccessTab.Tokens, onClick = {}, text = { Text("Tokens") })
                Tab(selected = state.tab == AccessTab.SignIn, onClick = {}, text = { Text("Sign-in") })
            }
            when {
                state.tab == AccessTab.SignIn -> SignInContent(state.signIn, Modifier.weight(1f))
                !state.running -> ServiceStoppedState("Start the service to see access tokens.", Modifier.weight(1f))
                state.tokens.isEmpty() -> EmptyState(
                    Icons.Outlined.Key, "No active tokens", "Apps appear here after they are granted access.", Modifier.weight(1f),
                )
                else -> LazyColumn(Modifier.weight(1f).fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
                    state.tokens.forEachIndexed { i, t -> item { TokenRow(t, i == selectedIndex) } }
                }
            }
        }
    }
}

private fun Token.typeIcon() = when (type) {
    ClientType.Web -> Icons.Outlined.Language
    ClientType.Android -> Icons.Outlined.Android
    ClientType.Service -> Icons.Outlined.Dns
}

private fun Token.summary() = when {
    fullAccess -> "Full access · Never expires"
    serviceOnly -> "Service methods only · Expires $expiresIn"
    else -> plural(permissions.size, "permission") + " · Expires $expiresIn"
}

@Composable
private fun TokenRow(t: Token, selected: Boolean) {
    ListItem(
        modifier = if (selected) Modifier.padding(horizontal = 8.dp).clip(MaterialTheme.shapes.large) else Modifier,
        colors = ListItemDefaults.colors(containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent),
        leadingContent = {
            if (selected) IconCircle(t.typeIcon(), container = MaterialTheme.colorScheme.surface, content = MaterialTheme.colorScheme.onSurface)
            else IconCircle(t.typeIcon())
        },
        headlineContent = { Text(t.name) },
        supportingContent = {
            Column {
                Text(t.identity, style = HalType.monoSmall)
                Text(t.summary())
            }
        },
        trailingContent = if (t.fullAccess) ({ StatusLabel(Status.Warning, "Full access", Icons.Outlined.AllInclusive) }) else null,
    )
}

@Composable
fun TokenDetailScreen(t: Token) {
    Scaffold(topBar = { HalTopBar(t.name, showDev = false, back = true) }, containerColor = MaterialTheme.colorScheme.surface) { pad ->
        TokenDetailBody(t, Modifier.padding(pad))
    }
}

@Composable
fun TokenDetailBody(t: Token, modifier: Modifier = Modifier, paneTitle: Boolean = false) {
    CenteredColumn(720.dp, modifier) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (paneTitle) item { Text(t.name, Modifier.padding(16.dp), style = MaterialTheme.typography.headlineSmall) }
            if (t.fullAccess) item {
                Banner(
                    Status.Warning, "Full access", "This client can call every method except super and experimental ones.",
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp), icon = Icons.Outlined.AllInclusive,
                )
            }
            item { SectionHeader("Client") }
            item {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    overlineContent = { Text("Type") },
                    headlineContent = { Text(when (t.type) { ClientType.Web -> "Web app"; ClientType.Android -> "Android app"; ClientType.Service -> "Service" }) },
                )
            }
            item { CopyableRow(if (t.type == ClientType.Web) "Origin" else "Package", t.identity) }
            if (t.certificate != null) item {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    overlineContent = { Text("Signing certificate") },
                    headlineContent = { Text(t.certificate, style = HalType.monoBody) },
                )
            }
            item { SectionHeader("Permissions") }
            permissionRows(t)
            item { SectionHeader("Grant") }
            item {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    overlineContent = { Text("Granted") },
                    headlineContent = { Text(t.granted) },
                    supportingContent = { Text("By ${t.grantedBy.replaceFirstChar { it.lowercase() }.let { if (it.startsWith("a person")) "a person on this device" else it }}") },
                )
            }
            item {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    overlineContent = { Text("Expires") },
                    headlineContent = { Text(t.expires) },
                    supportingContent = t.expiresIn?.let { e -> { Text(e) } },
                )
            }
            item {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    overlineContent = { Text("Token") },
                    headlineContent = { Text(t.token, style = HalType.monoBody) },
                )
            }
            item {
                OutlinedButton(
                    onClick = {},
                    Modifier.padding(16.dp).fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                ) {
                    Icon(Icons.Outlined.KeyOff, null, Modifier.padding(end = 8.dp))
                    Text("Revoke access")
                }
            }
        }
    }
}

private fun LazyListScope.permissionRows(t: Token) {
    when {
        t.fullAccess -> item {
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                leadingContent = { Icon(Icons.Outlined.AllInclusive, null, tint = MaterialTheme.colorScheme.error) },
                headlineContent = { Text("Everything") },
                supportingContent = { Text("All hardware and methods (*)", style = HalType.monoSmall) },
            )
        }
        t.permissions.isEmpty() -> item {
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                headlineContent = { Text("Service methods only") },
                supportingContent = { Text("Can call system.* only.") },
            )
        }
        else -> t.permissions.groupBy { it.substringBefore('.') }.forEach { (_, perms) ->
            item {
                val (name, icon) = permissionInfo(perms.first())
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                    headlineContent = { Text(name) },
                    supportingContent = { Text(perms.joinToString(", "), style = HalType.monoSmall) },
                )
            }
        }
    }
}

@Composable
private fun SignInContent(s: SignInUiState, modifier: Modifier) {
    CenteredColumn(840.dp, modifier) {
        LazyColumn(Modifier.fillMaxSize()) {
            item { SectionHeader("Access requests") }
            item {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = { Icon(Icons.Outlined.AdminPanelSettings, null) },
                    headlineContent = { Text("Allow super permissions in requests") },
                    supportingContent = { Text("Lets a person on this device approve sensitive methods. When off, only a service key can grant them.") },
                    trailingContent = { Switch(checked = s.superOn, onCheckedChange = null) },
                )
            }
            item { SectionHeader("Device key") }
            item {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = { Icon(Icons.Outlined.Key, null) },
                    headlineContent = { Text("Sign in with device key") },
                    supportingContent = { Text("Apps can get a token with a JWT signed by this device's key (HS256).") },
                    trailingContent = { Switch(checked = s.deviceKeyOn, onCheckedChange = null) },
                )
            }
            if (s.deviceKeyOn) item {
                OutlinedCard(Modifier.padding(16.dp).fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Device key", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (s.keyShown) FakeData.DEVICE_KEY else "•".repeat(22),
                                Modifier.weight(1f), style = HalType.monoBody,
                            )
                            IconButton(onClick = {}) {
                                Icon(if (s.keyShown) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (s.keyShown) "Hide key" else "Show key")
                            }
                            IconButton(onClick = {}) { Icon(Icons.Outlined.ContentCopy, "Copy key") }
                        }
                        Text(
                            "Unique to this device. Anyone with this key can grant themselves access — share it only with apps you trust.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
