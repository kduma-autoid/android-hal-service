@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package dev.duma.android.hal.service.ui.hardware

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.components.CopyableRow
import dev.duma.android.hal.service.ui.components.EventCard
import dev.duma.android.hal.service.ui.components.MethodCard

/** One method or event as the list needs it: what to filter on and how to draw the card. */
class DocRow(
    val key: String,
    val group: String,
    val name: String,
    val description: String,
    val experimental: Boolean,
    val card: @Composable (expanded: Boolean, onToggle: () -> Unit) -> Unit,
)

fun methodRows(methods: List<MethodItem>, commonPermission: String?): List<DocRow> = methods.map { m ->
    DocRow(m.doc.id, m.doc.group, m.doc.id, m.doc.description, m.doc.experimental) { expanded, toggle ->
        MethodCard(m.doc, expanded, onToggle = toggle, hidePermission = commonPermission != null, title = m.title)
    }
}

fun eventRows(events: List<EventItem>): List<DocRow> = events.map { e ->
    DocRow(e.doc.id, e.doc.group, e.doc.id, e.doc.description, e.doc.experimental) { expanded, toggle ->
        EventCard(e.doc, expanded, onToggle = toggle, title = e.title)
    }
}

/** Filter field from this many entries up (spec 6.4: real plugins have 11 to 25+ methods). */
const val FilterFieldThreshold = 10

/**
 * Methods or events of a plugin or interface: optional common permission, group and experimental chips,
 * a filter field for long lists, and cards under sticky group headers. Cards start collapsed and only
 * the visible ones are composed, so long JSON costs nothing until it is opened. [stateKey] keeps the
 * chips, query and expanded cards apart per page and tab.
 */
@Composable
fun DocList(
    rows: List<DocRow>,
    stateKey: String,
    filterLabel: String,
    emptyText: String,
    modifier: Modifier = Modifier,
    commonPermission: String? = null,
) {
    val initial = LocalHardwareInitial.current
    var query by rememberSaveable(stateKey) { mutableStateOf(initial.query) }
    var group by rememberSaveable(stateKey) { mutableStateOf<String?>(null) }
    // Experimental entries are shown by default: they are documentation, and the opt-in is on Overview.
    var showExperimental by rememberSaveable(stateKey) { mutableStateOf(true) }
    var expanded by rememberSaveable(stateKey) { mutableStateOf(initial.expanded) }

    val groups = remember(rows) { rows.map { it.group }.filter { it.isNotEmpty() }.distinct() }
    val experimentalCount = remember(rows) { rows.count { it.experimental } }
    val visible by remember(rows) {
        derivedStateOf {
            rows.filter { r ->
                (group == null || r.group == group) &&
                    (showExperimental || !r.experimental) &&
                    (query.isBlank() || r.name.contains(query.trim(), ignoreCase = true) || r.description.contains(query.trim(), ignoreCase = true))
            }
        }
    }
    val showFilterField = rows.size >= FilterFieldThreshold
    val sections = visible.groupBy { it.group }

    LazyColumn(modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
        if (commonPermission != null) {
            item(key = "permission") { CopyableRow(stringResource(R.string.hw_permission_all), commonPermission) }
        }
        if (groups.size >= 2 || experimentalCount > 0) {
            item(key = "chips") {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (groups.size >= 2) {
                        FilterChip(
                            selected = group == null, onClick = { group = null },
                            label = { Text(stringResource(R.string.hw_chip_group_all, rows.size)) },
                        )
                        groups.forEach { g ->
                            FilterChip(
                                selected = group == g, onClick = { group = g },
                                label = { Text(stringResource(R.string.hw_chip_group, g, rows.count { it.group == g })) },
                            )
                        }
                    }
                    if (experimentalCount > 0) {
                        FilterChip(
                            selected = showExperimental, onClick = { showExperimental = !showExperimental },
                            label = { Text(stringResource(R.string.hw_chip_experimental, experimentalCount)) },
                            leadingIcon = if (showExperimental) ({ Icon(Icons.Outlined.Check, null) }) else null,
                        )
                    }
                }
            }
        }
        if (showFilterField) {
            item(key = "filter") {
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    placeholder = { Text(filterLabel) },
                    singleLine = true,
                )
            }
        } else if (rows.isNotEmpty()) {
            item(key = "expand") {
                val allOpen = visible.isNotEmpty() && visible.all { it.key in expanded }
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ expanded = if (allOpen) emptyList() else visible.map { it.key } }) {
                        Text(stringResource(if (allOpen) R.string.hw_collapse_all else R.string.hw_expand_all))
                    }
                }
            }
        }
        if (rows.isEmpty()) {
            item(key = "empty") { Text(emptyText, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else if (visible.isEmpty()) {
            item(key = "nomatch") {
                Text(stringResource(R.string.hw_no_match), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        sections.forEach { (name, list) ->
            if (name.isNotEmpty()) {
                stickyHeader(key = "g-$name") {
                    Text(
                        name,
                        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)
                            .semantics { heading() },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            items(list, key = { "r-" + it.key }) { row ->
                val open = row.key in expanded
                androidx.compose.foundation.layout.Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    row.card(open) { expanded = if (open) expanded - row.key else expanded + row.key }
                }
            }
        }
    }
}
