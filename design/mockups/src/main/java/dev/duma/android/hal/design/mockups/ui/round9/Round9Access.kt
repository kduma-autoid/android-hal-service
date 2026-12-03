@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.design.mockups.ui.round9

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.AllInclusive
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.design.mockups.fake.ClientType
import dev.duma.android.hal.design.mockups.fake.FakeData
import dev.duma.android.hal.design.mockups.fake.Token
import dev.duma.android.hal.design.mockups.ui.components.EmptyState
import dev.duma.android.hal.design.mockups.ui.components.IconCircle
import dev.duma.android.hal.design.mockups.ui.components.ListDetailRow
import dev.duma.android.hal.design.mockups.ui.components.SectionHeader
import dev.duma.android.hal.design.mockups.ui.components.Status
import dev.duma.android.hal.design.mockups.ui.components.StatusLabel
import dev.duma.android.hal.design.mockups.ui.theme.HalType

/** 3A (recommended, R9-06): Tokeny | Prośby, both list-detail; 3B: one list with a segmented switch; 3C: one page. */
enum class AccessVariant { A, AEmpty, B, C }

@Composable
fun AccessScreenR9(variant: AccessVariant, tokens: List<Token> = FakeData.tokens) {
    PlNavFrame(PlNav.Access) {
        Scaffold(topBar = { R9TopBar("Dostęp", running = true) }, containerColor = MaterialTheme.colorScheme.surface) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                when (variant) {
                    AccessVariant.A -> ListDetailRow(
                        list = { TokenListPane(tokens, tabs = true, policyLink = true) },
                        detail = { EmptyState(Icons.Outlined.Key, "Wybierz token", "Wybierz token, aby zobaczyć, do kogo należy.") },
                    )
                    AccessVariant.AEmpty -> ListDetailRow(
                        list = { TokenListPane(emptyList(), tabs = true, policyLink = true) },
                        detail = { EmptyState(Icons.Outlined.Key, "Wybierz token", "Wybierz token, aby zobaczyć, do kogo należy.") },
                    )
                    AccessVariant.B -> ListDetailRow(
                        list = { TokenListPane(tokens, tabs = false, policyLink = false, segmented = true, policySelected = true) },
                        detail = { PolicyDetail() },
                    )
                    AccessVariant.C -> OnePage(tokens)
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

private fun String.plExpiry() = replace("in ", "za ").replace("days", "dni")

private fun plPermissions(n: Int) = pl(n, "uprawnienie", "uprawnienia", "uprawnień")

private fun Token.summary() = when {
    fullAccess -> "Nigdy nie wygasa"
    serviceOnly -> "Tylko metody serwisowe · wygasa ${expiresIn!!.plExpiry()}"
    else -> plPermissions(permissions.size) + " · wygasa " + expiresIn!!.plExpiry()
}

@Composable
private fun TokenListPane(
    tokens: List<Token>,
    tabs: Boolean,
    policyLink: Boolean,
    segmented: Boolean = false,
    policySelected: Boolean = false,
) {
    Column(Modifier.fillMaxSize()) {
        if (tabs) R9Tabs(listOf("Tokeny ${tokens.size}", "Prośby"), 0)
        if (segmented) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                listOf("Tokeny", "Prośby").forEachIndexed { i, l ->
                    SegmentedButton(selected = i == 0, onClick = {}, shape = SegmentedButtonDefaults.itemShape(i, 2)) { Text(l) }
                }
            }
        }
        if (policyLink || segmented) {
            ListItem(
                modifier = if (policySelected) Modifier.padding(horizontal = 8.dp).clip(MaterialTheme.shapes.large) else Modifier,
                colors = ListItemDefaults.colors(
                    containerColor = if (policySelected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                ),
                leadingContent = {
                    if (policySelected) IconCircle(Icons.Outlined.Shield, container = MaterialTheme.colorScheme.surface, content = MaterialTheme.colorScheme.onSurface)
                    else Icon(Icons.Outlined.Shield, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                },
                headlineContent = { Text(if (segmented) "Zasady dostępu" else "Zasady przyznawania dostępu") },
                trailingContent = if (policySelected) null else ({ Icon(Icons.Outlined.ChevronRight, null) }),
            )
            HorizontalDivider(Modifier.padding(top = 4.dp))
        }
        if (tokens.isEmpty()) {
            EmptyState(Icons.Outlined.Key, "Brak aktywnych tokenów", "Aplikacje pojawią się tutaj po przyznaniu im dostępu.", Modifier.weight(1f))
        } else LazyColumn(Modifier.weight(1f)) {
            tokens.forEach { t -> item { TokenRow(t) } }
        }
    }
}

@Composable
private fun TokenRow(t: Token) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { IconCircle(t.typeIcon()) },
        headlineContent = { Text(t.name) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(t.identity, style = HalType.monoSmall)
                Text(t.summary())
                if (t.fullAccess) StatusLabel(Status.Warning, "Pełny dostęp", Icons.Outlined.AllInclusive, modifier = Modifier.padding(top = 4.dp))
            }
        },
    )
}

@Composable
internal fun PolicySwitchRow(title: String, body: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { Icon(icon, null) },
        headlineContent = { Text(title) },
        supportingContent = { Text(body) },
        trailingContent = { Switch(checked = false, onCheckedChange = null) },
    )
}

internal const val SUPER_TITLE = "Zezwalaj na uprawnienia super w prośbach"
internal const val SUPER_BODY = "Pozwala osobie przy urządzeniu zatwierdzać wrażliwe metody. Gdy wyłączone, może to zrobić tylko klucz serwisowy."
internal const val KEY_TITLE = "Logowanie kluczem urządzenia"
internal const val KEY_BODY = "Aplikacje mogą uzyskać token z JWT podpisanym kluczem tego urządzenia (HS256)."

/** 3B detail pane: the two policy switches (both off), the same copy as the old Logowanie tab. */
@Composable
private fun PolicyDetail() {
    Column(Modifier.fillMaxSize().padding(start = 8.dp).verticalScroll(rememberScrollState())) {
        Text("Zasady dostępu", Modifier.padding(16.dp), style = MaterialTheme.typography.headlineSmall)
        SectionHeader("Prośby o dostęp", top = 8.dp)
        PolicySwitchRow(SUPER_TITLE, SUPER_BODY, Icons.Outlined.AdminPanelSettings)
        SectionHeader("Klucz urządzenia")
        PolicySwitchRow(KEY_TITLE, KEY_BODY, Icons.Outlined.Key)
    }
}

private data class Req(val client: String, val identity: String, val result: String, val granted: Boolean, val whenText: String)

private val requests = listOf(
    Req("Acme Cashier", "com.acme.cashier", "Przyznano", true, "dziś 09:12"),
    Req("pos-frontend", "https://pos.example-shop.com", "Przyznano", true, "dziś 06:15"),
    Req("unknown-client", "com.unknown.app", "Odrzucono", false, "wczoraj 18:40"),
    Req("dev-portal-test", "http://localhost:5173", "Przyznano", true, "dziś 09:05"),
    Req("label-printer-bridge", "dev.duma.labelbridge", "Przyznano", true, "23 lis, 09:15"),
)

/** 3C: one scrolling page, two columns on a tablet: policy + tokens | recent requests. */
@Composable
private fun OnePage(tokens: List<Token>) {
    Row(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(bottom = 4.dp)) {
                    SectionHeader("Zasady", top = 16.dp)
                    PolicySwitchRow(SUPER_TITLE, SUPER_BODY, Icons.Outlined.AdminPanelSettings)
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    PolicySwitchRow(KEY_TITLE, KEY_BODY, Icons.Outlined.Key)
                }
            }
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(bottom = 4.dp)) {
                    SectionHeader("Aktywne tokeny · ${tokens.size}", top = 16.dp)
                    tokens.forEachIndexed { i, t ->
                        if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        TokenRow(t)
                    }
                }
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(bottom = 4.dp)) {
                    SectionHeader("Ostatnie prośby", top = 16.dp)
                    requests.forEachIndexed { i, r ->
                        if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            headlineContent = { Text(r.client) },
                            supportingContent = {
                                Column {
                                    Text(r.identity, style = HalType.monoSmall)
                                    Text(r.whenText)
                                }
                            },
                            trailingContent = { StatusLabel(if (r.granted) Status.Ok else Status.Neutral, r.result, null) },
                        )
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = {}) { Text("Zobacz wszystkie") }
                    }
                }
            }
        }
    }
}
