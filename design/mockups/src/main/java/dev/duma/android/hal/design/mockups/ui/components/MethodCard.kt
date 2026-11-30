@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.duma.android.hal.design.mockups.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.design.mockups.fake.EventDoc
import dev.duma.android.hal.design.mockups.fake.MethodDoc
import dev.duma.android.hal.design.mockups.ui.theme.HalType

fun plural(n: Int, one: String, many: String = one + "s") = if (n == 1) "$n $one" else "$n $many"

@Composable
private fun DocCard(
    title: String,
    description: String,
    expanded: Boolean,
    modifier: Modifier,
    labels: @Composable () -> Unit,
    body: @Composable () -> Unit,
) {
    OutlinedCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    title, Modifier.weight(1f),
                    style = HalType.monoBody, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.MiddleEllipsis,
                )
                Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, if (expanded) "Collapse" else "Expand")
            }
            Text(description, style = MaterialTheme.typography.bodyMedium, maxLines = if (expanded) 5 else 2, overflow = TextOverflow.Ellipsis)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { labels() }
            if (expanded) body()
        }
    }
}

@Composable
fun MethodCard(
    m: MethodDoc, expanded: Boolean, modifier: Modifier = Modifier, hidePermission: Boolean = false, title: String = m.id,
) {
    DocCard(title, m.description, expanded, modifier, labels = {
        if (m.isSuper) StatusLabel(Status.Info, "Super", Icons.Outlined.AdminPanelSettings)
        if (m.experimental) StatusLabel(Status.Warning, "Experimental", Icons.Outlined.Science)
        if (m.needs != null) StatusLabel(Status.Neutral, "Needs: ${m.needs}", null)
    }) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (title != m.id) CopyableRow("Method", m.id)
            if (!hidePermission) CopyableRow("Permission", m.permission)
            if (m.params == "{}") Text("No parameters", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else CodeBlock("Parameters", m.params)
            if (m.result == "{}") Text("Returns nothing", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else CodeBlock("Result", m.result)
        }
    }
}

@Composable
fun EventCard(e: EventDoc, expanded: Boolean, modifier: Modifier = Modifier, title: String = e.id) {
    DocCard(title, e.description, expanded, modifier, labels = {
        if (e.experimental) StatusLabel(Status.Warning, "Experimental", Icons.Outlined.Science)
    }) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (title != e.id) CopyableRow("Event", e.id)
            CodeBlock("Example payload", e.payload)
        }
    }
}
